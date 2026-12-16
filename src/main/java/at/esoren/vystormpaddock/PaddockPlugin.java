package at.esoren.vystormpaddock;

import Vystorm.vystorm_core.compat.InventoryCompat;
import Vystorm.vystorm_core.API;
import Vystorm.vystorm_core.CoreApi;
import Vystorm.vystorm_core._coreMethods.eventRegulator.EventStage;
import Vystorm.vystorm_core._coreMethods.eventRegulator.EventStages;
import Vystorm.vystorm_core.commands.Arg;
import Vystorm.vystorm_core.commands.CommandSpec;
import Vystorm.vystorm_core.lang.Lang;
import at.esoren.vystormpaddock.PaddockFlags.Key;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;

import org.bukkit.command.CommandSender;
import org.bukkit.entity.AbstractHorse;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityMountEvent;
import org.bukkit.event.entity.EntityTameEvent;
import org.bukkit.event.entity.PlayerLeashEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.permissions.PermissionAttachmentInfo;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Vystorm Paddock: claim horses, donkeys, mules, llamas, camels and undead horses. Claimed animals can only be ridden,
 * hurt, leashed or opened by their owner and trusted players. Owners store them in a virtual stable and summon them
 * anywhere; ownership travels with the animal.
 */
public final class PaddockPlugin implements Listener {
    final JavaPlugin host;

    PaddockPlugin(JavaPlugin host) { this.host = host; }

    org.bukkit.configuration.file.FileConfiguration getConfig() { return host.getConfig(); }
    java.io.File getDataFolder() { return host.getDataFolder(); }
    java.util.logging.Logger getLogger() { return host.getLogger(); }
    boolean isEnabled() { return host.isEnabled(); }
    void reloadConfig() { host.reloadConfig(); }

    /** The Core hub; set first thing in onEnable. */
    private API core;
    private Lang lang;
    private PaddockFlags flags;

    PaddockFlags flags() { return flags == null ? PaddockFlags.NONE : flags; }
    private Claims claims;
    private Stable stable;
    private HerdBook herdBook;
    private RaceTracker raceTracker;
    private PaddockPanels panels;
    private AnimalTraining training;
    private boolean autoClaim = true;
    private boolean protectEnvironment = false;
    private int defaultSlots = 3;
    private long summonCooldownMillis = 10_000;
    private long stableRestMillis = 600_000;
    private double reach = 6;
    private Set<String> disabledWorlds = Set.of(), callDisabledWorlds = Set.of(), trainingDisabledWorlds = Set.of();
    private final Map<UUID, Long> lastSummon = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<UUID, Long> lastWarning = new java.util.concurrent.ConcurrentHashMap<>();
    /** Plugin-wide tasks (menu clicks one tick later, animal calls); on Folia on the thread of the player or animal. */
    private Vystorm.vystorm_core.schedule.TaskGroup tasks;

    Vystorm.vystorm_core.schedule.TaskGroup tasks() { return tasks; }

    /**
     * Runs work on the thread of an entity (a player or animal): inline when that thread is the current one, else
     * as soon as it is (Folia). False if the entity is gone. Without tasks (tests that build the plugin by hand) inline.
     */
    static boolean onThread(PaddockPlugin plugin, Entity entity, Runnable work) {
        var group = plugin == null ? null : plugin.tasks;
        if (group == null) { work.run(); return true; }
        return group.runFor(entity, work);
    }

    /** Runs work one tick later on the player's thread (menu clicks close the menu first); inline without tasks. */
    static void nextTick(PaddockPlugin plugin, Player player, Runnable work) {
        var group = plugin == null ? null : plugin.tasks;
        if (group == null) { work.run(); return; }
        group.entity(player, work);
    }

    /** Teleports through Core (asynchronous on Folia); a plain teleport without Core (tests). */
    private java.util.concurrent.CompletableFuture<Boolean> teleport(Entity entity, Location at) {
        if (core == null) return java.util.concurrent.CompletableFuture.completedFuture(entity.teleport(at));
        return core.compat().platform().teleportAsync(entity, at, org.bukkit.event.player.PlayerTeleportEvent.TeleportCause.PLUGIN);
    }
    private static final org.bukkit.NamespacedKey LAST_RIDDEN = new org.bukkit.NamespacedKey("vystormpaddock", "last_ridden");
    private boolean mountOnSummon = true, callAcrossWorlds = false, claimFoals = true;
    /** Minimum Vystorm Core: placeholders through api.placeholders(). */
    static final String MIN_CORE = PaddockBootstrap.MIN_CORE;
    /** Every feature switch as read in load(); null (= defaults) until then and in tests that build the plugin by hand. */
    private Feature.Switches switches;

    /** Whether a feature (and claims.enabled) is on; static so helpers and mocked plugins in tests read the real field. */
    static boolean enabled(PaddockPlugin plugin, Feature feature) {
        Feature.Switches current = plugin == null || plugin.switches == null ? Feature.Switches.without() : plugin.switches;
        return current.on(feature);
    }

    private boolean on(Feature feature) { return enabled(this, feature); }

    /** True (and the shared off message sent) when one of the features is switched off. */
    private boolean off(CommandSender sender, Feature... features) {
        for (Feature feature : features) {
            if (on(feature)) continue;
            lang.send(sender, "feature-off");
            return true;
        }
        return false;
    }

    /** True (and the switch named) when a feature this one depends on is switched off. */
    private boolean needs(CommandSender sender, Feature needed) {
        if (on(needed)) return false;
        lang.send(sender, "feature-needs", "switch", needed.path, "name", lang.plain(sender, needed.label()));
        return true;
    }

    public void onEnable() {
        core = CoreApi.api().orElseThrow();
        tasks = core.tasks().of(host, "paddock");

        core.admin().updates().spigot(host, 140050);
        host.saveDefaultConfig();
        lang = core.lang().register(host);
        flags = PaddockFlags.create(CoreApi.has("area-flags"), host, core, lang);
        claims = new Claims(host);
        claims.loadRevocations(host);
        stable = new Stable(getDataFolder().toPath().resolve("stables"), getLogger(), core.data().files());
        herdBook = new HerdBook(this, core, new Herd(getDataFolder().toPath().resolve("herd"), core.data().files()));
        training = new AnimalTraining(this, core.compat());
        raceTracker = new RaceTracker(this, core, new Races(getDataFolder().toPath().resolve("races.yml"), core.data().files()));
        try {
            payments = new Payments(getDataFolder().toPath().resolve("payments.yml"), core.data().files());
            payments.recover();
        } catch (IOException failure) { paymentError(failure); }
        load();
        host.getServer().getPluginManager().registerEvents(this, host);
        host.getServer().getPluginManager().registerEvents(new StableMenu.Clicks(this, core.compat().inventory()), host);
        host.getServer().getPluginManager().registerEvents(new RidersChest.Clicks(this, core.compat().inventory()), host);
        host.getServer().getPluginManager().registerEvents(new ChoiceMenu.Clicks(this), host);
        host.getServer().getPluginManager().registerEvents(herdBook, host);
        host.getServer().getPluginManager().registerEvents(raceTracker, host);
        host.getServer().getPluginManager().registerEvents(training, host);
        handleSharedEvents(core.priority().stages());
        herdBook.start();
        raceTracker.start();
        registerMenus();
        core.settings().config().register(host, "config.yml", this::load);
        declareSwitches(core.settings().config(), host, lang);
        try { registerPlaceholders(core.placeholders()); }
        catch (RuntimeException failure) { getLogger().log(Level.WARNING, "Placeholders not registered", failure); }
        rankingsReady = true;
        applyRankings();
        registerCommands();
    }

    // ---- rankings paddock:race-records and paddock:courses-finished (1.19.0, Core 0.67.0) ----

    /** Set once the placeholders are registered at start; reloads before that do not offer rankings yet. */
    private boolean rankingsReady, rankingsRefused;

    /** Offers or removes the rankings after the switches were read; nothing at all on a Core older than 0.67.0. */
    void applyRankings() {
        if (core == null) return;
        Throwable refused = rankings(CoreApi.has("placeholder-rankings"), host, core::placeholders,
                on(Feature.RANKINGS) && on(Feature.RACES), () -> raceTracker == null ? null : raceTracker.races(),
                key -> lang == null ? key : lang.ref(key));
        if (refused != null && !rankingsRefused) {
            rankingsRefused = true;
            java.util.logging.Logger log = getLogger();
            if (log != null) log.warning("Rankings not offered: " + refused);
        }
    }

    /**
     * Declares (or removes) the rankings when Core has rankings. The class naming Core's ranking types is only loaded
     * inside this check. Returns the refusal (logged once by the caller), null when it worked or there was nothing to do.
     */
    static Throwable rankings(boolean coreHasRankings, org.bukkit.plugin.Plugin plugin,
                              java.util.function.Supplier<Vystorm.vystorm_core._advancedMethods.placeholderHandler.PlaceholderInterface> registry,
                              boolean on, java.util.function.Supplier<Races> races, java.util.function.UnaryOperator<String> ref) {
        if (!coreHasRankings) return null;
        try {
            PaddockRankings.apply(plugin, registry.get(), on, races, ref);
            return null;
        } catch (RuntimeException | LinkageError refused) {
            return refused;
        }
    }

    /** Register the tutorial in the Core menu when enabled. */
    void registerTutorial() {
        if (!getConfig().getBoolean(Feature.TUTORIAL.path, true)) return;
        try { core.registerTutorial(host); } catch (RuntimeException noTutorial) { getLogger().fine("Tutorial not registered: " + noTutorial); }
    }

    /** Every switch in /vadmin features with its one-line description in the admin's language. */
    static void declareSwitches(Vystorm.vystorm_core._uiMethods.settings.ConfigEditorInterface config, org.bukkit.plugin.Plugin plugin, Lang lang) {
        for (String key : List.of("call-disabled-worlds", "training-disabled-worlds"))
            config.label(plugin, key, lang.ref(key), lang.ref(key + "-desc"));
        for (Feature feature : Feature.values()) {
            config.feature(plugin, feature.path, lang.ref(feature.label()), lang.ref(feature.description()));
        }
    }

    /** Registers /paddock once; the subcommands of switched-off features stay out of help and tab completion (asked live). */
    private void registerCommands() {
        core.command().register(host, lang, commandSpec(this));
    }

    /** The namespace {@code paddock}: stable, ridden animal and races (server thread; empty while switched off). */
    void registerPlaceholders(Vystorm.vystorm_core._advancedMethods.placeholderHandler.PlaceholderInterface registry) {
        PaddockPlaceholders.register(registry, host, new PaddockPlaceholders.Source() {
            @Override public boolean on(Feature feature) { return PaddockPlugin.this.on(feature); }
            @Override public int slots(Player player) { return PaddockPlugin.this.slots(player); }
            @Override public int stored(UUID player) {
                try { return stable == null ? 0 : stable.list(player).size(); } catch (IOException unreadable) { return -1; }
            }
            @Override public Claims claims() { return claims; }
            @Override public Races races() { return raceTracker == null ? null : raceTracker.races(); }
        }, key -> lang == null ? key : lang.ref(key));
    }

    /** The YAML error of config.yml found by the last load ("line L, column C: ..."), null when it parsed. */
    private String configProblem;
    private boolean configLoaded;

    /**
     * Reads config.yml for start and reload. A file with a YAML error is left byte-identical and the error logged once;
     * false is returned so that a reload keeps the last good settings (Bukkit would hand back the jar defaults).
     */
    boolean readConfig() {
        configProblem = YamlCheck.problem(new java.io.File(getDataFolder(), "config.yml"));
        if (configProblem != null) {
            getLogger().severe("config.yml has a YAML error at " + configProblem + ". The file was left unchanged; "
                    + (configLoaded ? "the last working settings stay in use." : "features are inactive until repair.") + " Fix it and run /paddock reload.");
            return false;
        }
        reloadConfig();
        return true;
    }

