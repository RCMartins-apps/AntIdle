"""Persistent UI choices and safe fallback, after fastOptJS."""
from browser_helpers import *


def check(page, width, url):
    now = datetime(2026, 12, 10, tzinfo=timezone.utc)
    page.clock.install(time=now)
    page.clock.pause_at(now + timedelta(seconds=1))
    page.goto(url, wait_until='networkidle')
    game = progressed_game(save_game(page))
    page.evaluate("""() => {
        localStorage.setItem('antidle.ui.details.action.Raise Worker Egg', 'open');
        localStorage.setItem('antidle.ui.details.action.research.ImproveSugarCollectorTask1', 'open');
    }""")
    load_game(page, game)
    select_tab(page, 'Nest')
    worker = page.get_by_label('Details for Raise Worker Egg', exact=True)
    expect(worker.locator('..')).to_have_attribute('open', '')
    assert page.evaluate("localStorage.getItem('antidle.ui.details.action.Raise Worker Egg')") is None
    assert page.evaluate("localStorage.getItem('antidle.ui.details.action.brood.raise-worker-egg')") == 'open'

    select_tab(page, 'Upgrades')
    first = page.get_by_label('Details for Foraging Techniques 1', exact=True)
    second = page.get_by_label('Details for Foraging Techniques 2', exact=True)
    expect(first.locator('..')).to_have_attribute('open', '')
    expect(second.locator('..')).not_to_have_attribute('open', '')
    second.click()
    first.click()
    page.reload(wait_until='networkidle')
    select_tab(page, 'Upgrades')
    expect(first.locator('..')).not_to_have_attribute('open', '')
    expect(second.locator('..')).to_have_attribute('open', '')

    select_tab(page, 'Settings')
    page.get_by_role('button', name='Reset interface preferences', exact=True).click()
    assert page.evaluate("Object.keys(localStorage).filter(key => key.startsWith('antidle.ui.details.action.'))") == []
    select_tab(page, 'Nest')
    expect(worker.locator('..')).not_to_have_attribute('open', '')
    select_tab(page, 'Upgrades')
    expect(second.locator('..')).not_to_have_attribute('open', '')
    assert_fits(page, width)
    print(f'PASS {width}px: legacy migration, independent stable IDs, reload and reset', flush=True)


def run(check):
    server = ThreadingHTTPServer(('127.0.0.1', 0), partial(QuietHandler, directory=str(ROOT)))
    Thread(target=server.serve_forever, daemon=True).start()
    try:
        with sync_playwright() as p:
            args = {'headless': True, 'executable_path': shutil.which('chromium')}
            proxy = os.environ.get('HTTPS_PROXY') or os.environ.get('https_proxy')
            if proxy: args['proxy'] = {'server': proxy, 'bypass': '127.0.0.1,localhost'}
            browser = p.chromium.launch(**args)
            for width in (390, 1280):
                context = browser.new_context(viewport={'width': width, 'height': 844}, is_mobile=width <= 767, has_touch=width <= 767)
                try: check(context.new_page(), width, f'http://127.0.0.1:{server.server_port}')
                finally: context.close()
            browser.close()
    finally:
        server.shutdown()
        server.server_close()

if __name__ == '__main__': run(check)
