package at.esoren.vystormpaddock;

import at.esoren.vystormpaddock.PaddockFlags.Key;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import org.bukkit.Bukkit;

import org.bukkit.entity.Player;

/** Race bets of Paddock: books per race, stakes, payouts, refunds and the bet log, with retries when the economy fails. Payouts may start on several riders' threads at once (Folia); the log and the retry lock the plugin as before. */
final class PaddockBets {
    private final PaddockPlugin plugin;

    PaddockBets(PaddockPlugin plugin) { this.plugin = plugin; }

    boolean betsEnabled() { return PaddockPlugin.on(plugin, Feature.BETTING) && plugin.getConfig().getBoolean(Feature.BETTING.path, true) && PaddockPlugin.economy(plugin) != null; }

    double houseCut() { return Math.clamp(plugin.getConfig().getDouble("betting.house-cut", 0.05), 0, 0.5); }

    boolean canBet(Player player) {
        return player.hasPermission("vystormpaddock.bet") && PaddockPlugin.on(plugin, Feature.RACES) && betsEnabled();
    }

    List<String> eligibleRiders(Player player, String prefix) {
        return eligibleBooks(player).stream().map(book -> book.riderName)
                .filter(name -> name.regionMatches(true, 0, prefix, 0, prefix.length())).toList();
    }

    List<RaceBets.Book> eligibleBooks(Player player) {
        if (!plugin.canBet(player)) return List.of();
        int limit = Math.clamp(plugin.getConfig().getInt("betting.max-bets", 20), 1, 200);
        return plugin.bets.books().stream().filter(book -> plugin.bets.availability(book.rider, player.getUniqueId(), limit).equals("ok"))
                .filter(book -> {
                    Player rider = Bukkit.getPlayer(book.rider);
                    return rider != null && player.canSee(rider);
                }).sorted(java.util.Comparator.comparing(book -> book.riderName, String.CASE_INSENSITIVE_ORDER)).toList();
    }

    void openBets(Player player) {
        List<ChoiceMenu.Choice> choices = new ArrayList<>();
        for (RaceBets.Book book : eligibleBooks(player)) {
            choices.add(new ChoiceMenu.Choice(org.bukkit.Material.PLAYER_HEAD, book.riderName + " (" + book.course + ")",
                    () -> chooseSide(player, book)));
        }
        if (choices.isEmpty()) { plugin.lang.send(player, "bet.none-open"); return; }
        ChoiceMenu.open(plugin, player, plugin.lang.plain(player, "bet-menu"), choices, 0);
    }

    void chooseSide(Player player, RaceBets.Book book) {
        List<ChoiceMenu.Choice> sides = new ArrayList<>();
        for (String side : List.of("beat", "miss")) {
            String label = plugin.lang.plain(player, "bet.side-" + side);
            sides.add(new ChoiceMenu.Choice(org.bukkit.Material.GOLD_INGOT, label, () -> chooseStake(player, book, side, label)));
        }
        ChoiceMenu.open(plugin, player, book.riderName, sides, 0);
    }

    void chooseStake(Player player, RaceBets.Book book, String side, String label) {
        var amounts = PaddockCommands.betAmounts(plugin.getConfig().getDouble("betting.min", 10), plugin.getConfig().getDouble("betting.max", 1000), "");
        java.util.function.Consumer<String> confirmStake = amount -> plugin.confirm(player, plugin.lang.plain(player, "bet-check",
                "amount", amount, "rider", book.riderName, "side", label), () -> {
            if (!plugin.canBet(player) || plugin.bets.book(book.rider) != book) { plugin.lang.send(player, "selection-changed"); return; }
            plugin.bet(player, book.riderName, side, amount);
        });
        List<ChoiceMenu.Choice> choices = new ArrayList<>();
        for (String amount : amounts) choices.add(new ChoiceMenu.Choice(org.bukkit.Material.GOLD_NUGGET, amount, () -> confirmStake.accept(amount)));
        if (amounts.size() > 1) choices.add(new ChoiceMenu.Choice(org.bukkit.Material.NAME_TAG, plugin.lang.plain(player, "stake-menu"),
                () -> {
                    try {
                        plugin.core.dialogs().prompt(plugin.host, player, plugin.lang.ref("stake-menu"), plugin.lang.ref("stake-menu"), amounts.getFirst(),
                                confirmStake, () -> {}, Player::isOnline);
                    } catch (RuntimeException | LinkageError unavailable) {
                        plugin.lang.send(player, "bet.usage");
                        chooseStake(player, book, side, label);
                    }
                }));
        ChoiceMenu.open(plugin, player, plugin.lang.plain(player, "stake-menu"), choices, 0);
    }

