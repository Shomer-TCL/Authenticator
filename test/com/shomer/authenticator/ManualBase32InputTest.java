package com.shomer.authenticator;

import org.junit.Test;
import static org.junit.Assert.*;

public class ManualBase32InputTest {
    @Test public void oneSymbolStillHasItsLegacySyntaxButCannotBeAddedManually() {
        assertTrue(Base32.isValid("A"));
        assertFalse(Base32.hasCompleteManualByte("A"));
        assertFalse(Base32.hasCompleteManualByte(" - A ="));
        assertTrue(Base32.hasCompleteManualByte(" - a-Z = "));
    }

    @Test public void emptyOrMalformedManualInputStillFails() {
        assertFalse(Base32.hasCompleteManualByte(null));
        assertFalse(Base32.hasCompleteManualByte(" - ="));
        assertFalse(Base32.hasCompleteManualByte("A0"));
    }
}
