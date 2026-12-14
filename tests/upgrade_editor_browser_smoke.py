"""Exercise the offline editor against an isolated balance file and the real engine catalog."""
import json
from pathlib import Path
import shutil
import sys
from tempfile import TemporaryDirectory
from threading import Thread

from playwright.sync_api import expect, sync_playwright

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / 'scripts'))
from upgrade_editor import EditorServer, balance_bundle  # noqa: E402


def review_save(page):
    page.get_by_role('button', name='Save changes', exact=True).click()
    dialog = page.get_by_role('dialog', name='Review changes before saving')
    expect(dialog).to_be_visible()
    return dialog


def save_changes(page):
    review_save(page).get_by_role('button', name='Confirm save', exact=True).click()


def check_unlock_cycle(browser, origin, tuning, output):
    original = tuning.read_bytes()
    for width in (390, 1280):
        page = browser.new_page(viewport={'width': width, 'height': 850})
        page.goto(origin + '/#upgrade=UnlockExplorerTask&field=requirements.discovery')
        discovery = page.get_by_label('Discovery', exact=True)
        expect(discovery).to_be_focused()
        discovery.select_option('resin-seep')
        save_changes(page)
        status = page.locator('#status')
        expect(status).to_contain_text('Local Exploration → Resin Seep → Local Exploration')
        assert tuning.read_bytes() == original
        if output:
            page.screenshot(path=str(output / f'unlock-cycle-{width}.png'))
        status.get_by_role('button').click()
        expect(discovery).to_be_focused()
        page.get_by_role('button', name='Undo', exact=True).click()
        expect(discovery).to_have_value('')
        page.reload()
        expect(discovery).to_have_value('')
        page.close()


def check_alternative_paths(browser, origin, output):
    for width, level in [(390,'2'),(1280,'3')]:
        page=browser.new_page(viewport={'width':width,'height':850})
        page.goto(origin+'/#upgrade=StandardWorkers&field=requirements.alternativePaths')
        disclosure=page.locator('details').filter(has=page.get_by_text('Alternative paths',exact=True)).last
        if disclosure.get_attribute('open') is None:
            disclosure.locator('summary').press('Enter')
        if not disclosure.get_by_role('group',name='Path 1',exact=True).count():
            disclosure.get_by_role('button',name='+ Add path').press('Enter')
            first=disclosure.get_by_role('group',name='Path 1',exact=True)
            first.get_by_label('Add chamber',exact=True).select_option('Nursery')
            first.get_by_label('Add chamber',exact=True).select_option('Nest')
            disclosure.get_by_role('button',name='+ Add path').press('Enter')
            disclosure.get_by_role('group',name='Path 2',exact=True).get_by_label('Discovery').select_option('resin-seep')
        first=disclosure.get_by_role('group',name='Path 1',exact=True)
        field=first.get_by_label('Minimum level 1')
        previous=field.input_value()
        field.fill(level)
        page.get_by_role('button',name='Undo',exact=True).press('Enter')
        expect(field).to_have_value(previous)
        page.get_by_role('button',name='Redo',exact=True).press('Enter')
        expect(field).to_have_value(level)
        field.scroll_into_view_if_needed()
        if output:
            first.screenshot(path=str(output / f'alternative-path-{width}.png'))
        save_changes(page)
        expect(page.locator('#status')).to_contain_text('Saved to')
        page.reload()
        expect(field).to_have_value(level)
        expect(first.get_by_label('Chamber 2',exact=True)).to_have_value('Nest')
        page.close()


