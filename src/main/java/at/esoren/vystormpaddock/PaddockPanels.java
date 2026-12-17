package at.esoren.vystormpaddock;

import Vystorm.vystorm_core._uiMethods.menu.MenuCategory;
import Vystorm.vystorm_core.panel.PanelOpenResult;
import Vystorm.vystorm_core.panel.PanelSpec;
import Vystorm.vystorm_core.panel.Panels;
import Vystorm.vystorm_core.panel.PanelsInterface;
import Vystorm.vystorm_core.panel.Result;
import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.UUID;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/** Loaded only behind the Core capability guard; owns registration, snapshots and service adapters. */
final class PaddockPanels implements PaddockPanel.Actions {
    private final PaddockPlugin plugin;
    private final Stable stable;
    private final HerdBook herd;
    private final RaceTracker races;
    private final Panels panels;
    private final Map<String, PaddockPanel> views = new LinkedHashMap<>();
    /** The riders panel is registered (1.20.0). */
    private boolean riders;
    /** The panel of one animal is registered (1.24.0). */
    private boolean animal;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM. HH:mm").withZone(ZoneId.systemDefault());

    /** @param panelsPart Core's panel part, {@code api.gui().panels()} */
    PaddockPanels(PaddockPlugin plugin, PanelsInterface panelsPart, Stable stable, HerdBook herd, RaceTracker races) {
        this.plugin = plugin; this.stable = stable; this.herd = herd; this.races = races;
        panels = panelsPart.of(plugin.host);
        try {
            for (String name : List.of("stable", "herd", "races")) {
                PaddockPanel view = new PaddockPanel((player, state) -> data(player, name, state), this,
                        player -> name.equals("stable") ? new PaddockPanel.State("", 0, StablePage.preferred(player)) : PaddockPanel.State.DEFAULT);
                views.put(name, view);
                PanelSpec.Builder spec = PanelSpec.builder(plugin.lang().ref(PaddockPanel.titleKey(name)))
                        .dialogFallback(true).access(p -> allowed(p, name)).render(view::render).fallback(p -> fallback(p, name));
                spec.menu(name.equals("races") ? MenuCategory.COMMUNITY : MenuCategory.CHARACTER,
                        PaddockPanel.icon(name), plugin.lang().ref("vmenu-" + name + "-desc"));
                panels.register(name, spec.build());
            }
            // 1.20.0: the trusted riders of one horse, reached from the herd book's horse view
            panels.register(RidersMenu.PANEL, new RidersMenu(plugin).spec());
            riders = true;
            // 1.24.0: claim, rename, offer, riders and release of the animal next to the player
            panels.register(AnimalMenu.PANEL, new AnimalMenu(plugin).spec());
            animal = true;
        } catch (RuntimeException | LinkageError failure) {
            close();
            throw failure;
        }
    }

    boolean allowed(Player player, String name) {
        return plugin.isEnabled() && player.isOnline() && PaddockPlugin.enabled(plugin, Feature.CLAIMS)
                && (!name.equals("stable") || PaddockPlugin.enabled(plugin, Feature.STABLE) && PaddockPlugin.enabled(plugin, Feature.STABLE_MENU))
                && player.hasPermission(name.equals("races") ? "vystormpaddock.race" : "vystormpaddock.use")
                && (!name.equals("herd") || herd.enabled()) && (!name.equals("races") || races.enabled());
    }

    boolean open(Player player, String name) {
        if (mounted(player)) { fallback(player, name); return true; }
        try { return panels.open(player, name) != PanelOpenResult.NONE; }
        catch (RuntimeException failure) {
            plugin.getLogger().fine("Could not open " + name + " panel: " + failure);
            return false;
        }
    }

    boolean openStable(Player player, String search, int page, StablePage.Sort sort) {
        views.get("stable").state(player, new PaddockPanel.State(search == null ? "" : search, page, sort));
        return open(player, "stable");
    }

    /** Core shows no screen to a rider and says so in chat each time; riders get the chest form at once instead. */
    private static boolean mounted(Player player) { return player.isInsideVehicle(); }

