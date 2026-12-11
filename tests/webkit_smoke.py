"""Small production browser gate for WebKit at a phone viewport."""

from functools import partial
from http.server import ThreadingHTTPServer
import os
from pathlib import Path
from threading import Thread

from playwright.sync_api import expect, sync_playwright

from browser_helpers import ProductionHandler, ROOT, load_game, progressed_game, save_game, select_tab


def check(page, url):
    page.goto(url, wait_until="networkidle")
    expect(page.locator(".antidle-app")).to_be_visible()
    expand = page.get_by_role("button", name="Expand resource details", exact=True)
    expand.tap()
    expect(page.get_by_role("button", name="Collapse resource details", exact=True)).to_be_visible()

    select_tab(page, "Settings")
    page.get_by_role("button", name="Import backup", exact=True).press("Enter")
    dialog = page.locator("#importModal")
    expect(dialog).to_be_visible()
    expect(dialog.locator("#colony-save-data")).to_be_focused()
    page.keyboard.press("Escape")
    expect(dialog).to_be_hidden()

    load_game(page, progressed_game(save_game(page)))
    select_tab(page, "Explore")
    expect(page.locator(".hex-map .map-hex")).to_have_count(7)
    expect(page.locator(".map-hex.nest-hex")).to_have_attribute("aria-pressed", "true")


def main():
    artifacts = Path(os.environ.get("ANTIDLE_ARTIFACTS", "test-results"))
    with ThreadingHTTPServer(("127.0.0.1", 0), partial(ProductionHandler, directory=ROOT)) as server:
        Thread(target=server.serve_forever, daemon=True).start()
        try:
            with sync_playwright() as playwright, playwright.webkit.launch() as browser:
                page = browser.new_page(viewport={"width": 390, "height": 844}, is_mobile=True, has_touch=True)
                try:
                    check(page, f"http://127.0.0.1:{server.server_port}")
                except Exception:
                    artifacts.mkdir(parents=True, exist_ok=True)
                    page.screenshot(path=str(artifacts / "webkit-phone-failure.png"), timeout=5000)
                    raise
        finally:
            server.shutdown()
    print("PASS WebKit phone startup, resources, Import dialog, and Explore map", flush=True)


if __name__ == "__main__":
    main()
