"""Verify shared checkpoint snapshots and isolated slots on main and preview paths."""
from browser_helpers import *


class PreviewHandler(QuietHandler):
    def do_GET(self):
        for prefix in ('/pr-preview/pr-101', '/pr-preview/pr-102'):
            if self.path.startswith(prefix + '/'):
                self.path = self.path[len(prefix):]
        super().do_GET()


def check(browser, url, width):
    context = browser.new_context(viewport={'width': width, 'height': 850}, service_workers='block')
    page = context.new_page()
    page.goto(url)
    select_tab(page, 'Settings')
    page.get_by_role('button', name='Save now', exact=True).click()
    page.wait_for_function("localStorage.getItem('save') !== null")
    main_save = page.evaluate("localStorage.getItem('save')")
    assert main_save
    section = page.locator('details').filter(has=page.get_by_text('Playtest checkpoints', exact=True))
    expect(section).to_have_count(0)
    page.goto(url + 'pr-preview/pr-101/')
    select_tab(page, 'Settings')
    page.get_by_role('button', name='Import backup', exact=True).click()
    page.get_by_label('Import file', exact=True).set_input_files(
        {'name': 'main.save.txt', 'mimeType': 'text/plain', 'buffer': main_save.encode()}
    )
    page.get_by_role('button', name='Preview playtest import', exact=True).click()
    with context.expect_page() as opened:
        page.get_by_role('button', name='Import and open playtest tab', exact=True).click()
    page = opened.value
    expect(page.get_by_text('Playtest colony', exact=True)).to_be_visible()
    select_tab(page, 'Settings')
    section = page.locator('details').filter(has=page.get_by_text('Playtest checkpoints', exact=True))
    section.locator('summary').click()
    section.get_by_label('Checkpoint name').fill('First scout ready')
    section.get_by_role('button', name='Capture current colony').click()
    expect(section.get_by_text('First scout ready', exact=True)).to_be_visible()
    snapshot = page.evaluate("Object.entries(localStorage).find(([k]) => k.startsWith('antidle:playtest-checkpoint:v1:'))")
    for number in (101, 102):
        page.goto(url + f'pr-preview/pr-{number}/')
        select_tab(page, 'Settings')
        if section.get_attribute('open') is None:
            section.locator('summary').click()
        expect(section.get_by_text('First scout ready', exact=True)).to_be_visible()
        page.screenshot(path=f'/tmp/checkpoint-library-{width}.png')
        if number == 101:
            page.once('dialog', lambda dialog: dialog.accept())
        section.get_by_role('button', name='Open in playtest').click()
        expect(page.get_by_text('Playtest colony', exact=True)).to_be_visible()
        assert page.evaluate("(n) => localStorage.getItem('save:playtest:pr-preview:' + n)", number)
        assert page.evaluate("localStorage.getItem('save')") == main_save
        assert page.evaluate('(key) => localStorage.getItem(key)', snapshot[0]) == snapshot[1]
    context.close()


if __name__ == '__main__':
    with ThreadingHTTPServer(('127.0.0.1', 0), partial(PreviewHandler, directory=ROOT)) as server:
        Thread(target=server.serve_forever, daemon=True).start()
        with sync_playwright() as pw:
            browser = pw.chromium.launch(executable_path=shutil.which('chromium'))
            for width in (390, 1280):
                check(browser, f'http://127.0.0.1:{server.server_port}/', width)
            browser.close()
        server.shutdown()
    print('PASS checkpoint library phone and desktop')
