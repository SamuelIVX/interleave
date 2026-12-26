"""Small normalization/provenance regressions; synthetic text here is not execution evidence."""
import contextlib
import copy
import io
import json
import sys
from pathlib import Path
import tempfile
import unittest
from unittest import mock

import jpf_probe as probe


class JpfProbeTest(unittest.TestCase):
    """Check honest completion, logical check identity and actor-only deadlock normalization."""

    def test_json_stdout_keeps_stderr_in_diagnostics(self):
        """A harmless stderr diagnostic must not corrupt the adapter's JSON data stream."""
        with tempfile.TemporaryDirectory() as root:
            log = Path(root) / 'adapter.log'
            code, text = probe.run([sys.executable, '-c',
                                   'import sys;print("{\\"ok\\":true}");print("diagnostic",file=sys.stderr)'],
                                  log, 5, stdout_only=True)
            self.assertEqual(0, code)
            self.assertEqual({'ok': True}, json.loads(text))
            self.assertIn('diagnostic', log.read_text())

    def test_changed_checker_inputs_block_evidence(self):
        """Rebuilding a supplied checker class invalidates the previously captured provenance."""
        with tempfile.TemporaryDirectory() as root:
            path = Path(root) / 'Checker.class'
            path.write_bytes(b'synthetic-before')
            before = probe.classpath_inputs(root)
            path.write_bytes(b'synthetic-after')
            with self.assertRaises(probe.Blocked):
                probe.verify_classpath_unchanged(root, before)

    def test_toolchain_and_pin_are_explicit(self):
        """Unknown tool versions and absent checker inputs cannot receive provenance credit."""
        self.assertEqual(17, probe.java_major('openjdk version "17.0.21.1"'))
        self.assertEqual(26, probe.java_major('javac 26.0.2.1'))
        with self.assertRaises(probe.Blocked):
            probe.java_major('unidentified tool')
        with tempfile.TemporaryDirectory() as root:
            with self.assertRaises(probe.Blocked):
                probe.classpath_inputs(str(Path(root) / 'missing'))
            header = Path(root) / 'synthetic-header.class'
            header.write_bytes(bytes.fromhex('cafebabe0000003d'))
            self.assertEqual(61, probe.class_file_major(header))
            header.write_bytes(b'notaclass')
            with self.assertRaises(ValueError):
                probe.class_file_major(header)
        manifest = json.loads((probe.INPUTS / 'manifest.json').read_text())
        self.assertEqual('6964d9b27065a778b988ebf619e8c66b9a797ec5', manifest['jpf_revision'])
        self.assertEqual(17, manifest['common_release'])
        self.assertEqual([17, 21, 26], manifest['probe_releases'])

    def test_lost_update_requires_complete_search_and_expected_failure(self):
        """Exit-code-like text alone does not prove a finished or semantically comparable search."""
        text = '''NORMALIZED:FINAL:2
NORMALIZED:FINAL:1
error #1: gov.nasa.jpf.vm.NoUncaughtExceptionsProperty "java.lang.AssertionError: lost-update"
search: maxDepth=64,constraints=0
search finished: synthetic
'''
        self.assertEqual({'final_values': [1, 2], 'completed': True,
                          'false_checks': ['Fixture.valid()Z'], 'wait_graphs': []},
                         probe.normalize_jpf('lost-update', text))
        for invalid in (text.replace('constraints=0', 'constraints=1'),
                        text.replace('search finished:', 'aborted:'),
                        text.replace('AssertionError: lost-update', 'NullPointerException: unexpected')):
            with self.assertRaises(ValueError):
                probe.normalize_jpf('lost-update', invalid)

    def test_all_required_probes_must_pass(self):
        """A non-floor failure rejects otherwise successful probes and comparison observations."""
        rows = [{'release': 17, 'probe': 'VersionProbe', 'accepted': True},
                {'release': 26, 'probe': 'RecordProbe', 'accepted': False}]
        before = copy.deepcopy(rows)
        with self.assertRaisesRegex(ValueError, 'RecordProbe'):
            probe.require_probes(rows, 17)
        self.assertEqual(before, rows, 'Failed rows remain available for diagnostics')
        rows[1]['accepted'] = True
        probe.require_probes(rows, 17)
        with self.assertRaisesRegex(ValueError, 'compiler probes are missing'):
            probe.require_probes([], 17)
        with self.assertRaisesRegex(ValueError, 'common-release VersionProbe is missing'):
            probe.require_probes([rows[1]], 17)

    def test_main_classifies_rejected_required_probes(self):
        """Run real orchestration/status publication with only external process IO simulated."""
        manifest = json.loads((probe.INPUTS / 'manifest.json').read_text())
        for rejected, expected_status, expected_code in ((('VersionProbe', 17), 'blocked', 2),
                                                         (('RecordProbe', 26), 'failed', 1)):
            with self.subTest(rejected=rejected), tempfile.TemporaryDirectory() as root:
                root = Path(root)
                jpf = root / 'jpf'
                (jpf / 'build').mkdir(parents=True)
                for name in ('RunJPF.jar', 'jpf.jar', 'jpf-classes.jar'):
                    (jpf / 'build' / name).write_bytes(b'synthetic-external-jar')
                checker = root / 'checker'
                checker.mkdir()
                (checker / 'Checker.class').write_bytes(b'synthetic-checker-input')
                output = root / 'report'

                def external(command, log, timeout, *, stdout_only=False):
                    """Supply bounded tool responses and synthetic compiler headers at the IO seam."""
                    if command[0] == 'git':
                        text = manifest['jpf_revision'] if command[-1] == 'HEAD' and 'rev-parse' in command else ''
                    elif '-version' in command:
                        text = 'javac 26.0.2.1' if command[0].endswith('javac') else 'openjdk version "17.0.21.1"'
                    elif '--release' in command:
                        release = int(command[command.index('--release') + 1])
                        classes = Path(command[command.index('-d') + 1])
                        for source in (Path(value) for value in command if value.endswith('.java')):
                            (classes / (source.stem + '.class')).write_bytes(bytes.fromhex('cafebabe0000')
                                + {17: 61, 21: 65, 26: 70}[release].to_bytes(2, 'big'))
                        text = ''
                    else:
                        target = next(value.removeprefix('+target=') for value in command if value.startswith('+target='))
                        classes = Path(next(value.removeprefix('+classpath=') for value in command if value.startswith('+classpath=')))
                        release = int(classes.name.removeprefix('probes-'))
                        constraints = 1 if (target, release) == rejected else 0
                        text = manifest['jpf_revision'] + '\nsearch finished: synthetic\nconstraints=' + str(constraints) + '\n'
                        text += ('error #1: gov.nasa.jpf.vm.NoUncaughtExceptionsProperty "java.lang.AssertionError: expected-probe-assertion"\n'
                                 if target == 'AssertionProbe' else 'no errors detected\n')
                    log.write_text(text)
                    return 0, text

                argv = ['jpf_probe', '--jpf-home', str(jpf), '--jdk-home', str(root / 'jdk'),
                        '--compiler-home', str(root / 'compiler'), '--interleave-classpath', str(checker),
                        '--output', str(output)]
                with mock.patch.object(sys, 'argv', argv), mock.patch.object(probe, 'run', side_effect=external), \
                        contextlib.redirect_stdout(io.StringIO()) as printed:
                    code = probe.main()
                report = json.loads((output / 'comparison.json').read_text())
                self.assertEqual(expected_code, code)
                self.assertEqual(expected_status, report['status'])
                self.assertEqual(expected_status, json.loads(printed.getvalue())['status'])
                self.assertTrue(report['reason'])
                self.assertEqual(26, len(report['probes']), 'All probe diagnostics remain recorded')
                self.assertEqual(1, sum(not row['accepted'] for row in report['probes']))

    def test_lost_update_rejects_exchanged_terminal_values(self):
        """Matching aggregate values cannot conceal a false-check/completion value swap."""
        def trace(value, kind):
            """Build one typed terminal observation without invoking a JVM."""
            return {'bytecodeEvidence': {'snapshots': [{'fields': {
                'setup:0.Fixture.value:I': {'type': 'INT', 'raw': str(value)}}}],
                'terminal': {'kind': kind, 'check': {'check': {
                    'owner': 'Fixture', 'name': 'valid', 'descriptor': '()Z'}}}}}
        data = {'storeType': 'EXACT', 'completedTraces': [trace(2, 'COMPLETED')],
                'failingTraces': [trace(1, 'CHECK_FALSE')], 'deadlockedTraces': []}
        self.assertEqual([1, 2], probe.normalize_interleave('lost-update', data)['final_values'])
        swapped = copy.deepcopy(data)
        swapped['completedTraces'][0]['bytecodeEvidence']['snapshots'][-1]['fields']['setup:0.Fixture.value:I']['raw'] = '1'
        swapped['failingTraces'][0]['bytecodeEvidence']['snapshots'][-1]['fields']['setup:0.Fixture.value:I']['raw'] = '2'
        with self.assertRaisesRegex(ValueError, 'outcome/value'):
            probe.normalize_interleave('lost-update', swapped)

    def test_deadlock_maps_owners_and_excludes_main_joiner(self):
        """Two duplicate concrete snapshots yield one actor cycle, independent of raw monitor IDs."""
        snapshot = '''====================================================== snapshot #1
thread java.lang.Thread:{id:0,name:main,status:WAITING}
  waiting on: JpfMain$Actor0@20b
thread JpfMain$Actor0:{id:1,name:actor0,status:BLOCKED}
  owned locks:java.lang.Object@206
  blocked on: java.lang.Object@207
thread JpfMain$Actor1:{id:2,name:actor1,status:BLOCKED}
  owned locks:java.lang.Object@207
  blocked on: java.lang.Object@206

====================================================== statistics
'''
        self.assertEqual([[[0, 1], [1, 0]]], probe.wait_graphs(snapshot + snapshot))
        self.assertEqual([], probe.wait_graphs('thread java.lang.Thread:{id:0,name:main,status:WAITING}'))

    def test_expected_assertion_does_not_hide_an_unrelated_failure(self):
        """A mixed failure population cannot earn compiler-probe compatibility credit."""
        text = '''error #1: gov.nasa.jpf.vm.NoUncaughtExceptionsProperty "java.lang.AssertionError: expected-probe-assertion"
search: maxDepth=3,constraints=0
search finished: synthetic
'''
        self.assertTrue(probe.probe_accepted('AssertionProbe', text))
        self.assertFalse(probe.probe_accepted('VersionProbe', text))
        self.assertFalse(probe.probe_accepted('AssertionProbe', text +
            'error #2: gov.nasa.jpf.vm.NoUncaughtExceptionsProperty "java.lang.NullPointerException: unrelated"\n'))

    def test_interleave_preserves_real_check_and_wait_identities(self):
        """Normalize narrow typed observations while rejecting approximation and incomplete runs."""
        trace = {'bytecodeEvidence': {'snapshots': [{'fields': {'setup:0.Fixture.value:I': {'type': 'INT', 'raw': '1'}}}],
                                     'terminal': {'kind': 'CHECK_FALSE', 'check': {'check': {'owner': 'Fixture', 'name': 'valid', 'descriptor': '()Z'}}}}}
        data = {'storeType': 'EXACT', 'limitExceeded': False, 'completedTraces': [],
                'failingTraces': [trace], 'deadlockedTraces': [], 'incompleteTraces': []}
        self.assertEqual({'final_values': [1], 'completed': False, 'false_checks': ['Fixture.valid()Z'], 'wait_graphs': []},
                         probe.normalize_interleave('lost-update', data))
        with self.assertRaises(ValueError):
            probe.normalize_interleave('lost-update', dict(data, storeType='BITSTATE'))
        with self.assertRaises(ValueError):
            probe.normalize_interleave('lost-update', dict(data, limitExceeded=True))

    def test_expanded_comparisons_table_matches_fixtures(self):
        """Every registered comparison fixture has Fixture.java and JpfMain.java and normalizes cleanly."""
        self.assertEqual(12, len(probe.COMPARISONS))
        comp_root = probe.INPUTS / 'comparison'
        actual_dirs = sorted(p.name for p in comp_root.iterdir() if p.is_dir())
        self.assertEqual(sorted(probe.COMPARISONS.keys()), actual_dirs)
        for name in probe.COMPARISONS:
            self.assertTrue((comp_root / name / 'Fixture.java').is_file(), name)
            self.assertTrue((comp_root / name / 'JpfMain.java').is_file(), name)
        guarded_jpf = 'NORMALIZED:FINAL:2\nsearch: maxDepth=64,constraints=0\nsearch finished: synthetic\n'
        self.assertEqual(probe.expected_observation('guarded-increment'),
                         probe.normalize_jpf('guarded-increment', guarded_jpf))
        with self.assertRaises(ValueError):
            probe.normalize_jpf('guarded-increment',
                                guarded_jpf + 'error #1: gov.nasa.jpf.vm.NoUncaughtExceptionsProperty "boom"\n')
        arr_jpf = ('NORMALIZED:FINAL:2\nNORMALIZED:FINAL:1\n'
                   'error #1: gov.nasa.jpf.vm.NoUncaughtExceptionsProperty "java.lang.AssertionError: array-slot-race"\n'
                   'search: maxDepth=64,constraints=0\nsearch finished: synthetic\n')
        self.assertEqual(probe.expected_observation('array-slot-race'),
                         probe.normalize_jpf('array-slot-race', arr_jpf))


if __name__ == '__main__':
    unittest.main()
