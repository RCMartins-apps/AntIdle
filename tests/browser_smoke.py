"""Responsive UI regression checks. See README.md for browser setup."""

import base64
import copy
from datetime import datetime, timedelta, timezone
from functools import partial
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer
import json
import os
from pathlib import Path
import shutil
from threading import Thread

from playwright.sync_api import expect, sync_playwright

ROOT = Path(__file__).resolve().parents[1]
UNIT = 10000  # Constants.u: game resources use fixed-point integers.


class QuietHandler(SimpleHTTPRequestHandler):
    def log_message(self, *_args):
        pass


def expand_resources(page):
    """Open the full panel when a regression inspects rates or resource details."""
    expect(page.locator('.resources-column .game-panel')).to_be_attached()
    toggle = page.get_by_role('button', name='Expand resource details', exact=True)
    if toggle.is_visible():
        toggle.click()


def select_tab(page, name):
    """Navigate using the same visible groups as a mobile player."""
    name = 'Jobs' if name == 'Tasks' else name
    expect(page.locator('.antidle-app[data-mobile-navigation=ready]')).to_be_attached()
    nav = page.locator('.mobile-bottom-nav')
    if nav.is_visible():
        group = {'Jobs': 'Nest', 'Chambers': 'Nest', 'Purchased': 'Upgrades', 'Discoveries': 'Explore', 'Territory': 'Explore', 'Milestones': 'Lineage'}.get(name, name)
        if name == 'Milestones' and not nav.get_by_role('button', name='Lineage', exact=True).is_visible():
            group = 'Settings'
        nav.get_by_role('button', name=group, exact=True).click()
        if name=='Settings' and page.get_by_role('tab',name='Settings',exact=True).is_visible():
            page.get_by_role('tab',name='Settings',exact=True).click()
        if name in ['Nest', 'Explore', 'Upgrades', 'Lineage']:
            page.get_by_role('tab', name={'Nest':'Brood','Explore':'Map','Upgrades':'Available','Lineage':'Founding','Settings':'Settings'}[name], exact=True).click()
        if name == 'Jobs':
            page.get_by_role('tab', name='Jobs', exact=False).click()
        if name in ['Chambers', 'Purchased', 'Discoveries', 'Territory', 'Milestones']:
            page.get_by_role('tab', name=name, exact=True).click()
    else:
        page.get_by_role('tab', name={'Chambers': 'Nest', 'Purchased': 'Upgrades'}.get(name, name), exact=name != 'Jobs').click()


def open_brood_options(page):
    options = page.locator('.brood-options-details')
    if options.get_attribute('open') is None:
        options.locator(':scope > summary').click()


def read_saved_slot(page, key='save'):
    return page.evaluate("""key => {
        const preview = key.match(/:pr-preview:[0-9]+$/)?.[0] ?? '';
        const read = () => localStorage.getItem(key);
        return navigator.locks?.request('antidle:save' + preview, read) ?? read();
    }""", key)


def save_game(page):
    select_tab(page, "Settings")
    page.get_by_role("button", name="Manual Save", exact=True).click()
    return json.loads(base64.b64decode(read_saved_slot(page)))


def load_game(page, game):
    page.evaluate("save => localStorage.setItem('save', save)", json.dumps(game))
    page.reload(wait_until="networkidle")
    expect(page.locator(".antidle-app")).to_be_visible()
    expand_resources(page)


def select_expedition(page, destination):
    """Move the mobile carousel; desktop retains the comparison grid."""
    carousel = page.locator(".destination-carousel")
    if not carousel.is_visible():
        return
    name = destination.removeprefix("Explore ").removeprefix("Raid ")
    cards = page.locator(".exploration-destination").evaluate_all(
        "nodes => nodes.map(n => ({id: n.dataset.destination, name: n.querySelector('button').textContent.trim().replace(/^(Explore|Raid) /, '')}))")
    target = next((i for i, card in enumerate(cards) if card["id"] == destination or card["name"] == name), None)
    if target is None:
        return
    selected = page.locator(".exploration-destination.destination-selected").get_attribute("data-destination")
    current = next(i for i, card in enumerate(cards) if card["id"] == selected)
    forward = (target - current) % len(cards)
    backward = (current - target) % len(cards)
    control = "Next destination" if forward <= backward else "Previous destination"
    for _ in range(min(forward, backward)):
        page.get_by_role("button", name=control, exact=True).click()



