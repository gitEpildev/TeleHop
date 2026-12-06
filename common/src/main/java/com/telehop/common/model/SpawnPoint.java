package com.telehop.common.model;

/** The complete location and access policy declared by a backend. */
public record SpawnPoint(String world, double x, double y, double z, float yaw, float pitch, boolean restricted) {
    public SpawnPoint {
        if (world == null || world.isBlank() || world.length() > 255 || !Double.isFinite(x)
                || !Double.isFinite(y) || !Double.isFinite(z) || !Float.isFinite(yaw) || !Float.isFinite(pitch)) {
            throw new IllegalArgumentException("Invalid spawn location");
        }
        // SQL can return positive zero for negative zero. Both describe the same position and rotation.
        x += 0.0d;
        y += 0.0d;
        z += 0.0d;
        yaw += 0.0f;
        pitch += 0.0f;
    }
}
