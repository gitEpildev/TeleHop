package com.telehop.paper.service;

import com.telehop.common.PermissionNodes;
import com.telehop.paper.NetworkPaperPlugin;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageEvent;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Set;
import java.util.UUID;

import static org.mockito.Mockito.*;

class VoidRescueTest {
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
        when(player.hasPermission(PermissionNodes.VOID_RESCUE)).thenReturn(grant);
        when(player.teleport(spawn)).thenReturn(true);
        var first = mock(EntityDamageEvent.class);
        var second = mock(EntityDamageEvent.class);
        var service = new VoidRescueService(plugin);

        service.damage(player, first);
        service.damage(player, second);

        verify(first, times(rescued ? 1 : 0)).setCancelled(true);
        verify(second, never()).setCancelled(true);
        verify(player, times(rescued ? 1 : 0)).teleport(spawn);
        verify(player, times(rescued ? 1 : 0)).setFallDistance(0);
    }
}
