package at.esoren.vystormpaddock;

import Vystorm.vystorm_core.offer.OffersInterface;
import Vystorm.vystorm_core.offer.RegionMembers;
import java.util.UUID;
import org.bukkit.Location;

/**
 * Members of a plot or protected area (Vystorm Estates, Vystorm Protect) may use what the owner of that area keeps
 * there. Asked live through Core's {@link RegionMembers}: nothing is stored, so whoever leaves the area loses the access
 * at once.
 *
 * <p>The only class that names Core 0.88.2 types; loaded only after the caller asked CoreApi.has(..), never before: with an older Core even loading this class fails.
 */
final class RegionTrustLink implements RegionTrust {
    private final OffersInterface offers;

    RegionTrustLink(OffersInterface offers) { this.offers = offers; }

    @Override public boolean trusts(Location at, UUID holder, UUID visitor) {
        return RegionMembers.trusts(offers.all(RegionMembers.CONTRACT), at, holder, visitor);
    }
}
