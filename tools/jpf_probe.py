"""Pinned, bounded JPF compiler probes and exact Interleave outcome comparison (Spec101).

Requires explicitly supplied, already installed toolchains and an already built pinned JPF checkout.
Never downloads dependencies, edits global configuration or host-executes an interpreted fixture.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys

INPUTS = Path(__file__).resolve().parent / 'jpf'


class Blocked(RuntimeError):
    """An unavailable external toolchain or bounded process prevents comparison acceptance."""


def checked(condition: bool, message: str) -> None:
    """Reject a failed semantic/provenance assertion without silently claiming compatibility."""
    if not condition:
        raise ValueError(message)


def digest(path: Path) -> str:
    """Authenticate one actual input or generated class file by SHA256."""
    return hashlib.sha256(path.read_bytes()).hexdigest()


def class_file_major(path: Path) -> int:
    """Read the real generated class header for provenance; this is not a bytecode validator."""
    header = path.read_bytes()[:8]
    checked(len(header) == 8 and header[:4] == b'\xca\xfe\xba\xbe', 'Generated probe lacks a class-file header')
    return int.from_bytes(header[6:8], 'big')


def run(command: list[str], log: Path, timeout: int, *, stdout_only: bool = False) -> tuple[int, str]:
    """Bound one process and log both streams; keep stdout separate when it carries JSON data."""
    try:
        result = subprocess.run(command, capture_output=True, text=True, timeout=timeout, check=False)
    except subprocess.TimeoutExpired as error:
        output = b''.join(value.encode() if isinstance(value, str) else value or b''
                          for value in (error.stdout, error.stderr))
        log.write_bytes(output)
        raise Blocked(f'Process exceeded {timeout}s; see {log.name}') from error
    text = result.stdout + result.stderr
    log.write_text(text)
    return result.returncode, result.stdout if stdout_only else text


def java_major(output: str) -> int:
    """Read a modern java/javac major from real tool output, rejecting unknown formats."""
    match = re.search(r'(?:version\s+"|javac\s+)(\d+)', output)
    if not match:
        raise Blocked('Cannot identify supplied Java toolchain')
    return int(match.group(1))


def classpath_inputs(classpath: str) -> list[dict]:
    """Record actual checker class/jar bytes so a later candidate rerun has explicit provenance."""
    entries = []
    for name in classpath.split(os.pathsep):
        path = Path(name).expanduser().resolve()
        if path.is_dir():
            files = {str(file.relative_to(path)): digest(file) for file in sorted(path.rglob('*.class'))}
            checked(bool(files), 'Checker class directory is empty')
            entries.append({'path': str(path), 'classes': files})
        elif path.is_file():
            entries.append({'path': str(path), 'sha256': digest(path)})
        else:
            raise Blocked('Checker classpath entry is unavailable: ' + str(path))
    return entries


def verify_classpath_unchanged(classpath: str, before: list[dict]) -> None:
    """Reject detected checker rebuilds before retaining accepted comparison evidence.

    Supplied inputs must remain immutable during the experiment. This end check catches accidental
    rebuilds; it does not claim protection against adversarial replacement and restoration races.
    """
    if classpath_inputs(classpath) != before:
        raise Blocked('Checker inputs changed during the experiment; rerun against immutable inputs')


def search_completed(text: str) -> bool:
    """Require a finished JPF search with zero constraints, rather than trusting exit code zero."""
    return 'search finished:' in text and re.search(r'constraints=0\b', text) is not None


def probe_accepted(name: str, text: str) -> bool:
    """Distinguish an expected assertion negative control from unsupported/runtime failures."""
    if not search_completed(text):
        return False
    errors = re.findall(r'^error #\d+: ([^ ]+) "([^\n]*)', text, re.M)
    if name == 'AssertionProbe':
        return bool(errors) and all(kind == 'gov.nasa.jpf.vm.NoUncaughtExceptionsProperty'
                                    and 'java.lang.AssertionError: expected-probe-assertion' in message
                                    for kind, message in errors)
    return not errors and 'no errors detected' in text


def require_probes(rows: list[dict], common_release: int) -> None:
    """Block an unavailable common runtime, reject other failures and retain all diagnostic rows."""
    checked(bool(rows), 'Required compiler probes are missing')
    floor = next((row for row in rows if row['release'] == common_release and row['probe'] == 'VersionProbe'), None)
    checked(floor is not None, 'Required common-release VersionProbe is missing')
    if not floor['accepted']:
        raise Blocked('Pinned JPF cannot execute the selected common release >=17')
    failed = [str(row['release']) + ':' + row['probe'] for row in rows if not row['accepted']]
    checked(not failed, 'Required compiler probes failed: ' + ', '.join(failed))


def wait_graphs(text: str) -> list[list[list[int]]]:
    """Normalize named actor waits from real JPF deadlock snapshots, excluding the main joiner."""
    graphs = set()
    for snapshot in re.findall(r'={10,} snapshot #\d+\n(.*?)(?=\n={10,}|\Z)', text, re.S):
        actors = {}
        for block in re.split(r'\n(?=thread )', snapshot.strip()):
            actor = re.match(r'thread [^\n]*name:actor([01]),', block)
            if not actor:
                continue
            owned = re.search(r'owned locks:([^\n]*)', block)
            blocked = re.search(r'blocked on: ([^\s]+)', block)
            actors[int(actor.group(1))] = (
                re.findall(r'[\w.$]+@[0-9a-f]+', owned.group(1)) if owned else [],
                blocked.group(1) if blocked else None,
            )
        owners = {lock: actor for actor, (locks, _) in actors.items() for lock in locks}
        graph = tuple(sorted((actor, owners[lock]) for actor, (_, lock) in actors.items() if lock in owners))
        if graph:
            graphs.add(graph)
    return [[list(edge) for edge in graph] for graph in sorted(graphs)]


COMPARISONS = {
    'lost-update': {'final_values': [1, 2], 'completed': True, 'false_checks': ['Fixture.valid()Z'], 'wait_graphs': [], 'check_error': 'lost-update'},
    'deadlock': {'final_values': [], 'completed': True, 'false_checks': [], 'wait_graphs': [[[0, 1], [1, 0]]], 'check_error': None},
    'guarded-increment': {'final_values': [2], 'completed': True, 'false_checks': [], 'wait_graphs': [], 'check_error': None},
    'write-write-race': {'final_values': [1, 2], 'completed': True, 'false_checks': [], 'wait_graphs': [], 'check_error': None},
    'message-passing': {'final_values': [0, 42], 'completed': True, 'false_checks': [], 'wait_graphs': [], 'check_error': None},
    'dekker-sc': {'final_values': [0, 1], 'completed': True, 'false_checks': [], 'wait_graphs': [], 'check_error': None},
    'peterson-sc': {'final_values': [0, 1], 'completed': True, 'false_checks': [], 'wait_graphs': [], 'check_error': None},
    'reentrant-lock': {'final_values': [2], 'completed': True, 'false_checks': [], 'wait_graphs': [], 'check_error': None},
    'clinit-lock-deadlock': {'final_values': [], 'completed': True, 'false_checks': [], 'wait_graphs': [[[0, 1], [1, 0]]], 'check_error': None},
    'clinit-guarded-counter': {'final_values': [2], 'completed': True, 'false_checks': [], 'wait_graphs': [], 'check_error': None},
    'array-slot-race': {'final_values': [1, 2], 'completed': True, 'false_checks': ['Fixture.valid()Z'], 'wait_graphs': [], 'check_error': 'array-slot-race'},
    'volatile-flag': {'final_values': [0, 7], 'completed': True, 'false_checks': [], 'wait_graphs': [], 'check_error': None},
}


def expected_observation(name: str) -> dict:
    """Return the normalized expected outcome contract for one registered comparison fixture."""
    spec = COMPARISONS[name]
    return {k: spec[k] for k in ('final_values', 'completed', 'false_checks', 'wait_graphs')}


def normalize_jpf(name: str, text: str) -> dict:
    """Project genuine complete JPF outputs to the common actor/property observation vocabulary."""
    checked(search_completed(text), 'JPF search stopped or lacks completion/constraint evidence')
    spec = COMPARISONS[name]
    is_deadlock = bool(spec['wait_graphs'])
    check_error = spec['check_error']
    errors = re.findall(r'^error #\d+: ([^ ]+) "([^\n]*)', text, re.M)
    if check_error is not None:
        checked(all(kind == 'gov.nasa.jpf.vm.NoUncaughtExceptionsProperty' for kind, _ in errors),
                'Unexpected JPF failure class')
        checked(all(f'AssertionError: {check_error}' in message for _, message in errors),
                'Unexpected JPF exception')
    elif is_deadlock:
        checked(all(kind == 'gov.nasa.jpf.vm.NotDeadlockedProperty' for kind, _ in errors),
                'Unexpected JPF failure class')
    else:
        checked(not errors, 'Unexpected JPF failure class')
    values = sorted({int(value) for value in re.findall(r'NORMALIZED:FINAL:(-?\d+)', text)})
    completed = ('NORMALIZED:COMPLETED' in text if is_deadlock
                 else f'NORMALIZED:FINAL:{max(spec["final_values"])}' in text if check_error is not None
                 else bool(values))
    return {
        'final_values': values,
        'completed': completed,
        'false_checks': list(spec['false_checks']) if check_error is not None and errors else [],
        'wait_graphs': wait_graphs(text) if is_deadlock else [],
    }


def normalize_interleave(name: str, data: dict) -> dict:
    """Project exact interpreter evidence, rejecting missing/approximate/incomplete observations."""
    checked(data.get('storeType') == 'EXACT', 'Cross-tool reference must use exact storage')
    checked(not data.get('limitExceeded') and not data.get('incompleteTraces'), 'Interleave comparison is incomplete')
    spec = COMPARISONS[name]
    tracks_value = bool(spec['final_values'])
    passing_value = max(spec['final_values']) if spec['check_error'] is not None else None
    values, checks, graphs = set(), set(), set()
    for bucket in ('completedTraces', 'failingTraces', 'deadlockedTraces'):
        for trace in data.get(bucket, []):
            evidence = trace['bytecodeEvidence']
            if tracks_value:
                fields = [value for key, value in evidence['snapshots'][-1]['fields'].items()
                          if key.endswith('.Fixture.value:I')]
                checked(len(fields) == 1 and fields[0]['type'] == 'INT', 'Missing typed final counter')
                value = int(fields[0]['raw'])
                if passing_value is not None:
                    checked((bucket == 'completedTraces' and value == passing_value)
                            or (bucket == 'failingTraces' and value != passing_value),
                            'Unexpected outcome/value association for ' + name)
                values.add(value)
            if bucket == 'failingTraces':
                terminal = evidence['terminal']
                checked(terminal['kind'] == 'CHECK_FALSE', 'Unexpected interpreted runtime fault')
                method = terminal['check']['check']
                checks.add(method['owner'] + '.' + method['name'] + method['descriptor'])
            if bucket == 'deadlockedTraces':
                graphs.add(tuple(sorted((wait['actor'], wait['owner']) for wait in evidence['terminal']['waits'])))
    return {'final_values': sorted(values), 'completed': bool(data.get('completedTraces')),
            'false_checks': sorted(checks), 'wait_graphs': [[list(edge) for edge in graph] for graph in sorted(graphs)]}


def experiment(args: argparse.Namespace, report: dict) -> None:
    """Verify provenance, probe compiler releases, then compare identical release17 actor bytecodes."""
    manifest = json.loads((INPUTS / 'manifest.json').read_text())
    report['manifest'] = manifest
    report['interleave_classpath'] = classpath_inputs(args.interleave_classpath)
    timeout = manifest['process_timeout_seconds']
    revision_status, revision = run(['git', '-C', str(args.jpf_home), 'rev-parse', 'HEAD'], args.output / 'jpf-revision.log', timeout)
    if revision_status or revision.strip() != manifest['jpf_revision']:
        raise Blocked('Supplied JPF checkout does not match the pinned revision')
    status, _ = run(['git', '-C', str(args.jpf_home), 'diff', '--exit-code', 'HEAD'], args.output / 'jpf-dirty.log', timeout)
    if status:
        raise Blocked('Pinned JPF tracked sources are modified')
    tool_versions = {}
    for name, home, binary, major in [('jpf', args.jdk_home, 'java', manifest['jpf_host_java_major']),
                                      ('compiler', args.compiler_home, 'javac', manifest['compiler_java_major'])]:
        status, output = run([str(home / 'bin' / binary), '-version'], args.output / (name + '-version.log'), timeout)
        if status or java_major(output) != major:
            raise Blocked(f'{name} toolchain must have major {major}')
        tool_versions[name] = output.strip()
    report['tool_versions'] = tool_versions
    report['jpf_jars'] = {name: digest(args.jpf_home / 'build' / name) for name in ('RunJPF.jar', 'jpf.jar', 'jpf-classes.jar')}
    site = args.output / 'site.properties'
    site.write_text('jpf-core = ' + str(args.jpf_home) + '\nextensions = ${jpf-core}\n')

    def invoke(target: str, classes: Path, log: Path) -> tuple[int, str]:
        """Execute one bounded target through the pinned JPF VM and explicit owned configuration."""
        command = [str(args.jdk_home / 'bin/java'), f'-Xmx{manifest["max_heap_mib"]}m', '-ea', '-jar', str(args.jpf_home / 'build/RunJPF.jar'),
                   str(INPUTS / 'comparison.jpf'), '+site=' + str(site), '+classpath=' + str(classes), '+target=' + target]
        status, text = run(command, log, timeout)
        checked(manifest['jpf_revision'] in text, 'JPF runtime does not report the pinned revision')
        return status, text

    report['probes'] = []
    for release in manifest['probe_releases']:
        classes = args.output / ('probes-' + str(release))
        classes.mkdir(exist_ok=True)
        sources = sorted(path for path in (INPUTS / 'probes').glob('*.java') if release >= 21 or path.stem != 'PatternSwitchProbe')
        status, _ = run([str(args.compiler_home / 'bin/javac'), '--release', str(release), '-g', '-d', str(classes),
                         *map(str, sources)], args.output / ('compile-' + str(release) + '.log'), timeout)
        if status:
            raise Blocked(f'Compiler cannot produce requested release {release}')
        for source in sources:
            major = class_file_major(classes / (source.stem + '.class'))
            checked(major == {17: 61, 21: 65, 26: 70}[release], 'Compiler did not emit the requested class version')
            status, text = invoke(source.stem, classes, args.output / (source.stem + '-' + str(release) + '.log'))
            accepted = status == 0 and probe_accepted(source.stem, text)
            assertion = source.stem == 'AssertionProbe' and accepted
            report['probes'].append({'release': release, 'major': major, 'probe': source.stem, 'accepted': accepted,
                                     'expected_assertion': assertion, 'class_sha256': digest(classes / (source.stem + '.class'))})
    require_probes(report['probes'], manifest['common_release'])
    report['comparisons'] = []
    adapter = args.output / 'adapter'
    adapter.mkdir(exist_ok=True)
    status, _ = run([str(args.compiler_home / 'bin/javac'), '-cp', args.interleave_classpath, '-d', str(adapter),
                     str(INPUTS / 'CompareInterleave.java')], args.output / 'compile-adapter.log', timeout)
    if status:
        raise Blocked('Interleave public API classes unavailable for the comparison adapter')
    for name in COMPARISONS:
        classes = args.output / name
        classes.mkdir(exist_ok=True)
        status, _ = run([str(args.compiler_home / 'bin/javac'), '--release', str(manifest['common_release']), '-g',
                         '-cp', args.interleave_classpath, '-d', str(classes),
                         *map(str, sorted((INPUTS / 'comparison' / name).glob('*.java')))], args.output / (name + '-compile.log'), timeout)
        checked(status == 0, 'Common fixture compilation failed')
        checked(class_file_major(classes / 'Fixture.class') == 61, 'Common fixture is not Java17 bytecode')
        jpf_status, text = invoke('JpfMain', classes, args.output / (name + '-jpf.log'))
        checked(jpf_status == 0, 'JPF comparison process failed')
        status, raw = run([str(args.compiler_home / 'bin/java'), f'-Xmx{manifest["max_heap_mib"]}m', '-cp', str(adapter) + os.pathsep + args.interleave_classpath,
                           'CompareInterleave', str(classes)], args.output / (name + '-interleave.log'), manifest['comparison_timeout_seconds'], stdout_only=True)
        checked(status == 0, 'Interleave comparison process failed')
        expected = expected_observation(name)
        jpf, interleave = normalize_jpf(name, text), normalize_interleave(name, json.loads(raw))
        checked(jpf == interleave == expected, 'Normalized common observations diverged or lost an expected outcome')
        report['comparisons'].append({'fixture': name, 'fixture_class_sha256': digest(classes / 'Fixture.class'),
                                       'jpf': jpf, 'interleave': interleave})

    verify_classpath_unchanged(args.interleave_classpath, report['interleave_classpath'])
    checked(report['jpf_jars'] == {name: digest(args.jpf_home / 'build' / name) for name in report['jpf_jars']},
            'JPF jars changed during the experiment')
    report['checker_inputs_verified_unchanged'] = True


def main() -> int:
    """Run an explicit local experiment and always retain an honest accepted/blocked/failed record."""
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ('jpf-home', 'jdk-home', 'compiler-home', 'output'):
        parser.add_argument('--' + name, type=Path, required=True)
    parser.add_argument('--interleave-classpath', required=True)
    args = parser.parse_args()
    for name in ('jpf_home', 'jdk_home', 'compiler_home', 'output'):
        setattr(args, name, getattr(args, name).expanduser().resolve())
    args.interleave_classpath = os.pathsep.join(str(Path(name).expanduser().resolve())
                                               for name in args.interleave_classpath.split(os.pathsep))
    args.output.mkdir(parents=True, exist_ok=True)
    report = {'status': 'pending', 'harness_sha256': digest(Path(__file__)),
              'input_sources': {str(path.relative_to(INPUTS)): digest(path) for path in sorted(INPUTS.rglob('*')) if path.is_file()}}
    try:
        experiment(args, report)
        report['status'] = 'accepted'
        code = 0
    except (Blocked, OSError) as error:
        report.update(status='blocked', reason=str(error))
        code = 2
    except (ValueError, KeyError, StopIteration) as error:
        report.update(status='failed', reason=str(error))
        code = 1
    (args.output / 'comparison.json').write_text(json.dumps(report, indent=2) + '\n')
    print(json.dumps({'status': report['status'], 'reason': report.get('reason'), 'record': str(args.output / 'comparison.json')}))
    return code


if __name__ == '__main__':
    sys.exit(main())