def check(browser, origin, tuning, output):
    context = browser.new_context(viewport={'width': 1440, 'height': 940})
    page = context.new_page()
    errors = []
    unexpected_requests = []
    page.on('pageerror', lambda error: errors.append(str(error)))
    page.on('request', lambda request: unexpected_requests.append(request.url)
            if not request.url.startswith(origin + '/') else None)
    page.goto(origin)
    expect(page.locator('#record-title')).to_have_text('Standard Worker Development')
    expect(page.locator('#connections')).to_have_text('No research depends on this upgrade.')
    expect(page.get_by_label('Sugar', exact=True)).to_have_value('75')
    expect(page.get_by_label('Tunneling Space', exact=True)).to_have_value('10')
    expect(page.locator('#upgrade .resource-icon')).to_have_count(7)
    expect(page.locator('.node[aria-pressed=true] .price .resource-sugar')).to_have_count(1)
    expect(page.locator('.node[aria-pressed=true] .price .resource-tunneling')).to_have_count(1)
    expect(page.locator('.node').first).to_be_visible()
    first_count = page.locator('.node').count()
    assert first_count >= 25
    if output:
        page.screenshot(path=str(output / 'upgrade-tree.png'))

    page.get_by_label('Find an upgrade').fill('Local Exploration')
    page.get_by_label('Find an upgrade').press('Enter')
    expect(page.locator('#record-title')).to_have_text('Local Exploration')
    dependents = page.locator('#connections')
    expect(dependents.get_by_role('heading', name='Direct', exact=True)).to_be_visible()
    expect(dependents.get_by_role('heading', name='Indirect', exact=True)).to_be_visible()
    expect(dependents.get_by_role('button', name='Expedition Supplies 2', exact=True)).to_be_visible()
    dependents.get_by_role('button', name='Expedition Supplies 1', exact=True).click()
    expect(page.locator('#record-title')).to_have_text('Expedition Supplies 1')
    page.get_by_role('button', name='Remove prerequisite Local Exploration', exact=True).click()
    page.get_by_label('Find an upgrade').fill('Local Exploration')
    page.get_by_label('Find an upgrade').press('Enter')
    expect(dependents.get_by_role('button', name='Expedition Supplies 1', exact=True)).to_have_count(0)
    review = review_save(page)
    expect(review).to_contain_text('Required → Removed')
    review.get_by_role('button', name='Open Expedition Supplies 1 · Prerequisite · Local Exploration').click()
    expect(page.get_by_label('Add prerequisite upgrade')).to_be_focused()
    page.get_by_label('Add prerequisite upgrade').select_option(label='Local Exploration')
    expect(review).not_to_be_visible()
    expect(page.get_by_role('button', name='Save changes', exact=True)).to_be_disabled()
    page.get_by_label('Find an upgrade').fill('Local Exploration')
    page.get_by_label('Find an upgrade').press('Enter')
    expect(dependents.get_by_role('button', name='Expedition Supplies 1', exact=True)).to_be_visible()
    page.get_by_label('Add prerequisite upgrade').select_option('ExpeditionSupplies1')
    expect(page.get_by_role('status')).to_contain_text('Dependency cycle')
    undo = page.get_by_role('button', name='Undo', exact=True)
    redo = page.get_by_role('button', name='Redo', exact=True)
    undo.click()
    expect(page.get_by_role('status')).to_have_text('No unsaved changes')
    redo.click()
    expect(page.get_by_role('status')).to_contain_text('Dependency cycle')
    feedback = page.get_by_role('status')
    expect(feedback.get_by_role('button', name='Local Exploration · Prerequisites')).to_be_visible()
    feedback.get_by_role('button', name='Expedition Supplies 1 · Prerequisites').click()
    expect(page.locator('#record-title')).to_have_text('Expedition Supplies 1')
    expect(page.get_by_label('Add prerequisite upgrade')).to_be_focused()
    feedback.get_by_role('button', name='Local Exploration · Prerequisites').click()
    expect(page.get_by_role('button', name='Save changes')).to_be_disabled()
    page.get_by_role('button', name='Restore defaults').click()
    expect(page.get_by_role('status')).to_have_text('No unsaved changes')
    expect(page.get_by_label('Explore tab unlocked')).to_have_count(0)
    expect(page.get_by_label('Local Exploration available')).to_have_count(0)

    page.get_by_label('Find an upgrade').fill('Standard Worker Development')
    page.get_by_label('Find an upgrade').press('Enter')
    page.get_by_label('Sugar', exact=True).fill('82.25')
    page.get_by_label('Small workers', exact=True).fill('6')
    page.get_by_label('Early research access').check()
    expect(page.locator('.node[aria-pressed=true] .price')).to_contain_text('82.25 Sugar')
    original = tuning.read_bytes()
    undo.click()
    expect(page.get_by_label('Early research access')).not_to_be_checked()
    undo.click()
    expect(page.get_by_label('Small workers', exact=True)).not_to_have_value('6')
    redo.click()
    redo.click()
    expect(page.get_by_label('Small workers', exact=True)).to_have_value('6')
    expect(page.get_by_label('Early research access')).to_be_checked()
    page.get_by_role('button', name='Restore defaults').click()
    expect(page.get_by_label('Sugar', exact=True)).to_have_value('75')
    undo.click()
    expect(page.get_by_label('Sugar', exact=True)).to_have_value('82.25')
    page.get_by_label('Early research access').uncheck()
    expect(redo).to_be_disabled()
    page.get_by_label('Early research access').check()
    assert tuning.read_bytes() == original
    review = review_save(page)
    cost_change = review.locator('li').filter(has_text='75 → 82.25')
    expect(cost_change.locator('.resource-sugar')).to_be_visible()
    expect(review.get_by_role('button', name='Cancel', exact=True)).to_be_focused()
    page.keyboard.press('Escape')
    expect(review).not_to_be_visible()
    assert tuning.read_bytes() == original
    expect(page.get_by_label('Sugar', exact=True)).to_have_value('82.25')

    stale_context = browser.new_context()
    stale = stale_context.new_page()
    stale.goto(origin)
    expect(stale.get_by_label('Sugar', exact=True)).to_have_value('75')

    save_changes(page)
    expect(page.get_by_role('status')).to_contain_text('Saved to src/main/balance/upgrades.json')
    catalog = json.loads(tuning.read_text())
    assert len(catalog) == first_count
    assert catalog['StandardWorkers']['cost']['sugar'] == 822500
    assert catalog['StandardWorkers']['requirements']['minimumSmallWorkers'] == 6
    assert catalog['StandardWorkers']['requirements']['earlyResearch'] is True
    stale.get_by_label('Sugar', exact=True).fill('84')
    save_changes(stale)
    expect(stale.get_by_role('status')).to_contain_text('changed on disk')
    assert json.loads(tuning.read_text())['StandardWorkers']['cost']['sugar'] == 822500
    stale.reload()
    expect(stale.get_by_role('status')).to_contain_text('Saved upgrades changed')
    expect(stale.get_by_role('button', name='Save changes')).to_be_disabled()
    stale.once('dialog', lambda dialog: dialog.dismiss())
    stale.get_by_role('button', name='Revert edits').click()
    expect(stale.get_by_role('status')).to_contain_text('Saved upgrades changed')
    stale.get_by_role('button', name='Review stale draft').click()
    recovery = stale.get_by_role('dialog', name='Review stale draft')
    sugar_change = recovery.get_by_role('checkbox', name='StandardWorkers · cost · sugar', exact=False)
    expect(sugar_change).not_to_be_checked()
    sugar_change.check()
    recovery.get_by_role('button', name='Reapply selected edits').click()
    stale.reload()
    expect(stale.get_by_label('Sugar', exact=True)).to_have_value('84')
    assert json.loads(tuning.read_text())['StandardWorkers']['cost']['sugar'] == 822500
    tuning.write_bytes(tuning.read_bytes() + b'\n')
    save_changes(stale)
    expect(stale.get_by_role('status')).to_contain_text('changed on disk')
    stale.reload()
    expect(stale.get_by_role('button', name='Review stale draft')).to_be_visible()
    stale.once('dialog', lambda dialog: dialog.accept())
    stale.get_by_role('button', name='Revert edits').click()
    expect(stale.get_by_label('Sugar', exact=True)).to_have_value('82.25')
    stale_context.close()

    page.reload()
    expect(page.get_by_label('Sugar', exact=True)).to_have_value('82.25')
    expect(page.get_by_label('Early research access')).to_be_checked()
    page.get_by_label('Discovery', exact=True).select_option('resin-seep')
    standard = page.locator('[data-id="StandardWorkers"]')
    original_top = standard.evaluate('(node) => node.offsetTop')
    page.get_by_label('Add prerequisite upgrade').select_option('UnlockQueensChamber')
    assert standard.evaluate('(node) => node.offsetTop') == original_top
    page.get_by_role('button', name='Rearrange tree').click()
    assert standard.evaluate('(node) => node.offsetTop') > original_top
    expect(page.get_by_role('button', name="Remove prerequisite Unlock Queen's Chamber")).to_be_visible()
    save_changes(page)
    expect(page.get_by_role('status')).to_contain_text('Saved to src/main/balance/upgrades.json')
    assert json.loads(tuning.read_text())['StandardWorkers']['requirements']['discovery'] == 'resin-seep'
    assert json.loads(tuning.read_text())['StandardWorkers']['requirements']['upgrades'] == ['UnlockQueensChamber']
    page.get_by_label('Discovery', exact=True).select_option('')
    page.once('dialog', lambda dialog: dialog.accept())
    page.get_by_role('button', name='Revert edits').click()
    expect(page.get_by_label('Discovery', exact=True)).to_have_value('resin-seep')
    page.get_by_role('button', name='Restore defaults').click()
    save_changes(page)
    expect(page.get_by_role('status')).to_contain_text('Saved to src/main/balance/upgrades.json')
    assert json.loads(tuning.read_text())['StandardWorkers']['cost']['sugar'] == 750000

    page.get_by_label('Find an upgrade').fill('Foraging Techniques 1')
    page.get_by_label('Find an upgrade').press('Enter')
    expect(page.get_by_label('Bonus (%)')).to_have_value('15')
    page.get_by_label('Production source').select_option('scrapsGatherers')
    page.get_by_label('Bonus (%)').fill('5')
    review = review_save(page)
    expect(review).to_contain_text('Sugar Collectors')
    expect(review).to_contain_text('Scraps Gatherers')
    review.get_by_role('button', name='Confirm save', exact=True).click()
    expect(page.get_by_role('status')).to_contain_text('Saved to src/main/balance/upgrades.json')
    assert json.loads(tuning.read_text())['ImproveSugarCollectorTask1']['bonuses'] == [
        {'type': 'productionPercent', 'source': 'scrapsGatherers', 'percent': 5}
    ]
    page.get_by_label('Add bonus', exact=True).select_option('productionPercent')
    expect(page.get_by_label('Production source')).to_have_count(2)
    page.get_by_label('Bonus (%)').nth(1).fill('10')
    save_changes(page)
    expect(page.get_by_role('status')).to_contain_text('Saved to src/main/balance/upgrades.json')
    assert len(json.loads(tuning.read_text())['ImproveSugarCollectorTask1']['bonuses']) == 2
    if output:
        page.locator('.inspector').screenshot(path=str(output / 'colony-workshop-bonus.png'))
    page.get_by_role('button', name='Remove bonus 2').click()
    expect(page.get_by_label('Production source')).to_have_count(1)
    page.get_by_role('button', name='Remove bonus 1').click()
    save_changes(page)
    expect(page.get_by_role('status')).to_contain_text('Saved to src/main/balance/upgrades.json')
    assert 'bonuses' not in json.loads(tuning.read_text())['ImproveSugarCollectorTask1']
    page.get_by_label('Add bonus', exact=True).select_option('slotCapacity')
    page.get_by_label('Slots added').fill('3')
    page.get_by_label('Add bonus', exact=True).select_option('scoutDurationReduction')
    page.get_by_label('Reduction (%)').fill('12')
    page.get_by_label('Add bonus', exact=True).select_option('trailEfficiency')
    page.get_by_label('Added percentage points').fill('20')
    review = review_save(page)
    expect(review).to_contain_text('Scout travel time reduction')
    expect(review).to_contain_text('Collection trail efficiency')
    review.get_by_role('button', name='Confirm save', exact=True).click()
    expect(page.get_by_role('status')).to_contain_text('Saved to src/main/balance/upgrades.json')
    assert json.loads(tuning.read_text())['ImproveSugarCollectorTask1']['bonuses'] == [
        {'type': 'slotCapacity', 'slot': 'expedition', 'count': 3},
        {'type': 'scoutDurationReduction', 'percent': 12},
        {'type': 'trailEfficiency', 'points': 20},
    ]
    page.reload()
    page.get_by_label('Find an upgrade').fill('Foraging Techniques 1')
    page.get_by_label('Find an upgrade').press('Enter')
    expect(page.get_by_label('Slots added')).to_have_value('3')
    expect(page.get_by_label('Reduction (%)')).to_have_value('12')
    expect(page.get_by_label('Added percentage points')).to_have_value('20')
    if output:
        page.get_by_label('Reduction (%)').evaluate("(el) => el.scrollIntoView({block: 'center'})")
        page.screenshot(path=str(output / 'exploration-upgrade-bonuses.png'))
    assert not errors, errors
    assert not unexpected_requests, unexpected_requests
    context.close()

    phone = browser.new_page(viewport={'width': 390, 'height': 844}, is_mobile=True, has_touch=True)
    phone.goto(origin)
    expect(phone.get_by_label('Sugar', exact=True)).to_have_value('75')
    assert phone.evaluate('document.documentElement.scrollWidth') == 390
    phone.get_by_label('Upgrades per row').select_option('2')
    row_counts = phone.locator('.node').evaluate_all(
        '(nodes) => Object.values(nodes.reduce((rows, node) => { rows[node.offsetTop] = (rows[node.offsetTop] || 0) + 1; return rows; }, {}))'
    )
    assert max(row_counts) == 2
    phone.get_by_role('button', name='Fit', exact=True).click()
    if output:
        phone.locator('.workspace').screenshot(path=str(output / 'upgrade-layout-mobile.png'))
    phone.get_by_label('Find an upgrade').fill('Brood Care')
    phone.get_by_label('Find an upgrade').press('Enter')
    expect(phone.locator('#record-title')).to_have_text('Brood Care')
    expect(phone.get_by_role('button', name='Local Exploration', exact=True)).to_be_visible()
    expect(phone.get_by_label('Explore tab unlocked')).to_have_count(0)
    expect(phone.get_by_label('Local Exploration available')).to_have_count(0)
    if output:
        phone.locator('.inspector').screenshot(path=str(output / 'upgrade-inspector-mobile.png'))
        phone.get_by_label('Find an upgrade').fill('Foraging Techniques 1')
        phone.get_by_label('Find an upgrade').press('Enter')
        phone.locator('.bonus-list').screenshot(path=str(output / 'upgrade-bonuses-mobile.png'))
    phone.get_by_label('Find an upgrade').fill('Expedition Supplies 1')
    phone.get_by_label('Find an upgrade').press('Enter')
    expect(phone.locator('#connections').get_by_role('button', name='Expedition Supplies 2')).to_be_visible()
    assert phone.evaluate('document.documentElement.scrollWidth') == 390
    if output:
        phone.locator('details').filter(has=phone.get_by_text('Dependent research', exact=True)).screenshot(
            path=str(output / 'dependent-research-mobile.png'))
    phone.close()