    /** Rider entered a start circle: open the book and tell players nearby. */
    void betsOpened(Player rider, Races.Course course) {
        if (!betsEnabled()) return;
        RaceBets.Book previous = plugin.bets.book(rider.getUniqueId());
        if (previous != null && !previous.course.equals(course.name())) plugin.refundRace(rider.getUniqueId());
        plugin.bets.open(rider.getUniqueId(), rider.getName(), course.name());
        double radius = Math.clamp(plugin.getConfig().getDouble("betting.announce-radius", 48), 4, 512);
        long best = PaddockBets.best(course, rider.getUniqueId());
        for (Player other : rider.getWorld().getPlayers())
            if (!other.equals(rider) && !PaddockBets.muted(other, "bets") && other.hasPermission("vystormpaddock.bet") && other.getLocation().distanceSquared(rider.getLocation()) <= radius * radius)
                plugin.core.compat().platform().sendMessage(other, plugin.lang.component(other, "bet.open", "rider", rider.getName(), "course", course.name(), "target", PaddockPlugin.target(plugin, other, best)));
    }

    Msg toggleAlerts(Player player, String kind) {
        var key = new org.bukkit.NamespacedKey("vystormpaddock", "mute_" + kind);
        if (PaddockBets.muted(player, kind)) player.getPersistentDataContainer().remove(key);
        else player.getPersistentDataContainer().set(key, org.bukkit.persistence.PersistentDataType.BYTE, (byte) 1);
        return new Msg(true, "alerts-setting", "state", alertState(player, kind));
    }

    /** "on" or "off" for the message switches of a player. */
    String alertState(Player player, String kind) { return plugin.lang.plain(player, PaddockBets.muted(player, kind) ? "state-off" : "state-on"); }

    /** The run started: no more bets. */
    void betsLocked(Player rider, Races.Course course) {
        RaceBets.Book waiting = plugin.bets.book(rider.getUniqueId());
        if (waiting != null && !waiting.course.equals(course.name())) { plugin.refundRace(rider.getUniqueId()); return; }
        RaceBets.Book book = plugin.bets.lock(rider.getUniqueId(), PaddockBets.best(course, rider.getUniqueId()));
        if (book == null) return;
        var economy = PaddockPlugin.economy(plugin);
        String pool = economy == null ? String.valueOf(book.pool()) : economy.format(book.pool());
        plugin.lang.send(rider, "bet.closed-rider", "count", book.bets.size(), "pool", pool);
        for (RaceBets.Bet bet : book.bets) { Player p = Bukkit.getPlayer(bet.bettor()); if (p != null) plugin.lang.send(p, "bet.closed", "rider", book.riderName, "pool", pool); }
    }

    /** The run ended: {@code millis} &lt; 0 = cancelled or timed out. */
    void betsSettled(UUID rider, long millis) {
        RaceBets.Book book = plugin.bets.remove(rider);
        if (book == null) return;
        if (!book.locked) { refund(book, "bet.refund"); return; }
        RaceBets.Side winner = RaceBets.outcome(book.target, millis);
        Map<UUID, Double> pay = RaceBets.payouts(book.bets, winner, houseCut());
        logBets(book, millis, winner, pay);
        settle(book, pay, book.oneSided() ? "bet.returned" : "bet.won");
    }