    private void fallback(Player player, String name) {
        if (name.equals("stable")) {
            PaddockPanel.State state = views.get(name).state(player);
            plugin.openStableChest(player, state.search(), state.page(), state.sort());
        } else if (name.equals("herd")) herd.openChest(player);
        else races.openChest(player);
    }

    void forget(UUID player) { views.values().forEach(view -> view.forget(player)); }

    /** The trusted riders menu of a horse; false when the player ends up nowhere (the caller opens the chest). */
    boolean openRiders(Player player, String horseId) {
        if (!riders || mounted(player)) return false;
        try { return panels.open(player, RidersMenu.PANEL, horseId) != PanelOpenResult.NONE; }
        catch (RuntimeException failure) {
            plugin.getLogger().fine("Could not open riders panel: " + failure);
            return false;
        }
    }

    /** The menu of one animal; false when the player ends up nowhere (the caller opens the chest). */
    boolean openAnimal(Player player, String id) {
        if (!animal || mounted(player)) return false;
        try { return panels.open(player, AnimalMenu.PANEL, id) != PanelOpenResult.NONE; }
        catch (RuntimeException failure) {
            plugin.getLogger().fine("Could not open animal panel: " + failure);
            return false;
        }
    }

    void close() {
        List<String> names = new ArrayList<>(views.keySet());
        if (animal) names.add(AnimalMenu.PANEL);
        if (riders) names.add(RidersMenu.PANEL);
        for (String name : names) {
            try { panels.unregister(name); }
            catch (RuntimeException failure) { plugin.getLogger().fine("Could not unregister panel: " + failure); }
        }
        views.clear();
        riders = false;
        animal = false;
    }

    private String text(Player player, String key, Object... args) { return plugin.lang().plain(player, key, args); }
    private static PaddockPanel.Field field(String key, String value) { return new PaddockPanel.Field("panel." + key, value); }

