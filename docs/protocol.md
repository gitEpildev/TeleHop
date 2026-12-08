# Plugin Messaging Protocol

TeleHop sends packets between a backend and its connected Velocity proxy over a Minecraft plugin channel. When players connect through different proxies, Velocity relays cross-proxy messages through Redis. [Multi-proxy routing](multi-proxy.md) · [Redis configuration](redis.md)

## Channel

```
telehop:network
```

Each networked backend registers the channel for incoming and outgoing messages. Velocity receives messages from its registered backend connections.

## Wire Format

Every message is a **JSON-encoded `NetworkPacket`**, serialised to UTF-8 bytes via Gson.

```
[UTF-8 JSON bytes] → PacketCodec.encode() / PacketCodec.decode()
```

### NetworkPacket Structure

| Field | Type | Description |
|-------|------|-------------|
| `requestId` | `UUID` | Unique identifier for this packet; used for request/response correlation and deduplication |
| `type` | `PacketType` | The operation this packet represents (see table below) |
| `originServer` | `String` | Server name that created this packet |
| `targetServer` | `String` | Intended destination server (or `"velocity"` for proxy-handled packets) |
| `timestamp` | `long` | Epoch milliseconds when the packet was created |
| `response` | `boolean` | `true` if this packet is a response to a previous request |
| `success` | `boolean` | For responses - whether the operation succeeded |
| `errorMessage` | `String` | For failed responses - human-readable error description |
| `payload` | `Map<String, String>` | Arbitrary key-value data specific to each packet type |

## Request / Response Flow

```
Paper Server A                    Velocity Proxy                    Paper Server B
     │                                │                                  │
     │──── request (type=X) ─────────▶│                                  │
     │                                │──── routed request ─────────────▶│
     │                                │                                  │
     │                                │◀──── response (type=RESPONSE) ───│
     │◀──── response ─────────────────│                                  │
```

- Requests targeting another Paper server are routed through Velocity.
- Requests targeting `"velocity"` are handled directly by the proxy.
- The `RequestTracker` on each side tracks pending futures by `requestId` with a configurable timeout (default 10 seconds).
- Duplicate requests within the deduplication window (default 30 seconds) are silently dropped.

## Packet Types

### Core Infrastructure

| Type | Direction | Payload Keys | Description |
|------|-----------|-------------|-------------|
| `PING` | Either peer | `capability`, `uuid` for spawn negotiation | Checks whether the receiving peer supports player-bound spawn transfers |
| `RESPONSE` | Return | - | Generic response to a prior request |
| `ERROR` | Return | - | Error response |

### Player Tracking

| Type | Direction | Payload Keys | Description |
|------|-----------|-------------|-------------|
| `PLAYER_SERVER_UPDATE` | Paper → Velocity | `uuid`, `server` | Notifies the proxy that a player is on a specific server |
| `PLAYER_LIST_REQUEST` | Paper → Velocity | - | Requests a list of all online players |
| `PLAYER_LIST_RESPONSE` | Velocity → Paper | `names` (CSV) | Comma-separated list of all online player names |
| `SERVER_PING_UPDATE` | Velocity → Paper | `rtts` (CSV of `server=rttMs`), `measuredAt` (epoch ms) | Broadcast of proxy-to-backend round-trip times, measured every 10 seconds. Used by the RTP region GUI to estimate destination ping |

### Server Transfer

| Type | Direction | Payload Keys | Description |
|------|-----------|-------------|-------------|
| `TRANSFER_PLAYER` | Paper → Velocity | `uuid`, `targetServer`, `postAction`, plus action-specific keys | Transfers a player to another server, optionally queuing a post-transfer action |
| `NAMED_SPAWN_TRANSFER` | Paper → Velocity | `uuid`, `targetServer`, `spawn`, `revision`, `explicit`, `hub`, `errorText` | Requests a spawn transfer through the traveller's proxy |
| `NAMED_SPAWN_ARRIVAL` | Velocity → Paper | Same as `NAMED_SPAWN_TRANSFER` | Requests placement on the traveller's destination connection |

#### Post-Transfer Actions (via `postAction` key)

When `TRANSFER_PLAYER` includes a `postAction`, Velocity queues a `PendingAction` and executes it once the player connects to the target server:

| postAction | Additional Payload | Effect on Arrival |
|------------|-------------------|-------------------|
| `SPAWN` | - | Teleports to server spawn |
| `WARP` | `warp` | Teleports to the named warp |
| `RTP` | `region`, `dimension` | Executes random teleport |
| `TELEPORT_TO_PLAYER` | `actorUuid`, `targetUuid` | Teleports actor to target player |
| `PWARP` | `pwarpOwner`, `pwarpName` | Teleports to a player warp |
| `HOME` | `homeName`, `homeUuid` | Teleports to a named home |
| `BACK` | `world`, `x`, `y`, `z`, `yaw`, `pitch` | Teleports to stored back location |
| `LASTLOC` | `world`, `x`, `y`, `z`, `yaw`, `pitch` | Teleports to last logout location |

