"""Handcrafted hex exploration: phone/desktop controls, deterministic reveals,
finite knowledge/resources, save reload and stable selection. Run after fastOptJS.
Use ANTIDLE_PRODUCTION=1 after fullOptJS for the production bundle.
"""
import copy
from datetime import datetime, timedelta, timezone
from functools import partial
from http.server import ThreadingHTTPServer
import os
from pathlib import Path
import re
import shutil
from threading import Thread

from playwright.sync_api import expect, sync_playwright
from browser_helpers import assert_hex_selection, assert_touching_hexes, select_tab, ROOT, UNIT, QuietHandler, assert_fits, load_game, progressed_game, save_game, ProductionHandler


def check_map(page, width, url):
    errors = []
    page.on('pageerror', lambda error: errors.append(str(error)))
    now = datetime(2026, 11, 10, tzinfo=timezone.utc)
    page.clock.install(time=now)
    page.clock.pause_at(now + timedelta(seconds=1))
    page.goto(url, wait_until='networkidle')
    initial = save_game(page)
    assert initial['version'] == 8
    game = progressed_game(initial)
    game['ants'].update(workers=40 * UNIT, scouts=3 * UNIT, smallWorkers=0,
        tasks=[[{'SugarCollector': {}}, 40 * UNIT]], defaultTask={'SugarCollector': {}},
        eggsAndLarvae=[], eggOrders=0, scoutEggOrders=[])
    game['basicResources']['knowledge']['amount'] = 0
    game['basicResources']['protein']['amount'] = 0
    game['nestAttributes']['chambers']['nurseryChamber']['level'] = 1
    game['world']['saveSeed'] = 0  # This scenario studies (0, -1) first.
    game['exploration'].update(revealedSites=0, surveys={}, depleted={}, explorationParties=[])
    for upgrade in game['upgrades']['upgrades']:
        upgrade.update(show=False, unlocked=upgrade['name'] in ('UnlockExplorerTask', 'DefaultWorkers'))
    load_game(page, game)
    select_tab(page, 'Explore')
    expect(page.locator('.hex-map .map-hex')).to_have_count(7)
    assert_touching_hexes(page)
    nav_nest = page.locator('.mobile-bottom-nav [data-destination="nest"] svg')
    map_nest = page.locator('.nest-hex svg')
    expect(map_nest).to_have_attribute('viewBox', nav_nest.get_attribute('viewBox'))
    nest_path = nav_nest.locator('path').get_attribute('d')
    expect(map_nest.locator('path')).to_have_attribute('d', nest_path)
    expect(page.locator('.hex-map .map-terrain-icon svg')).to_have_count(7)
    expect(page.locator('.hex-map .map-hex:disabled')).to_have_count(6)
    for tile in page.locator('.hex-map .map-hex').all():
        box = tile.bounding_box()
        assert box['width'] >= 44 and box['height'] >= 44
    expect(page.locator('.exploration-progress')).to_have_count(0)
    page.get_by_role('button', name='3 scouts', exact=True).click()
    page.get_by_role('button', name='Explore Surroundings', exact=True).click()
    expect(map_nest.locator('path')).to_have_attribute('d', nest_path)
    sent = save_game(page)
    party = sent['exploration']['explorationParties'][0]
    assert party['scouts'] == 3 * UNIT and party['amountWorkers'] == 0 and party['mission'] == 'reveal'
    select_tab(page, 'Explore')
    expect(page.get_by_role('button', name='Explore Surroundings', exact=True)).to_be_disabled()
    page.clock.run_for(21000)
    expect(page.locator('.hex-map .map-hex:disabled')).to_have_count(5)
    tile = page.locator('.map-hex[data-site="woodland-edge"]')
    tile.click()
    expect(tile).to_have_attribute('aria-pressed', 'true')
    expect(tile).to_have_accessible_name('(0, -1), Search')
    expect(page.locator('.site-knowledge')).to_have_text('800 knowledge remaining')
    expect(page.locator('#map-worker-count')).to_have_count(0)
    assert page.locator('#scout-crew').bounding_box()['y'] >= page.locator('.hex-map').bounding_box()['y'] + page.locator('.hex-map').bounding_box()['height']
    expect(page.get_by_role('button', name='Search Site', exact=True)).to_have_text('Send 3 scouts')
    page.get_by_role('button', name='Search Site', exact=True).click()
    expect(tile).to_have_accessible_name(re.compile(r'Searching \d+%'))
    page.clock.run_for(61000)
    expect(tile).to_have_accessible_name('(0, -1), Search, Collect protein')
    expect(tile.locator('.map-hex-actions svg')).to_have_count(2)
    legend_path = page.locator('.map-action-legend span').filter(has_text='Search').locator('path').get_attribute('d')
    expect(tile.locator('.map-hex-actions path').first).to_have_attribute('d', legend_path)
    expect(tile.locator('.map-collect-resource.resource-icon-protein')).to_have_count(1)
    expect(page.locator('.site-haul .map-action-title .map-collect-resource.resource-icon-protein')).to_be_visible()
    expect(page.locator('.site-knowledge')).to_have_text('400 knowledge remaining')
    expect(tile).to_have_attribute('aria-pressed', 'true')
    collect = page.get_by_role('button', name='Collect Insects', exact=True)
    expect(collect).to_be_enabled()
    expect(collect.locator('.resource-icon-protein + span')).to_have_text(re.compile(r'^\d.* protein$'))
    artifacts = Path(os.environ.get('ANTIDLE_ARTIFACTS', '/tmp/antidle-map-browser'))
    artifacts.mkdir(parents=True, exist_ok=True)
    page.locator('.hex-exploration').screenshot(path=str(artifacts / f'compact-explore-{width}.png'))
    # No scrolling through unrelated destinations: only selected-site actions appear.
    expect(page.get_by_role('button', name='Collect Resin', exact=True)).to_have_count(0)
    assert_fits(page, width)
    studied = save_game(page)
    assert studied['basicResources']['knowledge']['amount'] == 400 * UNIT
    assert studied['exploration']['surveys']['woodland-edge'] == 1
    assert 'experience' not in studied['exploration']
    load_game(page, studied)
    select_tab(page, 'Explore')
    page.locator('.map-hex[data-site="woodland-edge"]').click()
    assert_hex_selection(page)
    expect(page.locator('.site-knowledge')).to_have_text('400 knowledge remaining')
    # At capacity collection is blocked; no finite deposit is wasted.
    full = copy.deepcopy(studied)
    full['basicResources']['protein']['amount'] = 100000 * UNIT
    load_game(page, full)
    select_tab(page, 'Explore')
    page.locator('.map-hex[data-site="woodland-edge"]').click()
    expect(page.get_by_role('button', name='Collect Insects', exact=True)).to_be_disabled()
    expect(page.get_by_role('button', name='Collect Insects', exact=True)).to_contain_text('No space for protein')
    expect(page.get_by_role('button', name='Collect Insects', exact=True).locator('.resource-icon-protein')).to_be_hidden()
    # Spent insect deposits retain the wild aphid source, without collection controls.
    depleted = copy.deepcopy(studied)
    depleted['exploration'].update(surveys={'woodland-edge': 3}, depleted={'woodland-edge': 800 * UNIT})
    load_game(page, depleted)
    select_tab(page, 'Explore')
    page.locator('.map-hex[data-site="woodland-edge"]').click()
    expect(page.locator('.map-site-card')).not_to_contain_text('Site exhausted')
    expect(page.locator('.map-hex[data-site="woodland-edge"]')).to_have_accessible_name('(0, -1), No available actions')
    expect(page.locator('.map-site-card button')).to_have_count(0)
    expect(page.locator('#map-worker-count')).to_have_count(0)
    assert_fits(page, width)
    page.screenshot(path=str(artifacts / f'map-{width}.png'), full_page=True)
    ring = copy.deepcopy(studied)
    inner_ids = ['woodland-edge', 'nectar-meadow', 'rotten-log', 'dry-clearing', 'fallen-pine', 'rival-food-cache']
    ring['exploration'].update(revealedSites=len(inner_ids), revealedHexIds=inner_ids,
                               surveys=dict.fromkeys(inner_ids, 1), depleted={})
    # A studied site can still lack a collection prerequisite (resin needs seep study 3).
    load_game(page, ring)
    select_tab(page, 'Explore')
    page.locator('.map-hex[data-site="rival-food-cache"]').click()
    expect(page.get_by_role('button', name='Raid Site', exact=True)).to_be_visible()
    assert_fits(page, width)
    if width == 390:
        page.locator('.map-site-card .site-haul').screenshot(path=str(artifacts / 'raid-site-390.png'))
    page.locator('.map-hex[data-site="fallen-pine"]').click()
    expect(page.locator('#map-worker-count')).to_have_count(0)
    expect(page.get_by_role('button', name='Collect Resin', exact=True)).to_have_count(0)
    nectar_hex = page.locator('.map-hex[data-site="nectar-meadow"]')
    expect(nectar_hex).to_have_accessible_name(re.compile(r'Collect sugar'))
    expect(nectar_hex.locator('.map-collect-resource.resource-icon-sugar')).to_have_count(1)
    expect(page.locator('.map-hex[data-site="fallen-pine"] .map-collect-resource')).to_have_count(0)
    nectar_hex.click()
    page.locator('.hex-map').screenshot(path=str(artifacts / f'ring-{width}.png'))
    expect(page.locator('.expedition-supplies')).not_to_be_visible()
    select_tab(page, 'Upgrades')
    supplies = page.get_by_role('button', name='Expedition Supplies 1', exact=True)
    expect(supplies).to_be_visible()
    supplies.click()
    expect(supplies).to_have_count(0)
    purchased = page.locator('.purchased-upgrades')
    expect(purchased).not_to_have_attribute('open', '')
    if width <= 767:
        select_tab(page, 'Purchased')
        expect(purchased.locator(':scope > summary')).not_to_be_visible()
    else:
        purchased.locator('summary').first.click()
    expect(purchased).to_contain_text('Expedition Supplies 1')
    expect(purchased.locator('.purchased-upgrade').filter(has_text='Expedition Supplies 1')).to_have_count(1)
    page.clock.run_for(600)
    expect(purchased).to_have_attribute('open', '')
    bought = save_game(page)
    assert next(u for u in bought['upgrades']['upgrades'] if u['name'] == 'ExpeditionSupplies1')['unlocked']
    load_game(page, bought)
    select_tab(page, 'Upgrades')
    expect(page.get_by_role('button', name='Expedition Supplies 1', exact=True)).to_have_count(0)
    expect(page.get_by_role('button', name='Expedition Supplies 2', exact=True)).to_be_visible()
    # UI preferences preserve the expanded purchase history across reloads.
    expect(page.locator('.purchased-upgrades')).to_have_attribute('open', '')
    expect(page.locator('.purchased-upgrades')).to_contain_text('Expedition Supplies 1')
    page.get_by_role('button', name='Expedition Supplies 2', exact=True).click()
    expect(page.locator('.purchased-upgrades')).to_have_attribute('open', '')
    expect(page.locator('.purchased-upgrades')).to_contain_text('Expedition Supplies 2')
    expect(page.get_by_role('button', name='Expedition Supplies 2', exact=True)).to_have_count(0)
    assert_fits(page, width)
    if width <= 767:
        select_tab(page, 'Purchased')
    page.locator('.purchased-upgrades').screenshot(path=str(artifacts / f'purchased-{width}.png'))
    select_tab(page, 'Explore')
    expect(page.locator('.expedition-supplies')).not_to_be_visible()
    outer = copy.deepcopy(ring)
    outer['ants']['lineage']['beyondWoodland'] = True
    outer_ids = inner_ids + ['aphid-thicket', 'fallen-oak']
    outer['exploration'].update(revealedSites=len(outer_ids), revealedHexIds=outer_ids)
    load_game(page, outer)
    select_tab(page, 'Explore')
    expect(page.locator('.hex-map.expanded .map-hex')).to_have_count(10)
    expect(page.locator('.map-hex[data-site="root-hollow"]')).to_have_accessible_name('Unexplored hexagon')
    outer_tile = page.locator('.map-hex[data-site="aphid-thicket"]')
    expect(outer_tile).to_have_accessible_name('(0, -2), Search')
    outer_tile.focus()
    page.keyboard.press('Enter')
    expect(page.locator('.map-site-card h5')).to_have_text('(0, -2)')
    expect(outer_tile).to_have_attribute('aria-pressed', 'true')
    assert_fits(page, width)
    page.locator('.explore-map-section').screenshot(path=str(artifacts / f'action-map-{width}.png'))
    load_game(page, outer)
    select_tab(page, 'Explore')
    expect(outer_tile).to_have_attribute('aria-pressed', 'true')

    check_mission_roster(page, width, ring, artifacts)
    check_trails(page, width, ring)
    check_aphids(page, width, ring)
    check_territory_guards(page, width, ring)
    assert not errors, errors
    print(f'PASS map {width}px: hex geometry, scout reveal/study, finite knowledge, selected-site controls, capacity block, depleted site and save reload', flush=True)


