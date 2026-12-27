package at.esoren.vystormpaddock;

import static at.esoren.vystormpaddock.PaddockFlags.Key.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.entity.*;
import org.junit.jupiter.api.Test;

class PaddockFlagsTest {
    private final PaddockPlugin plugin = mock(PaddockPlugin.class, CALLS_REAL_METHODS);
    private final PaddockFlags flags = mock(PaddockFlags.class);
    private final Player player = mock(Player.class);
    private final Location at = new Location(null, 1, 65, 2);

    PaddockFlagsTest() {
        doReturn(flags).when(plugin).flags();
        when(player.getLocation()).thenReturn(at);
    }

    @Test void missingCapabilityAllowsEveryCheckWithoutCore() {
        var fallback = PaddockFlags.create(false, null, null, null);
        for (var key : PaddockFlags.Key.values()) {
            assertTrue(fallback.allowed(key, at));
            assertTrue(fallback.allowed(key, player, at));
            assertTrue(fallback.allowedOrTell(key, player, at));
        }
    }

    @Test void everyRegisteredKeyHasExactlyOneLabelAndDescriptionPerLanguage() throws Exception {
        var expected = new HashSet<String>();
        for (var key : PaddockFlags.Key.values()) {
            expected.add(key.id());
            expected.add(key.id() + "-desc");
        }
        for (var locale : List.of("de", "en", "fr", "es", "it", "pt_br", "ru", "zh_cn", "nl", "pl", "id", "ja", "ko", "tr", "vi", "el")) {
            try (var reader = new InputStreamReader(getClass().getResourceAsStream("/lang/" + locale + ".yml"), StandardCharsets.UTF_8)) {
                var section = YamlConfiguration.loadConfiguration(reader).getConfigurationSection("area-flag");
                assertNotNull(section);
                assertEquals(expected, section.getKeys(false), locale);
                for (String key : expected) assertFalse(section.getString(key).isBlank(), key);
            }
        }
    }

    @Test void deniedStableAndCallActionsStopBeforeTouchingAnimalsOrInventory() {
        var horse = mock(AbstractHorse.class);
        plugin.store(player);
        plugin.summonId(player, "stable-entry");
        plugin.call(player);
        plugin.callAnimal(player, horse);
        verify(flags).allowedOrTell(STABLE_STORE, player, at);
        verify(flags).allowedOrTell(STABLE_SUMMON, player, at);
        verify(flags, times(2)).allowedOrTell(CALL_ANIMAL, player, at);
        verify(player, never()).closeInventory();
        verifyNoInteractions(horse);
    }

    @Test void deniedBetDoesNotReachEconomy() {
        doReturn(new YamlConfiguration()).when(plugin).getConfig();
        plugin.bet(player, "Rider", "beat", "25");
        verify(flags).allowedOrTell(RACE_BETTING, player, at);
        verify(player, never()).getUniqueId();
    }

    @Test void deniedTrainingDoesNotStartAnExercise() {
        doReturn(new YamlConfiguration()).when(plugin).getConfig();
        var training = new AnimalTraining(plugin, null);
        training.configure();
        training.command(player, "ride");
        verify(flags).allowedOrTell(HORSE_TRAINING, player, at);
        verify(player, never()).getVehicle();
    }

    @Test void deniedProtectionLeavesDamageAndMountEventsAlone() throws Exception {
        var claims = mock(Claims.class);
        set("claims", claims);
        set("protectEnvironment", true);
        var horse = mock(AbstractHorse.class);
        when(horse.getLocation()).thenReturn(at);
        when(claims.claimed(horse)).thenReturn(true);
        var damage = mock(EntityDamageEvent.class);
        when(damage.getEntity()).thenReturn(horse);
        when(damage.getCause()).thenReturn(EntityDamageEvent.DamageCause.FALL);
        plugin.onEnvironment(damage);
        verify(flags).allowed(ENVIRONMENT_PROTECTION, at);
        verify(damage, never()).setCancelled(true);

        var mount = mock(EntityMountEvent.class);
        when(mount.getMount()).thenReturn(horse);
        when(mount.getEntity()).thenReturn(player);
        plugin.onMount(mount);
        verify(flags).allowed(ANIMAL_PROTECTION, player, at);
        verify(mount, never()).setCancelled(true);
    }

    @Test void deniedAutomaticClaimsLeaveTamedAnimalAndFoalUnclaimed() throws Exception {
        var claims = mock(Claims.class);
        set("claims", claims);
        set("autoClaim", true);
        set("claimFoals", true);
        set("switches", Feature.Switches.without(Feature.BREEDING));
        var horse = mock(AbstractHorse.class);
        when(horse.getType()).thenReturn(EntityType.MULE);
        when(horse.getLocation()).thenReturn(at);
        when(player.hasPermission("vystormpaddock.use")).thenReturn(true);
        var tame = mock(EntityTameEvent.class);
        when(tame.getEntity()).thenReturn(horse);
        when(tame.getOwner()).thenReturn(player);
        plugin.onTame(tame);
        verify(flags).allowed(AUTO_CLAIM, player, at);

        var foal = mock(EntityBreedEvent.class);
        var sire = mock(AbstractHorse.class);
        var dam = mock(AbstractHorse.class);
        var owner = UUID.randomUUID();
        when(player.getUniqueId()).thenReturn(owner);
        when(claims.owner(sire)).thenReturn(owner);
        when(claims.owner(dam)).thenReturn(owner);
        when(foal.getEntity()).thenReturn(horse);
        when(foal.getFather()).thenReturn(sire);
        when(foal.getMother()).thenReturn(dam);
        when(foal.getBreeder()).thenReturn(player);
        plugin.onBreed(foal);
        verify(flags).allowed(CLAIM_FOALS, at);
        verify(claims, never()).claim(any(), any());
    }

    @Test void deniedStartCircleDoesNotOpenRaceOrBettingBook() throws Exception {
        var races = mock(Races.class);
        var course = new Races.Course("Oval", "world", 4);
        course.points().add(new double[]{1, 65, 2});
        course.points().add(new double[]{20, 65, 2});
        when(races.courses()).thenReturn(List.of(course));
        var world = mock(World.class);
        when(world.getName()).thenReturn("world");
        at.setWorld(world);
        when(player.getVehicle()).thenReturn(mock(AbstractHorse.class));
        when(player.hasPermission("vystormpaddock.race")).thenReturn(true);
        when(player.getUniqueId()).thenReturn(java.util.UUID.randomUUID()); // per-rider state is a concurrent map (Folia)
        var tracker = new RaceTracker(plugin, null, races);
        try (var server = mockStatic(Bukkit.class)) {
            server.when(Bukkit::getOnlinePlayers).thenReturn(List.of(player));
            var tick = RaceTracker.class.getDeclaredMethod("tick");
            tick.setAccessible(true);
            tick.invoke(tracker);
            verify(flags, never()).allowed(HORSE_RACES, player, at); // passing through no longer enrolls the rider
            verify(plugin, never()).betsOpened(any(), any());
        }
    }

    private void set(String name, Object value) throws Exception {
        var field = PaddockPlugin.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(plugin, value);
    }
}