    private void load() {
        if (!readConfig()) {
            if (!configLoaded) {
                switches = Feature.Switches.without(Feature.CLAIMS);
                autoClaim = false;
                claimFoals = false;
                protectEnvironment = true;
                raceTracker.configure(false, 10, 4, false, false);
                herdBook.configure(false, 120);
                claims.switches(false, false);
            }
            return;
        }
        configLoaded = true;
        Feature.Switches before = switches;
        switches = Feature.Switches.read(getConfig());
        if (lang != null) lang.reload();
        if (before == null || before.on(Feature.TUTORIAL) != switches.on(Feature.TUTORIAL)) {
            if (on(Feature.TUTORIAL)) registerTutorial();
            else if (before != null) {
                try { core.gui().unregisterMenu(host, "tutorial"); }
                catch (LinkageError olderCore) { getLogger().warning("This Core version needs a restart to hide the tutorial"); }
            }
        }
        autoClaim = on(Feature.AUTO_CLAIM);
        protectEnvironment = on(Feature.ENVIRONMENT);
        defaultSlots = Math.max(0, getConfig().getInt("stable-slots", 3));
        summonCooldownMillis = Math.max(0, getConfig().getInt("summon-cooldown-seconds", 10)) * 1000L;
        // stable-rest.enabled off: no healing, whatever stable-rest-minutes says
        stableRestMillis = restMillis(getConfig().getInt("stable-rest-minutes", 10), on(Feature.REST));
        reach = Math.clamp(getConfig().getDouble("reach", 6), 2, 32);
        mountOnSummon = on(Feature.MOUNT_ON_SUMMON);
        callAcrossWorlds = on(Feature.CALL_ACROSS_WORLDS);
        claimFoals = on(Feature.CLAIM_FOALS);
        claims.switches(on(Feature.TRUST), on(Feature.PETS));
        Set<String> worlds = new LinkedHashSet<>();
        for (String world : getConfig().getStringList("disabled-worlds")) worlds.add(world.toLowerCase(Locale.ROOT));
        disabledWorlds = Set.copyOf(worlds);
        callDisabledWorlds = worldRule("call-disabled-worlds");
        trainingDisabledWorlds = worldRule("training-disabled-worlds");
        training.configure();
        herdBook.configure(on(Feature.HERD), getConfig().getInt("herd-book.track-seconds", 120), getConfig().getInt("herd-book.max-animals", Herd.MAX));
        raceTracker.configure(on(Feature.RACES), getConfig().getInt("races.max-minutes", 10),
                getConfig().getDouble("races.default-radius", 4), on(Feature.RECORD_ANNOUNCEMENTS), on(Feature.CHECKPOINTS));
        raceTracker.recordsInChat(getConfig().getBoolean("races.announce-records-in-chat", false));
        if (before != null && before.on(Feature.BETTING) && !on(Feature.BETTING)) betsRefundAll();
        if (rankingsReady) applyRankings();   // rankings.enabled, races.enabled and claims.enabled apply without a restart
        // help and tab completion ask the switches live; only send online players their command list again
        if (before != null && !before.equals(switches)) {
            try { core.command().refresh(); }
            catch (RuntimeException failure) { getLogger().log(Level.WARNING, "Command list not sent again", failure); }
        }
    }

    public void onDisable() {
        if (panels != null) { panels.close(); panels = null; }
        betsRefundAll();
        if (herdBook != null) {
            // where the animals stand right now, so the herd book is current after a restart; on Folia a scan over all
            // worlds is not allowed from here, the chunk unloads at shutdown report the animals (EntitiesUnloadEvent)
            if (core == null || !core.tasks().regionThreaded())
                for (org.bukkit.World world : Bukkit.getWorlds())
                    for (AbstractHorse horse : world.getEntitiesByClass(AbstractHorse.class)) herdBook.seen(horse);
            herdBook.stop();
        }
        if (raceTracker != null) raceTracker.stop();
        if (training != null) training.close();
        if (tasks != null) { tasks.close(); tasks = null; }
    }

    /** Stable, herd book and races in the Vystorm Core main menu (/vmenu): panels, or chest menu entries if the panels cannot be registered. */
    private void registerMenus() {
        try {
            panels = new PaddockPanels(this, core.gui().panels(), stable, herdBook, raceTracker);
            return;
        } catch (RuntimeException | LinkageError failure) {
            getLogger().fine("Panels unavailable, using chest menus: " + failure);
        }
        try {
            var gui = core.gui();
            gui.registerMenu(host, "stable", lang.ref("herd-stable"), org.bukkit.Material.CHEST,
                    p -> p.hasPermission("vystormpaddock.use") && on(Feature.STABLE) && on(Feature.STABLE_MENU),
                    this::openStable, Vystorm.vystorm_core._uiMethods.menu.MenuCategory.CHARACTER.group(), lang.ref("vmenu-stable-desc"));
            gui.registerMenu(host, "herd", lang.ref("vmenu-herd"), org.bukkit.Material.LEAD, p -> p.hasPermission("vystormpaddock.use") && herdBook.enabled(),
                    herdBook::open, Vystorm.vystorm_core._uiMethods.menu.MenuCategory.CHARACTER.group(), lang.ref("vmenu-herd-desc"));
            gui.registerMenu(host, "races", lang.ref("vmenu-races"), org.bukkit.Material.GOLDEN_HORSE_ARMOR, p -> p.hasPermission("vystormpaddock.race") && raceTracker.enabled(),
                    raceTracker::open, Vystorm.vystorm_core._uiMethods.menu.MenuCategory.COMMUNITY.group(), lang.ref("vmenu-races-desc"));
        } catch (RuntimeException failure) {
            getLogger().fine("Main menu entries not available: " + failure);
        }
    }

    Lang lang() { return lang; }

    boolean openPanel(Player player, String name) {
        return panels != null && panels.open(player, name);
    }

    @EventHandler
    public void forgetPanelState(org.bukkit.event.player.PlayerQuitEvent event) {
        if (panels != null) panels.forget(event.getPlayer().getUniqueId());
    }

    Claims claims() { return claims; }
    HerdBook herdBook() { return herdBook; }
    AnimalTraining training() { return training; }
    private Set<String> worldRule(String key) {
        if (!getConfig().contains(key, true) || !getConfig().isList(key)) return disabledWorlds;
        return getConfig().getStringList(key).stream().map(s -> s.toLowerCase(Locale.ROOT)).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }
    boolean trainingWorld(org.bukkit.World world) { return !trainingDisabledWorlds.contains(world.getName().toLowerCase(Locale.ROOT)); }

    // ------------------------------------------------------------------ protection

    /**
     * The events shared with other Vystorm plugins go through Core's stages, so Core decides when they run: a claim
     * denies first (PROTECT), so no feature of another plugin acts on an animal the player may not touch; what only
     * follows the outcome (last ridden animal, death notice, training sessions and races ended by a teleport) runs in
     * OBSERVE. All of them are skipped while the event is cancelled, except the death notice, which never was.
     */
    void handleSharedEvents(EventStages stages) {
        stages.handle(host, EntityDamageByEntityEvent.class, EventStage.PROTECT, this::onDamage);
        stages.handle(host, EntityDamageEvent.class, EventStage.PROTECT, this::onEnvironment);
        stages.handle(host, EntityMountEvent.class, EventStage.PROTECT, this::onMount);
        stages.handle(host, EntityMountEvent.class, EventStage.OBSERVE, this::onMounted);
        stages.handle(host, PlayerInteractEntityEvent.class, EventStage.PROTECT, this::onInteract);
        stages.handle(host, PlayerLeashEntityEvent.class, EventStage.PROTECT, this::onLeash);
        stages.handle(host, org.bukkit.event.inventory.InventoryOpenEvent.class, EventStage.PROTECT, event -> {
            if (on(Feature.CLAIMS) && event.getInventory().getHolder() instanceof AbstractHorse horse && event.getPlayer() instanceof Player player
                    && (!claims.allowed(horse, player) || claims.ridingOnly(horse, player))
                    && flags().allowed(Key.ANIMAL_PROTECTION, player, horse.getLocation())) event.setCancelled(true);
        });
        stages.handle(host, EntityDeathEvent.class, EventStage.OBSERVE, true, this::onDeath);
        stages.handle(host, PlayerTeleportEvent.class, EventStage.OBSERVE, training::teleported);
        stages.handle(host, PlayerTeleportEvent.class, EventStage.OBSERVE, raceTracker::onTeleport);
        // Air clicks arrive cancelled; the horn call only reacts when the horn itself may be used.
        stages.handle(host, org.bukkit.event.player.PlayerInteractEvent.class, EventStage.OBSERVE, true, this::onHorn);
    }

    /**
     * Blowing a goat horn calls the animal you last rode, like {@code /paddock call} (1.24): the horn sounds as usual and
     * the animal comes. Silent when the player never rode an own animal, rides right now or the horn is cooling down.
     */
    void onHorn(org.bukkit.event.player.PlayerInteractEvent event) {
        if (!hornCall(event.getAction(), event.getItem() == null ? null : event.getItem().getType(),
                event.useItemInHand() != org.bukkit.event.Event.Result.DENY)) return;
        Player player = event.getPlayer();
        if (player.isInsideVehicle() || player.hasCooldown(org.bukkit.Material.GOAT_HORN)) return;
        if (!on(Feature.CLAIMS) || !on(Feature.CALL) || !on(Feature.CALL_HORN) || !player.hasPermission("vystormpaddock.use")) return;
        if (player.getPersistentDataContainer().get(LAST_RIDDEN, org.bukkit.persistence.PersistentDataType.STRING) == null) return;
        call(player);
    }

    /** A right-click with a goat horn that the game will play. */
    static boolean hornCall(org.bukkit.event.block.Action action, org.bukkit.Material item, boolean itemUsable) {
        return itemUsable && item == org.bukkit.Material.GOAT_HORN
                && (action == org.bukkit.event.block.Action.RIGHT_CLICK_AIR || action == org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK);
    }

    private static Player playerBehind(Entity damager) {
        if (damager instanceof Player player) return player;
        if (damager instanceof Projectile projectile && projectile.getShooter() instanceof Player shooter) return shooter;
        return null;
    }

    private void deny(Player player, Entity animal) {
        long now = System.currentTimeMillis();
        Long last = lastWarning.get(player.getUniqueId());
        if (last != null && now - last < 2000) return;
        lastWarning.put(player.getUniqueId(), now);
        core.compat().platform().sendActionBar(player, lang.component(player, "not-yours", "owner", claims.ownerName(animal)));
    }

    /** Stage PROTECT, registered in {@link #handleSharedEvents}. */
    public void onDamage(EntityDamageByEntityEvent event) {
        if (!on(Feature.CLAIMS)) return; // claims.enabled off: claimed animals are not protected
        if (!(event.getEntity() instanceof AbstractHorse horse) || !claims.claimed(horse)) return;
        Player attacker = playerBehind(event.getDamager());
        if (attacker != null && (!claims.allowed(horse, attacker) || claims.ridingOnly(horse, attacker)) && flags().allowed(Key.ANIMAL_PROTECTION, attacker, horse.getLocation())) {
            event.setCancelled(true);
            deny(attacker, horse);
        }
    }

    /** Stage PROTECT, registered in {@link #handleSharedEvents}. */
    public void onEnvironment(EntityDamageEvent event) {
        if (!protectEnvironment) return;
        if (event instanceof EntityDamageByEntityEvent hit && !(hit.getDamager() instanceof org.bukkit.entity.Mob
                || hit.getDamager() instanceof Projectile shot && shot.getShooter() instanceof org.bukkit.entity.Mob)) return;
        if (!(event.getEntity() instanceof AbstractHorse horse) || !claims.claimed(horse)) return;
        EntityDamageEvent.DamageCause cause = event.getCause();
        if (cause == EntityDamageEvent.DamageCause.VOID || cause == EntityDamageEvent.DamageCause.KILL) return;
        if (!flags().allowed(Key.ENVIRONMENT_PROTECTION, horse.getLocation())) return;
        event.setCancelled(true);
    }

    /** Stage PROTECT, registered in {@link #handleSharedEvents}. */
    public void onMount(EntityMountEvent event) {
        if (!on(Feature.CLAIMS)) return;
        if (!(event.getMount() instanceof AbstractHorse horse) || !(event.getEntity() instanceof Player player)) return;
        if (!claims.allowed(horse, player) && flags().allowed(Key.ANIMAL_PROTECTION, player, horse.getLocation())) {
            event.setCancelled(true);
            deny(player, horse);
        }
    }

    /** Stage OBSERVE, registered in {@link #handleSharedEvents}: the owner really sits on the animal, it is the last ridden one. */
    public void onMounted(EntityMountEvent event) {
        if (!(event.getMount() instanceof AbstractHorse horse) || !(event.getEntity() instanceof Player player)) return;
        if (player.getUniqueId().equals(claims.owner(horse))) player.getPersistentDataContainer().set(LAST_RIDDEN, org.bukkit.persistence.PersistentDataType.STRING, horse.getUniqueId().toString());
    }

    /** Stage PROTECT, registered in {@link #handleSharedEvents}. */
    public void onInteract(PlayerInteractEntityEvent event) {
        if (!on(Feature.CLAIMS)) return;
        if (!(event.getRightClicked() instanceof AbstractHorse horse)) return;
        Player player = event.getPlayer();
        if (claims.allowed(horse, player) && (!claims.ridingOnly(horse, player)
                || !player.isSneaking() && player.getInventory().getItem(event.getHand()).getType().isAir())) return;
        if (!flags().allowed(Key.ANIMAL_PROTECTION, event.getPlayer(), horse.getLocation())) return;
        event.setCancelled(true);
        deny(event.getPlayer(), horse);
    }

