package com.telehop.common;

import com.telehop.common.messaging.TravelFields;
import com.telehop.common.model.NetworkPacket;
import com.telehop.common.model.PacketType;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class VoidRescuePacketTest {
    @Test void staleOrFutureArrivalsCannotPlaceAPlayer() {
        long started = 100_000;
        assertFalse(NetworkConstants.activeVoidRescue(started, started - 1));
        assertTrue(NetworkConstants.activeVoidRescue(started, started));
        assertTrue(NetworkConstants.activeVoidRescue(started, started + NetworkConstants.VOID_RESCUE_WINDOW_MS - 1));
        assertFalse(NetworkConstants.activeVoidRescue(started, started + NetworkConstants.VOID_RESCUE_WINDOW_MS));
    }

    @Test void rescueMustIdentifyTheTravellerFallAndTarget() {
        var packet = NetworkPacket.request(PacketType.VOID_RESCUE_TRANSFER, "arena", "velocity")
                .put("uuid", UUID.randomUUID().toString()).put("startedAt", "12").put("targetServer", "lobby");
        assertFalse(TravelFields.valid(packet, true));
        packet.put("fallId", UUID.randomUUID().toString());
        assertTrue(TravelFields.valid(packet, true));
        packet.put("targetServer", "");
        assertFalse(TravelFields.valid(packet, true));
        packet.put("targetServer", "lobby").put("startedAt", "invalid");
        assertFalse(TravelFields.valid(packet, true));
    }
}
