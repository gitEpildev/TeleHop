package com.telehop.paper.service;

import com.telehop.common.NetworkConstants;
import com.telehop.common.PermissionNodes;
import com.telehop.paper.NetworkPaperPlugin;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.mockito.Mockito.*;

class VoidRescueTest {
    @ParameterizedTest
    @CsvSource({"true,true", "true,false", "false,false"})
    void savedVoidLoginAllowsArrivalThenResumesNormalRescue(boolean connected, boolean explicitPlacement) {
        var plugin = mock(NetworkPaperPlugin.class, RETURNS_DEEP_STUBS);
        var world = mock(World.class);
        var player = mock(Player.class);
        var clock = new AtomicLong(10_000);
        var spawn = new Location(world, 0.5, 83, 0.5);
        var location = new Location(world, 0.5, -155, 0.5);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(player.getLocation()).thenReturn(location);
        when(player.getWorld()).thenReturn(world);
        when(world.getMinHeight()).thenReturn(-64);
        when(world.getName()).thenReturn("arena");
        when(player.hasPermission(PermissionNodes.VOID_RESCUE)).thenReturn(true);
        when(plugin.settings().voidRescueWorlds()).thenReturn(Set.of("arena"));
        when(plugin.settings().serverName()).thenReturn("hub");
        when(plugin.settings().hubServer()).thenReturn("hub");
        when(plugin.isFeatureEnabled("void-rescue")).thenReturn(true);
        when(plugin.messaging().enabled()).thenReturn(connected);
        when(plugin.services().storageManager().spawn(false)).thenReturn(spawn);
        when(player.teleport(spawn)).thenReturn(true);
        var service = new VoidRescueService(plugin, clock::get);
        var damage = mock(EntityDamageEvent.class);

        service.join(player);
        service.damage(player, damage);
        verify(damage).setCancelled(true);
        service.checkPositions();
        verify(player, times(connected ? 0 : 1)).teleport(spawn);
        if (explicitPlacement) location.setY(101);
        clock.addAndGet(NetworkConstants.VOID_RESCUE_WINDOW_MS);
        service.checkPositions();
        verify(player, times(explicitPlacement ? 0 : 1)).teleport(spawn);
    }

    @ParameterizedTest
    @CsvSource({
            "SURVIVAL,false,-33,true", "CREATIVE,false,-33,true", "ADVENTURE,false,-33,true",
            "SPECTATOR,true,-33,true", "SPECTATOR,false,-33,false", "SURVIVAL,true,-32,false"
    })
    void positionAloneCanRescueOnceBelowTheWorldFloor(GameMode mode, boolean spectators, double y, boolean expected) {
        var plugin = mock(NetworkPaperPlugin.class, RETURNS_DEEP_STUBS);
        var world = mock(World.class);
        var player = mock(Player.class);
        var spawn = new Location(world, 0.5, 80, 0.5);
        when(world.getName()).thenReturn("Lobby");
        when(world.getMinHeight()).thenReturn(-32);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(player.getWorld()).thenReturn(world);
        when(player.getLocation()).thenReturn(new Location(world, 0, y, 0));
        when(player.getGameMode()).thenReturn(mode);
        when(player.hasPermission(PermissionNodes.VOID_RESCUE)).thenReturn(true);
        when(player.teleport(spawn)).thenReturn(true);
        when(plugin.isFeatureEnabled("void-rescue")).thenReturn(true);
        when(plugin.settings().voidRescueWorlds()).thenReturn(Set.of("Lobby"));
        when(plugin.settings().voidRescueIncludeSpectators()).thenReturn(spectators);
        when(plugin.settings().serverName()).thenReturn("hub");
        when(plugin.settings().hubServer()).thenReturn("hub");
        when(plugin.services().storageManager().spawn(false)).thenReturn(spawn);
        var service = new VoidRescueService(plugin);
        service.join(player);

        service.checkPositions();
        service.checkPositions();

        verify(player, times(expected ? 1 : 0)).teleport(spawn);
        verify(player, never()).setGameMode(any());
        verify(player, never()).setInvulnerable(anyBoolean());
    }

    @ParameterizedTest
    @CsvSource({"false,true,arena,false", "true,false,arena,false", "true,true,duels,false",
            "true,true,arena,true", "true,true,example:arena,true"})
    void localProtectionRequiresWorldAndPermission(boolean enabled, boolean grant, String configured, boolean rescued) {
        var plugin = mock(NetworkPaperPlugin.class, RETURNS_DEEP_STUBS);
        when(plugin.isFeatureEnabled("void-rescue")).thenReturn(enabled);
        when(plugin.settings().voidRescueWorlds()).thenReturn(Set.of(configured));
        when(plugin.settings().serverName()).thenReturn("Hub");
        when(plugin.settings().hubServer()).thenReturn("hub");
        var world = mock(World.class);
        when(world.getName()).thenReturn("arena");
        when(world.getKey()).thenReturn(new NamespacedKey("example", "arena"));
        var spawn = new Location(world, 0.5, 80, 0.5);
        when(plugin.services().storageManager().spawn(false)).thenReturn(spawn);
        var player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(player.getWorld()).thenReturn(world);
        when(player.getLocation()).thenReturn(spawn);
        when(player.hasPermission(PermissionNodes.VOID_RESCUE)).thenReturn(grant);
        when(player.teleport(spawn)).thenReturn(true);
        var first = mock(EntityDamageEvent.class);
        var second = mock(EntityDamageEvent.class);
        var service = new VoidRescueService(plugin);
        service.join(player);

        service.damage(player, first);
        service.damage(player, second);

        verify(first, times(rescued ? 1 : 0)).setCancelled(true);
        verify(second, never()).setCancelled(true);
        verify(player, times(rescued ? 1 : 0)).teleport(spawn);
        verify(player, times(rescued ? 1 : 0)).setFallDistance(0);
    }

    @Test
    void lateDamageAndQuitFromTheOldSessionCannotAffectTheReturningPlayer() {
        var plugin = mock(NetworkPaperPlugin.class, RETURNS_DEEP_STUBS);
        var id = UUID.randomUUID();
        var old = mock(Player.class);
        var current = mock(Player.class);
        var world = mock(World.class);
        var spawn = new Location(world, 0.5, 83, 0.5);
        when(old.getUniqueId()).thenReturn(id);
        when(current.getUniqueId()).thenReturn(id);
        when(current.getWorld()).thenReturn(world);
        when(world.getName()).thenReturn("hub");
        when(current.getLocation()).thenReturn(new Location(world, 0, -155, 0));
        when(current.hasPermission(PermissionNodes.VOID_RESCUE)).thenReturn(true);
        when(current.teleport(spawn)).thenReturn(true);
        when(plugin.isFeatureEnabled("void-rescue")).thenReturn(true);
        when(plugin.settings().voidRescueWorlds()).thenReturn(Set.of("hub"));
        when(plugin.settings().serverName()).thenReturn("hub");
        when(plugin.settings().hubServer()).thenReturn("hub");
        when(plugin.services().storageManager().spawn(false)).thenReturn(spawn);
        var service = new VoidRescueService(plugin);
        var lateDamage = mock(EntityDamageEvent.class);

        service.join(old);
        service.quit(old);
        service.damage(old, lateDamage);
        service.join(current);
        service.damage(old, lateDamage);
        service.quit(old);
        service.checkPositions();

        verifyNoInteractions(lateDamage);
        verify(old, never()).hasPermission(anyString());
        verify(current).teleport(spawn);
    }
}