def check_laying(browser, origin, output):
    for width in (390, 1280):
        page = browser.new_page(viewport={'width': width, 'height': 844}, is_mobile=width == 390, has_touch=width == 390)
        try:
            page.goto(origin + '/colony-base#field=laying-standardLayingTicks')
            field = page.locator('#laying-standardLayingTicks')
            expect(field).to_be_focused()
            field.fill('15')
            page.get_by_role('button', name='Undo', exact=True).click()
            expect(field).to_have_value('20')
            page.get_by_role('button', name='Redo', exact=True).click()
            field.evaluate("el => el.closest('details').open = true")
            page.locator('#preview-laying').click()
            preview = page.locator('#laying-result')
            expect(preview).to_contain_text('12 s', timeout=20000)
            preview.scroll_into_view_if_needed()
            assert page.evaluate('document.documentElement.scrollWidth') <= width
            if output:
                page.screenshot(path=str(output / f'laying-{width}.png'))
            save_changes(page)
            expect(page.locator('#status')).to_contain_text('Saved colony base', timeout=20000)
            page.reload()
            expect(field).to_have_value('15')
            field.fill('20')
            save_changes(page)
            expect(page.locator('#status')).to_contain_text('Saved colony base', timeout=20000)
        finally:
            page.close()


def check_milestones(browser, origin, output):
    page = browser.new_page(viewport={'width': 390, 'height': 844}, is_mobile=True, has_touch=True)
    try:
        page.goto(origin + '/colony-base')
        page.get_by_text('Milestones', exact=True).click()
        page.locator('#metric').select_option('workers')
        page.locator('#workers-1-target').fill('25')
        save_changes(page)
        expect(page.locator('#status')).to_contain_text('strictly increasing', timeout=20000)
        page.locator('#workers-1-target').fill('12')
        page.locator('#metric').select_option('scouts')
        page.get_by_text('+ Add tier', exact=True).click()
        page.get_by_label('Tier 5 target').fill('50')
        page.locator('#sample-total').fill('49')
        expect(page.locator('#tier-preview')).to_contain_text('Next at 50')
        page.locator('#sample-total').fill('50')
        expect(page.locator('#tier-preview')).to_contain_text('5 earned')
        if output:
            page.locator('#tier-preview').scroll_into_view_if_needed()
            page.screenshot(path=str(output / 'added-tier.png'))
        page.locator('#metric').select_option('workers')
        page.locator('#workers-1-sugarPercent').fill('5')
        page.locator('#sample-total').fill('12')
        expect(page.locator('#tier-preview')).to_contain_text('1 earned · Sugar ×1.05 · Next at 25')
        if output:
            page.locator('#tier-preview').scroll_into_view_if_needed()
            page.screenshot(path=str(output / 'milestones-workshop.png'))
        save_changes(page)
        expect(page.locator('#status')).to_contain_text('Saved colony base', timeout=20000)
        page.reload()
        page.get_by_text('Milestones', exact=True).click()
        page.locator('#metric').select_option('workers')
        expect(page.locator('#workers-1-target')).to_have_value('12')
        page.locator('#metric').select_option('scouts')
        expect(page.get_by_label('Tier 5 target')).to_have_value('50')
        assert page.evaluate('document.documentElement.scrollWidth') == 390
    finally:
        page.close()


