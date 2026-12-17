package at.esoren.vystormpaddock;

import Vystorm.vystorm_core.API;
import Vystorm.vystorm_core.CoreApi;
import Vystorm.vystorm_core._coreMethods.eventRegulator.EventStage;
import Vystorm.vystorm_core._coreMethods.eventRegulator.EventStages;
import Vystorm.vystorm_core.commands.Arg;
import Vystorm.vystorm_core.commands.CommandSpec;
import Vystorm.vystorm_core.lang.Lang;
import at.esoren.vystormpaddock.PaddockFlags.Key;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;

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

/** The {@code /paddock} command tree for Vystorm Core and its completion helpers. Built on the server thread; handlers run where Core calls them. */
final class PaddockCommands {
    private PaddockCommands() {}

    // ------------------------------------------------------------------ commands

    /**
     * {@code /paddock} as a Vystorm Core command tree: names, aliases, usage and help come from
     * {@code commands.paddock.*} in the language files ({@code /pferdekoppel rufen}, {@code /马场 召唤}); English always
     * works. {@code p} may be {@code null} in tests that only inspect names and help.
     *
     * <p>Since 1.24.0 everyday actions live in the menus: their commands still run, but help and tab completion list
     * them only for players the menus cannot serve ({@link #inMenu}).
     */
    static CommandSpec commandSpec(PaddockPlugin p) {
        return CommandSpec.command("paddock")
                .aliases("stable")
                .executes(ctx -> { if (ctx.sender() instanceof org.bukkit.entity.Player player && player.hasPermission("vystormpaddock.use")) p.openStable(player); else p.lang.send(ctx.sender(), "command-help-hint"); })
                .sub("claim", s -> inMenu(s, p, Feature.CLAIMS).permission("vystormpaddock.use").playerOnly().executes(ctx -> p.claim(ctx.player())))
                .sub("release", s -> inMenu(s, p, Feature.CLAIMS).permission("vystormpaddock.use").playerOnly().executes(ctx -> p.release(ctx.player())))
                .sub("offer", s -> inMenu(s, p, Feature.TRADE).permission("vystormpaddock.trade").playerOnly().arg(Arg.playerName("player")).arg(Arg.word("price").optional().suggests(List.of("0", "10", "100")))
                        .executes(ctx -> p.offer(ctx.player(), ctx.get("player"), ctx.get("price"))))
                .sub("accept", s -> inMenu(s, p, Feature.TRADE).permission("vystormpaddock.trade").playerOnly().arg(offerArg(p)).executes(ctx -> p.accept(ctx.player(), ctx.get("offer"))))
                .sub("decline", s -> inMenu(s, p, Feature.TRADE).permission("vystormpaddock.trade").playerOnly().arg(offerArg(p)).executes(ctx -> p.decline(ctx.player(), ctx.get("offer"))))
                .sub("trust", s -> inMenu(s, p, Feature.TRUST).permission("vystormpaddock.use").playerOnly().arg(Arg.playerName("player"))
                        .executes(ctx -> p.trust(ctx.player(), new String[]{"trust", ctx.get("player")}, true)))
                .sub("untrust", s -> inMenu(s, p, Feature.TRUST).permission("vystormpaddock.use").playerOnly().arg(Arg.playerName("player"))
                        .arg(Arg.word("scope").optional().suggests(List.of("herd")))
                        .executes(ctx -> {
                            if ("herd".equalsIgnoreCase(ctx.get("scope"))) p.revokeHerd(ctx.player(), ctx.get("player"));
                            else p.trust(ctx.player(), new String[]{"untrust", ctx.get("player")}, false);
                        }))
                .sub("info", s -> inMenu(s, p, Feature.INFO).permission("vystormpaddock.use").playerOnly().executes(ctx -> p.info(ctx.player())))
                .sub("train",s->inMenu(s, p, Feature.TRAINING).permission("vystormpaddock.train").playerOnly().arg(Arg.word("exercise").optional().suggests((ctx,prefix)->List.of(ctx.valueName("ride"),ctx.valueName("jump"),ctx.valueName("status"),ctx.valueName("stop"))))
                        .executes(ctx->{String value=ctx.get("exercise");String translated=value==null?null:ctx.keyword(value,"ride","jump","status","stop");p.training.command(ctx.player(),translated==null?value:translated);}))
                .sub("compare", s -> inMenu(s, p, Feature.INFO).permission("vystormpaddock.use").playerOnly().executes(ctx -> p.compare(ctx.player())))
                .sub("rename", s -> inMenu(s, p, Feature.RENAME).permission("vystormpaddock.use").playerOnly().arg(Arg.greedy("name").suggests((ctx, prefix) -> {
                    var horse = p.target(ctx.player());
                    return horse == null ? List.of() : List.of(AnimalFacts.name(horse));
                }))
                        .executes(ctx -> p.rename(ctx.player(), new String[]{"rename", ctx.get("name")})))
                // listed for staff: "store override" is theirs and has no button
                .sub("store", s -> inMenu(s, p, Feature.STABLE, "vystormpaddock.bypass").permission("vystormpaddock.use").playerOnly()
                        .arg(Arg.word("capacity").optional().suggests(List.of("override")))
                        .executes(ctx -> { if ("override".equalsIgnoreCase(ctx.get("capacity"))) PaddockPlugin.storeOverride(p, ctx.player()); else p.store(ctx.player()); }))
                .sub("list", s -> inMenu(s, p, Feature.STABLE).permission("vystormpaddock.use").playerOnly().executes(ctx -> p.list(ctx.player())))
                // stable and course are listed while their own switch is on, so that they can name the switch they need
                .sub("stable", s -> inMenu(s, p, Feature.STABLE_MENU).permission("vystormpaddock.use").playerOnly().arg(Arg.greedy("search").optional().suggests((ctx, prefix) -> p.stableSearch(ctx.player(), prefix)))
                        .executes(ctx -> {
                            if (ctx.get("search") == null) p.openStable(ctx.player());
                            else p.openStable(ctx.player(), ctx.get("search"), 0);
                        }))
                .sub("summon", s -> inMenu(s, p, Feature.STABLE).permission("vystormpaddock.use").playerOnly()
                        .arg(Arg.greedy("animal").optional().suggests((ctx, prefix) -> p.stableNames(ctx.player(), prefix)))
                        .executes(ctx -> {
                            String animal = ctx.get("animal");
                            p.summon(ctx.player(), animal == null ? new String[]{"summon"} : new String[]{"summon", animal});
                        }))
                .sub("call", s -> inMenu(s, p, Feature.CALL).permission("vystormpaddock.use").playerOnly().executes(ctx -> p.call(ctx.player())))
                .sub("herd", s -> inMenu(s, p, Feature.HERD).permission("vystormpaddock.use").playerOnly()
                        .arg(Arg.greedy("stop").optional().suggests((ctx, prefix) -> List.of(ctx.valueName("stop"))))
                        .executes(ctx -> {
                            String value = ctx.get("stop");
                            if (value != null && value.startsWith("track ")) p.herd(ctx.player(), new String[]{"herd", value});
                            else p.herd(ctx.player(), value != null && ctx.keyword(value, "stop") != null);
                        }))
                .sub("bet", s -> inMenu(s, p, Feature.BETTING).permission("vystormpaddock.bet").playerOnly()
                        .arg(Arg.word("rider").optional().suggests((ctx, prefix) -> p.eligibleRiders(ctx.player(), prefix))).arg(Arg.word("side").optional().suggests((ctx, prefix) -> List.of(p.lang.plain(ctx.player(), "bet.word-beat"), p.lang.plain(ctx.player(), "bet.word-miss")))).arg(Arg.word("amount").optional().suggests((ctx, prefix) -> betAmounts(p.getConfig().getDouble("betting.min", 10), p.getConfig().getDouble("betting.max", 1000), prefix)))
                        .executes(ctx -> p.bet(ctx.player(), ctx.get("rider"), ctx.get("side"), ctx.get("amount"))))
                .sub("race", s -> inMenu(s, p, Feature.RACES).permission("vystormpaddock.race").playerOnly()
                        .arg(Arg.greedy("course").optional().suggests((ctx, prefix) -> {
                            List<String> out = new ArrayList<>(p.courseNames(prefix, true));
                            if (prefix.startsWith("join ")) p.courseNames(prefix.substring(5), true).forEach(name -> out.add("join " + name));
                            else if ("join ".startsWith(prefix)) out.add("join ");
                            out.add(ctx.valueName("stop"));
                            return out;
                        }))
                        .executes(ctx -> p.race(ctx.player(), ctx.get("course"), ctx.keyword(ctx.get("course"), "stop") != null)))
                .sub("course", s -> gate(s, p, Feature.COURSES).permission("vystormpaddock.course").playerOnly()
                        .sub("create", c -> c.arg(Arg.word("course").suggests((ctx, prefix) -> {
                            String candidate = prefix.isEmpty() ? "Derby" : prefix;
                            return Races.NAME.matcher(candidate).matches() && !p.courseNames(candidate, false).stream().anyMatch(candidate::equalsIgnoreCase)
                                    ? List.of(candidate) : List.of();
                        })).arg(Arg.greedy("label").optional()).executes(ctx -> p.course(ctx.player(), "create", ctx.get("course"), ctx.get("label"))))
                        .sub("label", c -> c.arg(courseArg(p)).arg(Arg.greedy("label"))
                                .executes(ctx -> p.course(ctx.player(), "label", ctx.get("course"), ctx.get("label"))))
                        .sub("point", c -> c.arg(courseArg(p)).executes(ctx -> p.course(ctx.player(), "point", ctx.get("course"), null)))
                        .sub("undo", c -> c.arg(courseArg(p)).executes(ctx -> p.course(ctx.player(), "undo", ctx.get("course"), null)))
                        .sub("radius", c -> c.arg(courseArg(p)).arg(Arg.word("blocks").optional().suggests(List.of("2", "4", "6", "8")))
                                .executes(ctx -> p.course(ctx.player(), "radius", ctx.get("course"), ctx.get("blocks"))))
                        .sub("reset", c -> c.arg(courseArg(p)).arg(Arg.word("rider").optional()).executes(ctx -> p.course(ctx.player(), "reset", ctx.get("course"), ctx.get("rider"))))
                        .sub("delete", c -> c.arg(courseArg(p)).executes(ctx -> p.course(ctx.player(), "delete", ctx.get("course"), null))))
                .sub("alerts", s -> inMenu(s, p, Feature.RACES).playerOnly().arg(Arg.word("kind").suggests(List.of("records", "bets")))
                        .executes(ctx -> {
                            String kind = ctx.get("kind");
                            if ("records".equals(kind) || "bets".equals(kind)) p.tell(ctx.player(), p.toggleAlerts(ctx.player(), kind));
                            else p.lang.send(ctx.player(), "alerts-usage");
                        }))
                .sub("reload", s -> s.permission("vystormpaddock.admin").executes(ctx -> p.reload(ctx.sender())))
                .build();
    }

