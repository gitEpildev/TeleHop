package com.telehop.common.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class SpawnPointTest {
    @Test
    void signedZerosIdentifyTheSameDestination() {
        var saved = new SpawnPoint("world", -0.0, -0.0, -0.0, -0.0f, -0.0f, false);
        var loaded = new SpawnPoint("world", 0.0, 0.0, 0.0, 0.0f, 0.0f, false);

        assertEquals(saved, loaded);
        assertEquals(saved.hashCode(), loaded.hashCode());
    }

    @Test
    void oneRepresentableStepInRotationIdentifiesAnEdit() {
        float yaw = 124.348755f;
        var saved = new SpawnPoint("world", 1.5, 73, 0.5, yaw, -12.599991f, false);
        var edited = new SpawnPoint("world", 1.5, 73, 0.5, Math.nextUp(yaw), -12.599991f, false);

        assertNotEquals(saved, edited);
    }
}
