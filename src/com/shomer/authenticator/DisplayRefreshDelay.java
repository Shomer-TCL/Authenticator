package com.shomer.authenticator;

final class DisplayRefreshDelay {
    private DisplayRefreshDelay() {}

    // Realign on each tick. If rendering straddled a boundary, refresh once promptly.
    static long afterRender(long startedAt, long finishedAt) {
        if (second(startedAt) != second(finishedAt)) return 1L;
        long remainder = finishedAt % 1000L;
        return 1000L - (remainder < 0L ? remainder + 1000L : remainder);
    }

    private static long second(long at) {
        return at / 1000L - (at % 1000L < 0L ? 1L : 0L);
    }
}
