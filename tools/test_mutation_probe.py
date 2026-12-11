"""Real filesystem/process checks for bounded, privacy-preserving mutation activity observations."""
from pathlib import Path
import io
import sys
import tempfile
import unittest
import mutation_probe as probe


class ProbeTest(unittest.TestCase):
    """Linux procfs input fixtures exercise parser races, PID reuse and progress attribution."""
    def process(self, root, pid, ticks=10, start=100, name=probe.MINION, state='S'):
        """Create real procfs-shaped files with literal Linux stat field coordinates."""
        directory = root / str(pid)
        directory.mkdir(exist_ok=True)
        (directory / 'cmdline').write_bytes(b'/usr/bin/java\0-cp\0ignored\0' + name + b'\0')
        fields = ['0'] * 22
        fields[0] = state
        fields[11], fields[12], fields[19], fields[21] = str(ticks), '2', str(start), '3'
        (directory / 'stat').write_text(str(pid) + ' (java worker) ' + ' '.join(fields))

    def test_exact_mutation_minions_only_and_disappearing_entries(self):
        """Coverage/oracle processes and zombies must not supply overlap evidence."""
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            self.process(root, 20)
            self.process(root, 21, name=b'org.pitest.coverage.execute.CoverageMinion')
            self.process(root, 22, name=b'Fixture')
            self.process(root, 23, state='Z')
            (root / '24').mkdir()
            values = probe.minions(root)
            self.assertEqual([(20, 100)], list(values))
            self.assertEqual(12, values[(20, 100)][0])

    def test_progress_requires_stable_identity_and_nonzero_deltas(self):
        """CPU increments in both live minions establish one overlapping progress window."""
        activity = probe.Activity()
        activity.sample({(20, 10): (5, 100), (21, 11): (7, 200)}, 0)
        activity.sample({(20, 10): (6, 100), (21, 11): (7, 200)}, .25)
        self.assertEqual(1, activity.result()['peakProgressingMinions'])
        activity.sample({(20, 10): (8, 100), (21, 11): (9, 200)}, .5)
        result = activity.result()
        self.assertEqual(2, result['peakProgressingMinions'])
        self.assertEqual(1, result['overlapWindows'])
        self.assertEqual(300, result['peakSampledMinionRssSumBytes'])
        self.assertEqual(2, len(result['overlapWitness']['minions']))

    def test_reused_pids_and_empty_samples_do_not_invent_progress(self):
        """A changed start time or intervening disappearance breaks the counter continuity."""
        activity = probe.Activity()
        activity.sample({(20, 10): (5, 1)}, 0)
        activity.sample({(20, 11): (99, 1)}, .25)
        activity.sample({}, .5)
        activity.sample({(20, 11): (100, 1)}, .75)
        self.assertEqual(0, activity.result()['peakProgressingMinions'])
        self.assertIsNone(activity.result()['overlapWitness'])

    def test_real_child_exit_and_collection_failure_are_preserved(self):
        """A real child runs even if observation fails; failed collection cannot prove concurrency."""
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            (root / 'self').mkdir();(root / 'self/stat').write_text('probe')
            self.process(root, 20)
            (root / '20/stat').write_text('malformed')
            results = []
            with (root / 'log').open('w') as log:
                result = probe.run([sys.executable, '-c', 'import time;time.sleep(.3);raise SystemExit(3)'],
                                   root, log, results.append, proc=root)
            self.assertEqual(3, result.returncode)
            self.assertEqual('IndexError', results[0]['collectionError'])

    def test_real_children_advance_two_atomic_fixture_counters(self):
        """The complete subprocess loop preserves a successful two-worker progress witness."""
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            (root / 'self').mkdir();(root / 'self/stat').write_text('probe')
            for pid in (20, 21):
                self.process(root, pid)
            writer = """from pathlib import Path
import sys,time
path=Path(sys.argv[1]);prefix,_,tail=path.read_text().rpartition(')')
fields=tail.split()
for tick in range(11,31):
    fields[11]=str(tick)
    temporary=path.with_name('next-stat')
    temporary.write_text(prefix+') '+' '.join(fields));temporary.replace(path)
    time.sleep(.05)
"""
            coordinator = """import subprocess,sys
from pathlib import Path
root=Path(sys.argv[1]);writer=sys.argv[2]
children=[subprocess.Popen([sys.executable,'-c',writer,str(root/str(pid)/'stat')]) for pid in (20,21)]
raise SystemExit(max(child.wait() for child in children))
"""
            results = []
            with (root / 'log').open('w') as log:
                result = probe.run([sys.executable, '-c', coordinator, str(root), writer],
                                   root, log, results.append, proc=root)
            self.assertEqual(0, result.returncode)
            self.assertIsNone(results[0]['collectionError'])
            self.assertEqual(2, results[0]['peakProgressingMinions'])
            self.assertGreaterEqual(results[0]['overlapWindows'], 1)
            self.assertEqual(2, len(results[0]['overlapWitness']['minions']))

    def test_missing_procfs_rejects_before_child_launch(self):
        """Unsupported collectors fail before starting an expensive mutation engine."""
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            with self.assertRaisesRegex(ValueError, 'Linux procfs'):
                probe.run(['must-not-launch'], root, io.StringIO(), lambda value: None, proc=root)
