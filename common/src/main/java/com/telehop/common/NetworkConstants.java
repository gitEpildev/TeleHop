package com.telehop.common;

/**
 * Shared constants for the plugin messaging protocol between Paper and Velocity.
 */
public final class NetworkConstants {
    public static final String CHANNEL_ID = "telehop:network";
    public static final long DEFAULT_REQUEST_TIMEOUT_MS = 10_000L;

    public static final String SPAWN_CAPABILITY = "named-spawns-v2";

    public static final String VARIANT_CAPABILITY = "command-variants-v1";

    /** Upper limit on protection and placement for a single void fall. */
    public static final long VOID_RESCUE_WINDOW_MS = 5000;

    /** Reject stale rescues and packets dated in the future. */
    public static boolean activeVoidRescue(long startedAt, long now) {
        return startedAt > 0 && startedAt <= now && now - startedAt < VOID_RESCUE_WINDOW_MS;
    }

    private NetworkConstants() {
    }
}
