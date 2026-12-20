package com.shomer.authenticator;

import java.text.Normalizer;
import java.util.Locale;
import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class AccountBadgeTest {
    @Test public void visuallyEquivalentAccentEncodingsKeepTheirAccent() {
        String decomposed = "équipe";
        String precomposed = "équipe";
        assertEquals("É", AccountBadge.firstLetter(precomposed, Locale.FRENCH));
        assertEquals("É", Normalizer.normalize(
                AccountBadge.firstLetter(decomposed, Locale.FRENCH), Normalizer.Form.NFC));
        assertEquals("équipe", decomposed);
    }

    @Test public void emptyAndOrdinaryLabelsPreserveTheirExistingBadgeBehavior() {
        assertEquals("?", AccountBadge.firstLetter("", Locale.US));
        assertEquals("B", AccountBadge.firstLetter("business", Locale.US));
        assertEquals("İ", AccountBadge.firstLetter("istanbul", new Locale("tr")));
    }
}
