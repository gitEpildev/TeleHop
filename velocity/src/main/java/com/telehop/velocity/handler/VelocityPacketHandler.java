package com.telehop.velocity.handler;

import com.telehop.common.model.NetworkPacket;
import com.telehop.common.model.PacketType;
import com.telehop.velocity.messaging.RedisCrossProxyBridge;
import com.telehop.velocity.messaging.VelocityMessagingManager;
import com.telehop.velocity.model.PendingAction;
import com.telehop.velocity.service.VelocityServiceRegistry;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import org.slf4j.Logger;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

/**
 * Handles every inbound cross-server packet on the Velocity proxy.
 *
 * <p>When multi-proxy is enabled, methods fall back to forwarding packets
 * via the Redis bridge when the target player is not on this proxy.
 * A {@code _forwarded} flag prevents infinite ping-pong between proxies.</p>
 */
public final class VelocityPacketHandler implements VelocityMessagingManager.PacketHandler {
    private static final String FORWARDED_KEY = "_forwarded";

    private final java.util.concurrent.ConcurrentMap<UUID, String> voidFalls = new java.util.concurrent.ConcurrentHashMap<>();
    private final Object pluginInstance;
    private final ProxyServer proxy;
    private final Logger logger;
    private final VelocityServiceRegistry services;

    public VelocityPacketHandler(Object pluginInstance, ProxyServer proxy, Logger logger,
                                 VelocityServiceRegistry services) {
        this.pluginInstance = pluginInstance;
        this.proxy = proxy;
        this.logger = logger;
        this.services = services;
    }

    @Override
    public void handle(NetworkPacket packet, ServerConnection carrier) {
        if (packet.getType() == PacketType.VOID_RESCUE_CANCEL) {
            voidFalls.remove(carrier.getPlayer().getUniqueId(), packet.get("fallId"));
        } else if (packet.getType() == PacketType.VOID_RESCUE_TRANSFER) {
            rescueTransfer(packet, carrier);
        } else if (packet.getType() == PacketType.NAMED_SPAWN_TRANSFER || packet.getType() == PacketType.VARIANT_TRANSFER) {
            boundTransfer(packet, carrier);
        } else {
            handle(packet);
        }
    }

    /** Redis can relay network-wide actions. Session-bound spawn requests arrive on plugin messaging. */
    public void handle(NetworkPacket packet) {
        switch (packet.getType()) {
            case PLAYER_SERVER_UPDATE -> {
                UUID uuid = UUID.fromString(packet.get("uuid"));
                String server = packet.get("server");
                proxy.getPlayer(uuid).ifPresent(player -> services.playerTracker().update(player, server));
            }
            case TRANSFER_PLAYER      -> routeTransfer(packet);
            case TPA_CREATE            -> routeToTarget(packet, packet.get("targetUuid"));
            case TPA_DENY              -> routeToTarget(packet, packet.get("senderUuid"));
            case TPA_TOGGLE_DENY       -> routeToTarget(packet, packet.get("senderUuid"));
            case TPA_CANCEL            -> {
                String targetUuid = packet.get("targetUuid");
                if (targetUuid != null) routeToTarget(packet, targetUuid);
            }
            case PLAYER_LIST_REQUEST   -> handlePlayerListRequest(packet);
            case TPA_ACCEPT            -> handleTpaAccept(packet);
            case ADMIN_TP_REQUEST      -> handleAdminTeleport(packet);
            case ADMIN_TP_TO_COORDS    -> handleAdminTpToCoords(packet);
            case CROSS_PROXY_PLAYER_LIST -> handleCrossProxyPlayerListRequest(packet);
            default -> {}
        }
    }

