package at.esoren.vystormpaddock;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.*;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;

class RegionTrustTest {
    @Test void areaMembersUseTheOwnersAnimalsWhileTheyStandInHisArea() {
        Plugin plugin = mock(Plugin.class);
        when(plugin.getName()).thenReturn("VystormPaddock");
        when(plugin.namespace()).thenReturn("vystormpaddock");
        Claims claims = new Claims(plugin);
        UUID owner = UUID.randomUUID(), member = UUID.randomUUID();
        Entity horse = mock(Entity.class);
        var data = mock(PersistentDataContainer.class);
        when(horse.getPersistentDataContainer()).thenReturn(data);
        when(data.get(argThat(key -> key != null && key.getKey().equals("owner")), eq(PersistentDataType.STRING))).thenReturn(owner.toString());
        Location inside = new Location(null, 1, 64, 1), outside = new Location(null, 50, 64, 1);
        when(horse.getLocation()).thenReturn(inside);
        Player player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(member);
        assertFalse(claims.allowed(horse, player), "older Core: no area members");
        Set<UUID> members = new HashSet<>(Set.of(member));
        claims.regions = (at, holder, visitor) -> at == inside && holder.equals(owner) && members.contains(visitor);
        assertTrue(claims.allowed(horse, player));
        when(horse.getLocation()).thenReturn(outside);
        assertFalse(claims.allowed(horse, player), "outside the area");
        when(horse.getLocation()).thenReturn(inside);
        claims.regionMembers(false);
        assertFalse(claims.allowed(horse, player), "switched off");
        claims.regionMembers(true);
        members.clear();
        assertFalse(claims.allowed(horse, player), "removed from the area");
    }
}
