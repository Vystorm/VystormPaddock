package at.esoren.vystormpaddock;

import at.esoren.vystormpaddock.PaddockFlags.Key;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;

import org.bukkit.entity.AbstractHorse;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

/** Owning animals in Paddock: claim and release, trust and riders, the animal menu and info, comparing, storing in the stable and summoning back. Runs on the acting player's thread (Folia: its region). */
final class PaddockOwners {
    private final PaddockPlugin plugin;

    PaddockOwners(PaddockPlugin plugin) { this.plugin = plugin; }

    /**
     * The animal of a menu id while the player rides it or stands next to it, else null. The commands act on the animal
     * a player rides or looks at within {@code reach}; a menu turns the view away, so it keeps the id and allows two
     * blocks more. The id comes back from the client.
     */
    AbstractHorse near(Player player, String id) {
        UUID uuid;
        try { uuid = UUID.fromString(id == null ? "" : id); } catch (IllegalArgumentException bad) { return null; }
        if (!(Bukkit.getEntity(uuid) instanceof AbstractHorse horse) || !horse.isValid()) return null;
        // Folia: only an animal of this thread's region (a far one lives elsewhere and is no menu target anyway)
        if (plugin.tasks != null && !plugin.core.tasks().owns(horse)) return null;
        if (horse.equals(player.getVehicle())) return horse;
        double far = plugin.reach + 2;
        return horse.getWorld().equals(player.getWorld()) && horse.getLocation().distanceSquared(player.getLocation()) <= far * far ? horse : null;
    }

    void claim(Player player) {
        if (PaddockPlugin.off(plugin, player, Feature.CLAIMS)) return;
        AbstractHorse horse = plugin.target(player);
        if (horse == null) { plugin.lang.send(player, "no-target"); return; }
        plugin.tell(player, claim(player, horse));
    }

    /** {@code /paddock claim} on a given animal (the command's looked-at animal, or the menu's). */
    Msg claim(Player player, AbstractHorse horse) {
        if (!PaddockPlugin.on(plugin, Feature.CLAIMS)) return new Msg(false, "feature-off");
        if (Claims.pet(horse)) return new Msg(false, "pet-managed");
        if (plugin.claims.claimed(horse))
            return plugin.claims.owner(horse).equals(player.getUniqueId()) ? new Msg(false, "already-yours") : new Msg(false, "not-yours", "owner", plugin.claims.ownerName(horse));
        if (!horse.isTamed() || plugin.core.compat().platform().getOwnerUniqueId(horse) != null && !plugin.core.compat().platform().getOwnerUniqueId(horse).equals(player.getUniqueId())) {
            return new Msg(false, "tame-first");
        }
        plugin.claims.claim(horse, player);
        plugin.herdBook.seen(horse);
        return new Msg(true, "claimed", "name", plugin.name(player, horse));
    }

    void release(Player player) {
        if (PaddockPlugin.off(plugin, player, Feature.CLAIMS)) return;
        AbstractHorse horse = PaddockPlugin.ownTarget(plugin, player);
        if (horse == null) return;
        UUID owner = plugin.claims.owner(horse);
        plugin.confirm(player, plugin.lang.plain(player, "release-check", "name", plugin.name(player, horse)), () -> {
            if (PaddockPlugin.off(plugin, player, Feature.CLAIMS) || !player.hasPermission("vystormpaddock.use")) return;
            AbstractHorse current = PaddockPlugin.ownTarget(plugin, player);
            if (current == null || !horse.getUniqueId().equals(current.getUniqueId()) || !owner.equals(plugin.claims.owner(current))) {
                plugin.lang.send(player, "selection-changed");
                return;
            }
            plugin.tell(player, release(player, current));
        });
    }

    /** {@code /paddock release} on a given animal, after the question was answered. */
    Msg release(Player player, AbstractHorse horse) {
        if (!PaddockPlugin.on(plugin, Feature.CLAIMS)) return new Msg(false, "feature-off");
        Msg denied = PaddockPlugin.notOwned(plugin, player, horse);
        if (denied != null) return denied;
        UUID owner = plugin.claims.owner(horse);
        PaddockPlugin.trade(plugin).invalidateOffers(horse.getUniqueId());
        plugin.herdBook.forget(owner, horse.getUniqueId());
        plugin.claims.release(horse);
        return new Msg(true, "released", "name", plugin.name(player, horse));
    }