    /** Called by the plugin on {@code ServerPostConnectEvent} to fire queued post-transfer actions. */
    public void executePendingAction(Player player, ServerConnection joined) {
        String currentServer = joined.getServerInfo().getName();
        PendingAction action = services.pendingActionManager().get(player.getUniqueId());
        if (action == null) return;
        if (!action.targetServer().equalsIgnoreCase(currentServer)) {
            logger.info("Pending action wait for {}: action={}, target={}, current={}",
                    player.getUniqueId(), action.action(), action.targetServer(), currentServer);
            return;
        }
        if (!services.pendingActionManager().remove(action)) return;
        logger.info("Executing pending action for {}: action={}, server={}",
                player.getUniqueId(), action.action(), currentServer);

        switch (action.action()) {
            case "SPAWN" -> sendWithRetry(joined,
                    NetworkPacket.request(PacketType.SPAWN_REQUEST, "velocity", currentServer)
                            .put("uuid", player.getUniqueId().toString()));
            case "WARP" -> sendWithRetry(joined,
                    NetworkPacket.request(PacketType.WARP_TELEPORT, "velocity", currentServer)
                            .put("uuid", player.getUniqueId().toString())
                            .put("warp", action.payload().get("warp")));
            case "RTP", "RTP_OVERWORLD", "RTP_NETHER", "RTP_END" -> {
                String dimension = action.payload().get("dimension");
                if (action.action().startsWith("RTP_")) {
                    String suffix = action.action().substring("RTP_".length()).toLowerCase(java.util.Locale.ROOT);
                    if (!suffix.isBlank()) dimension = suffix;
                }
                NetworkPacket request = NetworkPacket.request(PacketType.RTP_REQUEST, "velocity", currentServer)
                        .put("uuid", player.getUniqueId().toString());
                if (action.payload().containsKey("region")) request.put("region", action.payload().get("region"));
                if (dimension != null) request.put("dimension", dimension);
                sendWithRetry(joined, request);
            }
            case "TELEPORT_TO_PLAYER" -> sendWithRetry(joined,
                    NetworkPacket.request(PacketType.TELEPORT_TO_PLAYER, "velocity", currentServer)
                            .put("actorUuid", action.payload().get("actorUuid"))
                            .put("targetUuid", action.payload().get("targetUuid")));
            case "PWARP" -> sendWithRetry(joined,
                    NetworkPacket.request(PacketType.PWARP_TELEPORT, "velocity", currentServer)
                            .put("uuid", player.getUniqueId().toString())
                            .put("pwarpOwner", action.payload().get("pwarpOwner"))
                            .put("pwarpName", action.payload().get("pwarpName")));
            case "HOME" -> sendWithRetry(joined,
                    NetworkPacket.request(PacketType.HOME_TELEPORT, "velocity", currentServer)
                            .put("uuid", player.getUniqueId().toString())
                            .put("homeName", action.payload().get("homeName"))
                            .put("staffVisit", action.payload().getOrDefault("staffVisit", "false"))
                            .put("homeUuid", action.payload().get("homeUuid")));
            case "LASTLOC" -> sendWithRetry(joined,
                    NetworkPacket.request(PacketType.EXECUTE_POST_JOIN_TELEPORT, "velocity", currentServer)
                            .put("uuid", player.getUniqueId().toString())
                            .put("world", action.payload().get("world"))
                            .put("x", action.payload().get("x"))
                            .put("y", action.payload().get("y"))
                            .put("z", action.payload().get("z"))
                            .put("yaw", action.payload().get("yaw"))
                            .put("pitch", action.payload().get("pitch")));
            case "BACK" -> sendWithRetry(joined,
                    NetworkPacket.request(PacketType.BACK_TELEPORT, "velocity", currentServer)
                            .put("uuid", player.getUniqueId().toString())
                            .put("world", action.payload().get("world"))
                            .put("x", action.payload().get("x"))
                            .put("y", action.payload().get("y"))
                            .put("z", action.payload().get("z"))
                            .put("yaw", action.payload().get("yaw"))
                            .put("pitch", action.payload().get("pitch")));
            default -> {}
        }
    }

    // ── private helpers ─────────────────────────────────────────────

    private boolean isForwarded(NetworkPacket packet) {
        return "true".equals(packet.getOrDefault(FORWARDED_KEY, ""));
    }

    private void forwardOnce(NetworkPacket packet) {
        if (!hasBridge() || isForwarded(packet)) return;
        packet.put(FORWARDED_KEY, "true");
        bridge().forwardPacket(packet);
    }

