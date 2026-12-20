package com.shomer.authenticator;

import java.util.Locale;
import org.junit.Test;
import static org.junit.Assert.*;

public class Base32LocaleTest {
    @Test public void asciiBase32CaseDoesNotDependOnPhoneLanguage() {
        Locale original = Locale.getDefault();
        try {
            Locale.setDefault(Locale.US);
            byte[] baseline = Base32.decode("ia");
            assertEquals(1, baseline.length);
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            assertTrue(Base32.isValid("ia"));
            assertTrue(Base32.hasCompleteManualByte("i-a"));
            assertArrayEquals(baseline, Base32.decode("ia"));
            assertArrayEquals(baseline, Base32.decode("IA"));
            assertFalse(Base32.hasCompleteManualByte("i"));
        } finally {
            Locale.setDefault(original);
        }
    }
}
