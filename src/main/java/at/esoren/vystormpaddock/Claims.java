package at.esoren.vystormpaddock;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

/**
 * Ownership lives on the animal itself (persistent data): owner UUID, owner name and trusted UUIDs. It therefore
 * survives restarts, chunk unloads and the trip into and out of the stable without any database.
 */
public final class Claims {
    private final NamespacedKey owner, ownerName, trusted, sire, dam, generation;
    private final NamespacedKey rideOnly;
    /** Parent animal ids of foals born from 1.24 on (relatedness in /paddock compare). */
    private NamespacedKey sireId, damId;
    private final java.util.Map<String, String> revoked = java.util.Collections.synchronizedMap(new java.util.HashMap<>());
    private boolean revocationsReadable = true;
    private java.nio.file.Path revocationsFile;

    void loadRevocations(Plugin plugin) {
        revocationsFile = plugin.getDataFolder().toPath().resolve("revocations.yml");
        if (java.nio.file.Files.notExists(revocationsFile)) return;
        try {
            var yaml = new org.bukkit.configuration.file.YamlConfiguration();
            yaml.load(revocationsFile.toFile());
            for (String key : yaml.getKeys(false)) {
                if (!yaml.isString(key)) throw new IllegalArgumentException(key);
                revoked.put(key, yaml.getString(key));
            }
        } catch (Exception failure) {
            revocationsReadable = false;
            plugin.getLogger().severe("Cannot read revocations.yml. Trusted access suspended: " + failure);
        }
    }