    private void routeToTarget(NetworkPacket packet, String targetUuidString) {
        String targetName = packet.getOrDefault("targetName", "");
        if (!targetName.isBlank()) {
            Optional<Player> byName = proxy.getPlayer(targetName);
            if (byName.isPresent()) {
                Player player = byName.get();
                String server = player.getCurrentServer().map(s -> s.getServerInfo().getName()).orElse(null);
                if (server != null) {
                    packet.put("targetUuid", player.getUniqueId().toString());
                    packet.setTargetServer(server);
                    services.messaging().sendToServer(server, packet);
                    return;
                }
            }
            // Try resolving by name via Redis for cross-proxy
            if (targetUuidString == null && hasBridge()) {
                Optional<UUID> resolved = services.playerTracker().resolveUuidByName(targetName);
                if (resolved.isPresent()) {
                    targetUuidString = resolved.get().toString();
                    packet.put("targetUuid", targetUuidString);
                }
            }
        }
        if (targetUuidString == null) {
            notifySender(packet, "Player not found.");
            return;
        }
        UUID targetUuid = UUID.fromString(targetUuidString);

        if (services.playerTracker().isLocal(targetUuid)) {
            services.playerTracker().resolveServer(targetUuid).thenAccept(server -> server.ifPresent(s -> {
                packet.setTargetServer(s);
                services.messaging().sendToServer(s, packet);
            }));
        } else {
            forwardOnce(packet);
        }
    }

    private void handlePlayerListRequest(NetworkPacket packet) {
        String originServer = packet.getOriginServer();
        if (originServer == null || originServer.isBlank()) return;

        String localNames = proxy.getAllPlayers().stream()
                .map(Player::getUsername)
                .sorted(String.CASE_INSENSITIVE_ORDER)
                .reduce((a, b) -> a + "," + b)
                .orElse("");

        if (hasBridge() && services.settings().globalPlayerList()) {
            bridge().requestRemotePlayerList(services.settings().crossProxyTimeoutMs())
                    .thenAccept(remoteNames -> {
                        String combined = mergeNameLists(localNames, remoteNames);
                        NetworkPacket response = NetworkPacket.request(
                                PacketType.PLAYER_LIST_RESPONSE, "velocity", originServer)
                                .put("names", combined);
                        services.messaging().sendToServer(originServer, response);
                    });
        } else {
            NetworkPacket response = NetworkPacket.request(
                    PacketType.PLAYER_LIST_RESPONSE, "velocity", originServer)
                    .put("names", localNames);
            services.messaging().sendToServer(originServer, response);
        }
    }

    private void handleCrossProxyPlayerListRequest(NetworkPacket packet) {
        String correlationId = packet.get("correlationId");
        if (correlationId == null || !hasBridge()) return;

        String names = proxy.getAllPlayers().stream()
                .map(Player::getUsername)
                .sorted(String.CASE_INSENSITIVE_ORDER)
                .reduce((a, b) -> a + "," + b)
                .orElse("");
        bridge().sendPlayerListResponse(correlationId, names);
    }

    private void rescueTransfer(NetworkPacket packet, ServerConnection origin) {
        var player = origin.getPlayer();
        var id = player.getUniqueId();
        var fall = packet.get("fallId");
        long started = Long.parseLong(packet.get("startedAt"));
        var target = proxy.getServer(packet.get("targetServer")).orElse(null);
        boolean accepted = target != null && com.telehop.common.NetworkConstants.activeVoidRescue(started, System.currentTimeMillis());
        if (!services.messaging().send(origin, NetworkPacket.response(packet, accepted, null)) || !accepted) return;
        voidFalls.put(id, fall);
        proxy.getScheduler().buildTask(pluginInstance, () -> voidFalls.remove(id, fall))
                .delay(Duration.ofMillis(com.telehop.common.NetworkConstants.VOID_RESCUE_WINDOW_MS)).schedule();
        var error = Component.text(packet.getOrDefault("errorText", ""), NamedTextColor.RED);
        player.createConnectionRequest(target).connect().whenComplete((result, failure) -> {
            if (failure != null || !result.isSuccessful()) {
                if (voidFalls.remove(id, fall) && player.getCurrentServer().orElse(null) == origin) player.sendMessage(error);
                return;
            }
            var joined = player.getCurrentServer().orElse(null);
            proxy.getScheduler().buildTask(pluginInstance, () -> {
                if (!voidFalls.remove(id, fall) || joined == null || !joined.getServerInfo().getName().equalsIgnoreCase(target.getServerInfo().getName())
                        || player.getCurrentServer().orElse(null) != joined
                        || !com.telehop.common.NetworkConstants.activeVoidRescue(started, System.currentTimeMillis())) return;
                var arrival = NetworkPacket.request(PacketType.VOID_RESCUE_ARRIVAL, "velocity", target.getServerInfo().getName());
                packet.getPayload().forEach(arrival::put);
                services.messaging().request(joined, arrival).whenComplete((reply, problem) -> {
                    if ((problem != null || !reply.isSuccess()) && player.getCurrentServer().orElse(null) == joined) player.sendMessage(error);
                });
            }).delay(Duration.ofMillis(250)).schedule();
        });
    }

