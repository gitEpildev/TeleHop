# Custom spawn destinations

On a fresh installation, `/spawn` follows the existing regional or network hub setting and uses the destination backend's saved spawn. Operators choose every additional destination name. The same backend can host several Multiverse worlds, and one Velocity proxy can connect several backends.

## Define your own names in YAML

On the backend that owns the location, edit `plugins/TeleHop/config/<profile>/spawns.yml`, replacing `<profile>` with `single`, `multi` or `custom`. The following example defines two destinations. Replace the names, worlds and coordinates with values from your server.

```yaml
destinations:
  gardens:
    world: world
    x: 12.5
    y: 70
    z: -4.5
    yaw: 124.348755
    pitch: -12.599991
    access: public
  workshop:
    world: creative
    x: -8.5
    y: 68
    z: 21.5
    yaw: 0
    pitch: -12
    access: restricted

routing:
  enabled: false
  default: {}
  worlds: {}

```

Run `/telehop reload` on the backend you edited. Members can now run `/spawn gardens` from any participating backend. Grant `telehop.spawn.destination.workshop` to people who should have access to `/spawn workshop`. Changing a YAML key renames the destination on the next successful reload. Removing a key withdraws the destination. Update any routes and LuckPerms grants that use an old name. Tab suggestions refresh across backends within ten seconds. Travel reads the current database record.

Names are case-insensitive. Use one to 32 letters from the English alphabet, digits, underscores or hyphens. Start with a letter or digit. Quote all-digit YAML keys if you choose one. The shipped configuration defines no destinations.

## Change what bare `/spawn` does

Configure routes on the **source** backend. In the example below, `/spawn` in the training world uses the gardens location owned by the survival backend. In other worlds players go to the hub backend's existing default spawn.

```yaml
routing:
  enabled: true
  default: {server: hub}
  worlds:
    training: {server: survival, spawn: gardens}
```

TeleHop checks the exact namespaced world key, then the world name, then the backend default. If none matches, it uses the existing regional or network hub. A route with only a server name selects that server's saved default directly. World names are local to their owning backend. A missing named destination or unloaded destination world returns an error. A local trip uses the world operations selected for that backend. A remote trip uses the player's current Velocity connection and checks the destination again after arrival. For multiple proxies sharing these backends, see the [multi-proxy setup guide](multi-proxy.md).

### Keep a backend's own default and a separate network hub

For example, to make `/spawn` stay on a backend registered as `survival`, stand at the desired location there and run `/telehop spawn setdefault`. This saves the world, position and facing direction. The following route selects that point for bare `/spawn` in the backend's active `spawns.yml`.

```yaml
routing:
  enabled: true
  default: {server: survival}
  worlds: {}
```

Use the backend's own `server-name` in place of `survival`. Run `/telehop reload config` on each backend whose files you edited. A reload applies to that instance. Players can now use `/spawn` from any world on this backend to reach its saved default. Add a `worlds` entry where a world needs its own route. With routing disabled, a single-proxy backend uses the global hub and a multi-proxy backend uses its regional hub when configured. The optional `/hub` always selects the global hub.

## Enable the hub command

On each backend where players should use the command, edit `plugins/TeleHop/config/<profile>/features.yml`. Set these entries under the existing `features` mapping.

```yaml
features:
  spawn: true
  hub: true
```

Restart the backend to register `/hub`. To change its label, enable `commands.custom-names.enabled` in the root `config.yml` and edit `commands/hub.yml`. For example, `hub: {custom-name: {enabled: true, name: lobby, aliases: [hub]}}` registers both labels. The command uses the global `hub-server` in the active `general.yml`. Enable spawn travel on the receiving backend. Players need `telehop.hub`, granted by default. If a command visibility plugin is installed, allow the labels you registered.

An upgrade from 3.0.0 inherits `hub-command.enabled` from the old `config/spawns.yml` when `features.hub` is absent. V4 removes the obsolete switch from the active spawn configuration. [Migration and recovery](migration.md)

## Rescue players from the void

1. On the backend named by `hub-server`, stand at a safe landing point and run `/telehop spawn setdefault`. This writes the world, coordinates and facing direction to that backend's `storage.yml`. For standalone use, set `hub-server` to the local `server-name`.
2. On each backend where a fall should trigger rescue, set `features.void-rescue: true` in the active profile's `features.yml`. In its `respawn.yml`, list the exact loaded world names or namespaced keys. An empty list enables no worlds. For example, this includes a lobby world and leaves a separate duels world to its own rules.

```yaml
void-rescue:
  worlds:
    - lobby
```

