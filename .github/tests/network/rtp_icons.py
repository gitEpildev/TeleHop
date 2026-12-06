"""Check the display names and per-character RGB colours received by a Minecraft client."""
import json
import re

import yaml


def text_runs(component, inherited=None):
    if isinstance(component, str):
        yield component, inherited
        return
    colour = component.get("color", {}).get("value", inherited)
    text = component.get("text", {}).get("value", "")
    if text:
        yield text, colour
    for child in component.get("extra", {}).get("value", {}).get("value", []):
        yield from text_runs(child, colour)


def check(client):
    expected = [
        ("grass_block", "Overworld", "#268b49", "#b4f58c"),
        ("netherrack", "Nether", "#f43d30", "#ffaa35"),
        ("end_stone", "The End", "#c986ff", "#4856b8"),
    ]
    region = client.command("/rtp", r"MENU [^\r\n]*?(\d+)=red_concrete")
    menu = client.command(f":click {region[1]} red_concrete", r"MENU ([^\r\n]+)")[1]
    items = [(slot, material) for slot, material in re.findall(r"(\d+)=(\w+)", menu)]
    choices = [(slot, material) for slot, material in items if material != "spectral_arrow"]
    assert [material for _, material in choices] == [item[0] for item in expected] + ["moss_block"], choices
    custom = client.command(":item " + choices[-1][0], r"ITEM_NAME ([^\r\n]+)")[1]
    assert "".join(part for part, _ in text_runs(json.loads(custom)["value"])) == "Custom Meadow"
    for (slot, _), (_, name, start, end) in zip(choices[:-1], expected, strict=True):
        raw = client.command(":item " + slot, r"ITEM_NAME ([^\r\n]+)")[1]
        runs = list(text_runs(json.loads(raw)["value"]))
        assert "".join(part for part, _ in runs) == name, runs
        colours = [colour.lower() for _, colour in runs]
        assert (colours[0], colours[-1]) == (start, end) and len(set(colours)) >= 4, colours
    client.send(":close")


def check_region_layout(profile, data, client, hub):
    rtp = data["rtp"]
    original = rtp["regions"].copy()
    cases = [(2, [12, 14]), (3, [11, 13, 15]), (4, [10, 12, 14, 16]),
             (5, [11, 12, 13, 14, 15]), (7, list(range(10, 17))),
             (10, [11, 12, 13, 14, 15, 20, 21, 22, 23, 24]), (55, list(range(45)) + [53])]
    for size, expected in cases:
        regions = original.copy()
        for i in range(len(regions), size):
            regions[f"region-{i}"] = {"gui": {"material": "WHITE_WOOL", "name": f"Region {i}"}}
        rtp["regions"] = regions
        profile.write_text(yaml.safe_dump(data, sort_keys=False))
        hub.command("telehop reload config", r"(?i)reloaded")
        menu = client.command("/rtp", r"MENU ([^\r\n]+)")[1]
        placements = [(int(slot), item) for slot, item in re.findall(r"(\d+)=(\w+)", menu)]
        assert [slot for slot, _ in placements] == expected, (size, placements)
        assert [item for _, item in placements[:2]] == ["red_concrete", "blue_concrete"], placements
        if size == 55:
            last_page = client.command(":click 53 arrow", r"MENU ([^\r\n]+)")[1]
            slots = [int(slot) for slot in re.findall(r"(\d+)=white_wool", last_page)]
            assert slots == [20, 21, 22, 23, 24, 29, 30, 31, 32, 33] and "45=arrow" in last_page, last_page
            item = client.command(":item 33", r"ITEM_NAME ([^\r\n]+)")[1]
            assert "".join(text for text, _ in text_runs(json.loads(item)["value"])) == "Region 54"
            first_page = client.command(":click 45 arrow", r"MENU ([^\r\n]+)")[1]
            assert first_page == menu, first_page
        client.send(":close")
    print("Verified centred region menus for 2, 3, 4, 5, 7, 10 and 55 regions, including both page arrows.", flush=True)


