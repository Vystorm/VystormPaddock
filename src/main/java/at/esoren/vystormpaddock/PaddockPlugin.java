package at.esoren.vystormpaddock;

import Vystorm.vystorm_core.API;
import Vystorm.vystorm_core.CoreApi;
import Vystorm.vystorm_core._coreMethods.eventRegulator.EventStage;
import Vystorm.vystorm_core._coreMethods.eventRegulator.EventStages;
import Vystorm.vystorm_core.lang.Lang;
import at.esoren.vystormpaddock.PaddockFlags.Key;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.Location;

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
    private PaddockSetup setupPart;
    /** The PaddockSetup part, made on first use (also on a Mockito mock in tests). */
    private PaddockSetup setup() { PaddockSetup part = setupPart; if (part == null) setupPart = part = new PaddockSetup(this); return part; }
    private void load() { setup().load(); }
    void applyRankings() { setup().applyRankings(); }
    void registerPlaceholders(Vystorm.vystorm_core._advancedMethods.placeholderHandler.PlaceholderInterface registry) { setup().registerPlaceholders(registry); }
    boolean readConfig() { return setup().readConfig(); }
    void registerTutorial() { setup().registerTutorial(); }

    private PaddockMenus menusPart;
    /** The PaddockMenus part, made on first use (also on a Mockito mock in tests). */
    private PaddockMenus menus() { PaddockMenus part = menusPart; if (part == null) menusPart = part = new PaddockMenus(this); return part; }
    private void registerMenus() { menus().registerMenus(); }
    void rename(Player player, String[] args) { menus().rename(player, args); }
    Msg rename(Player player, AbstractHorse horse, String text) { return menus().rename(player, horse, text); }
    void openHub(Player player) { menus().openHub(player); }
    boolean canCall(Player player) { return menus().canCall(player); }
    boolean canRace(Player player) { return menus().canRace(player); }
    RaceTracker raceTracker() { return menus().raceTracker(); }
    boolean canTrain(Player player) { return menus().canTrain(player); }
    void openStable(Player player) { menus().openStable(player); }
    void openStable(Player player, String search, int page) { menus().openStable(player, search, page); }
    void openStable(Player player, String search, int page, StablePage.Sort sort) { menus().openStable(player, search, page, sort); }
    void openStableChest(Player player, String search, int page, StablePage.Sort sort) { menus().openStableChest(player, search, page, sort); }
    void summonNumber(Player player, int number) { menus().summonNumber(player, number); }
    void summonId(Player player, String id) { menus().summonId(player, id); }
    void herd(Player player, String[] args) { menus().herd(player, args); }
    void herd(Player player, boolean stop) { menus().herd(player, stop); }
    void stopTracking(Player player) { menus().stopTracking(player); }
    void reload(CommandSender sender) { menus().reload(sender); }
    List<String> stableNames(Player player, String prefix) { return menus().stableNames(player, prefix); }
    List<String> stableSearch(Player player, String prefix) { return menus().stableSearch(player, prefix); }
    List<String> courseNames(String prefix, boolean onlyReady) { return menus().courseNames(prefix, onlyReady); }
    void race(Player player, String course, boolean stopKeyword) { menus().race(player, course, stopKeyword); }
    void course(Player player, String action, String course, String blocks) { menus().course(player, action, course, blocks); }

    private PaddockCalls callsPart;
    /** The PaddockCalls part, made on first use (also on a Mockito mock in tests). */
    private PaddockCalls calls() { PaddockCalls part = callsPart; if (part == null) callsPart = part = new PaddockCalls(this); return part; }
    void call(Player player) { calls().call(player); }
    void callAnimal(Player player, AbstractHorse horse) { calls().callAnimal(player, horse); }

    private PaddockOwners ownersPart;
    /** The PaddockOwners part, made on first use (also on a Mockito mock in tests). */
    private PaddockOwners owners() { PaddockOwners part = ownersPart; if (part == null) ownersPart = part = new PaddockOwners(this); return part; }
    AbstractHorse near(Player player, String id) { return owners().near(player, id); }
    void claim(Player player) { owners().claim(player); }
    Msg claim(Player player, AbstractHorse horse) { return owners().claim(player, horse); }
    void release(Player player) { owners().release(player); }
    Msg release(Player player, AbstractHorse horse) { return owners().release(player, horse); }
    void confirm(Player player, String message, Runnable apply) { owners().confirm(player, message, apply); }
    void revokeHerd(Player owner, String name) { owners().revokeHerd(owner, name); }
    void revokeHerd(Player owner, UUID other, String name) { owners().revokeHerd(owner, other, name); }
    void trust(Player player, String[] args, boolean add) { owners().trust(player, args, add); }
    Msg trustMsg(AbstractHorse horse, UUID other, String otherName, boolean add) { return owners().trustMsg(horse, other, otherName, add); }
    boolean ridersAllowed(Player player) { return owners().ridersAllowed(player); }
    AbstractHorse ownedHorse(Player player, String id) { return owners().ownedHorse(player, id); }
    String riderTarget(Player player) { return owners().riderTarget(player); }
    void openRiders(Player player, String horseId) { owners().openRiders(player, horseId); }
    void promptRider(Player player, String horseId) { owners().promptRider(player, horseId); }
    void openAnimal(Player player, String id) { owners().openAnimal(player, id); }
    void promptName(Player player, String id) { owners().promptName(player, id); }
    private void prompt(Player player, String title, String question, String initial, java.util.function.Consumer<String> submit) { owners().prompt(player, title, question, initial, submit); }
    boolean canCompare(Player player) { return owners().canCompare(player); }
    List<String[]> facts(Player player, AbstractHorse horse) { return owners().facts(player, horse); }
    void compare(Player player) { owners().compare(player); }
    void info(Player player) { owners().info(player); }
    void store(Player player) { owners().store(player); }
    boolean store(Player player, UUID expected) { return owners().store(player, expected); }
    private boolean store(Player player, UUID expected, boolean overrideOffline) { return owners().store(player, expected, overrideOffline); }
    void list(Player player) { owners().list(player); }
    void summon(Player player, String[] args) { owners().summon(player, args); }
    private void summon(Player player, String[] args, String id, boolean fromMenu) { owners().summon(player, args, id, fromMenu); }

    private PaddockTrade tradePart;
    /** The PaddockTrade part, made on first use (also on a Mockito mock in tests). */
    private PaddockTrade trade() { PaddockTrade part = tradePart; if (part == null) tradePart = part = new PaddockTrade(this); return part; }
    boolean tradeEnabled() { return trade().tradeEnabled(); }
    boolean hasEconomy() { return trade().hasEconomy(); }
    void offer(Player seller, String buyerName, String priceText) { trade().offer(seller, buyerName, priceText); }
    Msg offer(Player seller, AbstractHorse horse, String buyerName, String priceText) { return trade().offer(seller, horse, buyerName, priceText); }
    TradeOffers.Offer openOffer(Player buyer) { return trade().openOffer(buyer); }
    String offerText(Player buyer, TradeOffers.Offer offer) { return trade().offerText(buyer, offer); }
    void acceptAsked(Player buyer, String id) { trade().acceptAsked(buyer, id); }
    String buyCheck(Player buyer, TradeOffers.Offer offer) { return trade().buyCheck(buyer, offer); }
    void accept(Player buyer) { trade().accept(buyer); }
    void accept(Player buyer, String id) { trade().accept(buyer, id); }
    void decline(Player buyer) { trade().decline(buyer); }
    void decline(Player buyer, String id) { trade().decline(buyer, id); }
    void promptPrice(Player seller, String id, String buyer) { trade().promptPrice(seller, id, buyer); }

    private PaddockBets betsPart;
    /** The PaddockBets part, made on first use (also on a Mockito mock in tests). */
    private PaddockBets bets() { PaddockBets part = betsPart; if (part == null) betsPart = part = new PaddockBets(this); return part; }
    boolean canBet(Player player) { return bets().canBet(player); }
    List<String> eligibleRiders(Player player, String prefix) { return bets().eligibleRiders(player, prefix); }
    void openBets(Player player) { bets().openBets(player); }
    void betsOpened(Player rider, Races.Course course) { bets().betsOpened(rider, course); }
    Msg toggleAlerts(Player player, String kind) { return bets().toggleAlerts(player, kind); }
    String alertState(Player player, String kind) { return bets().alertState(player, kind); }
    void betsLocked(Player rider, Races.Course course) { bets().betsLocked(rider, course); }
    void betsSettled(UUID rider, long millis) { bets().betsSettled(rider, millis); }
    void betsCancelled(UUID rider) { bets().betsCancelled(rider); }
    void notifyRaceEnd(UUID id, String course) { bets().notifyRaceEnd(id, course); }
    void refundRace(UUID rider) { bets().refundRace(rider); }
    void refundBoundary(UUID rider) { bets().refundBoundary(rider); }
    void retryPayments(boolean remind) { bets().retryPayments(remind); }
    void bet(Player player, String riderName, String sideText, String amountText) { bets().bet(player, riderName, sideText, amountText); }

    final JavaPlugin host;

    PaddockPlugin(JavaPlugin host) { this.host = host; }

    org.bukkit.configuration.file.FileConfiguration getConfig() { return host.getConfig(); }
    java.io.File getDataFolder() { return host.getDataFolder(); }
    java.util.logging.Logger getLogger() { return host.getLogger(); }
    boolean isEnabled() { return host.isEnabled(); }
    void reloadConfig() { host.reloadConfig(); }

    /** The Core hub; set first thing in onEnable. */
    API core;
    Lang lang;
    private PaddockFlags flags;

    PaddockFlags flags() { return flags == null ? PaddockFlags.NONE : flags; }
    Claims claims;
    Stable stable;
    HerdBook herdBook;
    RaceTracker raceTracker;
    PaddockPanels panels;
    AnimalTraining training;
    boolean autoClaim = true;
    boolean protectEnvironment = false;
    int defaultSlots = 3;
    long summonCooldownMillis = 10_000;
    long stableRestMillis = 600_000;
    double reach = 6;
    Set<String> disabledWorlds = Set.of(), callDisabledWorlds = Set.of(), trainingDisabledWorlds = Set.of();
    final Map<UUID, Long> lastSummon = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<UUID, Long> lastWarning = new java.util.concurrent.ConcurrentHashMap<>();
    /** Plugin-wide tasks (menu clicks one tick later, animal calls); on Folia on the thread of the player or animal. */
    Vystorm.vystorm_core.schedule.TaskGroup tasks;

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
    static final org.bukkit.NamespacedKey LAST_RIDDEN = new org.bukkit.NamespacedKey("vystormpaddock", "last_ridden");
    boolean mountOnSummon = true, callAcrossWorlds = false, claimFoals = true;
    /** Minimum Vystorm Core: placeholders through api.placeholders(). */
    static final String MIN_CORE = PaddockBootstrap.MIN_CORE;
    /** Every feature switch as read in load(); null (= defaults) until then and in tests that build the plugin by hand. */
    Feature.Switches switches;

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
        if (Vystorm.vystorm_core.CoreApi.has("region-members")) try {
            claims.regions = new RegionTrustLink(core.offers());
            core.offers().uses(host, Vystorm.vystorm_core.offer.RegionMembers.CONTRACT, lang.ref(Feature.REGION_MEMBERS.description()), () -> on(Feature.REGION_MEMBERS));
        } catch (RuntimeException | LinkageError failure) { getLogger().warning("Area members are not trusted automatically: " + failure); }
        stable = new Stable(getDataFolder().toPath().resolve("stables"), getLogger(), core.data().files());
        herdBook = new HerdBook(this, core, new Herd(getDataFolder().toPath().resolve("herd"), core.data().files()));
        training = new AnimalTraining(this, core.compat());
        raceTracker = new RaceTracker(this, core, new Races(getDataFolder().toPath().resolve("races.yml"), core.data().files()));
        try {
            payments = new Payments(getDataFolder().toPath().resolve("payments.yml"), core.data().files());
            payments.recover();
        } catch (IOException failure) { bets().paymentError(failure); }
        setup().load();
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
        menus().registerMenus();
        core.settings().config().register(host, "config.yml", setup()::load);
        declareSwitches(core.settings().config(), host, lang);
        try { registerPlaceholders(core.placeholders()); }
        catch (RuntimeException failure) { getLogger().log(Level.WARNING, "Placeholders not registered", failure); }
        rankingsReady = true;
        applyRankings();
        registerCommands();
    }

    // ---- rankings paddock:race-records and paddock:courses-finished (1.19.0, Core 0.67.0) ----

    /** Set once the placeholders are registered at start; reloads before that do not offer rankings yet. */
    boolean rankingsReady, rankingsRefused;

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
        core.command().register(host, lang, PaddockCommands.commandSpec(this));
    }

    /** The YAML error of config.yml found by the last load ("line L, column C: ..."), null when it parsed. */
    String configProblem;
    boolean configLoaded;

    /**
     * Whether an open inventory is one of this plugin's chest menus (stable, riders' chest, choices, herd book, race
     * tracker or any later one): its holder is a class of this plugin.
     */
    static boolean ownMenu(Object holder) {
        return holder != null && holder.getClass().getName().startsWith("at.esoren.vystormpaddock.");
    }

    /** Closes this plugin's chest menus, so no icon can be taken out of a menu whose clicks nobody handles any more. */
    void closeMenus() {
        var inventory = core == null ? null : core.compat().inventory();
        if (inventory == null) return;
        for (Player player : java.util.List.copyOf(host.getServer().getOnlinePlayers())) {
            if (Vystorm.vystorm_core.schedule.TaskGroup.regionThreaded() && !Vystorm.vystorm_core.schedule.TaskGroup.owns(player)) continue;   // Folia: players are kicked before plugins stop
            try { if (ownMenu(inventory.top(player.getOpenInventory()).getHolder())) player.closeInventory(); }
            catch (RuntimeException failure) { host.getLogger().fine("Menu of " + player.getName() + " could not close: " + failure); }
        }
    }

    public void onDisable() {
        closeMenus();
        if (panels != null) { panels.close(); panels = null; }
        bets().betsRefundAll();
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
        stages.handle(host, org.bukkit.event.entity.EntityTeleportEvent.class, EventStage.OBSERVE, training::teleport);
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
        trade().invalidateOffers(horse.getUniqueId());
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
            if (killer != null) core.message().inbox().send(host, owner, "died-killed", "name", AnimalFacts.name(horse), "player", killer.getName(), "place", AnimalFacts.coords(at), "world", at.getWorld().getName());
            else core.message().inbox().send(host, owner, "died-at", "name", AnimalFacts.name(horse), "place", AnimalFacts.coords(at), "world", at.getWorld().getName());
        } else if (killer != null)
            lang.send(player, "died-killed", "name", name(player, horse), "player", killer.getName(), "place", AnimalFacts.coords(at), "world", at.getWorld().getName());
        else lang.send(player, "died-at", "name", name(player, horse), "place", AnimalFacts.coords(at), "world", at.getWorld().getName());
    }

    // ------------------------------------------------------------------ helpers

    String name(Player viewer, Entity entity) {
        return entity.getCustomName() == null ? StableMenu.label(lang, viewer, entity.getType().name()) : AnimalFacts.name(entity);
    }

    int breedingRating(AbstractHorse animal) {
        var server = core.compat().server();
        return HorseMath.rating(AnimalFacts.baseAttribute(animal, server.attribute("MOVEMENT_SPEED", "GENERIC_MOVEMENT_SPEED")),
                AnimalFacts.baseAttribute(animal, server.attribute("JUMP_STRENGTH", "GENERIC_JUMP_STRENGTH")),
                AnimalFacts.baseAttribute(animal, server.attribute("MAX_HEALTH", "GENERIC_MAX_HEALTH")));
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
        return String.format(Locale.ROOT, lang.plain(player, "mount-stats"), horse.getHealth() / 2, AnimalFacts.attribute(horse, core.compat().server().attribute("MAX_HEALTH", "GENERIC_MAX_HEALTH")) / 2,
                HorseMath.blocksPerSecond(AnimalFacts.attribute(horse, core.compat().server().attribute("MOVEMENT_SPEED", "GENERIC_MOVEMENT_SPEED"))), HorseMath.jumpHeight(AnimalFacts.attribute(horse, core.compat().server().attribute("JUMP_STRENGTH", "GENERIC_JUMP_STRENGTH"))));
    }

    /** Vystorm Pets is installed and takes over this animal type on taming. */
    private boolean petsHandle(Entity entity) {
        return Claims.petsType(entity) && Bukkit.getPluginManager().isPluginEnabled("VystormPets");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreed(org.bukkit.event.entity.EntityBreedEvent event) {
        if (!(event.getEntity() instanceof AbstractHorse foal) || !(event.getFather() instanceof AbstractHorse sire) || !(event.getMother() instanceof AbstractHorse dam)) return;
        if (on(Feature.BREEDING)) {
            claims.pedigree(foal, AnimalFacts.name(sire), AnimalFacts.name(dam), Math.max(claims.generation(sire), claims.generation(dam)));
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

    // ---- race betting ----

    final RaceBets bets = new RaceBets();

    private String target(Player viewer, long best) { return best < 0 ? lang.plain(viewer, "bet.target-finish") : Races.time(best); }

    Payments payments;

    boolean paying;

    // ---- animal trade ----

    final TradeOffers offers = new TradeOffers();

    @org.bukkit.event.EventHandler
    public void forgetOffers(org.bukkit.event.player.PlayerQuitEvent event) { offers.forget(event.getPlayer().getUniqueId()); }

    private AbstractHorse ownTarget(Player player) {
        AbstractHorse horse = target(player);
        if (horse == null) { lang.send(player, "no-target"); return null; }
        Msg denied = notOwned(player, horse);
        if (denied != null) { tell(player, denied); return null; }
        return horse;
    }

    /** Why the player may not manage this animal, null when they may (owner, or vystormpaddock.bypass). */
    private Msg notOwned(Player player, AbstractHorse horse) {
        UUID owner = claims.owner(horse);
        if (owner == null) return new Msg(false, "not-claimed");
        if (!owner.equals(player.getUniqueId()) && !player.hasPermission("vystormpaddock.bypass"))
            return new Msg(false, "not-yours", "owner", claims.ownerName(horse));
        return null;
    }

    void tell(Player player, Msg msg) { lang.send(player, msg.key(), msg.args()); }

    /** The horse a player's trusted riders menu was last opened for (the chest of a Core before 0.71.0 gets no argument). */
    final Map<UUID, String> riderTargets = new java.util.concurrent.ConcurrentHashMap<>();

    final Map<UUID, Integer> riderPages = new java.util.concurrent.ConcurrentHashMap<>();

    @EventHandler
    public void forgetRiderTarget(org.bukkit.event.player.PlayerQuitEvent event) {
        riderTargets.remove(event.getPlayer().getUniqueId());
        riderPages.remove(event.getPlayer().getUniqueId());
    }

    API core() { return core; }

    // ---- the menu of one animal (1.24.0) ----

    /** {@code /paddock store override} for {@link PaddockCommands}: static, so a mocked plugin in tests keeps the real path. */
    static boolean storeOverride(PaddockPlugin plugin, Player player) { return plugin.store(player, null, true); }

    /** {@link #on} for PaddockBets: static, so a mocked PaddockPlugin in tests keeps the real private method. */
    static boolean on(PaddockPlugin plugin, Feature feature) { return plugin.on(feature); }

    /** {@link #economy} for PaddockBets: static, so a mocked PaddockPlugin in tests keeps the real private method. */
    static Vystorm.vystorm_core._integrations.vault.VaultInterface economy(PaddockPlugin plugin) { return plugin.trade().economy(); }

    /** {@link #needs} for PaddockBets: static, so a mocked PaddockPlugin in tests keeps the real private method. */
    static boolean needs(PaddockPlugin plugin, CommandSender sender, Feature needed) { return plugin.needs(sender, needed); }

    /** {@link #target(Player, long)} for PaddockBets: static, so a mocked PaddockPlugin in tests keeps the real private method. */
    static String target(PaddockPlugin plugin, Player viewer, long best) { return plugin.target(viewer, best); }

    /** {@link #ownTarget} for PaddockTrade: static, so a mocked PaddockPlugin in tests keeps the real private method. */
    static AbstractHorse ownTarget(PaddockPlugin plugin, Player player) { return plugin.ownTarget(player); }

    /** {@link #bets} for PaddockTrade: static, so a mocked PaddockPlugin in tests keeps the real private method. */
    static PaddockBets bets(PaddockPlugin plugin) { return plugin.bets(); }

    /** {@link #prompt} for PaddockTrade: static, so a mocked PaddockPlugin in tests keeps the real private method. */
    static void prompt(PaddockPlugin plugin, Player player, String title, String question, String initial, java.util.function.Consumer<String> submit) { plugin.prompt(player, title, question, initial, submit); }

    /** {@link #off} for PaddockOwners: static, so a mocked PaddockPlugin in tests keeps the real private method. */
    static boolean off(PaddockPlugin plugin, CommandSender sender, Feature... features) { return plugin.off(sender, features); }

    /** {@link #notOwned} for PaddockOwners: static, so a mocked PaddockPlugin in tests keeps the real private method. */
    static Msg notOwned(PaddockPlugin plugin, Player player, AbstractHorse horse) { return plugin.notOwned(player, horse); }

    /** {@link #trade} for PaddockOwners: static, so a mocked PaddockPlugin in tests keeps the real private method. */
    static PaddockTrade trade(PaddockPlugin plugin) { return plugin.trade(); }

    /** {@link #stats} for PaddockOwners: static, so a mocked PaddockPlugin in tests keeps the real private method. */
    static String stats(PaddockPlugin plugin, Player player, AbstractHorse horse) { return plugin.stats(player, horse); }

    /** {@link #teleport} for PaddockCalls: static, so a mocked PaddockPlugin in tests keeps the real private method. */
    static java.util.concurrent.CompletableFuture<Boolean> teleport(PaddockPlugin plugin, Entity entity, Location at) { return plugin.teleport(entity, at); }

    /** {@link #owners} for PaddockMenus: static, so a mocked PaddockPlugin in tests keeps the real private method. */
    static PaddockOwners owners(PaddockPlugin plugin) { return plugin.owners(); }

    /** {@link #load} for PaddockMenus: static, so a mocked PaddockPlugin in tests keeps the real private method. */
    static void load(PaddockPlugin plugin) { plugin.load(); }

    /** {@link #summon(Player, String[], String, boolean)} for PaddockMenus: static, so a mocked PaddockPlugin in tests keeps the real private method. */
    static void summon(PaddockPlugin plugin, Player player, String[] args, String id, boolean fromMenu) { plugin.summon(player, args, id, fromMenu); }

    /** {@link #worldRule} for PaddockSetup: static, so a mocked PaddockPlugin in tests keeps the real private method. */
    static Set<String> worldRule(PaddockPlugin plugin, String key) { return plugin.worldRule(key); }
}
