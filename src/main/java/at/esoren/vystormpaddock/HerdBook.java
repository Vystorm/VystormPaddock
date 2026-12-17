package at.esoren.vystormpaddock;

import Vystorm.vystorm_core.lang.Lang;
import Vystorm.vystorm_core.API;
import Vystorm.vystorm_core.schedule.TaskGroup;
import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.AbstractHorse;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.event.world.EntitiesUnloadEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

/**
 * Herd book: remembers where each claimed animal was last seen (claim, dismount, chunk load/unload, rename, summon)
 * and lists them in a chest menu. Left click shows the way in the action bar, right click calls a loaded animal.
 */
final class HerdBook implements Listener {
    /** Close enough to count as "found" while tracking (blocks). */
    private static final double FOUND = 6;

    private record Tracking(UUID animal, String name, String world, double x, double y, double z, long until) {}

    private final PaddockPlugin plugin;
    private final API core;
    private final Herd herd;
    private final Map<UUID, Tracking> tracking = new java.util.concurrent.ConcurrentHashMap<>();
    private TaskGroup tasks;
    private boolean enabled = true;
    private long trackMillis = 120_000;

    HerdBook(PaddockPlugin plugin, API core, Herd herd) {
        this.plugin = plugin;
        this.core = core;
        this.herd = herd;
    }

    void configure(boolean enabled, int trackSeconds, int maxAnimals) {
        herd.max(maxAnimals);
        configure(enabled, trackSeconds);
    }

    void configure(boolean enabled, int trackSeconds) {
        this.enabled = enabled;
        this.trackMillis = Math.max(10, trackSeconds) * 1000L;
        if (!enabled) tracking.clear();
    }

    boolean enabled() { return enabled; }

    void start() {
        tasks = core.tasks().of(plugin.host, "herd");
        tasks.timer(10, 10, this::tick);
    }

    void stop() {
        if (tasks != null) tasks.close();
        tracking.clear();
        try { herd.flushAll(); } catch (IOException failure) { plugin.getLogger().log(Level.WARNING, "Could not save herd book", failure); }
    }

    // ------------------------------------------------------------------ sightings

    /** Records where an owned (non-pet) animal is now. */
    void seen(AbstractHorse horse) {
        if (!enabled || Claims.pet(horse) || !horse.isValid()) return;
        UUID owner = plugin.claims().owner(horse);
        if (owner == null) return;
        Location at = horse.getLocation();
        try {
            herd.putAndArchive(owner, new Herd.Entry(horse.getUniqueId(), AnimalFacts.name(horse), horse.getType().name(), at.getWorld().getName(),
                    at.getX(), at.getY(), at.getZ(), System.currentTimeMillis(), horse.getCustomName() == null), removed -> {
                Player online = Bukkit.getPlayer(owner);
                if (online != null) plugin.lang().send(online, "herd-archived", "name", removed.name(), "id", removed.id().toString());
                else core.message().inbox().send(plugin.host, owner, "herd-archived", "name", removed.name(), "id", removed.id().toString());
            });
        } catch (IOException failure) {
            plugin.getLogger().log(Level.WARNING, "Could not update herd book of " + owner, failure);
        }
    }

