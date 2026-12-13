#!/usr/bin/env python3
"""Validate all balance catalogs using the Scala.js engine-backed Workshop validator."""
import argparse
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]


def executable_command(executable, *arguments, platform=None, finder=None):
    """Resolve executables consistently, including Windows batch launchers."""
    if finder is None:
        finder = __import__('shutil').which
    resolved = finder(executable)
    if resolved is None and Path(executable).is_file():
        resolved = str(Path(executable).resolve())
    if resolved is None:
        raise FileNotFoundError(
            f"Could not find '{executable}'. Install it and add it to PATH, "
            "or pass its path with --sbt."
        )
    if (platform or __import__('os').name) == "nt":
        import ntpath
        resolved = __import__('os').path.abspath(resolved)
        from subprocess import list2cmdline
        from os import environ, getcwd
        processor = environ.get('COMSPEC') or finder('cmd.exe')
        if not processor:
            raise FileNotFoundError('Could not find the Windows command processor (cmd.exe).')
        prefix = list2cmdline([processor, '/d', '/v:off', '/s', '/c'])
        command_text = ' '.join(f'"{part}"' for part in (resolved, *arguments))
        return f'{prefix} "{command_text}"'
    return [resolved, *arguments]


def command(*args):
    """Run a command and return its output."""
    import subprocess
    return subprocess.check_output(args, cwd=ROOT, text=True).strip()


def validate_catalog(bundle, source, command='--validate-upgrades'):
    """Validate a catalog using the balance runner."""
    result = __import__('subprocess').run(
        ['node', str(bundle), command],
        input=source,
        capture_output=True,
        text=True,
        encoding='utf-8',
        timeout=20
    )
    try:
        data = json.loads(result.stdout)
    except ValueError as error:
        raise RuntimeError(f"Could not parse JSON output: {error}")

    if result.returncode != 0:
        return {'valid': False, 'errors': [data]}
    return {'valid': True, 'errors': []}


def main():
    parser = argparse.ArgumentParser(description='Validate balance catalogs')
    parser.add_argument('--sbt', default='sbt', help='Path to the project\'s sbt executable')
    parser.add_argument('--skip-build', action='store_true', help='Use an existing balance runner build')
    args = parser.parse_args()

    if not args.skip_build:
        try:
            command = executable_command(
                args.sbt, 'set ThisBuild / offline := true', 'balance/fastOptJS'
            )
            __import__('subprocess').run(command, cwd=ROOT, check=True)
        except FileNotFoundError as error:
            parser.error(str(error))

    try:
        bundle = __import__('pt.rcmartins.antidle.balance').balance_bundle()

        # Define catalog files and their validation commands
        CATALOG_FILES = {
            'upgrades': (ROOT / 'src/main/balance/upgrades.json', '--validate-upgrades'),
            'chambers': (ROOT / 'src/main/balance/chambers.json', '--validate-chambers'),
            'colony-base': (ROOT / 'src/main/balance/colony-base.json', '--validate-colony-base'),
            'exploration': (ROOT / 'src/main/balance/exploration.json', '--validate-exploration'),
            'population': (ROOT / 'src/main/balance/population.json', '--validate-population'),
            'lineage': (ROOT / 'src/main/balance/lineage.json', '--validate-lineage'),
        }

        all_valid = True

        for name, (path, command) in CATALOG_FILES.items():
            print(f"Validating {name}...", flush=True)

            try:
                with open(path, 'r') as f:
                    source = f.read()

                result = validate_catalog(bundle, source, command)

                if not result['valid']:
                    all_valid = False
                    print(f"  Errors found in {name}:")
                    for error in result['errors']:
                        print(f"    - {error}")
                else:
                    print(f"  {name} is valid", flush=True)

            except FileNotFoundError as e:
                print(f"  Error reading {path}: {e}", file=__import__('sys').stderr)
                all_valid = False

        if all_valid:
            __import__('sys').exit(0)
        else:
            __import__('sys').exit(1)

    except Exception as error:
        print(f"Error: {error}", file=__import__('sys').stderr)
        __import__('sys').exit(1)


if __name__ == '__main__':
    main()