def staffing_counts(page, width, saved):
    select_tab(page, 'Jobs')
    worker_card = page.locator('.standard-worker-tasks')
    scout_card = page.locator('.scout-staffing')

    def rows(card):
        summary = card.locator(':scope > summary')
        if card.get_attribute('open') is None:
            summary.click()
        return {
            row.locator('dt').inner_text(): int(row.locator('dd').inner_text().replace(',', ''))
            for row in card.locator('.staffing-breakdown > div').all()
        }

    workers = rows(worker_card)
    scouts = rows(scout_card) if saved['ants']['scouts'] else {}
    assert sum(workers.values()) * UNIT == saved['ants']['workers'], workers
    assert sum(scouts.values()) * UNIT == saved['ants']['scouts'], scouts
    assert_fits(page, width)
    return workers, scouts


def check_mission_roster(page, width, ring, artifacts):
    ring = copy.deepcopy(ring)
    next(u for u in ring['upgrades']['upgrades'] if u['name'] == 'AdditionalExpeditionSlot')['unlocked'] = True
    load_game(page, ring)
    select_tab(page, 'Explore')
    page.locator('.map-hex[data-site="woodland-edge"]').click()
    page.get_by_role('button', name='Search Site', exact=True).click()
    page.get_by_role('button', name='Collect Insects', exact=True).click()
    roster = page.locator('.explore-mission-roster')
    summary = roster.locator('summary')
    missions = roster.locator('.map-mission')
    expect(summary).to_have_text('Active missions 2 / 2')
    search = missions.filter(has_text='Searching (0, -1)')
    collection = missions.filter(has_text='Collecting (0, -1)')
    expect(roster).not_to_contain_text('Woodland Edge')
    expect(collection.locator('.resource-icon-protein')).to_be_visible()
    for mission in (search, collection):
        page.locator('.map-hex.nest-hex').click()
        select_tab(page, 'Discoveries')
        mission.get_by_role('button', name='View on map · (0, -1)', exact=True).press('Enter')
        destination = page.locator('.map-hex[data-site="woodland-edge"]')
        expect(destination).to_have_attribute('aria-pressed', 'true')
        page.clock.run_for(100)
        expect(destination).to_be_focused()
        expect(destination).to_be_in_viewport()
        expect(destination).to_have_class(re.compile(r'\bmission-highlight\b'))
        mission.get_by_role('button', name='View on map · (0, -1)', exact=True).press('Enter')
        page.clock.run_for(100)
        expect(destination).to_have_class(re.compile(r'\bmission-highlight\b'))
        page.clock.run_for(1000)
        expect(destination).not_to_have_class(re.compile(r'\bmission-highlight\b'))
        expect(destination).to_have_attribute('aria-pressed', 'true')
    for tab in ('Discoveries', 'Territory', 'Explore'):
        select_tab(page, tab)
        expect(search).to_be_visible()
        expect(collection).to_be_visible()
    assert_fits(page, width)
    if width == 390:
        roster.screenshot(path=str(artifacts / 'mission-roster-390.png'))
    summary.click()
    select_tab(page, 'Discoveries')
    expect(summary).to_have_text('Active missions 2 / 2')
    expect(search).to_be_hidden()
    summary.click()
    saved = save_game(page)
    load_game(page, saved)
    select_tab(page, 'Territory')
    expect(search).to_be_visible()
    expect(collection).to_be_visible()
    timer = collection.locator('.mission-time')
    before = timer.inner_text()
    page.clock.run_for(1000)
    expect(timer).not_to_have_text(before)
    final_tick = max(party['targetTick'] for party in saved['exploration']['explorationParties'])
    page.clock.run_for((final_tick - saved['world']['currentTick'] + 5) * 200)
    expect(summary).to_have_text('Active missions 0 / 2')
    expect(missions).to_have_count(0)


