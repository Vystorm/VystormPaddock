package at.esoren.vystormpaddock;

import java.util.List;
import java.util.HashMap;
import java.util.Map;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

/** Chest choices shared by betting, training, the animal menu and the legacy confirmation fallback. */
final class ChoiceMenu implements InventoryHolder {
    record Choice(Material icon, String label, List<String> lore, Runnable select) {
        Choice(Material icon, String label, Runnable select) { this(icon, label, List.of(), select); }
    }
    private Inventory inventory;
    private final Map<Integer, Runnable> actions = new HashMap<>();

    @Override public Inventory getInventory() { return inventory; }

    static void open(PaddockPlugin plugin, Player player, String title, List<Choice> choices, int requested) {
        ChestPage<Choice> page = ChestPage.of(choices, requested);
        ChoiceMenu menu = new ChoiceMenu();
        var platform = plugin.core().compat().platform();
        int size = page.hasNext() || page.number() > 0 ? 54 : Math.max(9, ((choices.size() + 8) / 9) * 9);
        menu.inventory = platform.createInventory(menu, size, Component.text(title));
        for (int i = 0; i < page.entries().size(); i++) {
            Choice choice = page.entries().get(i);
            ItemStack item = new ItemStack(choice.icon());
            platform.editMeta(item, meta -> {
                platform.displayName(meta, Component.text(choice.label()).decoration(TextDecoration.ITALIC, false));
                if (!choice.lore().isEmpty()) platform.lore(meta, choice.lore().stream()
                        .map(line -> (Component) Component.text(line, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false)).toList());
            });
            menu.inventory.setItem(i, item);
            if (choice.select() != null) menu.actions.put(i, choice.select());
        }
        if (page.number() > 0) {
            menu.inventory.setItem(45, StableMenu.button(platform, plugin.lang(), player, Material.ARROW, "menu-previous"));
            menu.actions.put(45, () -> open(plugin, player, title, choices, page.number() - 1));
        }
        if (page.hasNext()) {
            menu.inventory.setItem(53, StableMenu.button(platform, plugin.lang(), player, Material.ARROW, "menu-next"));
            menu.actions.put(53, () -> open(plugin, player, title, choices, page.number() + 1));
        }
        player.openInventory(menu.inventory);
    }

    static final class Clicks implements Listener {
        private final PaddockPlugin plugin;
        Clicks(PaddockPlugin plugin) { this.plugin = plugin; }

        @EventHandler public void click(InventoryClickEvent event) {
            var top = plugin.core().compat().inventory().top(event.getView());
            if (!(top.getHolder() instanceof ChoiceMenu menu)) return;
            event.setCancelled(true);
            if (event.getClickedInventory() != top || !(event.getWhoClicked() instanceof Player player)) return;
            Runnable action = menu.actions.get(event.getSlot());
            if (action == null) return;
            PaddockPlugin.nextTick(plugin, player, () -> {
                if (!player.isOnline() || plugin.core().compat().inventory().top(player.getOpenInventory()) != top) return;
                player.closeInventory();
                action.run();
            });
        }

        @EventHandler public void drag(InventoryDragEvent event) {
            if (plugin.core().compat().inventory().top(event.getView()).getHolder() instanceof ChoiceMenu) event.setCancelled(true);
        }
    }
}