3. Run `/telehop config validate` and `/telehop reload config` on each edited backend. In the LuckPerms console, grant `lp group member permission set telehop.void.rescue true` to the group you want rescued. To keep the inventory on a void death as well, grant that group `telehop.void.override`. Both grants are checked on the backend where the player falls.
4. Test with a member in the listed world. Dropping below the world’s minimum height or taking void damage triggers one attempt per fall. Position checks also work when another plugin cancels damage. Set `void-rescue.include-spectators: false` to exclude observers. A remote trip uses the player's current Velocity proxy, which must be able to reach the global hub. Once a rescue attempt starts, its damage protection lasts at most five seconds. With both permissions, a void death in a listed world retains the inventory, including armour and the off hand. Experience follows the server's death rules.

A backend can remember a player's last position below the world when they leave through void rescue. If an eligible player joins that backend at those coordinates, TeleHop allows up to five seconds for the proxy to place them at an explicit destination. If they remain below the world, rescue proceeds. A new fall after joining safely uses the usual rules.

## Spawn on joining the hub

Hub joins and void rescue use the global hub's saved default in `storage.yml`. To move that landing point, stand at the new location on the hub and run `/telehop spawn setdefault` again. Named entries in `spawns.yml` serve `/spawn <name>` and explicit spawn routes.

Enable `features.hub-spawn` in the hub's active `features.yml` to place ordinary joins and transfers onto the hub at its saved default. Velocity selects the initial backend using its server order. The switch applies when a player reaches the configured hub and defaults to false. TeleHop applies it before completing an explicit arrival such as `/tp <player>`. If a lobby plugin also teleports players on join, turn off that plugin's join teleport when TeleHop manages arrivals. Set `features.hub-respawn` separately for deaths. [Configuration reference](configuration.md) · [Lobby, vanish and duel plugin settings](compatibility/lobby-plugins.md)

## Manage destinations in game

| Command | Effect |
|---|---|
| `/telehop spawn set <name> public` | Save your current world, position and orientation to that named YAML entry. Use `restricted` for permission-based access. |
| `/telehop spawn setdefault` | Save the ordinary backend spawn to `storage.yml` and update its SQL record. |
| `/telehop spawn list` | Show the network directory, owners and access policies. |
| `/telehop spawn delete <name>` | Print a confirmation command bound to the current revision. |

If you have edited the YAML outside the game, reload it before using the management commands. Saving a location in game updates the same file as manual configuration.

## MySQL, upgrades and backups

For proxy networks, install the backend and Velocity JARs from the same TeleHop release. Give each backend a unique `server-name` matching its Velocity registration. All instances must connect to the same database. Existing `storage.yml`, homes, warps and player data keep their existing formats. The backend creates a `spawns.yml` in each profile directory on first start.

| MySQL table | Stored data |
|---|---|
| `named_spawns` | Canonical name, owning backend, exact world, X/Y/Z, yaw, pitch, access policy and revision |
| `spawn_backends` | Backend name, default world, X/Y/Z, yaw, pitch, routing setting and hub command setting |
| `spawn_routes` | Owning backend, source world, target backend and optional target name. An empty source world identifies the backend default route. |

YAML is the source of configuration. At startup and reload, TeleHop validates it and replaces the owning backend's SQL snapshot in one transaction. A name already owned elsewhere rejects the whole change. An unchanged location retains its revision. A failed reload keeps the last accepted settings. Apply the correction in YAML and reload. Back up MySQL and every backend's TeleHop directory together.

Keep decimal yaw and pitch values as saved. From 4.1.2, TeleHop reads their full stored precision when checking a named destination and treats `-0.0` and `0.0` as the same position or direction. Existing destinations work after upgrading, including those previously reported as unavailable because of a rounded angle. [Diagnose an unavailable destination](troubleshooting.md)

## Member, moderator and administrator examples

```text
lp group moderator permission set telehop.spawn.destination.workshop true
lp group moderator permission set telehop.tp.player.self true
lp group moderator permission set telehop.admin.homes.list true
lp group admin permission set telehop.admin true
lp group admin permission set telehop.tp true
```

Members inherit `telehop.spawn`, `telehop.spawn.named` and `telehop.hub`. The moderator above can visit a player and inspect another player's home list. Grant `telehop.admin.homes.visit` to enable visits from that list. An explicit denial for a public destination takes precedence over its public setting. Permission checks use the player's effective Bukkit permissions, including the active LuckPerms context. If a command visibility plugin filters the command tree, allow the configured member commands there as well.
