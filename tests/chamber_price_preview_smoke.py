"""Check the Workshop price preview against the real browser and pricing engine."""
from pathlib import Path
import shutil
import sys
from threading import Thread

from playwright.sync_api import expect, sync_playwright

from upgrade_editor_browser_smoke import EditorServer, balance_bundle


def main():
    with EditorServer(0, balance_bundle()) as server:
        Thread(target=server.serve_forever, daemon=True).start()
        try:
            with sync_playwright() as playwright:
                chromium = shutil.which('chromium')
                browser = playwright.chromium.launch(**({'executable_path': chromium} if chromium else {}))
                for width in (390, 1280):
                    page = browser.new_page(viewport={'width': width, 'height': 850})
                    page.goto(server.origin + '/chambers')
                    page.get_by_label('Chamber', exact=True).select_option('Nest')
                    panel = page.locator('#price-preview')
                    panel.get_by_text('Prices by level', exact=True).click()

                    def prices(level):
                        return panel.get_by_role('row', name=f'Level {level} ', exact=False).get_by_role('cell')

                    expect(prices(1)).to_have_text(['20', '20'])
                    expect(prices(2)).to_have_text(['30', '30'])
                    expect(panel.locator('caption svg')).to_be_visible()
                    base = page.get_by_role('group', name='Tunneling Space', exact=True).get_by_label('Base', exact=True)
                    base.fill('20.0001')
                    expect(prices(2)).to_have_text(['30', '30.0001'])
                    page.get_by_role('button', name='Undo', exact=True).click()
                    expect(prices(2)).to_have_text(['30', '30'])
                    page.get_by_role('button', name='Redo', exact=True).click()
                    expect(prices(2)).to_have_text(['30', '30.0001'])
                    if width == 390 and len(sys.argv) > 1:
                        panel.screenshot(path=str(Path(sys.argv[1])))
                    panel.get_by_label('To level', exact=True).fill('20')
                    expect(prices(20)).to_have_text(['5250', '5250'])
                    panel.get_by_label('From level', exact=True).fill('18')
                    expect(panel.get_by_role('row')).to_have_count(4)
                    assert page.evaluate('document.documentElement.scrollWidth') == width
                    panel.get_by_label('From level', exact=True).fill('30')
                    expect(panel.get_by_role('status')).to_contain_text('Choose a range')
                    panel.get_by_label('From level', exact=True).fill('1')
                    base.fill('-1')
                    expect(panel.get_by_role('status')).to_contain_text('Correct invalid chamber fields')
                    expect(panel.get_by_role('table')).to_have_count(0)
                    page.close()
                browser.close()
        finally:
            server.shutdown()
    print('PASS chamber price preview: first purchase, fixed-point rounding, price cap, range and invalid draft')


if __name__ == '__main__':
    main()
