package at.esoren.vystormpaddock;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class MsgTest {
    @Test void givenARefusal_whenMade_thenItCarriesTheKeyAndItsPlaceholderPairs() {
        Msg msg = new Msg(false, "not-yours", "owner", "Ann");
        assertFalse(msg.ok());
        assertEquals("not-yours", msg.key());
        assertArrayEquals(new Object[]{"owner", "Ann"}, msg.args());
    }

    @Test void givenASuccessWithoutPlaceholders_whenMade_thenItsArgumentsAreEmpty() {
        Msg msg = new Msg(true, "trusted");
        assertTrue(msg.ok());
        assertEquals(0, msg.args().length);
    }
}
