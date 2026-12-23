#!/usr/bin/env python3
"""Serve the offline Ant Idle upgrade editor on this computer."""
import argparse
from hashlib import sha256
from http import HTTPStatus
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
from pathlib import Path
import subprocess
import sys
from tempfile import NamedTemporaryFile
from threading import Event, Lock

from balance import ROOT, balance_bundle, executable_command
from workshop_comparison import SCENARIOS, compare

ASSETS = ROOT / 'tools/balance/editor'
TUNING = ROOT / 'src/main/balance/upgrades.json'
CATALOG = '/api/catalog'
CHAMBERS = '/api/chambers'
CHAMBER_TUNING = ROOT / 'src/main/balance/chambers.json'
COLONY_BASE = '/api/colony-base'
COLONY_BASE_TUNING = ROOT / 'src/main/balance/colony-base.json'
EXPLORE = '/api/explore'
EXPLORE_TUNING = ROOT / 'src/main/balance/exploration.json'
POPULATION = '/api/population'
POPULATION_TUNING = ROOT / 'src/main/balance/population.json'
LINEAGE = '/api/lineage'
LINEAGE_TUNING = ROOT / 'src/main/balance/lineage.json'
CATALOG_ROUTES = (CATALOG, CHAMBERS, COLONY_BASE, EXPLORE, POPULATION, LINEAGE)
CATALOG_NAMES = dict(zip(CATALOG_ROUTES, ('Upgrades', 'Chambers', 'Colony Base', 'Explore', 'Population', 'Lineage')))
FILES = {
    '/': ('index.html', 'text/html'),
    '/settings-index': ('settings-index.html', 'text/html'),
    '/settings-index.js': ('settings-index.js', 'text/javascript'),
    '/editor.css': ('editor.css', 'text/css'),
    '/editor.js': ('editor.js', 'text/javascript'),
    '/colony-base': ('colony-base.html', 'text/html'),
    '/colony-base.js': ('colony-base.js', 'text/javascript'),
    '/record-editor.js': ('record-editor.js', 'text/javascript'),
    '/lineage': ('lineage.html', 'text/html'),
    '/lineage.js': ('lineage.js', 'text/javascript'),
    '/population': ('population.html', 'text/html'),
    '/population.js': ('population.js', 'text/javascript'),
    '/explore': ('explore.html', 'text/html'),
    '/explore.js': ('explore.js', 'text/javascript'),
    '/chambers': ('chambers.html', 'text/html'),
    '/price-preview.js': ('price-preview.js', 'text/javascript'),
    '/chambers.js': ('chambers.js', 'text/javascript'),
    '/draft-storage.js': ('draft-storage.js', 'text/javascript'),
    '/draft-history.js': ('draft-history.js', 'text/javascript'),
    '/draft-review.js': ('draft-review.js', 'text/javascript'),
    '/stale-draft.js': ('stale-draft.js', 'text/javascript'),
    '/validation.js': ('validation.js', 'text/javascript'),
    '/comparison.js': ('comparison.js', 'text/javascript'),
    '/resource-icons.js': ('resource-icons.js', 'text/javascript'),
}


def workshop_page(path, content):
    header = (ASSETS / 'header.html').read_bytes()
    active_link = f'href="{path}"'.encode('ascii')
    header = header.replace(active_link, active_link + b' aria-current="page"')
    forms = {'/chambers': 'chamber-editor', '/colony-base': 'colony-base-editor', '/explore': 'explore-editor', '/population': 'population-editor', '/lineage': 'lineage-editor'}
    form = forms.get(path)
    save = f'type="submit" form="{form}"' if form else 'type="button"'
    header = header.replace(b'{{save-attributes}}', save.encode('ascii'))
    return content.replace(b'<!-- workshop-header -->', header)


class CatalogError(ValueError):
    def __init__(self, response):
        super().__init__(response['error'])
        self.response = response