def assert_fits(page, width):
    assert page.evaluate("document.documentElement.scrollWidth") <= width
    for button in page.get_by_role("button").all():
        if button.is_visible():
            box = button.bounding_box()
            assert box["x"] >= 0 and box["x"] + box["width"] <= width + 1
            if width <= 767:
                minimum_height = 32 if button.evaluate("el => !!el.closest('.catchup-controls')") else 44
                assert box["height"] >= minimum_height, button.inner_text()


def assert_touching_hexes(page):
    """Every axial neighbor shares both endpoints of a complete hex edge."""
    import math
    tiles = page.locator('.hex-map .map-hex').evaluate_all("""nodes => nodes.map(el => {
        const b = el.getBoundingClientRect(), map = el.closest('.hex-map').getBoundingClientRect();
        return {q:Number(el.dataset.q),r:Number(el.dataset.r),x:b.x,y:b.y,w:b.width,h:b.height,
            map:{x:map.x,y:map.y,w:map.width,h:map.height}};
    })""")
    def vertices(t):
        return [(t['x']+x*t['w'],t['y']+y*t['h']) for x,y in [(.25,0),(.75,0),(1,.5),(.75,1),(.25,1),(0,.5)]]
    adjacent = 0
    for index,t in enumerate(tiles):
        assert t['w'] >= 44 and t['h'] >= 44, t
        assert abs(t['h']-math.sqrt(3)*t['w']/2) < .5, t
        m=t['map']
        assert t['x'] >= m['x']-.5 and t['y'] >= m['y']-.5, t
        assert t['x']+t['w'] <= m['x']+m['w']+.5 and t['y']+t['h'] <= m['y']+m['h']+.5, t
        for other in tiles[index+1:]:
            dq,dr=t['q']-other['q'],t['r']-other['r']
            if max(abs(dq),abs(dr),abs(dq+dr)) != 1:
                continue
            adjacent += 1
            shared=sum(any(math.hypot(x-u,y-v)<.5 for u,v in vertices(other)) for x,y in vertices(t))
            assert shared==2,(t,other,shared)
    assert adjacent >= 6, tiles


def assert_hex_selection(page):
    from urllib.parse import unquote
    selected = page.locator('.map-hex[aria-pressed="true"]')
    expect(selected).to_have_count(1)
    selected.click()  # Use pointer selection, independently of keyboard focus.
    expect(selected).to_have_css('box-shadow', 'none')
    border = unquote(selected.evaluate("el => getComputedStyle(el, '::after').backgroundImage"))
    assert '<polygon' in border and '#087cf1' in border and '<rect' not in border, border
    page.locator('.nest-hex').focus()
    page.keyboard.press('Tab')
    focused = page.locator('.map-hex:focus-visible')
    expect(focused).to_have_count(1)
    expect(focused).to_have_css('outline-style', 'none')
    focus_border = unquote(focused.evaluate("el => getComputedStyle(el, '::after').backgroundImage"))
    assert '<polygon' in focus_border and 'stroke-dasharray' in focus_border and '#08477b' in focus_border, focus_border
    selected.click()


def progressed_game(initial):
    game = copy.deepcopy(initial)
    # This fixture replaces capacities, so discard any bases from its source save.
    game.pop("chamberCapacityBase", None)
    for group in ("actions", "tabs", "resources"):
        for key in game["unlocks"][group]:
            game["unlocks"][group][key] = True
    for resource in game["basicResources"].values():
        resource["amount"] = 100000 * UNIT
        if resource["maxAmount"] != 9223372036854775807:
            resource["maxAmount"] = 100000 * UNIT
    game["ants"]["standardWorkersUnlocked"] = True
    game["ants"]["workers"] = 300 * UNIT
    game["ants"]["tasks"] = [
        [{"SugarCollector": {}}, 0],
        [{"Tunneler": {}}, 0],
        [{"Explorer": {}}, 0],
    ]
    game["nestAttributes"]["maxAnts"] = 1000 * UNIT
    game["nestAttributes"]["maxEggs"] = 500 * UNIT
    for upgrade in game["upgrades"]["upgrades"]:
        upgrade["show"] = True
    return game