def check_trails(page, width, base):
    game = copy.deepcopy(base)
    game['ants'].update(workers=100 * UNIT, scouts=5 * UNIT, smallWorkers=0,
        tasks=[[{'SugarCollector': {}}, 100 * UNIT]], defaultTask={'SugarCollector': {}},
        lineage={'foundings': 1, 'dna': 0, 'sharedPaths': False})
    game['nestAttributes']['chambers']['foodStorageChamber']['level'] = 99
    game['basicResources']['sugar']['amount'] = 10000 * UNIT
    for key in ['protein', 'water', 'resin']:
        game['basicResources'][key]['amount'] = 0
    game['exploration'].update(collectionTrails=[], depleted={}, explorationParties=[])
    load_game(page, game)
    select_tab(page, 'Explore')
    page.locator('.map-hex[data-site="nectar-meadow"]').click()
    expect(page.locator('.collection-trail')).to_have_count(0)
    crew = page.locator('#map-worker-count')
    expect(crew).to_have_attribute('min', '5')
    expect(crew).to_have_attribute('max', '50')
    expect(crew).to_have_attribute('step', '5')
    crew.fill('7')
    crew.press('Tab')
    expect(crew).to_have_value('5')
    page.get_by_role('button', name='Increase collection workers', exact=True).click()
    expect(crew).to_have_value('10')
    page.get_by_role('button', name='Decrease collection workers', exact=True).click()
    expect(crew).to_have_value('5')
    crew_controls = page.locator('.site-worker-controls')
    maximum = crew_controls.get_by_role('button', name='Max', exact=True)
    # Read both boxes together while the phone finishes scrolling the focused input.
    assert maximum.evaluate("""button => {
        const controls = button.getBoundingClientRect();
        const time = button.nextElementSibling.getBoundingClientRect();
        return time.left >= controls.right && time.top >= controls.top && time.top < controls.bottom;
    }""")
    expect(page.get_by_role('button', name='Fit crew', exact=False)).to_have_count(0)
    maximum.click()
    expect(crew).to_have_value('50')
    crew.fill('5')
    crew.press('Tab')
    page.get_by_role('button', name='Collect Nectar', exact=True).click()
    unlocked = save_game(page)
    assert len(unlocked['exploration']['explorationParties']) == 1
    unlocked['ants']['lineage']['sharedPaths'] = True
    load_game(page, unlocked)
    select_tab(page, 'Explore')
    page.locator('.map-hex[data-site="nectar-meadow"]').click()
    expect(crew).to_have_count(0)
    expect(page.get_by_role('button', name='Collect Nectar', exact=True)).to_have_count(0)
    expect(page.locator('.site-haul .map-action-title')).to_have_text('Collect Trail', use_inner_text=True)
    trail = page.locator('.collection-trail[data-route="nectar-meadow"]')
    preview = trail.locator('.trail-preview')
    expect(preview.locator('.resource-icon-sugar')).to_have_count(2)
    expect(preview).to_contain_text('sugar/s supplies')
    if width == 390 and os.environ.get('ANTIDLE_ARTIFACTS'):
        Path(os.environ['ANTIDLE_ARTIFACTS']).mkdir(parents=True, exist_ok=True)
        preview.screenshot(path=str(Path(os.environ['ANTIDLE_ARTIFACTS']) / 'trail-rates.png'))
    add = page.get_by_role('button', name='Assign 5 trail workers to (1, -1)', exact=True)
    for _ in range(3):
        add.click()
    expect(trail.locator('.trail-staffing')).to_have_text('15/50 workers')
    trail.get_by_role('button', name='Maximize trail workers at (1, -1)').click()
    expect(trail.locator('.trail-staffing')).to_have_text('50/50 workers')
    expect(add).to_be_disabled()
    expect(page.locator('.site-haul .info-details')).to_have_count(0)
    page.clock.run_for(1000)
    active = save_game(page)
    assert active['exploration']['collectionTrails'] == [{'destination': 'nectar-meadow', 'workers': 50 * UNIT}]
    assert active['exploration']['depleted']['nectar-meadow'] > 0
    assert len(active['exploration']['explorationParties']) == 1
    select_tab(page, 'Explore')
    expect(page.get_by_role('button', name='Collect Nectar', exact=True)).to_have_count(0)
    trail.get_by_role('button', name='Recall trail', exact=True).click()
    page.locator('.map-hex[data-site="woodland-edge"]').click()
    page.get_by_role('button', name='Assign 5 trail workers to (0, -1)', exact=True).click()
    page.clock.run_for(1000)
    saved = save_game(page)
    assert len(saved['exploration']['explorationParties']) == 1
    assert saved['basicResources']['protein']['amount'] > 0
    load_game(page, saved)
    select_tab(page, 'Explore')
    page.locator('.map-hex[data-site="woodland-edge"]').click()
    wood = page.locator('.collection-trail[data-route="woodland-edge"]')
    expect(wood.locator('.trail-staffing')).to_have_text('5/50 workers')
    full = copy.deepcopy(saved)
    full['basicResources']['protein']['amount'] = 100000 * UNIT
    load_game(page, full)
    select_tab(page, 'Explore')
    page.locator('.map-hex[data-site="woodland-edge"]').click()
    expect(wood.locator('.trail-status')).to_have_text('Storage full')
    page.clock.run_for(1000)
    paused = save_game(page)
    assert paused['exploration']['depleted'] == full['exploration']['depleted']
    workers, scouts = staffing_counts(page, width, paused)
    assert workers['Reserved for trails'] == 5 and workers['Away on expeditions'] == 5
    assert scouts['Guiding trails'] == 1
    if width == 390 and os.environ.get('ANTIDLE_ARTIFACTS'):
        artifacts = Path(os.environ['ANTIDLE_ARTIFACTS'])
        artifacts.mkdir(parents=True, exist_ok=True)
        page.locator('.standard-worker-tasks .staffing-breakdown').screenshot(path=str(artifacts / 'worker-staffing-390.png'))
    one_scout = copy.deepcopy(game)
    one_scout['ants']['scouts'] = UNIT
    one_scout['ants']['lineage']['sharedPaths'] = True
    load_game(page, one_scout)
    select_tab(page, 'Explore')
    page.locator('.map-hex[data-site="nectar-meadow"]').click()
    add.click()
    add.click()
    expect(trail.locator('.trail-staffing')).to_have_text('10/50 workers')
    expect(add).to_be_disabled()
    scout_cost = trail.get_by_role('img', name='scouts: 1 available, 2 required', exact=True)
    expect(scout_cost.locator('.text-danger')).to_have_text('1')
    expect(trail.get_by_role('img', name='workers: 90 available, 5 required', exact=True)).to_be_visible()
    no_scouts = copy.deepcopy(saved)
    no_scouts['ants']['scouts'] = 0
    load_game(page, no_scouts)
    select_tab(page, 'Explore')
    page.locator('.map-hex[data-site="woodland-edge"]').click()
    page.clock.run_for(1000)
    expect(wood.locator('.trail-staffing')).to_have_text('0/50 workers')
    released = save_game(page)
    assert released['exploration']['collectionTrails'] == []
    select_tab(page, 'Explore')
    page.locator('.map-hex[data-site="woodland-edge"]').click()
    assert_fits(page, width)
    artifacts = Path(os.environ.get('ANTIDLE_ARTIFACTS', '/tmp/antidle-map-browser'))
    artifacts.mkdir(parents=True, exist_ok=True)
    page.screenshot(path=str(artifacts / f'trails-{width}.png'), full_page=True)
    page.locator('.map-site-card').screenshot(path=str(artifacts / f'trails-panel-{width}.png'))
    print(f'PASS trails {width}px: 5-worker controls, guide reservations, collection, single collection control, reload and pauses', flush=True)



