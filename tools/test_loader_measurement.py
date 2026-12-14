"""Behavioral checks for opt-in loader evidence parsing; never execute the timed workload."""
import importlib.util
import json
from pathlib import Path
import tempfile
import unittest

SPEC = importlib.util.spec_from_file_location(
    "loader_series", Path(__file__).resolve().parents[1] / "docs/measurements/103-loader-series.py")
SERIES = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(SERIES)


class LoaderMeasurementTest(unittest.TestCase):
    """Retained samples must preserve diagnostic locations and phase separation."""

    def test_summary_preserves_locations_and_separates_first_and_warmup(self):
        """Literal observations distinguish measured loads from bootstrap/warmup costs."""
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            output = root / "arithmetic"
            output.mkdir()
            lines = ["phase,index,nanos,allocatedBytes,gcCount,gcMillis,outcome",
                     'first,0,900,999,1,8,"LINKAGE:owner=Fixture, bci=1"']
            lines += [f'warmup,{i},500,888,0,0,"LINKAGE:owner=Fixture, bci=1"' for i in range(10)]
            lines += [f'recorded,{i},{10 if i < 15 else 30},100,0,0,"LINKAGE:owner=Fixture, bci=1"' for i in range(30)]
            (output / "samples.csv").write_text("\n".join(lines) + "\n")
            result = SERIES.summarize(root)["arithmetic/samples.csv"]
            self.assertEqual(900, result["firstNanos"])
            self.assertEqual(20, result["medianNanos"])
            self.assertEqual(10, result["earlyRecordedMedian"])
            self.assertEqual(30, result["lateRecordedMedian"])
            self.assertEqual(100, result["medianAllocatedBytes"])
            self.assertEqual(1, result["gcCount"])
            self.assertEqual(8, result["gcMillis"])
            self.assertEqual(["LINKAGE:owner=Fixture, bci=1"], result["outcomes"])

            process = root / "arithmetic-process.json"
            process.write_text(json.dumps({"repetitions": 30, "completed": False}))
            with self.assertRaises(ValueError):
                SERIES.summarize(root)
            process.write_text(json.dumps({"repetitions": 30, "completed": True}))
            self.assertEqual(20, SERIES.summarize(root)["arithmetic/samples.csv"]["medianNanos"])

            (output / "samples.csv").write_text("\n".join(lines[:-1]) + "\n")
            with self.assertRaises(ValueError):
                SERIES.summarize(root)

            # An unquoted comma previously discarded part of a rejection location.
            (output / "samples.csv").write_text("\n".join(lines).replace('"LINKAGE:owner=Fixture, bci=1"', 'LINKAGE:owner=Fixture, bci=1'))
            with self.assertRaises(ValueError):
                SERIES.summarize(root)

    def test_summary_rejects_incomplete_phases(self):
        """A partial file cannot masquerade as completed measurement evidence."""
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "samples.csv").write_text(
                "phase,index,nanos,allocatedBytes,gcCount,gcMillis,outcome\nrecorded,0,1,1,0,0,ok\n")
            with self.assertRaises(ValueError):
                SERIES.summarize(root)

    def test_summary_rejects_failed_process_without_samples(self):
        """A completed family cannot hide another JVM failing before its first sample."""
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            pair = root / "pairs" / "pair0-baseline"
            family = pair / "arithmetic"
            family.mkdir(parents=True)
            lines = ["phase,index,nanos,allocatedBytes,gcCount,gcMillis,outcome",
                     "first,0,900,100,0,0,ok"]
            lines += [f"warmup,{i},500,100,0,0,ok" for i in range(10)]
            lines += [f"recorded,{i},20,100,0,0,ok" for i in range(30)]
            (family / "samples.csv").write_text("\n".join(lines) + "\n")
            (pair / "arithmetic-process.json").write_text(json.dumps({"repetitions": 30, "completed": True}))
            failed = pair / "failed-process.json"
            failed.write_text(json.dumps({"repetitions": 30, "completed": False}))
            with self.assertRaisesRegex(ValueError, "Incomplete process:.*failed-process.json"):
                SERIES.summarize(root)

            # Historical records have no completion flag and remain readable.
            failed.write_text(json.dumps({"repetitions": 30}))
            report = SERIES.summarize(root)
            self.assertEqual(["pairs/pair0-baseline/arithmetic/samples.csv"], list(report))
            self.assertEqual(20, next(iter(report.values()))["medianNanos"])

    def test_family_root_checks_its_sibling_process_record(self):
        """Summarizing a family directly must still authenticate its outside-root marker."""
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            family = root / "arithmetic"
            family.mkdir()
            rows = ["phase,index,nanos,allocatedBytes,gcCount,gcMillis,outcome",
                    "first,0,900,100,0,0,ok"]
            rows += [f"warmup,{i},500,100,0,0,ok" for i in range(10)]
            rows += [f"recorded,{i},20,100,0,0,ok" for i in range(30)]
            (family / "samples.csv").write_text("\n".join(rows) + "\n")
            process = root / "arithmetic-process.json"
            process.write_text(json.dumps({"completed": False, "repetitions": 30}))
            with self.assertRaises(ValueError):
                SERIES.summarize(family)
            for conditions in ({"completed": True, "repetitions": 30}, {"repetitions": 30}):
                with self.subTest(conditions=conditions):
                    process.write_text(json.dumps(conditions))
                    self.assertEqual(20, SERIES.summarize(family)["samples.csv"]["medianNanos"])

    def test_pair_comparison_rejects_changed_or_missing_observations(self):
        """A faster process cannot hide a changed rejection location or missing candidate."""
        baseline = {"outcomes": ["LINKAGE:actor:1"], "medianNanos": 100, "medianAllocatedBytes": 200}
        candidate = {"outcomes": ["LINKAGE:actor:1"], "medianNanos": 80, "medianAllocatedBytes": 100}
        key = "pairs/pair0-baseline/fixture/samples.csv"
        other = key.replace("-baseline/", "-candidate/")
        report = {key: baseline, other: candidate}
        result = SERIES.compare_pairs(report)[key]
        self.assertAlmostEqual(20, result["timeReductionPercent"])
        self.assertEqual(50, result["allocationReductionPercent"])
        candidate["outcomes"] = ["LINKAGE:actor:2"]
        with self.assertRaises(ValueError):
            SERIES.compare_pairs(report)
        with self.assertRaises(ValueError):
            SERIES.compare_pairs({key: baseline})
        with self.assertRaises(ValueError):
            SERIES.compare_pairs({})

    def test_pair_comparison_rejects_only_published_state_difference(self):
        """Equal artifact/setup/value evidence cannot hide a different published reference."""
        key = "pairs/pair0-baseline/clone-alias/samples.csv"
        other = key.replace("-baseline/", "-candidate/")
        common = {"medianNanos": 100, "medianAllocatedBytes": 200}
        baseline = dict(common, outcomes=["artifact|metadata|setup|actor=published:object2"])
        candidate = dict(common, outcomes=["artifact|metadata|setup|actor=published:null"])
        with self.assertRaises(ValueError):
            SERIES.compare_pairs({key: baseline, other: candidate})

    def test_profile_excludes_validation_and_classifies_loader_stacks(self):
        """Post-load execution must not inflate the interpreted setup attribution."""
        loader = "dev/samhb/interleave/bytecode/BytecodeLoader.load"
        executor = "dev/samhb/interleave/bytecode/OpcodeExecutor.step"
        self.assertIsNone(SERIES.profile_stage([executor]))
        self.assertEqual("setup", SERIES.profile_stage([executor, loader]))
        self.assertEqual("hierarchy", SERIES.profile_stage([
            "dev/samhb/interleave/bytecode/BytecodeHierarchy.<init>", loader]))
        self.assertEqual("other-admission", SERIES.profile_stage([loader]))


if __name__ == "__main__":
    unittest.main()
