"""Profile migration must never masquerade as paired acceptance or weaken normal planning."""
import copy
import shutil
import unittest
from pathlib import Path
import mutation
import test_mutation


class TransitionTest(unittest.TestCase):
    """Reuse complete file-backed evidence, corrupting one migration obligation at a time."""

    def setUp(self):
        """Prepare two successful preflights differing only in harness bytes."""
        self.fixture = test_mutation.AggregateTest('test_aggregate_sums_raw_counts_and_requires_both_baseline_checks')
        self.fixture.setUp()
        self.addCleanup(self.fixture.doCleanups)
        self.intent = {'version': 1, 'kind': 'harness-only', 'base': 'a' * 40,
                       'reason': 'Bound reproduced CLI argument-counter cycles'}
        record = self.fixture.records['candidate']
        record['inputs']['harness'] = {'Agent': 'new'}
        record['protocol']['harness'] = {'Agent': 'new'}
        mutation.save_json(self.fixture.reports / 'candidate-build/record.json', record)
        self.fixture.write_run('candidate', 'default', 'all', [self.fixture.default])

    def plan(self):
        """Construct a real candidate-only plan from the fixture class inventories."""
        f = self.fixture
        return mutation.make_transition_plan('a' * 40, 'b' * 40,
            f.reports / 'baseline-build/classes', f.reports / 'candidate-build/classes',
            f.records['baseline'], f.records['candidate'], self.intent)

    def test_transition_is_candidate_only_and_normal_pair_still_rejects(self):
        """An explicit migration does not relax ordinary protocol equality."""
        plan = self.plan()
        self.assertEqual({'candidate'}, set(plan['revisions']))
        self.assertEqual('harness-profile-transition', plan['purpose'])
        self.assertEqual(4, len(mutation.expected_jobs(plan)))
        self.assertEqual({'candidate'}, {job['label'] for job in mutation.expected_jobs(plan)})
        f = self.fixture
        with self.assertRaisesRegex(ValueError, 'protocols differ'):
            mutation.make_plan('a' * 40, 'b' * 40, f.reports / 'baseline-build/classes',
                f.reports / 'candidate-build/classes', f.records['baseline'], f.records['candidate'])

    def populate(self, plan):
        """Replace old pair analyses with exactly the four planned fresh candidate assignments."""
        f = self.fixture
        for path in f.reports.glob('*-affected-*'):
            shutil.rmtree(path)
        for job in mutation.expected_jobs(plan):
            f.write_run(job['label'], 'affected', job['shard'], job['classes'])

    def test_complete_transition_census_is_explicitly_noncomparative(self):
        """Full candidate coverage retains both preflights but creates no baseline affected aggregate."""
        plan = self.plan()
        self.populate(plan)
        aggregates = mutation.validate_plan(plan, self.fixture.reports)
        self.assertEqual({'candidate'}, set(aggregates))
        self.assertEqual({'KILLED': 2}, aggregates['candidate']['counts'])
        report = mutation.profile_transition_report(plan, aggregates['candidate'])
        self.assertIs(False, report['pairedAcceptance'])
        self.assertIs(False, report['calibrationAccepted'])
        self.assertIsNone(report['inheritedKillsPreserved'])
        for field in ('purpose', 'controller', 'protocol', 'version'):
            bad = copy.deepcopy(aggregates['candidate'])
            bad.pop(field)
            with self.subTest(field=field), self.assertRaises(ValueError):
                mutation.profile_transition_report(plan, bad)

    def test_transition_rejects_other_profile_changes_and_unnecessary_bypass(self):
        """Operators, tests, JVM settings and worker policy cannot change under the harness exception."""
        f = self.fixture
        for field, value in [('childArgs', ['-Xmx2048m']), ('settings', {}), ('workerThreads', 2), ('features', ['-ANY'])]:
            original = copy.deepcopy(f.records['candidate']['protocol'])
            f.records['candidate']['protocol'][field] = value
            with self.subTest(field=field), self.assertRaises(ValueError):
                self.plan()
            f.records['candidate']['protocol'] = original
        for bad in [dict(self.intent, base='c' * 40), dict(self.intent, version=True),
                    dict(self.intent, reason=''), dict(self.intent, kind='arbitrary'), dict(self.intent, extra=True)]:
            with self.subTest(intent=bad), self.assertRaises(ValueError):
                mutation.transition_intent(bad, 'a' * 40)
        f.records['candidate']['protocol']['harness'] = {'Agent': 'same'}
        f.records['candidate']['inputs']['harness'] = {'Agent': 'same'}
        with self.assertRaisesRegex(ValueError, 'changed harness'):
            self.plan()

    def test_missing_shards_baseline_checks_and_error_statuses_still_fail(self):
        """Migration never accepts a partial, timed-out or unbound execution."""
        plan = self.plan()
        self.populate(plan)
        f = self.fixture
        path = f.reports / 'baseline-build/record.json'
        record = mutation.load_json(path)
        path.unlink()
        with self.assertRaisesRegex(ValueError, 'Missing baseline build'):
            mutation.validate_plan(plan, f.reports)
        mutation.save_json(path, record)
        job = next(job for job in mutation.expected_jobs(plan) if job['classes'])
        path = f.reports / f"candidate-affected-{job['shard']}-acceptance"
        record = mutation.load_json(path / 'record.json')
        (path / 'record.json').unlink()
        with self.assertRaisesRegex(ValueError, 'Missing candidate shard'):
            mutation.validate_plan(plan, f.reports)
        mutation.save_json(path / 'record.json', record)
        xml = path / 'mutations.xml'
        xml.write_text(xml.read_text().replace('KILLED', 'TIMED_OUT'))
        record['reportHash'] = mutation.fingerprint(xml)
        mutation.save_json(path / 'record.json', record)
        with self.assertRaisesRegex(ValueError, 'TIMED_OUT'):
            mutation.validate_plan(plan, f.reports)

    def test_transition_cannot_be_relabelled_as_pair_or_calibration(self):
        """Derived manifest edits cannot promote candidate-only work to stronger evidence."""
        original = self.plan()
        for changes in [dict(purpose='paired'), dict(purpose='unknown'), dict(calibrate=True), dict(mode='full')]:
            with self.subTest(changes=changes), self.assertRaises(ValueError):
                mutation.expected_jobs(dict(original, **changes))

    def test_real_cli_keeps_transition_aggregate_out_of_pair_comparison(self):
        """Exercise actual plan/validate/report entry points and reject comparison before javap."""
        import subprocess
        import sys
        f = self.fixture
        intent = f.root / 'transition.json'
        mutation.save_json(intent, self.intent)
        plan_path = f.root / 'plan.json'
        command = [sys.executable, '-B', str(Path(mutation.__file__))]
        args = ['plan', '--base', 'a' * 40, '--candidate', 'b' * 40,
            '--base-classes', str(f.reports / 'baseline-build/classes'),
            '--candidate-classes', str(f.reports / 'candidate-build/classes'),
            '--base-record', str(f.reports / 'baseline-build/record.json'),
            '--candidate-record', str(f.reports / 'candidate-build/record.json'),
            '--profile-transition', str(intent), '--mode', 'sharded', '--output', str(plan_path)]
        subprocess.run(command + args, check=True, capture_output=True, text=True)
        self.populate(mutation.load_json(plan_path))
        validated = f.root / 'validated'
        subprocess.run(command + ['validate', '--manifest', str(plan_path), '--reports', str(f.reports),
            '--output', str(validated)], check=True, capture_output=True, text=True)
        report = validated / 'transition.json'
        subprocess.run(command + ['transition-report', '--manifest', str(plan_path),
            '--candidate', str(validated / 'candidate/aggregate.json'), '--output', str(report)],
            check=True, capture_output=True, text=True)
        self.assertIs(False, mutation.load_json(report)['pairedAcceptance'])
        result = subprocess.run(command + ['compare', '--baseline', str(validated / 'candidate'),
            '--candidate', str(validated / 'candidate'), '--output', str(validated / 'comparison.json')],
            capture_output=True, text=True)
        self.assertNotEqual(0, result.returncode)
        self.assertIn('not paired acceptance', result.stderr)

    def test_transition_summary_requires_the_explicit_noncomparative_statement(self):
        """Missing, forged or stronger acceptance claims cannot turn migration evidence green."""
        from mutation_summary import summarize
        plan = self.plan()
        self.populate(plan)
        f = self.fixture
        aggregate = mutation.validate_plan(plan, f.reports)['candidate']
        mutation.save_json(f.reports / 'prepared/plan.json', plan)
        validated = f.root / 'validated'
        mutation.save_json(validated / 'candidate/aggregate.json', aggregate)
        mutation.save_json(validated / 'measurements.json', [])
        steps = dict.fromkeys(('checkout', 'prepared', 'analysis', 'java', 'validate', 'compare'), 'success')
        context = dict(prepare='success', analysis='success', required='true', transition='true',
                       base='a' * 40, candidate='b' * 40)
        self.assertEqual('failed', summarize(context, steps, f.reports, validated)['verdict'])
        report = mutation.profile_transition_report(plan, aggregate)
        mutation.save_json(validated / 'transition.json', report)
        result = summarize(context, steps, f.reports, validated)
        self.assertEqual('transition-validated', result['verdict'])
        self.assertIn('not established', result['reason'])
        for field, value in [('pairedAcceptance', True), ('calibrationAccepted', True),
                             ('inheritedKillsPreserved', True), ('revision', 'd' * 40)]:
            mutation.save_json(validated / 'transition.json', dict(report, **{field: value}))
            with self.subTest(field=field):
                self.assertEqual('failed', summarize(context, steps, f.reports, validated)['verdict'])
        mutation.save_json(validated / 'transition.json', report)
        for phase in steps:
            broken = dict(steps, **{phase: 'failure'})
            with self.subTest(phase=phase):
                self.assertEqual('failed', summarize(context, broken, f.reports, validated)['verdict'])
        mutation.save_json(validated / 'baseline/aggregate.json', {})
        mutation.save_json(validated / 'comparison.json', {})
        self.assertEqual('failed', summarize(dict(context, transition='false'), steps, f.reports, validated)['verdict'])

    def test_immutable_pr_declaration_is_explicit_and_base_bound(self):
        """Read intent from the actual merge commit, reject stale/duplicate data, and never auto-fallback."""
        import json
        import subprocess
        f = self.fixture
        repo = f.root / 'repo'
        repo.mkdir()
        def git(*args):
            """Run fixed fixture Git arguments without shell expansion."""
            return subprocess.check_output(['git', '-C', str(repo), '-c', 'user.name=Fixture',
                '-c', 'user.email=fixture@example.invalid', *args], text=True).strip()
        git('init', '-q')
        agent = repo / 'src/mutationHarness/Agent.java'
        agent.parent.mkdir(parents=True)
        agent.write_text('original')
        git('add', '.')
        git('commit', '-qm', 'baseline')
        base = git('rev-parse', 'HEAD')
        git('checkout', '-qb', 'feature')
        agent.write_text('new harness')
        declaration = repo / 'docs/measurements/mutation-profile-transition.json'
        declaration.parent.mkdir(parents=True)
        intent = dict(self.intent, base=base)
        mutation.save_json(declaration, intent)
        git('add', '.')
        git('commit', '-qm', 'explicit migration')
        head = git('rev-parse', 'HEAD')
        git('checkout', '--detach', '-q', base)
        git('merge', '--no-ff', '-qm', 'merge', 'feature')
        candidate = git('rev-parse', 'HEAD')
        self.assertEqual(intent, mutation.select_revisions(repo, base, candidate, head)['profileTransition'])
        valid_candidate = candidate
        for source in [json.dumps(dict(intent, base='a' * 40)),
                       json.dumps(intent)[:-1] + ', "base": "' + base + '"}',
                       json.dumps(list(intent.items()))]:
            git('checkout', '-q', 'feature')
            declaration.write_text(source)
            git('add', '.')
            git('commit', '-qm', 'invalid declaration')
            head = git('rev-parse', 'HEAD')
            git('checkout', '--detach', '-q', base)
            git('merge', '--no-ff', '-qm', 'invalid merge', 'feature')
            with self.subTest(source=source), self.assertRaises(ValueError):
                mutation.select_revisions(repo, base, git('rev-parse', 'HEAD'), head)


        git('checkout', '-qb', 'cleanup', valid_candidate)
        git('rm', '-q', 'docs/measurements/mutation-profile-transition.json')
        git('commit', '-qm', 'remove historical declaration')
        head = git('rev-parse', 'HEAD')
        git('checkout', '--detach', '-q', valid_candidate)
        git('merge', '--no-ff', '-qm', 'merge cleanup', 'cleanup')
        selection = mutation.select_revisions(repo, valid_candidate, git('rev-parse', 'HEAD'), head)
        self.assertIsNone(selection['profileTransition'])
        self.assertIs(False, selection['required'])

    def test_actual_workflow_plan_branch_uses_the_explicit_transition(self):
        """Execute the checked-in shell step so a dropped flag cannot silently restore paired planning."""
        import os
        import subprocess
        import textwrap
        f = self.fixture
        workspace = f.root / 'workflow'
        workspace.mkdir()
        shutil.copytree(f.reports, workspace / 'evidence')
        tools = workspace / 'controller/tools'
        tools.mkdir(parents=True)
        for name in ('mutation.py', 'mutation_evidence.py', 'mutation_probe.py'):
            shutil.copy2(Path(mutation.__file__).with_name(name), tools / name)
        mutation.save_json(workspace / 'controller/docs/measurements/mutation-profile-transition.json', self.intent)
        workflow = Path(mutation.__file__).parent.parent / '.github/workflows/affected-mutation.yml'
        step = workflow.read_text().split('      - name: Bind preflight inputs and assign class families', 1)[1].split('\n      - ', 1)[0]
        script = textwrap.dedent(step.split('        run: |\n', 1)[1])
        environment = dict(os.environ, BASE='a' * 40, CANDIDATE='b' * 40, CALIBRATE='false',
                           MODE='sharded', TRANSITION='true')
        result = subprocess.run(['bash', '-e', '-o', 'pipefail', '-c', script], cwd=workspace,
                                env=environment, capture_output=True, text=True)
        self.assertEqual(0, result.returncode, result.stderr)
        plan = mutation.load_json(workspace / 'evidence/plan.json')
        self.assertEqual({'candidate'}, set(plan['revisions']))
        self.assertIn('"label":"candidate"', result.stdout)
        self.assertNotIn('"label":"baseline"', result.stdout)
        environment['TRANSITION'] = 'false'
        result = subprocess.run(['bash', '-e', '-o', 'pipefail', '-c', script], cwd=workspace,
                                env=environment, capture_output=True, text=True)
        self.assertNotEqual(0, result.returncode)
        self.assertIn('protocols differ', result.stderr)

    def test_actual_final_workflow_requires_publication_for_both_success_verdicts(self):
        """Execute the real caller: transition success cannot bypass skipped or failed evidence upload."""
        import os
        import subprocess
        import textwrap
        f = self.fixture
        workspace = f.root / 'publication'
        tools = workspace / 'controller/tools'
        tools.mkdir(parents=True)
        for name in ('mutation.py', 'mutation_evidence.py', 'mutation_probe.py', 'mutation_summary.py'):
            shutil.copy2(Path(mutation.__file__).with_name(name), tools / name)
        workflow = Path(mutation.__file__).parent.parent / '.github/workflows/affected-mutation.yml'
        step = workflow.read_text().split('      - name: Enforce final acceptance verdict', 1)[1]
        script = textwrap.dedent(step.split('        run: |\n', 1)[1])
        for verdict in ('transition-validated', 'passed'):
            mutation.save_json(workspace / 'diagnostics/status.json', {'verdict': verdict})
            for diagnostics, validated in [('success', 'skipped'), ('failure', 'success'), ('success', 'failure'), ('success', 'success')]:
                env = dict(os.environ, CHECKOUT='success', VERDICT=verdict,
                           DIAGNOSTICS=diagnostics, VALIDATED=validated)
                result = subprocess.run(['bash', '-e', '-o', 'pipefail', '-c', script], cwd=workspace,
                                        env=env, capture_output=True, text=True)
                with self.subTest(verdict=verdict, diagnostics=diagnostics, validated=validated):
                    self.assertEqual(diagnostics == validated == 'success', result.returncode == 0, result.stderr)