def read_catalog(bundle, source, command='--upgrade-catalog', *args):
    result = subprocess.run(['node', str(bundle), command, *args], input=source,
                            capture_output=True, text=True, encoding='utf-8', timeout=20)
    try:
        data = json.loads(result.stdout)
    except ValueError as error:
        raise RuntimeError('Could not read upgrade definitions. Rebuild balance/fastOptJS.') from error
    if result.returncode:
        raise CatalogError(data)
    return data


def revision(contents):
    return sha256(contents).hexdigest()


def atomic_write(path, contents):
    with NamedTemporaryFile(dir=path.parent, prefix=f'.{path.name}-', delete=False) as temporary:
        staged = Path(temporary.name)
        temporary.write(contents)
    try:
        staged.chmod(path.stat().st_mode & 0o777)
        staged.replace(path)
    finally:
        staged.unlink(missing_ok=True)


class WorkshopCatalogs:
    def __init__(self, bundle, tuning=TUNING, chambers=CHAMBER_TUNING,
                 colony_base=COLONY_BASE_TUNING, exploration=EXPLORE_TUNING,
                 population=POPULATION_TUNING, lineage=LINEAGE_TUNING):
        self.bundle = bundle
        self.tuning = tuning
        self.chambers = chambers
        self.catalog_paths = dict(zip(CATALOG_ROUTES, (tuning, chambers, colony_base, exploration, population, lineage)))
        self.workspace = revision(json.dumps([str(path.resolve()) for path in (tuning, chambers)]).encode())

    def catalog_path(self, route):
        return self.catalog_paths[route]

    def catalog(self, route, source):
        if route == CHAMBERS:
            metadata = read_catalog(self.bundle, source.decode('utf-8'), '--validate-chambers')
            data = {**metadata, 'catalog': json.loads(source)}
        elif route == COLONY_BASE:
            metadata = read_catalog(self.bundle, source.decode('utf-8'), '--validate-colony-base')
            catalog = json.loads(source)
            for field in ('earlyLayingTicks', 'standardLayingTicks'):
                catalog[field] = metadata.pop(field)
            catalog['jobs'] = metadata.pop('jobs')
            catalog['milestones'] = metadata.pop('milestones')
            data = {**metadata, 'catalog': catalog}
        elif route == EXPLORE:
            metadata = read_catalog(self.bundle, source.decode('utf-8'), '--validate-exploration')
            catalog = json.loads(source)
            catalog.setdefault('discoveries', metadata['gates'])
            users = {}
            for upgrade_id, entry in json.loads(self.catalog_path(CATALOG).read_bytes()).items():
                requirements = entry.get('requirements', {})
                references = [(requirements.get('discovery'), 'requirements.discovery')]
                references.extend((path.get('discovery'), 'requirements.alternativePaths')
                                  for path in requirements.get('alternativePaths', []))
                for gate, field in dict.fromkeys(references):
                    if not gate:
                        continue
                    if gate not in metadata['discoveries']:
                        raise ValueError(f"{gate} is required by {entry['title']}.")
                    users.setdefault(gate, []).append(dict(id=upgrade_id, title=entry['title'], field=field))
            metadata['researchUsers'] = users
            catalog.setdefault('layout', metadata['layout'])
            catalog.setdefault('scouts', metadata['scouts'])
            catalog.setdefault('relocation', dict(starter=10, batch=10, workers=5, scouts=1, sugar=10, seconds=30))
            catalog.setdefault('trails', dict(minWorkers=5, maxWorkers=50, step=5, workersPerGuide=10, efficiency=60, supplies=100))
            data = {**metadata, 'catalog': catalog}
        elif route == LINEAGE:
            metadata = read_catalog(self.bundle, source.decode('utf-8'), '--validate-lineage')
            data = {**metadata, 'catalog': json.loads(source)}
        elif route == POPULATION:
            metadata = read_catalog(self.bundle, source.decode('utf-8'), '--validate-population')
            catalog = json.loads(source)
            catalog['replete'].setdefault('promotion', metadata.pop('promotion'))
            data = {**metadata, 'catalog': catalog}
        else:
            data = read_catalog(self.bundle, source.decode('utf-8'), '--upgrade-catalog', str(self.catalog_path(EXPLORE)),
                                str(self.catalog_path(CHAMBERS)), str(self.catalog_path(LINEAGE)))
        return self.response(data, source)

    def response(self, data, source):
        return {**data, 'revision': revision(source), 'workspace': self.workspace, 'scenarios': SCENARIOS}