def check_aphids(page, width, base):
    game = copy.deepcopy(base)
    game['ants'].update(workers=40 * UNIT, scouts=2 * UNIT, smallWorkers=0,
        tasks=[[{'SugarCollector': {}}, 40 * UNIT]], defaultTask={'SugarCollector': {}},
        eggsAndLarvae=[], eggOrders=0, scoutEggOrders=[])
    game['exploration']['surveys']['woodland-edge'] = 3
    game['nestAttributes'].update(aphids=10, aphidsInitialized=True)
    game['nestAttributes']['chambers']['aphidChamber']['level'] = 2
    game['basicResources']['sugar'].update(amount=1000 * UNIT, maxAmount=10000 * UNIT)
    game['exploration'].update(explorationParties=[], collectionTrails=[],
        depleted={'woodland-edge': 800 * UNIT})
    for upgrade in game['upgrades']['upgrades']:
        if upgrade['name'] in ['AphidTending', 'DefaultWorkers']:
            upgrade.update(show=True, unlocked=True)
    load_game(page, game)
    select_tab(page, 'Explore')
    page.locator('.map-hex[data-site="woodland-edge"]').click()
    panel = page.locator('.aphid-relocation')
    expect(panel.locator('.info-details')).to_have_count(0)
    expect(panel.locator('.aphid-housing')).to_have_text('10/20 aphids')
    expect(panel.get_by_role('img', name='scouts: 2 available, 1 required', exact=True)).to_be_visible()
    expect(panel.get_by_role('img', name='aphid places: 10 available, 10 required', exact=True)).to_be_visible()
    button = panel.get_by_role('button', name='Relocate Aphids', exact=True)
    button.click()
    expect(panel.locator('.aphid-housing')).to_have_text('10/20 aphids · 10 returning')
    expect(button).to_be_disabled()
    expect(panel.get_by_role('img', name='aphid places: 0 available, 10 required', exact=True).locator('.text-danger')).to_have_text('0')
    expect(page.locator('.map-mission')).to_contain_text('Relocating 10 aphids')
    assert_fits(page, width)
    saved = save_game(page)
    assert saved['nestAttributes']['aphids'] == 10
    load_game(page, saved)
    select_tab(page, 'Explore')
    page.locator('.map-hex[data-site="woodland-edge"]').click()
    expect(panel.locator('.aphid-housing')).to_have_text('10/20 aphids · 10 returning')
    page.clock.run_for(31000)
    expect(panel.locator('.aphid-housing')).to_have_text('20/20 aphids')
    expect(button).to_be_disabled()
    finished = save_game(page)
    assert finished['nestAttributes']['aphids'] == 20
    assert finished['exploration']['explorationParties'] == []
    assert finished['exploration']['depleted'] == game['exploration']['depleted']
    assert finished['basicResources']['knowledge']['amount'] == game['basicResources']['knowledge']['amount']
    print(f'PASS aphids {width}px: visible costs, reserved housing, reload, timed return and full-capacity block', flush=True)