    /**
     * Keeps a subcommand out of help and tab completion while its switch (or claims.enabled) is off, asked at every
     * completion so a switch applies at once; it still answers the off message.
     */
    static CommandSpec.Builder gate(CommandSpec.Builder sub, PaddockPlugin p, Feature feature) {
        return p == null ? sub : sub.visibleWhen(() -> PaddockPlugin.enabled(p, feature));
    }

    /**
     * A subcommand whose action has a button in the menus (1.24.0): it still runs, but help and tab completion leave it
     * out. It stays listed for players the menus cannot serve (stable or stable menu switched off, or no
     * vystormpaddock.use, which plain {@code /paddock} needs) and for holders of one of the {@code staff} permissions.
     */
    static CommandSpec.Builder inMenu(CommandSpec.Builder sub, PaddockPlugin p, Feature feature, String... staff) {
        gate(sub, p, feature);
        return p == null ? sub : sub.visibleWhen(sender -> !menuServes(p, sender) || java.util.Arrays.stream(staff).anyMatch(sender::hasPermission));
    }

    /** Whether plain {@code /paddock} opens the stable menu for this sender; every other menu is reached from there. */
    static boolean menuServes(PaddockPlugin p, CommandSender sender) {
        return sender != null && sender.hasPermission("vystormpaddock.use") && PaddockPlugin.enabled(p, Feature.STABLE) && PaddockPlugin.enabled(p, Feature.STABLE_MENU);
    }

    /** Tab completion for the stake of {@code /paddock bet}: the configured minimum and maximum, as the bet check applies them. */
    static List<String> betAmounts(double configMin, double configMax, String prefix) {
        double min = Math.max(0.01, configMin), max = Math.max(min, configMax);
        List<String> out = new ArrayList<>();
        for (double value : new double[]{min, max}) {
            String text = value == Math.rint(value) && Math.abs(value) < 1e12 ? Long.toString((long) value) : String.format(java.util.Locale.ROOT, "%.2f", value);
            if (!out.contains(text) && text.startsWith(prefix == null ? "" : prefix)) out.add(text);
        }
        return out;
    }

    private static Arg<String> offerArg(PaddockPlugin plugin) {
        return Arg.word("offer").optional().suggests((ctx, prefix) -> plugin.offers.peek(ctx.player().getUniqueId(), System.currentTimeMillis())
                .map(offer -> offer.id().toString()).filter(id -> id.startsWith(prefix)).stream().toList());
    }

    private static Arg<String> courseArg(PaddockPlugin p) {
        return Arg.word("course").suggests((ctx, prefix) -> p.courseNames(prefix, false));
    }
}