class EditorServer(WorkshopCatalogs, ThreadingHTTPServer):
    def __init__(self, port, bundle, tuning=TUNING, chambers=CHAMBER_TUNING,
                 colony_base=COLONY_BASE_TUNING, exploration=EXPLORE_TUNING,
                 population=POPULATION_TUNING, lineage=LINEAGE_TUNING):
        WorkshopCatalogs.__init__(self, bundle, tuning, chambers, colony_base, exploration, population, lineage)
        ThreadingHTTPServer.__init__(self, ('127.0.0.1', port), EditorHandler)
        self.write_lock = Lock()
        self.comparison_lock = Lock()
        self.comparison = None
        self.host = f'127.0.0.1:{self.server_port}'
        self.origin = f'http://{self.host}'


class EditorHandler(BaseHTTPRequestHandler):
    def send(self, status, content, mime):
        self.send_response(status)
        self.send_header('Content-Type', mime + '; charset=utf-8')
        self.send_header('Content-Length', str(len(content)))
        self.send_header('Cache-Control', 'no-store')
        self.send_header('X-Content-Type-Options', 'nosniff')
        self.send_header('Content-Security-Policy',
                         "default-src 'self'; style-src 'self' 'unsafe-inline'; frame-ancestors 'none'; base-uri 'none'")
        self.end_headers()
        self.wfile.write(content)

    def send_json(self, status, value):
        self.send(status, json.dumps(value, ensure_ascii=False).encode('utf-8'), 'application/json')

    def do_GET(self):
        if self.headers.get('Host') != self.server.host:
            self.send_json(HTTPStatus.FORBIDDEN, {'error': 'Open the editor at its loopback address.'})
        elif self.path in FILES:
            name, mime = FILES[self.path]
            content = (ASSETS / name).read_bytes()
            if mime == 'text/html':
                content = workshop_page(self.path, content)
            self.send(HTTPStatus.OK, content, mime)
        elif self.path in CATALOG_ROUTES:
            try:
                self.send_json(HTTPStatus.OK, self.server.catalog(
                    self.path, self.server.catalog_path(self.path).read_bytes()))
            except (ValueError, RuntimeError, OSError, subprocess.TimeoutExpired) as error:
                self.send_json(HTTPStatus.UNPROCESSABLE_ENTITY, error.response if isinstance(error, CatalogError) else {'error': str(error)})
        else:
            self.send_json(HTTPStatus.NOT_FOUND, {'error': 'Unknown route.'})

    def do_POST(self):
        if self.headers.get('Host') != self.server.host or self.headers.get('Origin') != self.server.origin:
            self.send_json(HTTPStatus.FORBIDDEN, {'error': 'Open the Workshop at its local address.'})
            return
        if self.path == '/api/compare/cancel':
            with self.server.comparison_lock:
                if self.server.comparison is not None:
                    self.server.comparison.set()
            self.send_json(HTTPStatus.OK, {})
            return
        if self.path in ('/api/explore/scout-preview', '/api/explore/rings', '/api/explore/trails'):
            try:
                size = int(self.headers.get('Content-Length', '0'))
                if not 0 < size <= 262144:
                    raise ValueError('Expected an exploration catalog of at most 256 KiB.')
                source = self.rfile.read(size).decode()
                if self.path.endswith('/trails'):
                    self.send_json(HTTPStatus.OK, read_catalog(self.server.bundle, source, '--preview-trails'))
                    return
                data = read_catalog(self.server.bundle, source, '--validate-exploration')
                self.send_json(HTTPStatus.OK, data['generated' if self.path.endswith('/rings') else 'scoutPreview'])
            except (ValueError, RuntimeError, OSError, subprocess.TimeoutExpired) as error:
                self.send_json(HTTPStatus.UNPROCESSABLE_ENTITY, {'error': str(error)})
            return
        if self.path == '/api/colony-base/laying':
            try:
                size = int(self.headers.get('Content-Length', '0'))
                if not 0 < size <= 256:
                    raise ValueError('Expected two intervals and two sample bonuses.')
                source = self.rfile.read(size).decode()
                self.send_json(HTTPStatus.OK, read_catalog(self.server.bundle, source, '--preview-laying'))
            except (ValueError, RuntimeError, OSError, subprocess.TimeoutExpired) as error:
                self.send_json(HTTPStatus.UNPROCESSABLE_ENTITY, {'error': str(error)})
            return
        if self.path == '/api/chambers/price-preview':
            self.preview_chamber_prices()
            return
        if self.path != '/api/compare':
            self.send_json(HTTPStatus.NOT_FOUND, {'error': 'Unknown route.'})
            return
        cancelled = Event()
        with self.server.comparison_lock:
            occupied = self.server.comparison is not None
            if not occupied:
                self.server.comparison = cancelled
        if occupied:
            self.send_json(HTTPStatus.CONFLICT, {'error': 'A comparison is already running.'})
            return
        try:
            size = int(self.headers.get('Content-Length', '0'))
            if not 0 < size <= 262144:
                raise ValueError('Expected a JSON comparison request of at most 256 KiB.')
            request = json.loads(self.rfile.read(size))
            routes = CATALOG_ROUTES
            entries = request.get('drafts') if isinstance(request, dict) else None
            if not isinstance(entries, dict) or not entries or not entries.keys() <= set(routes):
                raise ValueError('Expected draft catalogs keyed by editor.')
            with self.server.write_lock:
                saved = [self.server.catalog_path(path).read_bytes() for path in routes]
            draft = list(saved)
            for index, route in enumerate(routes):
                if route not in entries:
                    continue
                entry = entries[route]
                if not isinstance(entry, dict) or not isinstance(entry.get('catalog'), dict):
                    raise ValueError('Expected a complete draft catalog.')
                if entry.get('revision') != revision(saved[index]):
                    name = CATALOG_NAMES[route]
                    self.send_json(HTTPStatus.CONFLICT, {'error': f'{name} changed on disk. Reload to review the older draft.'})
                    return
                draft[index] = json.dumps(entry['catalog'], allow_nan=False).encode('utf-8')
                self.server.catalog(route, draft[index])
            result = compare(self.server.bundle, saved, draft, cancelled, request.get('scenario', 'balanced'))
            self.send_json(HTTPStatus.OK, result)
        except (ValueError, RuntimeError, OSError, subprocess.TimeoutExpired) as error:
            self.send_json(HTTPStatus.UNPROCESSABLE_ENTITY, error.response if isinstance(error, CatalogError) else {'error': str(error)})
        finally:
            with self.server.comparison_lock:
                self.server.comparison = None

    def preview_chamber_prices(self):
        try:
            size = int(self.headers.get('Content-Length', '0'))
            if not 0 < size <= 262144:
                raise ValueError('Expected a JSON price preview request of at most 256 KiB.')
            request = json.loads(self.rfile.read(size))
            if not isinstance(request, dict) or not isinstance(request.get('catalog'), dict):
                raise ValueError('Expected a complete draft chamber catalog.')
            saved = self.server.chambers.read_bytes()
            if request.get('revision') != revision(saved):
                self.send_json(HTTPStatus.CONFLICT, {'error': 'Chamber prices changed on disk. Reload to preview.'})
                return
            payload = {key: request.get(key) for key in ('chamber', 'resource', 'first', 'last')}
            payload['saved'] = saved.decode('utf-8')
            payload['draft'] = json.dumps(request['catalog'], allow_nan=False)
            rows = read_catalog(self.server.bundle, json.dumps(payload), '--preview-chamber-prices')
            self.send_json(HTTPStatus.OK, rows)
        except (ValueError, RuntimeError, OSError, subprocess.TimeoutExpired) as error:
            response = error.response if isinstance(error, CatalogError) else {'error': str(error)}
            self.send_json(HTTPStatus.UNPROCESSABLE_ENTITY, response)

    def do_PUT(self):
        if self.headers.get('Host') != self.server.host or self.headers.get('Origin') != self.server.origin:
            self.send_json(HTTPStatus.FORBIDDEN, {'error': 'Save from the local editor tab.'})
            return
        if self.path not in CATALOG_ROUTES:
            self.send_json(HTTPStatus.NOT_FOUND, {'error': 'Unknown route.'})
            return
        try:
            size = int(self.headers.get('Content-Length', '0'))
            if not 0 < size <= 262144:
                raise ValueError('Expected a JSON save request of at most 256 KiB.')
            request = json.loads(self.rfile.read(size))
            if not isinstance(request, dict) or not isinstance(request.get('catalog'), dict):
                raise ValueError('Expected a complete catalog keyed by ID.')
            encoded = (json.dumps(request['catalog'], indent=2, ensure_ascii=False, allow_nan=False) + '\n').encode('utf-8')
            validated = self.server.catalog(self.path, encoded)
            path = self.server.catalog_path(self.path)
            with self.server.write_lock:
                if request.get('revision') != revision(path.read_bytes()):
                    self.send_json(HTTPStatus.CONFLICT, {'error': 'The balance file changed on disk. Reload before saving.'})
                    return
                atomic_write(path, encoded)
            self.send_json(HTTPStatus.OK, validated)
        except (ValueError, RuntimeError, OSError, subprocess.TimeoutExpired) as error:
            self.send_json(HTTPStatus.UNPROCESSABLE_ENTITY, error.response if isinstance(error, CatalogError) else {'error': str(error)})


