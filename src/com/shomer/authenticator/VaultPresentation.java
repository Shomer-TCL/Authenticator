package com.shomer.authenticator;

import java.io.IOException;
import java.util.Collections;
import java.util.List;

/** A failed or locked read never becomes the UI's successfully empty vault. */
final class VaultPresentation {
    enum State {
        CHECKING, LOCKED, UNREADABLE, EMPTY, ACCOUNTS;

        boolean readable() { return this == EMPTY || this == ACCOUNTS; }
        boolean recovery() { return this == LOCKED || this == UNREADABLE; }
    }

    static final class Locked extends IOException {
        Locked() { super("Vault is locked"); }
    }

    interface Open {
        List<TotpEntry> read() throws Exception;
    }

    final State state;
    final List<TotpEntry> entries;

    private VaultPresentation(State state, List<TotpEntry> entries) {
        this.state = state;
        this.entries = entries;
    }

    static VaultPresentation reopen(Open open) {
        try {
            List<TotpEntry> entries = open.read();
            return new VaultPresentation(entries.isEmpty() ? State.EMPTY : State.ACCOUNTS, entries);
        } catch (Locked e) {
            return new VaultPresentation(State.LOCKED, Collections.emptyList());
        } catch (Exception e) {
            return new VaultPresentation(State.UNREADABLE, Collections.emptyList());
        }
    }

    static boolean offerAutomaticUnlock(State state, boolean pending, boolean offered) {
        return state == State.LOCKED && !pending && !offered;
    }
}
