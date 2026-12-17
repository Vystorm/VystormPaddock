package at.esoren.vystormpaddock;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.entity.AbstractHorse;
import org.bukkit.entity.Player;

/**
 * The trusted riders of one horse (1.20.0), shared by the screen ({@link RidersMenu}) and the chest
 * ({@link RidersChest}): what they show, and add and remove through the same code as {@code /paddock trust|untrust}.
 * Trust lives on the live animal, so a horse must be loaded (near a player) to change it; stored animals in the
 * stable keep theirs untouched. Names no panel or picker type, so it loads on every Core. Server thread.
 */
final class Riders {
    private Riders() {}

    /** A trusted rider as the menu lists it. */
    record Rider(UUID id, String name) {}

    /**
     * {@code own}: not somebody else's horse that staff manage, so "every animal of mine" may be offered next to it.
     * {@code loaded}: the horse is loaded and the player may manage it; only then {@code riders} is filled.
     */
    record View(String horseId, String horse, boolean loaded, List<Rider> riders, boolean own) {
        View(String horseId, String horse, boolean loaded, List<Rider> riders) { this(horseId, horse, loaded, riders, true); }
    }

    static View view(PaddockPlugin plugin, Player player, String horseId) {
        AbstractHorse horse = plugin.ownedHorse(player, horseId);
        if (horse == null) return new View(horseId, herdName(plugin, player, horseId), false, List.of());
        List<Rider> riders = new ArrayList<>();
        for (UUID id : plugin.claims().trusted(horse)) {
            String name = Bukkit.getOfflinePlayer(id).getName();
            riders.add(new Rider(id, name == null ? id.toString().substring(0, 8) : name));
        }
        riders.sort(Comparator.comparing(r -> r.name().toLowerCase(Locale.ROOT)));
        return new View(horseId, AnimalFacts.name(horse), true, List.copyOf(riders), player.getUniqueId().equals(plugin.claims().owner(horse)));
    }

    /** The herd book's name of an animal that is not loaded, else "?". */
    private static String herdName(PaddockPlugin plugin, Player player, String horseId) {
        try {
            HerdBook herd = plugin.herdBook();
            if (herd != null) for (Herd.Entry entry : herd.entries(player)) if (entry.id().toString().equals(horseId)) return entry.name();
        } catch (IOException failure) {
            plugin.getLogger().fine("Herd book not readable: " + failure);
        }
        return "?";
    }

    /** Every rider id of the horse now (for the picker's filter), empty when it is not loaded. */
    static java.util.Set<UUID> trusted(PaddockPlugin plugin, Player player, String horseId) {
        AbstractHorse horse = plugin.ownedHorse(player, horseId);
        return horse == null ? java.util.Set.of() : plugin.claims().trusted(horse);
    }

    /** "Trust a player" with a chosen player (picker): the checks of the command, then its answer. */
    static Msg add(PaddockPlugin plugin, Player player, String horseId, UUID other, String name) {
        AbstractHorse horse = checked(plugin, player, horseId);
        if (horse == null) return refusal(plugin, player);
        return plugin.trustMsg(horse, other, name, true);
    }

    /** Remove one rider: the checks of {@code /paddock untrust}, then its answer. */
    static Msg remove(PaddockPlugin plugin, Player player, String horseId, Rider rider) {
        AbstractHorse horse = checked(plugin, player, horseId);
        if (horse == null) return refusal(plugin, player);
        return plugin.trustMsg(horse, rider.id(), rider.name(), false);
    }

    private static AbstractHorse checked(PaddockPlugin plugin, Player player, String horseId) {
        return plugin.ridersAllowed(player) ? plugin.ownedHorse(player, horseId) : null;
    }

    private static Msg refusal(PaddockPlugin plugin, Player player) {
        if (!PaddockPlugin.enabled(plugin, Feature.TRUST)) return new Msg(false, "feature-off");
        if (!player.hasPermission("vystormpaddock.use")) return new Msg(false, "denied");
        return new Msg(false, "riders-not-loaded");
    }
}
