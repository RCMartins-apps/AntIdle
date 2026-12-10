"""Shared browser smoke-test fixtures, navigation, and assertions."""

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


class ProductionHandler(QuietHandler):
    def translate_path(self, path):
        return super().translate_path(path.replace('/antidle-fastopt/', '/antidle-opt/'))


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
    game["ants"]["standardWorkersUnlocked"] = True
    game["ants"]["workers"] = 300 * UNIT
    game["ants"]["tasks"] = [
        [{"SugarCollector": {}}, 0],
        [{"Tunneler": {}}, 0],
        [{"Explorer": {}}, 0],
    ]
    game["nestAttributes"]["chambers"]["nestChamber"]["level"] = 32
    game["nestAttributes"]["chambers"]["foodStorageChamber"]["level"] = 10
    for upgrade in game["upgrades"]["upgrades"]:
        upgrade["show"] = True
    return game