    void confirm(Player player, String message, Runnable apply) {
        try {
            plugin.core.dialogs().confirm(plugin.host, player, plugin.lang.ref("confirm-title"), message, apply, () -> {}, Player::isOnline);
        } catch (RuntimeException | LinkageError unavailable) {
            ChoiceMenu.open(plugin, player, plugin.lang.plain(player, "confirm-title"), List.of(
                    new ChoiceMenu.Choice(org.bukkit.Material.LIME_DYE, message, apply),
                    new ChoiceMenu.Choice(org.bukkit.Material.BARRIER, plugin.lang.plain(player, "riders-close-item"), player::closeInventory)), 0);
        }
    }

    void revokeHerd(Player owner, String name) {
        if (PaddockPlugin.off(plugin, owner, Feature.TRUST)) return;
        OfflinePlayer other = plugin.core.compat().platform().getOfflinePlayerIfCached(name);
        if (other == null) { plugin.lang.send(owner, "unknown-player", "player", name); return; }
        plugin.revokeHerd(owner, other.getUniqueId(), name);
    }

    /** {@code /paddock untrust NAME herd} with a known player (command, or the menu's player picker): asks, then revokes. */
    void revokeHerd(Player owner, UUID other, String name) {
        if (PaddockPlugin.off(plugin, owner, Feature.TRUST)) return;
        plugin.confirm(owner, plugin.lang.plain(owner, "revoke-herd", "player", name), () -> {
            if (!owner.hasPermission("vystormpaddock.use") || PaddockPlugin.off(plugin, owner, Feature.TRUST)) return;
            try {
                plugin.claims.revokeAll(owner.getUniqueId(), other);
                plugin.lang.send(owner, "herd-untrusted", "player", name);
            } catch (IOException failure) { plugin.getLogger().log(Level.WARNING, "Could not revoke herd access", failure); plugin.lang.send(owner, "failed"); }
        });
    }

    void trust(Player player, String[] args, boolean add) {
        if (PaddockPlugin.off(plugin, player, Feature.TRUST)) return;
        if (args.length < 2) { plugin.lang.send(player, "usage-trust"); return; }
        AbstractHorse horse = PaddockPlugin.ownTarget(plugin, player);
        if (horse == null) return;
        Msg msg = trustByName(horse, args[1], add);
        plugin.lang.send(player, msg.key(), msg.args());
    }

    /** {@code /paddock trust|untrust NAME} for a horse already checked: the name must be a player who joined before. */
    Msg trustByName(AbstractHorse horse, String name, boolean add) {
        OfflinePlayer other = plugin.core.compat().platform().getOfflinePlayerIfCached(name);
        if (other == null) return new Msg(false, "unknown-player", "player", name);
        return plugin.trustMsg(horse, other.getUniqueId(), other.getName() == null ? name : other.getName(), add);
    }

    /** Adds or removes one trusted rider of a horse whose owner (or a bypass admin) was checked by the caller. */
    Msg trustMsg(AbstractHorse horse, UUID other, String otherName, boolean add) {
        Set<UUID> trusted = plugin.claims.trusted(horse);
        boolean newGrant = !trusted.contains(other);
        if (add) trusted.add(other);
        else trusted.remove(other);
        if (!add || newGrant) plugin.claims.setRidingGrant(horse, other, add);
        plugin.claims.trusted(horse, trusted);
        return new Msg(true, add ? "trusted" : "untrusted", "player", otherName, "name", AnimalFacts.name(horse));
    }

    /** Trusted riders may be changed now: claims.enabled and trust.enabled on, permission vystormpaddock.use. */
    boolean ridersAllowed(Player player) {
        return plugin.isEnabled() && player.isOnline() && PaddockPlugin.on(plugin, Feature.TRUST) && player.hasPermission("vystormpaddock.use");
    }

    /**
     * The loaded horse of a herd book or menu id that the player owns (or may manage with vystormpaddock.bypass), else
     * null; the same ownership rule as the looked-at horse of {@code /paddock trust}. The id comes back from the client.
     */
    AbstractHorse ownedHorse(Player player, String id) {
        UUID uuid;
        try { uuid = UUID.fromString(id == null ? "" : id); } catch (IllegalArgumentException bad) { return null; }
        if (!(Bukkit.getEntity(uuid) instanceof AbstractHorse horse) || !horse.isValid()) return null;
        UUID owner = plugin.claims.owner(horse);
        if (owner == null || !owner.equals(player.getUniqueId()) && !player.hasPermission("vystormpaddock.bypass")) return null;
        return horse;
    }

