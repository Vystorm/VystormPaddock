package at.esoren.vystormpaddock;

import Vystorm.vystorm_core.lang.Lang;
import Vystorm.vystorm_core.API;
import Vystorm.vystorm_core.schedule.TaskGroup;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.AbstractHorse;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

/**
 * Time trials on horseback. Riding out of a course's start circle starts the clock, the checkpoints follow in order,
 * the last point is the finish. Getting off, teleporting or leaving the world cancels the run.
 */
final class RaceTracker implements Listener {
    private static final class Run {
        final Races.Course course;
        final long started;
        int next = 1;

        Run(Races.Course course, long started) {
            this.course = course;
            this.started = started;
        }
    }

    private final PaddockPlugin plugin;
    private final API core;
    private final Races races;
    // written from the riders' own threads on Folia: concurrent maps; course times and pending records under the races lock
    private final Map<UUID, Run> runs = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<UUID, Races.Course> ready = new java.util.concurrent.ConcurrentHashMap<>();
    private record AreaSample(Location at, long tick, boolean allowed) {}
    private final Map<UUID, AreaSample> areaSamples = new java.util.concurrent.ConcurrentHashMap<>();
    private TaskGroup tasks;
    private record Pending(Races.Course course, Races.Time time) {}
    private final List<Pending> pending = java.util.Collections.synchronizedList(new ArrayList<>());
    private volatile long ticks;
    private boolean enabled = true, announceRecords = true, showCheckpoints = true, recordsInChat;
    private long maxMillis = 600_000;
    private double defaultRadius = 4;

    RaceTracker(PaddockPlugin plugin, API core, Races races) {
        this.plugin = plugin;
        this.core = core;
        this.races = races;
    }

    /** {@code races.announce-records-in-chat} (default false): the old chat line to everyone online for a new record. */
    void recordsInChat(boolean on) { this.recordsInChat = on; }

    void configure(boolean enabled, int maxMinutes, double defaultRadius, boolean announceRecords, boolean showCheckpoints) {
        this.enabled = enabled;
        this.maxMillis = Math.max(1, maxMinutes) * 60_000L;
        this.defaultRadius = Math.clamp(defaultRadius, 1, 16);
        this.announceRecords = announceRecords;
        this.showCheckpoints = showCheckpoints;
        try { races.load(); }
        catch (IOException failure) { plugin.getLogger().log(Level.SEVERE, "Could not read races.yml; retaining the last valid courses", failure); }
        // Unchanged layouts retain their course objects across config edits.
        for (Run run : List.copyOf(runs.values()))
            if (!enabled || races.get(run.course.name()) != run.course) endRuns(run.course);
        for (Races.Course course : List.copyOf(ready.values()))
            if (!enabled || races.get(course.name()) != course) endRuns(course);
        areaSamples.clear();
    }

    boolean enabled() { return enabled; }

    /** The courses and times, for placeholders. */
    Races races() { return races; }

    void start() {
        tasks = core.tasks().of(plugin.host, "races");
        tasks.timer(1, 1, this::tick);
    }

    void stop() {
        if (!pending.isEmpty()) synchronized (races) { retryRecords(); }
        if (tasks != null) tasks.close();
        runs.clear();
        ready.clear();
        areaSamples.clear();
    }

    private Lang lang() { return plugin.lang(); }

    // ------------------------------------------------------------------ the clock

    private void tick() {
        long ticks = ++this.ticks;
        if (!pending.isEmpty() && ticks % 200 == 0) synchronized (races) { retryRecords(); }
        if (ticks == 1 || ticks % 1200 == 0) plugin.retryPayments(true);
        if (ticks % 5 == 0 && plugin.training() != null) plugin.training().tick(System.currentTimeMillis());
        if (!enabled || races.courses().isEmpty()) return;
        long now = System.currentTimeMillis();
        // the global clock only hands out work: every rider is checked on his own thread (Folia)
        if (tasks != null) tasks.eachPlayer(player -> tick(player, now, ticks));
        else for (Player player : Bukkit.getOnlinePlayers()) tick(player, now, ticks);
    }

