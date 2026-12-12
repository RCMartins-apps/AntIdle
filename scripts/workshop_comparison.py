"""Run comparable saved and draft catalogs in isolated engine processes."""
import json
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory
from time import monotonic

from balance import ROOT


SCENARIOS = {
    'balanced': {'label': 'Balanced colony', 'policy': 'balanced', 'seed': 42, 'hours': 4},
    'growth-first': {'label': 'Growth first', 'policy': 'growth-first', 'seed': 42, 'hours': 4},
    'exploration-first': {'label': 'Exploration first', 'policy': 'exploration-first', 'seed': 42, 'hours': 4},
}


def compare(bundle, saved, draft, cancelled, scenario_id='balanced'):
    if not isinstance(scenario_id, str) or scenario_id not in SCENARIOS:
        raise ValueError('Choose a supported pacing scenario.')
    selected = SCENARIOS[scenario_id]
    config = json.loads((ROOT / 'tools/balance/default.json').read_text())
    config['policies'] = [p for p in config['policies'] if p['name'] == selected['policy']]
    config.update(seeds=[selected['seed']], foundings=1, maxTicks=selected['hours'] * 3600 * 5)
    with TemporaryDirectory(prefix='antidle-comparison-') as directory:
        root = Path(directory)
        scenario = root / 'scenario.json'
        scenario.write_text(json.dumps(config), encoding='utf-8')
        variants = {'saved': saved, 'draft': draft}
        reports = {}
        for name, catalogs in variants.items():
            if cancelled.is_set():
                return {'cancelled': True}
            out = root / name
            out.mkdir()
            inputs = [out / 'upgrades.json', out / 'chambers.json', out / 'colony-base.json', out / 'exploration.json', out / 'population.json', out / 'lineage.json'][:len(catalogs)]
            for path, contents in zip(inputs, catalogs):
                path.write_bytes(contents)
            error_log = out / 'error.log'
            with error_log.open('wb') as stderr, subprocess.Popen(
                ['node', str(bundle), str(scenario), str(out), *(str(p) for p in inputs)],
                stdout=subprocess.DEVNULL, stderr=stderr,
            ) as process:
                deadline = monotonic() + 120
                while process.poll() is None:
                    if cancelled.wait(0.15):
                        process.kill()
                        return {'cancelled': True}
                    if monotonic() >= deadline:
                        process.kill()
                        raise ValueError('Simulation exceeded two minutes.')
                if process.returncode:
                    errors = error_log.read_text(encoding='utf-8', errors='replace')
                    raise ValueError('Simulation failed. ' + errors.splitlines()[0] if errors else 'Simulation failed.')
            report = json.loads((out / 'report.json').read_text(encoding='utf-8'))
            run = report['runs'][0]
            rate = report['ticksPerSecond']
            sugar = next((r for r in run['resourceTimes'] if r['name'].lower() == 'sugar'), {})
            reports[name] = {
                'balanceId': report['balanceId'],
                'milestones': {m['name']: m['tick'] / rate for m in run['milestones']},
                'sugarEmpty': sugar.get('emptyTicks', 0) / rate,
                'starvationDeaths': run['starvationDeaths'],
            }
        return {**reports, 'scenario': selected}
