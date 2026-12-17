package at.esoren.vystormpaddock;

import Vystorm.vystorm_core.compat.CompatInterface;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.bukkit.*;
import org.bukkit.attribute.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.EntityTeleportEvent;
import org.bukkit.event.player.*;
import org.bukkit.persistence.PersistentDataType;

/** Two opt-in exercises sampled by the existing race clock; no extra scheduler or entity scans. */
final class AnimalTraining implements Listener {
    private static final NamespacedKey DATA = new NamespacedKey("vystormpaddock", "training_v1");
    private static final UUID SPEED = UUID.nameUUIDFromBytes("vystormpaddock:training_speed".getBytes(StandardCharsets.UTF_8));
    private static final UUID JUMP = UUID.nameUUIDFromBytes("vystormpaddock:training_jump".getBytes(StandardCharsets.UTF_8));
    private final PaddockPlugin plugin;
    private final CompatInterface compat;
    private final Map<UUID, Session> sessions = new java.util.concurrent.ConcurrentHashMap<>();
    private boolean enabled;
    private int levels, jumpTarget;
    private long rideTarget, cooldown;
    private double speedStep, jumpStep;
    private static final class Session {
        final AbstractHorse animal;
        final boolean ride;
        final long started;
        Location last, takeoff;
        double peak;
        boolean grounded, recovering;
        long nextHint;
        Session(AbstractHorse animal, boolean ride, long now) {
            this.animal = animal;
            this.ride = ride;
            started = now;
            last = animal.getLocation();
            grounded = animal.isOnGround();
        }
    }
    AnimalTraining(PaddockPlugin plugin, CompatInterface compat) {
        this.plugin = plugin;
        this.compat = compat;
    }
    void configure() {
        var config = plugin.getConfig();
        enabled = config.getBoolean("training.enabled", true) && PaddockPlugin.enabled(plugin, Feature.CLAIMS);
        levels = Math.clamp(config.getInt("training.max-level", 5), 1, 10);
        rideTarget = Math.clamp(config.getLong("training.ride-metres", 300), 4, 10000) * 1000;
        jumpTarget = Math.clamp(config.getInt("training.jumps", 12), 1, 1000);
        cooldown = Math.clamp(config.getLong("training.cooldown-seconds", 60), 0, 86400) * 1000;
        speedStep = bounded(config.getDouble("training.speed-per-level", 0.005), 0.05 / levels);
        jumpStep = bounded(config.getDouble("training.jump-per-level", 0.02), 0.15 / levels);
        if (!enabled) for (UUID id : List.copyOf(sessions.keySet())) end(id, "training-stopped");
    }
    private static double bounded(double value, double max) {
        return Double.isFinite(value) ? Math.clamp(value, 0, max) : 0;
    }
    private void end(UUID id, String reason) {
        Session session = sessions.remove(id);
        if (session == null) return;
        Player player = Bukkit.getPlayer(id);
        if (player == null) return;
        plugin.lang().send(player, reason);
        try { plugin.lang().send(player, "training-status", statusValues(read(session.animal))); }
        catch (RuntimeException invalid) { plugin.lang().send(player, "training-unavailable"); }
    }

    void close() {
        sessions.clear();
    }
    private boolean may(Player player, AbstractHorse horse) {
        return enabled && player.hasPermission("vystormpaddock.train") && player.getGameMode() == GameMode.SURVIVAL
                && plugin.trainingWorld(player.getWorld()) && !Claims.pet(horse) && horse.isAdult()
                && player.getUniqueId().equals(plugin.claims().owner(horse));
    }
    void open(Player player) {
        if (!(player.getVehicle() instanceof AbstractHorse horse) || !may(player, horse)) {
            plugin.lang().send(player, "training-requirements");
            return;
        }
        try {
            TrainingProgress progress = read(horse);
            List<ChoiceMenu.Choice> choices = new ArrayList<>();
            String status = plugin.lang().plain(player, "training-status", statusValues(progress));
            choices.add(new ChoiceMenu.Choice(Material.BOOK, status, null));
            if (sessions.containsKey(player.getUniqueId())) exercise(choices, player, horse, "stop", Material.BARRIER);
            else {
                if (progress.speedLevel() < levels && attribute(horse, true) != null) exercise(choices, player, horse, "ride", Material.SADDLE);
                if (progress.jumpLevel() < levels && attribute(horse, false) != null) exercise(choices, player, horse, "jump", Material.OAK_FENCE);
            }
            ChoiceMenu.open(plugin, player, plugin.lang().plain(player, Feature.TRAINING.label()), choices, 0);
        } catch (RuntimeException invalid) {
            plugin.lang().send(player, "training-unavailable");
        }
    }