### TPA (Teleport Ask)

| Type | Direction | Payload Keys | Description |
|------|-----------|-------------|-------------|
| `TPA_CREATE` | Paper → Velocity → Paper | `senderUuid`, `targetUuid`, `senderName`, `type` (`TPA`/`TPA_HERE`), `sentAt` | Creates a TPA request on the target's server |
| `TPA_ACCEPT` | Paper → Velocity | `senderUuid`, `targetUuid`, `type` | Accepts a pending TPA request; Velocity handles cross-server transfer |
| `TPA_DENY` | Paper → Velocity → Paper | `senderUuid` | Denies a request; routed back to sender's server |
| `TPA_CANCEL` | Paper → Velocity → Paper | `targetUuid` | Cancels a request; routed to target's server |
| `TPA_TIMEOUT` | Internal | `senderUuid`, `targetUuid` | Marks a request as expired (handled by scheduled task) |
| `TPA_TOGGLE_DENY` | Paper → Velocity → Paper | `senderUuid`, `senderTargetName` | Sent when target has TPA disabled; routed back to sender to display denial message |

### Warps

| Type | Direction | Payload Keys | Description |
|------|-----------|-------------|-------------|
| `WARP_TELEPORT` | Velocity → Paper | `uuid`, `warp` | Teleports a player to a warp on the local server |
| `WARP_CREATE` | Paper → Velocity | `name`, `server`, `world`, `x`, `y`, `z`, `yaw`, `pitch` | Creates/updates a warp |
| `WARP_DELETE` | Paper → Velocity | `name` | Deletes a warp |
| `WARP_LIST` | Paper → Velocity | - | Requests the full warp list |

### Player Warps

| Type | Direction | Payload Keys | Description |
|------|-----------|-------------|-------------|
| `PWARP_TELEPORT` | Velocity → Paper | `uuid`, `pwarpOwner`, `pwarpName` | Teleports a player to a player-owned warp |

### Teleportation

| Type | Direction | Payload Keys | Description |
|------|-----------|-------------|-------------|
| `SPAWN_REQUEST` | Velocity → Paper | `uuid` | Teleports a player to spawn on the local server |
| `RTP_REQUEST` | Velocity → Paper | `uuid`, optional `region` and `dimension` | Executes RTP on the local server. Omitted selectors inherit its active profile’s defaults. |
| `TELEPORT_TO_PLAYER` | Velocity → Paper | `actorUuid`, `targetUuid` | Teleports one player to another on the same server |
| `EXECUTE_POST_JOIN_TELEPORT` | Velocity → Paper | `uuid`, `world`, `x`, `y`, `z`, `yaw`, `pitch` | Teleports a player to exact coordinates after server transfer |
| `ADMIN_TP_REQUEST` | Paper → Velocity | `mode` (`SELF_TO_TARGET`, `TARGET_TO_SENDER`, `PLAYER_TO_PLAYER`), player identifiers | Admin teleport routing |

### Homes

| Type | Direction | Payload Keys | Description |
|------|-----------|-------------|-------------|
| `HOME_TELEPORT` | Velocity → Paper | `uuid`, `homeName`, `homeUuid` | Teleports player to their named home after cross-server transfer |

### Back

| Type | Direction | Payload Keys | Description |
|------|-----------|-------------|-------------|
| `BACK_TELEPORT` | Velocity → Paper | `uuid`, `world`, `x`, `y`, `z`, `yaw`, `pitch` | Teleports player to their back location after cross-server transfer |

## Routing Logic (Velocity Side)

Velocity's `VelocityPacketHandler` routes packets using:

1. **By target name** (`targetName` key): looks up the player on the proxy, resolves their current server.
2. **By target UUID** (`targetUuid`/`senderUuid` key): resolves the server via `PlayerTracker` (database-backed cache).
3. **Direct server name** (`targetServer` field): sends directly to the named server.

### Retry Mechanism

For post-transfer packets that fail to deliver (target server not yet registered as connected), the handler retries up to **8 times** with a **500ms delay** between attempts. This accounts for the brief window between Velocity connection and Paper channel registration.

## Deduplication

The `RequestTracker` on each endpoint maintains a seen-request map keyed by `requestId`. Requests received within the deduplication window (configurable, default 30 seconds) are silently dropped to prevent double-processing during retries or network hiccups.

## Constants

Defined in `com.telehop.common.NetworkConstants`:

| Constant | Value | Description |
|----------|-------|-------------|
| `CHANNEL_ID` | `telehop:network` | Plugin messaging channel identifier |
| `DEFAULT_REQUEST_TIMEOUT_MS` | `10,000` | Default timeout for request/response futures |