    private void tick(Player player, long now, long ticks) {
        {
            UUID id = player.getUniqueId();
            Run run = runs.get(id);
            boolean riding = player.getVehicle() instanceof AbstractHorse;
            Location at = player.getLocation();
            if (run != null) {
                if (!riding || !at.getWorld().getName().equals(run.course.world())) { cancel(player, "race-cancelled"); return; }
                if (!racingAllowed(player, at)) {
                    runs.remove(id);
                    lang().send(player, "race-boundary", "course", run.course.display());
                    plugin.refundBoundary(id);
                    return;
                }
                if (now - run.started > maxMillis) { cancel(player, "race-timeout"); return; }
                int next = Races.advance(run.course, run.next, at.getX(), at.getY(), at.getZ());
                if (next != run.next) {
                    run.next = next;
                    if (next >= run.course.points().size()) { finish(player, run, now); return; }
                    player.playSound(at, Sound.BLOCK_NOTE_BLOCK_BELL, 1f, 1.6f);
                }
                if (ticks % 4 == 0) {
                    double[] gate = run.course.points().get(run.next);
                    double dx = gate[0] - at.getX(), dz = gate[2] - at.getZ();
                    lang().actionBar(player, "race-progress", "time", Races.time(now - run.started),
                        "checkpoint", Integer.toString(run.next), "total", Integer.toString(run.course.points().size() - 1),
                            "arrow", Herd.arrow(at.getYaw(), dx, dz), "distance", Herd.distance(Math.hypot(Math.hypot(dx, dz), gate[1] - at.getY())));
                }
                if (showCheckpoints && ticks % 10 == 0) {
                    double[] point = run.course.points().get(run.next);
                    player.spawnParticle(Particle.END_ROD, point[0], point[1] + 1.5, point[2], 8, 0.3, 1.0, 0.3, 0.01);
                }
                return;
            }
            if (!riding || !player.hasPermission("vystormpaddock.race")) { if (ready.remove(id) != null) plugin.betsCancelled(id); return; }
            Races.Course was = ready.get(id);
            if (was == null) return;
            if (!racingAllowed(player, at) || !was.world().equals(at.getWorld().getName())) {
                ready.remove(id);
                plugin.refundBoundary(id);
                lang().send(player, "race-boundary", "course", was.display());
                return;
            }
            if (Races.reached(was.points().getFirst(), was.radius(), at.getX(), at.getY(), at.getZ())) {
                if (ticks % 20 == 0) lang().actionBar(player, "race-ready", "course", was.display());
            } else {
                ready.remove(id);
                runs.put(id, new Run(was, now));
                plugin.betsLocked(player, was);
                player.playSound(at, Sound.ENTITY_HORSE_ANGRY, 1f, 1f);
                lang().send(player, "race-go", "course", was.display(), "total", Integer.toString(was.points().size() - 1));
            }
        }
    }

    private boolean racingAllowed(Player player, Location at) {
        UUID id = player.getUniqueId();
        AreaSample last = areaSamples.get(id);
        if (last != null && ticks - last.tick() < 5 && last.at().getWorld() == at.getWorld()
                && last.at().getBlockX() == at.getBlockX() && last.at().getBlockY() == at.getBlockY()
                && last.at().getBlockZ() == at.getBlockZ()) return last.allowed();
        boolean allowed = plugin.flags().allowed(PaddockFlags.Key.HORSE_RACES, player, at);
        areaSamples.put(id, new AreaSample(at, ticks, allowed));
        return allowed;
    }

    private void cancel(Player player, String key) {
        Run run = runs.remove(player.getUniqueId());
        if (run != null) { lang().send(player, key, "course", run.course.display()); plugin.betsSettled(player.getUniqueId(), -1); }
    }

    private void finish(Player player, Run run, long now) {
        // two riders may finish at the same moment on different threads (Folia): one record and save at a time
        synchronized (races) { finishLocked(player, run, now); }
    }