def check_territory_guards(page, width, base):
    game = copy.deepcopy(base)
    game['ants'].update(workers=40 * UNIT, smallWorkers=0, tasks=[[{'SugarCollector': {}}, 40 * UNIT]],
        defaultTask={'SugarCollector': {}}, eggOrders=0, scoutEggOrders=[], eggsAndLarvae=[])
    game['exploration'].update(surveys={'rival-food-cache': 1}, territory={}, explorationParties=[], collectionTrails=[])
    game['basicResources']['sugar'].update(amount=2200 * UNIT, maxAmount=3000 * UNIT)
    game['basicResources']['protein'].update(amount=80 * UNIT, maxAmount=200 * UNIT)
    game['basicResources']['knowledge']['amount'] = 125 * UNIT
    for upgrade in game['upgrades']['upgrades']:
        if upgrade['name'] in ('DefaultWorkers', 'ProteinStorage'):
            upgrade['unlocked'] = True
    game['statistics']['territoryContests'] = {'thisRun': 1, 'total': 1}
    load_game(page, game)
    select_tab(page, 'Territory')
    expect(page.get_by_role('group', name='Guards', exact=True)).to_have_count(0)
    select_tab(page, 'Upgrades')
    page.get_by_role('button', name='Territory Guards', exact=True).click()
    select_tab(page, 'Territory')
    entry = page.get_by_role('group', name='Guards', exact=True)
    expect(entry.get_by_role('button', name='Remove guard')).to_be_disabled()
    for _ in range(2):
        entry.get_by_role('button', name='Add guard').click()
    expect(entry.locator('.territory-guard-count')).to_have_text('2')
    expect(page.locator('.territory-risk')).to_contain_text('1–2 of 10 workers')
    expect(page.locator('.territory-rate')).to_have_text('+2.4 protein/s')
    assert_fits(page, width)
    if width == 390:
        artifacts = Path(os.environ.get('ANTIDLE_ARTIFACTS', '/tmp/antidle-map-browser'))
        artifacts.mkdir(parents=True, exist_ok=True)
        page.locator('.territory-card').screenshot(path=str(artifacts / 'territory-guard-claim.png'))
    page.get_by_role('button', name='Hold Foraging Ground', exact=True).click()
    plan = page.get_by_role('group', name='Guards next round', exact=True)
    plan.get_by_role('button', name='Remove guard').click()
    expect(plan.locator('.territory-guard-count')).to_have_text('1')
    expect(page.locator('.territory-active-guards')).to_have_text('2 guarding this round')
    expect(page.locator('.territory-rate')).to_have_text('+2.4 protein/s')
    expect(page.locator('.territory-rate .resource-icon-protein')).to_be_visible()
    expect(page.locator('.territory-pending .resource-icon-protein')).to_be_visible()
    assert_fits(page, width)
    if width == 390:
        page.locator('.territory-card').screenshot(path=str(artifacts / 'territory-guard-rotation.png'))
    saved = save_game(page)
    assert saved['exploration']['territory']['guards'] == 2
    assert saved['exploration']['territory']['nextGuards'] == 1
    workers, _ = staffing_counts(page, width, saved)
    assert workers['Holding territory'] == 10
    select_tab(page, 'Territory')
    page.get_by_role('button', name='Withdraw', exact=True).click()
    withdrawn = save_game(page)
    workers, _ = staffing_counts(page, width, withdrawn)
    assert 'Holding territory' not in workers
    assert workers['Default job'] == 40
    saved['exploration']['territory']['nextContestTick'] = saved['world']['currentTick'] + 1
    load_game(page, saved)
    select_tab(page, 'Territory')
    expect(page.locator('.territory-active-guards')).to_have_text('2 guarding this round')
    expect(plan.locator('.territory-guard-count')).to_have_text('1')
    page.clock.run_for(200)
    expect(page.locator('.territory-active-guards')).to_have_text('1 guarding this round')
    print(f'PASS territory guards {width}px: research, claim preview, committed protection and saved next-round plan', flush=True)


