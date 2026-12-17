package at.esoren.vystormpaddock;

import Vystorm.vystorm_core.panel.Panel;
import Vystorm.vystorm_core.panel.PanelAction;
import Vystorm.vystorm_core.panel.PanelContext;
import Vystorm.vystorm_core.panel.PanelSpec;
import Vystorm.vystorm_core.panel.Result;
import Vystorm.vystorm_core.panel.Ui;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.Material;
import org.bukkit.entity.AbstractHorse;
import org.bukkit.entity.Player;

/**
 * The menu of one animal (1.24.0), reached from the stable and the herd book: what {@code /paddock info} tells, and
 * claim, rename, offer, trusted riders, compare and release as buttons. The animal id is the panel argument. Every
 * button runs the code of its command and checks again that the player rides the animal or stands next to it
 * ({@link PaddockPlugin#near}). A player on an animal cannot get a screen, so the chest form is what riders see.
 */
final class AnimalMenu {
    static final String PANEL = "animal";

    private final PaddockPlugin plugin;

    AnimalMenu(PaddockPlugin plugin) { this.plugin = plugin; }

    /** What the menu shows; {@code near} false leaves only the hint to go closer. */
    record View(String id, String name, Material icon, boolean near, List<String[]> facts,
                boolean claim, boolean rename, boolean offer, boolean riders, boolean compare, boolean release) {
        static View away(String id, String name) { return new View(id, name, Material.LEAD, false, List.of(), false, false, false, false, false, false); }
    }

    static View view(PaddockPlugin plugin, Player player, String id) {
        AbstractHorse horse = plugin.near(player, id);
        if (horse == null) return View.away(id, plugin.lang().plain(player, "animal-none"));
        boolean claimed = plugin.claims().claimed(horse), pet = Claims.pet(horse);
        boolean yours = claimed && player.getUniqueId().equals(plugin.claims().owner(horse));
        boolean manages = yours || claimed && player.hasPermission("vystormpaddock.bypass");
        return new View(id, plugin.name(player, horse), StableMenu.icon(horse.getType().name()), true, plugin.facts(player, horse),
                !claimed && !pet, manages && !pet && PaddockPlugin.enabled(plugin, Feature.RENAME),
                yours && !pet && plugin.tradeEnabled() && player.hasPermission("vystormpaddock.trade"),
                manages && plugin.ridersAllowed(player), horse instanceof org.bukkit.entity.Horse && PaddockPlugin.enabled(plugin, Feature.INFO), manages);
    }

    // ------------------------------------------------------------------ screen

    PanelSpec spec() {
        PanelSpec.Builder spec = PanelSpec.builder(plugin.lang().ref("animal-none"))
                .access(this::allowed).render(this::render);
        PaddockPicks.contextFallback(spec, (player, arg) -> openChest(plugin, player, arg));
        return spec.build();
    }

    boolean allowed(Player player) {
        return plugin.isEnabled() && player.isOnline() && PaddockPlugin.enabled(plugin, Feature.CLAIMS) && player.hasPermission("vystormpaddock.use");
    }

    /** What the buttons do; an interface so tests can render without a plugin. */
    interface Actions {
        Result claim(PanelAction a);
        Result rename(PanelAction a, String name);
        Result offer(PanelAction a);
        Result release(PanelAction a);
    }

    Panel render(PanelContext ctx) {
        String id = ctx.arg();
        return build(view(plugin, ctx.player(), id), ctx::text, new Actions() {
            @Override public Result claim(PanelAction a) { return run(a, id, horse -> plugin.claim(a.player(), horse)); }
            @Override public Result rename(PanelAction a, String name) { return run(a, id, horse -> plugin.rename(a.player(), horse, name)); }
            @Override public Result release(PanelAction a) { return run(a, id, horse -> plugin.release(a.player(), horse)); }
            @Override public Result offer(PanelAction a) {
                a.closeAndThen(p -> PaddockPicks.pickBuyer(plugin, p, id));
                return Result.ok();
            }
        });
    }

    private Result run(PanelAction a, String id, java.util.function.Function<AbstractHorse, Msg> action) {
        Player player = a.player();
        AbstractHorse horse = plugin.near(player, id);
        Msg msg = !allowed(player) ? new Msg(false, "denied")
                : horse == null ? new Msg(false, "animal-too-far") : action.apply(horse);
        a.refresh();
        String text = plugin.lang().plain(player, msg.key(), msg.args());
        return msg.ok() ? Result.ok(text) : Result.error(text);
    }