    /** Drops an animal from its owner's book (released, stored, dead). */
    void forget(UUID owner, UUID animal) {
        // also while the book is switched off, so dead, released or stored animals do not come back when it is switched on again
        if (owner == null) return;
        try { herd.remove(owner, animal); }
        catch (IOException failure) { plugin.getLogger().log(Level.WARNING, "Could not update herd book of " + owner, failure); }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDismount(EntityDismountEvent event) {
        if (event.getDismounted() instanceof AbstractHorse horse) seen(horse);
    }

    @EventHandler
    public void onUnload(EntitiesUnloadEvent event) {
        for (Entity entity : event.getEntities()) if (entity instanceof AbstractHorse horse) seen(horse);
    }

    @EventHandler
    public void onLoad(EntitiesLoadEvent event) {
        // animals claimed before the herd book existed join it the first time their chunk loads
        for (Entity entity : event.getEntities()) if (entity instanceof AbstractHorse horse) seen(horse);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        pages.remove(event.getPlayer().getUniqueId());
        tracking.remove(event.getPlayer().getUniqueId());
        try { herd.flush(event.getPlayer().getUniqueId()); }
        catch (IOException failure) { plugin.getLogger().log(Level.WARNING, "Could not save herd book of " + event.getPlayer().getName(), failure); }
    }

    // ------------------------------------------------------------------ menu

    void open(Player player) {
        if (!player.hasPermission("vystormpaddock.use")) { plugin.lang().send(player, "denied"); return; }
        if (!enabled) { plugin.lang().send(player, "feature-off"); return; }
        if (!plugin.openPanel(player, "herd")) openChest(player);
    }

    List<Herd.Entry> entries(Player player) throws IOException { return herd.list(player.getUniqueId()); }

    /** Resolve the owner's current entry again; never act on a panel's stale snapshot. */
    String act(Player player, String id, String action) {
        if (!plugin.isEnabled() || !player.isOnline() || !player.hasPermission("vystormpaddock.use")) return "denied";
        if (!enabled) return "herd-disabled";
        try {
            Herd.Entry entry = entries(player).stream().filter(e -> e.id().toString().equals(id)).findFirst().orElse(null);
            if (entry == null) return "herd-empty";
            switch (action) {
                case "remove" -> remove(player, entry);
                case "track" -> track(player, entry);
                case "call" -> call(player, entry);
                default -> { return "failed"; }
            }
            return null;
        } catch (IOException failure) {
            plugin.getLogger().log(Level.WARNING, "Could not update herd book", failure);
            return "failed";
        }
    }

    private final java.util.Map<UUID, Integer> pages = new java.util.concurrent.ConcurrentHashMap<>();

    void openChest(Player player) {
        openChest(player, pages.getOrDefault(player.getUniqueId(), 0));
    }

    private void openChest(Player player, int requested) {
        Lang lang = plugin.lang();
        if (!player.hasPermission("vystormpaddock.use")) { lang.send(player, "denied"); return; }
        if (!enabled) { lang.send(player, "feature-off"); return; }
        try {
            List<Herd.Entry> entries = herd.list(player.getUniqueId());
            if (entries.isEmpty()) { lang.send(player, "herd-empty"); return; }
            player.openInventory(build(lang, player, entries, requested));
        } catch (IOException failure) {
            plugin.getLogger().log(Level.WARNING, "Could not read herd book of " + player.getName(), failure);
            lang.send(player, "failed");
        }
    }

    private static final class Menu implements InventoryHolder {
        private Inventory inventory;
        private List<Herd.Entry> entries;
        private int stableSlot, stopSlot = -1;
        private ChestPage<Herd.Entry> page;

        @Override
        public Inventory getInventory() { return inventory; }
    }

    private Inventory build(Lang lang, Player player, List<Herd.Entry> all, int requested) {
        var platform = core.compat().platform();
        Menu holder = new Menu();
        holder.page = ChestPage.of(all, requested);
        holder.entries = holder.page.entries();
        pages.put(player.getUniqueId(), holder.page.number());
        int size = Math.min(54, (holder.entries.size() + 8) / 9 * 9 + 9);
        Inventory inventory = platform.createInventory(holder, size, lang.component(player, "herd-title", "count", Integer.toString(all.size())));
        holder.inventory = inventory;
        DateTimeFormatter date = DateTimeFormatter.ofPattern("dd.MM. HH:mm").withZone(ZoneId.systemDefault());
        Location here = player.getLocation();
        for (int i = 0; i < holder.entries.size(); i++) {
            Herd.Entry entry = holder.entries.get(i);
            boolean sameWorld = here.getWorld().getName().equals(entry.world());
            String where = sameWorld ? lang.plain(player, "herd-away", "distance", Herd.distance(Math.hypot(entry.x() - here.getX(), entry.z() - here.getZ())))
                    : lang.plain(player, "herd-elsewhere");
            Entity live = Bukkit.getEntity(entry.id());
            String status = lang.plain(player, live != null && live.isValid() ? "herd-loaded" : "herd-unloaded");
            ItemStack item = new ItemStack(StableMenu.icon(entry.type()));
            platform.editMeta(item, meta -> {
                platform.displayName(meta, lang.component(player, "menu-name", "name", name(player, entry)).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE));
                platform.lore(meta, lang.lines(player, "herd-lore", "type", StableMenu.label(lang, player, entry.type()), "world", entry.world(),
                                "place", Math.round(entry.x()) + " " + Math.round(entry.y()) + " " + Math.round(entry.z()), "where", where, "status", status,
                                "date", date.format(Instant.ofEpochMilli(entry.seen()))).stream()
                        .map(line -> line.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE)).toList());
            });
            inventory.setItem(i, item);
        }
        if (holder.page.number() > 0) inventory.setItem(size - 9, StableMenu.button(platform, lang, player, Material.ARROW, "menu-previous"));
        if (holder.page.hasNext()) inventory.setItem(size - 2, StableMenu.button(platform, lang, player, Material.ARROW, "menu-next"));
        if (isTracking(player)) {
            holder.stopSlot = size - 5;
            inventory.setItem(holder.stopSlot, StableMenu.button(platform, lang, player, Material.BARRIER, "track-stop"));
        }
        holder.stableSlot = size - 1;
        ItemStack stable = new ItemStack(Material.CHEST);
        platform.editMeta(stable, meta -> {
            platform.displayName(meta, lang.component(player, "herd-stable").decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE));
            platform.lore(meta, lang.lines(player, "herd-stable-lore").stream().map(line -> line.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE)).toList());
        });
        inventory.setItem(holder.stableSlot, stable);
        return inventory;
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(core.compat().inventory().top(event.getView()).getHolder() instanceof Menu menu)) return;
        event.setCancelled(true);
        if (event.getClickedInventory() != core.compat().inventory().top(event.getView()) || !(event.getWhoClicked() instanceof Player player)) return;
        int slot = event.getSlot();
        if ((slot == menu.stableSlot - 8 && menu.page.number() > 0) || (slot == menu.stableSlot - 1 && menu.page.hasNext())) {
            int next = menu.page.number() + (slot == menu.stableSlot - 8 ? -1 : 1);
            PaddockPlugin.nextTick(plugin, player, () -> openChest(player, next));
            return;
        }
        if (slot == menu.stopSlot) {
            PaddockPlugin.nextTick(plugin, player, () -> {
                if (!player.isOnline() || core.compat().inventory().top(player.getOpenInventory()) != menu.inventory) return;
                plugin.stopTracking(player);
                openChest(player);
            });
            return;
        }
        if (slot == menu.stableSlot) {
            PaddockPlugin.nextTick(plugin, player, () -> plugin.openStable(player));
            return;
        }
        if (slot >= menu.entries.size()) return;
        Herd.Entry entry = menu.entries.get(slot);
        boolean remove = event.getClick().isShiftClick() && event.getClick().isRightClick();
        boolean call = !remove && event.getClick().isRightClick();
        // 1.20.0: shift + left click opens the trusted riders of this animal (with trust off it shows the way as before)
        boolean riders = event.getClick().isShiftClick() && event.getClick().isLeftClick() && plugin.ridersAllowed(player);
        PaddockPlugin.nextTick(plugin, player, () -> {
            if (!player.isOnline() || core.compat().inventory().top(player.getOpenInventory()) != menu.inventory) return;
            player.closeInventory();
            if (remove) {
                confirmRemoval(player, entry);
                return;
            }
            if (riders) { plugin.openRiders(player, entry.id().toString()); return; }
            String error = act(player, entry.id().toString(), call ? "call" : "track");
            if (error != null) plugin.lang().send(player, error);
            openChest(player);
        });
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (core.compat().inventory().top(event.getView()).getHolder() instanceof Menu) event.setCancelled(true);
    }

    void confirmRemoval(Player player, Herd.Entry entry) {
        plugin.confirm(player, plugin.lang().plain(player, "panel.remove-confirm", "name", name(player, entry)), () -> {
            String error = act(player, entry.id().toString(), "remove");
            if (error != null) plugin.lang().send(player, error);
            openChest(player);
        });
    }

    String name(Player player, Herd.Entry entry) {
        return entry.unnamed() ? StableMenu.label(plugin.lang(), player, entry.type()) : entry.name();
    }

    private void remove(Player player, Herd.Entry entry) throws IOException {
        herd.remove(player.getUniqueId(), entry.id());
        plugin.lang().send(player, "herd-removed", "name", name(player, entry));
    }

    /** The live animal of an entry, or null if it is not loaded; entries of animals that changed hands are dropped. */
    private AbstractHorse live(Player player, Herd.Entry entry) {
        if (!(Bukkit.getEntity(entry.id()) instanceof AbstractHorse horse) || !horse.isValid()) return null;
        if (!player.getUniqueId().equals(plugin.claims().owner(horse))) {
            forget(player.getUniqueId(), entry.id());
            return null;
        }
        seen(horse);
        return horse;
    }

    private void call(Player player, Herd.Entry entry) {
        AbstractHorse horse = live(player, entry);
        if (horse == null) {
            plugin.lang().send(player, "herd-not-loaded", "name", name(player, entry));
            track(player, entry);
            return;
        }
        plugin.callAnimal(player, horse);
    }

    private void track(Player player, Herd.Entry entry) {
        AbstractHorse horse = live(player, entry);
        Location at = horse != null ? horse.getLocation() : null;
        String world = at != null ? at.getWorld().getName() : entry.world();
        if (!player.getWorld().getName().equals(world)) {
            plugin.lang().send(player, "herd-other-world", "name", name(player, entry), "world", world);
            return;
        }
        tracking.put(player.getUniqueId(), new Tracking(entry.id(), name(player, entry), world, at != null ? at.getX() : entry.x(), at != null ? at.getY() : entry.y(), at != null ? at.getZ() : entry.z(),
                System.currentTimeMillis() + trackMillis));
        plugin.lang().send(player, "herd-tracking", "name", name(player, entry));
    }

    /** Action bar compass for every player who is tracking an animal. */
    private void tick() {
        long now = System.currentTimeMillis();
        // the global timer only hands out work: each tracking player is updated on his own thread (Folia)
        for (Map.Entry<UUID, Tracking> next : tracking.entrySet()) {
            Player player = Bukkit.getPlayer(next.getKey());
            Tracking target = next.getValue();
            if (player == null || !PaddockPlugin.onThread(plugin, player, () -> track(player, target, now))) tracking.remove(next.getKey(), target);
        }
    }

    /** One tracking step on the player's thread; the live animal is only read where this thread owns it. */
    private void track(Player player, Tracking target, long now) {
        UUID id = player.getUniqueId();
        if (tracking.get(id) != target) return;
        if (!player.isOnline() || !player.getWorld().getName().equals(target.world())) { tracking.remove(id, target); return; }
        {
            double x = target.x(), y = target.y(), z = target.z();
            boolean live = false;
            if (Bukkit.getEntity(target.animal()) instanceof AbstractHorse horse && core.tasks().owns(horse) && horse.isValid() && horse.getWorld().equals(player.getWorld())) {
                x = horse.getLocation().getX();
                y = horse.getLocation().getY();
                z = horse.getLocation().getZ();
                live = true;
            }
            Location here = player.getLocation();
            double dx = x - here.getX(), dz = z - here.getZ(), dy = y - here.getY(), blocks = Math.hypot(Math.hypot(dx, dz), dy);
            if (blocks <= FOUND) {
                tracking.remove(id, target);
                plugin.lang().actionBar(player, live ? "herd-found" : "herd-arrived", "name", target.name());
            } else if (now > target.until()) {
                tracking.remove(id, target);
                plugin.lang().actionBar(player, "herd-track-end");
            } else {
                plugin.lang().actionBar(player, "herd-track", "arrow", Herd.arrow(here.getYaw(), dx, dz) + (dy > FOUND ? " ↑" : dy < -FOUND ? " ↓" : ""), "name", target.name(), "distance", Herd.distance(blocks));
            }
        }
    }

    boolean isTracking(Player player) { return tracking.containsKey(player.getUniqueId()); }

    /** Stops tracking for a player (command /paddock herd stop and the herd book's button). */
    boolean stopTracking(Player player) { return tracking.remove(player.getUniqueId()) != null; }
}