def check_relocation(browser, origin, output):
    for width in (390, 1280):
        page = browser.new_page(viewport={'width': width, 'height': 844}, is_mobile=width == 390, has_touch=width == 390)
        try:
            page.goto(origin + '/explore#field=relocation-batch')
            field = page.locator('#relocation-batch')
            expect(field).to_have_value('10')
            field.fill('6')
            expect(page.locator('#housing-result')).to_contain_text('Batch fits')
            page.get_by_role('button', name='Undo', exact=True).click()
            expect(field).to_have_value('10')
            page.get_by_role('button', name='Redo', exact=True).click()
            field.evaluate("el => el.closest('details').open = true")
            page.locator('#housing-result').scroll_into_view_if_needed()
            if output:
                page.screenshot(path=str(output / f'relocation-{width}.png'))
            save_changes(page)
            expect(page.locator('#status')).to_contain_text('Saved Explore settings')
            page.reload()
            expect(field).to_have_value('6')
            field.fill('10')
            save_changes(page)
            expect(page.locator('#status')).to_contain_text('Saved Explore settings')
        finally:
            page.close()


def check_explore_navigation(browser, origin, output):
    page = browser.new_page(viewport={'width': 1280, 'height': 550})
    try:
        page.goto(origin + '/explore')
        map_canvas = page.get_by_label('Authored hex map')
        expect(map_canvas).to_be_visible()
        expect(page.locator('.explore-map-key').get_by_text('Nest (0, 0)', exact=True)).to_be_visible()
        expect(page.locator('.explore-map-key')).to_contain_text('Ring 1')
        map_canvas.hover()
        page.mouse.wheel(0, 450)
        page.wait_for_function('document.querySelector("main").scrollTop > 0')
        assert page.locator('header').bounding_box()['y'] == 0
        search = page.get_by_role('searchbox', name='Find coordinates')
        search.fill('0, -2')
        search.press('Enter')
        expect(page.get_by_role('button', name='Hex (0, -2)', exact=True)).to_be_focused()
        page.get_by_text('Discoveries (1)', exact=True).click()
        page.locator('.explore-hex-inspector').get_by_role('button', name='Edit Aphid Shelters').click()
        expect(page.get_by_label('Discovery record')).to_have_value('aphid-shelters')
        if output:
            map_canvas.scroll_into_view_if_needed()
            page.screenshot(path=str(output / 'explore-workshop-desktop.png'))
    finally:
        page.close()


