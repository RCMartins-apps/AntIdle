"""Grouped colony log at phone/desktop widths, after fastOptJS."""
from browser_helpers import *

expect.set_options(timeout=15000)


def check(page, width, url):
    now = datetime(2026, 11, 15, tzinfo=timezone.utc)
    page.clock.install(time=now)
    page.clock.pause_at(now + timedelta(seconds=1))
    page.goto(url, wait_until='networkidle')
    game = progressed_game(save_game(page))
    game['messages'] = [f'(1, -1): collected {n} sugar.' for n in range(10, 0, -1)] + [
        'Discovery: Wild Aphids!', 'Research completed: Brood Care.', 'An ant died of starvation.']
    game['events'] = [
        {
            'text': message,
            'category': {'Routine': {}},
            'group': {'source': '(1, -1)', 'resource': 'sugar', 'activity': 'haul'},
            'colonyTick': 7200 if n == 0 else 7150,
        }
        for n, message in enumerate(game['messages'][:10])
    ] + [
        {'text': game['messages'][10], 'category': {'Important': {}}, 'colonyTick': 7000},
        {'text': game['messages'][11], 'category': {'Important': {}}},
        {'text': game['messages'][12], 'category': {'Loss': {}}, 'colonyTick': 7180},
    ]
    # Simulate a loss arriving between two reports, keeping storage newest first.
    for history in (game['events'], game['messages']):
        history.insert(1, history.pop())
    load_game(page, game)
    select_tab(page, 'Settings')
    log = page.locator('.event-log')
    def category(name):
        return log.get_by_role('button', name=name, exact=True)

    timeline = log.locator('.log-timeline')
    expect(category('All')).to_have_attribute('aria-pressed', 'true')
    expect(timeline.locator('.log-loss')).to_contain_text('23m 56s')
    expect(timeline.locator('.log-important')).to_have_count(2)
    legacy = timeline.locator('.log-entry').filter(has_text='Research completed: Brood Care.')
    expect(legacy).to_have_count(1)
    expect(legacy.locator('.colony-log-time')).to_have_count(0)
    summary = timeline.locator('summary')
    expect(summary).to_contain_text('24m 0s ·')
    expect(summary).to_contain_text('collected 10 sugar.')
    expect(summary).to_contain_text('10 reports')
    if output := os.environ.get('ANTIDLE_ARTIFACTS'):
        log.screenshot(path=os.path.join(output, f'colony-log-{width}.png'))
    summary.click()
    expect(timeline.locator('details .log-entry:visible')).to_have_count(9)
    page.clock.run_for(400)
    expect(timeline.locator('details')).to_have_attribute('open', '')
    category('Losses').press('Enter')
    expect(category('Losses')).to_be_focused()
    expect(category('Losses')).to_have_attribute('aria-pressed', 'true')
    expect(timeline.locator('.log-entry')).to_have_count(1)
    expect(timeline).to_contain_text('starvation')
    category('Important').click()
    expect(timeline.locator('.log-entry')).to_have_count(2)
    expect(timeline).to_contain_text('Discovery: Wild Aphids!')
    category('Notices').click()
    expect(timeline).to_have_text('No matching events.')
    category('Routine').click()
    expect(summary).to_contain_text('10 reports')
    expect(timeline.locator('.log-loss')).to_have_count(0)
    category('All').click()
    expect(timeline.locator('.log-loss')).to_have_count(1)
    save_game(page)
    page.reload(wait_until='networkidle')
    select_tab(page, 'Settings')
    expect(summary).to_contain_text('10 reports')
    expect(timeline.locator('.log-loss')).to_contain_text('starvation')
    game.pop('events')
    game['messages'] = ['Old colony notice', 'Aging: 2 workers lost.']
    load_game(page, game)
    select_tab(page, 'Settings')
    category('Notices').click()
    expect(timeline).to_have_text('Old colony notice')
    expect(timeline.locator('.colony-log-time')).to_have_count(0)
    category('Losses').click()
    expect(timeline).to_have_text('Aging: 2 workers lost.')
    assert_fits(page, width)
    print(f'PASS colony log {width}px: significant events, grouped routine reports and stable disclosure', flush=True)


def run(check):
    server = ThreadingHTTPServer(('127.0.0.1', 0), partial(QuietHandler, directory=str(ROOT)))
    Thread(target=server.serve_forever, daemon=True).start()
    try:
        with sync_playwright() as p:
            args = {'headless': True, 'executable_path': shutil.which('chromium')}
            proxy = os.environ.get('HTTPS_PROXY') or os.environ.get('https_proxy')
            if proxy: args['proxy'] = {'server': proxy, 'bypass': '127.0.0.1,localhost'}
            browser = p.chromium.launch(**args)
            for width in (320, 390, 1280):
                context = browser.new_context(viewport={'width': width, 'height': 844}, is_mobile=width <= 767, has_touch=width <= 767)
                try: check(context.new_page(), width, f'http://127.0.0.1:{server.server_port}')
                finally: context.close()
            browser.close()
    finally:
        server.shutdown()
        server.server_close()

if __name__ == '__main__': run(check)
