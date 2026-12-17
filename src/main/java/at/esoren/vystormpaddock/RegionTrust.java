package at.esoren.vystormpaddock;

import java.util.UUID;
import org.bukkit.Location;

/** Whether {@code visitor} belongs to an area at {@code at} that {@code holder} owns. */
interface RegionTrust {
    RegionTrust NONE = (at, holder, visitor) -> false;

    boolean trusts(Location at, UUID holder, UUID visitor);
}
