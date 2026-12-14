#!/usr/bin/env python3
"""Run opt-in, serial fresh-JVM loader measurements; retain every sample and process log."""
import argparse
import csv
import hashlib
import json
import os
from pathlib import Path
import platform
import statistics
import subprocess
import time


def run_arm(launch, corpus, output, repetitions=30, profile=False):
    """Run every fixed manifest family once per fresh process, with no compilation in timing."""
    java, classpath = Path(launch).read_text().splitlines()
    with (corpus / "manifest.csv").open() as stream:
        manifest = list(csv.DictReader(stream))
    for row in manifest:
        if hashlib.sha256((corpus / row["path"]).read_bytes()).hexdigest() != row["sha256"]:
            raise ValueError(f"Changed fixture bytes: {row['path']}")
    families = list(dict.fromkeys(row["family"] for row in manifest))
    output.mkdir(parents=True, exist_ok=False)
    for family in families:
        flags = ["-Xms512m", "-Xmx512m", "-XX:+UseSerialGC"]
        if profile:
            flags += [f"-XX:StartFlightRecording=filename={output / (family + '.jfr')},settings=profile,dumponexit=true"]
        command = [java, *flags, "-cp", classpath,
                   "dev.samhb.interleave.bytecode.BytecodeLoaderMeasurement", "measure",
                   str(corpus), family, str(output / family), str(repetitions)]
        conditions = {"startLoadAverage": os.getloadavg(), "repetitions": repetitions,
                      "profiled": profile, "jvmFlags": flags, "completed": False}
        process_record = output / (family + "-process.json")
        process_record.write_text(json.dumps(conditions, indent=2) + "\n")
        started = time.monotonic()
        with (output / (family + ".log")).open("w") as log:
            subprocess.run(command, stdout=log, stderr=subprocess.STDOUT, check=True, timeout=180)
        conditions.update(processWallSeconds=time.monotonic() - started, endLoadAverage=os.getloadavg(), completed=True)
        process_record.write_text(json.dumps(conditions, indent=2) + "\n")


def summarize(root):
    """Report all process medians, first-load costs and warmup trends without dropping outliers."""
    for process in sorted(root.glob("**/*-process.json")):
        if json.loads(process.read_text()).get("completed") is False:
            raise ValueError(f"Incomplete process: {process}")
    result = {}
    for path in sorted(root.glob("**/samples.csv")):
        with path.open() as stream:
            rows = list(csv.DictReader(stream))
        process = path.parent.with_name(path.parent.name + "-process.json")
        conditions = json.loads(process.read_text()) if process.is_file() else {}
        count = conditions.get("repetitions", 30)
        phases = [row.get("phase") for row in rows]
        if (conditions.get("completed") is False
                or any(None in row or any(value is None for value in row.values()) for row in rows)
                or phases[:11] != ["first"] + ["warmup"] * 10
                or count < 1 or len(phases) != 11 + count
                or any(phase != "recorded" for phase in phases[11:])
                or [int(row["index"]) for row in rows] != [0] + list(range(10)) + list(range(count))):
            raise ValueError(f"Malformed or incomplete samples: {path}")
        values = [int(row["nanos"]) for row in rows if row["phase"] == "recorded"]
        warm = [int(row["nanos"]) for row in rows if row["phase"] == "warmup"]
        result[str(path.relative_to(root))] = {
            "firstNanos": int(rows[0]["nanos"]), "medianNanos": statistics.median(values),
            "minNanos": min(values), "maxNanos": max(values),
            "earlyWarmupMedian": statistics.median(warm[:5]),
            "lateWarmupMedian": statistics.median(warm[5:]),
            "earlyRecordedMedian": statistics.median(values[:10]),
            "lateRecordedMedian": statistics.median(values[-10:]),
            "medianAllocatedBytes": statistics.median(int(row["allocatedBytes"]) for row in rows if row["phase"] == "recorded"),
            "gcCount": sum(int(row["gcCount"]) for row in rows),
            "gcMillis": sum(int(row["gcMillis"]) for row in rows),
            "outcomes": sorted({row["outcome"] for row in rows}),
        }
    return result


