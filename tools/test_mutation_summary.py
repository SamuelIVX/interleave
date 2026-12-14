"""Verdict and real CLI regressions for failure-aware mutation summary collection."""
from pathlib import Path
import json
import os
import subprocess
import sys
import tempfile
import textwrap
import unittest
from mutation_summary import summarize


class SummaryTest(unittest.TestCase):
    """Collection is diagnostic; only complete execution and comparison permits acceptance."""

    def setUp(self):
        """Prepare literal phase outcomes and files, not simulated PIT acceptance evidence."""
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.context = dict(prepare='success', analysis='success', required='true', mode='full')
        self.steps = dict(checkout='success', prepared='success', analysis='success', java='success', validate='success', compare='success')
        for name in ('reports/prepared/plan.json', 'validated/baseline/aggregate.json',
                     'validated/candidate/aggregate.json', 'validated/comparison.json', 'validated/measurements.json'):
            path = self.root / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text('{}')

    def result(self):
        """Evaluate through the shared summary interface used by the real CLI."""
        return summarize(self.context, self.steps, self.root / 'reports', self.root / 'validated')

    def test_cancelled_analysis_wins_over_absent_files(self):
        """The actual reported incident names cancellation, never an upload-path error."""
        self.context['analysis'] = 'cancelled'
        (self.root / 'reports/prepared/plan.json').unlink()
        result = self.result()
        self.assertEqual('failed', result['verdict'])
        self.assertEqual('Analysis did not succeed: cancelled; comparison not accepted', result['reason'])

    def test_prepare_failure_is_not_a_documentation_skip(self):
        """Missing/false selection output cannot conceal failed preparation."""
        for required in ('', 'false'):
            self.context.update(prepare='failure', required=required)
            self.assertEqual('failed', self.result()['verdict'])
        self.context.update(prepare='success', required='')
        self.assertEqual('failed', self.result()['verdict'])

    def test_explicit_documentation_skip_needs_no_reports(self):
        """Successful selection and explicit false are the only skip case."""
        self.context.update(required='false', analysis='skipped')
        self.assertEqual('skipped', self.result()['verdict'])
        self.context['analysis'] = 'failure'
        self.assertEqual('failed', self.result()['verdict'])

    def test_each_failed_phase_or_missing_required_file_blocks_acceptance(self):
        """Successful uploads cannot compensate for collection/validation failures."""
        for phase in self.steps:
            self.steps[phase] = 'failure'
            self.assertEqual('failed', self.result()['verdict'], phase)
            self.steps[phase] = 'success'
        self.assertEqual('passed', self.result()['verdict'])
        self.steps['analysis'] = 'failure'
        self.assertIn('analysis artifact download', self.result()['reason'])
        self.steps['analysis'] = 'success'
        for path in self.root.rglob('*.json'):
            path.unlink()
            self.assertEqual('failed', self.result()['verdict'], str(path))
            path.write_text('{}')

    def test_workflow_bootstrap_survives_missing_checkout_and_reports(self):
        """Execute the actual workflow bootstrap script with the reported cancellation context."""
        workflow = Path(__file__).parent.parent / '.github/workflows/affected-mutation.yml'
        source = workflow.read_text()
        step = source.split('      - name: Capture dependency diagnostics before network collection', 1)[1].split('\n      - ', 1)[0]
        script = textwrap.dedent(step.split('        run: |\n', 1)[1])
        env = dict(os.environ, PREPARE='success', ANALYSIS='cancelled', REQUIRED='true', MODE='full', TRANSITION='false',
                   BASE='a' * 40, CANDIDATE='b' * 40, HEAD='c' * 40, RUN_URL='https://example.invalid/run')
        result = subprocess.run(['bash', '-e', '-o', 'pipefail', '-c', script], cwd=self.root,
                                env=env, capture_output=True, text=True)
        self.assertEqual(0, result.returncode, result.stderr)
        status = json.loads((self.root / 'diagnostics/status.json').read_text())
        self.assertEqual('failed', status['verdict'])
        self.assertEqual('Analysis did not succeed: cancelled', status['reason'])

    def test_cli_writes_failure_diagnostics_and_enforces_nonzero_verdict(self):
        """The executable interface writes output before final enforcement."""
        self.context['analysis'] = 'cancelled'
        context = self.root / 'context.json'
        context.write_text(json.dumps(self.context))
        output = self.root / 'diagnostics/status.json'
        step_summary = self.root / 'step-summary.md'
        github_output = self.root / 'github-output'
        command = [sys.executable, '-B', str(Path(__file__).with_name('mutation_summary.py'))]
        args = ['--context', str(context), '--reports', str(self.root / 'reports'),
                '--validated', str(self.root / 'validated'), '--output', str(output)]
        for key, value in self.steps.items():
            args += ['--' + key, value]
        env = dict(os.environ, GITHUB_STEP_SUMMARY=str(step_summary), GITHUB_OUTPUT=str(github_output))
        result = subprocess.run(command + args, env=env, capture_output=True, text=True)
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual('failed', json.loads(output.read_text())['verdict'])
        self.assertEqual('verdict=failed\n', github_output.read_text())
        self.assertEqual('Mutation validation decision: failed — Analysis did not succeed: cancelled; '
                         'comparison not accepted (final gate enforcement follows required publication)\n',
                         step_summary.read_text())
        result = subprocess.run(command + ['--enforce', str(output)], env=env, capture_output=True, text=True)
        self.assertNotEqual(0, result.returncode)
        self.assertIn('cancelled', result.stderr)