    /** Stage PROTECT, registered in {@link #handleSharedEvents}. */
    public void onLeash(PlayerLeashEntityEvent event) {
        if (!on(Feature.CLAIMS)) return;
        if (!(event.getEntity() instanceof AbstractHorse horse) || claims.allowed(horse, event.getPlayer()) && !claims.ridingOnly(horse, event.getPlayer())) return;
        if (!flags().allowed(Key.ANIMAL_PROTECTION, event.getPlayer(), horse.getLocation())) return;
        event.setCancelled(true);
        deny(event.getPlayer(), horse);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTame(EntityTameEvent event) {
        if (!autoClaim || !(event.getEntity() instanceof AbstractHorse horse) || !(event.getOwner() instanceof Player player)) return;
        if (!player.hasPermission("vystormpaddock.use") || claims.claimed(horse) || petsHandle(horse)) return;
        if (!flags().allowed(Key.AUTO_CLAIM, player, horse.getLocation())) return;
        claims.claim(horse, player);
        core.compat().platform().sendMessage(player, lang.component(player, "claimed", "name", name(player, horse)));
        herdBook.seen(horse);
    }

    /** Stage OBSERVE, registered in {@link #handleSharedEvents} for cancelled deaths too (as before). */
    public void onDeath(EntityDeathEvent event) {
        if (!(event.getEntity() instanceof AbstractHorse horse) || Claims.pet(horse)) return;
        UUID owner = claims.owner(horse);
        invalidateOffers(horse.getUniqueId());
        herdBook.forget(owner, horse.getUniqueId());
        if (!on(Feature.DEATH_NOTICES)) return; // death-notices.enabled off: no message
        Player player = owner == null ? null : Bukkit.getPlayer(owner);
        if (owner == null) return;
        Location at = horse.getLocation();
        Entity killer = horse.getKiller();
        if (killer == null && horse.getLastDamageCause() instanceof EntityDamageByEntityEvent hit) {
            Entity attacker = hit.getDamager();
            if (attacker instanceof Projectile projectile && projectile.getShooter() instanceof Entity shooter) killer = shooter;
            else if (attacker instanceof LivingEntity) killer = attacker;
        }
        if (player == null) {
            if (killer != null) core.message().inbox().send(host, owner, "died-killed", "name", name(horse), "player", killer.getName(), "place", coords(at), "world", at.getWorld().getName());
            else core.message().inbox().send(host, owner, "died-at", "name", name(horse), "place", coords(at), "world", at.getWorld().getName());
        } else if (killer != null)
            lang.send(player, "died-killed", "name", name(player, horse), "player", killer.getName(), "place", coords(at), "world", at.getWorld().getName());
        else lang.send(player, "died-at", "name", name(player, horse), "place", coords(at), "world", at.getWorld().getName());
    }

    /** Healing time in the stable: stable-rest-minutes, or none while stable-rest.enabled is off. */
    static long restMillis(int minutes, boolean on) { return on ? Math.max(0, minutes) * 60_000L : 0; }

    /** Block coordinates "x y z" for death notices. */
    static String coords(Location at) { return at.getBlockX() + " " + at.getBlockY() + " " + at.getBlockZ(); }

    // ------------------------------------------------------------------ helpers

    static String type(Entity entity) {
        String raw = entity.getType().name().toLowerCase(Locale.ROOT).replace('_', ' ');
        return Character.toUpperCase(raw.charAt(0)) + raw.substring(1);
    }

    static String name(Entity entity) {
        String custom = entity.getCustomName() == null ? null : net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(Vystorm.vystorm_core.compat.PlatformCompat.customName(entity));
        return custom != null && !custom.isBlank() ? custom : type(entity);
    }

    String name(Player viewer, Entity entity) {
        return entity.getCustomName() == null ? StableMenu.label(lang, viewer, entity.getType().name()) : name(entity);
    }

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

    private static double attribute(LivingEntity entity, Attribute attribute) {
        AttributeInstance instance = entity.getAttribute(attribute);
        return instance == null ? 0 : instance.getValue();
    }

    int breedingRating(AbstractHorse animal) {
        var server = core.compat().server();
        return rating(baseAttribute(animal, server.attribute("MOVEMENT_SPEED", "GENERIC_MOVEMENT_SPEED")),
                baseAttribute(animal, server.attribute("JUMP_STRENGTH", "GENERIC_JUMP_STRENGTH")),
                baseAttribute(animal, server.attribute("MAX_HEALTH", "GENERIC_MAX_HEALTH")));
    }

    private static double baseAttribute(LivingEntity entity, Attribute attribute) {
        AttributeInstance instance = entity.getAttribute(attribute);
        return instance == null ? 0 : instance.getBaseValue();
    }

    AbstractHorse target(Player player) {
        if (player.getVehicle() instanceof AbstractHorse riding) return riding;
        Entity looked = core.compat().gameplay().getTargetEntity(player, (int) Math.ceil(reach));
        return looked instanceof AbstractHorse horse ? horse : null;
    }

    int slots(Player player) {
        List<String> granted = new ArrayList<>();
        for (PermissionAttachmentInfo info : player.getEffectivePermissions())
            if (info.getValue() && info.getPermission().startsWith("vystormpaddock.slots.")) granted.add(info.getPermission());
        return Stable.slots(granted, defaultSlots);
    }

    private String stats(Player player, AbstractHorse horse) {
        return String.format(Locale.ROOT, lang.plain(player, "mount-stats"), horse.getHealth() / 2, attribute(horse, core.compat().server().attribute("MAX_HEALTH", "GENERIC_MAX_HEALTH")) / 2,
                blocksPerSecond(attribute(horse, core.compat().server().attribute("MOVEMENT_SPEED", "GENERIC_MOVEMENT_SPEED"))), jumpHeight(attribute(horse, core.compat().server().attribute("JUMP_STRENGTH", "GENERIC_JUMP_STRENGTH"))));
    }

    /** Vystorm Pets is installed and takes over this animal type on taming. */
    private boolean petsHandle(Entity entity) {
        return Claims.petsType(entity) && Bukkit.getPluginManager().isPluginEnabled("VystormPets");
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

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreed(org.bukkit.event.entity.EntityBreedEvent event) {
        if (!(event.getEntity() instanceof AbstractHorse foal) || !(event.getFather() instanceof AbstractHorse sire) || !(event.getMother() instanceof AbstractHorse dam)) return;
        if (on(Feature.BREEDING)) {
            claims.pedigree(foal, name(sire), name(dam), Math.max(claims.generation(sire), claims.generation(dam)));
            claims.parentIds(foal, sire.getUniqueId(), dam.getUniqueId());
        }
        if (!claimFoals || !(event.getBreeder() instanceof Player breeder) || petsHandle(foal)) return;
        if (breeder.getUniqueId().equals(claims.owner(sire)) && breeder.getUniqueId().equals(claims.owner(dam))) {
            if (!flags().allowed(Key.CLAIM_FOALS, foal.getLocation())) return;
            claims.claim(foal, breeder);
            herdBook.seen(foal);
            int score = breedingRating(foal);
            lang.send(breeder, "foal", "sire", name(breeder, sire), "dam", name(breeder, dam), "rating", Integer.toString(score));
        }
    }

    void rename(Player player, String[] args) {
        if (off(player, Feature.RENAME)) return;
        if (args.length < 2) { lang.send(player, "usage-rename"); return; }
        AbstractHorse horse = ownTarget(player);
        if (horse == null) return;
        if (Claims.pet(horse)) { lang.send(player, "pet-managed"); return; }
        String name = String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length)).trim();
        if (name.length() > 32) name = name.substring(0, 32);
        core.compat().platform().customName(horse, net.kyori.adventure.text.Component.text(name));
        horse.setCustomNameVisible(false);
        herdBook.seen(horse);
        lang.send(player, "renamed", "name", name);
    }

    /** Whistle: the animal you last rode comes to you if it is loaded (same world unless configured). */
    void call(Player player) {
        if (off(player, Feature.CALL)) return;
        if (!flags().allowedOrTell(Key.CALL_ANIMAL, player, player.getLocation())) return;
        String stored = player.getPersistentDataContainer().get(LAST_RIDDEN, org.bukkit.persistence.PersistentDataType.STRING);
        if (stored == null) { lang.send(player, "call-unknown"); return; }
        UUID id;
        try { id = UUID.fromString(stored); } catch (IllegalArgumentException invalid) { lang.send(player, "no-target"); return; }
        Entity entity = Bukkit.getEntity(id);
        if (entity == null) { lang.send(player, "call-unloaded", "id", id.toString()); return; }
        if (!(entity instanceof AbstractHorse horse) || !horse.isValid() || !player.getUniqueId().equals(claims.owner(horse))) { lang.send(player, "call-not-found"); return; }
        bringAnimal(player, horse);
    }

    /** Brings an owned, loaded animal to the player (/paddock call and the herd book). */
    void callAnimal(Player player, AbstractHorse horse) {
        if (off(player, Feature.CALL)) return;
        if (!flags().allowedOrTell(Key.CALL_ANIMAL, player, player.getLocation())) return;
        bringAnimal(player, horse);
    }

    private void bringAnimal(Player player, AbstractHorse horse) {
        if (Claims.pet(horse)) { lang.send(player, "pet-managed"); return; }
        if (!callAcrossWorlds && !horse.getWorld().equals(player.getWorld())) { lang.send(player, "call-other-world"); return; }
        if (callDisabledWorlds.contains(player.getWorld().getName().toLowerCase(Locale.ROOT))) { lang.send(player, "world-disabled"); return; }
        long now = System.currentTimeMillis();
        Long last = lastSummon.get(player.getUniqueId());
        if (last != null && now - last < summonCooldownMillis && !player.hasPermission("vystormpaddock.bypass")) {
            lang.send(player, "cooldown", "seconds", Long.toString((summonCooldownMillis - (now - last) + 999) / 1000));
            return;
        }
        if (!horse.getPassengers().isEmpty()) { lang.send(player, "mount-occupied"); return; }
        // the landing is searched next to the player (his thread); the animal itself is handled on its own thread,
        // which on Folia may be another region: the teleport then runs asynchronously through Core
        Location at = landing(player.getLocation(), horse, false);
        if (at == null) { lang.send(player, "no-landing"); return; }
        if (!onThread(this, horse, () -> moveCalledAnimal(player, horse, at, now))) lang.send(player, "call-not-found");
    }

    /** Runs on the animal's thread: moves it to the landing found next to the player. */
    private void moveCalledAnimal(Player player, AbstractHorse horse, Location at, long now) {
        if (!horse.getPassengers().isEmpty()) { lang.send(player, "mount-occupied"); return; }
        Entity leash = horse.isLeashed() ? horse.getLeashHolder() : null;
        teleport(horse, at).whenComplete((moved, failure) -> onThread(this, horse, () -> {
                    if (failure != null || !Boolean.TRUE.equals(moved)) {
                        if (leash != null && !horse.isLeashed()) horse.setLeashHolder(leash);
                        lang.send(player, "failed");
                        return;
                    }
                    if (horse.isLeashed()) horse.setLeashHolder(null);
                    onThread(this, player, () -> player.getWorld().playSound(player.getLocation(), Sound.ITEM_GOAT_HORN_SOUND_0, 0.8f, 1.4f));
                    lastSummon.put(player.getUniqueId(), now);
                    herdBook.seen(horse);
                    lang.send(player, "called", "name", name(player, horse));
                }));
    }

    /** Search loaded blocks close to the rider, checking the full footprint and headroom. */
    static Location landing(Location origin, Entity mount, boolean ridden) {
        return landing(origin, mount.getWidth(), mount.getHeight(), ridden, mount);
    }