def check_nest_capacity(page, initial):
    game = progressed_game(initial)
    game["ants"]["workers"] = 0
    game["nestAttributes"]["chambers"]["nestChamber"]["level"] = 3
    game["basicResources"]["tunnelingSpace"] = {"amount": 2000 * UNIT, "maxAmount": 3500 * UNIT}
    load_game(page, game)
    restored = save_game(page)
    assert restored["version"] == 6
    assert restored["basicResources"]["tunnelingSpace"]["maxAmount"] == 3500 * UNIT
    select_tab(page, "Nest")
    page.get_by_label("Details for Expand Nest", exact=True).click()
    expect(page.locator("details[open]")).to_contain_text("+500 tunneling space capacity")
    page.get_by_role("button", name="Expand Nest", exact=False).click()
    page.clock.run_for(400)
    upgraded = save_game(page)
    assert upgraded["nestAttributes"]["chambers"]["nestChamber"]["level"] == 4
    assert upgraded["basicResources"]["tunnelingSpace"]["maxAmount"] == 4000 * UNIT
    page.clock.run_for(1000)
    assert save_game(page)["basicResources"]["tunnelingSpace"]["maxAmount"] == 4000 * UNIT
    page.reload(wait_until="networkidle")
    assert save_game(page)["basicResources"]["tunnelingSpace"]["maxAmount"] == 4000 * UNIT
    game["nestAttributes"]["chambers"]["nestChamber"]["level"] = 0
    load_game(page, game)
    page.clock.run_for(400)
    assert save_game(page)["basicResources"]["tunnelingSpace"]["maxAmount"] == 3500 * UNIT
    # Current-version saves keep their stored capacity, including other bonuses.
    game["nestAttributes"]["chambers"]["nestChamber"]["level"] = 3
    game["basicResources"]["tunnelingSpace"]["maxAmount"] = 7250 * UNIT
    load_game(page, game)
    page.clock.run_for(400)
    assert save_game(page)["basicResources"]["tunnelingSpace"]["maxAmount"] == 7250 * UNIT
    print("PASS nest capacity: current save preservation, upgrades, stable ticks, save reload")


def check_compact_details(page):
    before = save_game(page)
    select_tab(page, "Nest")
    action = page.locator(".action-cell").filter(has=page.get_by_role("button", name="Raise Worker Egg", exact=True))
    primary = action.get_by_role("button", name="Raise Worker Egg", exact=True)
    toggle = action.get_by_label("Details for Raise Worker Egg", exact=True)
    panel = action.locator(".action-details")
    assert panel.get_attribute("open") is None
    expect(toggle.locator("svg")).to_have_count(1)
    icon_box, button_box = toggle.bounding_box(), primary.bounding_box()
    assert icon_box["width"] >= 44 and icon_box["height"] >= 44
    assert button_box["x"] + button_box["width"] <= icon_box["x"]
    assert abs(icon_box["y"] - button_box["y"]) <= 1
    closed_height = action.bounding_box()["height"]
    # The closed disclosure adds no row below the action and its visible costs.
    assert closed_height <= button_box["height"] + action.locator(".action-costs").bounding_box()["height"] + 18
    toggle.focus()
    toggle.press("Space")
    expect(panel).to_have_attribute("open", "")
    expect(panel).to_contain_text("Shared laying queue")
    assert action.bounding_box()["height"] > closed_height
    expect(action.locator(".action-costs")).to_be_visible()
    toggle.press("Enter")
    assert panel.get_attribute("open") is None
    assert abs(action.bounding_box()["height"] - closed_height) <= 1
    after = save_game(page)
    assert (after["ants"], after["basicResources"]) == (before["ants"], before["basicResources"])


def check_chamber_bonuses(page, initial):
    def capacities(game):
        return {
            "ants": game["nestAttributes"]["maxAnts"],
            "eggs": game["nestAttributes"]["maxEggs"],
            "sugar": game["basicResources"]["sugar"]["maxAmount"],
            "tunneling": game["basicResources"]["tunnelingSpace"]["maxAmount"],
        }

    for name, chamber, increases, details in (
        ("Expand Nest", "nestChamber", {"ants": 10, "tunneling": 500},
         ("+10 colony slots", "+500 tunneling space capacity")),
        ("Queen's Chamber", "queenChamber", {"ants": 5, "eggs": 2},
         ("+5 colony slots", "+2 brood places")),
        ("Food Storage Chamber", "foodStorageChamber", {"sugar": 1000},
         ("+1000 sugar capacity",)),
    ):
        game = progressed_game(initial)
        game["ants"]["workers"] = 0
        game["world"]["lastUpdateTime"] = page.evaluate("Date.now()")
        load_game(page, game)
        page.get_by_label(f"Details for {name}", exact=True).click()
        for text in details:
            expect(page.locator("details[open]")).to_contain_text(text)
        page.get_by_role("button", name=name, exact=False).click()
        page.clock.run_for(200)
        result = save_game(page)
        assert result["nestAttributes"]["chambers"][chamber]["level"] == (
            game["nestAttributes"]["chambers"][chamber]["level"] + 1
        )
        assert capacities(result) == {
            key: value + increases.get(key, 0) * UNIT
            for key, value in capacities(game).items()
        }, name
        assert result["nestAttributes"]["buildQueue"] == []
        page.clock.run_for(400)
        assert capacities(save_game(page)) == capacities(result)
        page.reload(wait_until="networkidle")
        assert capacities(save_game(page)) == capacities(result)

    game = progressed_game(initial)
    game["ants"]["workers"] = 10 * UNIT
    game["nestAttributes"]["chambers"]["nestChamber"]["level"] = 3
    game["basicResources"]["knowledge"]["amount"] = 0
    game["world"]["lastUpdateTime"] = page.evaluate("Date.now()")
    load_game(page, game)
    page.clock.run_for(200)
    result = save_game(page)
    assert result["basicResources"]["knowledge"]["amount"] == 0
    print("PASS shared chamber bonuses: displayed and applied caps, Queen ant capacity bonus, income, save reload")


