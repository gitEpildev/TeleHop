# Random teleportation

The active deployment profile's `rtp.yml` defines regions, menu appearance, dimension IDs, destination worlds, the shared cooldown and the warmup. The normal `/rtp` command opens the selection menu. With a single eligible region it opens the dimension selector directly. With no regions, fresh profiles show the dimension selector. Existing profiles without `rtp.gui.select-dimension-without-region` travel directly to their default dimension. Each backend generates safe coordinates using its own world and radius limits.

## Region picker layout

The picker centres each player's available regions in the order they appear in `rtp.regions`. In a three-row chest, two regions occupy columns 4 and 6 of the middle row. Three occupy columns 3, 5 and 7, while four occupy columns 2, 4, 6 and 8. Seven regions sit together in columns 2 through 8. An even-sized compact group leaves the middle slot empty so its outer margins match.

The default `rtp.gui.region-menu.spaced-up-to: 4` gives small groups an empty slot between each pair. Set it to `0` for compact rows throughout or `5` to space a row of five. More than nine choices share evenly filled rows. More than 54 choices use pages with a separate navigation row. Reload the configuration on the backend and reopen `/rtp` after an edit.

## Network locations and colours

Fresh MULTI profiles include two editable routes in `regions.yml`, `eu` and `usa`. Match their backend names to the registrations in Velocity. Fresh installs set `rtp.gui.region-menu.use-network-locations: auto`. An upgrade from a profile without this setting stores `false`, preserving the previous dimension picker or direct trip. With `auto` and an empty `rtp.regions` map, multi-proxy mode builds the picker from enabled routes in file order. `rtp.gui.region-menu.location-count` defaults to `2`. To show four locations, configure four routes and set the count to `4`. Set it to `0` for all enabled routes. This setting controls the menu. Run each physical Velocity proxy separately with its own proxy ID.

Set `enabled: false` on a topology entry to disable its regional routing. To disable only an entry in a separately configured `rtp.regions` catalogue, use its own `enabled: false`. An explicit RTP catalogue takes precedence and retains its own size and order. With one eligible region, the player goes straight to its dimension picker. With none, the existing dimension-only configuration applies.

SINGLE uses explicit RTP regions or local dimensions by default. To use topology routes on a single proxy, define `regions` in its backend `general.yml` and set `use-network-locations: true` under `rtp.gui.region-menu`. Set this switch to `false` to turn automatic region selection off. CUSTOM follows its multi-proxy setting unless overridden.

For example, these fields in the active `rtp.yml` change the first screen. The next screen still uses `rtp.dimensions`, `rtp.gui.dimension-defaults` and your own `rtp.gui.dimension-items.<id>` entries.

```yaml
rtp:
  gui:
    region-menu:
      title: "<#FF9900>Select Region</#FF9900>"
      location-count: 4
      location-items:
        eu: {material: BLUE_CONCRETE, name: "<gradient:#639DFF:#B8DCFF>Europe</gradient>"}
        usa: {material: RED_CONCRETE, name: "<gradient:#F64E54:#FFAD75>USA</gradient>"}
```

Additional topology IDs inherit `default-item`. Its `<region>` placeholder uses the region ID. Add a matching `location-items.<id>` to set a custom block, MiniMessage name and lore. For an explicit RTP catalogue, edit `rtp.regions.<id>.gui` instead. Run `/telehop reload config` on each backend you edited, then reopen the menu.

## Configure a direct command

In this example the administrator owns a region called `islands`, a backend called `coast` and a dimension called `caves`. Add the destination on participating backends. Use the registered backend name from Velocity.

```yaml
# Active profile general.yml
servers: {islands: coast}
```

```yaml
# Active profile rtp.yml
rtp:
  max-radius: 4000
  default-region: islands
  default-dimension: caves
  regions:
    islands: {radius: 1000, gui: {material: OAK_BOAT, name: Islands}}
  dimensions: {caves: island_caves}
```

Enable `commands.additional-commands.enabled` in the root `config.yml`. Add this definition to `commands/rtp.yml` on both the source and destination.

```yaml
rtp:
  additional-commands:
    enabled: true
    commands:
      island-trip:
        enabled: true
        name: islandhop
        aliases: [ishop]
        destination: {region: islands, dimension: caves}
        gui: {enabled: false}
        settings:
          inherit-defaults: true
          overrides: {delay-seconds: 5, cancel-on-move: true, max-radius: 600}
        permissions:
          require-command-permission: true
          require-region-permission: true
          require-dimension-permission: true
```

Restart the backend. A player with `telehop.rtp`, `telehop.command.island-trip`, `telehop.rtp.region.islands` and `telehop.rtp.dimension.caves` can now use `/islandhop` or `/ishop`. The destination must load the `island_caves` world. With `gui.enabled: true` the player selects from permitted choices consistent with the command’s destination. Configured dimensions may use arbitrary IDs.

## Routing and limits

- Select a region or an explicit registered server. Optionally add a configured dimension or world. Combining region with server, or dimension with world, is ambiguous and rejected.
- A region uses its explicit server mapping. A matching topology region without a direct mapping uses its first configured backend. An RTP region without a network mapping is local. An explicitly selected server must appear in this backend's configuration.
- With an empty `dimensions` map, TeleHop lists the backend's loaded worlds, including Multiverse worlds. Reload after adding a world. To keep the same IDs across backends with different world names, supply an explicit map. Use `rtp.gui.dimension-items.<id>` to set a material, display name and lore. Large catalogues use multiple pages. Unknown materials and blocks that cannot appear as inventory items use a grass block icon.
- A direct dimension-only or world-only command uses the current backend. A command with no world or dimension inherits `rtp.default-dimension`. A region can override the world for that dimension. Ordinary arrivals with missing selectors use `rtp.default-region` and `rtp.default-dimension`. When either is absent, the first entry in the corresponding map is the default. The first loaded world is the default for an automatically discovered catalogue.
- A missing override inherits the active profile's cooldown, delay, movement cancellation or region radius. `max-radius` in a command can override the region radius up to the backend's profile-wide maximum. All variants use the same local player cooldown and warmup guard. Bypass permissions retain their existing meaning.
- The destination resolves its own command definition, checks current permissions and verifies the loaded world before searching. Configure the same identifiers on every participating backend. A failed placement is reported as a failure. Cross-server variants require V4 on both backends and the proxy.
- On an existing registration, use `/telehop reload commands` to apply changed selectors, permission requirements and overrides. Restart to add or remove a registered command or alias. The previous rules remain active after an invalid reload.

## Dimension icons

Overworld uses a grass block with a dark to light green gradient. Nether uses netherrack with a fire-red to orange gradient. The End uses End stone with a purple to dark blue gradient. TeleHop recognises the three vanilla world keys during discovery and the standard IDs `overworld`, `nether` and `end` in explicit mappings. Custom world IDs keep their own names.

Set the default block and MiniMessage gradient for each choice under `rtp.gui.dimension-defaults` in the active profile. The `<dimension>` placeholder takes its label from the active language file under `rtp-dimension-overworld`, `rtp-dimension-nether` and `rtp-dimension-end`. A `name` or `material` in `rtp.gui.dimension-items.<id>` takes precedence for that field. If an older profile sets a single-colour name, remove just its `name` entry to inherit the gradient. Run `/telehop reload config` on that backend and reopen `/rtp`.
