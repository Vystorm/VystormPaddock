package at.esoren.vystormpaddock;

import Vystorm.vystorm_core.CoreApi;
import org.bukkit.plugin.java.JavaPlugin;

/** The plugin.yml main class: checks the Vystorm Core version, then starts {@link PaddockPlugin}. */
public final class PaddockBootstrap extends JavaPlugin {
    static final String MIN_CORE = "0.84.0";
    private Object delegate;
    private Runnable stopFullMode;
    private java.util.function.BooleanSupplier setupEconomy = () -> false;

    @Override public java.io.InputStream getResource(String name) {
        if ("setup.yml".equals(name) && !setupEconomy.getAsBoolean()) return super.getResource("setup-races-only.yml");
        return super.getResource(name);
    }

    /** Returns the running implementation for optional integrations, or null before start and after shutdown. */
    public Object fullPlugin() {
        return delegate;
    }

    @Override public void onEnable() {
        if (!CoreApi.atLeast(MIN_CORE)) {
            getLogger().severe("Vystorm Core " + MIN_CORE + " or newer is required; please update Core first.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        PaddockPlugin full = new PaddockPlugin(this);
        delegate = full;
        stopFullMode = full::onDisable;
        setupEconomy = full::hasEconomy;
        full.onEnable();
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
