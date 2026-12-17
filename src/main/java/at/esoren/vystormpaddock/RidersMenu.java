package at.esoren.vystormpaddock;

import Vystorm.vystorm_core.CoreApi;
import Vystorm.vystorm_core.panel.Panel;
import Vystorm.vystorm_core.panel.PanelAction;
import Vystorm.vystorm_core.panel.PanelContext;
import Vystorm.vystorm_core.panel.PanelSpec;
import Vystorm.vystorm_core.panel.Result;
import Vystorm.vystorm_core.panel.Ui;
import org.bukkit.Material;
import org.bukkit.entity.Player;

/**
 * The trusted riders menu of one horse (1.20.0) as a Vystorm Screen or client-mod panel; the horse id is the panel
 * argument. The herd book's horse view leads here ("Trusted riders"). Riders are listed with a remove button each,
 * and "Trust a player" opens Core's player picker (behind {@code CoreApi.has("player-picker")}, through
 * {@link PaddockPicks}) or asks for the name in a Core text prompt. Loaded only through {@link PaddockPanels}.
 */
final class RidersMenu {
    static final String PANEL = "riders";

    private final PaddockPlugin plugin;

    RidersMenu(PaddockPlugin plugin) { this.plugin = plugin; }

    PanelSpec spec() {
        PanelSpec.Builder spec = PanelSpec.builder(plugin.lang().ref("riders-button"))
                .access(plugin::ridersAllowed).render(this::render);
        // the chest gets the panel argument (the horse) on Core 0.71.0; before, the horse the menu was last opened for
        if (has("panel-fallback-context")) PaddockPicks.contextFallback(spec, (player, arg) -> RidersChest.open(plugin, player, arg));
        else spec.fallback(player -> RidersChest.open(plugin, player, plugin.riderTarget(player)));
        return spec.build();
    }

    static boolean has(String capability) {
        try { return CoreApi.has(capability); } catch (RuntimeException | LinkageError old) { return false; }
    }

    /** What the buttons do; an interface so tests can render without a plugin. */
    interface Actions {
        Result add(PanelAction a);
        Result remove(PanelAction a, Riders.Rider rider);
        /** Takes the trust of one player back on every animal ({@code /paddock untrust NAME herd}). */
        Result removeEverywhere(PanelAction a);
    }

    /** Texts with placeholders ({@code ctx::text} in game). */
    @FunctionalInterface interface Text { String of(String key, Object... placeholders); }

    Panel render(PanelContext ctx) {
        String horseId = ctx.arg();
        Riders.View view = Riders.view(plugin, ctx.player(), horseId);
        return build(view, ctx::text, has("panel-list-layout"), new Actions() {
            @Override public Result add(PanelAction a) { return RidersMenu.this.add(a, horseId); }
            @Override public Result remove(PanelAction a, Riders.Rider rider) { return result(a, Riders.remove(plugin, a.player(), horseId, rider)); }
            @Override public Result removeEverywhere(PanelAction a) {
                a.closeAndThen(p -> PaddockPicks.pickRevoke(plugin, p, horseId));
                return Result.ok();
            }
        });
    }

    /**
     * The panel from a view; static and free of server calls so tests render it with Core's PanelTesting.
     * {@code lists}: Core 0.66.0's list rows ({@code Ui.Section.list()}) exist.
     */
    static Panel build(Riders.View v, Text t, boolean lists, Actions actions) {
        Panel panel = Panel.page(t.of("riders-title", "name", v.horse())).icon(Ui.item(Material.LEAD)).size(Panel.Size.MEDIUM);
        Ui.Section section = Ui.section(t.of("riders-section", "count", v.riders().size())).id("riders");
        if (lists) section.list();
        if (!v.loaded()) {
            section.child(Ui.text(t.of("riders-not-loaded")).id("not-loaded"));
        } else {
            section.child(Ui.button("trust-add").label(t.of("riders-add")).icon(Ui.item(Material.NAME_TAG)).primary()
                    .tooltip(t.of("riders-add-hint", "name", v.horse())).onClick(actions::add));
            if (v.riders().isEmpty()) section.child(Ui.text(t.of("riders-none", "name", v.horse())).id("none"));
            for (Riders.Rider rider : v.riders()) {
                section.child(Ui.button("rider-" + rider.id()).label(rider.name()).icon(Ui.item(Material.PLAYER_HEAD)).danger()
                        .tooltip(t.of("riders-remove-hint"))
                        .confirm(t.of("riders-remove-title"), t.of("riders-remove-text", "player", rider.name(), "name", v.horse()))
                        .onClick(a -> actions.remove(a, rider)));
            }
        }
        panel.child(section);
        Ui.Section everywhere = Ui.section(t.of("riders-everywhere-section")).id("everywhere");
        if (lists) everywhere.list();
        if (v.own()) panel.child(everywhere.child(Ui.button("untrust-herd").label(t.of("riders-everywhere"))
                .icon(Ui.item(Material.SHEARS)).tooltip(t.of("riders-everywhere-hint")).onClick(actions::removeEverywhere)));
        panel.footer(Ui.button("open-herd").label(t.of("vmenu-herd")).icon(Ui.item(Material.LEAD)).ghost().navigate("herd", ""));
        return panel;
    }

    private Result add(PanelAction a, String horseId) {
        Player player = a.player();
        if (Riders.view(plugin, player, horseId).loaded() && has("player-picker")) {
            try { return PaddockPicks.pickRider(plugin, a, horseId); }
            catch (LinkageError olderCore) { plugin.getLogger().fine("Player picker not available: " + olderCore); }
        }
        // no picker: the Core text prompt, then back to this menu
        a.closeAndThen(p -> plugin.promptRider(p, horseId));
        return Result.ok();
    }

    private Result result(PanelAction a, Msg msg) {
        a.refresh();
        String text = plugin.lang().plain(a.player(), msg.key(), msg.args());
        return msg.ok() ? Result.ok(text) : Result.error(text);
    }
}
