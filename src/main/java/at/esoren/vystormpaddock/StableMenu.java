package at.esoren.vystormpaddock;

import Vystorm.vystorm_core.lang.Lang;
import Vystorm.vystorm_core.compat.InventoryCompatInterface;
import Vystorm.vystorm_core.compat.PlatformCompatInterface;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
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
 * Searchable stable with one icon per stored animal (click to summon it), a row of actions for the animal the player
 * rides or looks at, trade offers and the other Paddock menus (1.24.0), and the page controls below.
 */
final class StableMenu implements InventoryHolder {
    private Inventory inventory;
    private StablePage page;
    private java.util.UUID target;
    /** The trade offer the buttons answer; they carry its id, so a newer offer is never accepted by mistake. */
    private String offer;
    static final int ANIMAL = 37, WHISTLE = 38, ACCEPT = 39, OFFER = 40, DECLINE = 41, HERD = 42, RACES = 43;

    @Override
    public Inventory getInventory() { return inventory; }

    /** Spawn egg of the stored type ("HORSE" → HORSE_SPAWN_EGG), saddle as fallback. */
    static Material icon(String type) {
        Material egg = Material.matchMaterial(type + "_SPAWN_EGG");
        return egg == null ? Material.SADDLE : egg;
    }

    static String label(Lang lang, Player player, String type) {
        String key = "panel.types." + type.toLowerCase(Locale.ROOT);
        String label = lang.plain(player, key);
        return label == null || label.equals(key) ? type.toLowerCase(Locale.ROOT).replace('_', ' ') : label;
    }

    static String name(Lang lang, Player viewer, Stable.Stored animal) {
        return animal.unnamed() ? label(lang, viewer, animal.type()) : animal.name();
    }

    static Inventory build(PlatformCompatInterface platform, Lang lang, Player player, List<Stable.Stored> animals, int slots) {
        return build(platform, lang, player, animals, slots, "", 0);
    }

    static Inventory build(PlatformCompatInterface platform, Lang lang, Player player, List<Stable.Stored> animals, int slots, String search, int requested) {
        return build(platform, lang, player, animals, slots, search, requested, StablePage.Sort.OLDEST);
    }