    private void finishLocked(Player player, Run run, long now) {
        runs.remove(player.getUniqueId());
        long millis = now - run.started;
        plugin.betsSettled(player.getUniqueId(), millis);
        Races.Course course = run.course;
        List<Races.Time> before = Races.top(course, 1);
        Races.Time previous = course.times().get(player.getUniqueId());
        boolean best = Races.record(course, player.getUniqueId(), player.getName(), millis, now);
        if (best && !save()) {
            pending.add(new Pending(course, course.times().get(player.getUniqueId())));
            if (previous == null) course.times().remove(player.getUniqueId());
            else course.times().put(player.getUniqueId(), previous);
            lang().send(player, "record-pending", "course", course.display(), "time", Races.time(millis));
            return;
        }
        int rank = Races.rank(course, player.getUniqueId());
        player.playSound(player.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.8f, 1.2f);
        lang().send(player, best ? "race-finish-best" : "race-finish", "course", course.display(), "time", Races.time(millis), "rank", Integer.toString(rank),
                "best", Races.time(course.times().get(player.getUniqueId()).millis()));
        boolean newRecord = best && rank == 1 && (before.isEmpty() || millis < before.getFirst().millis());
        if (newRecord && announceRecords && !before.isEmpty())
            announceRecord(course, player, player.getName(), millis);
    }

    /**
     * A new course record shows itself at the rider (T-326): fireworks sparks and a vanilla firework sound for
     * everyone nearby. The rider has his own finish line; the chat line to everyone only with
     * races.announce-records-in-chat.
     */
    private void announceRecord(Races.Course course, Player rider, String name, long millis) {
        if (!recordsInChat) {
            if (rider == null || !rider.isOnline()) return;
            Location at = rider.getLocation().add(0, 1.5, 0);
            try { rider.getWorld().spawnParticle(Particle.FIREWORK, at, 60, 0.6, 0.8, 0.6, 0.12); }
            catch (RuntimeException | LinkageError ignored) { }
            try { rider.getWorld().playSound(at, Sound.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, 1.0f, 1.0f); }
            catch (RuntimeException | LinkageError ignored) { }
            return;
        }
        for (Player other : Bukkit.getOnlinePlayers()) if (!PaddockBets.muted(other, "records"))
            lang().send(other, "race-record", "player", name, "course", course.display(), "time", Races.time(millis));
    }

    private void retryRecords() {
        var it = pending.iterator();
        while (it.hasNext()) {
            Pending result = it.next();
            Races.Course course = result.course();
            Races.Time time = result.time();
            if (races.get(course.name()) != course) { it.remove(); continue; }
            List<Races.Time> before = Races.top(course, 1);
            Races.Time previous = course.times().get(time.player());
            if (!Races.record(course, time.player(), time.name(), time.millis(), time.at())) { it.remove(); continue; }
            if (!save()) {
                if (previous == null) course.times().remove(time.player());
                else course.times().put(time.player(), previous);
                return;
            }
            it.remove();
            Player player = Bukkit.getPlayer(time.player());
            Object[] args = {"course", course.display(), "time", Races.time(time.millis()), "best", Races.time(time.millis()), "rank", Races.rank(course, time.player())};
            if (player == null) core.message().inbox().send(plugin.host, time.player(), "race-finish-best", args);
            else lang().send(player, "race-finish-best", args);
            if (announceRecords && !before.isEmpty() && time.millis() < before.getFirst().millis())
                announceRecord(course, player, time.name(), time.millis());
        }
    }

    private boolean save() {
        try {
            races.save();
            return true;
        } catch (IOException failure) {
            plugin.getLogger().log(Level.WARNING, "Could not save races.yml", failure);
            return false;
        }
    }

    /** Stage OBSERVE of Vystorm Core, registered in PaddockPlugin.handleSharedEvents; not called for a cancelled teleport. */
    public void onTeleport(PlayerTeleportEvent event) {
        if (ready.remove(event.getPlayer().getUniqueId()) != null) plugin.betsCancelled(event.getPlayer().getUniqueId());
        cancel(event.getPlayer(), "race-cancelled");
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        areaSamples.remove(event.getPlayer().getUniqueId());
        if (runs.remove(event.getPlayer().getUniqueId()) != null) plugin.betsSettled(event.getPlayer().getUniqueId(), -1);
        if (ready.remove(event.getPlayer().getUniqueId()) != null) plugin.betsCancelled(event.getPlayer().getUniqueId());
    }