def check_network_locations(profile, data, client, hub):
    topology = profile.with_name("general.yml")
    saved_topology = topology.read_bytes()
    try:
        general = yaml.safe_load(saved_topology)
        general["regions"] = {key: {"hub": "hub", "servers": ["hub"]} for key in ("eu", "usa", "east", "west", "mines")}
        topology.write_text(yaml.safe_dump(general, sort_keys=False))
        rtp = data["rtp"]
        rtp["regions"] = {}
        menu = rtp["gui"].setdefault("region-menu", {})
        menu.update({"use-network-locations": True, "title": "<#FF9900>Select Region</#FF9900>"})
        profile.write_text(yaml.safe_dump(data, sort_keys=False))
        hub.command("telehop reload config", r"(?i)reloaded")
        items = client.command("/rtp", r"MENU ([^\r\n]+)")[1]
        assert items == "12=blue_wool 14=red_wool", items
        title = client.command(":title-style", r"TITLE_STYLE ([^\r\n]+)")[1]
        assert "#ff9900" in title.lower() and "Select Region" in title, title
        for slot, label in [(12, "EU"), (14, "USA")]:
            raw = client.command(f":item {slot}", r"ITEM_NAME ([^\r\n]+)")[1]
            runs = list(text_runs(json.loads(raw)["value"]))
            assert "".join(part for part, _ in runs) == label and len({colour for _, colour in runs}) >= 2, runs
        client.send(":close")
        menu["location-count"] = 4
        # Check that reloading the operator's materials overrides the two bundled icons.
        overrides = menu.setdefault("location-items", {})
        overrides.setdefault("eu", {})["material"] = "BLUE_CONCRETE"
        overrides.setdefault("usa", {})["material"] = "RED_CONCRETE"
        profile.write_text(yaml.safe_dump(data, sort_keys=False))
        hub.command("telehop reload config", r"(?i)reloaded")
        assert client.command("/rtp", r"MENU ([^\r\n]+)")[1] == "10=blue_concrete 12=red_concrete 14=white_wool 16=white_wool"
        client.send(":close")
        general["regions"]["usa"]["enabled"] = False
        general["regions"]["east"]["enabled"] = False
        general["regions"]["west"]["enabled"] = False
        # Keep the separately configured mines command valid outside the automatic menu limit.
        menu["location-count"] = 1
        topology.write_text(yaml.safe_dump(general, sort_keys=False))
        profile.write_text(yaml.safe_dump(data, sort_keys=False))
        hub.command("telehop reload config", r"(?i)reloaded")
        dimensions = client.command("/rtp", r"MENU ([^\r\n]+)")[1]
        assert "grass_block" in dimensions and "moss_block" in dimensions and "wool" not in dimensions, dimensions
        client.send(":close")
        print("Verified automatic EU/USA, four locations, single-location Multiverse overrides and the orange title after reload.", flush=True)
    finally:
        topology.write_bytes(saved_topology)


def check_profile(root, client, hub):
    profile = root / "hub/plugins/TeleHop/config/single/rtp.yml"
    saved = profile.read_bytes()
    try:
        data = yaml.safe_load(saved)
        rtp = data["rtp"]
        # The existing direct command targets meadow in mines. Keep it valid throughout the reload.
        rtp["dimensions"] = {"overworld": "world", "nether": "world_nether", "end": "world_the_end", "meadow": "world"}
        rtp["gui"]["dimension-items"] = {"meadow": {"material": "MOSS_BLOCK", "name": "Custom Meadow"}}
        profile.write_text(yaml.safe_dump(data, sort_keys=False))
        hub.command("telehop reload config", r"(?i)reloaded")
        check(client)
        check_region_layout(profile, data, client, hub)
        check_network_locations(profile, data, client, hub)
    finally:
        profile.write_bytes(saved)
        hub.command("telehop reload config", r"(?i)reloaded")
    print("Verified three standard RTP icons, exact names and RGB gradients on the client.", flush=True)
