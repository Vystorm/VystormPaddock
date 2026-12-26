package at.esoren.vystormpaddock;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import Vystorm.vystorm_core.API;
import Vystorm.vystorm_core.compat.CompatInterface;
import java.util.List;
import org.bukkit.Server;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.InventoryView;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.Test;

/** Stopping or reloading closes every paddock chest menu, so no icon can be taken out of a dead menu. */
class MenusClosedOnStopTest {
    @Test void givenEveryPaddockMenuOpen_whenThePluginStops_thenEachIsClosedButAWorldChestStaysOpen() throws Exception {
        JavaPlugin host = mock(JavaPlugin.class);
        PaddockPlugin plugin = mock(PaddockPlugin.class, withSettings().useConstructor(host).defaultAnswer(CALLS_REAL_METHODS));
        API core = mock(API.class);
        when(core.compat()).thenReturn(mock(CompatInterface.class, CALLS_REAL_METHODS));
        plugin.core = core;
        Server server = mock(Server.class);
        when(host.getServer()).thenReturn(server);
        Player player = mock(Player.class);
        doReturn(List.of(player)).when(server).getOnlinePlayers();
        InventoryView view = mock(InventoryView.class);
        Inventory top = mock(Inventory.class);
        when(player.getOpenInventory()).thenReturn(view);
        when(view.getTopInventory()).thenReturn(top);
        List<Class<?>> menus = List.of(StableMenu.class, RidersChest.class, ChoiceMenu.class,
                Class.forName(HerdBook.class.getName() + "$Menu"), Class.forName(RaceTracker.class.getName() + "$Menu"));
        for (Class<?> menu : menus) {
            when(top.getHolder()).thenReturn((InventoryHolder) mock(menu));
            plugin.closeMenus();
        }
        when(top.getHolder()).thenReturn(mock(org.bukkit.block.Chest.class));
        plugin.closeMenus();
        verify(player, times(menus.size())).closeInventory();
        assertFalse(PaddockPlugin.ownMenu(null));
    }
}
