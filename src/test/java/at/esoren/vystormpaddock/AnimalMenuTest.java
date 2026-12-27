package at.esoren.vystormpaddock;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

import Vystorm.vystorm_core.panel.PanelAction;
import Vystorm.vystorm_core.panel.PanelTesting;
import Vystorm.vystorm_core.panel.Result;
import com.google.gson.JsonObject;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Horse;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

/** The menu of one animal (1.24.0): a button exists exactly where the command would work, and checks again when clicked. */
class AnimalMenuTest {
    private static final UUID OWNER = UUID.randomUUID(), STRANGER = UUID.randomUUID(), HORSE = UUID.randomUUID();
    private static final AnimalMenu.Actions NONE = new AnimalMenu.Actions() {
        @Override public Result claim(PanelAction a) { return Result.ok(); }
        @Override public Result rename(PanelAction a, String name) { return Result.ok(); }
        @Override public Result offer(PanelAction a) { return Result.ok(); }
        @Override public Result release(PanelAction a) { return Result.ok(); }
    };

    private final PaddockPlugin plugin = spy(new PaddockPlugin(null));
    private final Claims claims = mock(Claims.class);
    private final HerdBook herd = mock(HerdBook.class);
    private final Horse horse = mock(Horse.class);
    private final World world = mock(World.class);

    AnimalMenuTest() throws Exception {
        set("lang", PaddockPanelTest.lang());
        set("claims", claims);
        set("herdBook", herd);
        set("reach", 6.0);
        doReturn(true).when(plugin).isEnabled();
        doReturn(true).when(plugin).tradeEnabled();
        doReturn(List.of()).when(plugin).facts(any(), any());
        when(horse.getUniqueId()).thenReturn(HORSE);
        when(horse.getType()).thenReturn(EntityType.HORSE);
        when(horse.isValid()).thenReturn(true);
        when(horse.getWorld()).thenReturn(world);
        when(horse.getLocation()).thenReturn(new Location(world, 0, 64, 0));
        when(horse.isTamed()).thenReturn(true);
        when(horse.getPersistentDataContainer()).thenReturn(mock(org.bukkit.persistence.PersistentDataContainer.class));
    }

    private void set(String name, Object value) throws Exception {
        var field = PaddockPlugin.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(plugin, value);
    }

    private Player player(UUID id, double x, String... denied) {
        Player player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(id);
        when(player.isOnline()).thenReturn(true);
        when(player.getWorld()).thenReturn(world);
        when(player.getLocation()).thenReturn(new Location(world, x, 64, 0));
        when(player.hasPermission(anyString())).thenAnswer(call -> !List.of(denied).contains((String) call.getArgument(0)));
        return player;
    }

    private void claimed() {
        when(claims.claimed(horse)).thenReturn(true);
        when(claims.owner(horse)).thenReturn(OWNER);
        when(claims.ownerName(horse)).thenReturn("Owner");
    }

    private AnimalMenu.View view(Player player) {
        try (var bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(() -> Bukkit.getEntity(HORSE)).thenReturn(horse);
            return AnimalMenu.view(plugin, player, HORSE.toString());
        }
    }

    @Test void givenOwnerStrangerAndStaff_whenViewed_thenEachSeesWhatTheCommandsAllow() {
        claimed();
        AnimalMenu.View owner = view(player(OWNER, 3));
        assertTrue(owner.rename() && owner.offer() && owner.riders() && owner.release() && !owner.claim());
        AnimalMenu.View stranger = view(player(STRANGER, 3, "vystormpaddock.bypass"));
        assertTrue(stranger.near());
        assertFalse(stranger.claim() || stranger.rename() || stranger.offer() || stranger.riders() || stranger.release());
        AnimalMenu.View staff = view(player(STRANGER, 3));
        assertTrue(staff.rename() && staff.release() && !staff.offer(), "bypass may manage, only the owner sells");
        assertFalse(view(player(OWNER, 3, "vystormpaddock.trade")).offer());
    }

    @Test void givenDistanceOrABadId_whenViewed_thenNothingCanBeDone() {
        claimed();
        assertTrue(view(player(OWNER, 8)).near());
        AnimalMenu.View away = view(player(OWNER, 9));
        assertFalse(away.near() || away.rename() || away.release());
        assertNull(plugin.near(player(OWNER, 0), "not-an-id"));
        assertNull(plugin.near(player(OWNER, 0), null));
    }

    @Test void givenAStranger_whenTheActionsRunAnyway_thenTheyAreRefusedLikeTheCommands() {
        claimed();
        Player stranger = player(STRANGER, 1, "vystormpaddock.bypass");
        for (Msg msg : List.of(plugin.rename(stranger, horse, "Mine"), plugin.release(stranger, horse), plugin.claim(stranger, horse)))
            assertTrue(!msg.ok() && msg.key().equals("not-yours"), msg.toString());
        assertEquals("trade.not-owner", plugin.offer(stranger, horse, "Bob", "0").key());
        verify(claims, never()).release(any());
        verify(claims, never()).claim(any(), any());
        verify(horse, never()).setCustomNameVisible(anyBoolean());
    }

    @Test void givenSwitchesOff_whenTheActionsRun_thenTheyAnswerTheOffMessage() throws Exception {
        claimed();
        YamlConfiguration off = new YamlConfiguration();
        off.set(Feature.RENAME.path, false);
        off.set(Feature.CLAIMS.path, false);
        set("switches", Feature.Switches.read(off));
        Player owner = player(OWNER, 1);
        for (Msg msg : List.of(plugin.rename(owner, horse, "Star"), plugin.release(owner, horse), plugin.claim(owner, horse)))
            assertEquals("feature-off", msg.key());
        verify(claims, never()).release(any());
    }

    @Test void givenEachView_whenRendered_thenOnlyItsButtonsExistAndReleaseAsks() throws Exception {
        for (String code : List.of("en", "de", "fr", "es", "it", "pt_br", "ru", "zh_cn", "nl", "pl", "id", "ja", "ko", "tr", "vi", "el")) {
            var lang = PaddockPanelTest.lang();
            RidersMenu.Text text = (key, args) -> lang.plain(code, key, args);
            var all = new AnimalMenu.View(HORSE.toString(), "Amber", Material.SADDLE, true, List.<String[]>of(new String[]{"animal-owner", "Alex"}), false, true, true, true, true, true);
            JsonObject document = PanelTesting.render(AnimalMenu.build(all, text, NONE));
            assertTrue(PanelTesting.ids(document).containsAll(List.of("facts", "rename", "riders", "offer", "release", "compare-how", "open-stable")), PanelTesting.ids(document).toString());
            assertTrue(PanelTesting.find(document, "release").get("confirm").toString().contains("Amber"));
            assertNull(PanelTesting.find(document, "claim"));
            assertFalse(document.toString().contains("animal-"), document.toString());
            JsonObject away = PanelTesting.render(AnimalMenu.build(AnimalMenu.View.away(HORSE.toString(), "?"), text, NONE));
            for (String id : Set.of("claim", "rename", "offer", "release", "riders", "facts")) assertNull(PanelTesting.find(away, id));
            assertNotNull(PanelTesting.find(away, "too-far"));
        }
    }
}
