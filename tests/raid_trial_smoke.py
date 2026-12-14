"""Run directly with Python against the isolated balance prototype."""
from pathlib import Path
import shutil
from playwright.sync_api import sync_playwright, expect


def run(browser, width):
    page = browser.new_page(viewport={'width': width, 'height': 820})
    url = 'http://127.0.0.1/raid.html'
    source = Path(__file__).resolve().parents[1] / 'tools/balance/raid.html'
    page.route(url, lambda route: route.fulfill(path=source))
    page.goto(url)
    page.click('summary')
    expect(page.locator('#launch')).to_be_disabled()
    for _ in range(2):
        page.click('#grow')
    page.fill('#crew', '15')
    expect(page.locator('#risk')).to_contain_text('50%')
    page.screenshot(path=f'/tmp/raid-{width}.png')
    page.evaluate('Math.random = () => 0.99')
    page.click('#launch')
    page.reload()
    page.click('#skip')
    expect(page.locator('#result')).to_contain_text('Defeat')
    page.click('summary')
    for _ in range(2):
        page.click('#grow')
    page.fill('#crew', '40')
    expect(page.locator('#risk')).to_contain_text('95%')
    page.evaluate('Math.random = () => 0')
    page.click('#launch')
    page.reload()
    page.click('#skip')
    expect(page.locator('#stock')).to_contain_text('100 protein')
    page.fill('#staff', '5')
    expect(page.locator('#rate')).to_have_text('+0.40')
    page.reload()
    page.click('#skip')
    expect(page.locator('#state')).to_have_text('Held territory')
    assert 148 <= page.evaluate("trial.protein") < 155
    assert page.evaluate('document.documentElement.scrollWidth <= innerWidth')
    page.screenshot(path=f'/tmp/held-{width}.png')
    page.close()


if __name__ == '__main__':
    with sync_playwright() as pw:
        browser = pw.chromium.launch(executable_path=shutil.which('chromium'))
        for width in (390, 1280):
            run(browser, width)
        browser.close()