    /** The same for an animal of {@code width} x {@code height}; {@code mount} itself never blocks the spot. */
    static Location landing(Location origin, double width, double mountHeight, boolean ridden, Entity mount) {
        org.bukkit.World world = origin.getWorld();
        double yaw = Math.toRadians(origin.getYaw());
        int frontX = (int) Math.round(-2 * Math.sin(yaw)), frontZ = (int) Math.round(2 * Math.cos(yaw));
        double half = Math.max(0.5, width / 2);
        int height = Math.max(1, (int) Math.ceil(mountHeight + (ridden ? 1.8 : 0)));
        for (int ring = 0; ring <= 3; ring++) for (int dx = -ring; dx <= ring; dx++) for (int dz = -ring; dz <= ring; dz++) {
            if (Math.max(Math.abs(dx), Math.abs(dz)) != ring) continue;
            double x = origin.getBlockX() + frontX + dx + 0.5, z = origin.getBlockZ() + frontZ + dz + 0.5;
            for (int dy : new int[]{0, 1, -1}) {
                int y = origin.getBlockY() + dy;
                if (y <= world.getMinHeight() || y + height > world.getMaxHeight()) continue;
                boolean safe = true;
                for (int bx = (int) Math.floor(x - half); safe && bx < x + half; bx++) {
                    for (int bz = (int) Math.floor(z - half); safe && bz < z + half; bz++) {
                        if (!world.isChunkLoaded(bx >> 4, bz >> 4)) { safe = false; break; }
                        var floor = world.getBlockAt(bx, y - 1, bz);
                        safe = floor.getType() != org.bukkit.Material.MAGMA_BLOCK
                                && floor.getBlockData().isFaceSturdy(org.bukkit.block.BlockFace.UP, org.bukkit.block.BlockSupport.FULL);
                        for (int h = 0; safe && h < height; h++) safe = world.getBlockAt(bx, y + h, bz).isEmpty();
                    }
                }
                Location candidate = new Location(world, x, y, z, origin.getYaw(), 0);
                if (safe && world.getNearbyEntities(new org.bukkit.util.BoundingBox(x - half, y, z - half, x + half, y + height, z + half),
                        other -> other instanceof LivingEntity && !other.equals(mount)).isEmpty() && world.getWorldBorder().isInside(candidate.clone().add(-half, 0, -half))
                        && world.getWorldBorder().isInside(candidate.clone().add(half, 0, half))) return candidate;
            }
        }
        return null;
    }

    /** Fallback size when no fresh animal of the kind can be made: large enough for every rideable animal (camel). */
    static final double[] LARGEST_MOUNT = {1.7, 2.4};

    /**
     * Width and height of an animal of {@code detached}'s kind, from a fresh one made at {@code origin} (never added
     * to the world): for a detached animal whose own state is not readable on this thread (Folia).
     */
    static double[] sizeOf(Location origin, Entity detached) {
        try {
            Class<? extends Entity> kind = detached.getType().getEntityClass();
            Entity probe = kind == null ? null : origin.getWorld().createEntity(origin, kind);
            if (probe != null) return new double[]{probe.getWidth(), probe.getHeight()};
        } catch (RuntimeException unknown) {
            // falls back to the largest mount below
        }
        return LARGEST_MOUNT.clone();
    }

    /**
     * Adds a detached animal that is not readable on this thread (Folia, stabled in another region) at {@code at}.
     * Core 0.88.0's spawnAt first asks the animal whether it is in a world, which Folia refuses there; the server's
     * own {@code Entity#spawnAt} (Paper, so every Folia server) moves it to {@code at} without reading it first.
     * Called by reflection: the method does not exist on Spigot, where this path is never taken.
     */
    static boolean spawnDetached(Entity entity, Location at) {
        if (!at.getWorld().isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) return false;
        try {
            return (boolean) Entity.class.getMethod("spawnAt", Location.class).invoke(entity, at);
        } catch (java.lang.reflect.InvocationTargetException failure) {
            if (failure.getCause() instanceof RuntimeException runtime) throw runtime;
            throw new IllegalStateException("spawnAt failed", failure.getCause());
        } catch (ReflectiveOperationException missing) {
            throw new IllegalStateException("This server cannot add a detached entity (Entity#spawnAt missing)", missing);
        }
    }

    private static boolean saddled(Entity entity) {
        return entity instanceof AbstractHorse horse && horse.getInventory().getSaddle() != null;
    }

    void openHub(Player player) {
        try { core.gui().hub().open(player, null); }
        catch (LinkageError olderCore) { core.gui().openDirectory(player, 0); }
    }

    boolean canTrain(Player player) {
        return on(Feature.TRAINING) && player.hasPermission("vystormpaddock.train") && player.getVehicle() instanceof AbstractHorse;
    }

    void openStable(Player player) {
        openStable(player, "", 0);
    }

    void openStable(Player player, String search, int page) {
        if (off(player, Feature.STABLE_MENU) || needs(player, Feature.STABLE)) return;
        openStable(player, search, page, StablePage.preferred(player));
    }

    void openStable(Player player, String search, int page, StablePage.Sort sort) {
        if (off(player, Feature.STABLE_MENU) || needs(player, Feature.STABLE)) return;
        if (!player.hasPermission("vystormpaddock.use")) { lang.send(player, "denied"); return; }
        try { showUnavailable(player); } catch (IOException failure) { lang.send(player, "failed"); return; }
        StablePage.remember(player, sort);
        if (panels != null && panels.openStable(player, search, page, sort)) return;
        openStableChest(player, search, page, sort);
    }

    void openStableChest(Player player, String search, int page, StablePage.Sort sort) {
        if (!player.hasPermission("vystormpaddock.use")) { lang.send(player, "denied"); return; }
        try {
            var inventory = StableMenu.build(core.compat().platform(), lang, player, stable.list(player.getUniqueId()), slots(player), search, page, sort);
            StableMenu.controls(this, player, inventory);
            player.openInventory(inventory);
        } catch (IOException failure) {
            getLogger().log(Level.WARNING, "Could not read stable of " + player.getName(), failure);
            lang.send(player, "failed");
        }
    }

    /** Called by the stable menu. */
    void summonNumber(Player player, int number) {
        summon(player, new String[]{"summon", Integer.toString(number)}, null, true);
    }

    void summonId(Player player, String id) {
        summon(player, new String[]{"summon"}, id, true);
    }

    /** /paddock herd: the herd book menu; /paddock herd stop ends the way-finder. */
    void herd(Player player, String[] args) {
        if (off(player, Feature.HERD)) return;
        if (args.length >= 2 && args[1].startsWith("track ")) {
            String problem = herdBook.act(player, args[1].substring(6), "track");
            if (problem != null) lang.send(player, problem);
            return;
        }
        if (args.length >= 2 && args[1].equalsIgnoreCase("stop")) {
            lang.send(player, herdBook.stopTracking(player) ? "herd-track-stopped" : "herd-not-tracking");
            return;
        }
        herdBook.open(player);
    }

    // ------------------------------------------------------------------ commands

    /**
     * {@code /paddock} as a Vystorm Core command tree: names, aliases, usage and help come from
     * {@code commands.paddock.*} in the language files ({@code /pferdekoppel rufen}, {@code /马场 召唤}); English always
     * works. {@code p} may be {@code null} in tests that only inspect names and help.
     */
    static CommandSpec commandSpec(PaddockPlugin p) {
        return CommandSpec.command("paddock")
                .aliases("stable")
                .executes(ctx -> { if (ctx.sender() instanceof org.bukkit.entity.Player player && player.hasPermission("vystormpaddock.use")) p.openStable(player); else ctx.sender().sendMessage("/paddock help"); })
                .sub("claim", s -> gate(s, p, Feature.CLAIMS).permission("vystormpaddock.use").playerOnly().executes(ctx -> p.claim(ctx.player())))
                .sub("release", s -> gate(s, p, Feature.CLAIMS).permission("vystormpaddock.use").playerOnly().executes(ctx -> p.release(ctx.player())))
                .sub("offer", s -> gate(s, p, Feature.TRADE).permission("vystormpaddock.trade").playerOnly().arg(Arg.playerName("player")).arg(Arg.word("price").optional().suggests(List.of("0", "10", "100")))
                        .executes(ctx -> p.offer(ctx.player(), ctx.get("player"), ctx.get("price"))))
                .sub("accept", s -> gate(s, p, Feature.TRADE).permission("vystormpaddock.trade").playerOnly().arg(offerArg(p)).executes(ctx -> p.accept(ctx.player(), ctx.get("offer"))))
                .sub("decline", s -> gate(s, p, Feature.TRADE).permission("vystormpaddock.trade").playerOnly().arg(offerArg(p)).executes(ctx -> p.decline(ctx.player(), ctx.get("offer"))))
                .sub("trust", s -> gate(s, p, Feature.TRUST).permission("vystormpaddock.use").playerOnly().arg(Arg.playerName("player"))
                        .executes(ctx -> p.trust(ctx.player(), new String[]{"trust", ctx.get("player")}, true)))
                .sub("untrust", s -> gate(s, p, Feature.TRUST).permission("vystormpaddock.use").playerOnly().arg(Arg.playerName("player"))
                        .arg(Arg.word("scope").optional().suggests(List.of("herd")))
                        .executes(ctx -> {
                            if ("herd".equalsIgnoreCase(ctx.get("scope"))) p.revokeHerd(ctx.player(), ctx.get("player"));
                            else p.trust(ctx.player(), new String[]{"untrust", ctx.get("player")}, false);
                        }))
                .sub("info", s -> gate(s, p, Feature.INFO).permission("vystormpaddock.use").playerOnly().executes(ctx -> p.info(ctx.player())))
                .sub("train",s->gate(s, p, Feature.TRAINING).permission("vystormpaddock.train").playerOnly().arg(Arg.word("exercise").optional().suggests((ctx,prefix)->List.of(ctx.valueName("ride"),ctx.valueName("jump"),ctx.valueName("status"),ctx.valueName("stop"))))
                        .executes(ctx->{String value=ctx.get("exercise");String translated=value==null?null:ctx.keyword(value,"ride","jump","status","stop");p.training.command(ctx.player(),translated==null?value:translated);}))
                .sub("compare", s -> gate(s, p, Feature.INFO).permission("vystormpaddock.use").playerOnly().executes(ctx -> p.compare(ctx.player())))
                .sub("rename", s -> gate(s, p, Feature.RENAME).permission("vystormpaddock.use").playerOnly().arg(Arg.greedy("name").suggests((ctx, prefix) -> {
                    var horse = p.target(ctx.player());
                    return horse == null ? List.of() : List.of(name(horse));
                }))
                        .executes(ctx -> p.rename(ctx.player(), new String[]{"rename", ctx.get("name")})))
                .sub("store", s -> gate(s, p, Feature.STABLE).permission("vystormpaddock.use").playerOnly()
                        .arg(Arg.word("capacity").optional().suggests(List.of("override")))
                        .executes(ctx -> { if ("override".equalsIgnoreCase(ctx.get("capacity"))) p.store(ctx.player(), null, true); else p.store(ctx.player()); }))
                .sub("list", s -> gate(s, p, Feature.STABLE).permission("vystormpaddock.use").playerOnly().executes(ctx -> p.list(ctx.player())))
                // stable and course are listed while their own switch is on, so that they can name the switch they need
                .sub("stable", s -> gate(s, p, Feature.STABLE_MENU).permission("vystormpaddock.use").playerOnly().arg(Arg.greedy("search").optional().suggests((ctx, prefix) -> p.stableSearch(ctx.player(), prefix)))
                        .executes(ctx -> {
                            if (ctx.get("search") == null) p.openStable(ctx.player());
                            else p.openStable(ctx.player(), ctx.get("search"), 0);
                        }))
                .sub("summon", s -> gate(s, p, Feature.STABLE).permission("vystormpaddock.use").playerOnly()
                        .arg(Arg.greedy("animal").optional().suggests((ctx, prefix) -> p.stableNames(ctx.player(), prefix)))
                        .executes(ctx -> {
                            String animal = ctx.get("animal");
                            p.summon(ctx.player(), animal == null ? new String[]{"summon"} : new String[]{"summon", animal});
                        }))
                .sub("call", s -> gate(s, p, Feature.CALL).permission("vystormpaddock.use").playerOnly().executes(ctx -> p.call(ctx.player())))
                .sub("herd", s -> gate(s, p, Feature.HERD).permission("vystormpaddock.use").playerOnly()
                        .arg(Arg.greedy("stop").optional().suggests((ctx, prefix) -> List.of(ctx.valueName("stop"))))
                        .executes(ctx -> {
                            String value = ctx.get("stop");
                            if (value != null && value.startsWith("track ")) p.herd(ctx.player(), new String[]{"herd", value});
                            else p.herd(ctx.player(), value != null && ctx.keyword(value, "stop") != null);
                        }))
                .sub("bet", s -> gate(s, p, Feature.BETTING).permission("vystormpaddock.bet").playerOnly()
                        .arg(Arg.word("rider").optional().suggests((ctx, prefix) -> p.eligibleRiders(ctx.player(), prefix))).arg(Arg.word("side").optional().suggests((ctx, prefix) -> List.of(p.lang.plain(ctx.player(), "bet.word-beat"), p.lang.plain(ctx.player(), "bet.word-miss")))).arg(Arg.word("amount").optional().suggests((ctx, prefix) -> betAmounts(p.getConfig().getDouble("betting.min", 10), p.getConfig().getDouble("betting.max", 1000), prefix)))
                        .executes(ctx -> p.bet(ctx.player(), ctx.get("rider"), ctx.get("side"), ctx.get("amount"))))
                .sub("race", s -> gate(s, p, Feature.RACES).permission("vystormpaddock.race").playerOnly()
                        .arg(Arg.greedy("course").optional().suggests((ctx, prefix) -> {
                            List<String> out = new ArrayList<>(p.courseNames(prefix, true));
                            if (prefix.startsWith("join ")) p.courseNames(prefix.substring(5), true).forEach(name -> out.add("join " + name));
                            else if ("join ".startsWith(prefix)) out.add("join ");
                            out.add(ctx.valueName("stop"));
                            return out;
                        }))
                        .executes(ctx -> p.race(ctx.player(), ctx.get("course"), ctx.keyword(ctx.get("course"), "stop") != null)))
                .sub("course", s -> gate(s, p, Feature.COURSES).permission("vystormpaddock.course").playerOnly()
                        .sub("create", c -> c.arg(Arg.word("course").suggests((ctx, prefix) -> {
                            String candidate = prefix.isEmpty() ? "Derby" : prefix;
                            return Races.NAME.matcher(candidate).matches() && !p.courseNames(candidate, false).stream().anyMatch(candidate::equalsIgnoreCase)
                                    ? List.of(candidate) : List.of();
                        })).arg(Arg.greedy("label").optional()).executes(ctx -> p.course(ctx.player(), "create", ctx.get("course"), ctx.get("label"))))
                        .sub("label", c -> c.arg(courseArg(p)).arg(Arg.greedy("label"))
                                .executes(ctx -> p.course(ctx.player(), "label", ctx.get("course"), ctx.get("label"))))
                        .sub("point", c -> c.arg(courseArg(p)).executes(ctx -> p.course(ctx.player(), "point", ctx.get("course"), null)))
                        .sub("undo", c -> c.arg(courseArg(p)).executes(ctx -> p.course(ctx.player(), "undo", ctx.get("course"), null)))
                        .sub("radius", c -> c.arg(courseArg(p)).arg(Arg.word("blocks").optional().suggests(List.of("2", "4", "6", "8")))
                                .executes(ctx -> p.course(ctx.player(), "radius", ctx.get("course"), ctx.get("blocks"))))
                        .sub("reset", c -> c.arg(courseArg(p)).arg(Arg.word("rider").optional()).executes(ctx -> p.course(ctx.player(), "reset", ctx.get("course"), ctx.get("rider"))))
                        .sub("delete", c -> c.arg(courseArg(p)).executes(ctx -> p.course(ctx.player(), "delete", ctx.get("course"), null))))
                .sub("alerts", s -> gate(s, p, Feature.RACES).playerOnly().arg(Arg.word("kind").suggests(List.of("records", "bets")))
                        .executes(ctx -> {
                            String kind = ctx.get("kind");
                            if ("records".equals(kind) || "bets".equals(kind)) p.toggleAlerts(ctx.player(), kind);
                            else p.lang.send(ctx.player(), "alerts-usage");
                        }))
                .sub("reload", s -> s.permission("vystormpaddock.admin").executes(ctx -> p.reload(ctx.sender())))
                .build();
    }