def check_explore(browser, origin, catalog_path, output):
    page = browser.new_page(viewport={'width': 390, 'height': 844}, is_mobile=True, has_touch=True)
    def find_hex(coordinates):
        search = page.get_by_role('searchbox', name='Find coordinates')
        search.fill(coordinates)
        search.press('Enter')

    try:
        page.goto(origin + '/settings-index')
        search = page.get_by_label('Search balance settings')
        expect(search).to_be_enabled()
        search.fill('finite knowledge')
        page.get_by_role('link', name='(0, -1) · Finite Knowledge', exact=True).click()
        knowledge = page.get_by_label('Finite Knowledge')
        expect(page.locator('#explore-site option:checked')).to_have_text('(0, -1)')
        expect(knowledge).to_be_focused()
        expect(knowledge).to_have_value('800')
        if output:
            page.screenshot(path=str(output / 'explore-workshop-mobile.png'))
        expect(page.get_by_label('Base search time (s)')).to_have_attribute('placeholder', '180')
        expect(page.get_by_label('Collect Insects · Base trip time (s)')).to_have_value('45')
        assert page.evaluate('document.documentElement.scrollWidth') == 390
        knowledge.fill('1')
        expect(page.locator('#knowledge-warning')).to_contain_text('Progression may stall')
        page.get_by_role('button', name='Undo', exact=True).click()
        expect(knowledge).to_have_value('800')
        expect(page.locator('#knowledge-warning')).to_be_hidden()
        page.get_by_text('Discoveries', exact=True).click()
        picker = page.get_by_label('Discovery record')
        picker.select_option('wild-aphids')
        page.get_by_label('Source site').select_option('rotten-log')
        page.get_by_label('Completed searches').select_option('2')
        page.get_by_role('button', name='Update discovery').click()
        expect(page.locator('#discovery-editor')).to_contain_text('Aphid Tending')
        if output:
            page.locator('#discovery-editor').scroll_into_view_if_needed()
            page.screenshot(path=str(output / 'discovery-editor.png'))
        picker.select_option('')
        page.get_by_label('Discovery ID').fill('custom-pool')
        page.get_by_label('Display label').fill('Hidden pool')
        page.get_by_label('Unlock effect').select_option('dew-plants')
        page.get_by_role('button', name='Add discovery').click()
        expect(page.get_by_label('Discovery prerequisite').locator('option[value="custom-pool"]')).to_have_count(1)
        save_changes(page)
        expect(page.locator('#status')).to_contain_text('Saved Explore settings')
        page.reload()
        page.get_by_text('Discoveries', exact=True).click()
        picker.select_option('wild-aphids')
        expect(page.get_by_label('Source site')).to_have_value('rotten-log')
        expect(page.get_by_label('Completed searches')).to_have_value('2')
        page.reload()
        page.get_by_label('Base search time (s)').fill('90')
        page.get_by_label('Collect Insects · Finite deposit').fill('240')
        page.get_by_label('Collect Insects · Base trip time (s)').fill('25')
        page.get_by_text('Scout missions', exact=True).click()
        page.get_by_label('Reveal time (s)').fill('75')
        page.get_by_label('Default search time (s)').fill('120')
        page.get_by_label('Sugar per scout').fill('7')
        page.get_by_label('Minimum scouts per mission').fill('2')
        page.get_by_label('Maximum scouts per mission').fill('1')
        expect(page.locator('#save')).to_be_disabled()
        page.get_by_label('Maximum scouts per mission').fill('3')
        page.get_by_role('button', name='Preview crews').click()
        result = page.locator('#scout-result')
        expect(result).to_contain_text('2 scouts · Reveal 37.6s · Search 45s · 14', timeout=20000)
        expect(result).to_contain_text('3 scouts · Reveal 25s · Search 30s · 21')
        expect(result).not_to_contain_text('1 scout ·')
        if output:
            result.scroll_into_view_if_needed()
            page.screenshot(path=str(output / 'scout-preview.png'))
        dialog = review_save(page)
        expect(dialog).to_contain_text('Default → 90')
        expect(dialog).to_contain_text('60 → 75')
        expect(dialog).to_contain_text('45 → 25')
        assert 'searchSeconds' not in json.loads(catalog_path.read_text())['sites']['woodland-edge']
        dialog.get_by_role('button', name='Confirm save', exact=True).click()
        expect(page.locator('#status')).to_contain_text('Saved Explore settings')
        after = json.loads(catalog_path.read_text())
        assert after['scouts'] == dict(revealSeconds=75, searchSeconds=120, sugarPerScout=7, minCrew=2, maxCrew=3)
        assert after['sites']['woodland-edge'] == {'knowledge': 8000000, 'searchSeconds': 90}
        assert after['routes']['woodland-edge'] == {'deposit': 2400000, 'collectionSeconds': 25}
        page.reload()
        expect(page.get_by_label('Collect Insects · Finite deposit')).to_have_value('240')
        find_hex('(0, -2)')
        expect(page.get_by_label('Finite Knowledge')).to_have_value('800')
        expect(page.get_by_label('Base search time (s)')).to_have_attribute('placeholder', '120')
        expect(page.get_by_label('Collect Insects · Base trip time (s)')).to_have_count(0)
        priority = page.get_by_label('Discovery priority', exact=True)
        expect(priority).to_have_value('1')
        priority.fill('1.5')
        page.get_by_role('button', name='Update selected hex').click()
        expect(page.locator('#explore-layout')).to_contain_text('Enter a whole discovery priority')
        empty = page.get_by_role('button', name='Empty hex (2, -1)', exact=True)
        empty.press('Enter')
        expect(page.get_by_role('heading', name='Add hex at (2, -1)')).to_be_visible()
        page.get_by_role('button', name='Cancel new hex').press('Enter')
        expect(page.get_by_label('New hex ID')).not_to_be_visible()
        empty.press('Enter')
        priority.fill('3')
        page.get_by_label('New hex ID').fill('custom-water-hex')
        page.get_by_label('Unlock gate').select_option('outer')
        page.get_by_role('button', name='Add hex', exact=True).click()
        expect(page.get_by_label('Selected hex', exact=True)).to_have_value('custom-water-hex')
        page.get_by_label('Finite Knowledge').fill('25')
        find_hex('(0, 1)')
        move = page.get_by_role('button', name='Move Collect Water', exact=True)
        move.click()
        destination = page.get_by_label('Move destination', exact=True)
        destination.press('Escape')
        expect(destination).not_to_be_visible()
        move.click()
        destination.select_option('custom-water-hex')
        if output:
            page.locator('#explore-layout').scroll_into_view_if_needed()
            page.screenshot(path=str(output / 'route-move.png'))
        page.get_by_role('button', name='Move route', exact=True).click()
        expect(page.get_by_label('Selected hex', exact=True)).to_have_value('custom-water-hex')
        expect(page.get_by_role('button', name='Edit Collect Water', exact=True)).to_be_visible()
        custom = page.locator('#custom-hexes')
        custom.locator('summary').click()
        expect(custom).to_contain_text('Ring 2 · Priority 3 · 0 unlocks')
        custom.get_by_role('combobox').select_option('2')
        custom.get_by_role('button', name='(2, -1)').click()
        expect(page.get_by_role('button', name='Hex (2, -1)', exact=True)).to_be_focused()
        order = page.locator('#discovery-order')
        order.locator('summary').click()
        expect(order).to_contain_text('Gated · Requires Beyond the Woodland')
        order.get_by_label('Discovery progression context').select_option('outer')
        expect(order).to_contain_text('First eligible tier · Priority 3')
        if output:
            page.locator('.explore-map-canvas').screenshot(path=str(output / 'explore-map-mobile.png'))
        order.get_by_label('Discovery ring').select_option('1')
        expect(order).to_contain_text('Priority 1 · Random tie possible')
        find_hex('0, 0')
        expect(page.locator('#explore-layout')).to_contain_text('marked at the center')
        dialog = review_save(page)
        expect(dialog).to_contain_text('(2, -1)')
        expect(dialog).to_contain_text('Discovery priority 3')
        dialog.get_by_role('button', name='Confirm save', exact=True).click()
        expect(page.locator('#status')).to_contain_text('Saved Explore settings')
        page.reload()
        find_hex('(2, -1)')
        expect(page.get_by_label('Finite Knowledge')).to_have_value('25')
        saved_hex = next(hex_record for hex_record in json.loads(catalog_path.read_text())['layout']
                         if hex_record['id'] == 'custom-water-hex')
        assert saved_hex == {'id': 'custom-water-hex', 'q': 2, 'r': -1,
                             'routes': ['scavenge-water'], 'beyondWoodland': True, 'discoveryPriority': 3}
        layout = page.locator('details').filter(has=page.get_by_text('Map layout', exact=True))
        if layout.get_attribute('open') is None:
            page.get_by_text('Map layout', exact=True).click()
        expect(priority).to_have_value('3')
        if output:
            priority.scroll_into_view_if_needed()
            page.screenshot(path=str(output / 'discovery-priority.png'))
        page.get_by_role('button', name='+ Add route', exact=True).click()
        page.get_by_label('Route ID', exact=True).fill('custom-water-pool')
        page.get_by_label('Deposit per hex').fill('120')
        page.get_by_role('button', name='Add route', exact=True).click()
        expect(page.get_by_role('button', name='Edit custom-water-pool', exact=True)).to_be_visible()
        expect(page.get_by_role('button', name='Edit Collect Water', exact=True)).to_be_visible()
        find_hex('(0, -2)')
        page.get_by_role('button', name='+ Add route', exact=True).click()
        page.get_by_label('Route to attach', exact=True).select_option('custom-water-pool')
        page.get_by_role('button', name='Attach route', exact=True).click()
        expect(page.get_by_role('button', name='Edit custom-water-pool', exact=True)).to_be_visible()
        dialog = review_save(page)
        expect(dialog).to_contain_text('custom-water-pool')
        dialog.get_by_role('button', name='Confirm save', exact=True).click()
        expect(page.locator('#status')).to_contain_text('Saved Explore settings')
        route_catalog = json.loads(catalog_path.read_text())
        assert route_catalog['routes']['custom-water-pool']['deposit'] == 1200000
        assert {row['id'] for row in route_catalog['layout'] if 'custom-water-pool' in row['routes']} == {
            'custom-water-hex', 'aphid-thicket'
        }
        page.reload()
        find_hex('(0, -2)')
        expect(page.get_by_label('Collect water · Finite deposit')).to_have_value('120')
        page.get_by_text('Generation rules', exact=True).click()
        page.get_by_role('button', name='Add ring').click()
        page.get_by_label('Guarantee water').check()
        page.get_by_label('Site count', exact=True).fill('12')
        preview = page.get_by_role('button', name='Preview seed')
        preview.click()
        result = page.locator('#ring-result')
        expect(result).to_contain_text('free coordinates', timeout=20000)
        page.get_by_label('Site count', exact=True).fill('6')
        preview.click()
        expect(result.locator('div')).to_have_count(6, timeout=20000)
        expect(result.locator('.resource-water').first).to_be_visible()
        assert page.evaluate('document.documentElement.scrollWidth') == 390
        if output:
            result.scroll_into_view_if_needed()
            page.screenshot(path=str(output / 'ring-preview.png'))
        dialog = review_save(page)
        expect(dialog).to_contain_text('Seed 42')
        dialog.get_by_role('button', name='Confirm save', exact=True).click()
        expect(page.locator('#status')).to_contain_text('Saved Explore settings')
        page.reload()
        expect(page.get_by_label('Guarantee water')).to_be_checked()
        page.get_by_text('Collection trails', exact=True).click()
        page.get_by_label('Workers per guide', exact=True).fill('7')
        page.get_by_label('Base efficiency (%)').fill('80')
        page.get_by_label('Supply scaling (%)').fill('50')
        page.get_by_role('button', name='Preview trail').click()
        crew = page.get_by_role('combobox', name='Trail workers', exact=True)
        expect(crew).to_be_visible(timeout=20000)
        crew.select_option('10')
        expect(page.locator('#trail-rates')).to_contain_text('2 guides')
        if output:
            page.locator('#trail-rates').scroll_into_view_if_needed()
            page.screenshot(path=str(output / 'trail-editor.png'))
        save_changes(page)
        expect(page.locator('#status')).to_contain_text('Saved Explore settings')
        page.reload()
        expect(page.get_by_label('Workers per guide', exact=True)).to_have_value('7')
    finally:
        page.close()


