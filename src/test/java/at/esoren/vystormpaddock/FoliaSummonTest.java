package at.esoren.vystormpaddock;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import Vystorm.vystorm_core.API;
import Vystorm.vystorm_core.lang.Lang;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Horse;
import org.bukkit.entity.Player;
import org.bukkit.inventory.AbstractHorseInventory;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Folia: a stabled animal is restored detached and still stands where it was stabled. When that is another region,
 * its state may not be read on the summoner's thread before it is spawned next to him (the saddle check used to
 * fail with "Accessing entity state off owning region's thread", and so did Core's spawnAt). The summon reads it after the
 * spawn instead and spawns it through the server's own spawnAt.
 */
class FoliaSummonTest {
    @TempDir Path folder;

    @Test
    void givenAnAnimalStabledInAnotherRegion_whenSummoned_thenItsStateIsOnlyReadAfterTheSpawn() throws Exception {
        Stable stable = new Stable(folder, Vystorm.vystorm_core._coreMethods.dataStorage.AtomicFilesInterface.DEFAULT);
        UUID owner = UUID.randomUUID();
        stable.save(owner, List.of(new Stable.Stored("id-1", "Silver", "HORSE", 1, new byte[]{1})));
        PaddockPlugin plugin = mock(PaddockPlugin.class, CALLS_REAL_METHODS);
        Lang lang = mock(Lang.class);
        API core = mock(API.class, RETURNS_DEEP_STUBS);
        set(plugin, "lang", lang);
        set(plugin, "stable", stable);
        set(plugin, "core", core);
        set(plugin, "herdBook", mock(HerdBook.class));
        set(plugin, "disabledWorlds", java.util.Set.of());
        set(plugin, "lastSummon", new java.util.HashMap<>());
        set(plugin, "mountOnSummon", true);

        Player player = mock(Player.class);
        when(player.hasPermission("vystormpaddock.use")).thenReturn(true);
        when(player.getUniqueId()).thenReturn(owner);
        World world = mock(World.class);
        when(world.getName()).thenReturn("world");
        when(player.getWorld()).thenReturn(world);
        Location here = new Location(world, 2010.5, 120, 2010.5);
        when(player.getLocation()).thenReturn(here);

        // the horse is owned by another region until it is spawned here; reading it before throws like Folia does
        AtomicBoolean spawned = new AtomicBoolean();
        Horse horse = mock(Horse.class);
        AbstractHorseInventory inventory = mock(AbstractHorseInventory.class);
        when(inventory.getSaddle()).thenReturn(mock(ItemStack.class));
        when(horse.getInventory()).thenAnswer(call -> {
            if (!spawned.get()) throw new IllegalStateException("Accessing entity state off owning region's thread");
            return inventory;
        });
        when(horse.getWidth()).thenAnswer(call -> { if (!spawned.get()) throw new IllegalStateException("off thread"); return 1.4; });
        when(horse.getHeight()).thenAnswer(call -> { if (!spawned.get()) throw new IllegalStateException("off thread"); return 1.6; });
        when(core.compat().storage().deserializeEntity(any(), eq(world))).thenReturn(horse);
        when(core.tasks().owns(any(Entity.class))).thenAnswer(call -> spawned.get());
        when(horse.isInWorld()).thenAnswer(call -> { if (!spawned.get()) throw new IllegalStateException("off thread"); return true; });
        // Core 0.88.0's spawnAt asks isInWorld() first; the server's own spawnAt moves the animal here without reading it
        when(core.compat().storage().spawnAt(eq(horse), any(Location.class))).thenAnswer(call -> { horse.isInWorld(); spawned.set(true); return true; });
        when(horse.spawnAt(any(Location.class))).thenAnswer(call -> { spawned.set(true); return true; });
        when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(true);

        try (var placement = mockStatic(PaddockPlugin.class, CALLS_REAL_METHODS)) {
            placement.when(() -> PaddockPlugin.landing(eq(here), anyDouble(), anyDouble(), anyBoolean(), eq(horse))).thenReturn(here);
            plugin.summonId(player, "id-1");
        } catch (ExceptionInInitializerError | NoClassDefFoundError noServer) {
            // the summon sound needs a running server's registries: it is played right after the spawn
        }

        assertTrue(spawned.get(), "the animal is spawned next to the summoner");
        verify(horse).spawnAt(here);
        verify(lang, never()).send(player, "failed");
        verify(lang, never()).send(player, "no-landing");
        assertTrue(stable.list(owner).isEmpty(), "and left the stable");
    }

    private static void set(PaddockPlugin plugin, String name, Object value) throws Exception {
        var field = PaddockPlugin.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(plugin, value);
    }
}
