package at.esoren.vystormpaddock;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import Vystorm.vystorm_core._coreMethods.dataStorage.AtomicFilesInterface;
import Vystorm.vystorm_core._integrations.vault.VaultInterface;
import Vystorm.vystorm_core.lang.Lang;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import net.kyori.adventure.text.Component;
import org.bukkit.*;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.persistence.PersistentDataContainer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;

/** Where server owners lose money: race bets (placing, refunds, payouts, retries), paid animal sales and who may store whose animal. */
class MoneyFlowTest {
    @TempDir Path folder;
    private static final AtomicFilesInterface FILES = AtomicFilesInterface.DEFAULT;
    private static final VaultInterface.Transaction OK = new VaultInterface.Transaction(true, 0, 0, "");
    private static final VaultInterface.Transaction REFUSED = new VaultInterface.Transaction(false, 0, 0, "offline");

    private final PaddockPlugin plugin = spy(new PaddockPlugin(null));
    private final Vystorm.vystorm_core.API core = mock(Vystorm.vystorm_core.API.class, RETURNS_DEEP_STUBS);
    private final VaultInterface bank = mock(VaultInterface.class);
    private final Lang lang = mock(Lang.class, call -> call.getMethod().getReturnType() == Component.class ? Component.empty() : RETURNS_DEFAULTS.answer(call));
    private final List<Player> online = new ArrayList<>();
    /** Held here: a Location keeps its world only weakly. */
    private final World world = mock(World.class);
    private Payments ledger;

    @BeforeEach void wire() throws Exception {
        doReturn(new YamlConfiguration()).when(plugin).getConfig();
        doReturn(java.util.logging.Logger.getAnonymousLogger()).when(plugin).getLogger();
        doReturn(folder.toFile()).when(plugin).getDataFolder();
        when(core.vault()).thenReturn(bank);
        when(bank.isEconomyAvailable()).thenReturn(true);
        when(bank.economySnapshot()).thenReturn(bank);
        when(bank.economyName()).thenReturn("Bank");
        when(bank.format(anyDouble())).thenAnswer(call -> "$" + call.getArgument(0));
        ledger = new Payments(file(), FILES);
        set("payments", ledger);
        set("core", core);
        set("lang", lang);
    }

    private Path file() { return folder.resolve("payments.yml"); }

    private void set(String name, Object value) throws ReflectiveOperationException {
        var field = PaddockPlugin.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(plugin, value);
    }

    private Player player(String name) {
        Player player = mock(Player.class);
        UUID id = UUID.randomUUID();
        when(player.getUniqueId()).thenReturn(id);
        when(player.getName()).thenReturn(name);
        when(player.hasPermission(anyString())).thenReturn(true);
        when(player.getLocation()).thenReturn(new Location(null, 0, 64, 0));
        online.add(player);
        return player;
    }

