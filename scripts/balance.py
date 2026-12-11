#!/usr/bin/env python3
"""Run the real Scala.js engine and package portable balance reports/checkpoints."""
import argparse
import base64
import csv
import hashlib
import json
import os
import ntpath
from pathlib import Path
import shutil
import subprocess
import time

ROOT = Path(__file__).resolve().parents[1]


def executable_command(executable, *arguments, platform=None, finder=shutil.which, command_processor=None):
    """Resolve executables consistently, including Windows batch launchers."""
    resolved = finder(executable)
    if resolved is None and Path(executable).is_file():
        resolved = str(Path(executable).resolve())
    if resolved is None:
        raise FileNotFoundError(
            f"Could not find '{executable}'. Install it and add it to PATH, "
            "or pass its path with --sbt."
        )
    if not ((platform or os.name) == "nt" and ntpath.isabs(resolved)):
        resolved = os.path.abspath(resolved)
    if (platform or os.name) == 'nt' and Path(resolved).suffix.lower() in {'.bat', '.cmd'}:
        processor = command_processor or os.environ.get('COMSPEC') or finder('cmd.exe')
        if not processor:
            raise FileNotFoundError('Could not find the Windows command processor (cmd.exe).')
        # cmd /s removes the outer quotes and keeps the quotes around the batch path.
        # Pass a string so subprocess does not re-escape the cmd command as CRT arguments.
        prefix = subprocess.list2cmdline([processor, '/d', '/v:off', '/s', '/c'])
        command_text = ' '.join(f'"{part}"' for part in (resolved, *arguments))
        return f'{prefix} "{command_text}"'
    return [resolved, *arguments]


def command(*args):
    return subprocess.check_output(args, cwd=ROOT, text=True).strip()


def package_report(output, baseline=None):
    path = output / 'report.json'
    report = json.loads(path.read_text())
    previous = json.loads(baseline.read_text()) if baseline else None
    if previous and previous['schemaVersion'] != report['schemaVersion']:
        raise ValueError('Baseline schema differs')
    if previous:
        previous.pop('baseline', None)
    report['baseline'] = previous
    # Stamp only exported saves: simulation data remains deterministic.
    for checkpoint in (output / 'checkpoints').rglob('*.json'):
        data = json.loads(checkpoint.read_text())
        data['world']['lastUpdateTime'] = int(time.time() * 1000)
        data['world']['targetTick'] = data['world']['currentTick']
        text = json.dumps(data, separators=(',', ':'))
        checkpoint.write_text(text)
        checkpoint.with_suffix('.save.txt').write_text(base64.b64encode(text.encode()).decode())
    path.write_text(json.dumps(report, indent=2) + '\n')
    with (output / 'milestones.csv').open('w', newline='') as stream:
        writer = csv.writer(stream)
        writer.writerow(['policy', 'seed', 'colony', 'milestone', 'total_seconds', 'colony_seconds'])
        for run in report['runs']:
            for milestone in run['milestones']:
                writer.writerow([run['policy']['name'], run['seed'], milestone['colony'], milestone['name'],
                                 milestone['tick'] / report['ticksPerSecond'], milestone['colonyTicks'] / report['ticksPerSecond']])
    # Escape embedded script terminators; report labels are rendered with textContent.
    payload = json.dumps(report, separators=(',', ':')).replace('<', '\\u003c').replace('\u2028', '\\u2028').replace('\u2029', '\\u2029')
    template = (ROOT / 'tools/balance/report.html').read_text(encoding='utf-8')
    (output / 'index.html').write_text(template.replace('/*REPORT_DATA*/null', payload), encoding='utf-8')
    return report


def source_hash():
    """Include uncommitted/new implementation files without scratch artifacts."""
    digest = hashlib.sha256()
    for folder in ['src', 'project', 'tools/balance', 'scripts']:
        for path in sorted((ROOT / folder).rglob('*')):
            if path.is_file() and not set(path.relative_to(ROOT).parts) & {'target', '__pycache__'}:
                digest.update(str(path.relative_to(ROOT)).encode())
                digest.update(path.read_bytes())
    digest.update((ROOT / 'build.sbt').read_bytes())
    return digest.hexdigest()


