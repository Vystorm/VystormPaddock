package at.esoren.vystormpaddock;

import Vystorm.vystorm_core.lang.Lang;
import Vystorm.vystorm_core.compat.CompatInterface;
import Vystorm.vystorm_core.compat.ServerCompatInterface;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.function.DoubleUnaryOperator;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Horse;
import org.bukkit.entity.Player;
import org.bukkit.util.RayTraceResult;

/**
 * Compare ordinary horses using the same attribute estimates as /paddock info, and plan a foal of the two (1.24):
 * the range each stat of a foal can reach, the chance it beats the better parent, and whether the two are related.
 */
final class HorseComparison {
    /** Vanilla horse stat bounds (AbstractHorse: generateSpeed/JumpStrength/MaxHealth with all-0 and all-1 rolls). */
    static final double MIN_SPEED = 0.1125, MAX_SPEED = 0.3375, MIN_JUMP = 0.4, MAX_JUMP = 1.0, MIN_HEALTH = 15, MAX_HEALTH = 30;

    static void show(CompatInterface compat, Player player, Lang lang, int reach) { show(compat, player, lang, reach, null); }

    /** {@code claims}: null = no foal plan (breeding records switched off). */
    static void show(CompatInterface compat, Player player, Lang lang, int reach, Claims claims) {
        if (!(player.getVehicle() instanceof Horse ridden)) { lang.send(player, "compare-ride"); return; }
        Horse other = other(compat, player, ridden, reach);
        if (other == null) { lang.send(player, "compare-target"); return; }
        lang.send(player, "compare-header", "ridden", AnimalFacts.name(ridden), "target", AnimalFacts.name(other));
        Stats a = Stats.read(compat.server(), ridden), b = Stats.read(compat.server(), other);
        row(player, lang, "compare-speed", HorseMath.blocksPerSecond(a.speed()), HorseMath.blocksPerSecond(b.speed()));
        row(player, lang, "compare-jump", HorseMath.jumpHeight(a.jump()), HorseMath.jumpHeight(b.jump()));
        row(player, lang, "compare-health", a.maxHealth() / 2, b.maxHealth() / 2);
        if (claims == null || !ridden.isAdult() || !other.isAdult()) return;
        lang.send(player, "compare-foal-header");
        foalRow(player, lang, "compare-foal-speed", Foal.of(a.speed(), b.speed(), MIN_SPEED, MAX_SPEED), HorseMath::blocksPerSecond);
        foalRow(player, lang, "compare-foal-jump", Foal.of(a.jump(), b.jump(), MIN_JUMP, MAX_JUMP), HorseMath::jumpHeight);
        foalRow(player, lang, "compare-foal-health", Foal.of(a.maxHealth(), b.maxHealth(), MIN_HEALTH, MAX_HEALTH), v -> v / 2);
        Kin kin = kin(ridden.getUniqueId(), claims.parentIds(ridden), other.getUniqueId(), claims.parentIds(other));
        if (kin != Kin.NONE) lang.send(player, "compare-kin-" + kin.name().toLowerCase(Locale.ROOT).replace('_', '-'));
    }

    /**
     * The other horse the rider looks at. The plain target lookup misses it now and then while riding (seen on 26.2
     * at an unchanged angle), so a second look counts other horses only; blocks still hide them.
     */
    private static Horse other(CompatInterface compat, Player player, Horse ridden, int reach) {
        if (compat.gameplay().getTargetEntity(player, reach) instanceof Horse seen && !seen.equals(ridden)) return seen;
        Location eye = player.getEyeLocation();
        RayTraceResult hit = player.getWorld().rayTrace(eye, eye.getDirection(), reach, FluidCollisionMode.NEVER, true, 0.2,
                entity -> entity instanceof Horse && !entity.equals(ridden));
        return hit != null && hit.getHitEntity() instanceof Horse horse ? horse : null;
    }