def check_custom_chamber(browser, origin, output):
    for width in (390, 1280):
        page = browser.new_page(viewport={'width': width, 'height': 840})
        page.goto(origin + '/chambers')
        key = 'custom-resin-vault-' + str(width)
        page.locator('#create-chamber').click()
        page.locator('#new-name').fill('Resin Vault')
        page.locator('#new-id').fill(key)
        page.get_by_role('button', name='Add to draft', exact=True).click()
        page.locator('#chamber-order').fill('30')
        page.locator('#chamber-gate').select_option(index=1)
        page.get_by_role('button', name='Undo', exact=True).click()
        expect(page.locator('#chamber-gate')).to_have_value('')
        page.get_by_role('button', name='Redo', exact=True).click()
        required = page.locator('#chamber-gate').input_value()
        assert required
        page.screenshot(path=str(output / f'custom-chamber-{width}.png'))
        page.locator('#price-preview summary').click()
        page.locator('#preview-resource').select_option('sugar')
        expect(page.locator('#price-preview-result tbody tr').first.locator('td').last).to_have_text('10', timeout=20000)
        with page.expect_response(lambda r: r.request.method == 'PUT') as response:
            save_changes(page)
        assert response.value.ok, response.value.text()
        page.reload()
        page.locator('#chamber').select_option(key)
        expect(page.locator('#chamber-gate')).to_have_value(required)
        expect(page.locator('#chamber-order')).to_have_value('30')
        page.close()


def check_lineage(browser, origin, output):
    page = browser.new_page(viewport={'width': 390, 'height': 844}, is_mobile=True, has_touch=True)
    try:
        page.goto(origin + '/lineage')
        picker = page.locator('#lineage-understanding')
        picker.select_option('shared-paths')
        page.get_by_label('DNA per founding').fill('2')
        page.get_by_label('DNA cost').fill('3')
        page.get_by_text('Preview next founding').click()
        expect(page.locator('#eligibility')).to_contain_text('Insufficient DNA')
        page.get_by_label('Banked DNA').fill('1')
        expect(page.locator('#eligibility')).to_contain_text('Available')
        page.locator('#shared-paths-requires').select_option('beyond-woodland')
        save_changes(page)
        expect(page.locator('#status')).to_contain_text('Circular', timeout=20000)
        page.locator('#shared-paths-requires').select_option('')
        picker.select_option('satellite-nests')
        page.locator('#satellite-nests-requires').select_option('shared-paths')
        page.get_by_label('Previous foundings').fill('2')
        page.get_by_label('Prerequisite already learned').check()
        expect(page.locator('#eligibility')).to_contain_text('Available')
        if output:
            page.locator('#eligibility').scroll_into_view_if_needed()
            page.screenshot(path=str(output / 'lineage-workshop.png'))
        save_changes(page)
        expect(page.locator('#status')).to_contain_text('Saved Lineage', timeout=20000)
        page.reload()
        picker.select_option('satellite-nests')
        expect(page.locator('#satellite-nests-requires')).to_have_value('shared-paths')
        expect(page.get_by_label('DNA per founding')).to_have_value('2')
        page.locator('#new-understanding').click()
        page.locator('#rule-name').fill('Packed provisions')
        page.get_by_text('Add to draft', exact=True).click()
        page.get_by_label('Starting Protein').fill('12')
        if output:
            page.locator('#custom-packed-provisions-amount').scroll_into_view_if_needed()
            page.screenshot(path=str(output / 'custom-understanding.png'))
        save_changes(page)
        expect(page.locator('#status')).to_contain_text('Saved Lineage', timeout=20000)
        page.reload()
        picker.select_option('custom-packed-provisions')
        expect(page.get_by_label('Starting Protein')).to_have_value('12')
        assert page.evaluate('document.documentElement.scrollWidth') == 390
    finally:
        page.close()


def check_passive_understanding(browser, origin, output):
    for width, effect in [(390, 'broodNurseCare'), (1280, 'scoutDurationReduction')]:
        page = browser.new_page(viewport={'width': width, 'height': 850})
        page.goto(origin + '/lineage')
        page.locator('#new-understanding').click()
        name = f'Passive {width}'
        key = f'custom-passive-{width}'
        page.locator('#rule-name').fill(name)
        page.get_by_text('Add to draft', exact=True).click()
        page.locator(f'#{key}-effect').select_option(effect)
        amount = page.locator(f'#{key}-effect-percent')
        amount.fill('25')
        amount.press('Tab')
        if output:
            amount.scroll_into_view_if_needed()
            page.screenshot(path=str(output / f'passive-understanding-{width}.png'))
        save_changes(page)
        expect(page.locator('#status')).to_contain_text('Saved Lineage', timeout=20000)
        page.reload()
        page.locator('#lineage-understanding').select_option(key)
        expect(page.locator(f'#{key}-effect')).to_have_value(effect)
        expect(amount).to_have_value('25')
        page.close()


def check_promotion(browser, origin, catalog_path, output):
    for width, amount in [(390, '80'), (1280, '90')]:
        page = browser.new_page(viewport={'width': width, 'height': 850})
        page.goto(origin + '/population')
        page.locator('#population-caste').select_option('replete')
        page.locator('summary', has_text='Promotion').click()
        water = page.locator('#promotion-water')
        previous = water.input_value()
        water.fill(amount)
        expect(page.locator('#promotion-preview')).to_contain_text(
            f'Capacity {3 * int(amount)} · With Dry Season {3 * (int(amount) + 25)}')
        page.locator('#undo').click()
        expect(water).to_have_value(previous)
        page.locator('#redo').click()
        expect(water).to_have_value(amount)
        water.evaluate("el => el.closest('details').open = true")
        page.screenshot(path=str(output / f'promotion-{width}.png'))
        with page.expect_response(lambda r: r.request.method == 'PUT') as response:
            save_changes(page)
        assert response.value.ok
        settings = json.loads(catalog_path.read_text())['replete']['promotion']
        assert set(settings) == {'sugar', 'protein', 'water'}
        page.reload()
        page.locator('#population-caste').select_option('replete')
        expect(water).to_have_value(amount)
        page.close()


def check_resident_queen(browser, origin, output):
    for width in (390, 1280):
        page = browser.new_page(viewport={'width': width, 'height': 850})
        try:
            page.goto(origin + '/population')
            picker = page.get_by_label('Caste', exact=True)
            for caste in ('small', 'worker', 'scout', 'replete', 'daughter-queen'):
                picker.select_option(caste)
                expect(page.get_by_label('Adult upkeep · Sugar/s')).to_be_visible()
            picker.select_option('resident-queen')
            expect(page.get_by_label('Adult upkeep · Sugar/s')).to_have_count(0)
            link = page.get_by_role('link', name='Edit queen laying intervals in Colony Base')
            if output:
                page.screenshot(path=str(output / f'resident-queen-{width}.png'))
            link.click()
            expect(page.locator('#laying-earlyLayingTicks')).to_be_focused()
            expect(page.locator('#laying-panel')).to_have_attribute('open', '')
        finally:
            page.close()