    String riderTarget(Player player) { return plugin.riderTargets.getOrDefault(player.getUniqueId(), ""); }

    /** Opens the trusted riders menu of a horse: as a screen when the player can get one, else as the chest. */
    void openRiders(Player player, String horseId) {
        if (!plugin.ridersAllowed(player)) { plugin.lang.send(player, PaddockPlugin.on(plugin, Feature.TRUST) ? "denied" : "feature-off"); return; }
        if (!horseId.equals(plugin.riderTargets.put(player.getUniqueId(), horseId))) plugin.riderPages.remove(player.getUniqueId());
        if (plugin.panels != null && plugin.panels.openRiders(player, horseId)) return;
        RidersChest.open(plugin, player, horseId);
    }

    /** "Trust a player" without the player picker: a typed name in a Core text prompt, then the riders menu again. */
    void promptRider(Player player, String horseId) {
        try {
            if (plugin.core.compat().inventory().top(player.getOpenInventory()).getHolder() instanceof RidersChest) player.closeInventory();
            plugin.core.dialogs().prompt(plugin.host, player, plugin.lang.ref("riders-prompt-title"), plugin.lang.ref("riders-prompt"), "",
                    text -> {
                        if (!text.isBlank()) {
                            AbstractHorse horse = plugin.ridersAllowed(player) ? ownedHorse(player, horseId) : null;
                            Msg msg = horse == null ? new Msg(false, "riders-not-loaded") : trustByName(horse, text.strip(), true);
                            plugin.lang.send(player, msg.key(), msg.args());
                        }
                        if (player.isOnline()) plugin.openRiders(player, horseId);
                    },
                    () -> { if (player.isOnline()) plugin.openRiders(player, horseId); }, Player::isOnline);
        } catch (RuntimeException | LinkageError noDialog) {
            // Core 0.65.0 to 0.66.1 on Spigot and Paper 1.20.6 cannot show the prompt: name the command instead
            plugin.getLogger().fine("Text prompt not available: " + noDialog);
            plugin.lang.send(player, "riders-prompt-failed");
        }
    }

    /** Opens the menu of the animal with this id: as a screen when the player can get one, else as a chest. */
    void openAnimal(Player player, String id) {
        if (PaddockPlugin.off(plugin, player, Feature.CLAIMS)) return;
        if (!player.hasPermission("vystormpaddock.use")) { plugin.lang.send(player, "denied"); return; }
        if (plugin.panels != null && plugin.panels.openAnimal(player, id)) return;
        AnimalMenu.openChest(plugin, player, id);
    }

    /** A new name typed into a Core prompt (the chest form; the screen has its own field). */
    void promptName(Player player, String id) {
        AbstractHorse horse = plugin.near(player, id);
        if (horse == null) { plugin.lang.send(player, "animal-too-far"); return; }
        prompt(player, plugin.lang.plain(player, "animal-rename"), plugin.lang.plain(player, "animal-rename-hint"), plugin.name(player, horse), text -> {
            AbstractHorse now = plugin.near(player, id);
            plugin.tell(player, now == null ? new Msg(false, "animal-too-far") : plugin.rename(player, now, text));
            plugin.openAnimal(player, id);
        });
    }

    void prompt(Player player, String title, String question, String initial, java.util.function.Consumer<String> submit) {
        try { plugin.core.dialogs().prompt(plugin.host, player, title, question, initial, submit, () -> {}, Player::isOnline); }
        catch (RuntimeException | LinkageError noDialog) {
            plugin.getLogger().fine("Text prompt not available: " + noDialog);
            plugin.lang.send(player, "failed");
        }
    }

    boolean canCompare(Player player) { return PaddockPlugin.on(plugin, Feature.INFO) && player.getVehicle() instanceof org.bukkit.entity.Horse; }

