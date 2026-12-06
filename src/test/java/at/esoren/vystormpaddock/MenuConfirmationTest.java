package at.esoren.vystormpaddock;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import Vystorm.vystorm_core.lang.Lang;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Horse;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class MenuConfirmationTest {
    private final PaddockPlugin plugin = spy(new PaddockPlugin(null));
    private final Player player = mock(Player.class);
    private final Lang lang = mock(Lang.class);
    private final UUID owner = UUID.randomUUID();

    MenuConfirmationTest() throws Exception {
        set("lang", lang);
        when(player.getUniqueId()).thenReturn(owner);
        when(player.hasPermission(anyString())).thenReturn(true);
        doNothing().when(plugin).confirm(eq(player), nullable(String.class), any());
    }

    private void set(String name, Object value) throws Exception {
        var field = PaddockPlugin.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(plugin, value);
    }

    @Test void releaseWaitsAndRejectsChangedTarget() throws Exception {
        var horse = mock(Horse.class);
        var other = mock(Horse.class);
        var claims = mock(Claims.class);
        var herd = mock(HerdBook.class);
        set("claims", claims);
        set("herdBook", herd);
        when(horse.getType()).thenReturn(EntityType.HORSE);
        when(horse.getUniqueId()).thenReturn(UUID.randomUUID());
        when(other.getUniqueId()).thenReturn(UUID.randomUUID());
        when(claims.owner(horse)).thenReturn(owner);
        when(claims.owner(other)).thenReturn(owner);
        doReturn(horse, other, horse, horse).when(plugin).target(player);
        plugin.release(player);
        var confirm = ArgumentCaptor.forClass(Runnable.class);
        verify(plugin).confirm(eq(player), nullable(String.class), confirm.capture());
        verify(claims, never()).release(any());
        confirm.getValue().run();
        verifyNoInteractions(herd);
        verify(claims, never()).release(any());
        plugin.release(player);
        verify(plugin, times(2)).confirm(eq(player), nullable(String.class), confirm.capture());
        confirm.getValue().run();
        verify(claims).release(horse);
        verify(herd).forget(owner, horse.getUniqueId());
    }

    @Test void herdRemovalWaitsForConfirmationAndUsesDisplayedAnimal() {
        var herd = spy(new HerdBook(plugin, null, null));
        var entry = new Herd.Entry(UUID.randomUUID(), "Comet", "HORSE", "world", 1, 2, 3, 0);
        when(lang.plain(player, "panel.remove-confirm", "name", "Comet")).thenReturn("Remove Comet?");
        doReturn(null).when(herd).act(player, entry.id().toString(), "remove");
        doNothing().when(herd).openChest(player);
        herd.confirmRemoval(player, entry);
        var confirm = ArgumentCaptor.forClass(Runnable.class);
        verify(plugin).confirm(eq(player), eq("Remove Comet?"), confirm.capture());
        verify(herd, never()).act(any(), anyString(), anyString());
        confirm.getValue().run();
        verify(herd).act(player, entry.id().toString(), "remove");
        verify(herd).openChest(player);
    }

    @Test void trainingChoicesDisplayProgressAndUseTheExerciseCommand() throws Exception {
        var horse = mock(Horse.class);
        when(horse.getPersistentDataContainer()).thenReturn(mock(org.bukkit.persistence.PersistentDataContainer.class));
        when(horse.getAttribute(any())).thenReturn(mock(org.bukkit.attribute.AttributeInstance.class));
        var claims = mock(Claims.class);
        set("claims", claims);
        doReturn(true).when(plugin).trainingWorld(any());
        when(player.getVehicle()).thenReturn(horse);
        when(horse.isAdult()).thenReturn(true);
        when(claims.owner(horse)).thenReturn(owner);
        when(player.getGameMode()).thenReturn(org.bukkit.GameMode.SURVIVAL);
        var compat = mock(Vystorm.vystorm_core.compat.CompatInterface.class);
        when(compat.server()).thenReturn(mock(Vystorm.vystorm_core.compat.ServerCompatInterface.class));
        doReturn(new YamlConfiguration()).when(plugin).getConfig();
        var training = spy(new AnimalTraining(plugin, compat));
        training.configure();
        doNothing().when(training).command(any(), anyString());
        List<List<ChoiceMenu.Choice>> screens = new ArrayList<>();
        try (var menu = mockStatic(ChoiceMenu.class)) {
            menu.when(() -> ChoiceMenu.open(eq(plugin), eq(player), nullable(String.class), anyList(), eq(0)))
                    .thenAnswer(call -> { screens.add(call.getArgument(3)); return null; });
            training.open(player);
            assertEquals(3, screens.getFirst().size());
            assertNull(screens.getFirst().getFirst().select());
            screens.getFirst().get(1).select().run();
            verify(training).command(player, "ride");
            screens.getFirst().get(2).select().run();
            verify(training).command(player, "jump");
        }
    }

    @Test void eligibleRiderThenSideThenStakeRequiresConfirmationBeforeBetting() throws Exception {
        RaceBets books = new RaceBets();
        set("bets", books);
        UUID id = UUID.randomUUID();
        books.open(id, "Rider", "Oval");
        books.open(owner, "Self", "Oval");
        var locked = books.open(UUID.randomUUID(), "Locked", "Oval");
        locked.locked = true;
        Player rider = mock(Player.class);
        when(rider.getUniqueId()).thenReturn(id);
        when(rider.getName()).thenReturn("Rider");
        when(player.canSee(rider)).thenReturn(true);
        doReturn(true).when(plugin).canBet(player);
        doReturn(new YamlConfiguration()).when(plugin).getConfig();
        doNothing().when(plugin).bet(any(), anyString(), anyString(), anyString());
        List<List<ChoiceMenu.Choice>> screens = new ArrayList<>();
        try (var server = mockStatic(Bukkit.class); var menu = mockStatic(ChoiceMenu.class)) {
            server.when(() -> Bukkit.getPlayer(id)).thenReturn(rider);
            server.when(() -> Bukkit.getPlayerExact("Rider")).thenReturn(rider);
            menu.when(() -> ChoiceMenu.open(eq(plugin), eq(player), nullable(String.class), anyList(), eq(0)))
                    .thenAnswer(call -> { screens.add(call.getArgument(3)); return null; });
            assertEquals(List.of("Rider"), plugin.eligibleRiders(player, ""));
            plugin.openBets(player);
            screens.getLast().getFirst().select().run();
            screens.getLast().getFirst().select().run();
            screens.getLast().getFirst().select().run();
            verify(plugin, never()).bet(any(), anyString(), anyString(), anyString());
            var confirm = ArgumentCaptor.forClass(Runnable.class);
            verify(plugin).confirm(eq(player), nullable(String.class), confirm.capture());
            confirm.getValue().run();
            verify(plugin).bet(player, "Rider", "beat", "10");
            books.remove(id);
            books.open(id, "Rider", "Derby");
            confirm.getValue().run();
            verify(plugin, times(1)).bet(any(), anyString(), anyString(), anyString());
        }
    }
}