    // ------------------------------------------------------------------ player commands and menu

    /** /paddock race [NAME|stop] */
    void race(Player player, String[] args) {
        if (!enabled) { lang().send(player, "feature-off"); return; }
        if (!player.hasPermission("vystormpaddock.race")) { lang().send(player, "denied"); return; }
        if (args.length < 2) { open(player); return; }
        if (args[1].equalsIgnoreCase("stop")) {
            if (runs.containsKey(player.getUniqueId())) cancel(player, "race-cancelled");
            else if (ready.containsKey(player.getUniqueId())) {
                Races.Course course = ready.remove(player.getUniqueId());
                plugin.betsCancelled(player.getUniqueId());
                lang().send(player, "race-cancelled", "course", course.display());
            } else lang().send(player, "race-not-running");
            return;
        }
        if (args[1].startsWith("join ")) {
            String name = args[1].substring(5);
            Races.Course course = races.get(name);
            if (course == null || !course.ready()) { lang().send(player, "race-unknown", "course", name); return; }
            Location at = player.getLocation();
            if (!(player.getVehicle() instanceof AbstractHorse) || !course.world().equals(at.getWorld().getName())
                    || !Races.reached(course.points().getFirst(), course.radius(), at.getX(), at.getY(), at.getZ())) {
                info(player, course);
                return;
            }
            if (!plugin.flags().allowedOrTell(PaddockFlags.Key.HORSE_RACES, player, at)) return;
            UUID id = player.getUniqueId();
            if (runs.containsKey(id)) { lang().send(player, "race-already-running"); return; }
            Races.Course previous = ready.put(id, course);
            if (previous != course) {
                if (previous != null) plugin.refundRace(id);
                plugin.betsOpened(player, course);
            }
            lang().send(player, "race-ready", "course", course.display());
            return;
        }
        showCourse(player, args[1]);
    }

    /** The menu's start button: the checks and answers of {@code /paddock race join NAME}. */
    void join(Player player, String name) { race(player, new String[]{"race", "join " + name}); }

    /** Resolve a fresh course directly, including courses whose names also happen to be command keywords. */
    void showCourse(Player player, String name) {
        if (!plugin.isEnabled() || !player.isOnline() || !player.hasPermission("vystormpaddock.race")) { lang().send(player, "denied"); return; }
        if (!enabled) { lang().send(player, "feature-off"); return; }
        Races.Course course = races.get(name);
        if (course == null || !course.ready()) { lang().send(player, "race-unknown", "course", name); return; }
        info(player, course);
    }