    static Inventory build(PlatformCompatInterface platform, Lang lang, Player player, List<Stable.Stored> animals, int slots, String search, int requested, StablePage.Sort sort) {
        StableMenu holder = new StableMenu();
        holder.page = StablePage.of(animals, search, requested, sort, StablePage.SIZE, type -> label(lang, player, type));
        StablePage page = holder.page;
        Inventory inventory = platform.createInventory(holder, 54, lang.component(player, "menu-page-title", "page", Integer.toString(page.number() + 1), "pages", Integer.toString(page.pages())));
        holder.inventory = inventory;
        DateTimeFormatter date = DateTimeFormatter.ofPattern("dd.MM. HH:mm").withZone(ZoneId.systemDefault());
        for (int i = 0; i < page.animals().size(); i++) {
            Stable.Stored animal = page.animals().get(i);
            ItemStack item = new ItemStack(icon(animal.type()));
            String type = label(lang, player, animal.type());
            platform.editMeta(item, meta -> {
                platform.displayName(meta, lang.component(player, "menu-name", "name", name(lang, player, animal)).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE));
                platform.lore(meta, lang.lines(player, "menu-lore", "type", type, "date", date.format(Instant.ofEpochMilli(animal.storedAt()))).stream()
                        .map(line -> line.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE)).toList());
            });
            inventory.setItem(i, item);
        }
        if (page.number() > 0) inventory.setItem(45, button(platform, lang, player, Material.ARROW, "menu-previous"));
        if (page.number() + 1 < page.pages()) inventory.setItem(53, button(platform, lang, player, Material.ARROW, "menu-next"));
        inventory.setItem(49, button(platform, lang, player, Material.BOOK, "menu-summary", "count", Integer.toString(animals.size()),
                "max", Integer.toString(slots), "matches", Integer.toString(page.matches())));
        if (!page.search().isEmpty()) inventory.setItem(48, button(platform, lang, player, Material.MILK_BUCKET, "menu-clear", "search", page.search()));
        inventory.setItem(50, button(platform, lang, player, Material.HOPPER, page.sort().key()));
        if (page.animals().isEmpty()) inventory.setItem(22, button(platform, lang, player, Material.BARRIER, "menu-no-matches"));
        return inventory;
    }

    static void controls(PaddockPlugin plugin, Player player, Inventory inventory) {
        StableMenu menu = (StableMenu) inventory.getHolder();
        var horse = plugin.target(player);
        var platform = plugin.core().compat().platform();
        menu.target = horse == null ? null : horse.getUniqueId();
        inventory.setItem(46, button(platform, plugin.lang(), player, Material.COMPASS, "hub-menu"));
        inventory.setItem(47, horse == null ? hinted(platform, plugin.lang(), player, Material.SADDLE, "store-target", "store-target-hint")
                : button(platform, plugin.lang(), player, Material.SADDLE, "store-animal", "name", AnimalFacts.name(horse)));
        if (plugin.canTrain(player)) inventory.setItem(51, button(platform, plugin.lang(), player, Material.HAY_BLOCK, Feature.TRAINING.label()));
        inventory.setItem(ANIMAL, horse == null ? hinted(platform, plugin.lang(), player, Material.NAME_TAG, "animal-none", "animal-none-hint")
                : button(platform, plugin.lang(), player, Material.NAME_TAG, "animal-manage", "name", plugin.name(player, horse)));
        if (plugin.canCall(player)) inventory.setItem(WHISTLE, button(platform, plugin.lang(), player, Material.GOAT_HORN, "whistle"));
        if (plugin.herdBook() != null && plugin.herdBook().enabled()) inventory.setItem(HERD, button(platform, plugin.lang(), player, Material.LEAD, "vmenu-herd"));
        if (plugin.canRace(player)) inventory.setItem(RACES, button(platform, plugin.lang(), player, Material.GOLDEN_HORSE_ARMOR, "vmenu-races"));
        TradeOffers.Offer open = plugin.openOffer(player);
        menu.offer = open == null ? null : open.id().toString();
        if (open == null) return;
        ItemStack text = new ItemStack(Material.PAPER);
        platform.editMeta(text, meta -> platform.displayName(meta, net.kyori.adventure.text.Component.text(plugin.offerText(player, open)).decoration(TextDecoration.ITALIC, false)));
        inventory.setItem(OFFER, text);
        inventory.setItem(ACCEPT, button(platform, plugin.lang(), player, Material.LIME_DYE, "offer-accept"));
        inventory.setItem(DECLINE, button(platform, plugin.lang(), player, Material.RED_DYE, "offer-decline"));
    }

    private static ItemStack hinted(PlatformCompatInterface platform, Lang lang, Player player, Material material, String key, String hint) {
        ItemStack item = button(platform, lang, player, material, key);
        platform.editMeta(item, meta -> platform.lore(meta, List.of(net.kyori.adventure.text.Component.text(lang.plain(player, hint),
                net.kyori.adventure.text.format.NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false))));
        return item;
    }

    static ItemStack button(PlatformCompatInterface platform, Lang lang, Player player, Material material, String key, Object... values) {
        ItemStack item = new ItemStack(material);
        platform.editMeta(item, meta -> platform.displayName(meta, lang.component(player, key, values).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE)));
        return item;
    }

    /** Cancels all moves in the menu and summons on click. */
    static final class Clicks implements Listener {
        private final PaddockPlugin plugin;
        private final InventoryCompatInterface inventories;

        Clicks(PaddockPlugin plugin, InventoryCompatInterface inventories) { this.plugin = plugin; this.inventories = inventories; }

        @EventHandler
        public void onClick(InventoryClickEvent event) {
            if (!(inventories.top(event.getView()).getHolder() instanceof StableMenu menu)) return;
            event.setCancelled(true);
            if (event.getClickedInventory() != inventories.top(event.getView()) || event.getCurrentItem() == null) return;
            if (!(event.getWhoClicked() instanceof Player player) || !event.isLeftClick() && !event.isRightClick()) return;
            int slot = event.getSlot();
            String id = menu.page.animalId(slot);
            PaddockPlugin.nextTick(plugin, player, () -> {
                if (!player.isOnline() || inventories.top(player.getOpenInventory()) != menu.inventory) return;
                if (id != null) plugin.summonId(player, id);
                else if (slot == 46) plugin.openHub(player);
                else if (slot == 47 && menu.target == null) plugin.lang().send(player, "no-target");
                else if (slot == 47 && plugin.store(player, menu.target)) plugin.openStable(player, menu.page.search(), menu.page.number(), menu.page.sort());
                else if (slot == 51) plugin.training().open(player);
                else if (slot == 45 && menu.page.number() > 0) plugin.openStable(player, menu.page.search(), menu.page.number() - 1, menu.page.sort());
                else if (slot == 53 && menu.page.number() + 1 < menu.page.pages()) plugin.openStable(player, menu.page.search(), menu.page.number() + 1, menu.page.sort());
                else if (slot == 48 && !menu.page.search().isEmpty()) plugin.openStable(player, "", 0, menu.page.sort());
                else if (slot == 50) plugin.openStable(player, menu.page.search(), 0, menu.page.sort().next());
                else if (slot == ANIMAL && menu.target == null) plugin.lang().send(player, "no-target");
                else if (slot == ANIMAL) plugin.openAnimal(player, menu.target.toString());
                else if (slot == WHISTLE) { player.closeInventory(); plugin.call(player); }
                else if (slot == HERD) plugin.herdBook().open(player);
                else if (slot == RACES) plugin.raceTracker().open(player);
                else if (slot == ACCEPT && menu.offer != null) { player.closeInventory(); plugin.acceptAsked(player, menu.offer); }
                else if (slot == DECLINE && menu.offer != null) { player.closeInventory(); plugin.decline(player, menu.offer); }
            });
        }

        @EventHandler
        public void onDrag(InventoryDragEvent event) {
            if (inventories.top(event.getView()).getHolder() instanceof StableMenu) event.setCancelled(true);
        }
    }
}
