package com.shomer.authenticator;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

final class VaultRemoval {
    private VaultRemoval() {}

    /** Null means the prompt is stale. Do not infer a match from names or positions alone. */
    static List<TotpEntry> retainedIfUnchanged(List<TotpEntry> shown, List<TotpEntry> live,
                                               boolean[] checked) {
        if (shown.size() != live.size() || shown.size() != checked.length) return null;
        List<TotpEntry> retained = new ArrayList<>();
        for (int i = 0; i < live.size(); i++) {
            TotpEntry expected = shown.get(i);
            TotpEntry actual = live.get(i);
            if (!Objects.equals(expected.name, actual.name) || !Objects.equals(expected.seed, actual.seed)) {
                return null;
            }
            if (!checked[i]) retained.add(actual);
        }
        return retained;
    }
}