def balance_bundle():
    bundles = [path for path in (ROOT / 'tools/balance/target/scala-2.13').glob('*-fastopt/main.js')
               if not path.parent.name.endswith('-test-fastopt')]
    if len(bundles) != 1:
        raise ValueError('Build balance/fastOptJS first')
    return bundles[0]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--config', type=Path, default=ROOT / 'tools/balance/default.json')
    parser.add_argument('--out', type=Path, required=True, help='New output directory (never overwritten)')
    parser.add_argument('--baseline', type=Path, help='Previous report.json for informational deltas')
    parser.add_argument('--hours', type=float, help='Override simulation time budget per run')
    parser.add_argument('--foundings', type=int, help='Stop after this many foundings')
    parser.add_argument('--policy', action='append', help='Select policy name (repeatable)')
    parser.add_argument('--seed', type=int, action='append', help='Override seeds (repeatable)')
    parser.add_argument('--skip-build', action='store_true', help='Reuse existing bundle; rebuild after source changes')
    parser.add_argument('--sbt', default='sbt')
    args = parser.parse_args()
    config = json.loads(args.config.read_text())
    if args.hours is not None:
        if not 0 < args.hours <= 2000:
            parser.error('--hours must be in (0, 2000]')
        config['maxTicks'] = max(1, int(args.hours * 3600 * 5))
    if args.foundings is not None:
        if args.foundings < 1:
            parser.error('--foundings must be positive')
        config['foundings'] = args.foundings
    if args.policy:
        known = {p['name'] for p in config['policies']}
        if set(args.policy) - known:
            parser.error('Unknown policy')
        config['policies'] = [p for p in config['policies'] if p['name'] in args.policy]
    if args.seed:
        config['seeds'] = args.seed
    if any(abs(seed) > 2**53 - 1 for seed in config['seeds']):
        parser.error('Seeds must fit exactly in JSON/JavaScript integers')
    output = args.out.resolve()
    if output.exists():
        parser.error('Output directory already exists; choose a fresh name')
    baseline = args.baseline.resolve() if args.baseline else None
    if baseline:
        json.loads(baseline.read_text())
    if not args.skip_build:
        try:
            subprocess.run(executable_command(args.sbt, 'balance/fastOptJS'), cwd=ROOT, check=True)
        except FileNotFoundError as error:
            parser.error(str(error))
    try:
        bundle = balance_bundle()
    except ValueError as error:
        parser.error(str(error))
    output.mkdir(parents=True)
    (output / 'config.json').write_text(json.dumps(config, indent=2))
    started = time.monotonic()
    subprocess.run(['node', str(bundle), str(output / 'config.json'), str(output)], cwd=ROOT, check=True)
    report = json.loads((output / 'report.json').read_text())
    report['provenance'] = dict(commit=command('git', 'rev-parse', 'HEAD'),
        balanceId=report.pop('balanceId', None),
        sourceHash=source_hash(),
        configHash=hashlib.sha256(json.dumps(config, sort_keys=True).encode()).hexdigest(),
        node=command('node', '--version'), wallSeconds=round(time.monotonic() - started, 2), reusedBuild=args.skip_build)
    (output / 'report.json').write_text(json.dumps(report))
    report = package_report(output, baseline)
    for run in report['runs']:
        print(f"{run['policy']['name']}/{run['seed']}: {run['status']}, {run['ticks']/5/60:.1f} simulated min, {run['completedFoundings']} foundings, {run['actions']} decisions")
    print(f"Open {output / 'index.html'} in a browser.")
    print("Paste a .save.txt checkpoint into Settings → Import and choose Open in playtest slot.")


if __name__ == '__main__':
    main()
