"""Counterbalanced probe evidence tests with real Git worktrees and a fixture CI executor.

The executor substitutes the external Gradle/PIT boundary only. Literal reports/activity are test
inputs, never claimed parallel measurements. Orchestration, comparison and file checks run normally.
"""
from pathlib import Path
import copy
import os
import subprocess
import sys
import tempfile
import unittest
import xml.etree.ElementTree as ET
from unittest.mock import patch
import mutation
from test_mutation import resolved_fixture


class SeriesTest(unittest.TestCase):
    """All four trials must retain their original order, inputs, receipt and outcomes."""
    def setUp(self):
        """Create one actual clean controller repository and owned evidence directories."""
        environment = patch.dict(os.environ)
        environment.start()
        self.addCleanup(environment.stop)
        # Git owns the list of repository-local overrides; clear every path/config redirect.
        names = subprocess.check_output(['git', 'rev-parse', '--local-env-vars'], text=True).splitlines()
        for name in names:
            os.environ.pop(name, None)
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name)
        self.controller = self.root / 'controller'
        self.controller.mkdir()
        mutation.git(self.controller, 'init', '-b', 'main')
        mutation.git(self.controller, 'config', 'user.name', 'Fixture')
        mutation.git(self.controller, 'config', 'user.email', 'fixture@example.invalid')
        (self.controller / 'tools').mkdir()
        (self.controller / 'tools/mutation.py').write_text('# Fixture controller, never executed\n')
        for name in mutation.PROBE_SCOPE:
            path = self.controller / ('src/main/java/' + name.replace('.', '/') + '.java')
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text('// Fixture source, never compiled\n')
        mutation.git(self.controller, 'add', '.')
        mutation.git(self.controller, 'commit', '-m', 'fixture')
        self.revision = mutation.git(self.controller, 'rev-parse', 'HEAD')
        self.output = self.root / 'evidence/series'
        self.output.parent.mkdir()
        (self.output.parent / 'runner-capacity.txt').write_text('fixture capacity, not measured\n')
        self.calls = []
        self.fail_at = None
        self.drift_at = None

    def execute(self, checkout, revision, label, scope, output, targets, **options):
        """Replace external PIT with literal successful reports, preserving actual checkout checks."""
        mutation.check_checkout(checkout, revision)
        self.calls.append((checkout, options['threads']))
        if len(self.calls) == self.fail_at:
            raise ValueError('fixture engine failed')
        self.assertFalse((checkout / 'build').exists())
        (checkout / 'build').mkdir()
        output.mkdir()
        rows = ''.join('<mutation status="KILLED"><mutatedClass>' + name + '</mutatedClass>'
                       '<mutatedMethod>run</mutatedMethod><methodDescription>()V</methodDescription>'
                       '<mutator>Math</mutator><indexes><index>1</index></indexes>'
                       '<blocks><block>0</block></blocks></mutation>' for name in targets)
        (output / 'mutations.xml').write_text('<mutations>' + rows + '</mutations>')
        (output / 'run.log').write_text('>> Generated 4 mutations Killed 4 (100%)\n'
            '>> Mutations with no coverage 0.\nBUILD SUCCESSFUL\nCreated 4 mutation test units\n'
            '> coverage and dependency analysis : 1 second\n> run mutation analysis : 2 minutes and 3 seconds\n')
        threads = options['threads']
        activity = {'version': 1, 'kind': 'dedicated-runner-procfs', 'collectionError': None,
                    'peakProgressingMinions': threads, 'overlapWindows': threads - 1,
                    'overlapWitness': {'minions': [
                        {'pid': 20, 'startTicks': 10, 'beforeTicks': 0, 'afterTicks': 1},
                        {'pid': 21, 'startTicks': 11, 'beforeTicks': 1, 'afterTicks': 2}]} if threads == 2 else None}
        mutation.save_json(output / 'worker-activity.json', activity)
        protocol = resolved_fixture()['protocol']
        protocol.update(workerThreads=threads, artifactIsolation='process-v1',
                        childArgs=['-Dinterleave.mutationArtifacts=true', '-Xmx1024m'])
        record = {'version': 1, 'revision': revision, 'controller': self.revision, 'label': label,
                  'scope': scope, 'trial': options['trial'], 'threads': threads, 'targets': targets,
                  'complete': True, 'exit': 0, 'empty': False, 'elapsedSeconds': 20,
                  'protocol': protocol,
                  'inputs': {'production': {'A': 'same'}, 'tests': {'Test': 'same'}, 'harness': {'Agent': 'same'},
                             'mainResources': {}, 'testResources': {}, 'dependencies': [],
                             'classpathDirectories': {}, 'classpathOrder': [], 'runtimeArtifacts': {}},
                  'reportHash': mutation.fingerprint(output / 'mutations.xml'),
                  'workerActivityHash': mutation.fingerprint(output / 'worker-activity.json')}
        if len(self.calls) == self.drift_at:
            report = output / 'mutations.xml'
            report.write_text(report.read_text().replace('status="KILLED"', 'status="SURVIVED"', 1))
            record['reportHash'] = mutation.fingerprint(report)
            log = output / 'run.log';log.write_text(log.read_text().replace('4 mutations Killed 4', '4 mutations Killed 3'))
        mutation.save_json(output / 'record.json', record)
        return record

    def run_series(self):
        """Use fixture runner context; no native PIT or parallel Java execution occurs locally."""
        with patch.dict(os.environ, {'GITHUB_ACTIONS': 'true', 'GITHUB_RUN_ID': '123',
                                    'GITHUB_RUN_ATTEMPT': '1', 'GITHUB_JOB': 'probe'}), \
             patch.object(mutation, '__file__', str(self.controller / 'tools/mutation.py')):
            return mutation.run_worker_series(self.root / 'workspaces', self.revision, self.output, self.execute)

    def test_real_fresh_workspaces_and_complete_counterbalanced_comparison(self):
        """All executions use separate clean Git worktrees with fresh build directories."""
        result = self.run_series()
        self.assertEqual('worker-series-only', result['kind'])
        self.assertEqual([1, 2, 2, 1], [threads for _, threads in self.calls])
        self.assertEqual(4, len({path for path, _ in self.calls}))
        self.assertEqual({'KILLED': 4}, result['counts'])
        self.assertEqual([2, 1], result['pairs'][1]['executionOrder'])
        self.assertEqual(123, result['chronology'][0]['pitTimings']['run mutation analysis']['seconds'])
        with self.assertRaisesRegex(ValueError, 'Fresh series'):
            self.run_series()

    def test_failure_preserves_prefix_and_prevents_selecting_successes(self):
        """An engine failure leaves incomplete evidence rather than skipping to favorable trials."""
        self.fail_at = 2
        with self.assertRaisesRegex(ValueError, 'fixture engine failed'):
            self.run_series()
        self.assertEqual(2, len(self.calls))
        self.assertFalse(mutation.load_json(self.output / 'series.json')['complete'])
        self.assertTrue((self.output / 'trial-1-t1/record.json').is_file())
        with self.assertRaisesRegex(ValueError, 'did not finish'):
            mutation.compare_worker_series(self.output)

    def test_changed_outcomes_stop_before_later_trials(self):
        """A completed but semantically different second run cannot trigger favorable retries."""
        self.drift_at = 2
        with self.assertRaisesRegex(ValueError, 'identities/statuses differ'):
            self.run_series()
        self.assertEqual(2, len(self.calls))
        self.assertFalse(mutation.load_json(self.output / 'series.json')['complete'])
        self.assertTrue((self.output / 'trial-2-t2/record.json').is_file())

    def test_order_runner_input_and_capacity_changes_cannot_mix_trials(self):
        """Copied/reordered records and a changed runner receipt cannot become a paired result."""
        self.run_series()
        record_path = self.output / 'trial-3-t2/record.json'
        original = mutation.load_json(record_path)
        for field, value in [('position', 2), ('invocation', 'different'), ('job', 'other')]:
            changed = copy.deepcopy(original);changed['series'][field] = value
            mutation.save_json(record_path, changed)
            with self.assertRaisesRegex(ValueError, 'provenance differs'):
                mutation.compare_worker_series(self.output)
        mutation.save_json(record_path, original)
        plan_path = self.output / 'series.json'
        plan = mutation.load_json(plan_path)
        for order in ([1, 2, 1, 2], [True, 2, 2, 1], [1, 2]):
            mutation.save_json(plan_path, dict(plan, order=order))
            with self.assertRaisesRegex(ValueError, 'Unsupported worker series'):
                mutation.compare_worker_series(self.output)
        for receipt in (['runId', 'attempt', 'job', 'invocation'], None):
            mutation.save_json(plan_path, dict(plan, receipt=receipt))
            with self.assertRaisesRegex(ValueError, 'receipt'):
                mutation.compare_worker_series(self.output)
        mutation.save_json(plan_path, plan)
        first_path = self.output / 'trial-1-t1/record.json'
        first = mutation.load_json(first_path);changed = copy.deepcopy(first)
        changed['series']['position'] = True
        mutation.save_json(first_path, changed)
        with self.assertRaisesRegex(ValueError, 'provenance differs'):
            mutation.compare_worker_series(self.output)
        mutation.save_json(first_path, first)
        changed = copy.deepcopy(original);changed['inputs']['tests'] = {'Test': 'different'}
        mutation.save_json(record_path, changed)
        with self.assertRaisesRegex(ValueError, 'inputs'):
            mutation.compare_worker_series(self.output)
        mutation.save_json(record_path, original)
        (self.output.parent / 'runner-capacity.txt').write_text('changed')
        with self.assertRaisesRegex(ValueError, 'capacity evidence differs'):
            mutation.compare_worker_series(self.output)

    def test_missing_trial_cannot_be_omitted(self):
        """A four-position plan cannot silently become a two-run successful comparison."""
        self.run_series()
        (self.output / 'trial-4-t1/record.json').unlink()
        with self.assertRaises(OSError):
            mutation.compare_worker_series(self.output)

    def test_all_selected_populations_must_really_be_mutated(self):
        """Even identical reports cannot omit one selected class from every trial."""
        self.run_series()
        for record_path in self.output.glob('trial-*/record.json'):
            report = record_path.parent / 'mutations.xml'
            tree = ET.parse(report);tree.getroot().remove(tree.getroot()[-1]);tree.write(report)
            record = mutation.load_json(record_path);record['reportHash'] = mutation.fingerprint(report)
            mutation.save_json(record_path, record)
            log = record_path.parent / 'run.log'
            log.write_text(log.read_text().replace('4 mutations Killed 4', '3 mutations Killed 3')
                           .replace('Created 4 mutation', 'Created 3 mutation'))
        with self.assertRaisesRegex(ValueError, 'populations missing'):
            mutation.compare_worker_series(self.output)

    def test_local_and_invalid_revision_reject_before_creating_workspaces(self):
        """The new orchestrator cannot bypass the local-resource or immutable-input rules."""
        with patch.dict(os.environ, {'GITHUB_ACTIONS': 'false'}):
            with self.assertRaisesRegex(ValueError, 'CI execution only'):
                mutation.run_worker_series(self.root / 'workspaces', self.revision, self.output, self.execute)
        with patch.dict(os.environ, {'GITHUB_ACTIONS': 'true'}):
            with self.assertRaisesRegex(ValueError, 'immutable revision'):
                mutation.run_worker_series(self.root / 'workspaces', '--force', self.output, self.execute)
        self.assertFalse((self.root / 'workspaces').exists())

    def test_fixture_ignores_inherited_git_repository_overrides(self):
        """Inherited Git paths cannot redirect fixture writes into the caller's repository."""
        directory = self.controller / '.git'
        before = {name: (directory / name).read_bytes() for name in ('config', 'index', 'HEAD')}
        head = mutation.git(self.controller, 'rev-parse', 'HEAD')
        environment = dict(os.environ, GIT_DIR=str(directory), GIT_WORK_TREE=str(self.controller),
                           GIT_INDEX_FILE=str(directory / 'index'), GIT_COMMON_DIR=str(directory))
        result = subprocess.run([sys.executable, '-B', '-m', 'unittest',
            'test_mutation_series.SeriesTest.test_real_fresh_workspaces_and_complete_counterbalanced_comparison'],
            cwd=Path(__file__).resolve().parent, env=environment, text=True, capture_output=True, timeout=30)
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(before, {name: (directory / name).read_bytes() for name in before})
        self.assertEqual(head, mutation.git(self.controller, 'rev-parse', 'HEAD'))

    def test_rounded_phase_timings_and_bounds_are_not_invented_seconds(self):
        """Rounded PIT durations remain separate from total execution and subsecond bounds."""
        path = self.root / 'timings';path.mkdir()
        (path / 'run.log').write_text('> coverage and dependency analysis : < 1 second\n'
                                    '> run mutation analysis : 1 hour, 2 minutes and 3 seconds\n')
        result = mutation.probe_timings(path)
        self.assertIsNone(result['coverage and dependency analysis']['seconds'])
        self.assertEqual(3723, result['run mutation analysis']['seconds'])
        for invalid in ('3.5 seconds', '1 minute and 2 minutes', 'tomorrow'):
            (path / 'run.log').write_text('> coverage and dependency analysis : 1 second\n'
                                        '> run mutation analysis : ' + invalid + '\n')
            with self.assertRaises(ValueError):
                mutation.probe_timings(path)
        (path / 'run.log').write_text('> run mutation analysis : 3 seconds\n')
        with self.assertRaisesRegex(ValueError, 'phase timings'):
            mutation.probe_timings(path)
