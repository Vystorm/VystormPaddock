package at.esoren.vystormpaddock;

import java.util.function.BooleanSupplier;
import org.bukkit.entity.AbstractHorse;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityMountEvent;
import org.bukkit.event.entity.EntityTameEvent;
import org.bukkit.event.entity.PlayerLeashEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;

final class LiteMode implements Listener {
    static final String NOTICE = "Running in Lite mode. Install Vystorm Core for menus, settings and more: https://www.spigotmc.org/resources/vystorm-core.139848/";
    private final Claims claims;
    private final BooleanSupplier petsEnabled;

    LiteMode(Claims claims, BooleanSupplier petsEnabled) {
        this.claims = claims;
        this.petsEnabled = petsEnabled;
    }

    @EventHandler public void onJoin(PlayerJoinEvent event) {
        if (event.getPlayer().isOp()) event.getPlayer().sendMessage(NOTICE);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTame(EntityTameEvent event) {
        if (!(event.getEntity() instanceof AbstractHorse horse) || !(event.getOwner() instanceof Player player)
                || !player.hasPermission("vystormpaddock.use") || claims.claimed(horse)) return;
        if (petsEnabled.getAsBoolean() && Claims.petsType(horse)) return;
        claims.claim(horse, player);
        player.sendMessage("You claimed this animal.");
    }

    private void protect(Cancellable event, Entity animal, Entity actor) {
        if (animal instanceof AbstractHorse && actor instanceof Player player && (!claims.allowed(animal, player) || claims.ridingOnly(animal, player) && !(event instanceof EntityMountEvent))) {
            event.setCancelled(true);
            player.sendMessage("This animal belongs to another player.");
        }
    }

    @EventHandler(ignoreCancelled = true) public void onMount(EntityMountEvent event) {
        protect(event, event.getMount(), event.getEntity());
    }

    @EventHandler(ignoreCancelled = true) public void onInteract(PlayerInteractEntityEvent event) {
        if (event.getRightClicked() instanceof AbstractHorse horse && claims.ridingOnly(horse, event.getPlayer()) && claims.allowed(horse, event.getPlayer())
                && !event.getPlayer().isSneaking() && event.getPlayer().getInventory().getItem(event.getHand()).getType().isAir()) return;
        protect(event, event.getRightClicked(), event.getPlayer());
    }

    @EventHandler(ignoreCancelled = true) public void onInventory(org.bukkit.event.inventory.InventoryOpenEvent event) {
        protect(event, event.getInventory().getHolder() instanceof AbstractHorse horse ? horse : null, event.getPlayer());
    }

    @EventHandler(ignoreCancelled = true) public void onLeash(PlayerLeashEntityEvent event) {
        protect(event, event.getEntity(), event.getPlayer());
    }

    @EventHandler(ignoreCancelled = true) public void onDamage(EntityDamageByEntityEvent event) {
        Entity attacker = event.getDamager();
        if (attacker instanceof Projectile projectile && projectile.getShooter() instanceof Player shooter) attacker = shooter;
        protect(event, event.getEntity(), attacker);
    }
}
