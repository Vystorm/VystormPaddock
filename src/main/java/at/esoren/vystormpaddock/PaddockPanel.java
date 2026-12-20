package at.esoren.vystormpaddock;

import Vystorm.vystorm_core.panel.Panel;
import Vystorm.vystorm_core.panel.PanelContext;
import Vystorm.vystorm_core.panel.Result;
import Vystorm.vystorm_core.panel.Ui;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Material;
import org.bukkit.entity.Player;

/** Shared, pure list/detail layout for the stable, herd book and race courses. Server thread only. */
final class PaddockPanel {
    static final int PAGE_SIZE = 8;
    record Field(String key, String value) {}
    record Row(String id, String name, Material icon, String subtitle, List<Field> fields, List<String> records) {}
    /** {@code riders} (1.20.0): the herd book's horse view leads to the trusted riders menu. */
    record Target(UUID id, String name) {}
    record Data(String name, String title, String subtitle, Material icon, List<Row> rows,
                int page, int pages, int count, int capacity, List<String> navigation, String empty, boolean riders, Target target, Extras extras) {
        Data(String name, String title, String subtitle, Material icon, List<Row> rows, int page, int pages, int count,
             int capacity, List<String> navigation, String empty, boolean riders, Target target) {
            this(name, title, subtitle, icon, rows, page, pages, count, capacity, navigation, empty, riders, target, Extras.NONE);
        }
        Data(String name, String title, String subtitle, Material icon, List<Row> rows, int page, int pages, int count,
             int capacity, List<String> navigation, String empty, boolean riders) {
            this(name, title, subtitle, icon, rows, page, pages, count, capacity, navigation, empty, riders, null);
        }
        Data(String name, String title, String subtitle, Material icon, List<Row> rows,
             int page, int pages, int count, int capacity, List<String> navigation, String empty) {
            this(name, title, subtitle, icon, rows, page, pages, count, capacity, navigation, empty, false);
        }
    }
    /** A button for an everyday action (1.24.0); {@code close}: the answer comes in chat, so the menu closes first. */
    record Extra(String action, String id, String label, Material icon, String question, boolean close) {
        Extra(String action, String label, Material icon, boolean close) { this(action, "", label, icon, null, close); }
    }
    /**
     * Everyday actions next to the list: {@code offer} with its {@code answers} stands above it, {@code buttons} in the
     * footer, {@code hint} below the list, and the animals of {@code near} have a "manage" button.
     */
    record Extras(String offer, List<Extra> answers, List<Extra> buttons, String hint, java.util.Set<String> near) {
        static final Extras NONE = new Extras(null, List.of(), List.of(), null, java.util.Set.of());
    }
    record State(String search, int page, StablePage.Sort sort) {
        static final State DEFAULT = new State("", 0, StablePage.Sort.OLDEST);
    }
    interface Source { Data read(Player player, State state); }
    interface Actions {
        Result act(Player player, String action, String id);
        void navigate(Player player, String destination);
    }
    interface Changes {
        void select(Player player, String id);
        void state(Player player, State state);
    }

    private final java.util.function.Function<Player, State> initialState;
    private final Source source;
    private final Actions actions;
    private final Map<UUID, String> selected = java.util.Collections.synchronizedMap(new HashMap<>());
    private final Map<UUID, State> states = java.util.Collections.synchronizedMap(new HashMap<>());
    private final Changes changes = new Changes() {
        public void select(Player player, String id) { selected.put(player.getUniqueId(), id); }
        public void state(Player player, State state) {
            states.put(player.getUniqueId(), state);
            selected.remove(player.getUniqueId());
        }
    };

    PaddockPanel(Source source, Actions actions) { this(source, actions, player -> State.DEFAULT); }
    PaddockPanel(Source source, Actions actions, java.util.function.Function<Player, State> initialState) {
        this.source = source;
        this.actions = actions;
        this.initialState = initialState;
    }
    State state(Player player) { return states.computeIfAbsent(player.getUniqueId(), id -> initialState.apply(player)); }
    void state(Player player, State state) { changes.state(player, state); }
    void forget(UUID player) { selected.remove(player); states.remove(player); }

    Panel render(PanelContext ctx) {
        State state = state(ctx.player());
        return panel(ctx, source.read(ctx.player(), state), state, selected.get(ctx.player().getUniqueId()), actions, changes);
    }

