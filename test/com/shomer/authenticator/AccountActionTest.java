package com.shomer.authenticator;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class AccountActionTest {
    @Test public void orphanAndDifferentDeviceCannotOpenOrCopy() {
        AccountPress<Object> press = new AccountPress<>();
        Object card = new Object();
        assertFalse(press.release(card, 23, 1, 10, 4, 50, false));
        assertFalse(press.hold(card, 23, 1, 10, 4, 50, false));
        press.arm(card, 23, 1, 10, 4, 50, false);
        assertFalse(press.release(card, 23, 2, 10, 4, 50, false));
        assertFalse(press.release(card, 23, 1, 11, 4, 50, false));
        assertTrue(press.release(card, 23, 1, 10, 4, 50, false));
        assertFalse(press.release(card, 23, 1, 10, 4, 50, false));
    }

    @Test public void changingCardsOrLeavingTheWindowCancelsTheAction() {
        AccountPress<Object> press = new AccountPress<>();
        Object original = new Object();
        Object other = new Object();
        press.arm(original, 23, 1, 10, 4, 50, false);
        assertFalse(press.hold(other, 23, 1, 10, 4, 50, false));
        assertFalse(press.release(original, 23, 1, 10, 4, 50, false));
        press.arm(original, 23, 1, 10, 4, 60, false);
        press.reset();
        assertFalse(press.release(original, 23, 1, 10, 4, 60, false));
    }

    @Test public void holdCopiesOnceAndItsReleaseDoesNotOpen() {
        AccountPress<Object> press = new AccountPress<>();
        Object card = new Object();
        press.arm(card, 23, 1, 10, 4, 50, false);
        assertTrue(press.hold(card, 23, 1, 10, 4, 50, false));
        assertFalse(press.hold(card, 23, 1, 10, 4, 50, false));
        assertFalse(press.release(card, 23, 1, 10, 4, 50, false));
    }

    @Test public void sameNamedReplacementsReorderingAndAddedRowsInvalidateRemovePrompt() {
        TotpEntry a = new TotpEntry("Same label", "mock A");
        TotpEntry b = new TotpEntry("Same label", "mock B");
        List<TotpEntry> shown = Arrays.asList(a, b);
        boolean[] checked = {true, false};
        assertNull(VaultRemoval.retainedIfUnchanged(shown, Arrays.asList(b, a), checked));
        assertNull(VaultRemoval.retainedIfUnchanged(shown,
                Arrays.asList(new TotpEntry(a.name, "mock C"), b), checked));
        assertNull(VaultRemoval.retainedIfUnchanged(shown, Arrays.asList(a, b, a), checked));
        List<TotpEntry> unchanged = Arrays.asList(new TotpEntry(a.name, a.seed), new TotpEntry(b.name, b.seed));
        List<TotpEntry> retained = VaultRemoval.retainedIfUnchanged(shown, unchanged, checked);
        assertEquals(1, retained.size());
        assertSame(unchanged.get(1), retained.get(0));
    }
}
