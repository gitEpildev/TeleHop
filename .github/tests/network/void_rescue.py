"""Exercise the release JARs using a real client, actual void damage and separate LuckPerms grants."""
import time

import yaml


def options(root, backend, name, file, section, **values):
    path = root / name / "plugins/TeleHop/config/single" / file
    data = yaml.safe_load(path.read_text())
    data.setdefault(section, {}).update(values)
    path.write_text(yaml.safe_dump(data))
    backend.command("telehop reload config", r"(?i)reloaded")


def check(root, client, guest, hub, survival, position):
    player = "ReviewMember"
    point = [14.5, 210.0, 23.5]
    target = [17.5, 210.0, 23.5]

    def switch(server, name):
        mark = server.mark()
        client.send("/server " + name)
        server.wait(player + " joined the game", mark)

    def grant(server, node, value):
        server.command(f"lp user {player} permission set telehop.void.{node} {value}", value)

    def gamemode(server, mode):
        server.send(f"minecraft:gamemode {mode} {player}")
        server.command(f"execute if entity @a[name={player},gamemode={mode}] run say MODE_OK", r"\[Server\] MODE_OK")

    def fall(server):
        server.command(f"minecraft:tp {player} 12 -170 22", "Teleported")

    switch(hub, "hub")
    hub.command("minecraft:forceload add 13 22 18 24", r"(?i)marked .*chunk|already|no chunks")
    hub.command("minecraft:fill 13 209 22 18 209 24 minecraft:stone", r"(?i)filled|blocks")
    hub.command(f"minecraft:tp {player} 14.5 210 23.5", "Teleported")
    client.command("/telehop spawn setdefault", "Saved the default spawn")
    options(root, hub, "hub", "features.yml", "features", **{"hub-spawn": True, "void-rescue": True})
    options(root, hub, "hub", "respawn.yml", "void-rescue", worlds=["world"])
    options(root, survival, "survival", "features.yml", "features", **{"void-rescue": True})
    options(root, survival, "survival", "respawn.yml", "void-rescue", worlds=["minecraft:overworld"])

    hub.command("minecraft:tp ReviewMember 17.5 210 23.5", "Teleported")
    switch(survival, "survival")
    switch(hub, "hub")
    position(hub, "Pos", point)
    # The other client is already on survival. Bring it to the hub and place it away from the default.
    mark = hub.mark()
    guest.send("/server hub")
    hub.wait("ReviewGuest joined the game", mark)
    hub.command("minecraft:tp ReviewGuest 17.5 210 23.5", "Teleported")
    switch(survival, "survival")
    mark = hub.mark()
    client.send("/tp ReviewGuest")
    hub.wait(player + " joined the game", mark)
    position(hub, "Pos", target)
    grant(hub, "rescue", "true")
    gamemode(hub, "survival")
    fall(hub)
    position(hub, "Pos", point)
    # A free-flying spectator below the build floor must return without taking damage.
    gamemode(hub, "spectator")
    fall(hub)
    position(hub, "Pos", point)
    hub.command("execute if entity @a[name=ReviewMember,gamemode=spectator] run say SPECTATOR_RETAINED",
                r"\[Server\] SPECTATOR_RETAINED")
    gamemode(hub, "survival")

    hub.command("minecraft:tp ReviewMember 17.5 210 23.5", "Teleported")
    switch(survival, "survival")
    gamemode(survival, "survival")
    grant(survival, "rescue", "true")
    # Disable join placement here so only the rescue arrival can land the player on the marker.
    options(root, hub, "hub", "features.yml", "features", **{"hub-spawn": False, "hub-respawn": False, "random-respawn": False})
    hub_mark = hub.mark()
    fall(survival)
    hub.wait(player + " joined the game", hub_mark)
    position(hub, "Pos", point)

    # Survival saved the traveller below its floor. A return trip must finish at the guest.
    mark = survival.mark()
    guest.send("/server survival")
    survival.wait("ReviewGuest joined the game", mark)
    survival.command("minecraft:fill 16 209 22 18 209 24 minecraft:stone", r"(?i)filled|blocks")
    survival.command("minecraft:tp ReviewGuest 17.5 210 23.5", "Teleported")
    for _ in range(2):
        mark = survival.mark()
        client.send("/tp ReviewGuest")
        survival.wait(player + " joined the game", mark)
        position(survival, "Pos", target)
        # Recheck after the five-second rescue window to catch a second, late transfer.
        time.sleep(6)
        position(survival, "Pos", target)
        mark = hub.mark()
        fall(survival)
        hub.wait(player + " joined the game", mark)
        position(hub, "Pos", point)
    # A manual return to the old void position has no pending safe destination.
    mark = hub.mark()
    switch(survival, "survival")
    hub.wait(player + " joined the game", mark)
    position(hub, "Pos", point)

    # Make the saved hub spawn unavailable without touching files behind the storage service.
    options(root, hub, "hub", "respawn.yml", "void-rescue", **{"include-spectators": False})
    gamemode(hub, "spectator")
    hub.command("minecraft:tp ReviewMember 14.5 -75 23.5", "Teleported")
    client.command("/telehop spawn setdefault", "Saved the default spawn")
    hub.command("minecraft:tp ReviewMember 14.5 210 23.5", "Teleported")
    gamemode(hub, "survival")
    hub.command("minecraft:gamerule minecraft:keep_inventory false", r"(?i)false")
    hub.command("minecraft:clear ReviewMember", r"(?i)removed|no items")
    hub.command("minecraft:item replace entity ReviewMember hotbar.2 with minecraft:diamond[minecraft:custom_data={void_test:1b}] 7", r"(?i)replaced")
    hub.command('minecraft:item replace entity ReviewMember armor.head with minecraft:golden_helmet'
                '[minecraft:enchantments={"minecraft:vanishing_curse":1}]', r"(?i)replaced")
    hub.command("minecraft:item replace entity ReviewMember weapon.offhand with minecraft:shield", r"(?i)replaced")
    hub.command("experience set ReviewMember 10 levels", r"(?i)experience levels|levels")
    grant(hub, "override", "true")

    def items():
        return hub.command("data get entity ReviewMember Inventory", r"entity data: (\[[^\r\n]*\])")[1]

    def equipment():
        return hub.command("data get entity ReviewMember equipment", r"entity data: (\{[^\r\n]*\})")[1]

    original, worn = items(), equipment()
    assert "diamond" in original and "void_test" in original
    assert "golden_helmet" in worn and "shield" in worn
    mark = client.mark()
    hub.command("minecraft:damage ReviewMember 1000 minecraft:out_of_world", r"(?i)applied|damaged")
    client.wait("CLIENT_DEATH", mark)
    client.wait("CLIENT_READY", mark)
    assert (items(), equipment()) == (original, worn), "Void death changed an inventory or equipment slot"
    hub.command("execute unless entity @e[type=item,x=14.5,y=210,z=23.5,distance=..5] run say VOID_NO_DUPLICATE", r"\[Server\] VOID_NO_DUPLICATE")
    hub.command("experience query ReviewMember levels", r"(?i)has 0 experience levels")
    grant(hub, "override", "false")
    mark = client.mark()
    hub.command("minecraft:damage ReviewMember 1000 minecraft:out_of_world", r"(?i)applied|damaged")
    client.wait("CLIENT_DEATH", mark)
    client.wait("CLIENT_READY", mark)
    assert items() == "[]", "Inventory retained without the override grant"
    hub.command("execute unless items entity ReviewMember armor.head * unless items entity ReviewMember weapon.offhand * run say GEAR_EMPTY", r"\[Server\] GEAR_EMPTY")
    hub.command("minecraft:tp ReviewMember 14.5 210 23.5", "Teleported")
    client.command("/telehop spawn setdefault", "Saved the default spawn")
    print("Passed hub arrival, local and remote void rescue, inventory slots, duplicate drops and permission control.", flush=True)
