package at.esoren.vystormpaddock;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import Vystorm.vystorm_core.lang.Lang;
import Vystorm.vystorm_core.panel.PanelAction;
import Vystorm.vystorm_core.panel.PanelTesting;
import Vystorm.vystorm_core.panel.Result;
import com.google.gson.JsonObject;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.bukkit.entity.AbstractHorse;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

class RidersMenuTest {
    private static final UUID ALEX = UUID.fromString("00000000-0000-0000-0000-00000000a1e7");
    private static final List<String> LANGUAGES = List.of("en", "de", "fr", "es", "it", "pt_br", "ru", "zh_cn", "nl", "pl", "id", "ja", "ko", "tr", "vi", "el");

    private static final RidersMenu.Actions NONE = new RidersMenu.Actions() {
        @Override public Vystorm.vystorm_core.panel.Result removeEverywhere(Vystorm.vystorm_core.panel.PanelAction a) { return Vystorm.vystorm_core.panel.Result.ok(); }
        @Override public Result add(PanelAction a) { return Result.ok(); }
        @Override public Result remove(PanelAction a, Riders.Rider rider) { return Result.ok(); }
    };

    private static JsonObject render(Riders.View view, String code, boolean lists) throws Exception {
        Lang lang = PaddockPanelTest.lang();
        return PanelTesting.render(RidersMenu.build(view, (key, args) -> lang.plain(code, key, args), lists, NONE));
    }

    private static Riders.View loaded(List<Riders.Rider> riders) { return new Riders.View(UUID.randomUUID().toString(), "Amber", true, riders); }

    @Test void givenLoadedHorseWithRiders_whenRendered_thenEachRiderHasAConfirmedRemoveAndTrustAddIsOffered() throws Exception {
        JsonObject doc = render(loaded(List.of(new Riders.Rider(ALEX, "Alex"))), "en", true);
        List<String> ids = PanelTesting.ids(doc);
        assertTrue(ids.containsAll(List.of("riders", "trust-add", "rider-" + ALEX, "open-herd")), ids.toString());
        JsonObject row = PanelTesting.find(doc, "rider-" + ALEX);
        assertEquals("Alex", PanelTesting.plain(row.get("label")));
        String confirm = row.get("confirm").toString();
        assertTrue(confirm.contains("Alex") && confirm.contains("Amber"), confirm);
        assertEquals("list", PanelTesting.find(doc, "riders").get("layout").getAsString());
        assertTrue(doc.toString().contains("Trusted riders: Amber"), doc.toString());
    }

    @Test void givenOlderCoreWithoutListRows_whenRendered_thenThePlainSectionIsUsed() throws Exception {
        JsonObject doc = render(loaded(List.of()), "en", false);
        assertFalse(PanelTesting.find(doc, "riders").has("layout"));
        assertNotNull(PanelTesting.find(doc, "none"));
    }

    @Test void givenHorseNotLoaded_whenRendered_thenOnlyTheHintAndTheWayBack() throws Exception {
        List<String> ids = PanelTesting.ids(render(new Riders.View("x", "Amber", false, List.of()), "en", true));
        assertTrue(ids.contains("not-loaded"));
        assertTrue(ids.contains("open-herd"));
        assertFalse(ids.contains("trust-add"));
    }

    @Test void givenEveryLanguage_whenRendered_thenNoKeysOrPlaceholdersAreLeft() throws Exception {
        for (String code : LANGUAGES) {
            String doc = render(loaded(List.of(new Riders.Rider(ALEX, "Alex"))), code, true).toString();
            assertFalse(doc.contains("riders-") || doc.contains("{name}") || doc.contains("{player}") || doc.contains("{count}"), code + doc);
        }
    }

