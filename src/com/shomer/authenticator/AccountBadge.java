package com.shomer.authenticator;

import java.text.BreakIterator;
import java.util.Locale;

final class AccountBadge {
    private AccountBadge() {}

    static String firstLetter(String displayName, Locale locale) {
        if (displayName.isEmpty()) return "?";
        BreakIterator characters = BreakIterator.getCharacterInstance(locale);
        characters.setText(displayName);
        characters.first();
        int end = characters.next();
        return end == BreakIterator.DONE ? "?" : displayName.substring(0, end).toUpperCase(locale);
    }
}
