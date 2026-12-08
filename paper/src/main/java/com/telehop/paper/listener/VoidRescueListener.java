package com.telehop.paper.listener;

import com.telehop.paper.service.VoidRescueService;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/** Dispatches only void damage and the lifecycle events that finish a rescue attempt. */
public final class VoidRescueListener implements Listener {
    private final VoidRescueService service;

    public VoidRescueListener(VoidRescueService service) {
        this.service = service;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) { service.join(event.getPlayer()); }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (event.getCause() == EntityDamageEvent.DamageCause.VOID && event.getEntity() instanceof Player player) {
            service.damage(player, event);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        if (service.inFall(player) && player.isOnGround()) service.endFall(player);
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) { service.endFall(event.getPlayer()); }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent event) { service.death(event); }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) { service.quit(event.getPlayer()); }
}