    /**
     * Keeps a subcommand out of help and tab completion while its switch (or claims.enabled) is off, asked at every
     * completion so a switch applies at once; it still answers the off message.
     */
    static CommandSpec.Builder gate(CommandSpec.Builder sub, PaddockPlugin p, Feature feature) {
        return p == null ? sub : sub.visibleWhen(() -> enabled(p, feature));
    }

    /** Tab completion for the stake of {@code /paddock bet}: the configured minimum and maximum, as the bet check applies them. */
    static List<String> betAmounts(double configMin, double configMax, String prefix) {
        double min = Math.max(0.01, configMin), max = Math.max(min, configMax);
        List<String> out = new ArrayList<>();
        for (double value : new double[]{min, max}) {
            String text = value == Math.rint(value) && Math.abs(value) < 1e12 ? Long.toString((long) value) : String.format(java.util.Locale.ROOT, "%.2f", value);
            if (!out.contains(text) && text.startsWith(prefix == null ? "" : prefix)) out.add(text);
        }
        return out;
    }

    private static Arg<String> offerArg(PaddockPlugin plugin) {
        return Arg.word("offer").optional().suggests((ctx, prefix) -> plugin.offers.peek(ctx.player().getUniqueId(), System.currentTimeMillis())
                .map(offer -> offer.id().toString()).filter(id -> id.startsWith(prefix)).stream().toList());
    }

    private static Arg<String> courseArg(PaddockPlugin p) {
        return Arg.word("course").suggests((ctx, prefix) -> p.courseNames(prefix, false));
    }

    void reload(CommandSender sender) {
        load();
        if (configProblem != null) { lang.send(sender, "config-broken", "file", "config.yml", "problem", configProblem); return; }
        if (raceTracker.races().broken()) { lang.send(sender, "config-broken", "file", "races.yml", "problem", raceTracker.races().problem()); return; }
        lang.send(sender, "reloaded");
    }

    /** Stable animals for tab completion. */
    List<String> stableNames(Player player, String prefix) {
        try { return Stable.completions(stable.list(player.getUniqueId()), prefix); }
        catch (IOException failure) { return List.of(); }
    }

    List<String> stableSearch(Player player, String prefix) {
        try {
            return stable.list(player.getUniqueId()).stream()
                    .flatMap(a -> java.util.stream.Stream.of(a.name(), StableMenu.label(lang, player, a.type()), a.type().toLowerCase(Locale.ROOT).replace('_', ' ')))
                    .distinct().filter(value -> value.regionMatches(true, 0, prefix, 0, prefix.length())).toList();
        } catch (IOException failure) { return List.of(); }
    }

    List<String> courseNames(String prefix, boolean onlyReady) { return raceTracker.courseNames(prefix, onlyReady); }

    /** {@code /paddock herd [stop]}: anything but the stop keyword opens the herd book, as before. */
    void herd(Player player, boolean stop) { herd(player, stop ? new String[]{"herd", "stop"} : new String[]{"herd"}); }

    /**
     * {@code /paddock race [COURSE|stop]}. English {@code stop} always stops; a localized stop word ({@code stopp}) stops
     * unless a course has exactly that name.
     */
    void race(Player player, String course, boolean stopKeyword) {
        if (course == null) { raceTracker.race(player, new String[]{"race"}); return; }
        boolean stop = stopKeyword && (course.equalsIgnoreCase("stop") || raceTracker.courseNames(course, false).stream().noneMatch(course::equalsIgnoreCase));
        raceTracker.race(player, new String[]{"race", stop ? "stop" : course});
    }

    /** {@code /paddock course <action> <course> [blocks]}; the use permission is still required, as before. */
    void course(Player player, String action, String course, String blocks) {
        if (!player.hasPermission("vystormpaddock.use")) { lang.send(player, "denied"); return; }
        raceTracker.course(player, blocks == null ? new String[]{"course", action, course} : new String[]{"course", action, course, blocks});
    }

    // ---- race betting ----

    private final RaceBets bets = new RaceBets();

    boolean betsEnabled() { return on(Feature.BETTING) && getConfig().getBoolean(Feature.BETTING.path, true) && economy() != null; }
    private double houseCut() { return Math.clamp(getConfig().getDouble("betting.house-cut", 0.05), 0, 0.5); }
    private static long best(Races.Course course, UUID rider) { Races.Time time = course.times().get(rider); return time == null ? -1 : time.millis(); }
    private String target(Player viewer, long best) { return best < 0 ? lang.plain(viewer, "bet.target-finish") : Races.time(best); }

    boolean canBet(Player player) {
        return player.hasPermission("vystormpaddock.bet") && on(Feature.RACES) && betsEnabled();
    }

    List<String> eligibleRiders(Player player, String prefix) {
        return eligibleBooks(player).stream().map(book -> book.riderName)
                .filter(name -> name.regionMatches(true, 0, prefix, 0, prefix.length())).toList();
    }

    private List<RaceBets.Book> eligibleBooks(Player player) {
        if (!canBet(player)) return List.of();
        int limit = Math.clamp(getConfig().getInt("betting.max-bets", 20), 1, 200);
        return bets.books().stream().filter(book -> bets.availability(book.rider, player.getUniqueId(), limit).equals("ok"))
                .filter(book -> {
                    Player rider = Bukkit.getPlayer(book.rider);
                    return rider != null && player.canSee(rider);
                }).sorted(java.util.Comparator.comparing(book -> book.riderName, String.CASE_INSENSITIVE_ORDER)).toList();
    }

    void openBets(Player player) {
        List<ChoiceMenu.Choice> choices = new ArrayList<>();
        for (RaceBets.Book book : eligibleBooks(player)) {
            choices.add(new ChoiceMenu.Choice(org.bukkit.Material.PLAYER_HEAD, book.riderName + " (" + book.course + ")",
                    () -> chooseSide(player, book)));
        }
        if (choices.isEmpty()) { lang.send(player, "bet.none-open"); return; }
        ChoiceMenu.open(this, player, lang.plain(player, "bet-menu"), choices, 0);
    }

    private void chooseSide(Player player, RaceBets.Book book) {
        List<ChoiceMenu.Choice> sides = new ArrayList<>();
        for (String side : List.of("beat", "miss")) {
            String label = lang.plain(player, "bet.side-" + side);
            sides.add(new ChoiceMenu.Choice(org.bukkit.Material.GOLD_INGOT, label, () -> chooseStake(player, book, side, label)));
        }
        ChoiceMenu.open(this, player, book.riderName, sides, 0);
    }

    private void chooseStake(Player player, RaceBets.Book book, String side, String label) {
        var amounts = betAmounts(getConfig().getDouble("betting.min", 10), getConfig().getDouble("betting.max", 1000), "");
        java.util.function.Consumer<String> confirmStake = amount -> confirm(player, lang.plain(player, "bet-check",
                "amount", amount, "rider", book.riderName, "side", label), () -> {
            if (!canBet(player) || bets.book(book.rider) != book) { lang.send(player, "selection-changed"); return; }
            bet(player, book.riderName, side, amount);
        });
        List<ChoiceMenu.Choice> choices = new ArrayList<>();
        for (String amount : amounts) choices.add(new ChoiceMenu.Choice(org.bukkit.Material.GOLD_NUGGET, amount, () -> confirmStake.accept(amount)));
        if (amounts.size() > 1) choices.add(new ChoiceMenu.Choice(org.bukkit.Material.NAME_TAG, lang.plain(player, "stake-menu"),
                () -> {
                    try {
                        core.dialogs().prompt(host, player, lang.ref("stake-menu"), lang.ref("stake-menu"), amounts.getFirst(),
                                confirmStake, () -> {}, Player::isOnline);
                    } catch (RuntimeException | LinkageError unavailable) {
                        lang.send(player, "bet.usage");
                        chooseStake(player, book, side, label);
                    }
                }));
        ChoiceMenu.open(this, player, lang.plain(player, "stake-menu"), choices, 0);
    }

    /** Rider entered a start circle: open the book and tell players nearby. */
    void betsOpened(Player rider, Races.Course course) {
        if (!betsEnabled()) return;
        RaceBets.Book previous = bets.book(rider.getUniqueId());
        if (previous != null && !previous.course.equals(course.name())) refundRace(rider.getUniqueId());
        bets.open(rider.getUniqueId(), rider.getName(), course.name());
        double radius = Math.clamp(getConfig().getDouble("betting.announce-radius", 48), 4, 512);
        long best = best(course, rider.getUniqueId());
        for (Player other : rider.getWorld().getPlayers())
            if (!other.equals(rider) && !muted(other, "bets") && other.hasPermission("vystormpaddock.bet") && other.getLocation().distanceSquared(rider.getLocation()) <= radius * radius)
                core.compat().platform().sendMessage(other, lang.component(other, "bet.open", "rider", rider.getName(), "course", course.name(), "target", target(other, best)));
    }

    static boolean muted(Player player, String kind) {
        return player.getPersistentDataContainer().has(new org.bukkit.NamespacedKey("vystormpaddock", "mute_" + kind), org.bukkit.persistence.PersistentDataType.BYTE);
    }

    private void toggleAlerts(Player player, String kind) {
        var key = new org.bukkit.NamespacedKey("vystormpaddock", "mute_" + kind);
        if (muted(player, kind)) player.getPersistentDataContainer().remove(key);
        else player.getPersistentDataContainer().set(key, org.bukkit.persistence.PersistentDataType.BYTE, (byte) 1);
        lang.send(player, "alerts-setting", "state", muted(player, kind) ? "✗" : "✓");
    }