def check_population(browser, origin, catalog_path, output):
    page = browser.new_page(viewport={'width': 390, 'height': 844}, is_mobile=True, has_touch=True)
    try:
        page.goto(origin + '/settings-index')
        search = page.get_by_label('Search balance settings')
        expect(search).to_be_enabled()
        search.fill('scout larval care')
        page.get_by_role('link', name='Scout · Larval care time').click()
        care = page.get_by_label('Larval care time (s)', exact=True)
        expect(care).to_be_focused()
        expect(care).to_have_value('60')
        upkeep = page.get_by_label('Adult upkeep · Sugar/s', exact=True)
        expect(upkeep).to_have_value('0.2')
        if output:
            page.screenshot(path=str(output / 'population-workshop-mobile.png'))
        care.fill('72')
        upkeep.fill('0.17')
        page.get_by_role('button', name='Undo', exact=True).click()
        expect(upkeep).to_have_value('0.2')
        page.get_by_role('button', name='Redo', exact=True).click()
        expect(upkeep).to_have_value('0.17')
        dialog = review_save(page)
        expect(dialog).to_contain_text('60 → 72')
        dialog.get_by_role('button', name='Confirm save', exact=True).click()
        expect(page.locator('#status')).to_contain_text('Saved Population settings')
        scout = json.loads(catalog_path.read_text())['scout']
        assert scout['adultSugarPerSecond'] == 1700 and scout['larvaCare'] == 3600000
        page.reload()
        expect(care).to_have_value('72')
        expect(upkeep).to_have_value('0.17')
        page.locator('#population-caste').select_option('daughter-queen')
        page.get_by_text('Royal Brood', exact=True).click()
        preview = page.locator('#royal-preview')
        expect(preview).to_contain_text('600s')
        page.get_by_label('Nurses per slot').fill('0')
        expect(page.locator('#save')).to_be_disabled()
        page.get_by_label('Nurses per slot').fill('5')
        page.get_by_label('Larva care (nurse-seconds)').fill('1200')
        page.get_by_label('Larva · Water / nurse-second').fill('0.02')
        expect(preview).to_contain_text('360s')
        expect(preview).to_contain_text('1100 110 50')
        if output:
            preview.scroll_into_view_if_needed()
            page.screenshot(path=str(output / 'royal-preview.png'))
        save_changes(page)
        expect(page.locator('#status')).to_contain_text('Saved Population settings')
        page.reload()
        page.locator('#population-caste').select_option('daughter-queen')
        expect(page.get_by_label('Larva care (nurse-seconds)')).to_have_value('1200')
        page.locator('#population-caste').select_option('scout')
        page.get_by_label('Minimum adult lifespan (min)').fill('61')
        expect(page.locator('#population-warning')).to_contain_text('exceeds its maximum')
        save_changes(page)
        expect(page.locator('#status')).to_contain_text('Invalid care, feeding, upkeep or lifespan settings.')
        assert json.loads(catalog_path.read_text())['scout']['minLifeMinutes'] == 45
        assert page.evaluate('document.documentElement.scrollWidth') == 390
    finally:
        page.close()