    private void boundTransfer(NetworkPacket packet, ServerConnection origin) {
        boolean variant = packet.getType() == PacketType.VARIANT_TRANSFER;
        Player player = origin.getPlayer();
        var destination = proxy.getServer(packet.getOrDefault("targetServer", "")).orElse(null);
        boolean acknowledged = services.messaging().send(origin, NetworkPacket.response(packet, destination != null, null));
        if (!acknowledged || destination == null) return;
        services.pendingActionManager().remove(player.getUniqueId());
        var error = Component.text(packet.getOrDefault("errorText", ""), NamedTextColor.RED);
        player.createConnectionRequest(destination).connect().whenComplete((connection, failure) -> {
            if (failure != null || !connection.isSuccessful()) {
                if (player.isActive() && player.getCurrentServer().orElse(null) == origin) player.sendMessage(error);
                return;
            }
            // The backend installs the player's plugin channel after the connection completes.
            var joined = player.getCurrentServer().orElse(null);
            proxy.getScheduler().buildTask(pluginInstance, () -> {
                if (joined == null || player.getCurrentServer().orElse(null) != joined
                        || !joined.getServerInfo().getName().equalsIgnoreCase(destination.getServerInfo().getName())) return;
                String server = destination.getServerInfo().getName();
                var probe = variant ? NetworkPacket.variantProbe("velocity", server, player.getUniqueId())
                        : NetworkPacket.spawnProbe("velocity", server, player.getUniqueId());
                services.messaging().request(joined, probe).thenCompose(reply -> {
                    boolean supported = variant ? reply.supportsVariants() : reply.supportsSpawns();
                    if (!reply.isSuccess() || !supported || player.getCurrentServer().orElse(null) != joined) {
                        return java.util.concurrent.CompletableFuture.failedFuture(new IllegalStateException("Destination changed"));
                    }
                    var arrival = NetworkPacket.request(variant ? PacketType.VARIANT_ARRIVAL : PacketType.NAMED_SPAWN_ARRIVAL,
                            "velocity", server);
                    packet.getPayload().forEach(arrival::put);
                    return services.messaging().request(joined, arrival);
                }).whenComplete((ack, failureToPlace) -> {
                    if ((failureToPlace != null || !ack.isSuccess()) && player.isActive()
                            && player.getCurrentServer().orElse(null) == joined) player.sendMessage(error);
                });
            }).delay(Duration.ofMillis(250)).schedule();
        });
    }

    private void routeTransfer(NetworkPacket packet) {
        UUID uuid = UUID.fromString(packet.get("uuid"));
        String targetServer = packet.get("targetServer");
        String postAction = packet.getOrDefault("postAction", "");

        Optional<Player> playerOpt = proxy.getPlayer(uuid);
        if (playerOpt.isEmpty()) {
            forwardOnce(packet);
            return;
        }
        Optional<RegisteredServer> destination = proxy.getServer(targetServer);
        if (destination.isEmpty()) return;
        Player player = playerOpt.get();

        if (postAction.isBlank()) {
            player.createConnectionRequest(destination.get()).fireAndForget();
            return;
        }
        PendingAction action = new PendingAction(uuid, targetServer, postAction);
        action.payload().putAll(packet.getPayload());
        connectForAction(player, destination.get(), action);
    }

    private void connectForAction(Player actor, RegisteredServer destination, PendingAction action) {
        if (proxy.getPlayer(actor.getUniqueId()).orElse(null) != actor) return;
        services.pendingActionManager().put(action);
        actor.createConnectionRequest(destination).connectWithIndication().whenComplete((connected, failure) -> {
            // A rejected trip must not place the player on a later manual visit.
            if (failure != null || !Boolean.TRUE.equals(connected)) services.pendingActionManager().remove(action);
        });
    }

