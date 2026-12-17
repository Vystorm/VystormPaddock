package at.esoren.vystormpaddock;

import java.io.IOException;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;

import org.bukkit.entity.AbstractHorse;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

/** Selling animals in Paddock: offers between players, prices, acceptance with the economy, declines, and offers that lapse when an animal changes. Runs on the seller's or buyer's thread (Folia: their region). */
final class PaddockTrade {
    private final PaddockPlugin plugin;

    PaddockTrade(PaddockPlugin plugin) { this.plugin = plugin; }

    boolean tradeEnabled() { return PaddockPlugin.on(plugin, Feature.TRADE) && plugin.getConfig().getBoolean(Feature.TRADE.path, true); }

    boolean hasEconomy() { return economy() != null; }

    Vystorm.vystorm_core._integrations.vault.VaultInterface economy() {
        try { var vault = plugin.core.vault(); return vault != null && vault.isEconomyAvailable() ? vault : null; }
        catch (RuntimeException | LinkageError none) { return null; }
    }

    /** {@code /paddock offer <player> [price]}: offers the animal you look at or ride to another player. */
    void offer(Player seller, String buyerName, String priceText) {
        if (!plugin.tradeEnabled()) { plugin.lang.send(seller, "feature-off"); return; }
        AbstractHorse horse = PaddockPlugin.ownTarget(plugin, seller);
        if (horse != null) plugin.tell(seller, offer(seller, horse, buyerName, priceText));
    }

