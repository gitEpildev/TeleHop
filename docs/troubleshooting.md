# Troubleshooting TeleHop

## A command is missing

Check the backend startup log for the TeleHop version and any configuration or database errors. Run `/telehop commands list` and inspect the appropriate group in `commands/`. Confirm the root custom-name switch and the group’s primary label and aliases. Restart the backend after changing registrations. If a command visibility plugin is installed, check its allowlist using the name registered on that backend.

For the V4 hub command, enable `features.hub` and `features.spawn` in `config/<profile>/features.yml`, check `commands/hub.yml` and restart the backend. In profile paths use the directory selected by the root `config.yml`, such as `single`. Players need `telehop.hub`. [Hub setup](spawns.md#enable-the-hub-command)

## Spawn sends a player to the wrong place

For bare `/spawn`, check the current world's override and the backend default in the **source** backend's active `spawns.yml`. If neither applies, check that backend's `hub-server` in the active `general.yml` and any regional hub in `regions.yml` for MULTI or CUSTOM. Match the target name to its registration on each Velocity proxy. Use `/telehop spawn setdefault` on the target backend to change its ordinary spawn.

For `/spawn <name>`, use `/telehop spawn list` to check the owner and access policy. Confirm that the named world is loaded there and that the player has the required permissions in both contexts. For a rejected reload, correct the error in the backend log and reload again. [Spawn routes and permissions](spawns.md)

### Diagnosing an unavailable named spawn

1. Run `/telehop spawn list` and note the destination's owning backend. Run `/telehop diagnostics` there to check its server ID and database circuit breaker.
2. On the owner, run `/telehop config validate`. With Multiverse, use `/mv list` to confirm the exact world in the active `spawns.yml` is loaded. Apply edits with `/telehop reload` on each backend whose files changed.
3. Try `/spawn <name>` on the owning backend, then through the proxy from another backend. A failure on the owner already narrows the investigation to the stored destination, world or permissions.
4. The published 4.1.1 build can reject a valid named spawn with decimal facing angles on MariaDB. To check that case, define a temporary second name with the same world, coordinates and access, but whole-number yaw and pitch. If only the second name works, record both angle pairs and the backend version when reporting the issue. Version 4.1.2 reads the full stored angles and accepts the original destination.

## Local spawns work but remote travel fails

Check that the Bukkit backend and Velocity proxy JARs are from the same TeleHop release. Each backend needs a unique `server-name`, matching the name registered on every proxy. Check `servers.backends` on each proxy and the shared database connection. For cross-proxy player lookups, also check `proxy.id`, Redis connectivity and the channel prefix. [Multi-proxy setup and partial upgrades](multi-proxy.md)

## Players respawn at the wrong location on the hub

On 4.1.1 and later, a lobby plugin can handle deaths while players keep using TeleHop’s spawn command. Edit the existing `features` section in `plugins/TeleHop/config/<profile>/features.yml`:

```yaml
features:
  spawn: true
  hub-respawn: false
  random-respawn: false
```

Keep the other feature settings in that file. Run `/telehop config validate`, then `/telehop reload config`. Use the configured spawn command to check its destination, then test a death with the same player to confirm that the lobby plugin selects the respawn location. Changing these switches preserves your saved spawn, command aliases and player data.

## A player using cross-server /tp lands at the lobby spawn

Check whether another plugin teleports the player after the destination backend's join event. Try the trip with that plugin's join teleport disabled and the target standing away from spawn. To let TeleHop handle ordinary arrivals, enable `features.hub-spawn` on the configured hub. TeleHop places ordinary arrivals before completing its own explicit trips. A later teleport by another plugin can still move the player.

## A player takes void damage without being rescued

On the source backend, check the active profile, `features.void-rescue`, the exact loaded world name in `void-rescue.worlds` and the player's effective `telehop.void.rescue` grant in that world. On the destination, check `hub-server`, the world in `storage.yml` and reachability through the player's proxy. Rescue also checks the player’s position below the world when damage is cancelled. Check the spectator setting and any other plugin that teleports players out of the void. Ordinary falling damage uses the server's usual behaviour. Check both rescue permissions when diagnosing inventory loss on a void death. [Void rescue setup](spawns.md#rescue-players-from-the-void)

## A player cannot set or use a warp

- `/setwarp` requires `telehop.admin.warps.set` and `/delwarp` requires `telehop.admin.warps.delete`.
- `/pwarp set` requires `telehop.pwarp` and an available personal warp slot. For example, grant `telehop.warps.3` to a group that may keep three personal warps.
- To visit another player's personal warp, the owner must mark it public. The general global-warp permission is `telehop.warp`. A specific global warp can also be granted with `telehop.warp.<name>`.

See the [warp guide](warps.md) and [permissions](permissions.md).

## TPA cannot find a player

Confirm the target is online and their backend appears in `servers.backends`. Player suggestions update periodically. Test from both entry proxies when investigating a multi-proxy network. If the target has disabled requests with `/tpatoggle`, they must enable them to receive a new request.

## Random teleport fails or is cancelled

Check the region mapping, world name and the range of safe terrain in the active `rtp.yml`. The destination world must be loaded. When `rtp.cancel-on-move` is enabled and `rtp.delay-seconds` is positive, moving during warmup cancels the trip. The `telehop.rtp.bypassdelay` permission skips this delay.

## Database settings or legacy migration fail

Check the database name, host, port and account on every instance. The account needs access from the Minecraft server host and privileges to create or upgrade tables. After changing credentials or pool settings, restart the affected instance so it opens a new pool. [Database setup](setup.md#step-1---create-the-mysql-database)

When a legacy YAML migration fails, the startup log identifies the file to correct. Preserve the original config, split files, storage and database backup. Restart to resume and check migrated data before allowing travel. [Migration and recovery](migration.md)