    private void handleTpaAccept(NetworkPacket packet) {
        UUID senderUuid = UUID.fromString(packet.get("senderUuid"));
        UUID targetUuid = UUID.fromString(packet.get("targetUuid"));
        String type = packet.get("type");

        Optional<Player> senderOpt = proxy.getPlayer(senderUuid);
        Optional<Player> targetOpt = proxy.getPlayer(targetUuid);

        if (senderOpt.isPresent() && targetOpt.isPresent()) {
            Player sender = senderOpt.get();
            Player target = targetOpt.get();

            if ("TPA".equalsIgnoreCase(type)) {
                ensureTeleport(sender, target);
            } else {
                ensureTeleport(target, sender);
            }
            return;
        }

        // Cross-proxy: one player is local, the other is remote.
        // The local player (actor) needs to be transferred to the remote player's server.
        if (senderOpt.isPresent() || targetOpt.isPresent()) {
            Player localPlayer;
            UUID remoteUuid;
            if ("TPA".equalsIgnoreCase(type)) {
                // TPA = sender moves to target
                if (senderOpt.isPresent()) {
                    localPlayer = senderOpt.get();
                    remoteUuid = targetUuid;
                } else {
                    // Target is here but sender isn't -- forward so sender's proxy handles it
                    forwardOnce(packet);
                    return;
                }
            } else {
                // TPAHERE = target moves to sender
                if (targetOpt.isPresent()) {
                    localPlayer = targetOpt.get();
                    remoteUuid = senderUuid;
                } else {
                    forwardOnce(packet);
                    return;
                }
            }

            services.playerTracker().resolveServer(remoteUuid).thenAccept(serverOpt -> {
                if (serverOpt.isEmpty()) {
                    localPlayer.sendMessage(Component.text("Could not locate the other player's server.", NamedTextColor.RED));
                    return;
                }
                String remoteServer = serverOpt.get();
                Optional<RegisteredServer> dest = proxy.getServer(remoteServer);
                if (dest.isEmpty()) {
                    localPlayer.sendMessage(Component.text("Server '" + remoteServer + "' is not available.", NamedTextColor.RED));
                    return;
                }

                teleportToPlayer(localPlayer, remoteUuid, dest.get());
            });
            return;
        }

        // Neither player is on this proxy -- don't forward (prevents loop)
        logger.debug("TPA_ACCEPT: neither player is on this proxy, ignoring (sender={}, target={})",
                senderUuid, targetUuid);
    }

    private void handleAdminTpToCoords(NetworkPacket packet) {
        String targetName = packet.get("targetName");
        Optional<Player> targetOpt = proxy.getPlayer(targetName);
        if (targetOpt.isEmpty()) {
            forwardOnce(packet);
            return;
        }

        Player target = targetOpt.get();
        String targetServer = target.getCurrentServer().map(s -> s.getServerInfo().getName()).orElse(null);
        if (targetServer == null) return;

        NetworkPacket forward = NetworkPacket.request(PacketType.ADMIN_TP_TO_COORDS, "velocity", targetServer)
                .put("targetUuid", target.getUniqueId().toString())
                .put("world", packet.get("world"))
                .put("x", packet.get("x"))
                .put("y", packet.get("y"))
                .put("z", packet.get("z"));
        target.getCurrentServer().ifPresent(joined -> sendWithRetry(joined, forward));
    }

    private void handleAdminTeleport(NetworkPacket packet) {
        String mode = packet.get("mode");
        switch (mode) {
            case "SELF_TO_TARGET" -> {
                Player sender = proxy.getPlayer(UUID.fromString(packet.get("senderUuid"))).orElse(null);
                String tgtName = packet.get("targetName");
                Player target = proxy.getPlayer(tgtName).orElse(null);
                if (sender != null && target != null) {
                    ensureTeleport(sender, target);
                } else if (sender != null) {
                    resolveAndTransfer(sender, tgtName);
                } else {
                    forwardOnce(packet);
                }
            }
            case "TARGET_TO_SENDER" -> {
                Player sender = proxy.getPlayer(UUID.fromString(packet.get("senderUuid"))).orElse(null);
                Player target = proxy.getPlayer(packet.get("targetName")).orElse(null);
                if (sender != null && target != null) {
                    ensureTeleport(target, sender);
                } else if (target != null) {
                    UUID senderId = UUID.fromString(packet.get("senderUuid"));
                    services.playerTracker().resolveServer(senderId).thenAccept(found ->
                            found.flatMap(proxy::getServer).ifPresent(server -> teleportToPlayer(target, senderId, server)));
                } else {
                    forwardOnce(packet);
                }
            }
            case "PLAYER_TO_PLAYER" -> {
                Player player = proxy.getPlayer(packet.get("playerName")).orElse(null);
                String tgtName2 = packet.get("targetName");
                Player target = proxy.getPlayer(tgtName2).orElse(null);
                if (player != null && target != null) {
                    ensureTeleport(player, target);
                } else if (player != null) {
                    resolveAndTransfer(player, tgtName2);
                } else {
                    forwardOnce(packet);
                }
            }
            default -> {}
        }
    }