    /** The panel from a view; static and free of server calls so tests render it with Core's PanelTesting. */
    static Panel build(View v, RidersMenu.Text t, Actions actions) {
        Panel panel = Panel.page(v.name()).icon(Ui.item(v.icon())).size(Panel.Size.MEDIUM);
        if (!v.near()) panel.child(Ui.text(t.of("animal-too-far")).id("too-far"));
        if (!v.facts().isEmpty()) {
            Ui.Kv facts = Ui.kv().id("facts");
            for (String[] fact : v.facts()) facts.row(t.of(fact[0]), fact[1]);
            panel.child(facts);
        }
        Ui.Section section = Ui.section(t.of("animal-actions")).id("actions").list();
        int buttons = 0;
        if (v.claim()) { buttons++; section.child(Ui.button("claim").label(t.of("animal-claim")).icon(Ui.item(Material.TRIPWIRE_HOOK)).primary()
                .tooltip(t.of("animal-claim-hint")).onClick(actions::claim)); }
        if (v.rename()) { buttons++; section.child(Ui.input("rename", t.of("animal-rename")).value(v.name()).maxLength(32)
                .tooltip(t.of("animal-rename-hint")).onChange(actions::rename)); }
        if (v.riders()) { buttons++; section.child(Ui.button("riders").label(t.of("riders-button")).icon(Ui.item(Material.SADDLE))
                .tooltip(t.of("riders-button-hint")).navigate(RidersMenu.PANEL, v.id())); }
        if (v.offer()) { buttons++; section.child(Ui.button("offer").label(t.of("animal-offer")).icon(Ui.item(Material.EMERALD))
                .tooltip(t.of("animal-offer-hint")).onClick(actions::offer)); }
        if (v.release()) { buttons++; section.child(Ui.button("release").label(t.of("animal-release")).icon(Ui.item(Material.BARRIER)).danger()
                .tooltip(t.of("animal-release-hint")).confirm(t.of("confirm-title"), t.of("release-check", "name", v.name())).onClick(actions::release)); }
        if (buttons > 0) panel.child(section);
        if (v.compare()) panel.child(Ui.text(t.of("animal-compare-how")).id("compare-how").style(Ui.TextStyle.MUTED));
        panel.footer(Ui.button("open-stable").label(t.of("herd-stable")).icon(Ui.item(Material.CHEST)).ghost().navigate("stable", ""));
        return panel;
    }

    // ------------------------------------------------------------------ chest

    static void openChest(PaddockPlugin plugin, Player player, String id) {
        View v = view(plugin, player, id);
        if (!v.near()) { plugin.lang().send(player, "animal-too-far"); return; }
        ChoiceMenu.open(plugin, player, v.name(), choices(plugin, player, v), 0);
    }

    static List<ChoiceMenu.Choice> choices(PaddockPlugin plugin, Player player, View v) {
        RidersMenu.Text t = (key, args) -> plugin.lang().plain(player, key, args);
        List<ChoiceMenu.Choice> out = new ArrayList<>();
        out.add(new ChoiceMenu.Choice(v.icon(), v.name(), v.facts().stream().map(fact -> t.of(fact[0]) + ": " + fact[1]).toList(), null));
        if (v.claim()) out.add(choice(t, Material.TRIPWIRE_HOOK, "animal-claim", () -> act(plugin, player, v.id(), horse -> plugin.claim(player, horse))));
        if (v.rename()) out.add(choice(t, Material.NAME_TAG, "animal-rename", () -> plugin.promptName(player, v.id())));
        if (v.riders()) out.add(choice(t, Material.SADDLE, "riders-button", () -> plugin.openRiders(player, v.id())));
        if (v.offer()) out.add(choice(t, Material.EMERALD, "animal-offer", () -> PaddockPicks.pickBuyer(plugin, player, v.id())));
        if (plugin.canCompare(player)) out.add(choice(t, Material.SPYGLASS, "animal-compare", () -> plugin.compare(player)));
        if (v.release()) out.add(choice(t, Material.BARRIER, "animal-release", () -> plugin.confirm(player, t.of("release-check", "name", v.name()),
                () -> act(plugin, player, v.id(), horse -> plugin.release(player, horse)))));
        out.add(new ChoiceMenu.Choice(Material.CHEST, t.of("herd-stable"), () -> plugin.openStable(player)));
        return out;
    }

    private static ChoiceMenu.Choice choice(RidersMenu.Text t, Material icon, String key, Runnable run) {
        return new ChoiceMenu.Choice(icon, t.of(key), List.of(t.of(key + "-hint")), run);
    }

    /** Runs the command's code on the animal if it is still within reach, then shows the menu again with the new state. */
    private static void act(PaddockPlugin plugin, Player player, String id, java.util.function.Function<AbstractHorse, Msg> action) {
        AbstractHorse horse = plugin.near(player, id);
        if (horse == null) { plugin.lang().send(player, "animal-too-far"); return; }
        plugin.tell(player, player.hasPermission("vystormpaddock.use") ? action.apply(horse) : new Msg(false, "denied"));
        openChest(plugin, player, id);
    }
}
