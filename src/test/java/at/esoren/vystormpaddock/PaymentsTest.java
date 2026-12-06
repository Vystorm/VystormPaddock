package at.esoren.vystormpaddock;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import Vystorm.vystorm_core._coreMethods.dataStorage.AtomicFilesInterface;

class PaymentsTest {
    @Test void restartRefundsHeldStakesAndRetainsUncertainTransfers(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("payments.yml");
        Payments ledger = new Payments(file, AtomicFilesInterface.DEFAULT);
        UUID rider = UUID.randomUUID(), player = UUID.randomUUID();
        UUID confirmed = ledger.prepare(player, rider, "Meadow", 12, "Vault");
        UUID interrupted = ledger.prepare(player, rider, "Meadow", 5, "Vault");
        ledger.held(confirmed);
        Payments again = new Payments(file, AtomicFilesInterface.DEFAULT);
        again.recover();
        assertEquals(Payments.State.DUE, again.entries().get(confirmed).state());
        assertEquals(12, again.entries().get(confirmed).amount());
        assertEquals(Payments.State.REVIEW, again.entries().get(interrupted).state());
        again.state(confirmed, Payments.State.REVIEW);
        Payments third = new Payments(file, AtomicFilesInterface.DEFAULT);
        third.recover();
        assertEquals(Payments.State.REVIEW, third.entries().get(confirmed).state());
    }
    @Test void settlementsAreCourseAndRiderScopedWithDurableAmounts(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("payments.yml");
        Payments ledger = new Payments(file, AtomicFilesInterface.DEFAULT);
        UUID rider = UUID.randomUUID(), player = UUID.randomUUID();
        UUID winner = ledger.prepare(player, rider, "Hill", 20, "Vault");
        UUID loser = ledger.prepare(UUID.randomUUID(), rider, "Hill", 5, "Vault");
        UUID other = ledger.prepare(player, UUID.randomUUID(), "Hill", 4, "Vault");
        for (UUID id : java.util.List.of(winner, loser, other)) ledger.held(id);
        ledger.settle(rider, "Hill", java.util.Map.of(player, 24d), "bet.won");
        var again = new Payments(file, AtomicFilesInterface.DEFAULT);
        assertEquals(24, again.entries().get(winner).amount());
        assertEquals("bet.won", again.entries().get(winner).receipt());
        assertEquals(0, again.entries().get(loser).amount());
        assertEquals("bet.lost", again.entries().get(loser).receipt());
        assertEquals(Payments.State.HELD, again.entries().get(other).state());
        again.remove(winner);
        assertFalse(new Payments(file, AtomicFilesInterface.DEFAULT).entries().containsKey(winner));
    }
}