    private Object[] statusValues(TrainingProgress data) {
        return new Object[]{"speed", data.speedLevel(), "jump", data.jumpLevel(), "max", levels,
                "ride", data.riding() / 1000, "rideGoal", rideTarget / 1000, "jumps", data.jumps(), "jumpGoal", jumpTarget,
                "cooldown", Math.max(0, (data.cooldownUntil() - System.currentTimeMillis() + 999) / 1000)};
    }

    private void exercise(List<ChoiceMenu.Choice> choices, Player player, AbstractHorse horse, String action, Material icon) {
        choices.add(new ChoiceMenu.Choice(icon, plugin.lang().plain(player, "commands.paddock.values." + action), () -> {
            if (player.getVehicle() != horse || !may(player, horse)) { plugin.lang().send(player, "training-requirements"); return; }
            command(player, action);
            open(player);
        }));
    }

    void command(Player player, String action) {
        if (!enabled) { plugin.lang().send(player, "feature-off"); return; }
        if ("stop".equals(action)) {
            sessions.remove(player.getUniqueId());
            plugin.lang().send(player, "training-stopped");
            return;
        }
        if (("ride".equals(action) || "jump".equals(action))
                && !plugin.flags().allowedOrTell(PaddockFlags.Key.HORSE_TRAINING, player, player.getLocation())) return;
        if (!(player.getVehicle() instanceof AbstractHorse horse) || !may(player, horse)) {
            plugin.lang().send(player, "training-requirements");
            return;
        }
        try {
            TrainingProgress data = read(horse);
            apply(horse, data);
            if (action == null || action.equals("status")) {
                plugin.lang().send(player, "training-status", statusValues(data));
                return;
            }
            if (!action.equals("ride") && !action.equals("jump")) {
                plugin.lang().send(player, "training-usage");
                return;
            }
            boolean ride = action.equals("ride");
            if ((ride ? data.speedLevel() : data.jumpLevel()) >= levels) {
                plugin.lang().send(player, "training-max");
                return;
            }
            if (attribute(horse, ride) == null) {
                plugin.lang().send(player, "training-unavailable");
                return;
            }
            long now = System.currentTimeMillis();
            Session session = new Session(horse, ride, now);
            session.recovering = data.cooldownUntil() > now;
            sessions.put(player.getUniqueId(), session);
            if (session.recovering) plugin.lang().send(player, "training-status", statusValues(data));
            plugin.lang().send(player, ride ? "training-ride" : "training-jump", "target", ride ? rideTarget / 1000 : jumpTarget);
        } catch (RuntimeException invalid) {
            plugin.lang().send(player, "training-unavailable");
            plugin.getLogger().warning("Training data retained: " + invalid.getMessage());
        }
    }
    void tick(long now) {
        // called from the global race clock: each rider (and the animal under him) is sampled on his own thread (Folia)
        for (var entry : List.copyOf(sessions.entrySet())) {
            Player player = Bukkit.getPlayer(entry.getKey());
            Session session = entry.getValue();
            if (player == null || !PaddockPlugin.onThread(plugin, player, () -> step(entry.getKey(), player, session, now)))
                end(entry.getKey(), now - session.started > 600000 ? "training-timeout" : "training-stopped");
        }
    }

