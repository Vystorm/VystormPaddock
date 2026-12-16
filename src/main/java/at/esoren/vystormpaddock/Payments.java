package at.esoren.vystormpaddock;

import Vystorm.vystorm_core._coreMethods.dataStorage.AtomicFilesInterface;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.configuration.file.YamlConfiguration;

/** Obligations survive restarts. An interrupted provider call needs reconciliation against Vault history. */
final class Payments {
    enum State { REVIEW, HELD, DUE, CREDITED }
    record Entry(UUID player, UUID rider, String course, double stake, double amount, String provider, State state, String receipt, String operation, long updatedAt) {
        Entry change(State state, double amount, String receipt) {
            return new Entry(player, rider, course, stake, amount, provider, state, receipt, operation, System.currentTimeMillis());
        }
    }

    private final Path file;
    private final AtomicFilesInterface files;
    // bets of riders in different regions are written from their own threads (Folia): one change at a time
    private volatile Map<UUID, Entry> entries = Map.of();

    Payments(Path file, AtomicFilesInterface files) throws IOException {
        this.file = file;
        this.files = files;
        if (Files.notExists(file)) return;
        YamlConfiguration yaml = new YamlConfiguration();
        Map<UUID, Entry> loaded = new LinkedHashMap<>();
        try {
            yaml.load(file.toFile());
            for (String id : yaml.getKeys(false)) {
                var row = yaml.getConfigurationSection(id);
                double stake = row.getDouble("stake", Double.NaN), amount = row.getDouble("amount", Double.NaN);
                if (!(stake > 0) || !Double.isFinite(stake) || !(amount >= 0) || !Double.isFinite(amount)
                        || !row.isString("provider") || !row.isString("receipt") || !row.isString("course")) throw new IllegalArgumentException(id);
                loaded.put(UUID.fromString(id), new Entry(UUID.fromString(row.getString("player")), UUID.fromString(row.getString("rider")),
                        row.getString("course"), stake, amount, row.getString("provider"), State.valueOf(row.getString("state")), row.getString("receipt"), row.getString("operation", "unknown"), row.getLong("updated-at")));
            }
        } catch (Exception failure) { throw new IOException("Cannot read " + file, failure); }
        entries = loaded;
    }

    Map<UUID, Entry> entries() { return Map.copyOf(entries); }

    synchronized UUID prepare(UUID player, UUID rider, String course, double stake, String provider) throws IOException {
        UUID id = UUID.randomUUID();
        var next = new LinkedHashMap<>(entries);
        next.put(id, new Entry(player, rider, course, stake, stake, provider, State.REVIEW, "bet.returned", "withdraw stake or price", System.currentTimeMillis()));
        write(next);
        return id;
    }

    synchronized void review(UUID id, String operation) throws IOException {
        var next = new LinkedHashMap<>(entries);
        Entry row = entries.get(id);
        next.put(id, new Entry(row.player, row.rider, row.course, row.stake, row.amount, row.provider,
                State.REVIEW, row.receipt, operation, System.currentTimeMillis()));
        write(next);
    }

    synchronized void state(UUID id, State state) throws IOException {
        var next = new LinkedHashMap<>(entries);
        Entry row = entries.get(id);
        next.put(id, row.change(state, row.amount, row.receipt));
        write(next);
    }

    synchronized void tradeRefund(UUID id) throws IOException {
        var next = new LinkedHashMap<>(entries);
        Entry row = entries.get(id);
        next.put(id, row.change(State.DUE, row.stake, "trade-refunded"));
        write(next);
    }

    void held(UUID id) throws IOException { state(id, State.HELD); }

    synchronized void remove(UUID id) throws IOException {
        var next = new LinkedHashMap<>(entries);
        next.remove(id);
        write(next);
    }

    synchronized void recover() throws IOException {
        if (entries.values().stream().noneMatch(row -> row.state == State.HELD)) return;
        var next = new LinkedHashMap<>(entries);
        next.replaceAll((id, row) -> row.state == State.HELD ? row.change(State.DUE, row.stake, "bet.returned") : row);
        write(next);
    }

    synchronized void settle(UUID rider, String course, Map<UUID, Double> payouts, String receipt) throws IOException {
        var next = new LinkedHashMap<>(entries);
        next.replaceAll((id, row) -> {
            if (row.state != State.HELD || !row.rider.equals(rider) || !row.course.equals(course)) return row;
            double amount = payouts.getOrDefault(row.player, 0.0);
            return row.change(State.DUE, amount, amount > 0 ? receipt : "bet.lost");
        });
        write(next);
    }

    private void write(Map<UUID, Entry> next) throws IOException {
        YamlConfiguration yaml = new YamlConfiguration();
        next.forEach((id, row) -> {
            var section = yaml.createSection(id.toString());
            section.set("player", row.player.toString());
            section.set("rider", row.rider.toString());
            section.set("course", row.course);
            section.set("stake", row.stake);
            section.set("amount", row.amount);
            section.set("provider", row.provider);
            section.set("state", row.state.name());
            section.set("receipt", row.receipt);
            section.set("operation", row.operation);
            section.set("updated-at", row.updatedAt);
        });
        files.write(file, yaml);
        entries = next;
    }
}