def validate_catalogs(catalogs):
    invalid_json = False
    for path in catalogs.catalog_paths.values():
        try:
            json.loads(path.read_text(encoding='utf-8'))
        except (OSError, ValueError) as error:
            print(f'{path}: {error}', file=sys.stderr)
            invalid_json = True
    if invalid_json:
        return 1

    failed = False
    for route, path in catalogs.catalog_paths.items():
        try:
            catalogs.catalog(route, path.read_bytes())
        except (OSError, ValueError, RuntimeError, subprocess.TimeoutExpired) as error:
            print(f'{path}: {error}', file=sys.stderr)
            if isinstance(error, CatalogError):
                for location in error.response.get('locations', []):
                    print(f"  {location['record']} → {location['field']}", file=sys.stderr)
            failed = True
    if failed:
        return 1
    print(f'Validated {len(catalogs.catalog_paths)} Workshop catalogs.')
    return 0


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--port', type=int, default=8765, help='Port on 127.0.0.1')
    parser.add_argument('--sbt', default='sbt', help='Path to the project’s sbt executable')
    parser.add_argument('--skip-build', action='store_true', help='Use an existing balance runner build')
    parser.add_argument('--validate', action='store_true', help='Validate all saved balance catalogs in the terminal')
    args = parser.parse_args()
    if not args.skip_build:
        try:
            command = executable_command(
                args.sbt, 'set ThisBuild / offline := true', 'balance/fastOptJS'
            )
            subprocess.run(command, cwd=ROOT, check=True)
        except (FileNotFoundError, subprocess.CalledProcessError) as error:
            parser.error(str(error))
    try:
        bundle = balance_bundle()
        if args.validate:
            return validate_catalogs(WorkshopCatalogs(bundle))
        with EditorServer(args.port, bundle) as server:
            print(f'Open {server.origin} in your browser. Press Ctrl+C here to stop.', flush=True)
            server.serve_forever()
    except KeyboardInterrupt:
        pass
    except (OSError, ValueError) as error:
        parser.error(str(error))


if __name__ == '__main__':
    sys.exit(main())
