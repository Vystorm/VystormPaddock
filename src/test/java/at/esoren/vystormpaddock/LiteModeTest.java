package at.esoren.vystormpaddock;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import org.bukkit.entity.Horse;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityMountEvent;
import org.bukkit.event.entity.EntityTameEvent;
import org.junit.jupiter.api.Test;

class LiteModeTest {
    @Test void selectsFullModeFromNumericCoreVersion() {
        assertFalse(PaddockBootstrap.supported("0.9.9"));
        assertFalse(PaddockBootstrap.supported("0.64.99"));
        assertFalse(PaddockBootstrap.supported("unknown"));
        assertTrue(PaddockBootstrap.supported("0.65.0"));
        assertTrue(PaddockBootstrap.supported("0.79.0-Vystorm-Core-26.2"));
        assertTrue(PaddockBootstrap.supported("1.0"));
    }

    @Test void onlyOperatorsSeeTheJoinNotice() {
        var lite = new LiteMode(mock(Claims.class), () -> false);
        var event = mock(org.bukkit.event.player.PlayerJoinEvent.class);
        Player player = mock(Player.class);
        when(event.getPlayer()).thenReturn(player);
        lite.onJoin(event);
        verify(player, never()).sendMessage(anyString());
        when(player.isOp()).thenReturn(true);
        lite.onJoin(event);
        verify(player).sendMessage(LiteMode.NOTICE);
    }

    @Test void claimsOnTamingAndChecksRiderAccess() {
        Claims claims = mock(Claims.class);
        var lite = new LiteMode(claims, () -> false);
        Horse horse = mock(Horse.class);
        Player player = mock(Player.class);
        when(player.hasPermission("vystormpaddock.use")).thenReturn(true);
        lite.onTame(new EntityTameEvent(horse, player));
        verify(claims).claim(horse, player);
        var mount = new EntityMountEvent(player, horse);
        lite.onMount(mount);
        assertTrue(mount.isCancelled());
        when(claims.allowed(horse, player)).thenReturn(true);
        var allowed = new EntityMountEvent(player, horse);
        lite.onMount(allowed);
        assertFalse(allowed.isCancelled());
    }
}