def main():
    output = Path(sys.argv[1]) if len(sys.argv) == 2 else None
    if output:
        output.mkdir(parents=True, exist_ok=True)
    with TemporaryDirectory() as directory:
        tuning = Path(directory) / 'upgrades.json'
        chambers = Path(directory) / 'chambers.json'
        exploration = Path(directory) / 'exploration.json'
        population = Path(directory) / 'population.json'
        balance_dir = Path(__file__).resolve().parents[1] / 'src/main/balance'
        shutil.copyfile(balance_dir / 'upgrades.json', tuning)
        shutil.copyfile(balance_dir / 'chambers.json', chambers)
        shutil.copyfile(balance_dir / 'exploration.json', exploration)
        shutil.copyfile(balance_dir / 'population.json', population)
        lineage = Path(directory) / 'lineage.json'
        shutil.copyfile(balance_dir / 'lineage.json', lineage)
        with EditorServer(0, balance_bundle(), tuning, chambers, exploration=exploration, population=population, lineage=lineage) as server:
            Thread(target=server.serve_forever, daemon=True).start()
            try:
                with sync_playwright() as playwright:
                    chromium = shutil.which('chromium')
                    launch = {'executable_path': chromium} if chromium else {}
                    browser = playwright.chromium.launch(**launch)
                    try:
                        check_unlock_cycle(browser, server.origin, tuning, output)
                        check(browser, server.origin, tuning, output)
                        check_alternative_paths(browser, server.origin, output)
                        base = Path(directory) / 'milestone-base.json'
                        shutil.copyfile(balance_dir / 'colony-base.json', base)
                        with EditorServer(0, balance_bundle(), colony_base=base) as isolated:
                            Thread(target=isolated.serve_forever, daemon=True).start()
                            try:
                                check_laying(browser, isolated.origin, output)
                                check_milestones(browser, isolated.origin, output)
                            finally:
                                isolated.shutdown()
                        check_relocation(browser, server.origin, output)
                        check_explore_navigation(browser, server.origin, output)
                        check_explore(browser, server.origin, exploration, output)
                        check_resident_queen(browser, server.origin, output)
                        check_population(browser, server.origin, population, output)
                        check_promotion(browser, server.origin, population, output)
                        check_lineage(browser, server.origin, output)
                        check_passive_understanding(browser, server.origin, output)
                        check_custom_chamber(browser, server.origin, output)
                        page = browser.new_page(viewport={'width': 390, 'height': 844}, is_mobile=True, has_touch=True)
                        page.goto(server.origin + '/chambers')
                        page.locator('#chamber').select_option('Nest')
                        space = page.get_by_role('group', name='Tunneling Space', exact=True)
                        fields = space.locator('input')
                        expect(fields).to_have_count(3)
                        expect(space.get_by_label('Flat increase per level', exact=True)).to_have_value('0')
                        assert fields.evaluate_all('(inputs) => new Set(inputs.map(input => input.offsetTop)).size') == 1
                        base_cost = space.get_by_label('Base', exact=True)
                        saved_cost = base_cost.input_value()
                        base_cost.fill('21')
                        page.locator('#chamber').select_option('Nursery')
                        undo = page.get_by_role('button', name='Undo', exact=True)
                        redo = page.get_by_role('button', name='Redo', exact=True)
                        undo.click()
                        expect(page.locator('#chamber')).to_have_value('Nest')
                        expect(base_cost).to_have_value(saved_cost)
                        redo.click()
                        expect(base_cost).to_have_value('21')
                        assert page.evaluate('document.documentElement.scrollWidth') == 390
                        if output:
                            page.locator('header').screenshot(path=str(output / 'chamber-history-mobile.png'))
                        save_changes(page)
                        expect(page.get_by_role('status')).to_contain_text('Saved chamber settings')
                        expect(undo).to_be_disabled()
                        expect(redo).to_be_disabled()
                        assert json.loads(chambers.read_text())['Nest']['costs']['tunnelingSpace'] == {
                            'base': 210000, 'multiplier': 1.5, 'cap': {'base': 5000000, 'perLevel': 2500000}
                        }
                        page.locator('#chamber').select_option('Nursery')
                        protein = page.get_by_role('group', name='Protein', exact=True)
                        expect(protein.get_by_label('Base', exact=True)).to_have_value('3')
                        save = page.locator('header').get_by_role('button', name='Save changes')
                        revert = page.locator('header').get_by_role('button', name='Revert edits')
                        expect(save).to_be_disabled()
                        expect(revert).to_be_disabled()
                        expect(protein.locator('legend .resource-protein')).to_be_visible()
                        multiplier = protein.get_by_label('Multiplier', exact=True)
                        multiplier.fill('0.5')
                        page.get_by_role('button', name='Compare draft').click()
                        feedback = page.get_by_role('status')
                        feedback.get_by_role('button', name='Nursery · Protein · Multiplier').click()
                        expect(multiplier).to_be_focused()
                        if output:
                            feedback.screenshot(path=str(output / 'chamber-validation.png'))
                        multiplier.fill('1')
                        expect(feedback.get_by_role('button')).to_have_count(0)
                        candidate = json.loads(chambers.read_text())
                        candidate['Nursery']['costs']['protein']['multiplier'] = 0.5
                        revision = page.request.get(server.origin + '/api/chambers').json()['revision']
                        invalid = page.request.put(server.origin + '/api/chambers',
                            headers={'Origin': server.origin}, data={'catalog': candidate, 'revision': revision})
                        assert invalid.status == 422
                        assert invalid.json()['locations'] == [
                            {'record': 'Nursery', 'field': 'costs.protein.multiplier'}
                        ]
                        protein.get_by_label('Base', exact=True).fill('4.5')
                        page.locator('#chamber').select_option('Waste')
                        page.once('dialog', lambda dialog: dialog.accept())
                        revert.click()
                        page.locator('#chamber').select_option('Nursery')
                        expect(protein.get_by_label('Base', exact=True)).to_have_value('3')
                        expect(save).to_be_disabled()
                        protein.get_by_label('Base', exact=True).fill('4.5')
                        save_changes(page)
                        expect(revert).to_be_disabled()
                        expect(page.get_by_role('status')).to_contain_text('Saved chamber settings')
                        rule = json.loads(chambers.read_text())['Nursery']['costs']['protein']
                        assert rule == {'base': 45000, 'perLevel': 30000}
                        page.reload()
                        page.locator('#chamber').select_option('Nursery')
                        expect(protein.get_by_label('Base', exact=True)).to_have_value('4.5')
                        protein.get_by_label('Base', exact=True).fill('4.75')
                        page.get_by_role('link', name='Upgrades', exact=True).click()
                        sugar = page.get_by_label('Sugar', exact=True)
                        sugar.fill('80')
                        page.reload()
                        expect(sugar).to_have_value('80')
                        expect(page.locator('#draft-summary')).to_contain_text('Upgrades and Chambers')
                        page.get_by_role('link', name='Chambers', exact=True).click()
                        page.locator('#chamber').select_option('Nursery')
                        expect(protein.get_by_label('Base', exact=True)).to_have_value('4.75')
                        assert json.loads(chambers.read_text())['Nursery']['costs']['protein']['base'] == 45000
                        assert json.loads(tuning.read_text())['StandardWorkers']['cost']['sugar'] == 750000
                        scenario = page.get_by_label('Scenario', exact=True)
                        scenario.select_option('growth-first')
                        with page.expect_response('**/api/compare', timeout=120000) as comparison:
                            page.get_by_role('button', name='Compare draft').click()
                        response = comparison.value
                        pair = response.request.post_data_json['drafts']
                        assert pair['/api/catalog']['catalog']['StandardWorkers']['cost']['sugar'] == 800000
                        assert pair['/api/chambers']['catalog']['Nursery']['costs']['protein']['base'] == 47500
                        result = response.json()
                        assert result['scenario']['policy'] == 'growth-first'
                        assert result['saved']['balanceId'] != result['draft']['balanceId']
                        expect(page.locator('#comparison-status')).to_contain_text('Growth first')
                        expect(page.locator('#comparison-result')).to_contain_text('Balance IDs')
                        protein.get_by_label('Base', exact=True).fill('5')
                        expect(page.locator('#comparison-status')).to_contain_text('Out of date')
                        undo.click()
                        expect(protein.get_by_label('Base', exact=True)).to_have_value('4.75')
                        expect(page.locator('#comparison-status')).not_to_contain_text('Out of date')
                        redo.click()
                        expect(page.locator('#comparison-status')).to_contain_text('Out of date')
                        undo.click()
                        if output:
                            page.locator('.comparison').screenshot(path=str(output / 'comparison-scenario.png'))

                        if output:
                            page.locator('#draft-summary').screenshot(path=str(output / 'recoverable-workshop-draft.png'))
                        page.once('dialog', lambda dialog: dialog.accept())
                        revert.click()
                        assert page.evaluate('document.documentElement.scrollWidth') == 390
                        page.locator('#chamber').select_option('FoodStorage')
                        capacity = page.locator('#capacity').get_by_label('Sugar storage', exact=True)
                        expect(capacity).to_have_value('1000')
                        capacity.fill('750')
                        page.locator('#chamber').select_option('Nursery')
                        review = review_save(page)
                        change = review.locator('li').filter(has_text='Sugar storage')
                        expect(change.locator('.resource-sugar')).to_be_visible()
                        if output:
                            review.screenshot(path=str(output / 'chamber-draft-review.png'))
                        change.get_by_role('button').click()
                        expect(review).not_to_be_visible()
                        expect(capacity).to_be_focused()
                        expect(capacity).to_have_value('750')
                        assert json.loads(chambers.read_text())['FoodStorage']['bonuses'][0]['amount'] == 10000000
                        save_changes(page)
                        expect(page.get_by_role('status')).to_contain_text('Saved chamber settings')
                        assert json.loads(chambers.read_text())['FoodStorage']['bonuses'] == [
                            {'type': 'storageCapacity', 'resource': 'sugar', 'amount': 7500000},
                            {'type': 'storageCapacity', 'resource': 'protein', 'amount': 1000000}
                        ]
                        page.reload()
                        page.locator('#chamber').select_option('FoodStorage')
                        expect(capacity).to_have_value('750')
                        page.locator('#chamber').select_option('Waste')
                        bonuses = page.locator('#capacity')
                        picker = bonuses.get_by_role('combobox', name='Bonus type and target')
                        picker.select_option(label='Water storage')
                        bonuses.get_by_role('button', name='Add bonus').click()
                        water = bonuses.get_by_label('Water storage', exact=True)
                        expect(water).to_be_focused()
                        water.fill('250')
                        expect(water.locator('..').locator('svg')).to_be_visible()
                        expect(picker.get_by_role('option', name='Water storage')).to_have_count(0)
                        undo.click()
                        expect(water).to_have_value('0')
                        undo.click()
                        expect(water).to_have_count(0)
                        redo.click()
                        redo.click()
                        expect(water).to_have_value('250')
                        save_changes(page)
                        expect(page.get_by_role('status')).to_contain_text('Saved chamber settings')
                        page.reload()
                        page.locator('#chamber').select_option('Waste')
                        expect(water).to_have_value('250')
                        if output:
                            bonuses.screenshot(path=str(output / 'chamber-bonuses.png'))
                            page.screenshot(path=str(output / 'chambers-mobile.png'))
                        bonuses.get_by_role('button', name='Remove Water storage').click()
                        bonuses.get_by_role('button', name='Remove Waste capacity (with waste unlocked)').click()
                        save_changes(page)
                        expect(page.get_by_role('status')).to_contain_text('Saved chamber settings')
                        assert 'bonuses' not in json.loads(chambers.read_text())['Waste']
                        page.reload()
                        page.locator('#chamber').select_option('Waste')
                        expect(water).to_have_count(0)
                        assert page.evaluate('document.documentElement.scrollWidth') == 390
                        page.close()
                    finally:
                        browser.close()
            finally:
                server.shutdown()
    print('PASS offline upgrade editor: tree width and rearrangement, typed bonuses, pricing, gates, stale tabs and reload')


if __name__ == '__main__':
    main()
