package com.shomer.authenticator;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class DisplayRefreshDelayTest {
    @Test public void schedulesTheNextWallClockSecondFromRenderCompletion() {
        assertEquals(1000L, DisplayRefreshDelay.afterRender(20_000L, 20_000L));
        assertEquals(250L, DisplayRefreshDelay.afterRender(20_600L, 20_750L));
        assertEquals(1L, DisplayRefreshDelay.afterRender(20_600L, 20_999L));
    }

    @Test public void rechecksPromptlyWhenRenderSpansAClockBoundary() {
        assertEquals(1L, DisplayRefreshDelay.afterRender(20_990L, 21_002L));
        assertEquals(1L, DisplayRefreshDelay.afterRender(21_002L, 20_997L));
        assertEquals(984L, DisplayRefreshDelay.afterRender(21_002L, 21_016L));
    }
}
