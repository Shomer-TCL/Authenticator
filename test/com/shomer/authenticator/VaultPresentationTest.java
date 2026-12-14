package com.shomer.authenticator;

import java.io.IOException;
import java.util.Collections;
import org.junit.Test;

import static org.junit.Assert.*;

public class VaultPresentationTest {
    @Test public void onlySuccessfulEmptyReadShowsEmptyState() {
        VaultPresentation found = VaultPresentation.reopen(Collections::emptyList);
        assertEquals(VaultPresentation.State.EMPTY, found.state);
        assertTrue(found.state.readable());
        assertFalse(found.state.recovery());

        VaultPresentation failed = VaultPresentation.reopen(() -> { throw new IOException("synthetic"); });
        assertEquals(VaultPresentation.State.UNREADABLE, failed.state);
        assertFalse(failed.state.readable());
        assertTrue(failed.state.recovery());
        assertTrue(failed.entries.isEmpty());
    }

    @Test public void explicitlyLockedReadDoesNotLookUnavailableOrEmpty() {
        VaultPresentation locked = VaultPresentation.reopen(() -> { throw new VaultPresentation.Locked(); });
        assertEquals(VaultPresentation.State.LOCKED, locked.state);
        assertFalse(locked.state.readable());
        assertTrue(locked.state.recovery());
        assertTrue(locked.entries.isEmpty());
    }

    @Test public void retryReReadsAndCanRestoreAccounts() {
        TotpEntry fixture = new TotpEntry("Synthetic account", "JBSWY3DPEHPK3PXP");
        VaultPresentation.Open opener = new VaultPresentation.Open() {
            private int attempts;

            @Override public java.util.List<TotpEntry> read() throws IOException {
                if (attempts++ == 0) throw new IOException("synthetic");
                return Collections.singletonList(fixture);
            }
        };
        assertEquals(VaultPresentation.State.UNREADABLE, VaultPresentation.reopen(opener).state);
        VaultPresentation retried = VaultPresentation.reopen(opener);
        assertEquals(VaultPresentation.State.ACCOUNTS, retried.state);
        assertSame(fixture, retried.entries.get(0));
    }

    @Test public void onlyFirstVerifiedLockCanAutomaticallyPrompt() {
        assertTrue(VaultPresentation.offerAutomaticUnlock(VaultPresentation.State.LOCKED, false, false));
        assertFalse(VaultPresentation.offerAutomaticUnlock(VaultPresentation.State.LOCKED, true, false));
        assertFalse(VaultPresentation.offerAutomaticUnlock(VaultPresentation.State.LOCKED, false, true));
        assertFalse(VaultPresentation.offerAutomaticUnlock(VaultPresentation.State.UNREADABLE, false, false));
        assertFalse(VaultPresentation.offerAutomaticUnlock(VaultPresentation.State.EMPTY, false, false));
    }
}
