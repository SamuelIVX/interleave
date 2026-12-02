"""Failure-aware mutation gate diagnostics, kept separate from validated acceptance evidence."""
from pathlib import Path
import argparse
import os
import sys
from mutation import load_json, save_json


PHASE_LABELS = {'checkout': 'controller checkout', 'prepared': 'preparation artifact download',
                'analysis': 'analysis artifact download', 'java': 'Java setup',
                'validate': 'population validation', 'compare': 'inherited-kill comparison'}
PHASES = tuple(PHASE_LABELS)


def summarize(context: dict, steps: dict, reports: Path, validated: Path) -> dict:
    """Classify actual phase outcomes without parsing incomplete PIT as accepted evidence."""
    result = dict(version=1, context=context, steps=steps, verdict='failed', reason='')
    if context.get('prepare') != 'success':
        reason = 'Preparation did not succeed: ' + str(context.get('prepare', 'unknown'))
    elif context.get('required') == 'false' and context.get('analysis') == 'skipped':
        result.update(verdict='skipped', reason='Documentation-only selection; no mutation execution claimed')
        return result
    elif context.get('required') != 'true':
        reason = 'Missing or inconsistent mutation selection'
    elif context.get('analysis') != 'success':
        reason = 'Analysis did not succeed: ' + str(context.get('analysis', 'unknown')) + '; comparison not accepted'
    elif any(steps.get(phase) != 'success' for phase in PHASES):
        phase = next(phase for phase in PHASES if steps.get(phase) != 'success')
        reason = 'Required phase did not succeed: ' + PHASE_LABELS[phase]
    else:
        required = [reports / 'prepared/plan.json', validated / 'baseline/aggregate.json',
                    validated / 'candidate/aggregate.json', validated / 'comparison.json',
                    validated / 'measurements.json']
        missing = next((path for path in required if not path.is_file() or path.is_symlink()), None)
        if missing:
            reason = 'Missing required validated output: ' + str(missing)
        else:
            result.update(verdict='passed', reason='Complete paired execution, validation and matched-kill comparison passed')
            return result
    result['reason'] = reason
    return result


def main() -> int:
    """Write diagnostics before uploads, or enforce a previously recorded verdict afterward."""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--enforce', type=Path)
    parser.add_argument('--context', type=Path)
    parser.add_argument('--reports', type=Path)
    parser.add_argument('--validated', type=Path)
    parser.add_argument('--output', type=Path)
    for phase in PHASES:
        parser.add_argument('--' + phase, default='skipped')
    args = parser.parse_args()
    if args.enforce:
        result = load_json(args.enforce)
        if result.get('verdict') not in ('passed', 'skipped'):
            print('Mutation acceptance failed: ' + str(result.get('reason', 'Invalid summary')), file=sys.stderr)
            return 1
        print('Mutation gate: ' + result['verdict'])
        return 0
    if not all((args.context, args.reports, args.validated, args.output)):
        parser.error('Reporting requires context, reports, validated and output')
    result = summarize(load_json(args.context), {phase: getattr(args, phase) for phase in PHASES}, args.reports, args.validated)
    save_json(args.output, result)
    text = 'Mutation validation decision: ' + result['verdict'] + ' — ' + result['reason']
    text += ' (final gate enforcement follows required publication)'
    print(text)
    if os.environ.get('GITHUB_STEP_SUMMARY'):
        with Path(os.environ['GITHUB_STEP_SUMMARY']).open('a') as stream:
            stream.write(text + '\n')
    if os.environ.get('GITHUB_OUTPUT'):
        with Path(os.environ['GITHUB_OUTPUT']).open('a') as stream:
            stream.write('verdict=' + result['verdict'] + '\n')
    return 0


if __name__ == '__main__':
    try:
        sys.exit(main())
    except (ValueError, OSError, KeyError, TypeError) as error:
        print('Mutation summary failed: ' + str(error), file=sys.stderr)
        sys.exit(1)
