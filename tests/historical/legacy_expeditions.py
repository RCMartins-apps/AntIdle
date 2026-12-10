"""Destination chooser helper for the historical carousel scenarios."""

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
