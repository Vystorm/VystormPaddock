package at.esoren.vystormpaddock;



/** Pure horse numbers of Paddock: stable rest healing, jump height and speed from attributes, and the breeding score. No server calls, so tests run without one. */
final class HorseMath {
    private HorseMath() {}

    /** Healing time in the stable: stable-rest-minutes, or none while stable-rest.enabled is off. */
    static long restMillis(int minutes, boolean on) { return on ? Math.max(0, minutes) * 60_000L : 0; }

    /** Jump strength attribute → jump height in blocks (well-known fit of vanilla horse physics). */
    static double jumpHeight(double strength) {
        return -0.1817584952 * Math.pow(strength, 3) + 3.689713992 * strength * strength + 2.128599134 * strength - 0.343930367;
    }

    /** Movement speed attribute → blocks per second while ridden. */
    static double blocksPerSecond(double speed) { return speed * 42.16; }

    /**
     * Health after resting in the stable: the animal heals evenly while stabled, fully after {@code restMillis}
     * (0 = no healing). Never above {@code max}, never below the stored health.
     */
    static double restedHealth(double health, double max, long storedMillis, long restMillis) {
        if (restMillis <= 0 || max <= 0 || storedMillis <= 0 || health >= max) return health;
        double share = Math.min(1.0, storedMillis / (double) restMillis);
        return Math.min(max, health + (max - health) * share);
    }

    /**
     * Breeding score 0..100: speed, jump and health relative to the vanilla maximum (0.3375, 1.0, 30), weighted
     * equally. A wild average horse lands around 50.
     */
    static int rating(double speed, double jump, double health) {
        double s = Math.clamp((speed - 0.1125) / (0.3375 - 0.1125), 0, 1);
        double j = Math.clamp((jump - 0.4) / (1.0 - 0.4), 0, 1);
        double h = Math.clamp((health - 15) / (30 - 15), 0, 1);
        return (int) Math.round((s + j + h) / 3 * 100);
    }
}
