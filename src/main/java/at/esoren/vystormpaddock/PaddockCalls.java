package at.esoren.vystormpaddock;

import at.esoren.vystormpaddock.PaddockFlags.Key;
import java.util.Locale;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Sound;

import org.bukkit.entity.AbstractHorse;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

/** Calling animals in Paddock: the horn call, bringing an animal to its owner, and where a summoned or called animal may land. Runs on the player's thread; the animal is moved on its own region (Folia). */
final class PaddockCalls {
    private final PaddockPlugin plugin;

    PaddockCalls(PaddockPlugin plugin) { this.plugin = plugin; }

    /** Fallback size when no fresh animal of the kind can be made: large enough for every rideable animal (camel). */
    static final double[] LARGEST_MOUNT = {1.7, 2.4};

    /** Whistle: the animal you last rode comes to you if it is loaded (same world unless configured). */
    void call(Player player) {
        if (PaddockPlugin.off(plugin, player, Feature.CALL)) return;
        if (!plugin.flags().allowedOrTell(Key.CALL_ANIMAL, player, player.getLocation())) return;
        String stored = player.getPersistentDataContainer().get(PaddockPlugin.LAST_RIDDEN, org.bukkit.persistence.PersistentDataType.STRING);
        if (stored == null) { plugin.lang.send(player, "call-unknown"); return; }
        UUID id;
        try { id = UUID.fromString(stored); } catch (IllegalArgumentException invalid) { plugin.lang.send(player, "no-target"); return; }
        Entity entity = Bukkit.getEntity(id);
        if (entity == null) { plugin.lang.send(player, "call-unloaded", "id", id.toString()); return; }
        if (!(entity instanceof AbstractHorse horse) || !horse.isValid() || !player.getUniqueId().equals(plugin.claims.owner(horse))) { plugin.lang.send(player, "call-not-found"); return; }
        bringAnimal(player, horse);
    }

    /** Brings an owned, loaded animal to the player (/paddock call and the herd book). */
    void callAnimal(Player player, AbstractHorse horse) {
        if (PaddockPlugin.off(plugin, player, Feature.CALL)) return;
        if (!plugin.flags().allowedOrTell(Key.CALL_ANIMAL, player, player.getLocation())) return;
        bringAnimal(player, horse);
    }

    void bringAnimal(Player player, AbstractHorse horse) {
        if (Claims.pet(horse)) { plugin.lang.send(player, "pet-managed"); return; }
        if (!plugin.callAcrossWorlds && !horse.getWorld().equals(player.getWorld())) { plugin.lang.send(player, "call-other-world"); return; }
        if (plugin.callDisabledWorlds.contains(player.getWorld().getName().toLowerCase(Locale.ROOT))) { plugin.lang.send(player, "world-disabled"); return; }
        long now = System.currentTimeMillis();
        Long last = plugin.lastSummon.get(player.getUniqueId());
        if (last != null && now - last < plugin.summonCooldownMillis && !player.hasPermission("vystormpaddock.bypass")) {
            plugin.lang.send(player, "cooldown", "seconds", Long.toString((plugin.summonCooldownMillis - (now - last) + 999) / 1000));
            return;
        }
        if (!horse.getPassengers().isEmpty()) { plugin.lang.send(player, "mount-occupied"); return; }
        // the landing is searched next to the player (his thread); the animal itself is handled on its own thread,
        // which on Folia may be another region: the teleport then runs asynchronously through Core
        Location at = PaddockCalls.landing(player.getLocation(), horse, false);
        if (at == null) { plugin.lang.send(player, "no-landing"); return; }
        if (!PaddockPlugin.onThread(plugin, horse, () -> moveCalledAnimal(player, horse, at, now))) plugin.lang.send(player, "call-not-found");
    }

    /** Runs on the animal's thread: moves it to the landing found next to the player. */
    void moveCalledAnimal(Player player, AbstractHorse horse, Location at, long now) {
        if (!horse.getPassengers().isEmpty()) { plugin.lang.send(player, "mount-occupied"); return; }
        Entity leash = horse.isLeashed() ? horse.getLeashHolder() : null;
        PaddockPlugin.teleport(plugin, horse, at).whenComplete((moved, failure) -> PaddockPlugin.onThread(plugin, horse, () -> {
                    if (failure != null || !Boolean.TRUE.equals(moved)) {
                        if (leash != null && !horse.isLeashed()) horse.setLeashHolder(leash);
                        plugin.lang.send(player, "failed");
                        return;
                    }
                    if (horse.isLeashed()) horse.setLeashHolder(null);
                    PaddockPlugin.onThread(plugin, player, () -> player.getWorld().playSound(player.getLocation(), Sound.ITEM_GOAT_HORN_SOUND_0, 0.8f, 1.4f));
                    plugin.lastSummon.put(player.getUniqueId(), now);
                    plugin.herdBook.seen(horse);
                    plugin.lang.send(player, "called", "name", plugin.name(player, horse));
                }));
    }