    static Panel panel(PanelContext ctx, Data data, State state, String selected, Actions actions, Changes changes) {
        Row chosen = data.rows().stream().filter(r -> r.id().equals(selected)).findFirst()
                .orElse(data.rows().isEmpty() ? null : data.rows().getFirst());
        Ui.ListView list = Ui.list("entries").empty(data.empty())
                .items(data.rows(), r -> Ui.listItem(r.id(), r.name()).icon(Ui.item(r.icon())).subtitle(r.subtitle()))
                .selected(chosen == null ? null : chosen.id()).onSelect((a, id) -> {
                    if (data.rows().stream().noneMatch(r -> r.id().equals(id))) return Result.error(ctx.text("failed"));
                    changes.select(a.player(), id); a.refresh(); return Result.ok();
                }).grow(2);
        Ui.Box detail = Ui.col().gap(6).grow(3);
        if (chosen != null) {
            detail.child(Ui.heading(chosen.name()).level(2));
            Ui.Kv fields = Ui.kv().id("details");
            chosen.fields().forEach(f -> fields.row(ctx.text(f.key()), f.value()));
            if (data.name().equals("races")) {
                Ui.Box records = Ui.col().id("records");
                if (chosen.records().isEmpty()) records.child(Ui.text(ctx.text("race-top-empty")));
                else chosen.records().forEach(line -> records.child(Ui.text(line)));
                detail.child(Ui.tabs("course-tabs").tab("details", ctx.text("panel.details"), fields)
                        .tab("records", ctx.text("panel.records"), records));
            } else detail.child(fields);
            switch (data.name()) {
                case "stable" -> detail.child(action(ctx, actions, "summon", chosen).primary());
                case "herd" -> {
                    detail.children(action(ctx, actions, "track", chosen).primary(),
                        action(ctx, actions, "call", chosen));
                    if (data.extras().near().contains(chosen.id())) detail.child(manage(ctx, chosen.id(), chosen.name()));
                    if (data.riders()) detail.child(Ui.button("riders").label(ctx.text("riders-button")).icon(Ui.item(Material.SADDLE))
                            .tooltip(ctx.text("riders-button-hint")).navigate(RidersMenu.PANEL, chosen.id()));
                    // 1.26.0: the destructive button comes last
                    detail.child(action(ctx, actions, "remove", chosen).danger().confirm(ctx.text("panel.remove"),
                            ctx.text("panel.remove-confirm", "name", chosen.name())));
                }
                case "races" -> detail.child(action(ctx, actions, "race-info", chosen).primary());
                default -> throw new IllegalArgumentException(data.name());
            }
        } else if (!data.rows().isEmpty()) detail.child(Ui.text(data.empty()).id("empty"));
        // 1.26.0: an empty list already says "No matching animals"; the detail column does not repeat it

        Panel panel = Panel.page(data.title()).icon(Ui.item(data.icon())).size(Panel.Size.LARGE);
        // 1.26.0: the stable's capacity bar already counts the animals; no second "3 entries" line there
        if (!data.name().equals("stable")) panel.subtitle(data.subtitle());
        if (data.name().equals("stable")) {
            Target target = data.target();
            if (data.extras().offer() != null) panel.child(Ui.section(data.extras().offer()).id("offer")
                    .child(Ui.row().gap(8).children(data.extras().answers().stream().map(extra -> extra(ctx, actions, extra)).toArray(Ui.Button[]::new))));
            if (target != null) detail.child(manage(ctx, target.id().toString(), target.name()));
            Ui.Button store = Ui.button("store").label(target == null ? ctx.text("store-target") : ctx.text("store-animal", "name", target.name()));
            if (target == null) store.tooltip(ctx.text("store-target-hint"));
            detail.child(store.disabled(target == null).onClick(a -> {
                        if (target == null) return Result.error(ctx.text("no-target"));
                        Result result = actions.act(a.player(), "store", target.id().toString());
                        if (result.success()) a.refresh();
                        return result;
                    }));
            panel.child(Ui.input("search", ctx.text("panel.search")).placeholder(ctx.text("panel.search-hint")).value(state.search()).maxLength(100)
                    .search((a, query) -> {
                        changes.state(a.player(), new State(query, 0, state.sort())); a.refresh(); return Result.ok();
                    }));
            Ui.Select sort = Ui.select("sort", ctx.text("panel.sort")).value(state.sort().name());
            for (StablePage.Sort value : StablePage.Sort.values())
                sort.option(value.name(), ctx.text("panel.sort-" + value.name().toLowerCase(java.util.Locale.ROOT)));
            panel.child(sort.onChange((a, value) -> {
                try {
                    StablePage.Sort sortChoice = StablePage.Sort.valueOf(value);
                    StablePage.remember(a.player(), sortChoice);
                    changes.state(a.player(), new State(state.search(), 0, sortChoice));
                } catch (IllegalArgumentException invalid) { return Result.error(ctx.text("failed")); }
                a.refresh(); return Result.ok();
            }));
            panel.child(Ui.progress(Math.min(data.count(), Math.max(1, data.capacity())), Math.max(1, data.capacity()))
                    .id("capacity").label(ctx.text("menu-title", "count", data.count(), "max", data.capacity())));
        }
        panel.child(Ui.row().gap(8).children(list, detail));
        if (data.extras().hint() != null) panel.child(Ui.text(data.extras().hint()).id("hint").style(Ui.TextStyle.MUTED));
        if (data.pages() > 1) panel.child(Ui.badge(ctx.text("panel.page", "page", data.page() + 1, "pages", data.pages())).id("page"));
        // 1.26.0: everyday actions (whistle, join a race) first, then paging and the other menus
        for (Extra extra : data.extras().buttons()) panel.footer(extra(ctx, actions, extra).ghost());
        // 1.26.0: page arrows only when there is a second page
        if (data.pages() > 1) panel.footer(page(ctx, "previous", data.page() - 1, data.page() == 0, state, changes),
                page(ctx, "next", data.page() + 1, data.page() + 1 >= data.pages(), state, changes));
        for (String destination : data.navigation()) {
            panel.footer(Ui.button("open-" + destination).label(ctx.text(titleKey(destination)))
                    .icon(Ui.item(icon(destination))).ghost().onClick(a -> {
                        a.closeAndThen(p -> actions.navigate(p, destination)); return Result.ok();
                    }));
        }
        return panel;
    }

