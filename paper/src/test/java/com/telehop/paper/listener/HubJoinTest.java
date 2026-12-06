package com.telehop.paper.listener;

import com.telehop.paper.NetworkPaperPlugin;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerJoinEvent;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.UUID;

import static org.mockito.Mockito.*;

class HubJoinTest {
    @ParameterizedTest
    @CsvSource({"true, lobby, true", "false, lobby, false", "true, survival, false"})
    void explicitTravelCanFinishAfterTheOrdinaryJoinDefault(boolean enabled, String backend, boolean place) {
        var plugin = mock(NetworkPaperPlugin.class, RETURNS_DEEP_STUBS);
        when(plugin.settings().isFeatureEnabled("hub-spawn")).thenReturn(enabled);
        when(plugin.settings().serverName()).thenReturn(backend);
        when(plugin.settings().hubServer()).thenReturn("Lobby");
        var point = mock(Location.class);
        when(plugin.services().storageManager().spawn(false)).thenReturn(point);
        var player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        var event = mock(PlayerJoinEvent.class);
        when(event.getPlayer()).thenReturn(player);
        var teleports = plugin.services().teleportService();

        new PaperPlayerListener(plugin).onJoin(event);

        var order = inOrder(player, teleports);
        if (place) order.verify(player).teleport(point);
        else verify(player, never()).teleport(any(Location.class));
        order.verify(teleports).executePendingTeleport(player);
    }
}
