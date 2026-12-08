package com.telehop.paper.service;

import com.telehop.common.NetworkConstants;
import com.telehop.common.PermissionNodes;
import com.telehop.common.model.NetworkPacket;
import com.telehop.common.model.PacketType;
import com.telehop.paper.NetworkPaperPlugin;
import com.telehop.paper.platform.PlatformText;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/** Keeps rescue attempts bound to one fall and one player session. All player operations run on the server thread. */
public final class VoidRescueService {
    private record Fall(String id, long started, String hub, boolean remote, boolean detectedBelowWorld) {}
    private static final NamespacedKey VOID_DAMAGE = NamespacedKey.minecraft("out_of_world");
    private final NetworkPaperPlugin plugin;
    private final LongSupplier clock;
    private final Map<UUID, Player> sessions = new ConcurrentHashMap<>();
    private final Map<UUID, Fall> falls = new ConcurrentHashMap<>();
    private final Map<UUID, Long> deaths = new ConcurrentHashMap<>();
    private final Map<UUID, Long> unsafeJoins = new ConcurrentHashMap<>();

    public VoidRescueService(NetworkPaperPlugin plugin) {
        this(plugin, System::currentTimeMillis);
    }

    VoidRescueService(NetworkPaperPlugin plugin, LongSupplier clock) {
        this.plugin = plugin;
        this.clock = clock;
    }

    private boolean eligible(Player player) {
        if (!plugin.isFeatureEnabled("void-rescue") || !player.hasPermission(PermissionNodes.VOID_RESCUE)) return false;
        if (player.getGameMode() == GameMode.SPECTATOR && !plugin.settings().voidRescueIncludeSpectators()) return false;
        var worlds = plugin.settings().voidRescueWorlds();
        var world = player.getWorld();
        return worlds.contains(world.getName()) || worlds.contains(world.getKey().toString());
    }

    /** A proxy may be about to place a traveller whose saved logout position is below this world. */
    public void join(Player player) {
        sessions.put(player.getUniqueId(), player);
        if (plugin.messaging().enabled() && eligible(player) && player.getLocation().getY() < player.getWorld().getMinHeight()) {
            unsafeJoins.put(player.getUniqueId(), clock.getAsLong());
        }
    }

    private boolean awaitingArrival(Player player) {
        var id = player.getUniqueId();
        Long start = unsafeJoins.get(id);
        if (start == null) return false;
        if (player.getLocation().getY() < player.getWorld().getMinHeight()
                && NetworkConstants.activeVoidRescue(start, clock.getAsLong())) return true;
        unsafeJoins.remove(id);
        return false;
    }

    /** Observe actual server positions, including players for whom no damage or movement event fires. */
    public void checkPositions() {
        if (!plugin.isFeatureEnabled("void-rescue") || plugin.settings().voidRescueWorlds().isEmpty()) return;
        for (Player player : sessions.values()) {
            if (player.isDead() || awaitingArrival(player)) continue;
            var fall = falls.get(player.getUniqueId());
            if (player.getLocation().getY() < player.getWorld().getMinHeight()) {
                if (fall == null && eligible(player)) attempt(player, true);
            } else if (fall != null && fall.detectedBelowWorld()) {
                // An explicit void-damage event above the boundary can still be awaiting a proxy transfer.
                endFall(player);
            }
        }
    }

    /** Damage and position detection share one attempt per fall. Keep an existing cancellation intact. */
    public void damage(Player player, EntityDamageEvent event) {
        // Paper can deliver one last damage event for the departing entity after PlayerQuitEvent.
        if (sessions.get(player.getUniqueId()) == player && eligible(player)
                && (awaitingArrival(player) || attempt(player, player.getLocation().getY() < player.getWorld().getMinHeight()))) {
            event.setCancelled(true);
        }
    }

    private boolean attempt(Player player, boolean detectedBelowWorld) {
        long now = clock.getAsLong();
        UUID id = player.getUniqueId();
        Fall current = falls.get(id);
        if (current != null) return current.remote() && NetworkConstants.activeVoidRescue(current.started(), now);
        String hub = plugin.settings().hubServer();
        boolean localHub = hub.equalsIgnoreCase(plugin.settings().serverName());
        boolean remote = !localHub && plugin.messaging().enabled();
        Fall fall = new Fall(UUID.randomUUID().toString(), now, hub, remote, detectedBelowWorld);
        falls.put(id, fall);
        if (!remote) {
            if (localHub && place(player)) return true;
            unavailable(player);
            return false;
        }
        var request = packet(player, fall, PacketType.VOID_RESCUE_TRANSFER)
                .put("errorText", PlainTextComponentSerializer.plainText().serialize(plugin.msg("void-rescue-failed")));
        plugin.messaging().sendRequest(player, request).whenComplete((reply, error) -> plugin.onMainThread(() -> {
            if ((error != null || !reply.isSuccess()) && falls.replace(id, fall, new Fall(fall.id(), now, hub, false, detectedBelowWorld))
                    && player.isOnline()) unavailable(player);
        }));
        return true;
    }

