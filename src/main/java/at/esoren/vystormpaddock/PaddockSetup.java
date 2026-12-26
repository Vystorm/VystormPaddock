package at.esoren.vystormpaddock;

import Vystorm.vystorm_core.CoreApi;
import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import org.bukkit.Bukkit;

import org.bukkit.entity.Player;

/** Setup of Paddock: reading config.yml into the switches and settings, Core rankings, placeholders and the tutorial. Server thread, at enable and on reload. */
final class PaddockSetup {
    private final PaddockPlugin plugin;

    PaddockSetup(PaddockPlugin plugin) { this.plugin = plugin; }

    void load() {
        if (!plugin.readConfig()) {
            if (!plugin.configLoaded) {
                plugin.switches = Feature.Switches.without(Feature.CLAIMS);
                plugin.autoClaim = false;
                plugin.claimFoals = false;
                plugin.protectEnvironment = true;
                plugin.raceTracker.configure(false, 10, 4, false, false);
                plugin.herdBook.configure(false, 120);
                plugin.claims.switches(false, false);
                plugin.claims.regionMembers(false);
            }
            return;
        }
        plugin.configLoaded = true;
        Feature.Switches before = plugin.switches;
        plugin.switches = Feature.Switches.read(plugin.getConfig());
        if (plugin.lang != null) plugin.lang.reload();
        if (before == null || before.on(Feature.TUTORIAL) != plugin.switches.on(Feature.TUTORIAL)) {
            if (PaddockPlugin.on(plugin, Feature.TUTORIAL)) plugin.registerTutorial();
            else if (before != null) {
                try { plugin.core.gui().unregisterMenu(plugin.host, "tutorial"); }
                catch (LinkageError olderCore) { plugin.getLogger().warning("This Core version needs a restart to hide the tutorial"); }
            }
        }
        plugin.autoClaim = PaddockPlugin.on(plugin, Feature.AUTO_CLAIM);
        plugin.protectEnvironment = PaddockPlugin.on(plugin, Feature.ENVIRONMENT);
        plugin.defaultSlots = Math.max(0, plugin.getConfig().getInt("stable-slots", 3));
        plugin.summonCooldownMillis = Math.max(0, plugin.getConfig().getInt("summon-cooldown-seconds", 10)) * 1000L;
        // stable-rest.enabled off: no healing, whatever stable-rest-minutes says
        plugin.stableRestMillis = HorseMath.restMillis(plugin.getConfig().getInt("stable-rest-minutes", 10), PaddockPlugin.on(plugin, Feature.REST));
        plugin.reach = Math.clamp(plugin.getConfig().getDouble("reach", 6), 2, 32);
        plugin.mountOnSummon = PaddockPlugin.on(plugin, Feature.MOUNT_ON_SUMMON);
        plugin.callAcrossWorlds = PaddockPlugin.on(plugin, Feature.CALL_ACROSS_WORLDS);
        plugin.claimFoals = PaddockPlugin.on(plugin, Feature.CLAIM_FOALS);
        plugin.claims.switches(PaddockPlugin.on(plugin, Feature.TRUST), PaddockPlugin.on(plugin, Feature.PETS));
        plugin.claims.regionMembers(PaddockPlugin.on(plugin, Feature.REGION_MEMBERS));
        Set<String> worlds = new LinkedHashSet<>();
        for (String world : plugin.getConfig().getStringList("disabled-worlds")) worlds.add(world.toLowerCase(Locale.ROOT));
        plugin.disabledWorlds = Set.copyOf(worlds);
        plugin.callDisabledWorlds = PaddockPlugin.worldRule(plugin, "call-disabled-worlds");
        plugin.trainingDisabledWorlds = PaddockPlugin.worldRule(plugin, "training-disabled-worlds");
        plugin.training.configure();
        plugin.herdBook.configure(PaddockPlugin.on(plugin, Feature.HERD), plugin.getConfig().getInt("herd-book.track-seconds", 120), plugin.getConfig().getInt("herd-book.max-animals", Herd.MAX));
        plugin.raceTracker.configure(PaddockPlugin.on(plugin, Feature.RACES), plugin.getConfig().getInt("races.max-minutes", 10),
                plugin.getConfig().getDouble("races.default-radius", 4), PaddockPlugin.on(plugin, Feature.RECORD_ANNOUNCEMENTS), PaddockPlugin.on(plugin, Feature.CHECKPOINTS));
        plugin.raceTracker.recordsInChat(plugin.getConfig().getBoolean("races.announce-records-in-chat", false));
        if (before != null && before.on(Feature.BETTING) && !PaddockPlugin.on(plugin, Feature.BETTING)) PaddockPlugin.bets(plugin).betsRefundAll();
        if (plugin.rankingsReady) plugin.applyRankings();   // rankings.enabled, races.enabled and claims.enabled apply without a restart
        // help and tab completion ask the switches live; only send online players their command list again
        if (before != null && !before.equals(plugin.switches)) {
            try { plugin.core.command().refresh(); }
            catch (RuntimeException failure) { plugin.getLogger().log(Level.WARNING, "Command list not sent again", failure); }
        }
    }

