package at.esoren.vystormpaddock;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;

import org.bukkit.command.CommandSender;
import org.bukkit.entity.AbstractHorse;
import org.bukkit.entity.Player;

/** The menus of Paddock: hub, stable (list and chest view), herd, race and training entries, renaming, plus the name lists for command completion. Runs on the viewer's thread. */
final class PaddockMenus {
    private final PaddockPlugin plugin;

    PaddockMenus(PaddockPlugin plugin) { this.plugin = plugin; }

    /** Stable, herd book and races in the Vystorm Core main menu (/vmenu): panels, or chest menu entries if the panels cannot be registered. */
    void registerMenus() {
        try {
            plugin.panels = new PaddockPanels(plugin, plugin.core.gui().panels(), plugin.stable, plugin.herdBook, plugin.raceTracker);
            return;
        } catch (RuntimeException | LinkageError failure) {
            plugin.getLogger().fine("Panels unavailable, using chest menus: " + failure);
        }
        try {
            var gui = plugin.core.gui();
            gui.registerMenu(plugin.host, "stable", plugin.lang.ref("herd-stable"), org.bukkit.Material.CHEST,
                    p -> p.hasPermission("vystormpaddock.use") && PaddockPlugin.on(plugin, Feature.STABLE) && PaddockPlugin.on(plugin, Feature.STABLE_MENU),
                    plugin::openStable, Vystorm.vystorm_core._uiMethods.menu.MenuCategory.CHARACTER.group(), plugin.lang.ref("vmenu-stable-desc"));
            gui.registerMenu(plugin.host, "herd", plugin.lang.ref("vmenu-herd"), org.bukkit.Material.LEAD, p -> p.hasPermission("vystormpaddock.use") && plugin.herdBook.enabled(),
                    plugin.herdBook::open, Vystorm.vystorm_core._uiMethods.menu.MenuCategory.CHARACTER.group(), plugin.lang.ref("vmenu-herd-desc"));
            gui.registerMenu(plugin.host, "races", plugin.lang.ref("vmenu-races"), org.bukkit.Material.GOLDEN_HORSE_ARMOR, p -> p.hasPermission("vystormpaddock.race") && plugin.raceTracker.enabled(),
                    plugin.raceTracker::open, Vystorm.vystorm_core._uiMethods.menu.MenuCategory.COMMUNITY.group(), plugin.lang.ref("vmenu-races-desc"));
        } catch (RuntimeException failure) {
            plugin.getLogger().fine("Main menu entries not available: " + failure);
        }
    }