def compare_pairs(report):
    """Reject changed artifact/metadata/setup or rejection category/location observations."""
    pairs = {}
    baseline_paths = [path for path in report if "-baseline/" in path]
    if not baseline_paths:
        raise ValueError("Missing baseline process summaries")
    for path in baseline_paths:
        candidate = path.replace("-baseline/", "-candidate/")
        if candidate not in report or report[path]["outcomes"] != report[candidate]["outcomes"]:
            raise ValueError(f"Missing candidate or changed observable outcome: {path}")
        base, changed = report[path], report[candidate]
        pairs[path] = {"timeReductionPercent": 100 * (1 - changed["medianNanos"] / base["medianNanos"]),
                       "allocationReductionPercent": 100 * (1 - changed["medianAllocatedBytes"] / base["medianAllocatedBytes"])}
    if len(pairs) * 2 != len(report):
        raise ValueError("Unexpected unpaired process summaries")
    return pairs


def profile_stage(names):
    """Classify only stacks inside a real complete loader call; validation/formatting is excluded."""
    if "dev/samhb/interleave/bytecode/BytecodeLoader.load" not in names:
        return None
    for stage, markers in [
        ("setup", ("OpcodeExecutor.", "BytecodeState.beforeSetup")),
        ("library-analysis", ("BytecodeLibraryAnalysis.",)),
        ("hierarchy", ("BytecodeHierarchy.",)),
        ("verification", ("BytecodeVerifier.", "BytecodeAccessVerifier.", "/VerifierImpl.")),
        ("input-parsing", ("BytecodeLoader.read", "BytecodeInput.")),
        ("decoding", ("BytecodeMethod.<init>",)),
    ]:
        if any(marker in name for marker in markers for name in names):
            return stage
    return "other-admission"


def profile_summary(launch, output):
    """Retain sampled CPU/allocation attribution, never convert samples to exact phase times."""
    java = Path(launch).read_text().splitlines()[0]
    result = {}
    for path in sorted(output.glob("*.jfr")):
        data = json.loads(subprocess.check_output([
            str(Path(java).with_name("jfr")), "print", "--json", "--stack-depth", "128",
            "--events", "jdk.ExecutionSample,jdk.ObjectAllocationSample", str(path)], text=True))
        counters = {"cpuSamples": {}, "sampledAllocationBytes": {}}
        for event in data["recording"]["events"]:
            values = event["values"]
            frames = (values.get("stackTrace") or {}).get("frames", [])
            names = [frame["method"]["type"]["name"] + "." + frame["method"]["name"] for frame in frames]
            stage = profile_stage(names)
            if stage is not None:
                cpu = event["type"] == "jdk.ExecutionSample"
                counter = counters["cpuSamples" if cpu else "sampledAllocationBytes"]
                counter[stage] = counter.get(stage, 0) + (1 if cpu else values["weight"])
        result[path.stem] = counters
    return result


def main():
    """Run preliminary baseline, paired comparisons, diagnostic profiling, or summarize evidence."""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("mode", choices=["baseline", "pairs", "profile", "summary"])
    parser.add_argument("root", type=Path)
    parser.add_argument("--baseline-launch", type=Path)
    parser.add_argument("--candidate-launch", type=Path)
    args = parser.parse_args()
    corpus = args.root / "corpus"
    if args.mode != "summary":
        assert args.baseline_launch is not None
        if args.mode == "pairs":
            assert args.candidate_launch is not None
        conditions = {"platform": platform.platform(), "loadAverage": os.getloadavg(),
                      "cpuCount": os.cpu_count(), "mode": args.mode,
                      "note": "Fresh JVMs, shared OS filesystem cache. Serial, fixed 512 MiB heap. No cache flush or forced GC."}
        destination = args.root / args.mode
        destination.mkdir(exist_ok=False)
        (destination / "conditions.json").write_text(json.dumps(conditions, indent=2) + "\n")
        if args.mode == "profile":
            run_arm(args.baseline_launch, corpus, destination / "baseline", 3000, True)
            attribution = profile_summary(args.baseline_launch, destination / "baseline")
            (destination / "attribution.json").write_text(json.dumps(attribution, indent=2) + "\n")
        else:
            for pair in range(5):
                arms = [("baseline", args.baseline_launch)]
                if args.mode == "pairs":
                    arms += [("candidate", args.candidate_launch)]
                    if pair % 2:
                        arms.reverse()
                for arm, launch in arms:
                    print(f"pair={pair} arm={arm}", flush=True)
                    run_arm(launch, corpus, destination / f"pair{pair}-{arm}")
    report = summarize(args.root)
    assert report, "No measurement samples"
    (args.root / "summary.json").write_text(json.dumps(report, indent=2) + "\n")
    if args.mode == "pairs":
        paired = compare_pairs({path: value for path, value in report.items() if path.startswith("pairs/")})
        (args.root / "pairs.json").write_text(json.dumps(paired, indent=2) + "\n")
    print(f"Retained {len(report)} process summaries")


if __name__ == "__main__":
    main()