    private NetworkPacket packet(Player player, Fall fall, PacketType type) {
        return NetworkPacket.request(type, plugin.settings().serverName(), "velocity")
                .put("uuid", player.getUniqueId().toString()).put("targetServer", fall.hub())
                .put("startedAt", Long.toString(fall.started())).put("fallId", fall.id());
    }

    private void unavailable(Player player) {
        PlatformText.send(player, plugin.msg("void-rescue-failed"));
    }

    private boolean place(Player player) {
        Location spawn = plugin.services().storageManager().spawn(false);
        if (spawn == null || spawn.getWorld() == null || spawn.getY() < spawn.getWorld().getMinHeight()
                || !player.teleport(spawn)) return false;
        player.setFallDistance(0);
        return true;
    }

    /** The proxy has already bound the request to this traveller and backend. */
    public boolean arrive(Player player, NetworkPacket packet) {
        long started = Long.parseLong(packet.get("startedAt"));
        return player.isOnline() && !player.isDead()
                && plugin.settings().serverName().equalsIgnoreCase(plugin.settings().hubServer())
                && deaths.getOrDefault(player.getUniqueId(), 0L) < started
                && NetworkConstants.activeVoidRescue(started, clock.getAsLong()) && place(player);
    }

    /** Landing or changing worlds ends this fall, including any outstanding remote placement. */
    public void endFall(Player player) {
        if (sessions.get(player.getUniqueId()) != player) return;
        unsafeJoins.remove(player.getUniqueId());
        Fall fall = falls.remove(player.getUniqueId());
        if (fall != null && fall.remote() && NetworkConstants.activeVoidRescue(fall.started(), clock.getAsLong())) {
            plugin.messaging().send(player, packet(player, fall, PacketType.VOID_RESCUE_CANCEL));
        }
    }

    public boolean inFall(Player player) {
        return falls.containsKey(player.getUniqueId());
    }

    public void quit(Player player) {
        // A normal proxy transfer also fires quit; its arrival still has to complete.
        if (sessions.get(player.getUniqueId()) != player) return;
        sessions.remove(player.getUniqueId());
        falls.remove(player.getUniqueId());
        unsafeJoins.remove(player.getUniqueId());
        deaths.remove(player.getUniqueId());
    }

    /** Keep the original inventory in place and remove only matching inventory stacks from the death drops. */
    public void death(PlayerDeathEvent event) {
        Player player = event.getEntity();
        if (sessions.get(player.getUniqueId()) != player) return;
        deaths.put(player.getUniqueId(), clock.getAsLong());
        endFall(player);
        if (!VOID_DAMAGE.equals(event.getDamageSource().getDamageType().getKey()) || !eligible(player)
                || !player.hasPermission(PermissionNodes.VOID_OVERRIDE) || event.getKeepInventory()) return;

        Map<ItemStack, Integer> inventory = new HashMap<>();
        for (ItemStack stack : player.getInventory().getContents()) {
            if (stack != null && !stack.getType().isAir()) inventory.merge(unit(stack), stack.getAmount(), Integer::sum);
        }
        var drops = event.getDrops().listIterator();
        while (drops.hasNext()) {
            ItemStack drop = drops.next();
            if (drop == null || drop.getType().isAir()) continue;
            ItemStack key = unit(drop);
            int retained = Math.min(inventory.getOrDefault(key, 0), drop.getAmount());
            if (retained == 0) continue;
            inventory.put(key, inventory.get(key) - retained);
            if (retained == drop.getAmount()) drops.remove();
            else {
                ItemStack extra = drop.clone();
                extra.setAmount(drop.getAmount() - retained);
                drops.set(extra);
            }
        }
        event.setKeepInventory(true);
    }

    private static ItemStack unit(ItemStack stack) {
        ItemStack copy = stack.clone();
        copy.setAmount(1);
        return copy;
    }
}