    private PaddockPanel.Data data(Player player, String name, PaddockPanel.State state) {
        List<PaddockPanel.Row> rows = new ArrayList<>();
        int count = 0, capacity = 0, page = 0, pages = 1;
        String empty = text(player, name.equals("stable") ? "menu-no-matches" : name.equals("herd") ? "herd-empty" : "race-none");
        try {
            if (name.equals("stable")) {
                List<Stable.Stored> animals = stable.list(player.getUniqueId());
                StablePage found = StablePage.of(animals, state.search(), state.page(), state.sort(), PaddockPanel.PAGE_SIZE, type -> type(player, type));
                count = animals.size(); capacity = plugin.slots(player); page = found.number(); pages = found.pages();
                for (Stable.Stored animal : found.animals()) rows.add(new PaddockPanel.Row(animal.id(), StableMenu.name(plugin.lang(), player, animal), StableMenu.icon(animal.type()),
                        type(player, animal.type()), List.of(field("type", type(player, animal.type())),
                        field("stored", DATE.format(Instant.ofEpochMilli(animal.storedAt())))), List.of()));
            } else if (name.equals("herd")) {
                var here = player.getLocation();
                for (Herd.Entry entry : herd.entries(player)) {
                    var live = Bukkit.getEntity(entry.id());
                    String where = here.getWorld().getName().equals(entry.world())
                            ? text(player, "herd-away", "distance", Herd.distance(Math.hypot(entry.x() - here.getX(), entry.z() - here.getZ())))
                            : text(player, "herd-elsewhere");
                    rows.add(new PaddockPanel.Row(entry.id().toString(), herd.name(player, entry), StableMenu.icon(entry.type()), where,
                            List.of(field("type", type(player, entry.type())), field("world", entry.world()),
                                    field("place", Math.round(entry.x()) + " " + Math.round(entry.y()) + " " + Math.round(entry.z())),
                                    field("seen", DATE.format(Instant.ofEpochMilli(entry.seen()))),
                                    field("status", text(player, live != null && live.isValid() ? "herd-loaded" : "herd-unloaded"))), List.of()));
                }
            } else {
                for (Races.Course course : races.readyCourses()) {
                    List<Races.Time> top = Races.top(course, 10);
                    Races.Time mine = course.times().get(player.getUniqueId());
                    String none = text(player, "panel.none");
                    String record = top.isEmpty() ? none : Races.time(top.getFirst().millis()) + " (" + top.getFirst().name() + ")";
                    String best = mine == null ? none : Races.time(mine.millis()) + " (#" + Races.rank(course, player.getUniqueId()) + ")";
                    List<String> records = new ArrayList<>();
                    for (int i = 0; i < top.size(); i++) records.add(text(player, "race-top-entry", "rank", i + 1,
                            "player", top.get(i).name(), "time", Races.time(top.get(i).millis())));
                    double[] start = course.points().getFirst();
                    rows.add(new PaddockPanel.Row(course.name(), course.display(), PaddockPanel.icon(name), course.world(),
                            List.of(field("world", course.world()), field("place", Math.round(start[0]) + " " + Math.round(start[1]) + " " + Math.round(start[2])),
                                    field("checkpoints", Integer.toString(course.points().size() - 2)), field("record", record), field("best", best)), records));
                }
            }
            if (!name.equals("stable")) {
                count = rows.size();
                pages = Math.max(1, (count + PaddockPanel.PAGE_SIZE - 1) / PaddockPanel.PAGE_SIZE);
                page = Math.clamp(state.page(), 0, pages - 1);
                rows = new ArrayList<>(rows.subList(page * PaddockPanel.PAGE_SIZE, Math.min(count, (page + 1) * PaddockPanel.PAGE_SIZE)));
            }
        } catch (IOException failure) {
            plugin.getLogger().log(Level.WARNING, "Could not read " + name + " panel", failure);
            rows.clear(); empty = text(player, "failed");
        }
        List<String> navigation = new ArrayList<>(List.of("stable", "herd", "races").stream().filter(n -> !n.equals(name) && allowed(player, n)).toList());
        if (name.equals("stable")) {
            navigation.add("hub");
            if (plugin.canTrain(player)) navigation.add("training");
        }
        if (name.equals("races") && plugin.canBet(player)) navigation.add("bets");
        var horse = name.equals("stable") ? plugin.target(player) : null;
        return new PaddockPanel.Data(name, text(player, PaddockPanel.titleKey(name)), text(player, "panel.entries", "count", count),
                PaddockPanel.icon(name), List.copyOf(rows), page, pages, count, capacity, navigation, empty,
                riders && name.equals("herd") && plugin.ridersAllowed(player), horse == null ? null : new PaddockPanel.Target(horse.getUniqueId(), AnimalFacts.name(horse)), extras(player, name, rows));
    }

    /** The everyday actions of a menu; each one is offered under the conditions of its command and checked again by it. */
    private PaddockPanel.Extras extras(Player player, String name, List<PaddockPanel.Row> rows) {
        List<PaddockPanel.Extra> answers = new ArrayList<>(), buttons = new ArrayList<>();
        java.util.Set<String> near = new java.util.HashSet<>();
        String offerText = null, hint = null;
        if (name.equals("stable")) {
            TradeOffers.Offer offer = plugin.openOffer(player);
            if (offer != null) {
                offerText = plugin.offerText(player, offer);
                answers.add(new PaddockPanel.Extra("accept", offer.id().toString(), text(player, "offer-accept"), org.bukkit.Material.LIME_DYE, plugin.buyCheck(player, offer), true));
                answers.add(new PaddockPanel.Extra("decline", offer.id().toString(), text(player, "offer-decline"), org.bukkit.Material.RED_DYE, null, true));
            }
            if (plugin.canCall(player)) buttons.add(new PaddockPanel.Extra("whistle", text(player, "whistle"), org.bukkit.Material.GOAT_HORN, true));
        } else if (name.equals("herd")) {
            for (PaddockPanel.Row row : rows) if (plugin.near(player, row.id()) != null) near.add(row.id());
            if (herd.isTracking(player)) buttons.add(new PaddockPanel.Extra("track-stop", text(player, "track-stop"), org.bukkit.Material.BARRIER, false));
        } else {
            for (Races.Course course : races.joinable(player)) buttons.add(new PaddockPanel.Extra("race-join", course.name(),
                    text(player, "race-start", "course", course.display()), org.bukkit.Material.LIME_DYE, null, true));
            if (races.racing(player)) buttons.add(new PaddockPanel.Extra("race-stop", text(player, "race-stop"), org.bukkit.Material.BARRIER, true));
            else if (!rows.isEmpty()) hint = text(player, "race-start-how");
            if (races.recordAlerts()) buttons.add(alerts(player, "records"));
            if (plugin.canBet(player)) buttons.add(alerts(player, "bets"));
        }
        return new PaddockPanel.Extras(offerText, answers, buttons, hint, near);
    }

