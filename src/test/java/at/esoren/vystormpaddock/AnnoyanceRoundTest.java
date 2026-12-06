package at.esoren.vystormpaddock;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import Vystorm.vystorm_core._coreMethods.dataStorage.AtomicFilesInterface;
import Vystorm.vystorm_core.lang.Lang;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AnnoyanceRoundTest {
    @TempDir Path folder;
    private static final AtomicFilesInterface FILES = AtomicFilesInterface.DEFAULT;

    private static void services(PaddockPlugin plugin, Map<String, ?> values) throws ReflectiveOperationException {
        for (var item : values.entrySet()) {
            var field = PaddockPlugin.class.getDeclaredField(item.getKey());
            field.setAccessible(true);
            field.set(plugin, item.getValue());
        }
    }

    @Test void corruptCheckpointAndRiderKeepPreviousLayoutAndBlockWrites() throws Exception {
        Path file = folder.resolve("races.yml");
        Races races = new Races(file, FILES);
        var course = races.create("Hill", "world", 4);
        course.points().add(new double[]{1, 64, 5});
        course.display("山道");
        races.save();
        String valid = Files.readString(file);
        races.load();
        assertSame(course, races.get("Hill"));
        assertEquals("山道", newCourse(file, "Hill").display());
        for (String invalid : List.of(valid.replace("1.0 64.0 5.0", "NaN 64 5"), valid + "    times:\n      nobody:\n        millis: 50\n", "courses: [")) {
            Files.writeString(file, invalid);
            assertThrows(IOException.class, races::load);
            assertSame(course, races.get("Hill"));
            assertThrows(IOException.class, races::save);
            assertEquals(invalid, Files.readString(file));
        }
        Files.writeString(file, valid);
        races.load();
        assertFalse(races.broken());
    }

    private static Races.Course newCourse(Path file, String id) throws Exception {
        var races = new Races(file, FILES);
        races.load();
        return races.get(id);
    }

    @Test void archivedLeaderboardIncludesEditorLayoutAndOriginalTime() throws Exception {
        Races races = new Races(folder.resolve("races.yml"), FILES);
        var course = races.create("Hill", "world", 3);
        UUID editor = UUID.randomUUID(), rider = UUID.randomUUID();
        course.points().add(new double[]{1, 64, 5});
        Races.record(course, rider, "Sam", 1234, 99);
        races.archive(course, editor, "remove " + rider);
        try (var files = Files.list(folder.resolve("race-archive"))) {
            var yaml = YamlConfiguration.loadConfiguration(files.findFirst().orElseThrow().toFile());
            assertEquals(editor.toString(), yaml.getString("editor"));
            assertEquals(3, yaml.getDouble("radius"));
            assertEquals(1234, yaml.getLong("times." + rider + ".millis"));
            assertEquals(List.of("1.0 64.0 5.0"), yaml.getStringList("points"));
        }
    }

    @Test void damageFromMobsAndTheirArrowsUsesEnvironmentFlag() throws Exception {
        var plugin = mock(PaddockPlugin.class, CALLS_REAL_METHODS);
        var claims = mock(Claims.class);
        var flags = mock(PaddockFlags.class);
        doReturn(flags).when(plugin).flags();
        var horse = mock(Horse.class);
        when(claims.claimed(horse)).thenReturn(true);
        var enabled = PaddockPlugin.class.getDeclaredField("protectEnvironment");
        enabled.setAccessible(true);
        enabled.set(plugin, true);
        var field = PaddockPlugin.class.getDeclaredField("claims");
        field.setAccessible(true);
        field.set(plugin, claims);
        when(flags.allowed(eq(PaddockFlags.Key.ENVIRONMENT_PROTECTION), any())).thenReturn(true);
        Mob skeleton = mock(Skeleton.class);
        var arrow = mock(Arrow.class);
        when(arrow.getShooter()).thenReturn(skeleton);
        for (Entity source : List.of(skeleton, arrow, mock(Player.class))) {
            var hit = mock(EntityDamageByEntityEvent.class);
            when(hit.getEntity()).thenReturn(horse);
            when(hit.getDamager()).thenReturn(source);
            plugin.onEnvironment(hit);
            verify(hit, times(source instanceof Player ? 0 : 1)).setCancelled(true);
        }
    }

    @Test void mountLandingChecksFloorAndMountedHeadroomAcrossWholeFootprint() {
        World world = mock(World.class);
        when(world.getMinHeight()).thenReturn(-64);
        when(world.getMaxHeight()).thenReturn(320);
        when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(true);
        var border = mock(WorldBorder.class);
        when(world.getWorldBorder()).thenReturn(border);
        when(border.isInside(any())).thenReturn(true);
        Block floor = mock(Block.class), air = mock(Block.class);
        when(floor.getType()).thenReturn(Material.STONE);
        when(air.isEmpty()).thenReturn(true);
        var solidData = mock(org.bukkit.block.data.BlockData.class);
        when(floor.getBlockData()).thenReturn(solidData);
        when(air.getBlockData()).thenReturn(mock(org.bukkit.block.data.BlockData.class));
        when(solidData.isFaceSturdy(org.bukkit.block.BlockFace.UP, org.bukkit.block.BlockSupport.FULL)).thenReturn(true);
        var horse = mock(Horse.class);
        when(horse.getWidth()).thenReturn(1.4);
        when(horse.getHeight()).thenReturn(1.6);
        Location here = new Location(world, 0, 64, 0);
        when(world.getBlockAt(anyInt(), anyInt(), anyInt())).thenReturn(air);
        assertNull(PaddockPlugin.landing(here, horse, false));
        when(world.getBlockAt(anyInt(), eq(63), anyInt())).thenReturn(floor);
        assertNotNull(PaddockPlugin.landing(here, horse, true));
        when(world.getBlockAt(anyInt(), eq(66), anyInt())).thenReturn(floor);
        assertNotNull(PaddockPlugin.landing(here, horse, false));
        assertNull(PaddockPlugin.landing(here, horse, true));
    }

    @Test void stableSelectionDistinguishesAmbiguityAndLocalizedSpecies() {
        var a = new Stable.Stored("a", "Moon", "HORSE", 0, new byte[]{1});
        var b = new Stable.Stored("b", "Moonbeam", "HORSE", 0, new byte[]{2});
        var all = List.of(a, b);
        assertNull(Stable.find(all, "Moo"));
        assertSame(a, Stable.find(all, "Moon"));
        assertNull(Stable.find(List.of(a, a), "Moon"));
        assertEquals(2, StablePage.of(all, "cheval", 0, StablePage.Sort.NAME, 45, type -> "Cheval").matches());
        assertSame(b, Stable.byId(all, "b"));
    }

    @Test void corruptStableReferenceSurvivesHealthySaves() throws Exception {
        UUID owner = UUID.randomUUID();
        var stable = new Stable(folder, FILES);
        Files.writeString(folder.resolve(owner + ".yml"), "animals:\n  a: broken\n  b:\n    name: Comet\n    data: bad!\n");
        assertEquals(List.of("a", "Comet (b)"), stable.unavailable(owner));
        stable.save(owner, List.of());
        assertEquals(List.of("a", "Comet (b)"), stable.unavailable(owner));
    }

    @Test void oneSidedOddsAlwaysReturnTheStake() {
        UUID rider = UUID.randomUUID(), player = UUID.randomUUID();
        RaceBets bets = new RaceBets();
        var book = bets.open(rider, "Sam", "Hill");
        bets.place(rider, new RaceBets.Bet(player, "Lee", RaceBets.Side.MISS, 10));
        assertTrue(book.oneSided());
        assertEquals(1, book.odds(RaceBets.Side.MISS, 0.15));
        for (var winner : RaceBets.Side.values()) assertEquals(Map.of(player, 10d), RaceBets.payouts(book.bets, winner, 0.15));
    }

    @Test void revokedLegacyGrantStaysRevokedUntilAnimalExplicitlyRegranted() throws Exception {
        var plugin = mock(Plugin.class);
        when(plugin.getName()).thenReturn("VystormPaddock");
        when(plugin.namespace()).thenReturn("vystormpaddock");
        when(plugin.getDataFolder()).thenReturn(folder.toFile());
        var horse = mock(Horse.class);
        var data = mock(PersistentDataContainer.class);
        when(horse.getPersistentDataContainer()).thenReturn(data);
        UUID owner = UUID.randomUUID(), friend = UUID.randomUUID();
        var values = new HashMap<String, String>();
        values.put("owner", owner.toString());
        values.put("trusted", friend.toString());
        when(data.get(any(), eq(PersistentDataType.STRING))).thenAnswer(i -> values.get(((NamespacedKey)i.getArgument(0)).getKey()));
        doAnswer(i -> values.put(((NamespacedKey)i.getArgument(0)).getKey(), i.getArgument(2))).when(data).set(any(), eq(PersistentDataType.STRING), anyString());
        var claims = new Claims(plugin);
        claims.loadRevocations(plugin);
        assertTrue(claims.trusted(horse).contains(friend));
        assertFalse(claims.ridingOnly(horse, friend));
        claims.revokeAll(owner, friend);
        var restarted = new Claims(plugin);
        restarted.loadRevocations(plugin);
        assertTrue(restarted.trusted(horse).isEmpty());
        restarted.setRidingGrant(horse, friend, true);
        assertEquals(Set.of(friend), restarted.trusted(horse));
        assertTrue(restarted.ridingOnly(horse, friend));
    }
    @Test void wizardOnlyOffersBettingAlongsideEnabledRacesAndAnEconomy() throws Exception {
        for (String file : List.of("setup.yml", "setup-races-only.yml")) {
            try (var stream = getClass().getResourceAsStream("/" + file)) {
                assertNotNull(stream);
                var questions = com.google.gson.JsonParser.parseString(new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8))
                        .getAsJsonObject().getAsJsonArray("questions");
                boolean hasBettingOption = false;
                for (var item : questions) {
                    var q = item.getAsJsonObject();
                    assertNotEquals("betting", q.get("id").getAsString());
                    if (q.get("id").getAsString().equals("slots")) assertEquals(Integer.MAX_VALUE, q.get("max").getAsInt());
                    if (!q.get("id").getAsString().equals("races")) continue;
                    for (var option : q.getAsJsonArray("options")) {
                        var settings = option.getAsJsonObject().getAsJsonObject("set");
                        if (settings.has("config.yml:betting.enabled") && settings.get("config.yml:betting.enabled").getAsBoolean()) {
                            assertTrue(settings.get("config.yml:races.enabled").getAsBoolean());
                            hasBettingOption = true;
                        }
                    }
                }
                assertEquals(file.equals("setup.yml"), hasBettingOption);
            }
        }
    }
    @Test void selectingASharedStartRefundsPreviousBookAndStopDisarms() {
        var plugin = mock(PaddockPlugin.class);
        var races = mock(Races.class);
        var lang = mock(Lang.class);
        when(plugin.lang()).thenReturn(lang);
        var flags = mock(PaddockFlags.class);
        when(plugin.flags()).thenReturn(flags);
        var player = mock(Player.class);
        UUID id = UUID.randomUUID();
        when(player.getUniqueId()).thenReturn(id);
        when(player.hasPermission("vystormpaddock.race")).thenReturn(true);
        var world = mock(World.class);
        when(world.getName()).thenReturn("world");
        var at = new Location(world, 0, 64, 0);
        when(player.getLocation()).thenReturn(at);
        when(player.getVehicle()).thenReturn(mock(Horse.class));
        var track = new RaceTracker(plugin, null, races);
        Races.Course first = new Races.Course("West", "world", 3);
        Races.Course second = new Races.Course("East", "world", 3);
        for (var course : List.of(first, second)) {
            course.points().add(new double[]{0, 64, 0});
            course.points().add(new double[]{10, 64, 10});
            when(races.get(course.name())).thenReturn(course);
        }
        track.race(player, new String[]{"race", "join West"});
        verify(plugin, never()).betsOpened(any(), any());
        when(flags.allowedOrTell(PaddockFlags.Key.HORSE_RACES, player, at)).thenReturn(true);
        track.race(player, new String[]{"race", "join West"});
        track.race(player, new String[]{"race", "join West"});
        track.race(player, new String[]{"race", "join East"});
        track.race(player, new String[]{"race", "stop"});
        var order = inOrder(plugin);
        order.verify(plugin).betsOpened(player, first);
        order.verify(plugin).refundRace(id);
        order.verify(plugin).betsOpened(player, second);
        order.verify(plugin).betsCancelled(id);
    }
    @Test void confirmedProviderFailureRetriesOnceAndOnlyThenSendsReceipt() throws Exception {
        Path file = folder.resolve("payments.yml");
        UUID bettor = UUID.randomUUID(), rider = UUID.randomUUID();
        var ledger = new Payments(file, FILES);
        UUID id = ledger.prepare(bettor, rider, "Meadow", 12, "Bank");
        ledger.held(id);
        ledger.recover();
        var core = mock(Vystorm.vystorm_core.API.class, RETURNS_DEEP_STUBS);
        var bank = core.vault();
        when(bank.isEconomyAvailable()).thenReturn(true);
        when(bank.economySnapshot()).thenReturn(bank);
        when(bank.economyName()).thenReturn("Bank");
        var plugin = new PaddockPlugin(null);
        var lang = mock(Lang.class);
        services(plugin, Map.of("payments", (Object)ledger, "core", core, "lang", lang));
        var online = mock(Player.class);
        var account = mock(OfflinePlayer.class);
        var failed = new Vystorm.vystorm_core._integrations.vault.VaultInterface.Transaction(false, 0, 0, "offline");
        var success = new Vystorm.vystorm_core._integrations.vault.VaultInterface.Transaction(true, 12, 12, "");
        when(bank.deposit(account, 12)).thenReturn(failed, success);
        try (var bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(() -> Bukkit.getOfflinePlayer(bettor)).thenReturn(account);
            bukkit.when(() -> Bukkit.getOfflinePlayer(rider)).thenReturn(mock(OfflinePlayer.class));
            bukkit.when(() -> Bukkit.getPlayer(bettor)).thenReturn(online);
            plugin.retryPayments(false);
            verifyNoInteractions(lang);
            assertEquals(Payments.State.DUE, new Payments(file, FILES).entries().get(id).state());
            plugin.retryPayments(false);
            verify(lang).send(eq(online), eq("bet.returned"), any(Object[].class));
            plugin.retryPayments(false);
            verify(bank, times(2)).deposit(account, 12);
            assertTrue(new Payments(file, FILES).entries().isEmpty());
        }
    }
    @Test void tradeRetainsPoorBuyersOfferAndJournalsFailedRefund() throws Exception {
        Path file = folder.resolve("payments.yml");
        var plugin = spy(new PaddockPlugin(null));
        doReturn(new YamlConfiguration()).when(plugin).getConfig();
        doReturn(java.util.logging.Logger.getAnonymousLogger()).when(plugin).getLogger();
        var core = mock(Vystorm.vystorm_core.API.class, RETURNS_DEEP_STUBS);
        var bank = core.vault();
        when(bank.isEconomyAvailable()).thenReturn(true);
        when(bank.economySnapshot()).thenReturn(bank);
        when(bank.economyName()).thenReturn("Bank");
        var claims = mock(Claims.class);
        var lang = mock(Lang.class);
        var ledger = new Payments(file, FILES);
        services(plugin, Map.of("payments", (Object)ledger, "core", core, "claims", claims, "lang", lang));
        var offersField = PaddockPlugin.class.getDeclaredField("offers");
        offersField.setAccessible(true);
        TradeOffers offers = (TradeOffers) offersField.get(plugin);
        Player buyer = mock(Player.class);
        UUID buyerId = UUID.randomUUID(), sellerId = UUID.randomUUID(), animalId = UUID.randomUUID();
        when(buyer.getUniqueId()).thenReturn(buyerId);
        when(buyer.hasPermission(anyString())).thenReturn(true);
        var horse = mock(Horse.class);
        when(horse.isValid()).thenReturn(true);
        var data = mock(PersistentDataContainer.class);
        when(horse.getPersistentDataContainer()).thenReturn(data);
        when(claims.owner(horse)).thenReturn(sellerId);
        var offer = new TradeOffers.Offer(sellerId, "Lee", buyerId, animalId, "Comet", 12, Long.MAX_VALUE);
        var seller = mock(OfflinePlayer.class);
        try (var bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(() -> Bukkit.getEntity(animalId)).thenReturn(horse);
            bukkit.when(() -> Bukkit.getOfflinePlayer(sellerId)).thenReturn(seller);
            offers.put(offer);
            when(data.has(Claims.PET_ID, PersistentDataType.STRING)).thenReturn(true);
            plugin.accept(buyer);
            verify(lang).send(buyer, "pet-managed");
            verify(bank, never()).withdraw(any(), anyDouble());
            when(data.has(Claims.PET_ID, PersistentDataType.STRING)).thenReturn(false);
            offers.put(offer);
            plugin.accept(buyer);
            assertEquals(offer, offers.peek(buyerId, 0).orElseThrow());
            when(bank.has(buyer, 12)).thenReturn(true);
            var paid = new Vystorm.vystorm_core._integrations.vault.VaultInterface.Transaction(true, 12, 0, "");
            var refused = new Vystorm.vystorm_core._integrations.vault.VaultInterface.Transaction(false, 0, 0, "offline");
            when(bank.withdraw(buyer, 12)).thenReturn(paid);
            when(bank.deposit(seller, 12)).thenReturn(refused);
            when(bank.deposit(buyer, 12)).thenReturn(refused);
            plugin.accept(buyer);
            var rows = new Payments(file, FILES).entries();
            assertEquals(1, rows.size());
            var ref = rows.keySet().iterator().next();
            assertEquals(Payments.State.DUE, rows.get(ref).state());
            assertEquals("trade-refunded", rows.get(ref).receipt());
            verify(lang).send(buyer, "payment-pending", "id", ref.toString());
            assertTrue(offers.peek(buyerId, 0).isEmpty());
            verify(horse, never()).setOwner(any());
        }
    }

    @Test void archiveExistsBeforeDisplacementAndTracksOriginalCoordinates() throws Exception {
        var herd = new Herd(folder, FILES);
        herd.max(1);
        UUID player = UUID.randomUUID(), lost = UUID.randomUUID();
        herd.put(player, new Herd.Entry(lost, "Comet", "HORSE", "old", 2, 95, 4, 1));
        var archived = folder.resolve("archive").resolve(player.toString()).resolve(lost + ".yml");
        List<Herd.Entry> warnings = new ArrayList<>();
        herd.putAndArchive(player, new Herd.Entry(UUID.randomUUID(), "New", "HORSE", "world", 0, 64, 0, 2), e -> {
            warnings.add(e);
            assertTrue(Files.exists(archived));
        });
        assertEquals(lost, warnings.getFirst().id());
        assertNull(herd.get(player, lost));
        assertEquals(95, YamlConfiguration.loadConfiguration(archived.toFile()).getDouble("animals." + lost + ".y"));
    }
    @Test void storageRefusesOtherRidersAndRestoresOwnerAndLeashOnSaveFailure() throws Exception {
        var plugin = spy(new PaddockPlugin(null));
        var player = mock(Player.class);
        UUID owner = UUID.randomUUID();
        when(player.getUniqueId()).thenReturn(owner);
        when(player.hasPermission("vystormpaddock.use")).thenReturn(true);
        var horse = mock(Horse.class);
        when(horse.getPersistentDataContainer()).thenReturn(mock(PersistentDataContainer.class));
        when(horse.getType()).thenReturn(EntityType.HORSE);
        var claims = mock(Claims.class);
        when(claims.owner(horse)).thenReturn(owner);
        doReturn(horse).when(plugin).target(player);
        doReturn(3).when(plugin).slots(player);
        doReturn(java.util.logging.Logger.getAnonymousLogger()).when(plugin).getLogger();
        var stable = mock(Stable.class);
        when(stable.list(owner)).thenAnswer(call -> new ArrayList<>());
        doThrow(new IOException("disk full")).when(stable).save(eq(owner), any());
        var core = mock(Vystorm.vystorm_core.API.class, RETURNS_DEEP_STUBS);
        var lang = mock(Lang.class);
        services(plugin, Map.of("stable", (Object)stable, "core", core, "claims", claims, "lang", lang));
        try (var bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(() -> Bukkit.getPlayer(owner)).thenReturn(player);
            when(horse.getPassengers()).thenReturn(List.of(mock(Player.class)));
            assertFalse(plugin.store(player, null));
            verify(horse, never()).eject();
            Entity leash = mock(Entity.class);
            when(horse.isLeashed()).thenReturn(true);
            when(horse.getLeashHolder()).thenReturn(leash);
            when(horse.setLeashHolder(null)).thenReturn(true);
            when(horse.getPassengers()).thenReturn(List.of(player), List.of());
            assertFalse(plugin.store(player, null));
            verify(horse).addPassenger(player);
            verify(horse).setLeashHolder(leash);
            verify(horse, never()).remove();
        }
    }

    @Test void occupiedWhistleAndRejectedTeleportLeaveCooldownAvailable() throws Exception {
        var plugin = spy(new PaddockPlugin(null));
        var player = mock(Player.class);
        var horse = mock(Horse.class);
        var world = mock(World.class);
        var lang = mock(Lang.class);
        var field = PaddockPlugin.class.getDeclaredField("lang");
        field.setAccessible(true);
        field.set(plugin, lang);
        UUID owner = UUID.randomUUID();
        when(player.getUniqueId()).thenReturn(owner);
        when(player.getWorld()).thenReturn(world);
        when(world.getName()).thenReturn("world");
        when(horse.getWorld()).thenReturn(world);
        when(horse.getPersistentDataContainer()).thenReturn(mock(PersistentDataContainer.class));
        Location at = new Location(world, 0, 64, 0);
        when(player.getLocation()).thenReturn(at);
        when(horse.getPassengers()).thenReturn(List.of(mock(Player.class)));
        plugin.callAnimal(player, horse);
        verify(lang).send(player, "mount-occupied");
        verify(horse, never()).teleport(any(Location.class));
        when(horse.getPassengers()).thenReturn(List.of());
        when(horse.isLeashed()).thenReturn(true, false);
        var leash = mock(Entity.class);
        when(horse.getLeashHolder()).thenReturn(leash);
        try (var placement = mockStatic(PaddockPlugin.class, CALLS_REAL_METHODS)) {
            placement.when(() -> PaddockPlugin.landing(at, horse, false)).thenReturn(at);
            plugin.callAnimal(player, horse);
            verify(horse).setLeashHolder(leash);
            verify(lang).send(player, "failed");
            var cooldown = PaddockPlugin.class.getDeclaredField("lastSummon");
            cooldown.setAccessible(true);
            assertTrue(((Map<?, ?>)cooldown.get(plugin)).isEmpty());
        }
    }

    @Test void stableMenuStaysOpenForWorldAndCooldownRefusals() throws Exception {
        var plugin = new PaddockPlugin(null);
        var player = mock(Player.class);
        UUID id = UUID.randomUUID();
        var world = mock(World.class);
        when(world.getName()).thenReturn("world");
        when(player.getWorld()).thenReturn(world);
        when(player.getUniqueId()).thenReturn(id);
        when(player.hasPermission("vystormpaddock.use")).thenReturn(true);
        var lang = mock(Lang.class);
        var field = PaddockPlugin.class.getDeclaredField("lang");
        field.setAccessible(true);
        field.set(plugin, lang);
        var worlds = PaddockPlugin.class.getDeclaredField("disabledWorlds");
        worlds.setAccessible(true);
        worlds.set(plugin, Set.of("world"));
        plugin.summonId(player, "animal");
        verify(lang).send(player, "world-disabled");
        worlds.set(plugin, Set.of());
        var cooldown = PaddockPlugin.class.getDeclaredField("lastSummon");
        cooldown.setAccessible(true);
        cooldown.set(plugin, Map.of(id, System.currentTimeMillis() + 1000));
        plugin.summonId(player, "animal");
        verify(lang).send(eq(player), eq("cooldown"), eq("seconds"), anyString());
        verify(player, never()).closeInventory();
    }
    @Test void sortIsReadFromPlayerDataAndInvalidOldValuesFallBack() {
        var player = mock(Player.class);
        var data = mock(PersistentDataContainer.class);
        when(player.getPersistentDataContainer()).thenReturn(data);
        var saved = new java.util.concurrent.atomic.AtomicReference<String>();
        when(data.get(any(), eq(PersistentDataType.STRING))).thenAnswer(i -> saved.get());
        doAnswer(i -> { saved.set(i.getArgument(2)); return null; }).when(data).set(any(), eq(PersistentDataType.STRING), anyString());
        assertEquals(StablePage.Sort.OLDEST, StablePage.preferred(player));
        StablePage.remember(player, StablePage.Sort.TYPE);
        assertEquals(StablePage.Sort.TYPE, StablePage.preferred(player));
        saved.set("removed");
        assertEquals(StablePage.Sort.OLDEST, StablePage.preferred(player));
    }

    @Test void unseenOwnerGetsDeathLocationAndKnownKillerInInbox() throws Exception {
        var plugin = new PaddockPlugin(mock(PaddockBootstrap.class));
        var core = mock(Vystorm.vystorm_core.API.class, RETURNS_DEEP_STUBS);
        var herd = mock(HerdBook.class);
        var claims = mock(Claims.class);
        services(plugin, Map.of("core", (Object)core, "claims", claims, "herdBook", herd));
        var horse = mock(Horse.class);
        UUID owner = UUID.randomUUID(), animal = UUID.randomUUID();
        when(horse.getUniqueId()).thenReturn(animal);
        when(horse.getType()).thenReturn(EntityType.HORSE);
        when(claims.owner(horse)).thenReturn(owner);
        when(horse.getPersistentDataContainer()).thenReturn(mock(PersistentDataContainer.class));
        var world = mock(World.class);
        when(world.getName()).thenReturn("Meadow");
        when(horse.getLocation()).thenReturn(new Location(world, 12, 72, -3));
        var killer = mock(Player.class);
        when(killer.getName()).thenReturn("Sam");
        when(horse.getKiller()).thenReturn(killer);
        var death = mock(org.bukkit.event.entity.EntityDeathEvent.class);
        when(death.getEntity()).thenReturn(horse);
        try (var bukkit = mockStatic(Bukkit.class)) {
            plugin.onDeath(death);
            verify(herd).forget(owner, animal);
            verify(core.message().inbox()).send(plugin.host, owner, "died-killed", "name", "Horse", "player", "Sam", "place", "12 72 -3", "world", "Meadow");
        }
    }

    @Test void recoverySurvivesUnrelatedConfigurationAndNotifiesAtResumeAndTeleport() {
        var plugin = mock(PaddockPlugin.class);
        var lang = mock(Lang.class);
        when(plugin.lang()).thenReturn(lang);
        when(plugin.getConfig()).thenReturn(new YamlConfiguration());
        var compat = mock(Vystorm.vystorm_core.compat.CompatInterface.class, RETURNS_DEEP_STUBS);
        when(plugin.getLogger()).thenReturn(java.util.logging.Logger.getAnonymousLogger());
        var server = mock(Vystorm.vystorm_core.compat.ServerCompatInterface.class);
        when(compat.server()).thenReturn(server);
        var training = new AnimalTraining(plugin, compat);
        training.configure();
        UUID owner = UUID.randomUUID();
        var player = mock(Player.class);
        var horse = mock(Horse.class);
        var world = mock(World.class);
        var at = new Location(world, 0, 65, 0);
        when(horse.getLocation()).thenReturn(at);
        when(player.getLocation()).thenReturn(at);
        when(player.getWorld()).thenReturn(world);
        when(player.getGameMode()).thenReturn(GameMode.SURVIVAL);
        when(player.getVehicle()).thenReturn(horse);
        when(player.getUniqueId()).thenReturn(owner);
        when(player.hasPermission("vystormpaddock.train")).thenReturn(true);
        when(player.isOnline()).thenReturn(true);
        when(horse.isAdult()).thenReturn(true);
        when(horse.isValid()).thenReturn(true);
        when(horse.isOnGround()).thenReturn(true);
        when(horse.getAttribute(any())).thenReturn(mock(org.bukkit.attribute.AttributeInstance.class));
        var data = mock(PersistentDataContainer.class);
        when(horse.getPersistentDataContainer()).thenReturn(data);
        long recovered = System.currentTimeMillis() + 30000;
        when(data.get(any(), eq(PersistentDataType.STRING))).thenReturn(new TrainingProgress(0, 0, 0, 0, recovered).encode());
        var flags = mock(PaddockFlags.class);
        when(plugin.flags()).thenReturn(flags);
        when(flags.allowedOrTell(PaddockFlags.Key.HORSE_TRAINING, player, at)).thenReturn(true);
        when(flags.allowed(PaddockFlags.Key.HORSE_TRAINING, player, at)).thenReturn(true);
        when(plugin.trainingWorld(world)).thenReturn(true);
        var claims = mock(Claims.class);
        when(plugin.claims()).thenReturn(claims);
        when(claims.owner(horse)).thenReturn(owner);
        try (var bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(() -> Bukkit.getPlayer(owner)).thenReturn(player);
            training.command(player, "ride");
            verify(lang).send(eq(player), eq("training-status"), any(Object[].class));
            training.configure();
            training.tick(recovered - 1);
            verify(lang, never()).send(player, "training-ready");
            training.tick(recovered);
            verify(lang).send(player, "training-ready");
            var teleport = mock(org.bukkit.event.player.PlayerTeleportEvent.class);
            when(teleport.getPlayer()).thenReturn(player);
            training.teleported(teleport);
            training.teleported(teleport);
            verify(lang).send(player, "training-teleport");
        }
    }
    @Test void breedingUsesBaseValuesWhileEffectivePerformanceCanImprove() throws Exception {
        var core = mock(Vystorm.vystorm_core.API.class, RETURNS_DEEP_STUBS);
        var server = mock(Vystorm.vystorm_core.compat.ServerCompatInterface.class);
        when(core.compat().server()).thenReturn(server);
        var plugin = new PaddockPlugin(null);
        var field = PaddockPlugin.class.getDeclaredField("core");
        field.setAccessible(true);
        field.set(plugin, core);
        var horse = mock(Horse.class);
        var speed = mock(org.bukkit.attribute.AttributeInstance.class);
        var jump = mock(org.bukkit.attribute.AttributeInstance.class);
        var hp = mock(org.bukkit.attribute.AttributeInstance.class);
        when(horse.getAttribute(any())).thenReturn(speed, jump, hp);
        when(speed.getBaseValue()).thenReturn(0.2);
        when(speed.getValue()).thenReturn(0.25);
        when(jump.getBaseValue()).thenReturn(0.6);
        when(jump.getValue()).thenReturn(0.75);
        when(hp.getBaseValue()).thenReturn(20d);
        assertEquals(PaddockPlugin.rating(0.2, 0.6, 20), plugin.breedingRating(horse));
        verify(speed, never()).getValue();
        verify(jump, never()).getValue();
    }
    @Test void giftTransfersTameOwnerAndBothHerdBooks() throws Exception {
        var plugin = spy(new PaddockPlugin(null));
        doReturn(new YamlConfiguration()).when(plugin).getConfig();
        var core = mock(Vystorm.vystorm_core.API.class, RETURNS_DEEP_STUBS);
        var claims = mock(Claims.class);
        var herd = mock(HerdBook.class);
        var lang = mock(Lang.class);
        var buyer = mock(Player.class);
        var seller = mock(Player.class);
        var world = mock(World.class);
        when(world.getName()).thenReturn("Meadow");
        var horse = mock(Horse.class);
        UUID owner = UUID.randomUUID(), animal = UUID.randomUUID(), buyerId = UUID.randomUUID();
        when(buyer.getUniqueId()).thenReturn(buyerId);
        when(buyer.hasPermission(anyString())).thenReturn(true);
        when(horse.isValid()).thenReturn(true);
        when(horse.getUniqueId()).thenReturn(animal);
        when(horse.getPersistentDataContainer()).thenReturn(mock(PersistentDataContainer.class));
        when(horse.getLocation()).thenReturn(new Location(world, 9, 70, 5));
        when(claims.owner(horse)).thenReturn(owner);
        when(lang.component(eq(buyer), eq("trade-location"), any(Object[].class))).thenReturn(net.kyori.adventure.text.Component.text("Meadow"));
        services(plugin, Map.of("core", (Object)core, "claims", claims, "lang", lang, "herdBook", herd));
        var offersField = PaddockPlugin.class.getDeclaredField("offers");
        offersField.setAccessible(true);
        TradeOffers offers = (TradeOffers)offersField.get(plugin);
        offers.put(new TradeOffers.Offer(owner, "Sam", buyerId, animal, "Comet", 0, Long.MAX_VALUE));
        try (var bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(() -> Bukkit.getEntity(animal)).thenReturn(horse);
            bukkit.when(() -> Bukkit.getPlayer(owner)).thenReturn(seller);
            plugin.accept(buyer);
            verify(horse).setOwner(buyer);
            verify(claims).claim(horse, buyer);
            verify(herd).forget(owner, animal);
            verify(herd).seen(horse);
            verify(lang).component(buyer, "trade-location", "world", "Meadow", "place", "9 70 5");
            assertTrue(offers.peek(buyerId, 0).isEmpty());
        }
    }

    @Test void rejectedFirstConfigSuspendsFeaturesUntilRepair() throws Exception {
        var plugin = spy(new PaddockPlugin(null));
        doReturn(false).when(plugin).readConfig();
        var races = mock(RaceTracker.class);
        var herd = mock(HerdBook.class);
        var claims = mock(Claims.class);
        services(plugin, Map.of("raceTracker", (Object)races, "herdBook", herd, "claims", claims));
        var load = PaddockPlugin.class.getDeclaredMethod("load");
        load.setAccessible(true);
        load.invoke(plugin);
        for (Feature feature : Feature.values()) assertFalse(PaddockPlugin.enabled(plugin, feature));
        verify(races).configure(false, 10, 4, false, false);
        var protection = PaddockPlugin.class.getDeclaredField("protectEnvironment");
        protection.setAccessible(true);
        assertTrue(protection.getBoolean(plugin));
    }

    @Test void worldOverridesInheritLegacyListUntilExplicitlySet() throws Exception {
        var plugin = spy(new PaddockPlugin(null));
        var config = new YamlConfiguration();
        config.addDefault("training-disabled-worlds", List.of());
        doReturn(config).when(plugin).getConfig();
        var field = PaddockPlugin.class.getDeclaredField("disabledWorlds");
        field.setAccessible(true);
        field.set(plugin, Set.of("arena"));
        var rule = PaddockPlugin.class.getDeclaredMethod("worldRule", String.class);
        rule.setAccessible(true);
        assertEquals(Set.of("arena"), rule.invoke(plugin, "training-disabled-worlds"));
        config.set("training-disabled-worlds", List.of());
        assertEquals(Set.of(), rule.invoke(plugin, "training-disabled-worlds"));
        assertEquals(Set.of("arena"), rule.invoke(plugin, "call-disabled-worlds"));
        config.set("call-disabled-worlds", List.of("Market"));
        assertEquals(Set.of("market"), rule.invoke(plugin, "call-disabled-worlds"));
    }
    @Test void raceFinishOnlyConfirmsBestAfterRetryCommitsIt() throws Exception {
        var plugin = mock(PaddockPlugin.class);
        var lang = mock(Lang.class);
        when(plugin.lang()).thenReturn(lang);
        when(plugin.getLogger()).thenReturn(java.util.logging.Logger.getAnonymousLogger());
        var races = mock(Races.class);
        var course = new Races.Course("Hill", "world", 4);
        when(races.get("Hill")).thenReturn(course);
        doThrow(new IOException("disk full")).doNothing().when(races).save();
        var tracker = new RaceTracker(plugin, null, races);
        var player = mock(Player.class);
        UUID id = UUID.randomUUID();
        when(player.getUniqueId()).thenReturn(id);
        when(player.getName()).thenReturn("Lee");
        Class<?> runType = Class.forName(RaceTracker.class.getName() + "$Run");
        var constructor = runType.getDeclaredConstructor(Races.Course.class, long.class);
        constructor.setAccessible(true);
        var finish = RaceTracker.class.getDeclaredMethod("finish", Player.class, runType, long.class);
        finish.setAccessible(true);
        finish.invoke(tracker, player, constructor.newInstance(course, 1000L), 2456L);
        verify(lang).send(player, "record-pending", "course", "Hill", "time", "0:01.456");
        assertTrue(course.times().isEmpty());
        try (var bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(() -> Bukkit.getPlayer(id)).thenReturn(player);
            var retry = RaceTracker.class.getDeclaredMethod("retryRecords");
            retry.setAccessible(true);
            retry.invoke(tracker);
            assertEquals(1456, course.times().get(id).millis());
            verify(lang).send(eq(player), eq("race-finish-best"), any(Object[].class));
            retry.invoke(tracker);
            verify(races, times(2)).save();
        }
    }

    @Test void lastSightingStraightAbovePlayerKeepsCompassActive() throws Exception {
        var plugin = mock(PaddockPlugin.class);
        var lang = mock(Lang.class);
        when(plugin.lang()).thenReturn(lang);
        when(plugin.isEnabled()).thenReturn(true);
        var player = mock(Player.class);
        UUID id = UUID.randomUUID(), animal = UUID.randomUUID();
        when(player.getUniqueId()).thenReturn(id);
        when(player.isOnline()).thenReturn(true);
        when(player.hasPermission("vystormpaddock.use")).thenReturn(true);
        var world = mock(World.class);
        when(world.getName()).thenReturn("world");
        when(player.getWorld()).thenReturn(world);
        when(player.getLocation()).thenReturn(new Location(world, 0, 64, 0));
        Herd herd = new Herd(folder, FILES);
        herd.put(id, new Herd.Entry(animal, "Comet", "HORSE", "world", 0, 94, 0, 1));
        var book = new HerdBook(plugin, null, herd);
        book.configure(true, 60);
        try (var bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(() -> Bukkit.getPlayer(id)).thenReturn(player);
            assertNull(book.act(player, animal.toString(), "track"));
            var tick = HerdBook.class.getDeclaredMethod("tick");
            tick.setAccessible(true);
            tick.invoke(book);
            verify(lang).actionBar(eq(player), eq("herd-track"), eq("arrow"), contains("↑"), eq("name"), eq("Comet"), eq("distance"), eq(Herd.distance(30)));
            when(player.getLocation()).thenReturn(new Location(world, 0, 91, 0));
            tick.invoke(book);
            verify(lang).actionBar(player, "herd-arrived", "name", "Comet");
            assertFalse(book.stopTracking(player));
        }
    }

    @Test void oneBlockTeleportImmediatelyClosesRun() throws Exception {
        var plugin = mock(PaddockPlugin.class);
        when(plugin.lang()).thenReturn(mock(Lang.class));
        var tracker = new RaceTracker(plugin, null, mock(Races.class));
        var course = new Races.Course("Hill", "world", 4);
        UUID id = UUID.randomUUID();
        var run = Class.forName(RaceTracker.class.getName() + "$Run").getDeclaredConstructor(Races.Course.class, long.class);
        run.setAccessible(true);
        var field = RaceTracker.class.getDeclaredField("runs");
        field.setAccessible(true);
        @SuppressWarnings("unchecked") var runs = (Map<UUID,Object>)field.get(tracker);
        runs.put(id, run.newInstance(course, 0));
        var player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(id);
        var world = mock(World.class);
        var event = new org.bukkit.event.player.PlayerTeleportEvent(player, new Location(world, 0, 64, 0), new Location(world, 1, 64, 0));
        tracker.onTeleport(event);
        tracker.onTeleport(event);
        assertTrue(runs.isEmpty());
        verify(plugin).betsSettled(id, -1);
    }
}