    /** The run started: no more bets. */
    void betsLocked(Player rider, Races.Course course) {
        RaceBets.Book waiting = bets.book(rider.getUniqueId());
        if (waiting != null && !waiting.course.equals(course.name())) { refundRace(rider.getUniqueId()); return; }
        RaceBets.Book book = bets.lock(rider.getUniqueId(), best(course, rider.getUniqueId()));
        if (book == null) return;
        var economy = economy();
        String pool = economy == null ? String.valueOf(book.pool()) : economy.format(book.pool());
        lang.send(rider, "bet.closed-rider", "count", book.bets.size(), "pool", pool);
        for (RaceBets.Bet bet : book.bets) { Player p = Bukkit.getPlayer(bet.bettor()); if (p != null) lang.send(p, "bet.closed", "rider", book.riderName, "pool", pool); }
    }

    /** The run ended: {@code millis} &lt; 0 = cancelled or timed out. */
    void betsSettled(UUID rider, long millis) {
        RaceBets.Book book = bets.remove(rider);
        if (book == null) return;
        if (!book.locked) { refund(book, "bet.refund"); return; }
        RaceBets.Side winner = RaceBets.outcome(book.target, millis);
        Map<UUID, Double> pay = RaceBets.payouts(book.bets, winner, houseCut());
        logBets(book, millis, winner, pay);
        settle(book, pay, book.oneSided() ? "bet.returned" : "bet.won");
    }