    private void step(UUID id, Player player, Session session, long now) {
        if (sessions.get(id) != session) return;
        AbstractHorse horse = session.animal;
        if (!player.isOnline() || player.getVehicle() != horse || !horse.isValid() || horse.isDead() || !may(player, horse) || now - session.started > 600000) {
            end(id, now - session.started > 600000 ? "training-timeout" : "training-stopped");
            return;
        }
        if (!plugin.flags().allowed(PaddockFlags.Key.HORSE_TRAINING, player, player.getLocation())) {
            end(id, "training-boundary");
            return;
        }
        try {
            sample(player, session, now);
        } catch (RuntimeException failure) {
            sessions.remove(id);
            plugin.lang().send(player, "training-unavailable");
            plugin.getLogger().warning("Training stopped; animal data retained: " + failure.getMessage());
        }
    }
    private void sample(Player player, Session session, long now) {
        AbstractHorse horse = session.animal;
        Location at = horse.getLocation(), last = session.last;
        session.last = at;
        // Portals, teleports and implausible movement cannot earn exercise progress.
        if (at.getWorld() != last.getWorld() || at.distanceSquared(last) > 64) {
            end(player.getUniqueId(), "training-teleport");
            return;
        }
        TrainingProgress previous = read(horse);
        if (session.recovering) {
            session.takeoff = null;
            session.grounded = horse.isOnGround();
            if (previous.cooldownUntil() > now) return;
            session.recovering = false;
            plugin.lang().send(player, "training-ready");
            return;
        }
        long units = 0;
        if (session.ride && horse.isOnGround()) units = Math.round(Math.hypot(at.getX() - last.getX(), at.getZ() - last.getZ()) * 1000);
        if (!session.ride) {
            boolean ground = horse.isOnGround();
            if (session.grounded && !ground) {
                session.takeoff = last;
                session.peak = at.getY();
            }
            if (session.takeoff != null) session.peak = Math.max(session.peak, at.getY());
            if (!session.grounded && ground && session.takeoff != null) {
                Location from = session.takeoff;
                String issue = jumpIssue(session.peak - from.getY(), Math.hypot(at.getX() - from.getX(), at.getZ() - from.getZ()), at.getY() - from.getY());
                if (issue == null) units = 1;
                else if (now >= session.nextHint && previous.cooldownUntil() <= now) {
                    plugin.lang().actionBar(player, issue);
                    session.nextHint = now + 4000;
                }
                session.takeoff = null;
            }
            session.grounded = ground;
        }
        TrainingProgress next = previous.add(session.ride, units, session.ride ? rideTarget : jumpTarget, levels, now, cooldown);
        if (!session.ride && units > 0 && !next.equals(previous)) plugin.lang().actionBar(player, "training-status", statusValues(next));
        if (next.equals(previous)) return;
        horse.getPersistentDataContainer().set(DATA, PersistentDataType.STRING, next.encode());
        apply(horse, next);
        if (next.speedLevel() != previous.speedLevel() || next.jumpLevel() != previous.jumpLevel()) {
            session.recovering = next.cooldownUntil() > now;
            plugin.lang().send(player, "training-level", "speed", next.speedLevel(), "jump", next.jumpLevel(), "max", levels);
            plugin.lang().send(player, "training-status", statusValues(next));
            if ((session.ride ? next.speedLevel() : next.jumpLevel()) >= levels) sessions.remove(player.getUniqueId());
        }
    }
    static String jumpIssue(double height, double distance, double landing) {
        if (height < 0.6) return "training-jump-height";
        if (distance < 2) return "training-jump-distance";
        return Math.abs(landing) > 1 ? "training-jump-landing" : null;
    }

    static TrainingProgress read(AbstractHorse horse) {
        return TrainingProgress.decode(horse.getPersistentDataContainer().get(DATA, PersistentDataType.STRING));
    }
    private AttributeInstance attribute(AbstractHorse horse, boolean ride) {
        return horse.getAttribute(ride ? compat.server().attribute("MOVEMENT_SPEED", "GENERIC_MOVEMENT_SPEED") : compat.server().attribute("JUMP_STRENGTH", "GENERIC_JUMP_STRENGTH"));
    }
    @SuppressWarnings("removal")
    private void apply(AbstractHorse horse, TrainingProgress data) {
        modifier(attribute(horse, true), SPEED, "vystormpaddock_training_speed", Math.min(levels, data.speedLevel()) * speedStep);
        modifier(attribute(horse, false), JUMP, "vystormpaddock_training_jump", Math.min(levels, data.jumpLevel()) * jumpStep);
    }
    @SuppressWarnings("removal")
    private void modifier(AttributeInstance attribute, UUID id, String name, double amount) {
        if (attribute == null) return;
        AttributeModifier old = compat.gameplay().getModifier(attribute, id);
        if (old != null && Double.compare(old.getAmount(), amount) == 0) return;
        compat.gameplay().removeModifier(attribute, id);
        if (amount > 0) attribute.addModifier(new AttributeModifier(id, name, amount, AttributeModifier.Operation.ADD_NUMBER));
    }
    /** Stage OBSERVE of Vystorm Core, registered in PaddockPlugin.handleSharedEvents; not called for a cancelled teleport. */
    public void teleported(PlayerTeleportEvent e) {
        end(e.getPlayer().getUniqueId(), "training-teleport");
    }
    /** Stage OBSERVE of Vystorm Core (was MONITOR), registered in PaddockPlugin.handleSharedEvents; not called for a cancelled teleport. */
    public void teleport(EntityTeleportEvent e) {
        for (var entry : List.copyOf(sessions.entrySet())) if (entry.getValue().animal.equals(e.getEntity())) end(entry.getKey(), "training-teleport");
    }
    @EventHandler
    public void quit(PlayerQuitEvent e) {
        sessions.remove(e.getPlayer().getUniqueId());
    }
}