    /** Search loaded blocks close to the rider, checking the full footprint and headroom. */
    static Location landing(Location origin, Entity mount, boolean ridden) {
        return landing(origin, mount.getWidth(), mount.getHeight(), ridden, mount);
    }

    /** The same for an animal of {@code width} x {@code height}; {@code mount} itself never blocks the spot. */
    static Location landing(Location origin, double width, double mountHeight, boolean ridden, Entity mount) {
        org.bukkit.World world = origin.getWorld();
        double yaw = Math.toRadians(origin.getYaw());
        int frontX = (int) Math.round(-2 * Math.sin(yaw)), frontZ = (int) Math.round(2 * Math.cos(yaw));
        double half = Math.max(0.5, width / 2);
        int height = Math.max(1, (int) Math.ceil(mountHeight + (ridden ? 1.8 : 0)));
        for (int ring = 0; ring <= 3; ring++) for (int dx = -ring; dx <= ring; dx++) for (int dz = -ring; dz <= ring; dz++) {
            if (Math.max(Math.abs(dx), Math.abs(dz)) != ring) continue;
            double x = origin.getBlockX() + frontX + dx + 0.5, z = origin.getBlockZ() + frontZ + dz + 0.5;
            for (int dy : new int[]{0, 1, -1}) {
                int y = origin.getBlockY() + dy;
                if (y <= world.getMinHeight() || y + height > world.getMaxHeight()) continue;
                boolean safe = true;
                for (int bx = (int) Math.floor(x - half); safe && bx < x + half; bx++) {
                    for (int bz = (int) Math.floor(z - half); safe && bz < z + half; bz++) {
                        if (!world.isChunkLoaded(bx >> 4, bz >> 4)) { safe = false; break; }
                        var floor = world.getBlockAt(bx, y - 1, bz);
                        safe = floor.getType() != org.bukkit.Material.MAGMA_BLOCK
                                && floor.getBlockData().isFaceSturdy(org.bukkit.block.BlockFace.UP, org.bukkit.block.BlockSupport.FULL);
                        for (int h = 0; safe && h < height; h++) safe = world.getBlockAt(bx, y + h, bz).isEmpty();
                    }
                }
                Location candidate = new Location(world, x, y, z, origin.getYaw(), 0);
                if (safe && world.getNearbyEntities(new org.bukkit.util.BoundingBox(x - half, y, z - half, x + half, y + height, z + half),
                        other -> other instanceof LivingEntity && !other.equals(mount)).isEmpty() && world.getWorldBorder().isInside(candidate.clone().add(-half, 0, -half))
                        && world.getWorldBorder().isInside(candidate.clone().add(half, 0, half))) return candidate;
            }
        }
        return null;
    }

    /**
     * Width and height of an animal of {@code detached}'s kind, from a fresh one made at {@code origin} (never added
     * to the world): for a detached animal whose own state is not readable on this thread (Folia).
     */
    static double[] sizeOf(Location origin, Entity detached) {
        try {
            Class<? extends Entity> kind = detached.getType().getEntityClass();
            Entity probe = kind == null ? null : origin.getWorld().createEntity(origin, kind);
            if (probe != null) return new double[]{probe.getWidth(), probe.getHeight()};
        } catch (RuntimeException unknown) {
            // falls back to the largest mount below
        }
        return LARGEST_MOUNT.clone();
    }

    /**
     * Adds a detached animal that is not readable on this thread (Folia, stabled in another region) at {@code at}.
     * Core 0.88.0's spawnAt first asks the animal whether it is in a world, which Folia refuses there; the server's
     * own {@code Entity#spawnAt} (Paper, so every Folia server) moves it to {@code at} without reading it first.
     * Called by reflection: the method does not exist on Spigot, where this path is never taken.
     */
    static boolean spawnDetached(Entity entity, Location at) {
        if (!at.getWorld().isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) return false;
        try {
            return (boolean) Entity.class.getMethod("spawnAt", Location.class).invoke(entity, at);
        } catch (java.lang.reflect.InvocationTargetException failure) {
            if (failure.getCause() instanceof RuntimeException runtime) throw runtime;
            throw new IllegalStateException("spawnAt failed", failure.getCause());
        } catch (ReflectiveOperationException missing) {
            throw new IllegalStateException("This server cannot add a detached entity (Entity#spawnAt missing)", missing);
        }
    }

    static boolean saddled(Entity entity) {
        return entity instanceof AbstractHorse horse && horse.getInventory().getSaddle() != null;
    }
}