    /** Offers or removes the rankings after the switches were read; nothing at all on a Core older than 0.67.0. */
    void applyRankings() {
        if (plugin.core == null) return;
        Throwable refused = PaddockPlugin.rankings(CoreApi.has("placeholder-rankings"), plugin.host, plugin.core::placeholders,
                PaddockPlugin.on(plugin, Feature.RANKINGS) && PaddockPlugin.on(plugin, Feature.RACES), () -> plugin.raceTracker == null ? null : plugin.raceTracker.races(),
                key -> plugin.lang == null ? key : plugin.lang.ref(key));
        if (refused != null && !plugin.rankingsRefused) {
            plugin.rankingsRefused = true;
            java.util.logging.Logger log = plugin.getLogger();
            if (log != null) log.warning("Rankings not offered: " + refused);
        }
    }

    /** The namespace {@code paddock}: stable, ridden animal and races (server thread; empty while switched off). */
    void registerPlaceholders(Vystorm.vystorm_core._advancedMethods.placeholderHandler.PlaceholderInterface registry) {
        PaddockPlaceholders.register(registry, plugin.host, new PaddockPlaceholders.Source() {
            @Override public boolean on(Feature feature) { return PaddockPlugin.on(plugin, feature); }
            @Override public int slots(Player player) { return plugin.slots(player); }
            @Override public int stored(UUID player) {
                try { return plugin.stable == null ? 0 : plugin.stable.list(player).size(); } catch (IOException unreadable) { return -1; }
            }
            @Override public Claims claims() { return plugin.claims; }
            @Override public Races races() { return plugin.raceTracker == null ? null : plugin.raceTracker.races(); }
        }, key -> plugin.lang == null ? key : plugin.lang.ref(key));
    }

    /**
     * Reads config.yml for start and reload. A file with a YAML error is left byte-identical and the error logged once;
     * false is returned so that a reload keeps the last good settings (Bukkit would hand back the jar defaults).
     */
    boolean readConfig() {
        plugin.configProblem = plugin.core.data().yaml().problem(new java.io.File(plugin.getDataFolder(), "config.yml"));
        if (plugin.configProblem != null) {
            plugin.getLogger().severe("config.yml has a YAML error at " + plugin.configProblem + ". The file was left unchanged; "
                    + (plugin.configLoaded ? "the last working settings stay in use." : "features are inactive until repair.") + " Fix it and run /paddock reload.");
            return false;
        }
        plugin.reloadConfig();
        return true;
    }

    /** Register the tutorial in the Core menu when enabled. */
    void registerTutorial() {
        if (!plugin.getConfig().getBoolean(Feature.TUTORIAL.path, true)) return;
        try { plugin.core.registerTutorial(plugin.host); } catch (RuntimeException noTutorial) { plugin.getLogger().fine("Tutorial not registered: " + noTutorial); }
    }}