    record Stats(double speed, double jump, double maxHealth) {
        static Stats read(ServerCompatInterface server, Horse horse) {
            return new Stats(value(horse, server.attribute("MOVEMENT_SPEED", "GENERIC_MOVEMENT_SPEED")), value(horse, server.attribute("JUMP_STRENGTH", "GENERIC_JUMP_STRENGTH")), value(horse, server.attribute("MAX_HEALTH", "GENERIC_MAX_HEALTH")));
        }

        private static double value(Horse horse, Attribute attribute) {
            var instance = horse.getAttribute(attribute);
            return instance == null ? 0 : instance.getValue();
        }
    }

    /**
     * What a foal of two parents can get for one stat, following vanilla's AbstractHorse.createOffspringAttribute
     * (read in the Paper 1.20.6 server; the same since): the parents are clamped to the bounds, the foal is their mean
     * plus {@code spread * (mean of three random numbers - 0.5)} with {@code spread = |a - b| + 0.3 * (max - min)}, and a
     * value beyond a bound is mirrored back inside.
     */
    record Foal(double low, double high, double beatChance) {
        static Foal of(double a, double b, double min, double max) {
            a = Math.clamp(a, min, max);
            b = Math.clamp(b, min, max);
            double spread = Math.abs(a - b) + 0.15 * (max - min) * 2;
            double mid = (a + b) / 2;
            double low = Math.max(min, mid - spread / 2), high = Math.min(max, mid + spread / 2);
            double best = Math.max(a, b);
            double chance = 0;
            if (best < max) {
                chance = cdf(2 * max - best, mid, spread) - cdf(best, mid, spread) + cdf(2 * min - best, mid, spread);
            }
            return new Foal(low, high, Math.clamp(chance, 0, 1));
        }

        /** P(mid + spread * (S/3 - 0.5) <= x) with S the sum of three uniform numbers (Irwin-Hall, n = 3). */
        static double cdf(double x, double mid, double spread) {
            double t = ((x - mid) / spread + 0.5) * 3;
            if (t <= 0) return 0;
            if (t >= 3) return 1;
            if (t < 1) return t * t * t / 6;
            if (t < 2) return (-2 * t * t * t + 9 * t * t - 9 * t + 3) / 6;
            double r = 3 - t;
            return 1 - r * r * r / 6;
        }
    }

    enum Kin { NONE, PARENT, FULL_SIBLINGS, HALF_SIBLINGS }

    /** Relatedness from the recorded parent ids (foals born from 1.24 on): parent and foal, or siblings. */
    static Kin kin(UUID a, Set<UUID> parentsOfA, UUID b, Set<UUID> parentsOfB) {
        if (parentsOfA.contains(b) || parentsOfB.contains(a)) return Kin.PARENT;
        long shared = parentsOfA.stream().filter(parentsOfB::contains).count();
        if (shared >= 2) return Kin.FULL_SIBLINGS;
        return shared == 1 ? Kin.HALF_SIBLINGS : Kin.NONE;
    }

    private static void foalRow(Player player, Lang lang, String key, Foal foal, DoubleUnaryOperator unit) {
        lang.send(player, key, "low", String.format(Locale.ROOT, "%.1f", unit.applyAsDouble(foal.low())),
                "high", String.format(Locale.ROOT, "%.1f", unit.applyAsDouble(foal.high())),
                "chance", Long.toString(Math.round(foal.beatChance() * 100)));
    }

    private static void row(Player player, Lang lang, String key, double ridden, double target) {
        // Round before formatting to avoid a misleading negative zero for effectively equal stats.
        double difference = Math.round((target - ridden) * 10) / 10.0;
        lang.send(player, key, "ridden", String.format(Locale.ROOT, "%.1f", ridden),
                "target", String.format(Locale.ROOT, "%.1f", target), "delta", String.format(Locale.ROOT, "%+.1f", difference));
    }
}
