"""Linux-only activity observations for a probe on an otherwise dedicated GitHub-hosted runner.

Only exact PIT mutation-minion JVMs are counted; coverage/oracle JVMs are excluded. Samples retain
PID/start-time/counter data, never command lines. CPU progress within a shared sampling window is
observational evidence, not an instruction-level scheduling trace or whole-run memory measurement.
"""
from pathlib import Path
import os
import subprocess
import time

MINION = b'org.pitest.mutationtest.execute.MutationTestMinion'
INTERVAL = 0.25


def minions(proc: Path) -> dict:
    """Read live PIT mutation JVM identities/counters; disappearing processes are normal races."""
    result = {}
    for directory in proc.iterdir():
        if not directory.name.isdecimal():
            continue
        try:
            arguments = (directory / 'cmdline').read_bytes().split(b'\0')
            if not arguments or Path(os.fsdecode(arguments[0])).name != 'java' or MINION not in arguments:
                continue
            fields = (directory / 'stat').read_text().rsplit(')', 1)[1].split()
            if fields[0] in ('Z', 'X'):
                continue
            identity = (int(directory.name), int(fields[19]))
            ticks = int(fields[11]) + int(fields[12])
            rss = max(0, int(fields[21])) * os.sysconf('SC_PAGE_SIZE')
            result[identity] = (ticks, rss)
        except (FileNotFoundError, ProcessLookupError):
            continue
    return result


class Activity:
    """Retain bounded summary counters plus one overlap witness, not an unbounded process trace."""
    def __init__(self):
        """Initialize prior sample and interval-progress observations."""
        self.previous = {}
        self.peak_live = 0
        self.peak_active = 0
        self.peak_rss = 0
        self.samples = 0
        self.overlap_windows = 0
        self.witness = None
        self.previous_elapsed = None

    def sample(self, values: dict, elapsed: float) -> None:
        """Count progress only for the same PID/start identity in consecutive complete samples."""
        active = sorted(key for key, value in values.items()
                        if key in self.previous and value[0] > self.previous[key][0])
        self.samples += 1
        self.peak_live = max(self.peak_live, len(values))
        self.peak_active = max(self.peak_active, len(active))
        self.peak_rss = max(self.peak_rss, sum(value[1] for value in values.values()))
        if len(active) >= 2:
            self.overlap_windows += 1
            if self.witness is None:
                self.witness = {'fromElapsedSeconds': self.previous_elapsed, 'elapsedSeconds': elapsed, 'minions': [
                    {'pid': key[0], 'startTicks': key[1], 'beforeTicks': self.previous[key][0],
                     'afterTicks': values[key][0]} for key in active]}
        self.previous = values
        self.previous_elapsed = elapsed

    def result(self) -> dict:
        """Describe observation scope explicitly; RSS sums double-count shared resident pages."""
        return {'version': 1, 'kind': 'dedicated-runner-procfs', 'sampleIntervalSeconds': INTERVAL,
                'samples': self.samples, 'peakLiveMinions': self.peak_live,
                'peakProgressingMinions': self.peak_active, 'overlapWindows': self.overlap_windows,
                'peakSampledMinionRssSumBytes': self.peak_rss, 'overlapWitness': self.witness}


def run(command: list[str], cwd: Path, log, save, proc: Path = Path('/proc')) -> subprocess.CompletedProcess:
    """Observe a real probe child; collection failure preserves evidence but cannot validate overlap.

    The runner is dedicated to this workflow job; matching JVMs are scoped to that runner, not an
    inferred descendant tree (Gradle daemons may reparent). No other PIT job may share the runner.
    """
    if not (proc / 'self/stat').is_file():
        raise ValueError('Worker activity requires Linux procfs on a dedicated runner')
    observation = Activity()
    started = time.monotonic()
    error = None
    with subprocess.Popen(command, cwd=cwd, stdout=log, stderr=subprocess.STDOUT) as child:
        while True:
            if error is None:
                try:
                    observation.sample(minions(proc), round(time.monotonic() - started, 6))
                except (OSError, ValueError, IndexError) as failure:
                    error = type(failure).__name__  # Do not retain process command lines or OS payloads.
            try:
                code = child.wait(timeout=INTERVAL)
                break
            except subprocess.TimeoutExpired:
                pass
    evidence = observation.result()
    evidence['collectionError'] = error
    save(evidence)
    return subprocess.CompletedProcess(command, code)
