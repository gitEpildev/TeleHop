package com.telehop.paper.listener;

import com.telehop.paper.NetworkPaperPlugin;
import com.telehop.paper.config.PaperSettings;
import com.telehop.paper.service.ServiceRegistry;
import com.telehop.paper.service.TeleportService;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.UUID;

import static org.mockito.Mockito.*;

class HubRespawnTest {
    @ParameterizedTest
    @CsvSource({
            "false, true,  lobby,    false",
            "true,  false, lobby,    false",
            "false, false, lobby,    false",
            "true,  true,  survival, false",
            "true,  true,  LOBBY,    true"
    })
    void onlyAnEnabledHubOverrideChangesTheRespawnLocation(boolean spawn, boolean hubRespawn,
                                                            String backend, boolean override) {
        var plugin = mock(NetworkPaperPlugin.class);
        var settings = mock(PaperSettings.class);
        var services = mock(ServiceRegistry.class);
        var teleports = mock(TeleportService.class);
        when(plugin.settings()).thenReturn(settings);
        when(plugin.services()).thenReturn(services);
        when(services.teleportService()).thenReturn(teleports);
        when(settings.isFeatureEnabled("spawn")).thenReturn(spawn);
        when(settings.isFeatureEnabled("hub-respawn")).thenReturn(hubRespawn);
        when(settings.serverName()).thenReturn(backend);
        when(settings.hubServer()).thenReturn("lobby");
        var hubSpawn = mock(Location.class);
        when(teleports.getSpawnLocation()).thenReturn(hubSpawn);
        var player = mock(Player.class);
        UUID id = UUID.randomUUID();
        when(player.getUniqueId()).thenReturn(id);
        var event = mock(PlayerRespawnEvent.class);
        when(event.getPlayer()).thenReturn(player);

        new PaperPlayerListener(plugin).onRespawn(event);

        verify(teleports).clearPending(id);
        if (override) {
            verify(event).setRespawnLocation(hubSpawn);
        } else {
            verify(event, never()).setRespawnLocation(any());
            verify(teleports, never()).getSpawnLocation();
        }
    }
}