    /** What {@code /paddock info} tells, as label and value for the animal menu; empty while the info switch is off. */
    List<String[]> facts(Player player, AbstractHorse horse) {
        if (!PaddockPlugin.on(plugin, Feature.INFO)) return List.of();
        List<String[]> out = new ArrayList<>();
        out.add(new String[]{"panel.type", StableMenu.label(plugin.lang, player, horse.getType().name())});
        out.add(new String[]{"animal-owner", plugin.claims.claimed(horse) ? plugin.claims.ownerName(horse) : plugin.lang.plain(player, "animal-free")});
        out.add(new String[]{"animal-riders", trustedNames(player, horse)});
        out.add(new String[]{"animal-stats", PaddockPlugin.stats(plugin, player, horse)});
        if (PaddockPlugin.on(plugin, Feature.BREEDING)) {
            String[] parents = plugin.claims.parents(horse);
            out.add(new String[]{"animal-breeding", plugin.breedingRating(horse) + "/100" + (parents == null ? "" : " · " + parents[0] + " × " + parents[1])});
        }
        return out;
    }

    String trustedNames(Player player, AbstractHorse horse) {
        List<String> names = new ArrayList<>();
        for (UUID id : plugin.claims.trusted(horse)) {
            String trustedName = Bukkit.getOfflinePlayer(id).getName();
            String grant = plugin.claims.ridingOnly(horse, id) ? "ride-rights" : "legacy-rights";
            names.add((trustedName == null ? id.toString().substring(0, 8) : trustedName) + " (" + plugin.lang.plain(player, grant) + ")");
        }
        return names.isEmpty() ? "-" : String.join(", ", names);
    }

    void compare(Player player) {
        if (PaddockPlugin.off(plugin, player, Feature.INFO)) return;
        HorseComparison.show(plugin.core.compat(), player, plugin.lang, (int) Math.ceil(plugin.reach), PaddockPlugin.on(plugin, Feature.BREEDING) ? plugin.claims : null);
    }

    void info(Player player) {
        if (PaddockPlugin.off(plugin, player, Feature.INFO)) return;
        AbstractHorse horse = plugin.target(player);
        if (horse == null) { plugin.lang.send(player, "no-target"); return; }
        String owner = plugin.claims.claimed(horse) ? plugin.claims.ownerName(horse) : "-";
        plugin.lang.send(player, "info", "name", plugin.name(player, horse), "owner", owner, "trusted", trustedNames(player, horse), "stats", PaddockPlugin.stats(plugin, player, horse));
        String[] parents = plugin.claims.parents(horse);
        if (PaddockPlugin.on(plugin, Feature.BREEDING)) plugin.lang.send(player, "info-breeding", "rating", Integer.toString(plugin.breedingRating(horse)),
                "sire", parents == null ? "-" : parents[0], "dam", parents == null ? "-" : parents[1], "generation", Integer.toString(plugin.claims.generation(horse)));
    }

    void store(Player player) { plugin.store(player, null); }

    boolean store(Player player, UUID expected) { return store(player, expected, false); }

    boolean store(Player player, UUID expected, boolean overrideOffline) {
        if (PaddockPlugin.off(plugin, player, Feature.STABLE)) return false;
        if (!plugin.flags().allowedOrTell(Key.STABLE_STORE, player, player.getLocation())) return false;
        if (!player.hasPermission("vystormpaddock.use")) { plugin.lang.send(player, "denied"); return false; }
        AbstractHorse horse = PaddockPlugin.ownTarget(plugin, player);
        if (horse == null) return false;
        if (expected != null && !expected.equals(horse.getUniqueId())) { plugin.lang.send(player, "selection-changed"); return false; }
        if (Claims.pet(horse)) { plugin.lang.send(player, "pet-managed"); return false; }
        UUID owner = plugin.claims.owner(horse);
        try {
            List<Stable.Stored> animals = plugin.stable.list(owner);
            Player ownerOnline = Bukkit.getPlayer(owner);
            boolean offline = ownerOnline == null && !owner.equals(player.getUniqueId());
            if (offline && (!overrideOffline || !player.hasPermission("vystormpaddock.bypass"))) {
                plugin.lang.send(player, "offline-capacity");
                return false;
            }
            int limit = offline ? Math.max(plugin.defaultSlots, animals.size() + 1) : plugin.slots(ownerOnline != null ? ownerOnline : player);
            if (animals.size() >= limit) { plugin.lang.send(player, "stable-full", "max", Integer.toString(limit)); return false; }
            List<Entity> passengers = horse.getPassengers();
            if (passengers.stream().anyMatch(passenger -> !passenger.equals(player))) { plugin.lang.send(player, "mount-occupied"); return false; }
            Entity leash = horse.isLeashed() ? horse.getLeashHolder() : null;
            try {
                horse.eject();
                if (!horse.getPassengers().isEmpty()) throw new IOException("Could not dismount before storage");
                if (leash != null && !horse.setLeashHolder(null)) throw new IOException("Could not detach leash before storage");
                byte[] data = plugin.core.compat().storage().serializeEntity(horse);
                animals.add(new Stable.Stored(UUID.randomUUID().toString().substring(0, 8), AnimalFacts.name(horse), horse.getType().name(), System.currentTimeMillis(), data, horse.getCustomName() == null));
                plugin.stable.save(owner, animals);
            } catch (IOException | RuntimeException failure) {
                for (Entity passenger : passengers) if (!horse.getPassengers().contains(passenger)) horse.addPassenger(passenger);
                if (leash != null) horse.setLeashHolder(leash);
                throw failure;
            }
            Location at = horse.getLocation();
            horse.remove();
            PaddockPlugin.trade(plugin).invalidateOffers(horse.getUniqueId());
            if (offline) plugin.getLogger().info("Offline stable capacity override by " + player.getUniqueId() + " for " + owner + ", animal " + horse.getUniqueId());
            plugin.herdBook.forget(owner, horse.getUniqueId());
            at.getWorld().playSound(at, Sound.ENTITY_HORSE_GALLOP, 0.8f, 1.1f);
            plugin.lang.send(player, "stored", "name", plugin.name(player, horse), "count", Integer.toString(animals.size()), "max", Integer.toString(limit));
            return true;
        } catch (IOException | RuntimeException failure) {
            plugin.getLogger().log(Level.WARNING, "Could not store animal for " + player.getName(), failure);
            plugin.lang.send(player, "failed");
            return false;
        }
    }

