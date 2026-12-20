package com.shomer.authenticator;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

final class PlainExportOutput {
    private PlainExportOutput() {}

    /** Use and close the already selected destination without changing the existing wire bytes. */
    static void write(OutputStream destination, String json) throws IOException {
        try (OutputStream stream = destination) {
            if (stream == null) throw new IOException("No output stream");
            stream.write(json.getBytes(StandardCharsets.UTF_8));
        }
    }
}
