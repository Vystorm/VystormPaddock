package at.esoren.vystormpaddock;

import Vystorm.vystorm_core.CoreApi;
import Vystorm.vystorm_core.compat.InventoryCompatInterface;
import Vystorm.vystorm_core.compat.PlatformCompatInterface;
import Vystorm.vystorm_core.lang.Lang;
import java.util.List;
import java.util.UUID;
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

/**
 * The chest form of the trusted riders menu (1.20.0) for players without a Vystorm Screen (Spigot, Paper 1.20.6,
 * screens off). One head per trusted rider (a second right click takes the trust back), "Trust a player" (Core's
 * player picker on Core 0.71.0, else a typed name), back to the herd book. Clicks run one tick later.
 */
final class RidersChest implements InventoryHolder {
    static final int ROWS = 45, BACK = 45, EVERYWHERE = 47, ADD = 49, CLOSE = 53;

    private Inventory inventory;
    private String horseId;
    private List<Riders.Rider> riders = List.of();
    private UUID armed;
    private ChestPage<Riders.Rider> page;
    private boolean own;

    @Override public Inventory getInventory() { return inventory; }

    static void open(PaddockPlugin plugin, Player player, String horseId) { open(plugin, player, horseId, null); }

    static void open(PaddockPlugin plugin, Player player, String horseId, UUID armed) {
        Lang lang = plugin.lang();
        if (!plugin.ridersAllowed(player)) { lang.send(player, "denied"); return; }
        Riders.View view = Riders.view(plugin, player, horseId);
        if (!view.loaded()) { lang.send(player, "riders-not-loaded"); return; }
        PlatformCompatInterface platform = plugin.core().compat().platform();
        RidersChest holder = new RidersChest();
        holder.horseId = horseId;
        holder.page = ChestPage.of(view.riders(), plugin.riderPages.getOrDefault(player.getUniqueId(), 0));
        plugin.riderPages.put(player.getUniqueId(), holder.page.number());
        holder.riders = holder.page.entries();
        holder.armed = armed;
        Inventory inventory = platform.createInventory(holder, 54, lang.component(player, "riders-chest-title", "name", view.horse()));
        holder.inventory = inventory;
        for (int i = 0; i < holder.riders.size(); i++) {
            Riders.Rider rider = holder.riders.get(i);
            boolean marked = rider.id().equals(armed);
            inventory.setItem(i, item(platform, lang, player, marked ? Material.TNT : Material.PLAYER_HEAD, "riders-item",
                    marked ? "riders-armed-lore" : "riders-item-lore", "player", rider.name(), "name", view.horse()));
        }
        if (view.riders().isEmpty()) inventory.setItem(22, item(platform, lang, player, Material.GRAY_STAINED_GLASS_PANE, "riders-none", null, "name", view.horse()));
        if (holder.page.number() > 0) inventory.setItem(46, StableMenu.button(platform, lang, player, Material.ARROW, "menu-previous"));
        if (holder.page.hasNext()) inventory.setItem(52, StableMenu.button(platform, lang, player, Material.ARROW, "menu-next"));
        inventory.setItem(BACK, item(platform, lang, player, Material.LEAD, "riders-back-item", null));
        inventory.setItem(ADD, item(platform, lang, player, Material.NAME_TAG, "riders-add-item", "riders-add-lore", "name", view.horse()));
        holder.own = view.own();
        if (view.own()) inventory.setItem(EVERYWHERE, item(platform, lang, player, Material.SHEARS, "riders-everywhere", "riders-everywhere-hint"));
        inventory.setItem(CLOSE, item(platform, lang, player, Material.BARRIER, "riders-close-item", null));
        player.openInventory(inventory);
    }

    private static ItemStack item(PlatformCompatInterface platform, Lang lang, Player player, Material material, String nameKey, String loreKey, Object... values) {
        ItemStack item = new ItemStack(material);
        platform.editMeta(item, meta -> {
            platform.displayName(meta, lang.component(player, nameKey, values).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE));
            if (loreKey != null) platform.lore(meta, lang.lines(player, loreKey, values).stream()
                    .map(line -> line.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE)).toList());
        });
        return item;
    }

    /** "Trust a player" from the chest: the picker returns to the riders panel of this horse (screen, else this chest). */
    static void add(PaddockPlugin plugin, Player player, String horseId) {
        boolean picker;
        try { picker = CoreApi.has("player-picker"); } catch (RuntimeException | LinkageError old) { picker = false; }
        if (picker) {
            try { player.closeInventory(); PaddockPicks.pickRider(plugin, player, horseId); return; }
            catch (LinkageError olderCore) { plugin.getLogger().fine("Player picker not available: " + olderCore); }
        }
        plugin.promptRider(player, horseId);
    }

    /** Cancels all moves in the chest and handles its buttons. */
    static final class Clicks implements Listener {
        private final PaddockPlugin plugin;
        private final InventoryCompatInterface inventories;

        Clicks(PaddockPlugin plugin, InventoryCompatInterface inventories) { this.plugin = plugin; this.inventories = inventories; }

        @EventHandler
        public void onClick(InventoryClickEvent event) {
            if (!(inventories.top(event.getView()).getHolder() instanceof RidersChest menu)) return;
            event.setCancelled(true);
            if (event.getClickedInventory() != inventories.top(event.getView()) || !(event.getWhoClicked() instanceof Player player)) return;
            int slot = event.getSlot();
            boolean right = event.isRightClick();
            PaddockPlugin.nextTick(plugin, player, () -> {
                if (!player.isOnline() || inventories.top(player.getOpenInventory()) != menu.inventory) return;
                if (slot < menu.riders.size()) {
                    Riders.Rider rider = menu.riders.get(slot);
                    if (!right) { if (menu.armed != null) open(plugin, player, menu.horseId, null); return; }
                    if (!rider.id().equals(menu.armed)) { open(plugin, player, menu.horseId, rider.id()); return; }
                    Msg msg = Riders.remove(plugin, player, menu.horseId, rider);
                    plugin.lang().send(player, msg.key(), msg.args());
                    open(plugin, player, menu.horseId, null);
                } else if ((slot == 46 && menu.page.number() > 0) || (slot == 52 && menu.page.hasNext())) {
                    plugin.riderPages.put(player.getUniqueId(), menu.page.number() + (slot == 46 ? -1 : 1));
                    open(plugin, player, menu.horseId);
                } else if (slot == ADD) add(plugin, player, menu.horseId);
                else if (slot == EVERYWHERE && menu.own) { player.closeInventory(); PaddockPicks.pickRevoke(plugin, player, menu.horseId); }
                else if (slot == BACK) { player.closeInventory(); plugin.herdBook().open(player); }
                else if (slot == CLOSE) player.closeInventory();
            });
        }

        @EventHandler
        public void onDrag(InventoryDragEvent event) {
            if (inventories.top(event.getView()).getHolder() instanceof RidersChest) event.setCancelled(true);
        }
    }
}