    /** {@code /paddock offer} on a given animal (the command's looked-at animal, or the menu's). */
    Msg offer(Player seller, AbstractHorse horse, String buyerName, String priceText) {
        if (!plugin.tradeEnabled()) return new Msg(false, "feature-off");
        if (!seller.getUniqueId().equals(plugin.claims.owner(horse))) return new Msg(false, "trade.not-owner");
        Player buyer = buyerName == null ? null : Bukkit.getPlayerExact(buyerName);
        if (buyer == null || !seller.canSee(buyer)) return new Msg(false, "trade.buyer-offline", "player", buyerName == null ? "?" : buyerName);
        if (Claims.pet(horse)) return new Msg(false, "pet-managed");
        if (!buyer.hasPermission("vystormpaddock.trade")) return new Msg(false, "trade-permission", "player", buyer.getName());
        if (buyer.equals(seller)) return new Msg(false, "trade.self");
        if (!buyer.hasPermission("vystormpaddock.use")) return new Msg(false, "trade.buyer-no-permission", "player", buyer.getName());
        Double price = TradeOffers.price(priceText);
        if (price == null) return new Msg(false, "trade.bad-price");
        var economy = economy();
        if (price > 0 && economy == null) return new Msg(false, "trade.no-economy");
        int seconds = Math.clamp(plugin.getConfig().getInt("trade.offer-seconds", 120), 15, 3600);
        var offer = new TradeOffers.Offer(seller.getUniqueId(), seller.getName(), buyer.getUniqueId(), horse.getUniqueId(), AnimalFacts.name(horse), price,
                System.currentTimeMillis() + seconds * 1000L);
        plugin.offers.put(offer);
        String shown = price > 0 ? economy.format(price) : plugin.lang.plain(buyer, "trade.free");
        plugin.core.compat().platform().sendMessage(buyer, plugin.lang.component(buyer, "trade.incoming", "player", seller.getName(), "name", plugin.name(buyer, horse),
                "type", StableMenu.label(plugin.lang, buyer, horse.getType().name()), "price", shown, "seconds", seconds)
                .append(net.kyori.adventure.text.Component.space())
                .append(plugin.lang.component(buyer, "trade.accept-button").clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand("/paddock accept " + offer.id())))
                .append(net.kyori.adventure.text.Component.space())
                .append(plugin.lang.component(buyer, "trade.decline-button").clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand("/paddock decline " + offer.id()))));
        return new Msg(true, "trade.offered", "name", plugin.name(seller, horse), "player", buyer.getName(), "price", price > 0 ? economy.format(price) : plugin.lang.plain(seller, "trade.free"));
    }

    /** The open offer a player may answer in the stable menu, else null. */
    TradeOffers.Offer openOffer(Player buyer) {
        return plugin.tradeEnabled() && buyer.hasPermission("vystormpaddock.trade") ? plugin.offers.peek(buyer.getUniqueId(), System.currentTimeMillis()).orElse(null) : null;
    }

    /** "Alex offers you Comet (Horse) for $50", for the menus. */
    String offerText(Player buyer, TradeOffers.Offer offer) {
        return plugin.lang.plain(buyer, "offer-from", "player", offer.sellerName(), "name", offer.animalName(), "price", priceText(buyer, offer.price()));
    }

    String priceText(Player viewer, double price) {
        var economy = price > 0 ? economy() : null;
        return price <= 0 ? plugin.lang.plain(viewer, "trade.free") : economy == null ? String.valueOf(price) : economy.format(price);
    }

    /** Accept from a chest: asks first when it costs money. */
    void acceptAsked(Player buyer, String id) {
        TradeOffers.Offer offer = plugin.openOffer(buyer);
        String check = offer == null || !offer.id().toString().equals(id) ? null : plugin.buyCheck(buyer, offer);
        if (check == null) plugin.accept(buyer, id);
        else plugin.confirm(buyer, check, () -> accept(buyer, id));
    }

    /** The question before an offer that costs money is accepted; null for a gift (nothing to lose). */
    String buyCheck(Player buyer, TradeOffers.Offer offer) {
        return offer.price() <= 0 ? null : plugin.lang.plain(buyer, "offer-buy-check", "name", offer.animalName(), "price", priceText(buyer, offer.price()));
    }

    /** {@code /paddock accept}: takes the open offer, pays the price through Vault and moves the claim. */
    void accept(Player buyer) { plugin.accept(buyer, null); }

    void accept(Player buyer, String id) {
        if (!plugin.tradeEnabled()) { plugin.lang.send(buyer, "feature-off"); return; }
        if (!buyer.hasPermission("vystormpaddock.use") || !buyer.hasPermission("vystormpaddock.trade")) { plugin.lang.send(buyer, "denied"); return; }
        long now = System.currentTimeMillis();
        var open = plugin.offers.peek(buyer.getUniqueId(), now).filter(o -> id == null || o.id().toString().equals(id));
        if (open.isEmpty()) { plugin.lang.send(buyer, id == null ? "trade.none" : "offer-stale"); return; }
        TradeOffers.Offer offer = open.get();
        org.bukkit.entity.Entity entity = Bukkit.getEntity(offer.animal());
        if (!(entity instanceof AbstractHorse horse) || !horse.isValid() || !offer.seller().equals(plugin.claims.owner(horse))) { plugin.offers.take(buyer.getUniqueId(), now, id); plugin.lang.send(buyer, "trade.gone", "name", offer.animalName()); return; }
        if (Claims.pet(horse)) { plugin.offers.take(buyer.getUniqueId(), now, id); plugin.lang.send(buyer, "pet-managed"); return; }
        UUID paidSale = null;
        if (offer.price() > 0) {
            var economy = economy();
            if (economy == null) { plugin.lang.send(buyer, "trade.no-economy"); return; }
            var bound = economy.economySnapshot();
            if (!bound.has(buyer, offer.price())) { plugin.lang.send(buyer, "trade.too-poor", "price", bound.format(offer.price())); return; }
            if (plugin.payments == null) { plugin.lang.send(buyer, "failed"); return; }
            try {
                UUID ref = plugin.payments.prepare(buyer.getUniqueId(), offer.seller(), offer.animalName(), offer.price(), bound.economyName());
                if (plugin.offers.take(buyer.getUniqueId(), System.currentTimeMillis(), offer.id().toString()).isEmpty()) {
                    plugin.payments.remove(ref);
                    plugin.lang.send(buyer, "offer-stale");
                    return;
                }
                if (!bound.withdraw(buyer, offer.price()).successful()) {
                    plugin.offers.restore(offer);
                    plugin.payments.remove(ref);
                    plugin.lang.send(buyer, "trade.payment-failed");
                    return;
                }
                plugin.payments.review(ref, "pay seller for " + offer.animal());
                if (!bound.deposit(Bukkit.getOfflinePlayer(offer.seller()), offer.price()).successful()) {
                    plugin.payments.tradeRefund(ref);
                    plugin.payments.review(ref, "refund buyer for " + offer.animal());
                    if (!bound.deposit(buyer, offer.price()).successful()) {
                        plugin.payments.tradeRefund(ref);
                        plugin.lang.send(buyer, "payment-pending", "id", ref.toString());
                        plugin.getLogger().severe("Animal sale refund pending: " + ref);
                    } else {
                        plugin.offers.restore(offer);
                        plugin.payments.remove(ref);
                        plugin.lang.send(buyer, "trade.payment-failed");
                    }
                    return;
                }
                paidSale = ref;
            } catch (IOException failure) { PaddockPlugin.bets(plugin).paymentError(failure); plugin.lang.send(buyer, "failed"); return; }
        }
        horse.setOwner(buyer);
        plugin.claims.claim(horse, buyer);
        if (paidSale != null) {
            try { plugin.payments.remove(paidSale); } catch (IOException failure) { PaddockPlugin.bets(plugin).paymentError(failure); }
        }
        plugin.herdBook.forget(offer.seller(), horse.getUniqueId());
        plugin.herdBook.seen(horse);
        plugin.offers.take(buyer.getUniqueId(), now, offer.id().toString());
        invalidateOffers(horse.getUniqueId());
        String price = offer.price() > 0 && economy() != null ? economy().format(offer.price()) : plugin.lang.plain(buyer, "trade.free");
        plugin.lang.send(buyer, "trade.bought", "name", offer.animalName(), "player", offer.sellerName(), "price", price);
        Location at = horse.getLocation();
        plugin.core.compat().platform().sendMessage(buyer, plugin.lang.component(buyer, "trade-location", "world", at.getWorld().getName(), "place", AnimalFacts.coords(at))
                .clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand("/paddock herd track " + horse.getUniqueId())));
        Player seller = Bukkit.getPlayer(offer.seller());
        if (seller != null) plugin.lang.send(seller, "trade.sold", "name", offer.animalName(), "player", buyer.getName(), "price", price);
        else plugin.core.message().inbox().send(plugin.host, offer.seller(), "trade.sold-inbox", "name", offer.animalName(), "player", buyer.getName(), "price", price);
    }

    void invalidateOffers(UUID animal) {
        for (TradeOffers.Offer offer : plugin.offers.forgetAnimal(animal)) {
            if (offer.until() < System.currentTimeMillis()) continue;
            Player buyer = Bukkit.getPlayer(offer.buyer());
            if (buyer != null) plugin.lang.send(buyer, "trade.gone", "name", offer.animalName());
        }
    }

    void decline(Player buyer) { plugin.decline(buyer, null); }

    void decline(Player buyer, String id) {
        if (!plugin.tradeEnabled()) { plugin.lang.send(buyer, "feature-off"); return; }
        var open = plugin.offers.take(buyer.getUniqueId(), System.currentTimeMillis(), id);
        if (open.isEmpty()) { plugin.lang.send(buyer, id == null ? "trade.none" : "offer-stale"); return; }
        plugin.lang.send(buyer, "trade.declined", "name", open.get().animalName());
        Player seller = Bukkit.getPlayer(open.get().seller());
        if (seller != null) plugin.lang.send(seller, "trade.declined-seller", "name", open.get().animalName(), "player", buyer.getName());
    }

    /** The price for a chosen buyer; without an economy only a gift is possible, so nothing is asked. */
    void promptPrice(Player seller, String id, String buyer) {
        AbstractHorse horse = plugin.near(seller, id);
        if (horse == null) { plugin.lang.send(seller, "animal-too-far"); return; }
        if (!plugin.hasEconomy()) { sendOffer(seller, id, buyer, "0"); return; }
        PaddockPlugin.prompt(plugin, seller, plugin.lang.plain(seller, "animal-price", "name", plugin.name(seller, horse), "player", buyer), plugin.lang.plain(seller, "animal-price-hint"), "0",
                text -> sendOffer(seller, id, buyer, text));
    }

    void sendOffer(Player seller, String id, String buyer, String price) {
        AbstractHorse horse = plugin.near(seller, id);
        if (horse == null) plugin.lang.send(seller, "animal-too-far");
        else if (!seller.hasPermission("vystormpaddock.trade")) plugin.lang.send(seller, "denied");
        else plugin.tell(seller, offer(seller, horse, buyer, price));
    }}