    @Test void givenHerdWithRiders_whenRendered_thenTheHorseViewLeadsToItsRiders() throws Exception {
        Lang lang = PaddockPanelTest.lang();
        var ctx = new Vystorm.vystorm_core.panel.PanelContext() {
            public Player player() { return mock(Player.class); }
            public String arg() { return ""; }
            public String text(String key, Object... args) { return lang.plain("en", key, args); }
            public net.kyori.adventure.text.Component component(String key, Object... args) { return net.kyori.adventure.text.Component.text(text(key, args)); }
            public Vystorm.vystorm_core.panel.PanelSession session() { return null; }
        };
        PaddockPanel.Row row = new PaddockPanel.Row(ALEX.toString(), "Amber", org.bukkit.Material.HORSE_SPAWN_EGG, "world", List.of(), List.of());
        for (boolean riders : List.of(true, false)) {
            var data = new PaddockPanel.Data("herd", "Herd", "1", org.bukkit.Material.LEAD, List.of(row), 0, 1, 1, 0, List.of(), "Empty", riders);
            JsonObject doc = PanelTesting.render(PaddockPanel.panel(ctx, data, PaddockPanel.State.DEFAULT, null,
                    mock(PaddockPanel.Actions.class), mock(PaddockPanel.Changes.class)));
            JsonObject button = PanelTesting.find(doc, "riders");
            if (!riders) { assertNull(button); continue; }
            assertNotNull(button);
            assertEquals("Trusted riders", PanelTesting.plain(button.get("label")));
            assertTrue(button.toString().contains(ALEX.toString()), button.toString());
        }
    }

    // ---- the shared code path: the menu gets the answer the command sends -------------------------------------------

    private static void set(Object target, String name, Object value) throws Exception {
        Field f = PaddockPlugin.class.getDeclaredField(name);
        f.setAccessible(true);
        f.set(target, value);
    }

    @Test void givenOwnedLoadedHorse_whenRidersAreAddedAndRemoved_thenTheCommandsTrustCodeAndAnswersApply() throws Exception {
        PaddockPlugin plugin = mock(PaddockPlugin.class);
        Claims claims = mock(Claims.class);
        Set<UUID> stored = new LinkedHashSet<>();
        when(claims.trusted(any(org.bukkit.entity.Entity.class))).thenAnswer(i -> new LinkedHashSet<>(stored));
        doAnswer(i -> { stored.clear(); stored.addAll(i.getArgument(1)); return null; }).when(claims).trusted(any(org.bukkit.entity.Entity.class), anySet());
        set(plugin, "claims", claims);
        AbstractHorse horse = mock(AbstractHorse.class);
        when(horse.getType()).thenReturn(org.bukkit.entity.EntityType.HORSE);
        Player owner = mock(Player.class);
        when(plugin.ridersAllowed(owner)).thenReturn(true);
        when(plugin.ownedHorse(owner, "h1")).thenReturn(horse);
        when(plugin.trustMsg(any(), any(), anyString(), anyBoolean())).thenCallRealMethod();

        Msg added = Riders.add(plugin, owner, "h1", ALEX, "Alex");
        assertTrue(added.ok());
        assertEquals("trusted", added.key());
        assertEquals(Set.of(ALEX), stored);
        Msg removed = Riders.remove(plugin, owner, "h1", new Riders.Rider(ALEX, "Alex"));
        assertEquals("untrusted", removed.key());
        assertTrue(stored.isEmpty());

        // a horse that is not loaded or not the player's, and a player without the right, change nothing
        when(plugin.ownedHorse(owner, "gone")).thenReturn(null);
        when(owner.hasPermission(anyString())).thenReturn(true);
        assertEquals("riders-not-loaded", Riders.add(plugin, owner, "gone", ALEX, "Alex").key());
        Player stranger = mock(Player.class);
        when(plugin.ridersAllowed(stranger)).thenReturn(false);
        assertEquals("denied", Riders.add(plugin, stranger, "h1", ALEX, "Alex").key());
        assertTrue(stored.isEmpty());
        verify(plugin, never()).ownedHorse(stranger, "h1");
    }

    /** Load-time trap (LESSONS 2026-11-24): only PaddockPicks may name the Core 0.71.0 types. */
    @Test void givenOlderCore_whenMenuClassesLoad_thenTheyNameNoNewCoreType() throws Exception {
        for (Class<?> type : List.of(RidersMenu.class, RidersChest.class, RidersChest.Clicks.class, Riders.class, PaddockPanels.class,
                PaddockPanel.class, PaddockPlugin.class, HerdBook.class)) {
            String pool;
            String file = type.getName().substring(type.getPackageName().length() + 1) + ".class";
            try (InputStream in = type.getResourceAsStream(file)) {
                pool = new String(in.readAllBytes(), StandardCharsets.ISO_8859_1);
            }
            for (String newer : List.of("vystorm_core/picker/", "FallbackContext")) assertFalse(pool.contains(newer), type.getSimpleName() + " names " + newer);
        }
    }
}
