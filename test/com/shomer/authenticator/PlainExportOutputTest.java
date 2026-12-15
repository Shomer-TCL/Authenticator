package com.shomer.authenticator;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import org.junit.Test;
import static org.junit.Assert.*;

public class PlainExportOutputTest {
    @Test public void failedWriteClosesTheOriginalDestinationExactlyOnce() {
        IOException failure = new IOException("Synthetic write failure");
        int[] writesAndCloses = {0, 0};
        OutputStream fake = new OutputStream() {
            @Override public void write(int value) throws IOException {
                writesAndCloses[0]++;
                throw failure;
            }
            @Override public void close() { writesAndCloses[1]++; }
        };
        try {
            PlainExportOutput.write(fake, "fixture");
            fail("Expected original write failure");
        } catch (IOException seen) {
            assertSame(failure, seen);
        }
        assertArrayEquals(new int[] {1, 1}, writesAndCloses);
    }

    @Test public void successWritesIdenticalUtf8AndCloses() throws IOException {
        String fixture = "label: café";
        int[] closes = {0};
        ByteArrayOutputStream fake = new ByteArrayOutputStream() {
            @Override public void close() { closes[0]++; }
        };
        PlainExportOutput.write(fake, fixture);
        assertArrayEquals(fixture.getBytes(StandardCharsets.UTF_8), fake.toByteArray());
        assertEquals(1, closes[0]);
    }

    @Test public void missingDestinationReportsIoError() {
        try {
            PlainExportOutput.write(null, "fixture");
            fail("Expected missing output stream");
        } catch (IOException seen) {
            assertEquals("No output stream", seen.getMessage());
        }
    }
}