    void showUnavailable(Player player) throws IOException {
        for (String item : plugin.stable.unavailable(player.getUniqueId())) plugin.lang.send(player, "stable-unavailable", "id", item);
    }

    void list(Player player) {
        if (PaddockPlugin.off(plugin, player, Feature.STABLE)) return;
        try {
            List<Stable.Stored> animals = plugin.stable.list(player.getUniqueId());
            showUnavailable(player);
            plugin.lang.send(player, "list-header", "count", Integer.toString(animals.size()), "max", Integer.toString(plugin.slots(player)));
            for (int i = 0; i < animals.size(); i++) {
                Stable.Stored animal = animals.get(i);
                plugin.core.compat().platform().sendMessage(player, plugin.lang.component(player, "list-entry", "number", Integer.toString(i + 1), "name", StableMenu.name(plugin.lang, player, animal),
                                "type", animal.type().toLowerCase(Locale.ROOT).replace('_', ' '))
                        .clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand("/paddock summon --id " + animal.id()))
                        .hoverEvent(net.kyori.adventure.text.event.HoverEvent.showText(plugin.lang.component(player, "list-hover", "name", StableMenu.name(plugin.lang, player, animal)))));
            }
            if (animals.isEmpty()) plugin.lang.send(player, "list-empty");
        } catch (IOException failure) {
            plugin.getLogger().log(Level.WARNING, "Could not read stable of " + player.getName(), failure);
            plugin.lang.send(player, "failed");
        }
    }

    void summon(Player player, String[] args) {
        summon(player, args, null, false);
    }

    void summon(Player player, String[] args, String id, boolean fromMenu) {
        if (PaddockPlugin.off(plugin, player, Feature.STABLE)) return;
        if (!plugin.flags().allowedOrTell(Key.STABLE_SUMMON, player, player.getLocation())) return;
        if (!player.hasPermission("vystormpaddock.use")) { plugin.lang.send(player, "denied"); return; }
        if (id == null && args.length < 2) {
            // no argument: a single stabled animal comes right away, several open the stable menu
            try {
                List<Stable.Stored> animals = plugin.stable.list(player.getUniqueId());
                if (animals.isEmpty()) { plugin.lang.send(player, "list-empty"); return; }
                if (animals.size() > 1) { if (PaddockPlugin.on(plugin, Feature.STABLE_MENU)) plugin.openStable(player); else plugin.list(player); return; }
                args = new String[]{"summon", "1"};
            } catch (IOException failure) {
                plugin.getLogger().log(Level.WARNING, "Could not read stable of " + player.getName(), failure);
                plugin.lang.send(player, "failed");
                return;
            }
        }
        if (plugin.disabledWorlds.contains(player.getWorld().getName().toLowerCase(Locale.ROOT))) { plugin.lang.send(player, "world-disabled"); return; }
        long now = System.currentTimeMillis();
        Long last = plugin.lastSummon.get(player.getUniqueId());
        if (last != null && now - last < plugin.summonCooldownMillis && !player.hasPermission("vystormpaddock.bypass")) {
            plugin.lang.send(player, "cooldown", "seconds", Long.toString((plugin.summonCooldownMillis - (now - last) + 999) / 1000));
            return;
        }
        try {
            List<Stable.Stored> animals = plugin.stable.list(player.getUniqueId());
            Stable.Stored chosen = id == null ? Stable.find(animals, String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length)))
                    : Stable.byId(animals, id);
            if (chosen == null) {
                String query = id == null ? String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length)) : "";
                if (id == null && Stable.named(animals, query).size() > 1) {
                    if (PaddockPlugin.on(plugin, Feature.STABLE_MENU)) plugin.openStable(player, query, 0); else plugin.list(player);
                } else plugin.lang.send(player, "not-in-stable");
                return;
            }
            // Reject incompatible entity data before removing the stored animal (e.g. after a server downgrade).
            Entity entity = plugin.core.compat().storage().deserializeEntity(chosen.data(), player.getWorld());
            // Folia: the detached animal still stands where it was stabled, maybe in another region, so its state can
            // only be read once it is spawned here. Until then a fresh animal of its kind gives the size, and the
            // saddle is checked after the spawn. Elsewhere (Paper, Spigot) the entity is always readable here.
            boolean readable = plugin.core.tasks().owns(entity);
            boolean ride = plugin.mountOnSummon && entity instanceof AbstractHorse && (!readable || PaddockCalls.saddled(entity));
            Location at;
            if (readable) at = PaddockCalls.landing(player.getLocation(), entity, ride);
            else {
                double[] size = PaddockCalls.sizeOf(player.getLocation(), entity);
                at = PaddockCalls.landing(player.getLocation(), size[0], size[1], ride, entity);
                // an unsaddled animal does not need the rider's headroom: try again without it, mount only with room
                if (at == null && ride) { at = PaddockCalls.landing(player.getLocation(), size[0], size[1], false, entity); ride = false; }
            }
            if (at == null) { plugin.lang.send(player, "no-landing"); return; }
            Location spawnAt = at;
            if (!plugin.stable.release(player.getUniqueId(), animals, chosen,
                    () -> readable ? plugin.core.compat().storage().spawnAt(entity, spawnAt) : PaddockCalls.spawnDetached(entity, spawnAt),
                    // not owned here (Folia) means it never moved to the landing spot: it is not in the world
                    () -> plugin.core.tasks().owns(entity) && entity.isInWorld())) {
                plugin.lang.send(player, "failed");
                return;
            }
            if (fromMenu) player.closeInventory();
            plugin.lastSummon.put(player.getUniqueId(), now);
            at.getWorld().playSound(at, Sound.ENTITY_HORSE_AMBIENT, 1f, 1f);
            if (entity instanceof AbstractHorse back) plugin.herdBook.seen(back);
            if (ride && !readable) ride = PaddockCalls.saddled(entity); // spawned here: its state is readable now
            if (ride) entity.addPassenger(player);
            at.getWorld().spawnParticle(org.bukkit.Particle.CLOUD, at.clone().add(0, 0.8, 0), 12, 0.4, 0.4, 0.4, 0.02);
            double healed = 0;
            if (entity instanceof org.bukkit.entity.LivingEntity living && !living.isDead()) {
                double max = AnimalFacts.attribute(living, plugin.core.compat().server().attribute("MAX_HEALTH", "GENERIC_MAX_HEALTH")), before = living.getHealth();
                double after = HorseMath.restedHealth(before, max, now - chosen.storedAt(), plugin.stableRestMillis);
                if (after > before) { living.setHealth(after); healed = after - before; }
            }
            if (healed >= 1) plugin.lang.send(player, "summoned-healed", "name", StableMenu.name(plugin.lang, player, chosen), "hearts", String.format(Locale.ROOT, "%.1f", healed / 2));
            else plugin.lang.send(player, "summoned", "name", StableMenu.name(plugin.lang, player, chosen));
        } catch (IOException | RuntimeException failure) {
            plugin.getLogger().log(Level.WARNING, "Could not summon animal for " + player.getName(), failure);
            plugin.lang.send(player, "failed");
        }
    }}
