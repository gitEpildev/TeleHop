# Hub arrivals, void rescue and duel arenas

A switch to another backend fires a join event there, even when the player stays on the same Velocity proxy. Two plugins can both complete a teleport during that join. The player sees the destination of the last successful teleport.

## Let TeleHop handle ordinary hub arrivals and explicit travel

1. On the configured hub, run `/telehop spawn setdefault` at the landing point. Enable `features.hub-spawn` in its active `features.yml`.
2. With PhoenixLobby 3.10.0, set `teleport-spawn: false` in `plugins/PhoenixLobby/modules/join-actions.yml`. Review first-join, every-join and group actions for other teleport commands. Apply PhoenixLobby settings with its own reload command.
3. Run `/telehop reload config` on each backend whose TeleHop settings changed. Place a second player away from hub spawn. Check an ordinary hub arrival and then a single `/tp <player>` from another backend.

PhoenixLobby's built-in join teleport runs five ticks after the join. In the two-client test it moved the traveller off the target and onto lobby spawn. Disabling that option let the same TeleHop command finish at the target. TeleHop's `features.hub-respawn` separately controls its handling of deaths on the hub. [Spawn and respawn settings](../spawns.md)

## Choose which worlds TeleHop rescues

Enable `features.void-rescue` on the source backend, list eligible world names or keys in `void-rescue.worlds` in its active `respawn.yml`, and grant `telehop.void.rescue`. The destination is the global hub's saved default in `storage.yml`. A player crossing a listed world's minimum height can be rescued even when another plugin cancels damage. The existing void-damage handler also handles damage delivered before a position check. Both paths share one attempt per fall.

PremiumVanish 2.10.3 can keep `InvisibilityFeatures.DisableDamage` enabled. Its damage handler can cancel void damage while a vanished player is still in Survival. To allow spectators to fly below the world, set `void-rescue.include-spectators: false`. An empty world list or a disabled feature leaves TeleHop rescue inactive. Inventory retention on a void death also requires `telehop.void.override`. [Permissions](../permissions.md)

After a cross-server rescue, the source backend may save the player's last coordinates below the world. On a return visit, TeleHop gives incoming travel up to five seconds to place the player. Reaching safe coordinates ends the wait. If the player stays below the world, rescue resumes. New falls from a safe login position are eligible immediately. Damage delivered after a backend quit belongs to the old connection and cannot consume the next visit’s rescue.

PhoenixLobby's `disable-void-death` world protection is separate from its join teleport. When active, it can send the player to its own spawn. Check its effective world settings if players land somewhere else. Exclude duel arenas from TeleHop's rescue list when PhoenixDuels handles their falls.

## Trace an unexpected game mode

Record the starting mode, the first mode change and the world where it happened. For a change on vanish or reappear, check PremiumVanish's `SurvivalFriendlyFeatures.GameMode.ChangeToOnVanish` and `ChangeToOnReappear`, including the active world's entry and the fallback. For a change on hub arrival, check PhoenixLobby's join actions. Its stock every-join action selected Adventure in the test. Also check the server's forced game mode, the Multiverse world's configured mode and any applicable WorldGuard `game-mode` region flag. [WorldGuard region flags](https://worldguard.enginehub.org/en/latest/regions/flags/#map-making)

In a controlled test, setting `ChangeToOnVanish.EU: CREATIVE` changed a Survival player to Creative immediately on vanishing in EU, before any void fall. With `KEEP`, the same local rescue retained Survival. Check the effective settings on the affected server to distinguish these cases.

PhoenixDuels 4.11.1 and PhoenixDuelsLite 4.11.1 can set match modes, restore a disconnected competitor and return players after a match. Two clients exercised arena entry, death, match completion and reconnect in a temporary arena outside the rescue list with each edition. Keep the arena, kit and mode under PhoenixDuels' control. TeleHop rescue leaves game mode and visibility to the server and the plugins managing them. [Verification record](../releases/4.2.0.md)