    /** Bukkit knows every player made by {@link #player} as online and as offline account. */
    private MockedStatic<Bukkit> server() {
        MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class);
        for (Player p : online) {
            bukkit.when(() -> Bukkit.getPlayerExact(p.getName())).thenReturn(p);
            bukkit.when(() -> Bukkit.getPlayer(p.getUniqueId())).thenReturn(p);
            bukkit.when(() -> Bukkit.getOfflinePlayer(p.getUniqueId())).thenReturn(p);
        }
        bukkit.when(Bukkit::getOnlinePlayers).thenReturn(List.of());
        return bukkit;
    }

    private void canPay(Player bettor, double amount) {
        when(bank.has(bettor, amount)).thenReturn(true);
        when(bank.withdraw(bettor, amount)).thenReturn(OK);
    }

    // ---------- race bets ----------

    @Test void refusedWithdrawalLeavesNoBetAndNoLedgerRow() throws Exception {
        Player sam = player("Sam"), lee = player("Lee");
        plugin.bets.open(sam.getUniqueId(), "Sam", "Hill");
        when(bank.has(lee, 25.0)).thenReturn(true);
        when(bank.withdraw(lee, 25.0)).thenReturn(REFUSED);
        try (var bukkit = server()) { plugin.bet(lee, "Sam", "beat", "25"); }
        verify(lang).send(lee, "bet.error-money");
        assertTrue(plugin.bets.book(sam.getUniqueId()).bets.isEmpty());
        assertTrue(new Payments(file(), FILES).entries().isEmpty(), "a refused withdrawal must not leave a refund behind");
    }

    @Test void secondBetSelfBetAndPoorBettorNeverTouchTheirMoney() throws Exception {
        Player sam = player("Sam"), lee = player("Lee"), poor = player("Poor"), cheap = player("Cheap");
        plugin.bets.open(sam.getUniqueId(), "Sam", "Hill");
        canPay(lee, 25.0);
        when(bank.has(sam, 25.0)).thenReturn(true);
        try (var bukkit = server()) {
            plugin.bet(lee, "Sam", "beat", "25");
            plugin.bet(lee, "Sam", "miss", "25");
            plugin.bet(sam, "Sam", "beat", "25");
            plugin.bet(poor, "Sam", "miss", "25");
            plugin.bet(cheap, "Sam", "beat", "5"); // below the minimum of 10
        }
        verify(bank, times(1)).withdraw(lee, 25.0);
        verify(bank, never()).withdraw(eq(sam), anyDouble());
        verify(bank, never()).withdraw(eq(poor), anyDouble());
        verify(bank, never()).has(eq(cheap), anyDouble());
        verify(lang).send(eq(cheap), eq("bet.error-amount"), any(Object[].class));
        verify(lang).send(eq(lee), eq("bet.error-twice"), any(Object[].class));
        verify(lang).send(eq(sam), eq("bet.error-self"), any(Object[].class));
        verify(lang).send(poor, "bet.error-money");
        var rows = new Payments(file(), FILES).entries();
        assertEquals(1, rows.size());
        var row = rows.values().iterator().next();
        assertEquals(Payments.State.HELD, row.state());
        assertEquals(25.0, row.stake());
        assertEquals(List.of(lee.getUniqueId()), plugin.bets.book(sam.getUniqueId()).bets.stream().map(RaceBets.Bet::bettor).toList());
    }

    @Test void settledRacePaysWinnerOnceAfterHouseCutAndLoserNothing() throws Exception {
        Player sam = player("Sam"), lee = player("Lee"), kim = player("Kim");
        plugin.bets.open(sam.getUniqueId(), "Sam", "Hill");
        canPay(lee, 30.0);
        canPay(kim, 10.0);
        when(bank.deposit(any(), anyDouble())).thenReturn(OK);
        try (var bukkit = server()) {
            plugin.bet(lee, "Sam", "beat", "30");
            plugin.bet(kim, "Sam", "miss", "10");
            plugin.bets.lock(sam.getUniqueId(), -1);
            plugin.betsSettled(sam.getUniqueId(), 61_000); // finished, no best time yet: BEAT wins
            plugin.betsSettled(sam.getUniqueId(), 61_000); // a second end signal must not pay again
            plugin.retryPayments(true);
        }
        verify(bank, times(1)).deposit(lee, 38.0); // pool 40 minus 5 % house cut
        verify(bank, never()).deposit(eq(kim), anyDouble());
        verify(lang).send(eq(lee), eq("bet.won"), any(Object[].class));
        verify(lang).send(eq(kim), eq("bet.lost"), any(Object[].class));
        assertTrue(new Payments(file(), FILES).entries().isEmpty());
        List<String> log = Files.readAllLines(folder.resolve("data").resolve("bet-log.csv"));
        assertEquals(3, log.size(), "header and one line per bet");
        assertTrue(log.stream().anyMatch(line -> line.contains("\"Lee\",BEAT,30.00,38.00")), log.toString());
    }

    @Test void riderLeavingBeforeTheStartRefundsEveryStakeExactlyOnce() throws Exception {
        Player sam = player("Sam"), lee = player("Lee"), kim = player("Kim");
        plugin.bets.open(sam.getUniqueId(), "Sam", "Hill");
        canPay(lee, 30.0);
        canPay(kim, 10.0);
        when(bank.deposit(any(), anyDouble())).thenReturn(OK);
        try (var bukkit = server()) {
            plugin.bet(lee, "Sam", "beat", "30");
            plugin.bet(kim, "Sam", "miss", "10");
            plugin.betsCancelled(sam.getUniqueId());
            plugin.betsCancelled(sam.getUniqueId());
            PaddockPlugin.bets(plugin).betsRefundAll();
            plugin.retryPayments(true);
        }
        verify(bank, times(1)).deposit(lee, 30.0);
        verify(bank, times(1)).deposit(kim, 10.0);
        verify(lang).send(eq(lee), eq("bet.refund"), any(Object[].class));
        assertNull(plugin.bets.book(sam.getUniqueId()));
        assertTrue(new Payments(file(), FILES).entries().isEmpty());
    }

    @Test void runningRaceIsNotRefundedWhenRiderLeavesButAbortPaysTheMissSide() throws Exception {
        Player sam = player("Sam"), lee = player("Lee"), kim = player("Kim");
        plugin.bets.open(sam.getUniqueId(), "Sam", "Hill");
        canPay(lee, 30.0);
        canPay(kim, 10.0);
        when(bank.deposit(any(), anyDouble())).thenReturn(OK);
        try (var bukkit = server()) {
            plugin.bet(lee, "Sam", "beat", "30");
            plugin.bet(kim, "Sam", "miss", "10");
            plugin.bets.lock(sam.getUniqueId(), 50_000);
            plugin.betsCancelled(sam.getUniqueId()); // started: bets stay until the run ends
            verify(bank, never()).deposit(any(), anyDouble());
            assertTrue(new Payments(file(), FILES).entries().values().stream().allMatch(row -> row.state() == Payments.State.HELD));
            plugin.betsSettled(sam.getUniqueId(), -1); // timed out
        }
        verify(bank, times(1)).deposit(kim, 38.0);
        verify(bank, never()).deposit(eq(lee), anyDouble());
        assertTrue(Files.readString(folder.resolve("data").resolve("bet-log.csv")).contains("abort"), "a MISS win by cancelling is flagged for review");
    }

    @Test void failedReceiptAfterDepositNeverPaysTwice() throws Exception {
        Player sam = player("Sam"), lee = player("Lee");
        UUID ref = ledger.prepare(lee.getUniqueId(), sam.getUniqueId(), "Hill", 12, "Bank");
        ledger.held(ref);
        ledger.settle(sam.getUniqueId(), "Hill", Map.of(lee.getUniqueId(), 20.0), "bet.won");
        when(bank.deposit(lee, 20.0)).thenReturn(OK);
        doThrow(new IllegalStateException("chat down")).doNothing().when(lang).send(eq(lee), eq("bet.won"), any(Object[].class));
        try (var bukkit = server()) {
            plugin.retryPayments(false);
            assertEquals(Payments.State.CREDITED, new Payments(file(), FILES).entries().get(ref).state());
            plugin.retryPayments(false);
            plugin.retryPayments(false);
        }
        verify(bank, times(1)).deposit(lee, 20.0);
        verify(lang, times(2)).send(eq(lee), eq("bet.won"), any(Object[].class));
        assertTrue(new Payments(file(), FILES).entries().isEmpty());
    }

    @Test void ledgerThatCannotRecordThePayoutPausesInsteadOfPayingBlind() throws Exception {
        Player sam = player("Sam"), lee = player("Lee");
        int[] writes = {0};
        AtomicFilesInterface fullDisk = new AtomicFilesInterface() {
            @Override public void write(Path path, FileConfiguration yaml) throws IOException {
                if (++writes[0] > 3) throw new IOException("disk full");
                FILES.write(path, yaml);
            }
        };
        Payments failing = new Payments(file(), fullDisk);
        UUID ref = failing.prepare(lee.getUniqueId(), sam.getUniqueId(), "Hill", 12, "Bank");
        failing.held(ref);
        failing.settle(sam.getUniqueId(), "Hill", Map.of(lee.getUniqueId(), 20.0), "bet.won");
        set("payments", failing);
        try (var bukkit = server()) { plugin.retryPayments(false); }
        verify(bank, never()).deposit(any(), anyDouble());
        assertNull(plugin.payments, "payments pause until an admin checks the ledger");
        var again = new Payments(file(), FILES);
        assertEquals(Payments.State.DUE, again.entries().get(ref).state(), "after a restart the payout is still owed once");
        assertEquals(20.0, again.entries().get(ref).amount());
    }

    @Test void interruptedTransfersAndOtherEconomiesWaitForAnAdmin() throws Exception {
        Player sam = player("Sam"), lee = player("Lee");
        UUID interrupted = ledger.prepare(lee.getUniqueId(), sam.getUniqueId(), "Hill", 12, "Bank"); // withdraw outcome unknown
        UUID foreign = ledger.prepare(lee.getUniqueId(), sam.getUniqueId(), "Hill", 7, "OldBank");
        ledger.held(foreign);
        ledger.recover();
        when(bank.deposit(any(), anyDouble())).thenReturn(OK);
        try (var bukkit = server()) { plugin.retryPayments(true); }
        verify(bank, never()).deposit(any(), anyDouble());
        var rows = new Payments(file(), FILES).entries();
        assertEquals(Payments.State.REVIEW, rows.get(interrupted).state());
        assertEquals(Payments.State.DUE, rows.get(foreign).state());
    }

    // ---------- animal sales ----------

    private record Sale(Player seller, Player buyer, Horse horse, Claims claims, HerdBook herd, TradeOffers.Offer offer) {}

    private Sale sale(double price) throws Exception {
        Player seller = player("Ann"), buyer = player("Bob");
        Horse horse = mock(Horse.class);
        UUID animal = UUID.randomUUID();
        when(horse.getUniqueId()).thenReturn(animal);
        when(horse.isValid()).thenReturn(true);
        when(horse.getPersistentDataContainer()).thenReturn(mock(PersistentDataContainer.class));
        when(world.getName()).thenReturn("world");
        when(horse.getLocation()).thenReturn(new Location(world, 1, 64, 2));
        Claims claims = mock(Claims.class);
        UUID sellerId = seller.getUniqueId();
        when(claims.owner(horse)).thenReturn(sellerId);
        HerdBook herd = mock(HerdBook.class);
        set("claims", claims);
        set("herdBook", herd);
        var offer = new TradeOffers.Offer(seller.getUniqueId(), "Ann", buyer.getUniqueId(), animal, "Comet", price, Long.MAX_VALUE);
        plugin.offers.put(offer);
        return new Sale(seller, buyer, horse, claims, herd, offer);
    }

    private MockedStatic<Bukkit> server(Sale sale) {
        MockedStatic<Bukkit> bukkit = server();
        bukkit.when(() -> Bukkit.getEntity(sale.offer().animal())).thenReturn(sale.horse());
        return bukkit;
    }

    @Test void acceptingTwiceChargesTheBuyerAndPaysTheSellerOnce() throws Exception {
        Sale sale = sale(50);
        canPay(sale.buyer(), 50.0);
        when(bank.deposit(sale.seller(), 50.0)).thenReturn(OK);
        try (var bukkit = server(sale)) {
            plugin.accept(sale.buyer());
            plugin.accept(sale.buyer());
        }
        verify(bank, times(1)).withdraw(sale.buyer(), 50.0);
        verify(bank, times(1)).deposit(sale.seller(), 50.0);
        verify(sale.claims(), times(1)).claim(sale.horse(), sale.buyer());
        verify(sale.horse()).setOwner(sale.buyer());
        verify(lang).send(sale.buyer(), "trade.none");
        assertTrue(new Payments(file(), FILES).entries().isEmpty());
    }

    @Test void refusedWithdrawalKeepsAnimalWithSellerAndOfferOpen() throws Exception {
        Sale sale = sale(50);
        when(bank.has(sale.buyer(), 50.0)).thenReturn(true);
        when(bank.withdraw(sale.buyer(), 50.0)).thenReturn(REFUSED);
        try (var bukkit = server(sale)) { plugin.accept(sale.buyer()); }
        verify(bank, never()).deposit(any(), anyDouble());
        verify(sale.claims(), never()).claim(any(), any());
        verify(lang).send(sale.buyer(), "trade.payment-failed");
        assertEquals(sale.offer(), plugin.offers.peek(sale.buyer().getUniqueId(), 0).orElseThrow());
        assertTrue(new Payments(file(), FILES).entries().isEmpty());
    }

    @Test void sellerAccountRefusingMoneyRefundsBuyerAndKeepsAnimal() throws Exception {
        Sale sale = sale(50);
        canPay(sale.buyer(), 50.0);
        when(bank.deposit(sale.seller(), 50.0)).thenReturn(REFUSED);
        when(bank.deposit(sale.buyer(), 50.0)).thenReturn(OK);
        try (var bukkit = server(sale)) { plugin.accept(sale.buyer()); }
        verify(bank, times(1)).deposit(sale.buyer(), 50.0);
        verify(sale.claims(), never()).claim(any(), any());
        verify(sale.horse(), never()).setOwner(any());
        verify(lang).send(sale.buyer(), "trade.payment-failed");
        assertTrue(new Payments(file(), FILES).entries().isEmpty());
    }

    @Test void animalThatChangedOwnerOrBecamePetCostsNothing() throws Exception {
        Sale sale = sale(50);
        canPay(sale.buyer(), 50.0);
        when(sale.claims().owner(sale.horse())).thenReturn(UUID.randomUUID());
        try (var bukkit = server(sale)) { plugin.accept(sale.buyer()); }
        verify(lang).send(eq(sale.buyer()), eq("trade.gone"), any(Object[].class));
        verify(bank, never()).withdraw(any(), anyDouble());
        assertTrue(plugin.offers.peek(sale.buyer().getUniqueId(), 0).isEmpty(), "the stale offer is gone");
        assertTrue(new Payments(file(), FILES).entries().isEmpty());
    }

    @Test void buyerWithoutTradePermissionCannotAccept() throws Exception {
        Sale sale = sale(50);
        when(sale.buyer().hasPermission("vystormpaddock.trade")).thenReturn(false);
        try (var bukkit = server(sale)) { plugin.accept(sale.buyer()); }
        verify(lang).send(sale.buyer(), "denied");
        verify(bank, never()).withdraw(any(), anyDouble());
        assertTrue(plugin.offers.peek(sale.buyer().getUniqueId(), 0).isPresent());
    }

    // ---------- owners ----------

    private Horse ownedBy(UUID owner, Claims claims) {
        Horse horse = mock(Horse.class);
        UUID id = UUID.randomUUID();
        when(horse.getUniqueId()).thenReturn(id);
        when(horse.isValid()).thenReturn(true);
        when(horse.getType()).thenReturn(EntityType.HORSE);
        when(horse.getPersistentDataContainer()).thenReturn(mock(PersistentDataContainer.class));
        when(claims.owner(horse)).thenReturn(owner);
        return horse;
    }

    @Test void managedHorseNeedsOwnerOrBypass() throws Exception {
        Claims claims = mock(Claims.class);
        set("claims", claims);
        Player owner = player("Ann"), stranger = player("Eve"), staff = player("Mod");
        when(stranger.hasPermission("vystormpaddock.bypass")).thenReturn(false);
        Horse horse = ownedBy(owner.getUniqueId(), claims), wild = ownedBy(null, claims);
        try (var bukkit = server()) {
            bukkit.when(() -> Bukkit.getEntity(horse.getUniqueId())).thenReturn(horse);
            bukkit.when(() -> Bukkit.getEntity(wild.getUniqueId())).thenReturn(wild);
            assertSame(horse, plugin.ownedHorse(owner, horse.getUniqueId().toString()));
            assertNull(plugin.ownedHorse(stranger, horse.getUniqueId().toString()));
            assertSame(horse, plugin.ownedHorse(staff, horse.getUniqueId().toString()));
            assertNull(plugin.ownedHorse(staff, wild.getUniqueId().toString()), "an unclaimed animal has nobody to manage it");
            assertNull(plugin.ownedHorse(owner, "../not-an-id"));
        }
    }

    @Test void storingAnOfflineOwnersAnimalNeedsBypassAndTheOverride() throws Exception {
        Claims claims = mock(Claims.class);
        Stable stable = mock(Stable.class);
        set("claims", claims);
        set("stable", stable);
        set("herdBook", mock(HerdBook.class));
        UUID absent = UUID.randomUUID();
        List<Stable.Stored> owned = new ArrayList<>();
        for (int i = 0; i < 3; i++) owned.add(new Stable.Stored("s" + i, "Old" + i, "HORSE", 0, new byte[0], true));
        when(stable.list(absent)).thenAnswer(call -> new ArrayList<>(owned));
        Player staff = player("Mod");
        Horse horse = ownedBy(absent, claims);
        when(horse.getLocation()).thenReturn(new Location(world, 0, 64, 0));
        when(horse.getPassengers()).thenReturn(List.of());
        doReturn(horse).when(plugin).target(staff);
        try (var bukkit = server()) {
            assertFalse(plugin.store(staff, null));
            verify(lang).send(staff, "offline-capacity");
            when(staff.hasPermission("vystormpaddock.bypass")).thenReturn(false);
            assertFalse(PaddockPlugin.storeOverride(plugin, staff));
            verify(stable, never()).save(any(), any());
            when(staff.hasPermission("vystormpaddock.bypass")).thenReturn(true);
            // the save fails here so the test stops before the sound effect (no server registry in tests)
            doThrow(new IOException("disk full")).when(stable).save(any(), any());
            assertFalse(PaddockPlugin.storeOverride(plugin, staff));
        }
        verify(stable).save(eq(absent), argThat(list -> list.size() == 4)); // above the default 3 slots, in the owner's stable
        UUID staffId = staff.getUniqueId();
        verify(stable, never()).save(eq(staffId), any());
        verify(horse, never()).remove();
        verify(lang).send(staff, "failed");
    }

    @Test void fullStableRefusesWithoutRemovingTheAnimal() throws Exception {
        Claims claims = mock(Claims.class);
        Stable stable = mock(Stable.class);
        set("claims", claims);
        set("stable", stable);
        Player owner = player("Ann");
        List<Stable.Stored> owned = new ArrayList<>();
        for (int i = 0; i < 3; i++) owned.add(new Stable.Stored("s" + i, "Old" + i, "HORSE", 0, new byte[0], true));
        when(stable.list(owner.getUniqueId())).thenAnswer(call -> new ArrayList<>(owned));
        Horse horse = ownedBy(owner.getUniqueId(), claims);
        doReturn(horse).when(plugin).target(owner);
        doReturn(3).when(plugin).slots(owner);
        try (var bukkit = server()) { assertFalse(plugin.store(owner, null)); }
        verify(lang).send(owner, "stable-full", "max", "3");
        verify(stable, never()).save(any(), any());
        verify(horse, never()).eject();
        verify(horse, never()).remove();
    }
}