    void rename(Player player, String[] args) {
        if (PaddockPlugin.off(plugin, player, Feature.RENAME)) return;
        if (args.length < 2) { plugin.lang.send(player, "usage-rename"); return; }
        AbstractHorse horse = PaddockPlugin.ownTarget(plugin, player);
        if (horse != null) plugin.tell(player, rename(player, horse, String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length))));
    }

    /** {@code /paddock rename} on a given animal (the command's looked-at animal, or the menu's). */
    Msg rename(Player player, AbstractHorse horse, String text) {
        if (!PaddockPlugin.on(plugin, Feature.RENAME)) return new Msg(false, "feature-off");
        Msg denied = PaddockPlugin.notOwned(plugin, player, horse);
        if (denied != null) return denied;
        if (Claims.pet(horse)) return new Msg(false, "pet-managed");
        String name = text == null ? "" : text.trim();
        if (name.isEmpty()) return new Msg(false, "animal-rename-hint");
        if (name.length() > 32) name = name.substring(0, 32);
        plugin.core.compat().platform().customName(horse, net.kyori.adventure.text.Component.text(name));
        horse.setCustomNameVisible(false);
        plugin.herdBook.seen(horse);
        return new Msg(true, "renamed", "name", name);
    }

    void openHub(Player player) {
        try { plugin.core.gui().hub().open(player, null); }
        catch (LinkageError olderCore) { plugin.core.gui().openDirectory(player, 0); }
    }

    /** The whistle has a button while calling is on ({@code /paddock call}). */
    boolean canCall(Player player) { return PaddockPlugin.on(plugin, Feature.CALL) && player.hasPermission("vystormpaddock.use"); }

    boolean canRace(Player player) { return plugin.raceTracker != null && plugin.raceTracker.enabled() && player.hasPermission("vystormpaddock.race"); }

    RaceTracker raceTracker() { return plugin.raceTracker; }

    boolean canTrain(Player player) {
        return PaddockPlugin.on(plugin, Feature.TRAINING) && player.hasPermission("vystormpaddock.train") && player.getVehicle() instanceof AbstractHorse;
    }

    void openStable(Player player) {
        plugin.openStable(player, "", 0);
    }

    void openStable(Player player, String search, int page) {
        if (PaddockPlugin.off(plugin, player, Feature.STABLE_MENU) || PaddockPlugin.needs(plugin, player, Feature.STABLE)) return;
        plugin.openStable(player, search, page, StablePage.preferred(player));
    }

    void openStable(Player player, String search, int page, StablePage.Sort sort) {
        if (PaddockPlugin.off(plugin, player, Feature.STABLE_MENU) || PaddockPlugin.needs(plugin, player, Feature.STABLE)) return;
        if (!player.hasPermission("vystormpaddock.use")) { plugin.lang.send(player, "denied"); return; }
        try { PaddockPlugin.owners(plugin).showUnavailable(player); } catch (IOException failure) { plugin.lang.send(player, "failed"); return; }
        StablePage.remember(player, sort);
        if (plugin.panels != null && plugin.panels.openStable(player, search, page, sort)) return;
        plugin.openStableChest(player, search, page, sort);
    }

    void openStableChest(Player player, String search, int page, StablePage.Sort sort) {
        if (!player.hasPermission("vystormpaddock.use")) { plugin.lang.send(player, "denied"); return; }
        try {
            var inventory = StableMenu.build(plugin.core.compat().platform(), plugin.lang, player, plugin.stable.list(player.getUniqueId()), plugin.slots(player), search, page, sort);
            StableMenu.controls(plugin, player, inventory);
            player.openInventory(inventory);
        } catch (IOException failure) {
            plugin.getLogger().log(Level.WARNING, "Could not read stable of " + player.getName(), failure);
            plugin.lang.send(player, "failed");
        }
    }

    /** Called by the stable menu. */
    void summonNumber(Player player, int number) {
        PaddockPlugin.summon(plugin, player, new String[]{"summon", Integer.toString(number)}, null, true);
    }

    void summonId(Player player, String id) {
        PaddockPlugin.summon(plugin, player, new String[]{"summon"}, id, true);
    }

    /** /paddock herd: the herd book menu; /paddock herd stop ends the way-finder. */
    void herd(Player player, String[] args) {
        if (PaddockPlugin.off(plugin, player, Feature.HERD)) return;
        if (args.length >= 2 && args[1].startsWith("track ")) {
            String problem = plugin.herdBook.act(player, args[1].substring(6), "track");
            if (problem != null) plugin.lang.send(player, problem);
            return;
        }
        if (args.length >= 2 && args[1].equalsIgnoreCase("stop")) { plugin.stopTracking(player); return; }
        plugin.herdBook.open(player);
    }

    /** {@code /paddock herd [stop]}: anything but the stop keyword opens the herd book, as before. */
    void herd(Player player, boolean stop) { plugin.herd(player, stop ? new String[]{"herd", "stop"} : new String[]{"herd"}); }

    void stopTracking(Player player) { plugin.lang.send(player, plugin.herdBook.stopTracking(player) ? "herd-track-stopped" : "herd-not-tracking"); }

    void reload(CommandSender sender) {
        PaddockPlugin.load(plugin);
        if (plugin.configProblem != null) { plugin.lang.send(sender, "config-broken", "file", "config.yml", "problem", plugin.configProblem); return; }
        if (plugin.raceTracker.races().broken()) { plugin.lang.send(sender, "config-broken", "file", "races.yml", "problem", plugin.raceTracker.races().problem()); return; }
        plugin.lang.send(sender, "reloaded");
    }

    /** Stable animals for tab completion. */
    List<String> stableNames(Player player, String prefix) {
        try { return Stable.completions(plugin.stable.list(player.getUniqueId()), prefix); }
        catch (IOException failure) { return List.of(); }
    }

    List<String> stableSearch(Player player, String prefix) {
        try {
            return plugin.stable.list(player.getUniqueId()).stream()
                    .flatMap(a -> java.util.stream.Stream.of(a.name(), StableMenu.label(plugin.lang, player, a.type()), a.type().toLowerCase(Locale.ROOT).replace('_', ' ')))
                    .distinct().filter(value -> value.regionMatches(true, 0, prefix, 0, prefix.length())).toList();
        } catch (IOException failure) { return List.of(); }
    }

    List<String> courseNames(String prefix, boolean onlyReady) { return plugin.raceTracker.courseNames(prefix, onlyReady); }

    /**
     * {@code /paddock race [COURSE|stop]}. English {@code stop} always stops; a localized stop word ({@code stopp}) stops
     * unless a course has exactly that name.
     */
    void race(Player player, String course, boolean stopKeyword) {
        if (course == null) { plugin.raceTracker.race(player, new String[]{"race"}); return; }
        boolean stop = stopKeyword && (course.equalsIgnoreCase("stop") || plugin.raceTracker.courseNames(course, false).stream().noneMatch(course::equalsIgnoreCase));
        plugin.raceTracker.race(player, new String[]{"race", stop ? "stop" : course});
    }

    /** {@code /paddock course <action> <course> [blocks]}; the use permission is still required, as before. */
    void course(Player player, String action, String course, String blocks) {
        if (!player.hasPermission("vystormpaddock.use")) { plugin.lang.send(player, "denied"); return; }
        plugin.raceTracker.course(player, blocks == null ? new String[]{"course", action, course} : new String[]{"course", action, course, blocks});
    }}