def main():
    handler = ProductionHandler if os.environ.get('ANTIDLE_PRODUCTION') else QuietHandler
    server = ThreadingHTTPServer(('127.0.0.1', 0), partial(handler, directory=str(ROOT)))
    Thread(target=server.serve_forever, daemon=True).start()
    try:
        with sync_playwright() as playwright:
            launch = {'headless': True}
            chromium = os.environ.get('CHROMIUM_PATH') or shutil.which('chromium')
            if chromium:
                launch['executable_path'] = chromium
            proxy = os.environ.get('HTTPS_PROXY') or os.environ.get('https_proxy')
            if proxy:
                launch['proxy'] = {'server': proxy, 'bypass': '127.0.0.1,localhost'}
            browser = playwright.chromium.launch(**launch)
            try:
                for width in (320, 390, 1280):
                    page = browser.new_page(viewport={'width': width, 'height': 844}, has_touch=width <= 767, is_mobile=width <= 767)
                    try:
                        check_map(page, width, f'http://127.0.0.1:{server.server_port}')
                    except Exception:
                        artifacts = Path(os.environ.get('ANTIDLE_ARTIFACTS', '/tmp/antidle-map-browser'))
                        artifacts.mkdir(parents=True, exist_ok=True)
                        page.screenshot(path=str(artifacts / f'map-{width}-failure.png'), full_page=True)
                        raise
                    finally:
                        page.close()
            finally:
                browser.close()
    finally:
        server.shutdown()


if __name__ == '__main__':
    main()
