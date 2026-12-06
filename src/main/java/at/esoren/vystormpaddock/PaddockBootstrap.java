package at.esoren.vystormpaddock;

import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;

public final class PaddockBootstrap extends JavaPlugin {
    static final String MIN_CORE = "0.65.0";
    private Object delegate;
    private Runnable stopFullMode;
    private java.util.function.BooleanSupplier setupEconomy = () -> false;

    @Override public java.io.InputStream getResource(String name) {
        if ("setup.yml".equals(name) && !setupEconomy.getAsBoolean()) return super.getResource("setup-races-only.yml");
        return super.getResource(name);
    }

    /** Returns the Core-backed implementation, or null in Lite mode or after shutdown. */
    public Object fullPlugin() {
        return delegate;
    }

    @Override public void onEnable() {
        enable(getServer().getPluginManager());
    }

    void enable(PluginManager plugins) {
        Plugin core = plugins.getPlugin("vystorm_core");
        if (core != null && core.isEnabled() && supported(core.getDescription().getVersion())) {
            PaddockPlugin full = new PaddockPlugin(this);
            delegate = full;
            stopFullMode = full::onDisable;
            setupEconomy = full::hasEconomy;
            full.onEnable();
            return;
        }
        Claims claims = new Claims(this);
        claims.loadRevocations(this);
        plugins.registerEvents(new LiteMode(claims, () -> plugins.isPluginEnabled("VystormPets")), this);
        getLogger().info(LiteMode.NOTICE);
    }

    static boolean supported(String version) {
        try {
            return compareVersion(version, MIN_CORE) >= 0;
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    private static int compareVersion(String version, String minimum) {
        String[] parts = version.split("[-+]", 2)[0].split("\\.");
        String[] required = minimum.split("\\.");
        int ordering = 0;
        for (int i = 0; i < Math.max(parts.length, required.length); i++) {
            int value = i < parts.length ? Integer.parseUnsignedInt(parts[i]) : 0;
            int floor = i < required.length ? Integer.parseUnsignedInt(required[i]) : 0;
            if (ordering == 0) ordering = Integer.compareUnsigned(value, floor);
        }
        return ordering;
    }

    @Override public void onDisable() {
        setupEconomy = () -> false;
        delegate = null;
        if (stopFullMode != null) {
            stopFullMode.run();
            stopFullMode = null;
        }
    }
}