    /** Writes every settled bet to data/bet-log.csv and tells admins online about bets that look arranged. Nothing is blocked. */
    private synchronized void logBets(RaceBets.Book book, long millis, RaceBets.Side winner, Map<UUID, Double> pay) {
        if (!getConfig().getBoolean(Feature.BET_LOG.path, true)) return;
        long now = System.currentTimeMillis();
        StringBuilder lines = new StringBuilder();
        List<String> alerts = new ArrayList<>();
        for (RaceBets.Bet bet : book.bets) {
            boolean party;
            try { party = core.parties().sameParty(book.rider, bet.bettor()); } catch (RuntimeException none) { party = false; }
            double payout = pay.getOrDefault(bet.bettor(), 0.0);
            String flag = payout > bet.amount() ? RaceBets.suspicion(bet, winner, millis, party) : "";
            lines.append(RaceBets.logLine(now, book, millis, winner, bet, payout, flag)).append(System.lineSeparator());
            if (!flag.isEmpty()) alerts.add(String.format(Locale.ROOT, "%s (%s): %.2f → %.2f (+%.2f)",
                    bet.name(), flag, bet.amount(), payout, payout - bet.amount()));
        }
        if (!alerts.isEmpty()) {
            String details = String.join(", ", alerts);
            getLogger().warning("Race bet review " + book.course + " / " + book.riderName + ": " + details);
            for (Player admin : Bukkit.getOnlinePlayers()) if (admin.hasPermission("vystormpaddock.admin"))
                lang.send(admin, "bet-review", "course", book.course, "rider", book.riderName, "details", details);
        }
        try {
            java.nio.file.Path file = getDataFolder().toPath().resolve("data").resolve("bet-log.csv");
            java.nio.file.Files.createDirectories(file.getParent());
            if (!java.nio.file.Files.exists(file)) lines.insert(0, "time,course,rider,target_ms,run_ms,winner,bettor,side,amount,payout,flag" + System.lineSeparator());
            java.nio.file.Files.writeString(file, lines, java.nio.charset.StandardCharsets.UTF_8, java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
        } catch (java.io.IOException failure) { getLogger().warning("bet-log.csv not written: " + failure.getMessage()); }
    }

    /** Rider left the start without starting (got off the horse, logged out). */
    void betsCancelled(UUID rider) {
        RaceBets.Book book = bets.book(rider);
        if (book != null && !book.locked) refund(bets.remove(rider), "bet.refund");
    }

    void notifyRaceEnd(UUID id, String course) {
        Player rider = Bukkit.getPlayer(id);
        if (rider != null) lang.send(rider, "race-cancelled", "course", course);
    }

    void refundRace(UUID rider) { refund(bets.remove(rider), "bet.returned"); }

    void refundBoundary(UUID rider) { refund(bets.remove(rider), "boundary-refund"); }

    void betsRefundAll() { for (RaceBets.Book book : bets.books()) refund(bets.remove(book.rider), "bet.returned"); }

    private void refund(RaceBets.Book book, String key) {
        if (book != null) settle(book, RaceBets.refunds(book.bets), key);
    }

    private Payments payments;

    private void paymentError(IOException failure) {
        payments = null;
        getLogger().log(Level.SEVERE, "Payments paused. Check payments.yml and Vault history before restarting.", failure);
    }

    private void settle(RaceBets.Book book, Map<UUID, Double> amounts, String receipt) {
        if (payments == null || book.bets.isEmpty()) return;
        try {
            payments.settle(book.rider, book.course, amounts, receipt);
            retryPayments(false);
        } catch (IOException failure) { paymentError(failure); }
    }

    private boolean paying;

    // synchronized: payouts may start on several riders' threads at once (Folia)
    synchronized void retryPayments(boolean remind) {
        if (paying || payments == null || payments.entries().isEmpty()) return;
        paying = true;
        try {
            var vault = economy();
            var provider = vault == null ? null : vault.economySnapshot();
            for (var item : payments.entries().entrySet()) {
                UUID ref = item.getKey();
                Payments.Entry row = item.getValue();
                if (row.state() == Payments.State.HELD) continue;
                if (row.state() == Payments.State.REVIEW || provider == null || !row.provider().equals(provider.economyName())) {
                    if (remind) getLogger().warning("Unresolved payment " + ref + " for " + row.player() + " (" + row.amount() + ", " + row.provider() + ", " + row.operation() + ")");
                    continue;
                }
                if (row.state() != Payments.State.CREDITED) {
                    payments.review(ref, "credit " + row.receipt());
                    if (row.amount() > 0 && !provider.deposit(Bukkit.getOfflinePlayer(row.player()), row.amount()).successful()) {
                        payments.state(ref, Payments.State.DUE);
                        if (remind) getLogger().warning("Vault refused payment " + ref + " for " + row.player());
                        continue;
                    }
                    payments.state(ref, Payments.State.CREDITED);
                }
                Player player = Bukkit.getPlayer(row.player());
                String rider = Bukkit.getOfflinePlayer(row.rider()).getName();
                Object[] values = {"rider", rider == null ? row.course() : rider, "amount", provider.format(row.amount()), "stake", provider.format(row.stake()), "course", row.course()};
                if (player == null) core.message().inbox().send(host, row.player(), row.receipt(), values);
                else lang.send(player, row.receipt(), values);
                payments.remove(ref);
            }
        } catch (IOException failure) { paymentError(failure); }
        catch (RuntimeException failure) { getLogger().log(Level.WARNING, "Payment processing interrupted. Check the retained references.", failure); }
        finally { paying = false; }
    }

    /** {@code /paddock bet [rider beat|miss amount]}: without arguments lists open books. */
    void bet(Player player, String riderName, String sideText, String amountText) {
        if (!on(Feature.BETTING) || !getConfig().getBoolean(Feature.BETTING.path, true)) { lang.send(player, "feature-off"); return; }
        if (needs(player, Feature.RACES)) return; // bets are placed on races
        if (riderName != null && !flags().allowedOrTell(Key.RACE_BETTING, player, player.getLocation())) return;
        var economy = economy();
        if (economy == null) { lang.send(player, "bet.no-economy"); return; }
        double cut = houseCut();
        if (riderName == null) {
            List<RaceBets.Book> open = bets.books().stream().filter(b -> !b.locked).toList();
            if (open.isEmpty()) { lang.send(player, "bet.none-open"); return; }
            for (RaceBets.Book b : open) {
                if (b.oneSided()) lang.send(player, "pool-refundable");
                lang.send(player, "bet.row", "rider", b.riderName, "course", b.course, "pool", economy.format(b.pool()),
                    "beat", String.format(java.util.Locale.ROOT, "%.2f", b.odds(RaceBets.Side.BEAT, cut)), "miss", String.format(java.util.Locale.ROOT, "%.2f", b.odds(RaceBets.Side.MISS, cut)));
            }
            return;
        }
        Player rider = Bukkit.getPlayerExact(riderName);
        RaceBets.Side side = sideText == null ? null : switch (sideText.toLowerCase(java.util.Locale.ROOT)) {
            case "beat", "win", "schlagen", "sieg" -> RaceBets.Side.BEAT;
            case "miss", "lose", "verfehlen", "niederlage" -> RaceBets.Side.MISS;
            default -> sideText.equalsIgnoreCase(lang.plain(player, "bet.word-beat")) ? RaceBets.Side.BEAT
                    : sideText.equalsIgnoreCase(lang.plain(player, "bet.word-miss")) ? RaceBets.Side.MISS : null;
        };
        double amount;
        try { amount = amountText == null ? Double.NaN : Double.parseDouble(amountText.replace(',', '.')); } catch (NumberFormatException bad) { amount = Double.NaN; }
        if (rider == null || side == null || Double.isNaN(amount)) { lang.send(player, "bet.usage"); return; }
        double min = Math.max(0.01, getConfig().getDouble("betting.min", 10)), max = Math.max(min, getConfig().getDouble("betting.max", 1000));
        String code = bets.check(rider.getUniqueId(), player.getUniqueId(), amount, min, max, Math.clamp(getConfig().getInt("betting.max-bets", 20), 1, 200));
        if (!code.equals("ok")) { lang.send(player, "bet.error-" + code, "rider", rider.getName(), "min", economy.format(min), "max", economy.format(max)); return; }
        if (payments == null) { lang.send(player, "failed"); return; }
        var bound = economy.economySnapshot();
        if (!bound.has(player, amount)) { lang.send(player, "bet.error-money"); return; }
        try {
            UUID ref = payments.prepare(player.getUniqueId(), rider.getUniqueId(), bets.book(rider.getUniqueId()).course, amount, bound.economyName());
            if (!bound.withdraw(player, amount).successful()) {
                payments.remove(ref);
                lang.send(player, "bet.error-money");
                return;
            }
            payments.held(ref);
        } catch (IOException failure) { paymentError(failure); lang.send(player, "failed"); return; }
        bets.place(rider.getUniqueId(), new RaceBets.Bet(player.getUniqueId(), player.getName(), side, amount));
        RaceBets.Book book = bets.book(rider.getUniqueId());
        if (book.oneSided()) lang.send(player, "pool-refundable");
        lang.send(player, "bet.placed", "amount", economy.format(amount), "rider", rider.getName(), "side", lang.plain(player, side == RaceBets.Side.BEAT ? "bet.side-beat" : "bet.side-miss"),
                "odds", String.format(java.util.Locale.ROOT, "%.2f", book.odds(side, cut)));
    }

    // ---- animal trade ----

    private final TradeOffers offers = new TradeOffers();

    boolean tradeEnabled() { return on(Feature.TRADE) && getConfig().getBoolean(Feature.TRADE.path, true); }

    boolean hasEconomy() { return economy() != null; }

    private Vystorm.vystorm_core._integrations.vault.VaultInterface economy() {
        try { var vault = core.vault(); return vault != null && vault.isEconomyAvailable() ? vault : null; }
        catch (RuntimeException | LinkageError none) { return null; }
    }

    /** {@code /paddock offer <player> [price]}: offers the animal you look at or ride to another player. */
    void offer(Player seller, String buyerName, String priceText) {
        if (!tradeEnabled()) { lang.send(seller, "feature-off"); return; }
        AbstractHorse horse = ownTarget(seller);
        if (horse == null) return;
        if (!seller.getUniqueId().equals(claims.owner(horse))) { lang.send(seller, "trade.not-owner"); return; }
        Player buyer = buyerName == null ? null : Bukkit.getPlayerExact(buyerName);
        if (buyer == null || !seller.canSee(buyer)) { lang.send(seller, "trade.buyer-offline", "player", buyerName == null ? "?" : buyerName); return; }
        if (Claims.pet(horse)) { lang.send(seller, "pet-managed"); return; }
        if (!buyer.hasPermission("vystormpaddock.trade")) { lang.send(seller, "trade-permission", "player", buyer.getName()); return; }
        if (buyer.equals(seller)) { lang.send(seller, "trade.self"); return; }
        if (!buyer.hasPermission("vystormpaddock.use")) { lang.send(seller, "trade.buyer-no-permission", "player", buyer.getName()); return; }
        Double price = TradeOffers.price(priceText);
        if (price == null) { lang.send(seller, "trade.bad-price"); return; }
        var economy = economy();
        if (price > 0 && economy == null) { lang.send(seller, "trade.no-economy"); return; }
        int seconds = Math.clamp(getConfig().getInt("trade.offer-seconds", 120), 15, 3600);
        var offer = new TradeOffers.Offer(seller.getUniqueId(), seller.getName(), buyer.getUniqueId(), horse.getUniqueId(), name(horse), price,
                System.currentTimeMillis() + seconds * 1000L);
        offers.put(offer);
        String shown = price > 0 ? economy.format(price) : lang.plain(buyer, "trade.free");
        lang.send(seller, "trade.offered", "name", name(seller, horse), "player", buyer.getName(), "price", price > 0 ? economy.format(price) : lang.plain(seller, "trade.free"));
        core.compat().platform().sendMessage(buyer, lang.component(buyer, "trade.incoming", "player", seller.getName(), "name", name(buyer, horse),
                "type", StableMenu.label(lang, buyer, horse.getType().name()), "price", shown, "seconds", seconds)
                .append(net.kyori.adventure.text.Component.space())
                .append(lang.component(buyer, "trade.accept-button").clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand("/paddock accept " + offer.id())))
                .append(net.kyori.adventure.text.Component.space())
                .append(lang.component(buyer, "trade.decline-button").clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand("/paddock decline " + offer.id()))));
    }

    /** {@code /paddock accept}: takes the open offer, pays the price through Vault and moves the claim. */
    void accept(Player buyer) { accept(buyer, null); }

    void accept(Player buyer, String id) {
        if (!tradeEnabled()) { lang.send(buyer, "feature-off"); return; }
        if (!buyer.hasPermission("vystormpaddock.use") || !buyer.hasPermission("vystormpaddock.trade")) { lang.send(buyer, "denied"); return; }
        long now = System.currentTimeMillis();
        var open = offers.peek(buyer.getUniqueId(), now).filter(o -> id == null || o.id().toString().equals(id));
        if (open.isEmpty()) { lang.send(buyer, id == null ? "trade.none" : "offer-stale"); return; }
        TradeOffers.Offer offer = open.get();
        org.bukkit.entity.Entity entity = Bukkit.getEntity(offer.animal());
        if (!(entity instanceof AbstractHorse horse) || !horse.isValid() || !offer.seller().equals(claims.owner(horse))) { offers.take(buyer.getUniqueId(), now, id); lang.send(buyer, "trade.gone", "name", offer.animalName()); return; }
        if (Claims.pet(horse)) { offers.take(buyer.getUniqueId(), now, id); lang.send(buyer, "pet-managed"); return; }
        UUID paidSale = null;
        if (offer.price() > 0) {
            var economy = economy();
            if (economy == null) { lang.send(buyer, "trade.no-economy"); return; }
            var bound = economy.economySnapshot();
            if (!bound.has(buyer, offer.price())) { lang.send(buyer, "trade.too-poor", "price", bound.format(offer.price())); return; }
            if (payments == null) { lang.send(buyer, "failed"); return; }
            try {
                UUID ref = payments.prepare(buyer.getUniqueId(), offer.seller(), offer.animalName(), offer.price(), bound.economyName());
                if (offers.take(buyer.getUniqueId(), System.currentTimeMillis(), offer.id().toString()).isEmpty()) {
                    payments.remove(ref);
                    lang.send(buyer, "offer-stale");
                    return;
                }
                if (!bound.withdraw(buyer, offer.price()).successful()) {
                    offers.restore(offer);
                    payments.remove(ref);
                    lang.send(buyer, "trade.payment-failed");
                    return;
                }
                payments.review(ref, "pay seller for " + offer.animal());
                if (!bound.deposit(Bukkit.getOfflinePlayer(offer.seller()), offer.price()).successful()) {
                    payments.tradeRefund(ref);
                    payments.review(ref, "refund buyer for " + offer.animal());
                    if (!bound.deposit(buyer, offer.price()).successful()) {
                        payments.tradeRefund(ref);
                        lang.send(buyer, "payment-pending", "id", ref.toString());
                        getLogger().severe("Animal sale refund pending: " + ref);
                    } else {
                        offers.restore(offer);
                        payments.remove(ref);
                        lang.send(buyer, "trade.payment-failed");
                    }
                    return;
                }
                paidSale = ref;
            } catch (IOException failure) { paymentError(failure); lang.send(buyer, "failed"); return; }
        }
        horse.setOwner(buyer);
        claims.claim(horse, buyer);
        if (paidSale != null) {
            try { payments.remove(paidSale); } catch (IOException failure) { paymentError(failure); }
        }
        herdBook.forget(offer.seller(), horse.getUniqueId());
        herdBook.seen(horse);
        offers.take(buyer.getUniqueId(), now, offer.id().toString());
        invalidateOffers(horse.getUniqueId());
        String price = offer.price() > 0 && economy() != null ? economy().format(offer.price()) : lang.plain(buyer, "trade.free");
        lang.send(buyer, "trade.bought", "name", offer.animalName(), "player", offer.sellerName(), "price", price);
        Location at = horse.getLocation();
        core.compat().platform().sendMessage(buyer, lang.component(buyer, "trade-location", "world", at.getWorld().getName(), "place", coords(at))
                .clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand("/paddock herd track " + horse.getUniqueId())));
        Player seller = Bukkit.getPlayer(offer.seller());
        if (seller != null) lang.send(seller, "trade.sold", "name", offer.animalName(), "player", buyer.getName(), "price", price);
        else core.message().inbox().send(host, offer.seller(), "trade.sold-inbox", "name", offer.animalName(), "player", buyer.getName(), "price", price);
    }

    private void invalidateOffers(UUID animal) {
        for (TradeOffers.Offer offer : offers.forgetAnimal(animal)) {
            if (offer.until() < System.currentTimeMillis()) continue;
            Player buyer = Bukkit.getPlayer(offer.buyer());
            if (buyer != null) lang.send(buyer, "trade.gone", "name", offer.animalName());
        }
    }

    void decline(Player buyer) { decline(buyer, null); }

    void decline(Player buyer, String id) {
        if (!tradeEnabled()) { lang.send(buyer, "feature-off"); return; }
        var open = offers.take(buyer.getUniqueId(), System.currentTimeMillis(), id);
        if (open.isEmpty()) { lang.send(buyer, id == null ? "trade.none" : "offer-stale"); return; }
        lang.send(buyer, "trade.declined", "name", open.get().animalName());
        Player seller = Bukkit.getPlayer(open.get().seller());
        if (seller != null) lang.send(seller, "trade.declined-seller", "name", open.get().animalName(), "player", buyer.getName());
    }

    @org.bukkit.event.EventHandler
    public void forgetOffers(org.bukkit.event.player.PlayerQuitEvent event) { offers.forget(event.getPlayer().getUniqueId()); }

    private AbstractHorse ownTarget(Player player) {
        AbstractHorse horse = target(player);
        if (horse == null) { lang.send(player, "no-target"); return null; }
        UUID owner = claims.owner(horse);
        if (owner == null) { lang.send(player, "not-claimed"); return null; }
        if (!owner.equals(player.getUniqueId()) && !player.hasPermission("vystormpaddock.bypass")) {
            lang.send(player, "not-yours", "owner", claims.ownerName(horse));
            return null;
        }
        return horse;
    }

    void claim(Player player) {
        if (off(player, Feature.CLAIMS)) return;
        AbstractHorse horse = target(player);
        if (horse == null) { lang.send(player, "no-target"); return; }
        if (Claims.pet(horse)) { lang.send(player, "pet-managed"); return; }
        if (claims.claimed(horse)) {
            if (claims.owner(horse).equals(player.getUniqueId())) lang.send(player, "already-yours");
            else lang.send(player, "not-yours", "owner", claims.ownerName(horse));
            return;
        }
        if (!horse.isTamed() || core.compat().platform().getOwnerUniqueId(horse) != null && !core.compat().platform().getOwnerUniqueId(horse).equals(player.getUniqueId())) {
            lang.send(player, "tame-first");
            return;
        }
        claims.claim(horse, player);
        lang.send(player, "claimed", "name", name(player, horse));
        herdBook.seen(horse);
    }

    void release(Player player) {
        if (off(player, Feature.CLAIMS)) return;
        AbstractHorse horse = ownTarget(player);
        if (horse == null) return;
        UUID owner = claims.owner(horse);
        confirm(player, lang.plain(player, "release-check", "name", name(player, horse)), () -> {
            if (off(player, Feature.CLAIMS) || !player.hasPermission("vystormpaddock.use")) return;
            AbstractHorse current = ownTarget(player);
            if (current == null || !horse.getUniqueId().equals(current.getUniqueId()) || !owner.equals(claims.owner(current))) {
                lang.send(player, "selection-changed");
                return;
            }
            invalidateOffers(current.getUniqueId());
            herdBook.forget(owner, current.getUniqueId());
            claims.release(current);
            lang.send(player, "released", "name", name(player, current));
        });
    }

    void confirm(Player player, String message, Runnable apply) {
        try {
            core.dialogs().confirm(host, player, lang.ref("confirm-title"), message, apply, () -> {}, Player::isOnline);
        } catch (RuntimeException | LinkageError unavailable) {
            ChoiceMenu.open(this, player, lang.plain(player, "confirm-title"), List.of(
                    new ChoiceMenu.Choice(org.bukkit.Material.LIME_DYE, message, apply),
                    new ChoiceMenu.Choice(org.bukkit.Material.BARRIER, lang.plain(player, "riders-close-item"), player::closeInventory)), 0);
        }
    }

    void revokeHerd(Player owner, String name) {
        if (off(owner, Feature.TRUST)) return;
        OfflinePlayer other = core.compat().platform().getOfflinePlayerIfCached(name);
        if (other == null) { lang.send(owner, "unknown-player", "player", name); return; }
        confirm(owner, lang.plain(owner, "revoke-herd", "player", name), () -> {
            if (!owner.hasPermission("vystormpaddock.use") || off(owner, Feature.TRUST)) return;
            try {
                claims.revokeAll(owner.getUniqueId(), other.getUniqueId());
                lang.send(owner, "untrusted", "player", name, "name", lang.plain(owner, "vmenu-herd"));
            } catch (IOException failure) { getLogger().log(Level.WARNING, "Could not revoke herd access", failure); lang.send(owner, "failed"); }
        });
    }

    void trust(Player player, String[] args, boolean add) {
        if (off(player, Feature.TRUST)) return;
        if (args.length < 2) { lang.send(player, "usage-trust"); return; }
        AbstractHorse horse = ownTarget(player);
        if (horse == null) return;
        Msg msg = trustByName(horse, args[1], add);
        lang.send(player, msg.key(), msg.args());
    }

    /**
     * An answer of the trust actions (1.20.0): the language key with its placeholder pairs. The command sends it as the
     * chat line, the trusted riders menu shows it as its status, so both run the same code.
     */
    record Msg(boolean ok, String key, Object... args) {}

    /** {@code /paddock trust|untrust NAME} for a horse already checked: the name must be a player who joined before. */
    Msg trustByName(AbstractHorse horse, String name, boolean add) {
        OfflinePlayer other = core.compat().platform().getOfflinePlayerIfCached(name);
        if (other == null) return new Msg(false, "unknown-player", "player", name);
        return trustMsg(horse, other.getUniqueId(), other.getName() == null ? name : other.getName(), add);
    }

    /** Adds or removes one trusted rider of a horse whose owner (or a bypass admin) was checked by the caller. */
    Msg trustMsg(AbstractHorse horse, UUID other, String otherName, boolean add) {
        Set<UUID> trusted = claims.trusted(horse);
        boolean newGrant = !trusted.contains(other);
        if (add) trusted.add(other);
        else trusted.remove(other);
        if (!add || newGrant) claims.setRidingGrant(horse, other, add);
        claims.trusted(horse, trusted);
        return new Msg(true, add ? "trusted" : "untrusted", "player", otherName, "name", name(horse));
    }

    /** Trusted riders may be changed now: claims.enabled and trust.enabled on, permission vystormpaddock.use. */
    boolean ridersAllowed(Player player) {
        return isEnabled() && player.isOnline() && on(Feature.TRUST) && player.hasPermission("vystormpaddock.use");
    }

    /**
     * The loaded horse of a herd book or menu id that the player owns (or may manage with vystormpaddock.bypass), else
     * null; the same ownership rule as the looked-at horse of {@code /paddock trust}. The id comes back from the client.
     */
    AbstractHorse ownedHorse(Player player, String id) {
        UUID uuid;
        try { uuid = UUID.fromString(id == null ? "" : id); } catch (IllegalArgumentException bad) { return null; }
        if (!(Bukkit.getEntity(uuid) instanceof AbstractHorse horse) || !horse.isValid()) return null;
        UUID owner = claims.owner(horse);
        if (owner == null || !owner.equals(player.getUniqueId()) && !player.hasPermission("vystormpaddock.bypass")) return null;
        return horse;
    }

    /** The horse a player's trusted riders menu was last opened for (the chest of a Core before 0.71.0 gets no argument). */
    private final Map<UUID, String> riderTargets = new java.util.concurrent.ConcurrentHashMap<>();

    final Map<UUID, Integer> riderPages = new java.util.concurrent.ConcurrentHashMap<>();

    String riderTarget(Player player) { return riderTargets.getOrDefault(player.getUniqueId(), ""); }

    /** Opens the trusted riders menu of a horse: as a screen when the player can get one, else as the chest. */
    void openRiders(Player player, String horseId) {
        if (!ridersAllowed(player)) { lang.send(player, on(Feature.TRUST) ? "denied" : "feature-off"); return; }
        if (!horseId.equals(riderTargets.put(player.getUniqueId(), horseId))) riderPages.remove(player.getUniqueId());
        if (panels != null && panels.openRiders(player, horseId)) return;
        RidersChest.open(this, player, horseId);
    }

    @EventHandler
    public void forgetRiderTarget(org.bukkit.event.player.PlayerQuitEvent event) {
        riderTargets.remove(event.getPlayer().getUniqueId());
        riderPages.remove(event.getPlayer().getUniqueId());
    }

    /** "Trust a player" without the player picker: a typed name in a Core text prompt, then the riders menu again. */
    void promptRider(Player player, String horseId) {
        try {
            if (InventoryCompat.top(player.getOpenInventory()).getHolder() instanceof RidersChest) player.closeInventory();
            core.dialogs().prompt(host, player, lang.ref("riders-prompt-title"), lang.ref("riders-prompt"), "",
                    text -> {
                        if (!text.isBlank()) {
                            AbstractHorse horse = ridersAllowed(player) ? ownedHorse(player, horseId) : null;
                            Msg msg = horse == null ? new Msg(false, "riders-not-loaded") : trustByName(horse, text.strip(), true);
                            lang.send(player, msg.key(), msg.args());
                        }
                        if (player.isOnline()) openRiders(player, horseId);
                    },
                    () -> { if (player.isOnline()) openRiders(player, horseId); }, Player::isOnline);
        } catch (RuntimeException | LinkageError noDialog) {
            // Core 0.65.0 to 0.66.1 on Spigot and Paper 1.20.6 cannot show the prompt: name the command instead
            getLogger().fine("Text prompt not available: " + noDialog);
            lang.send(player, "riders-prompt-failed");
        }
    }

    API core() { return core; }

    void compare(Player player) {
        if (off(player, Feature.INFO)) return;
        HorseComparison.show(core.compat(), player, lang, (int) Math.ceil(reach), on(Feature.BREEDING) ? claims : null);
    }

    void info(Player player) {
        if (off(player, Feature.INFO)) return;
        AbstractHorse horse = target(player);
        if (horse == null) { lang.send(player, "no-target"); return; }
        String owner = claims.claimed(horse) ? claims.ownerName(horse) : "-";
        List<String> names = new ArrayList<>();
        for (UUID id : claims.trusted(horse)) {
            String trustedName = Bukkit.getOfflinePlayer(id).getName();
            String grant = claims.ridingOnly(horse, id) ? "ride-rights" : "legacy-rights";
            names.add((trustedName == null ? id.toString().substring(0, 8) : trustedName) + " (" + lang.plain(player, grant) + ")");
        }
        lang.send(player, "info", "name", name(player, horse), "owner", owner, "trusted", names.isEmpty() ? "-" : String.join(", ", names), "stats", stats(player, horse));
        String[] parents = claims.parents(horse);
        if (on(Feature.BREEDING)) lang.send(player, "info-breeding", "rating", Integer.toString(breedingRating(horse)),
                "sire", parents == null ? "-" : parents[0], "dam", parents == null ? "-" : parents[1], "generation", Integer.toString(claims.generation(horse)));
    }

    void store(Player player) { store(player, null); }

    boolean store(Player player, UUID expected) { return store(player, expected, false); }

    private boolean store(Player player, UUID expected, boolean overrideOffline) {
        if (off(player, Feature.STABLE)) return false;
        if (!flags().allowedOrTell(Key.STABLE_STORE, player, player.getLocation())) return false;
        if (!player.hasPermission("vystormpaddock.use")) { lang.send(player, "denied"); return false; }
        AbstractHorse horse = ownTarget(player);
        if (horse == null) return false;
        if (expected != null && !expected.equals(horse.getUniqueId())) { lang.send(player, "selection-changed"); return false; }
        if (Claims.pet(horse)) { lang.send(player, "pet-managed"); return false; }
        UUID owner = claims.owner(horse);
        try {
            List<Stable.Stored> animals = stable.list(owner);
            Player ownerOnline = Bukkit.getPlayer(owner);
            boolean offline = ownerOnline == null && !owner.equals(player.getUniqueId());
            if (offline && (!overrideOffline || !player.hasPermission("vystormpaddock.bypass"))) {
                lang.send(player, "offline-capacity");
                return false;
            }
            int limit = offline ? Math.max(defaultSlots, animals.size() + 1) : slots(ownerOnline != null ? ownerOnline : player);
            if (animals.size() >= limit) { lang.send(player, "stable-full", "max", Integer.toString(limit)); return false; }
            List<Entity> passengers = horse.getPassengers();
            if (passengers.stream().anyMatch(passenger -> !passenger.equals(player))) { lang.send(player, "mount-occupied"); return false; }
            Entity leash = horse.isLeashed() ? horse.getLeashHolder() : null;
            try {
                horse.eject();
                if (!horse.getPassengers().isEmpty()) throw new IOException("Could not dismount before storage");
                if (leash != null && !horse.setLeashHolder(null)) throw new IOException("Could not detach leash before storage");
                byte[] data = core.compat().storage().serializeEntity(horse);
                animals.add(new Stable.Stored(UUID.randomUUID().toString().substring(0, 8), name(horse), horse.getType().name(), System.currentTimeMillis(), data, horse.getCustomName() == null));
                stable.save(owner, animals);
            } catch (IOException | RuntimeException failure) {
                for (Entity passenger : passengers) if (!horse.getPassengers().contains(passenger)) horse.addPassenger(passenger);
                if (leash != null) horse.setLeashHolder(leash);
                throw failure;
            }
            Location at = horse.getLocation();
            horse.remove();
            invalidateOffers(horse.getUniqueId());
            if (offline) getLogger().info("Offline stable capacity override by " + player.getUniqueId() + " for " + owner + ", animal " + horse.getUniqueId());
            herdBook.forget(owner, horse.getUniqueId());
            at.getWorld().playSound(at, Sound.ENTITY_HORSE_GALLOP, 0.8f, 1.1f);
            lang.send(player, "stored", "name", name(player, horse), "count", Integer.toString(animals.size()), "max", Integer.toString(limit));
            return true;
        } catch (IOException | RuntimeException failure) {
            getLogger().log(Level.WARNING, "Could not store animal for " + player.getName(), failure);
            lang.send(player, "failed");
            return false;
        }
    }

    private void showUnavailable(Player player) throws IOException {
        for (String item : stable.unavailable(player.getUniqueId())) lang.send(player, "stable-unavailable", "id", item);
    }

    void list(Player player) {
        if (off(player, Feature.STABLE)) return;
        try {
            List<Stable.Stored> animals = stable.list(player.getUniqueId());
            showUnavailable(player);
            lang.send(player, "list-header", "count", Integer.toString(animals.size()), "max", Integer.toString(slots(player)));
            for (int i = 0; i < animals.size(); i++) {
                Stable.Stored animal = animals.get(i);
                core.compat().platform().sendMessage(player, lang.component(player, "list-entry", "number", Integer.toString(i + 1), "name", StableMenu.name(lang, player, animal),
                                "type", animal.type().toLowerCase(Locale.ROOT).replace('_', ' '))
                        .clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand("/paddock summon --id " + animal.id()))
                        .hoverEvent(net.kyori.adventure.text.event.HoverEvent.showText(lang.component(player, "list-hover", "name", StableMenu.name(lang, player, animal)))));
            }
            if (animals.isEmpty()) lang.send(player, "list-empty");
        } catch (IOException failure) {
            getLogger().log(Level.WARNING, "Could not read stable of " + player.getName(), failure);
            lang.send(player, "failed");
        }
    }

    void summon(Player player, String[] args) {
        summon(player, args, null, false);
    }

    private void summon(Player player, String[] args, String id, boolean fromMenu) {
        if (off(player, Feature.STABLE)) return;
        if (!flags().allowedOrTell(Key.STABLE_SUMMON, player, player.getLocation())) return;
        if (!player.hasPermission("vystormpaddock.use")) { lang.send(player, "denied"); return; }
        if (id == null && args.length < 2) {
            // no argument: a single stabled animal comes right away, several open the stable menu
            try {
                List<Stable.Stored> animals = stable.list(player.getUniqueId());
                if (animals.isEmpty()) { lang.send(player, "list-empty"); return; }
                if (animals.size() > 1) { if (on(Feature.STABLE_MENU)) openStable(player); else list(player); return; }
                args = new String[]{"summon", "1"};
            } catch (IOException failure) {
                getLogger().log(Level.WARNING, "Could not read stable of " + player.getName(), failure);
                lang.send(player, "failed");
                return;
            }
        }
        if (disabledWorlds.contains(player.getWorld().getName().toLowerCase(Locale.ROOT))) { lang.send(player, "world-disabled"); return; }
        long now = System.currentTimeMillis();
        Long last = lastSummon.get(player.getUniqueId());
        if (last != null && now - last < summonCooldownMillis && !player.hasPermission("vystormpaddock.bypass")) {
            lang.send(player, "cooldown", "seconds", Long.toString((summonCooldownMillis - (now - last) + 999) / 1000));
            return;
        }
        try {
            List<Stable.Stored> animals = stable.list(player.getUniqueId());
            Stable.Stored chosen = id == null ? Stable.find(animals, String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length)))
                    : Stable.byId(animals, id);
            if (chosen == null) {
                String query = id == null ? String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length)) : "";
                if (id == null && Stable.named(animals, query).size() > 1) {
                    if (on(Feature.STABLE_MENU)) openStable(player, query, 0); else list(player);
                } else lang.send(player, "not-in-stable");
                return;
            }
            // Reject incompatible entity data before removing the stored animal (e.g. after a server downgrade).
            Entity entity = core.compat().storage().deserializeEntity(chosen.data(), player.getWorld());
            // Folia: the detached animal still stands where it was stabled, maybe in another region, so its state can
            // only be read once it is spawned here. Until then a fresh animal of its kind gives the size, and the
            // saddle is checked after the spawn. Elsewhere (Paper, Spigot) the entity is always readable here.
            boolean readable = core.tasks().owns(entity);
            boolean ride = mountOnSummon && entity instanceof AbstractHorse && (!readable || saddled(entity));
            Location at;
            if (readable) at = landing(player.getLocation(), entity, ride);
            else {
                double[] size = sizeOf(player.getLocation(), entity);
                at = landing(player.getLocation(), size[0], size[1], ride, entity);
                // an unsaddled animal does not need the rider's headroom: try again without it, mount only with room
                if (at == null && ride) { at = landing(player.getLocation(), size[0], size[1], false, entity); ride = false; }
            }
            if (at == null) { lang.send(player, "no-landing"); return; }
            Location spawnAt = at;
            if (!stable.release(player.getUniqueId(), animals, chosen,
                    () -> readable ? core.compat().storage().spawnAt(entity, spawnAt) : spawnDetached(entity, spawnAt),
                    // not owned here (Folia) means it never moved to the landing spot: it is not in the world
                    () -> core.tasks().owns(entity) && entity.isInWorld())) {
                lang.send(player, "failed");
                return;
            }
            if (fromMenu) player.closeInventory();
            lastSummon.put(player.getUniqueId(), now);
            at.getWorld().playSound(at, Sound.ENTITY_HORSE_AMBIENT, 1f, 1f);
            if (entity instanceof AbstractHorse back) herdBook.seen(back);
            if (ride && !readable) ride = saddled(entity); // spawned here: its state is readable now
            if (ride) entity.addPassenger(player);
            at.getWorld().spawnParticle(org.bukkit.Particle.CLOUD, at.clone().add(0, 0.8, 0), 12, 0.4, 0.4, 0.4, 0.02);
            double healed = 0;
            if (entity instanceof org.bukkit.entity.LivingEntity living && !living.isDead()) {
                double max = attribute(living, core.compat().server().attribute("MAX_HEALTH", "GENERIC_MAX_HEALTH")), before = living.getHealth();
                double after = restedHealth(before, max, now - chosen.storedAt(), stableRestMillis);
                if (after > before) { living.setHealth(after); healed = after - before; }
            }
            if (healed >= 1) lang.send(player, "summoned-healed", "name", StableMenu.name(lang, player, chosen), "hearts", String.format(Locale.ROOT, "%.1f", healed / 2));
            else lang.send(player, "summoned", "name", StableMenu.name(lang, player, chosen));
        } catch (IOException | RuntimeException failure) {
            getLogger().log(Level.WARNING, "Could not summon animal for " + player.getName(), failure);
            lang.send(player, "failed");
        }
    }
}