    /** Writes every settled bet to data/bet-log.csv and tells admins online about bets that look arranged. Nothing is blocked. */
    void logBets(RaceBets.Book book, long millis, RaceBets.Side winner, Map<UUID, Double> pay) {
        synchronized (plugin) {
            if (!plugin.getConfig().getBoolean(Feature.BET_LOG.path, true)) return;
            long now = System.currentTimeMillis();
            StringBuilder lines = new StringBuilder();
            List<String> alerts = new ArrayList<>();
            for (RaceBets.Bet bet : book.bets) {
                boolean party;
                try { party = plugin.core.parties().sameParty(book.rider, bet.bettor()); } catch (RuntimeException none) { party = false; }
                double payout = pay.getOrDefault(bet.bettor(), 0.0);
                String flag = payout > bet.amount() ? RaceBets.suspicion(bet, winner, millis, party) : "";
                lines.append(RaceBets.logLine(now, book, millis, winner, bet, payout, flag)).append(System.lineSeparator());
                if (!flag.isEmpty()) alerts.add(String.format(Locale.ROOT, "%s (%s): %.2f → %.2f (+%.2f)",
                        bet.name(), flag, bet.amount(), payout, payout - bet.amount()));
            }
            if (!alerts.isEmpty()) {
                String details = String.join(", ", alerts);
                plugin.getLogger().warning("Race bet review " + book.course + " / " + book.riderName + ": " + details);
                for (Player admin : Bukkit.getOnlinePlayers()) if (admin.hasPermission("vystormpaddock.admin"))
                    plugin.lang.send(admin, "bet-review", "course", book.course, "rider", book.riderName, "details", details);
            }
            try {
                java.nio.file.Path file = plugin.getDataFolder().toPath().resolve("data").resolve("bet-log.csv");
                java.nio.file.Files.createDirectories(file.getParent());
                if (!java.nio.file.Files.exists(file)) lines.insert(0, "time,course,rider,target_ms,run_ms,winner,bettor,side,amount,payout,flag" + System.lineSeparator());
                java.nio.file.Files.writeString(file, lines, java.nio.charset.StandardCharsets.UTF_8, java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
            } catch (java.io.IOException failure) { plugin.getLogger().warning("bet-log.csv not written: " + failure.getMessage()); }
        }
    }

    /** Rider left the start without starting (got off the horse, logged out). */
    void betsCancelled(UUID rider) {
        RaceBets.Book book = plugin.bets.book(rider);
        if (book != null && !book.locked) refund(plugin.bets.remove(rider), "bet.refund");
    }

    void notifyRaceEnd(UUID id, String course) {
        Player rider = Bukkit.getPlayer(id);
        if (rider != null) plugin.lang.send(rider, "race-cancelled", "course", course);
    }

    void refundRace(UUID rider) { refund(plugin.bets.remove(rider), "bet.returned"); }

    void refundBoundary(UUID rider) { refund(plugin.bets.remove(rider), "boundary-refund"); }

    void betsRefundAll() { for (RaceBets.Book book : plugin.bets.books()) refund(plugin.bets.remove(book.rider), "bet.returned"); }

    void refund(RaceBets.Book book, String key) {
        if (book != null) settle(book, RaceBets.refunds(book.bets), key);
    }

    void paymentError(IOException failure) {
        plugin.payments = null;
        plugin.getLogger().log(Level.SEVERE, "Payments paused. Check payments.yml and Vault history before restarting.", failure);
    }

    void settle(RaceBets.Book book, Map<UUID, Double> amounts, String receipt) {
        if (plugin.payments == null || book.bets.isEmpty()) return;
        try {
            plugin.payments.settle(book.rider, book.course, amounts, receipt);
            plugin.retryPayments(false);
        } catch (IOException failure) { paymentError(failure); }
    }

    // synchronized: payouts may start on several riders' threads at once (Folia)
    void retryPayments(boolean remind) {
        synchronized (plugin) {
            if (plugin.paying || plugin.payments == null || plugin.payments.entries().isEmpty()) return;
            plugin.paying = true;
            try {
                var vault = PaddockPlugin.economy(plugin);
                var provider = vault == null ? null : vault.economySnapshot();
                for (var item : plugin.payments.entries().entrySet()) {
                    UUID ref = item.getKey();
                    Payments.Entry row = item.getValue();
                    if (row.state() == Payments.State.HELD) continue;
                    if (row.state() == Payments.State.REVIEW || provider == null || !row.provider().equals(provider.economyName())) {
                        if (remind) plugin.getLogger().warning("Unresolved payment " + ref + " for " + row.player() + " (" + row.amount() + ", " + row.provider() + ", " + row.operation() + ")");
                        continue;
                    }
                    if (row.state() != Payments.State.CREDITED) {
                        plugin.payments.review(ref, "credit " + row.receipt());
                        if (row.amount() > 0 && !provider.deposit(Bukkit.getOfflinePlayer(row.player()), row.amount()).successful()) {
                            plugin.payments.state(ref, Payments.State.DUE);
                            if (remind) plugin.getLogger().warning("Vault refused payment " + ref + " for " + row.player());
                            continue;
                        }
                        plugin.payments.state(ref, Payments.State.CREDITED);
                    }
                    Player player = Bukkit.getPlayer(row.player());
                    String rider = Bukkit.getOfflinePlayer(row.rider()).getName();
                    Object[] values = {"rider", rider == null ? row.course() : rider, "amount", provider.format(row.amount()), "stake", provider.format(row.stake()), "course", row.course()};
                    if (player == null) plugin.core.message().inbox().send(plugin.host, row.player(), row.receipt(), values);
                    else plugin.lang.send(player, row.receipt(), values);
                    plugin.payments.remove(ref);
                }
            } catch (IOException failure) { paymentError(failure); }
            catch (RuntimeException failure) { plugin.getLogger().log(Level.WARNING, "Payment processing interrupted. Check the retained references.", failure); }
            finally { plugin.paying = false; }
        }
    }

    /** {@code /paddock bet [rider beat|miss amount]}: without arguments lists open books. */
    void bet(Player player, String riderName, String sideText, String amountText) {
        if (!PaddockPlugin.on(plugin, Feature.BETTING) || !plugin.getConfig().getBoolean(Feature.BETTING.path, true)) { plugin.lang.send(player, "feature-off"); return; }
        if (PaddockPlugin.needs(plugin, player, Feature.RACES)) return; // bets are placed on races
        if (riderName != null && !plugin.flags().allowedOrTell(Key.RACE_BETTING, player, player.getLocation())) return;
        var economy = PaddockPlugin.economy(plugin);
        if (economy == null) { plugin.lang.send(player, "bet.no-economy"); return; }
        double cut = houseCut();
        if (riderName == null) {
            List<RaceBets.Book> open = plugin.bets.books().stream().filter(b -> !b.locked).toList();
            if (open.isEmpty()) { plugin.lang.send(player, "bet.none-open"); return; }
            for (RaceBets.Book b : open) {
                if (b.oneSided()) plugin.lang.send(player, "pool-refundable");
                plugin.lang.send(player, "bet.row", "rider", b.riderName, "course", b.course, "pool", economy.format(b.pool()),
                    "beat", String.format(java.util.Locale.ROOT, "%.2f", b.odds(RaceBets.Side.BEAT, cut)), "miss", String.format(java.util.Locale.ROOT, "%.2f", b.odds(RaceBets.Side.MISS, cut)));
            }
            return;
        }
        Player rider = Bukkit.getPlayerExact(riderName);
        RaceBets.Side side = sideText == null ? null : switch (sideText.toLowerCase(java.util.Locale.ROOT)) {
            case "beat", "win", "schlagen", "sieg" -> RaceBets.Side.BEAT;
            case "miss", "lose", "verfehlen", "niederlage" -> RaceBets.Side.MISS;
            default -> sideText.equalsIgnoreCase(plugin.lang.plain(player, "bet.word-beat")) ? RaceBets.Side.BEAT
                    : sideText.equalsIgnoreCase(plugin.lang.plain(player, "bet.word-miss")) ? RaceBets.Side.MISS : null;
        };
        double amount;
        try { amount = amountText == null ? Double.NaN : Double.parseDouble(amountText.replace(',', '.')); } catch (NumberFormatException bad) { amount = Double.NaN; }
        if (rider == null || side == null || Double.isNaN(amount)) { plugin.lang.send(player, "bet.usage"); return; }
        double min = Math.max(0.01, plugin.getConfig().getDouble("betting.min", 10)), max = Math.max(min, plugin.getConfig().getDouble("betting.max", 1000));
        String code = plugin.bets.check(rider.getUniqueId(), player.getUniqueId(), amount, min, max, Math.clamp(plugin.getConfig().getInt("betting.max-bets", 20), 1, 200));
        if (!code.equals("ok")) { plugin.lang.send(player, "bet.error-" + code, "rider", rider.getName(), "min", economy.format(min), "max", economy.format(max)); return; }
        if (plugin.payments == null) { plugin.lang.send(player, "failed"); return; }
        var bound = economy.economySnapshot();
        if (!bound.has(player, amount)) { plugin.lang.send(player, "bet.error-money"); return; }
        try {
            UUID ref = plugin.payments.prepare(player.getUniqueId(), rider.getUniqueId(), plugin.bets.book(rider.getUniqueId()).course, amount, bound.economyName());
            if (!bound.withdraw(player, amount).successful()) {
                plugin.payments.remove(ref);
                plugin.lang.send(player, "bet.error-money");
                return;
            }
            plugin.payments.held(ref);
        } catch (IOException failure) { paymentError(failure); plugin.lang.send(player, "failed"); return; }
        plugin.bets.place(rider.getUniqueId(), new RaceBets.Bet(player.getUniqueId(), player.getName(), side, amount));
        RaceBets.Book book = plugin.bets.book(rider.getUniqueId());
        if (book.oneSided()) plugin.lang.send(player, "pool-refundable");
        plugin.lang.send(player, "bet.placed", "amount", economy.format(amount), "rider", rider.getName(), "side", plugin.lang.plain(player, side == RaceBets.Side.BEAT ? "bet.side-beat" : "bet.side-miss"),
                "odds", String.format(java.util.Locale.ROOT, "%.2f", book.odds(side, cut)));
    }

    static long best(Races.Course course, UUID rider) { Races.Time time = course.times().get(rider); return time == null ? -1 : time.millis(); }

    static boolean muted(Player player, String kind) {
        return player.getPersistentDataContainer().has(new org.bukkit.NamespacedKey("vystormpaddock", "mute_" + kind), org.bukkit.persistence.PersistentDataType.BYTE);
    }
}