    void revokeAll(UUID ownerId, UUID player) throws java.io.IOException {
        if (!revocationsReadable) throw new java.io.IOException("Repair revocations.yml before changing access");
        String pair = ownerId + "_" + player;
        String token = UUID.randomUUID().toString();
        var yaml = new org.bukkit.configuration.file.YamlConfiguration();
        revoked.forEach(yaml::set);
        yaml.set(pair, token);
        java.nio.file.Files.createDirectories(revocationsFile.getParent());
        var temp = java.nio.file.Files.createTempFile(revocationsFile.getParent(), "revocations-", ".tmp");
        try {
            yaml.save(temp.toFile());
            java.nio.file.Files.move(temp, revocationsFile, java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            revoked.put(pair, token);
        } finally { java.nio.file.Files.deleteIfExists(temp); }
    }

    private NamespacedKey generationKey(UUID id) { return new NamespacedKey(trusted.getNamespace(), "grant_" + id); }

    void setRidingGrant(Entity animal, UUID id, boolean add) {
        var data = animal.getPersistentDataContainer();
        Set<UUID> riders = parse(data.get(rideOnly, PersistentDataType.STRING));
        if (add) {
            riders.add(id);
            String epoch = revoked.get(owner(animal) + "_" + id);
            if (epoch != null) data.set(generationKey(id), PersistentDataType.STRING, epoch);
        } else {
            riders.remove(id);
            data.remove(generationKey(id));
        }
        data.set(rideOnly, PersistentDataType.STRING, format(riders));
    }

    boolean ridingOnly(Entity animal, Player player) {
        return !player.getUniqueId().equals(owner(animal)) && !player.hasPermission("vystormpaddock.bypass")
                && ridingOnly(animal, player.getUniqueId());
    }

    boolean ridingOnly(Entity animal, UUID id) {
        return parse(animal.getPersistentDataContainer().get(rideOnly, PersistentDataType.STRING)).contains(id);
    }

    /** Vystorm Pets marks its animals with these keys; such animals belong to Pets, Paddock only protects them. */
    static final NamespacedKey PET_ID = NamespacedKey.fromString("vystormpets:pet_id"), PET_OWNER = NamespacedKey.fromString("vystormpets:pet_owner");

    /** Animal types Vystorm Pets takes over on taming; with Pets installed Paddock leaves them to Pets. */
    static boolean petsType(Entity animal) {
        return switch (animal.getType().name()) {
            case "HORSE", "DONKEY", "LLAMA", "CAMEL" -> true;
            default -> false;
        };
    }

    public Claims(Plugin plugin) {
        owner = new NamespacedKey(plugin, "owner");
        ownerName = new NamespacedKey(plugin, "owner_name");
        rideOnly = new NamespacedKey(plugin, "riding_only");
        trusted = new NamespacedKey(plugin, "trusted");
        sire = new NamespacedKey(plugin, "sire");
        sireId = new NamespacedKey(plugin, "sire_id");
        damId = new NamespacedKey(plugin, "dam_id");
        dam = new NamespacedKey(plugin, "dam");
        generation = new NamespacedKey(plugin, "generation");
    }

    /** True for animals managed by Vystorm Pets. */
    public static boolean pet(Entity entity) { return entity.getPersistentDataContainer().has(PET_ID, PersistentDataType.STRING); }

    /** trust.enabled and pets-protection.enabled; off, trusted players or Vystorm Pets owners count for nothing (the data stays). */
    private volatile boolean trustOn = true, petsOn = true;

    void switches(boolean trust, boolean pets) { trustOn = trust; petsOn = pets; }

    /** Members of plots and protected areas, asked live where the animal stands; NONE without Core 0.88.2. */
    RegionTrust regions = RegionTrust.NONE;
    private volatile boolean regionsOn = true;

    void regionMembers(boolean on) { regionsOn = on; }

    /** Owner: Paddock claim, else the Vystorm Pets owner (while pets-protection is on), else null. */
    public UUID owner(Entity entity) {
        String raw = entity.getPersistentDataContainer().get(owner, PersistentDataType.STRING);
        if (raw == null && petsOn) raw = entity.getPersistentDataContainer().get(PET_OWNER, PersistentDataType.STRING);
        try { return raw == null ? null : UUID.fromString(raw); } catch (IllegalArgumentException broken) { return null; }
    }

    public String ownerName(Entity entity) {
        String name = entity.getPersistentDataContainer().get(ownerName, PersistentDataType.STRING);
        if (name == null) {
            UUID id = owner(entity);
            name = id == null ? null : org.bukkit.Bukkit.getOfflinePlayer(id).getName();
        }
        return name == null ? "?" : name;
    }

    public boolean claimed(Entity entity) { return owner(entity) != null; }

    public void claim(Entity entity, Player player) {
        PersistentDataContainer data = entity.getPersistentDataContainer();
        data.set(owner, PersistentDataType.STRING, player.getUniqueId().toString());
        data.set(ownerName, PersistentDataType.STRING, player.getName());
        data.remove(trusted);
        data.remove(rideOnly);
    }

    public void release(Entity entity) {
        PersistentDataContainer data = entity.getPersistentDataContainer();
        data.remove(owner);
        data.remove(ownerName);
        data.remove(trusted);
        data.remove(rideOnly);
    }

    public Set<UUID> trusted(Entity entity) {
        var data = entity.getPersistentDataContainer();
        Set<UUID> ids = parse(data.get(trusted, PersistentDataType.STRING));
        if (!revocationsReadable) ids.clear();
        if (!revoked.isEmpty()) {
            UUID ownerId = owner(entity);
            ids.removeIf(id -> {
                String epoch = revoked.get(ownerId + "_" + id);
                return epoch != null && !epoch.equals(data.get(generationKey(id), PersistentDataType.STRING));
            });
        }
        return ids;
    }

    public void trusted(Entity entity, Set<UUID> players) {
        if (players.isEmpty()) entity.getPersistentDataContainer().remove(trusted);
        else entity.getPersistentDataContainer().set(trusted, PersistentDataType.STRING, format(players));
    }

    /** Unclaimed animals are open to everyone; claimed ones to the owner, trusted players and bypass admins. */
    public boolean allowed(Entity entity, Player player) {
        UUID id = owner(entity);
        if (id == null || id.equals(player.getUniqueId())) return true;
        if (player.hasPermission("vystormpaddock.bypass")) return true;
        return trustOn && trusted(entity).contains(player.getUniqueId())
                || regions != RegionTrust.NONE && regionsOn && regions.trusts(entity.getLocation(), id, player.getUniqueId());
    }

    static Set<UUID> parse(String raw) {
        Set<UUID> out = new LinkedHashSet<>();
        if (raw == null || raw.isBlank()) return out;
        for (String part : raw.split(",")) {
            try { out.add(UUID.fromString(part.trim())); } catch (IllegalArgumentException ignored) { }
        }
        return out;
    }

    static String format(Set<UUID> players) {
        StringBuilder out = new StringBuilder();
        for (UUID id : players) {
            if (!out.isEmpty()) out.append(',');
            out.append(id);
        }
        return out.toString();
    }

    /** Remembers both parents (names) and the generation of a foal. */
    public void pedigree(Entity child, String sireName, String damName, int parentGeneration) {
        PersistentDataContainer data = child.getPersistentDataContainer();
        data.set(sire, PersistentDataType.STRING, sireName);
        data.set(dam, PersistentDataType.STRING, damName);
        data.set(generation, PersistentDataType.INTEGER, parentGeneration + 1);
    }

    /** Remembers the parents' entity ids as well (foals born from 1.24 on). */
    public void parentIds(Entity child, UUID sireUuid, UUID damUuid) {
        PersistentDataContainer data = child.getPersistentDataContainer();
        if (sireUuid != null) data.set(sireId, PersistentDataType.STRING, sireUuid.toString());
        if (damUuid != null) data.set(damId, PersistentDataType.STRING, damUuid.toString());
    }

    /** The known parent ids (0 to 2). */
    public Set<UUID> parentIds(Entity entity) {
        PersistentDataContainer data = entity.getPersistentDataContainer();
        Set<UUID> out = new LinkedHashSet<>();
        for (NamespacedKey key : new NamespacedKey[]{sireId, damId}) {
            String raw = data.get(key, PersistentDataType.STRING);
            if (raw == null) continue;
            try { out.add(UUID.fromString(raw)); } catch (IllegalArgumentException ignored) { }
        }
        return out;
    }

    public String[] parents(Entity entity) {
        PersistentDataContainer data = entity.getPersistentDataContainer();
        String s = data.get(sire, PersistentDataType.STRING), d = data.get(dam, PersistentDataType.STRING);
        return s == null || d == null ? null : new String[]{s, d};
    }

    public int generation(Entity entity) { return entity.getPersistentDataContainer().getOrDefault(generation, PersistentDataType.INTEGER, 0); }
}
