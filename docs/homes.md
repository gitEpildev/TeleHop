# Homes

Players can save named personal teleport locations up to their permission allowance. Homes persist in the shared database and work across backends.

## GUI

Use `/home` or `/homes` to open the menu. Each page holds ten slots. A ten-home allowance gives one page with Exit. A twenty-home allowance gives two pages, and an unlimited allowance lets the player open further pages. A gold arrow advances, and the red barrier goes back or exits. The title shows the page number. If a rank loses slots, homes beyond its new allowance stay saved and accessible by name.

| Slot State | Default Material | Description |
|------------|------------------|-------------|
| **Occupied (set)** | Lime Bed | Shows the home name, server, world, and coordinates. Click to open the manage sub-menu. |
| **Available (empty)** | Red Bed | Click to save a numbered home at your current position, or use `/sethome <name>` to choose a name. |
| **Locked** | Light Blue Bed | Player lacks the permission. Shows "Upgrade to unlock" lore. |

All bed colours are configurable in `home.yml` using any Minecraft bed material name (`LIME_BED`, `RED_BED`, `LIGHT_BLUE_BED`, etc.).

### World & Server Display

The home tooltip shows the server and world dimension with configurable colours:

- **Overworld** - green by default
- **Nether** - red-to-gold gradient by default
- **The End** - purple-to-blue gradient by default

Server names appear in white by default. To give a backend its own display name or colour, add its name under `homes.server-colors` in the active `home.yml`. Dimension colours are set under `homes.world-colors`.

Coordinates can be hidden by setting `show-location: false`.

### Manage Sub-Menu

Clicking an occupied home opens a sub-menu with:

- **Teleport** (green wool) - teleports to the home, cross-server if needed
- **Delete** (red wool) - opens a confirmation prompt

## Named Homes

Homes are identified by a custom name chosen by the player (e.g. `MYCOOLBASE`, `nether_hub`, `farm`).

- Names are case-insensitive: `Base` and `base` are treated as the same home
- Names can contain English letters, digits, spaces and underscores
- Maximum name length: 32 characters
- Overwriting: if you `/sethome` with an existing name, the location is updated

## Blocked Servers

Servers listed in `homes.blocked-servers` (e.g. `lobby`) prevent players from setting new homes on those servers. Players can still:

- Open the `/home` GUI from any server
- Teleport to existing homes from any server
- View their homes list

Empty bed slots on blocked servers show "Cannot set homes on this server" in red.

## Commands

| Command | Description |
|---------|-------------|
| `/home`, `/homes` | Open the homes menu |
| `/home <name>`, `/homes <name>` | Suggest saved names and teleport directly to the selected home |
| `/sethome <name>` | Sets a named home at your current location |
| `/delhome <name>` | Deletes a named home |
| `/forcedelhome <player>` | Admin: lists a player's homes with clickable delete buttons |

## Permissions

| Node | Default | Description |
|------|---------|-------------|
| `telehop.homes` | `true` | Use `/home` (open GUI, teleport) |
| `telehop.sethome` | `true` | Use `/sethome` |
| `telehop.delhome` | `true` | Use `/delhome` |
| `telehop.homes.1` | `true` | Access 1 home |
| `telehop.homes.2` | - | Access 2 homes |
| `telehop.homes.3` | - | Access 3 homes |
| `telehop.homes.4` | - | Access 4 homes |
| `telehop.homes.5` | - | Access 5 homes |
| `telehop.homes.6` | - | Access 6 homes |
| `telehop.homes.7` | - | Access 7 homes |
| `telehop.homes.8` | - | Access 8 homes |
| `telehop.homes.9` | - | Access 9 homes |
| `telehop.homes.10` | - | Access 10 homes |
| `telehop.homes.<number>` | - | Grant any positive whole-number allowance. |
| `telehop.homes.unlimited` | - | Allow unlimited homes, subject to the configured creation cap. |
| `telehop.admin.homes.delete` | Granted by `telehop.admin` | Use `/forcedelhome` |

The highest matching `telehop.homes.<N>` permission determines how many homes a player can create. Use LuckPerms to assign higher counts to ranks.

## Configuration

The active `config/<profile>/home.yml` accepts the following settings.

```yaml
homes:
  creation-cap: 0  # Zero uses permission allowances. A positive value caps every rank.
  confirm-set: true
  gui-title: "<gradient:red:gold>Your Homes</gradient>"
  gui-rows: 5

  # Bed materials per slot state
  bed-set: "LIME_BED"
  bed-empty: "RED_BED"
  bed-locked: "LIGHT_BLUE_BED"

  # Prevent setting homes on these servers
  blocked-servers:
    - "lobby"

  # Show x/y/z coordinates in the home tooltip
  show-location: true

  # Dimension display names (MiniMessage format)
  world-colors:
    overworld: "<green>Overworld</green>"
    nether: "<gradient:red:gold>Nether</gradient>"
    the-end: "<gradient:dark_purple:blue>The End</gradient>"

  # Per-server display names (MiniMessage format)
  server-colors:
    lobby: "<gray>Lobby"
    usa: "<red>USA"
    eu: "<blue>EU"
```

## Cross-Server

When a player teleports to a home on a different server, TeleHop sends a `TRANSFER_PLAYER` packet with `postAction=HOME` through Velocity. The player is transferred to the target server and teleported to the home coordinates on arrival.

## Database

Homes are stored in the `homes` table:

```sql
CREATE TABLE IF NOT EXISTS homes (
  uuid    VARCHAR(36)  NOT NULL,
  name    VARCHAR(32)  NOT NULL,
  server  VARCHAR(64)  NOT NULL,
  world   VARCHAR(64)  NOT NULL,
  x       DOUBLE       NOT NULL,
  y       DOUBLE       NOT NULL,
  z       DOUBLE       NOT NULL,
  yaw     FLOAT        NOT NULL,
  pitch   FLOAT        NOT NULL,
  PRIMARY KEY (uuid, name)
);
```

### Migration from a slot-based installation

The `homes` table is migrated automatically on first startup:

1. A `name` column is added
2. Existing slot-based homes are renamed to "Home 1", "Home 2", etc.
3. The primary key is changed from `(uuid, slot)` to `(uuid, name)`
4. The `slot` column is dropped

Back up the database and verify an existing owner’s migrated locations. [Legacy upgrade checks](../LEGACY.md#from-1x)