    private PaddockPanel.Extra alerts(Player player, String kind) {
        return new PaddockPanel.Extra("alerts-" + kind, text(player, "alerts-" + kind + "-state", "state", plugin.alertState(player, kind)),
                org.bukkit.Material.BELL, false);
    }

    private Result result(Player player, Msg msg) {
        String text = text(player, msg.key(), msg.args());
        return msg.ok() ? Result.ok(text) : Result.error(text);
    }

    private String type(Player player, String type) {
        String key = "panel.types." + type.toLowerCase(java.util.Locale.ROOT);
        return text(player, plugin.lang().plain("en", key).equals(key) ? "panel.types.other" : key);
    }

    @Override public Result act(Player player, String action, String id) {
        String name = switch (action) {
            case "summon", "store", "accept", "decline", "whistle" -> "stable";
            case "race-info", "race-join", "race-stop", "alerts-records", "alerts-bets" -> "races";
            default -> "herd";
        };
        if (!allowed(player, name)) {
            plugin.lang().send(player, "denied");
            return Result.error(text(player, "denied"));
        }
        switch (action) {
            case "accept", "decline" -> {
                if (!player.hasPermission("vystormpaddock.trade")) { plugin.lang().send(player, "denied"); return Result.error(text(player, "denied")); }
                if (action.equals("accept")) plugin.accept(player, id); else plugin.decline(player, id);
                return Result.ok();
            }
            case "whistle" -> { plugin.call(player); return Result.ok(); }
            case "race-join" -> { races.join(player, id); return Result.ok(); }
            case "race-stop" -> { races.race(player, new String[]{"race", "stop"}); return Result.ok(); }
            case "alerts-records", "alerts-bets" -> { return result(player, plugin.toggleAlerts(player, action.substring("alerts-".length()))); }
            case "track-stop" -> { return result(player, new Msg(true, herd.stopTracking(player) ? "herd-track-stopped" : "herd-not-tracking")); }
            default -> { }
        }
        if (action.equals("summon")) plugin.summonId(player, id);
        else if (action.equals("store")) {
            if (!plugin.store(player, UUID.fromString(id))) return Result.error(text(player, "failed"));
        }
        else if (action.equals("race-info")) races.showCourse(player, id);
        else {
            String error = herd.act(player, id, action);
            if (error != null) {
                plugin.lang().send(player, error);
                return Result.error(text(player, error));
            }
        }
        return Result.ok();
    }

    @Override public void navigate(Player player, String destination) {
        boolean accessible = switch (destination) {
            case "hub" -> allowed(player, "stable");
            case "training" -> allowed(player, "stable") && plugin.canTrain(player);
            case "bets" -> allowed(player, "races") && plugin.canBet(player);
            default -> allowed(player, destination);
        };
        if (!accessible) { plugin.lang().send(player, "denied"); return; }
        switch (destination) {
            case "hub" -> plugin.openHub(player);
            case "training" -> plugin.training().open(player);
            case "bets" -> plugin.openBets(player);
            case "stable" -> plugin.openStable(player);
            case "herd" -> herd.open(player);
            case "races" -> races.open(player);
            default -> { }
        }
    }
}
