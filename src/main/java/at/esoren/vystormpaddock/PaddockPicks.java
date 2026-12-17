package at.esoren.vystormpaddock;

import Vystorm.vystorm_core.panel.PanelAction;
import Vystorm.vystorm_core.panel.PanelSpec;
import Vystorm.vystorm_core.panel.Result;
import Vystorm.vystorm_core.picker.PickReturn;
import Vystorm.vystorm_core.picker.PickedPlayer;
import Vystorm.vystorm_core.picker.PlayerPick;
import Vystorm.vystorm_core.picker.PlayerSource;
import java.util.Set;
import java.util.UUID;
import org.bukkit.entity.Player;

/**
 * Everything that names a type of Vystorm Core 0.71.0 (player picker, pick return, chest fallback with context).
 * Only reached after {@code CoreApi.has("player-picker")} or {@code CoreApi.has("panel-fallback-context")}, so the
 * plugin still loads on Core 0.65.0 to 0.70.x.
 */
final class PaddockPicks {
    private PaddockPicks() {}

    /** The riders chest, called with the panel argument (the horse id). */
    @FunctionalInterface interface Chest { void open(Player player, String arg); }

    static void contextFallback(PanelSpec.Builder spec, Chest chest) {
        spec.contextFallback((player, ctx) -> chest.open(player, ctx.arg()));
    }

    /** "Trust a player" on the screen: the picker comes back to the riders panel of this horse. */
    static Result pickRider(PaddockPlugin plugin, PanelAction a, String horseId) {
        return plugin.core().gui().pickers().players(a, pick(plugin, a.player(), horseId));
    }

    /** "Trust a player" in the chest: back to the riders panel of this horse, as a screen if it opens now, else the chest. */
    static void pickRider(PaddockPlugin plugin, Player player, String horseId) {
        plugin.core().gui().pickers().players(plugin.host, player, pick(plugin, player, horseId), PickReturn.panel(plugin.host, RidersMenu.PANEL, horseId));
    }

    /** "Remove from all my animals": a player, then Core's question, then back to the riders of this horse. */
    static void pickRevoke(PaddockPlugin plugin, Player player, String horseId) {
        var lang = plugin.lang();
        PickedPlayer[] chosen = new PickedPlayer[1];
        plugin.core().gui().pickers().players(plugin.host, player, PlayerPick.builder(lang.ref("riders-everywhere"))
                .subtitle(lang.ref("riders-everywhere-hint")).includeSelf(false).single().onPick((who, picks) -> {
                    if (!picks.chosen().isEmpty()) chosen[0] = picks.chosen().getFirst();
                    return Result.ok();
                }).build(), PickReturn.to(who -> {
                    if (chosen[0] == null) plugin.openRiders(who, horseId);
                    else plugin.revokeHerd(who, chosen[0].id(), chosen[0].name());
                }));
    }

    /** "Sell or give away": an online player, then the price, then the offer; the answers are those of the command. */
    static void pickBuyer(PaddockPlugin plugin, Player player, String animalId) {
        var lang = plugin.lang();
        PickedPlayer[] chosen = new PickedPlayer[1];
        plugin.core().gui().pickers().players(plugin.host, player, PlayerPick.builder(lang.ref("animal-offer"))
                .subtitle(lang.ref("animal-offer-hint")).sources(PlayerSource.ONLINE, PlayerSource.NEARBY).includeSelf(false).single().onPick((who, picks) -> {
                    if (!picks.chosen().isEmpty()) chosen[0] = picks.chosen().getFirst();
                    return Result.ok();
                }).build(), PickReturn.to(who -> {
                    if (chosen[0] == null) plugin.openAnimal(who, animalId);
                    else plugin.promptPrice(who, animalId, chosen[0].name());
                }));
    }

    static PlayerPick pick(PaddockPlugin plugin, Player viewer, String horseId) {
        var lang = plugin.lang();
        Set<UUID> already = Set.copyOf(Riders.trusted(plugin, viewer, horseId));
        return PlayerPick.builder(lang.ref("riders-pick-title"))
                .subtitle(lang.ref("riders-pick-subtitle"))
                .includeSelf(false)
                .filter((who, candidate) -> !already.contains(candidate.id()))
                .single()
                .onPick((who, picks) -> {
                    if (picks.chosen().isEmpty()) return Result.ok();
                    PickedPlayer chosen = picks.chosen().getFirst();
                    Msg msg = Riders.add(plugin, who, horseId, chosen.id(), chosen.name());
                    String text = lang.plain(who, msg.key(), msg.args());
                    return msg.ok() ? Result.ok(text) : Result.error(text);
                })
                .build();
    }
}
