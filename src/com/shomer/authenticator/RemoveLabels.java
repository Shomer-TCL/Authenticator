package com.shomer.authenticator;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Compare and label only the displayed names; checkbox positions still own the original entries. */
final class RemoveLabels {
    interface Ordinal {
        String format(String name, int position, int count);
    }

    private RemoveLabels() {}

    static String[] disambiguate(String[] names, Ordinal ordinal) {
        String[] labels = names.clone();
        Map<String, Integer> totals = new HashMap<>();
        Map<String, Integer> seen = new HashMap<>();
        Set<String> reserved = new HashSet<>(Arrays.asList(names));
        for (String name : names) {
            Integer count = totals.get(name);
            totals.put(name, count == null ? 1 : count + 1);
        }
        for (int i = 0; i < names.length; i++) {
            String name = names[i];
            int total = totals.get(name);
            if (total < 2) continue;
            Integer previous = seen.get(name);
            int position = previous == null ? 1 : previous + 1;
            seen.put(name, position);
            String label = ordinal.format(name == null ? "" : name, position, total);
            // A literal name might already look like the generated ordinal.
            while (!reserved.add(label)) label += " ·";
            labels[i] = label;
        }
        return labels;
    }
}
