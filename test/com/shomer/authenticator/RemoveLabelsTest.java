package com.shomer.authenticator;

import org.junit.Test;
import static org.junit.Assert.*;

public class RemoveLabelsTest {
    private static String[] labels(String... names) {
        return RemoveLabels.disambiguate(names, (name, n, total) -> name + " (" + n + " of " + total + ")");
    }

    @Test public void onlyExactDuplicatesGetOrdinalsInSnapshotOrder() {
        String[] input = {"Alpha", "Beta", "Alpha", "alpha"};
        assertArrayEquals(new String[]{"Alpha (1 of 2)", "Beta", "Alpha (2 of 2)", "alpha"}, labels(input));
        assertArrayEquals(new String[]{"Alpha", "Beta", "Alpha", "alpha"}, input);
    }

    @Test public void generatedLabelsDoNotOverwriteLiteralOrdinalNames() {
        assertArrayEquals(new String[]{"Name (1 of 2) ·", "Name (1 of 2)", "Name (2 of 2)"},
                labels("Name", "Name (1 of 2)", "Name"));
    }

    @Test public void emptyAndUniqueInputsDoNotRequireAnOrdinal() {
        assertArrayEquals(new String[0], labels());
        assertArrayEquals(new String[]{"", "Other"}, labels("", "Other"));
    }
}