## Backward Compatibility

The packet envelope has no version field. New operations that depend on both ends supporting the same behaviour must negotiate their capability before use. A legacy endpoint can fail to acknowledge a newer operation. Existing regional spawn continues to use the original packet types during a rolling upgrade. [Mixed-version behaviour](multi-proxy.md)

## Named spawn transfer in 3.0.0

1. Paper sends `PING` with `capability=named-spawns-v2` and the traveller's `uuid` through that player's own connection. Velocity verifies the backend name, the packet target and the player on the inbound connection. It returns the capability on that same connection. Each request accepts a reply only when its ID, reversed endpoints and live connection all match.
2. Paper sends `NAMED_SPAWN_TRANSFER`. The `spawn` and `revision` identify the named destination. An empty pair selects the destination's saved default. The `explicit` flag identifies a player-supplied name, `hub` selects the hub permission and `errorText` supplies the translated failure message. Velocity acknowledges whether the requested backend is registered, then connects the player.
3. After the player joins, Velocity probes the destination on the new backend connection. This works when the traveller is the first player on that backend. A matching capability enables `NAMED_SPAWN_ARRIVAL`. Paper checks the local backend and the inbound player's UUID, then acknowledges receipt on the same connection. For named spawns it checks the current directory revision, permission and loaded world before placing the player.
4. A missing capability, an expired request or a changed connection stops the transaction. A failure after the server switch can leave the player at the destination's ordinary join location. The plugin reports placement failures to the player. Redis is unnecessary for this exchange because every leg travels through the proxy the player joined.

Bare regional spawn retains the 2.x `TRANSFER_PLAYER` and `SPAWN_REQUEST` packet types. Regional RTP, warps and home GUI transfers also travel through the command player's connection. Velocity delivers their post-transfer actions through the player's destination connection. Existing Redis routing remains available for network-wide actions involving players on different proxies.

## V4 configurable travel commands

The source resolves the configured variant, tests its permissions and probes Velocity with `capability=command-variants-v1` and the player's `uuid`. The old named-spawn capability remains separate so a rolling upgrade cannot confuse the two operations.

| Message | Direction | Required data and handling |
| --- | --- | --- |
| `VARIANT_TRANSFER` | Backend to Velocity | `uuid`, `targetServer`, `kind` and the configured `variant` ID. The proxy verifies the live player connection, source and registered destination. |
| `PING` | Velocity to destination | Verify the destination understands command variants on the new backend connection. |
| `VARIANT_ARRIVAL` | Velocity to backend | `uuid`, `kind` and `variant`. The backend resolves its own configuration and checks destination permissions, world and placement. It acknowledges the outcome after placement completes. |

The proxy can report a failed arrival after the player has already changed backend. Missing variants, unavailable worlds or permissions and stale connections result in a failed placement. The proxy never transmits executable commands or a permission grant. Install matching definitions on the participating backends.

The decoder bounds envelopes at 32,766 UTF-8 bytes and 64 payload keys. Requests have a limited lifetime and replay cache. Pending responses must reverse the request's endpoints. Player-bound transfers also match the live connection. Redis-forwarded operations use the same payload validation and replay window. A directly authenticated backend disables the proxy channel. When deploying a proxy, restrict backend connections to the proxy hosts. [Velocity network security](https://docs.papermc.io/velocity/security/)

## Void rescue in 4.2.0

| Packet | Direction | Action |
|---|---|---|
| `VOID_RESCUE_TRANSFER` | Source backend to the player's proxy | Carries `uuid`, `targetServer`, `fallId`, `startedAt` (Unix milliseconds) and optional localised `errorText`. The proxy acknowledges acceptance on the source connection before attempting the switch. |
| `VOID_RESCUE_CANCEL` | Source backend to the same proxy | Invalidates the matching fall when the source observes landing, a world change or death. An ordinary server switch also triggers a backend quit and must allow the expected arrival. |
| `VOID_RESCUE_ARRIVAL` | Proxy to the player's new backend connection | Carries the transfer fields. The configured hub resolves its own saved spawn, places the live player and returns the placement result. |

The receiving connection must belong to the travelling player. The proxy checks the destination connection again before delivery. The request expires five seconds after the source started the rescue. Keep participating hosts' clocks synchronised. Each proxy handles its own connected players and needs the global hub registered. Rescue packets do not use Redis. Upgrade all participating instances before enabling this feature.

When a backend with proxy messaging enabled loads an eligible player below the world's minimum height at join, it allows one rescue window for incoming placement. The backend honours existing void damage cancellation and protects the player from void damage during this interval. A safe position, world change, death or quit clears the wait. If the player remains below the world, the usual rescue can start at expiry. The backend binds the fall to the current Bukkit player session and ignores damage from the departing entity after quit. This uses local session state and the existing packet format.