    private void resolveAndTransfer(Player actor, String targetName) {
        Optional<UUID> targetUuid = services.playerTracker().resolveUuidByName(targetName);
        if (targetUuid.isEmpty()) {
            actor.sendMessage(Component.text("Player '" + targetName + "' is not online.", NamedTextColor.RED));
            return;
        }

        services.playerTracker().resolveServer(targetUuid.get()).thenAccept(serverOpt -> {
            if (serverOpt.isEmpty()) {
                actor.sendMessage(Component.text("Could not find the server for '" + targetName + "'.", NamedTextColor.RED));
                return;
            }
            String remoteServer = serverOpt.get();
            Optional<RegisteredServer> dest = proxy.getServer(remoteServer);
            if (dest.isEmpty()) {
                actor.sendMessage(Component.text("Server '" + remoteServer + "' is not registered on this proxy.", NamedTextColor.RED));
                return;
            }

            teleportToPlayer(actor, targetUuid.get(), dest.get());
        });
    }

    private void ensureTeleport(Player actor, Player target) {
        target.getCurrentServer().ifPresent(connection -> teleportToPlayer(actor, target.getUniqueId(), connection.getServer()));
    }

    private void teleportToPlayer(Player actor, UUID target, RegisteredServer destination) {
        if (proxy.getPlayer(actor.getUniqueId()).orElse(null) != actor) return;
        var connection = actor.getCurrentServer().orElse(null);
        if (connection == null) return;
        String targetServer = destination.getServerInfo().getName();
        if (connection.getServerInfo().getName().equalsIgnoreCase(targetServer)) {
            NetworkPacket localTeleport = NetworkPacket.request(PacketType.TELEPORT_TO_PLAYER, "velocity", targetServer)
                    .put("actorUuid", actor.getUniqueId().toString())
                    .put("targetUuid", target.toString());
            sendWithRetry(connection, localTeleport);
            return;
        }
        PendingAction action = new PendingAction(actor.getUniqueId(), targetServer, "TELEPORT_TO_PLAYER")
                .put("actorUuid", actor.getUniqueId().toString())
                .put("targetUuid", target.toString());
        connectForAction(actor, destination, action);
    }

    private void sendWithRetry(ServerConnection joined, NetworkPacket packet) {
        sendWithRetry(joined, packet, 8);
    }

    private void sendWithRetry(ServerConnection joined, NetworkPacket packet, int attemptsLeft) {
        if (joined.getPlayer().getCurrentServer().orElse(null) != joined) return;
        UUID playerUuid = joined.getPlayer().getUniqueId();
        String serverName = joined.getServerInfo().getName();
        boolean sent = services.messaging().send(joined, packet);
        if (sent) {
            logger.info("Delivered {} packet to {} for player {} (requestId={})",
                    packet.getType(), serverName, playerUuid, packet.getRequestId());
            return;
        }
        if (attemptsLeft <= 1) {
            logger.warn("Failed to deliver {} packet to {} for player {} after retries (requestId={})",
                    packet.getType(), serverName, playerUuid, packet.getRequestId());
            return;
        }
        proxy.getScheduler().buildTask(pluginInstance,
                () -> sendWithRetry(joined, packet, attemptsLeft - 1))
                .delay(Duration.ofMillis(500))
                .schedule();
    }

    private void notifySender(NetworkPacket packet, String message) {
        String senderUuidStr = packet.getOrDefault("senderUuid", "");
        if (senderUuidStr.isBlank()) return;
        try {
            proxy.getPlayer(UUID.fromString(senderUuidStr))
                    .ifPresent(p -> p.sendMessage(Component.text(message, NamedTextColor.RED)));
        } catch (Exception ignored) {}
    }

    private String mergeNameLists(String local, String remote) {
        if (remote == null || remote.isBlank()) return local;
        if (local.isBlank()) return remote;
        return local + "," + remote;
    }

    private boolean hasBridge() {
        return services.redisBridge() != null;
    }

    private RedisCrossProxyBridge bridge() {
        return services.redisBridge();
    }
}
