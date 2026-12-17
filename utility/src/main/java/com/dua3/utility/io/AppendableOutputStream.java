package com.dua3.utility.io;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * A wrapper for {@link Appendable} that implements {@link OutputStream}.
 * <p>
 * <strong>Note:</strong> It is the responsibility of the caller to close the underlying {@link OutputStream}.
 */
public final class AppendableOutputStream extends OutputStream {
    private final Appendable app;

    /**
     * Create an instance that writes to the underlying {@link Appendable}.
     *
     * @param app hte {@code Appendable} to write to
     */
    public AppendableOutputStream(Appendable app) {
        this.app = app;
    }

    @Override
    public void write(int b) throws IOException {
        app.append((char) (b & 0xff));
    }

    @Override
    public void write(byte[] b, int off, int len) throws IOException {
        app.append(new String(b, off, len, StandardCharsets.ISO_8859_1));
    }
}