    private static Ui.Button manage(PanelContext ctx, String id, String name) {
        return Ui.button("manage").label(ctx.text("animal-manage", "name", name)).icon(Ui.item(Material.NAME_TAG))
                .tooltip(ctx.text("animal-manage-hint")).navigate(AnimalMenu.PANEL, id);
    }

    private static Ui.Button extra(PanelContext ctx, Actions actions, Extra extra) {
        Ui.Button button = Ui.button(extra.action()).label(extra.label()).icon(Ui.item(extra.icon())).onClick(a -> {
            if (extra.close()) { a.closeAndThen(p -> actions.act(p, extra.action(), extra.id())); return Result.ok(); }
            Result result = actions.act(a.player(), extra.action(), extra.id());
            a.refresh();
            return result;
        });
        return extra.question() == null ? button : button.confirm(ctx.text("confirm-title"), extra.question());
    }

    private static Ui.Button action(PanelContext ctx, Actions actions, String action, Row row) {
        return Ui.button(action).label(ctx.text("panel." + action)).icon(Ui.item(switch (action) {
            case "summon" -> Material.SADDLE;
            case "track" -> Material.COMPASS;
            case "call" -> Material.LEAD;
            case "remove" -> Material.BARRIER;
            default -> Material.GOLDEN_HORSE_ARMOR;
        })).onClick(a -> {
            if (action.equals("remove")) {
                Result result = actions.act(a.player(), action, row.id());
                if (result.success()) a.refresh();
                return result;
            }
            a.closeAndThen(p -> actions.act(p, action, row.id()));
            return Result.ok();
        });
    }

    private static Ui.Button page(PanelContext ctx, String direction, int page, boolean disabled, State state, Changes changes) {
        return Ui.button(direction).label(ctx.text("menu-" + direction)).icon(Ui.item(Material.ARROW)).ghost()
                .disabled(disabled).onClick(a -> {
                    if (disabled) return Result.error(ctx.text("failed"));
                    changes.state(a.player(), new State(state.search(), Math.max(0, page), state.sort()));
                    a.refresh(); return Result.ok();
                });
    }

    static String titleKey(String name) {
        return switch (name) { case "hub" -> "hub-menu"; case "training" -> Feature.TRAINING.label(); case "bets" -> "bet-menu"; case "stable" -> "herd-stable"; case "herd" -> "vmenu-herd"; default -> "vmenu-races"; };
    }
    static Material icon(String name) {
        return switch (name) { case "hub" -> Material.COMPASS; case "training" -> Material.HAY_BLOCK; case "bets" -> Material.GOLD_INGOT; case "stable" -> Material.CHEST; case "herd" -> Material.LEAD; default -> Material.GOLDEN_HORSE_ARMOR; };
    }
}