def run_checks(browser, url):
    outcomes = {}
    for width in (320, 390, 767, 768, 844, 1024, 1920):
        context = browser.new_context(
            viewport={"width": width, "height": 844},
            is_mobile=width <= 767,
            has_touch=width <= 767,
        )
        page = context.new_page()
        errors = []
        page.on("pageerror", lambda error: errors.append(str(error)))
        # Freeze simulation time so desktop/mobile action results can be compared exactly.
        now = datetime(2026, 10, 31, tzinfo=timezone.utc)
        page.clock.install(time=now)
        page.clock.pause_at(now + timedelta(milliseconds=100))
        page.goto(url, wait_until="networkidle")
        # Ensure Bootstrap loaded and the queen can start the first egg.
        small = page.get_by_role("button", name="Raise Small Worker Egg", exact=True)
        expect(small).to_have_css("background-color", "rgb(13, 110, 253)")
        expect(small).to_be_enabled()
        expect(page.get_by_role("button", name="Gather Sugar", exact=True)).to_have_count(0)
        initial = save_game(page)
        assert initial["basicResources"]["sugar"]["amount"] == 10 * UNIT
        page.reload(wait_until="networkidle")
        assert save_game(page)["basicResources"] == initial["basicResources"]
        assert_fits(page, width)

        game = progressed_game(initial)
        load_game(page, game)
        if width <= 767:
            check_compact_details(page)
        for row in page.locator(".resource-row:visible").all():
            expect(row.locator(".resource-name .resource-icon svg")).to_have_count(1)
            assert row.locator(".resource-name").inner_text().strip()
            label_box = row.locator(".resource-label").bounding_box()
            amount_box = row.locator(".resource-amount").bounding_box()
            assert label_box["x"] + label_box["width"] <= amount_box["x"] + 1
        for tab in ("Nest", "Jobs", "Upgrades", "Explore", "Settings"):
            page.get_by_role("tab", name=tab, exact=tab != "Jobs").click()
            assert_fits(page, width)
            for cell in page.locator(".action-cell:visible").all():
                expect(cell.locator(".action-costs")).to_be_visible()
                assert cell.locator(".action-costs").inner_text().strip()
                for cost in cell.locator(".action-costs .action-cost").all():
                    expect(cost.locator(".resource-icon svg")).to_have_count(1)
                    assert cost.get_attribute("title")
                    assert cost.get_attribute("aria-label")
                    expect(cost.locator(".visually-hidden")).to_have_count(1)

        select_tab(page, "Nest")
        page.get_by_role("button", name="Expand Nest", exact=True).click()
        queued = page.locator(".build-task")
        expect(queued).to_have_count(1)
        assert_fits(page, width)
        queued.click()
        expect(queued).to_have_count(0)
        page.get_by_role("button", name="Expand Nest", exact=True).click()
        queued.press("Enter")
        expect(queued).to_have_count(0)

        for multiplier, modifiers in ((1, []), (10, ["Control"]), (25, ["Shift"]), (250, ["Control", "Shift"])):
            load_game(page, game)
            if width <= 767:
                open_brood_options(page)
                page.locator(".nest-brood").get_by_label("Action amount").select_option(str(multiplier))
                modifiers = []
                page.get_by_label("Details for Raise Worker Egg", exact=True).click()
                expect(page.locator("details[open] .action-result")).to_be_empty()
            page.get_by_role("button", name="Raise Worker Egg", exact=False).click(modifiers=modifiers)
            select_tab(page, "Tasks")
            if width <= 767:
                page.locator("#tasks-action-amount").select_option(str(multiplier))
            page.get_by_role("button", name="Assign Sugar Collector", exact=True).click(modifiers=modifiers)
            page.get_by_role("button", name="Remove Sugar Collector", exact=True).click(modifiers=modifiers)
            page.get_by_role("button", name="Assign Tunneler", exact=True).click(modifiers=modifiers)
            result = save_game(page)
            actual = (result["ants"], result["basicResources"])
            if multiplier in outcomes:
                assert actual == outcomes[multiplier], (width, multiplier)
            else:
                outcomes[multiplier] = actual
            assert result["ants"]["eggOrders"] == multiplier
            assert result["ants"]["eggsAndLarvae"] == []
            assert result["ants"]["tasks"][1][1] == multiplier * UNIT

        # Visible batch price follows what will actually be bought, including partial batches.
        partial = progressed_game(initial)
        partial["basicResources"]["sugar"]["amount"] = 35 * UNIT
        partial["ants"]["workers"] = 0
        load_game(page, partial)
        if width <= 767:
            open_brood_options(page)
            page.locator(".nest-brood").get_by_label("Action amount").select_option("10")
            batch_modifiers = []
        else:
            page.keyboard.down("Control")
            batch_modifiers = ["Control"]
        egg_action = page.locator(".action-cell").filter(has=page.get_by_role("button", name="Raise Worker Egg", exact=False))
        expect(egg_action.locator(".action-costs")).to_contain_text("35/30 sugar")
        page.get_by_role("button", name="Raise Worker Egg", exact=False).click(modifiers=batch_modifiers)
        if width > 767:
            page.keyboard.up("Control")
        bought = save_game(page)
        assert bought["basicResources"]["sugar"]["amount"] == 35 * UNIT
        assert bought["ants"]["eggOrders"] == 3
        assert bought["ants"]["eggsAndLarvae"] == []
        page.clock.run_for(200)
        laid = save_game(page)
        assert laid["basicResources"]["sugar"]["amount"] == 25 * UNIT
        assert laid["ants"]["eggOrders"] == 2
        assert len(laid["ants"]["eggsAndLarvae"]) == 1
        select_tab(page, "Nest")
        expect(egg_action.locator(".action-costs")).to_contain_text("25/20 sugar" if width <= 767 else "25/10 sugar")
        load_game(page, game)

        if width <= 767:
            blocked = copy.deepcopy(game)
            blocked["basicResources"]["sugar"]["amount"] = 0
            load_game(page, blocked)
            expect(page.get_by_role("button", name="Raise Worker Egg", exact=True)).to_be_disabled()
            page.get_by_label("Details for Raise Worker Egg", exact=True).click()
            expect(page.locator(".action-details[open]")).to_contain_text("Shared laying queue")
            load_game(page, game)

        # Crossing the breakpoint must restore desktop shortcuts and mobile details.
        page.set_viewport_size({"width": 1920, "height": 844})
        select_tab(page, "Nest")
        page.get_by_label("Details for Raise Worker Egg", exact=True).click()
        expect(page.locator(".action-details[open]")).to_contain_text("Shared laying queue")
        page.get_by_label("Details for Raise Worker Egg", exact=True).click()
        page.set_viewport_size({"width": 390, "height": 844})
        page.get_by_label("Details for Raise Worker Egg", exact=True).click()
        expect(page.locator("details[open]")).to_contain_text("Shared laying queue")
        assert_fits(page, 390)
        if width == 390:
            check_nest_capacity(page, initial)
            check_chamber_bonuses(page, initial)
        assert not errors, errors
        print(f"PASS {width}px: layout, tabs, saves, batch parity, resize")
        context.close()


if __name__ == "__main__":
    assert (ROOT / "target/scala-2.13/antidle-fastopt/main.js").exists(), "Run sbt fastOptJS first"
    server = ThreadingHTTPServer(("127.0.0.1", 0), partial(QuietHandler, directory=str(ROOT)))
    Thread(target=server.serve_forever, daemon=True).start()
    try:
        with sync_playwright() as playwright:
            launch = {"headless": True}
            chromium = os.environ.get("CHROMIUM_PATH") or shutil.which("chromium")
            if chromium:
                launch["executable_path"] = chromium
            proxy = os.environ.get("HTTPS_PROXY") or os.environ.get("https_proxy")
            if proxy:
                launch["proxy"] = {"server": proxy, "bypass": "127.0.0.1,localhost"}
            browser = playwright.chromium.launch(**launch)
            try:
                run_checks(browser, f"http://127.0.0.1:{server.server_port}")
            finally:
                browser.close()
    finally:
        server.shutdown()
        server.server_close()