    private void info(Player player, Races.Course course) {
        double[] start = course.points().getFirst();
        lang().send(player, "race-info", "course", course.display(), "world", course.world(), "place", place(start),
                "checkpoints", Integer.toString(course.points().size() - 2));
        core.compat().platform().sendMessage(player, lang().component(player, "race-join", "course", course.display())
                .clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand("/paddock race join " + course.name())));
        List<Races.Time> top = Races.top(course, 10);
        if (top.isEmpty()) lang().send(player, "race-top-empty");
        for (int i = 0; i < top.size(); i++)
            lang().send(player, "race-top-entry", "rank", Integer.toString(i + 1), "player", top.get(i).name(), "time", Races.time(top.get(i).millis()));
        int rank = Races.rank(course, player.getUniqueId());
        if (rank > 10) lang().send(player, "race-your-rank", "rank", Integer.toString(rank), "time", Races.time(course.times().get(player.getUniqueId()).millis()));
    }

    /** The courses whose start circle the player stands in on an animal, as {@code /paddock race join} asks; none while racing. */
    List<Races.Course> joinable(Player player) {
        if (!enabled || !(player.getVehicle() instanceof AbstractHorse) || runs.containsKey(player.getUniqueId())) return List.of();
        Location at = player.getLocation();
        return readyCourses().stream().filter(course -> course != ready.get(player.getUniqueId()) && course.world().equals(at.getWorld().getName())
                && Races.reached(course.points().getFirst(), course.radius(), at.getX(), at.getY(), at.getZ())).toList();
    }

    /** On a run or waiting in a start circle: there is something to stop. */
    boolean racing(Player player) { return runs.containsKey(player.getUniqueId()) || ready.containsKey(player.getUniqueId()); }

    /** Record lines only reach chat with races.announce-records-in-chat, so only then there is something to mute. */
    boolean recordAlerts() { return announceRecords && recordsInChat; }

    private static String place(double[] point) { return Math.round(point[0]) + " " + Math.round(point[1]) + " " + Math.round(point[2]); }

    List<Races.Course> readyCourses() {
        List<Races.Course> out = new ArrayList<>();
        for (Races.Course course : races.courses()) if (course.ready()) out.add(course);
        return out;
    }

    private static final class Menu implements InventoryHolder {
        private Inventory inventory;
        private List<Races.Course> courses, joinable = List.of();
        private ChestPage<Races.Course> page;

        @Override
        public Inventory getInventory() { return inventory; }
    }

    void open(Player player) {
        if (!player.hasPermission("vystormpaddock.race")) { lang().send(player, "denied"); return; }
        if (!enabled) { lang().send(player, "feature-off"); return; }
        if (!plugin.openPanel(player, "races")) openChest(player);
    }

    void openChest(Player player) { openChest(player, 0); }

    private void openChest(Player player, int requested) {
        if (!player.hasPermission("vystormpaddock.race")) { lang().send(player, "denied"); return; }
        if (!enabled) { lang().send(player, "feature-off"); return; }
        List<Races.Course> courses = readyCourses();
        if (courses.isEmpty()) { lang().send(player, "race-none"); return; }
        Menu holder = new Menu();
        holder.page = ChestPage.of(courses, requested);
        holder.courses = holder.page.entries();
        int size = 54;
        Inventory inventory = core.compat().platform().createInventory(holder, size, lang().component(player, "race-title"));
        holder.inventory = inventory;
        for (int i = 0; i < holder.courses.size(); i++) {
            Races.Course course = holder.courses.get(i);
            List<Races.Time> top = Races.top(course, 1);
            Races.Time mine = course.times().get(player.getUniqueId());
            String record = top.isEmpty() ? "-" : Races.time(top.getFirst().millis()) + " (" + top.getFirst().name() + ")";
            String best = mine == null ? "-" : Races.time(mine.millis()) + " (#" + Races.rank(course, player.getUniqueId()) + ")";
            ItemStack item = new ItemStack(Material.GOLDEN_HORSE_ARMOR);
            core.compat().platform().editMeta(item, meta -> {
                core.compat().platform().displayName(meta, lang().component(player, "menu-name", "name", course.display()).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE));
                core.compat().platform().lore(meta, lang().lines(player, "race-lore", "world", course.world(), "place", place(course.points().getFirst()),
                                "checkpoints", Integer.toString(course.points().size() - 2), "record", record, "best", best).stream()
                        .map(line -> line.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE)).toList());
            });
            inventory.setItem(i, item);
        }
        var platform = core.compat().platform();
        if (holder.page.number() > 0) inventory.setItem(45, StableMenu.button(platform, lang(), player, Material.ARROW, "menu-previous"));
        if (holder.page.hasNext()) inventory.setItem(53, StableMenu.button(platform, lang(), player, Material.ARROW, "menu-next"));
        if (plugin.canBet(player)) inventory.setItem(49, StableMenu.button(platform, lang(), player, Material.GOLD_INGOT, "bet-menu"));
        // 1.24.0: start, stop and the two message switches; riders always get this chest, a screen needs them on foot
        if (player.hasPermission("vystormpaddock.use")) inventory.setItem(46, StableMenu.button(platform, lang(), player, Material.CHEST, "herd-stable"));
        holder.joinable = joinable(player);
        if (!holder.joinable.isEmpty()) inventory.setItem(47, StableMenu.button(platform, lang(), player, Material.LIME_DYE,
                holder.joinable.size() == 1 ? "race-start" : "race-start-choose", "course", holder.joinable.getFirst().display()));
        if (racing(player)) inventory.setItem(48, StableMenu.button(platform, lang(), player, Material.BARRIER, "race-stop"));
        if (recordAlerts()) inventory.setItem(50, StableMenu.button(platform, lang(), player, Material.BELL, "alerts-records-state", "state", plugin.alertState(player, "records")));
        if (plugin.canBet(player)) inventory.setItem(51, StableMenu.button(platform, lang(), player, Material.GOLD_NUGGET, "alerts-bets-state", "state", plugin.alertState(player, "bets")));
        player.openInventory(inventory);
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(core.compat().inventory().top(event.getView()).getHolder() instanceof Menu menu)) return;
        event.setCancelled(true);
        if (event.getClickedInventory() != core.compat().inventory().top(event.getView()) || !(event.getWhoClicked() instanceof Player player)) return;
        int slot = event.getSlot();
        PaddockPlugin.nextTick(plugin, player, () -> {
            if (!player.isOnline() || core.compat().inventory().top(player.getOpenInventory()) != menu.inventory) return;
            if (slot == 45 && menu.page.number() > 0) openChest(player, menu.page.number() - 1);
            else if (slot == 53 && menu.page.hasNext()) openChest(player, menu.page.number() + 1);
            else if (slot == 49 && plugin.canBet(player)) plugin.openBets(player);
            else if (slot == 46 && player.hasPermission("vystormpaddock.use")) plugin.openStable(player);
            else if (slot == 47 && menu.joinable.size() == 1) { player.closeInventory(); join(player, menu.joinable.getFirst().name()); }
            else if (slot == 47 && !menu.joinable.isEmpty()) ChoiceMenu.open(plugin, player, lang().plain(player, "race-start-choose"), menu.joinable.stream()
                    .map(course -> new ChoiceMenu.Choice(Material.GOLDEN_HORSE_ARMOR, course.display(), () -> join(player, course.name()))).toList(), 0);
            else if (slot == 48 && racing(player)) { player.closeInventory(); race(player, new String[]{"race", "stop"}); }
            else if (slot == 50 && recordAlerts()) { plugin.tell(player, plugin.toggleAlerts(player, "records")); openChest(player, menu.page.number()); }
            else if (slot == 51 && plugin.canBet(player)) { plugin.tell(player, plugin.toggleAlerts(player, "bets")); openChest(player, menu.page.number()); }
            else if (slot >= 0 && slot < menu.courses.size()) {
                showCourse(player, menu.courses.get(slot).name());
                openChest(player, menu.page.number());
            }
        });
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (core.compat().inventory().top(event.getView()).getHolder() instanceof Menu) event.setCancelled(true);
    }

    // ------------------------------------------------------------------ course editing

    /** /paddock course create|point|undo|radius|reset|delete NAME */
    void course(Player player, String[] args) {
        if (!PaddockPlugin.enabled(plugin, Feature.COURSES)) { lang().send(player, "feature-off"); return; }
        if (!enabled) { lang().send(player, "feature-needs", "switch", Feature.RACES.path, "name", lang().plain(player, Feature.RACES.label())); return; }
        if (!player.hasPermission("vystormpaddock.course")) { lang().send(player, "denied"); return; }
        if (args.length < 3) { lang().send(player, "usage-course"); return; }
        String action = args[1].toLowerCase(Locale.ROOT), name = args[2];
        if (races.broken()) { lang().send(player, "failed"); return; }
        Location at = player.getLocation();
        if ((action.equals("create") || action.equals("label")) && args.length > 3
                && (args[3].isBlank() || args[3].length() > 80 || args[3].codePoints().anyMatch(Character::isISOControl))) {
            lang().send(player, "course-bad-name");
            return;
        }
        if (action.equals("create")) {
            if (!Races.NAME.matcher(name).matches()) { lang().send(player, "course-bad-name"); return; }
            if (races.get(name) != null) { lang().send(player, "course-exists", "course", name); return; }
            Races.Course course = races.create(name, at.getWorld().getName(), defaultRadius);
            if (args.length > 3 && !args[3].isBlank()) course.display(args[3].strip());
            course.points().add(new double[]{at.getX(), at.getY(), at.getZ()});
            warnOverlap(player, course);
            if (save()) lang().send(player, "course-created", "course", name, "radius", fmt(defaultRadius));
            else lang().send(player, "failed");
            return;
        }
        Races.Course course = races.get(name);
        if (course == null) { lang().send(player, "race-unknown", "course", name); return; }
        if (action.equals("label") && args.length > 3) {
            String old = course.display();
            course.display(args[3].strip());
            if (!save()) { course.display(old); lang().send(player, "failed"); return; }
            lang().send(player, "course-label", "course", course.name(), "label", course.display());
            return;
        }
        if (action.equals("point") && !course.world().equals(at.getWorld().getName())) {
            lang().send(player, "course-other-world", "world", course.world());
            return;
        }
        if (action.equals("undo") && course.points().size() <= 1) { lang().send(player, "course-no-point"); return; }
        if (action.equals("reset") && args.length > 3) {
            var matches = course.times().values().stream().filter(t -> t.player().toString().equals(args[3]) || t.name().equalsIgnoreCase(args[3])).toList();
            if (matches.size() != 1) { info(player, course); return; }
            var record = matches.getFirst();
            plugin.confirm(player, lang().plain(player, "remove-time", "player", record.name(), "time", Races.time(record.millis()), "course", course.display()), () -> {
                if (!editable(player, course) || course.times().get(record.player()) != record) { lang().send(player, "selection-changed"); return; }
                if (!archive(player, course, "remove " + record.player())) return;
                course.times().remove(record.player());
                if (!save()) { course.times().put(record.player(), record); lang().send(player, "failed"); return; }
                lang().send(player, "course-reset", "course", course.display());
            });
            return;
        }
        if (action.equals("radius")) {
            double requested;
            try { requested = Double.parseDouble(args[3]); } catch (NumberFormatException | IndexOutOfBoundsException invalid) { lang().send(player, "usage-course"); return; }
            if (!Double.isFinite(requested)) { lang().send(player, "usage-course"); return; }
            double radius = Math.clamp(requested, 1, 16), old = course.radius();
            if (old == radius) { lang().send(player, "course-radius", "course", course.display(), "radius", fmt(old)); return; }
            if (!course.times().isEmpty()) {
                var records = Map.copyOf(course.times());
                plugin.confirm(player, lang().plain(player, "radius-preview", "course", course.display(), "old", fmt(old), "new", fmt(radius), "count", records.size()), () -> {
                    if (!editable(player, course) || course.radius() != old || !records.equals(course.times())) { lang().send(player, "selection-changed"); return; }
                    if (!archive(player, course, "radius " + old + " -> " + radius)) return;
                    course.times().clear();
                    course.radius(radius);
                    if (!save()) { course.radius(old); course.times().putAll(records); lang().send(player, "failed"); return; }
                    endRuns(course);
                    warnOverlap(player, course);
                    lang().send(player, "course-radius", "course", course.display(), "radius", fmt(radius));
                });
                return;
            }
        }
        if (action.equals("delete") || action.equals("reset")
                || ((action.equals("point") || action.equals("undo")) && !course.times().isEmpty())) {
            var records = java.util.Map.copyOf(course.times());
            var points = List.copyOf(course.points());
            plugin.confirm(player, lang().plain(player, "course-check", "course", course.display(), "count", records.size(),
                    "action", lang().plain(player, "commands.paddock.sub.course.sub." + action + ".name")), () -> {
                if (!enabled || !PaddockPlugin.enabled(plugin, Feature.COURSES) || !player.hasPermission("vystormpaddock.course")
                        || !player.hasPermission("vystormpaddock.use") || races.broken() || races.get(name) != course || !records.equals(course.times()) || !points.equals(course.points())) {
                    lang().send(player, "selection-changed");
                    return;
                }
                applyCourse(player, args, at, action, course);
            });
            return;
        }
        applyCourse(player, args, at, action, course);
    }

    private void warnOverlap(Player player, Races.Course course) {
        double[] at = course.points().getFirst();
        for (Races.Course other : races.courses()) {
            if (other == course || other.points().isEmpty() || !other.world().equals(course.world())) continue;
            double[] start = other.points().getFirst();
            if (Math.hypot(start[0] - at[0], start[2] - at[2]) <= other.radius() + course.radius()
                    && Math.abs(start[1] - at[1]) <= Math.max(3, other.radius()) + Math.max(3, course.radius()))
                lang().send(player, "race-overlap", "course", other.display());
        }
    }

    private boolean editable(Player player, Races.Course course) {
        return enabled && PaddockPlugin.enabled(plugin, Feature.COURSES) && player.hasPermission("vystormpaddock.course")
                && player.hasPermission("vystormpaddock.use") && !races.broken() && races.get(course.name()) == course;
    }

    private boolean archive(Player player, Races.Course course, String reason) {
        try { races.archive(course, player.getUniqueId(), reason); return true; }
        catch (IOException failure) { plugin.getLogger().log(Level.WARNING, "Could not archive course", failure); lang().send(player, "failed"); return false; }
    }

    private void applyCourse(Player player, String[] args, Location at, String action, Races.Course course) {
        switch (action) {
            case "point" -> {
                endRuns(course);
                course.points().add(new double[]{at.getX(), at.getY(), at.getZ()});
                if (!course.times().isEmpty()) course.times().clear(); // old times were set on a different track
                lang().send(player, "course-point", "course", course.display(), "number", Integer.toString(course.points().size() - 1));
            }
            case "undo" -> {
                endRuns(course);
                course.points().removeLast();
                course.times().clear();
                lang().send(player, "course-undone", "course", course.display(), "count", Integer.toString(course.points().size() - 1));
            }
            case "radius" -> {
                double radius;
                try { radius = Double.parseDouble(args.length > 3 ? args[3] : ""); }
                catch (NumberFormatException bad) { lang().send(player, "usage-course"); return; }
                if (!Double.isFinite(radius)) { lang().send(player, "usage-course"); return; }
                endRuns(course);
                radius = Math.clamp(radius, 1, 16);
                course.radius(radius);
                warnOverlap(player, course);
                lang().send(player, "course-radius", "course", course.display(), "radius", fmt(radius));
            }
            case "reset" -> {
                endRuns(course);
                course.times().clear();
                lang().send(player, "course-reset", "course", course.display());
            }
            case "delete" -> {
                endRuns(course);
                races.delete(course.name());
                lang().send(player, "course-deleted", "course", course.display());
            }
            default -> { lang().send(player, "usage-course"); return; }
        }
        if (!save()) lang().send(player, "failed");
    }

    private void endRuns(Races.Course course) {
        pending.removeIf(record -> record.course() == course);
        runs.entrySet().removeIf(entry -> {
            if (entry.getValue().course != course) return false;
            plugin.notifyRaceEnd(entry.getKey(), course.name());
            plugin.refundRace(entry.getKey());
            return true;
        });
        ready.entrySet().removeIf(entry -> {
            if (entry.getValue() != course) return false;
            plugin.notifyRaceEnd(entry.getKey(), course.name());
            plugin.refundRace(entry.getKey());
            return true;
        });
    }

    private static String fmt(double value) { return String.format(Locale.ROOT, "%.1f", value); }

    List<String> courseNames(String prefix, boolean onlyReady) {
        List<String> out = new ArrayList<>();
        for (Races.Course course : races.courses())
            if ((!onlyReady || course.ready()) && course.name().toLowerCase(Locale.ROOT).startsWith(prefix.toLowerCase(Locale.ROOT))) out.add(course.name());
        return out;
    }
}
