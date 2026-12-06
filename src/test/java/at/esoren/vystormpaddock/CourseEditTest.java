package at.esoren.vystormpaddock;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import Vystorm.vystorm_core.lang.Lang;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class CourseEditTest {
    private final Races races = mock(Races.class);
    private final PaddockPlugin plugin = mock(PaddockPlugin.class);
    private final RaceTracker tracker = new RaceTracker(plugin, null, races);
    private final Player player = mock(Player.class);
    private final World world = mock(World.class);
    private final UUID rider = UUID.randomUUID();
    private final Races.Course course = new Races.Course("Oval", "world", 4);

    CourseEditTest() {
        when(player.hasPermission(anyString())).thenReturn(true);
        when(world.getName()).thenReturn("world");
        when(player.getLocation()).thenReturn(new Location(world, 10, 64, 12));
        when(plugin.lang()).thenReturn(mock(Lang.class));
        when(races.get("Oval")).thenReturn(course);
        course.points().add(new double[]{0, 64, 0});
        course.points().add(new double[]{2, 64, 2});
        Races.record(course, rider, "Sam", 100, 1);
    }

    @Test void destructiveEditsDeferUntilConfirmed() throws Exception {
        for (String action : List.of("reset", "delete", "point", "undo")) {
            tracker.course(player, new String[]{"course", action, "Oval"});
            assertEquals(2, course.points().size());
            assertEquals(1, course.times().size());
        }
        var callbacks = ArgumentCaptor.forClass(Runnable.class);
        verify(plugin, times(4)).confirm(eq(player), nullable(String.class), callbacks.capture());
        verify(races, never()).delete(anyString());
        callbacks.getAllValues().getFirst().run();
        assertTrue(course.times().isEmpty());
        callbacks.getAllValues().get(1).run();
        verify(races, never()).delete(anyString());
        verify(races).save();
    }

    @Test @SuppressWarnings("unchecked")
    void invalidEditsPreserveStartCircleAndTimes() throws Exception {
        var field = RaceTracker.class.getDeclaredField("ready");
        field.setAccessible(true);
        var ready = (Map<UUID, Races.Course>) field.get(tracker);
        ready.put(rider, course);
        for (String invalid : List.of("oops", "NaN", "Infinity")) tracker.course(player, new String[]{"course", "radius", "Oval", invalid});
        when(world.getName()).thenReturn("elsewhere");
        tracker.course(player, new String[]{"course", "point", "Oval"});
        assertSame(course, ready.get(rider));
        assertEquals(1, course.times().size());
        verify(races, never()).save();
        tracker.course(player, new String[]{"course", "radius", "Oval", "5"});
        assertFalse(ready.isEmpty());
        var callback = ArgumentCaptor.forClass(Runnable.class);
        verify(plugin).confirm(eq(player), nullable(String.class), callback.capture());
        callback.getValue().run();
        assertTrue(ready.isEmpty());
        verify(plugin).refundRace(rider);
    }

    @Test void chestPagesClampAfterRemovalAndPreserveDisplayOrder() {
        var entries = java.util.stream.IntStream.range(0, 93).boxed().toList();
        assertTrue(ChestPage.of(entries, 0).hasNext());
        assertEquals(List.of(90, 91, 92), ChestPage.of(entries, 2).entries());
        var shortened = ChestPage.of(entries.subList(0, 89), 2);
        assertEquals(1, shortened.number());
        assertFalse(shortened.hasNext());
        assertEquals(45, shortened.entries().getFirst());
    }
}
