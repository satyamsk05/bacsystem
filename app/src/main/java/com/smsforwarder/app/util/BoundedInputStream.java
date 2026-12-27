package com.smsforwarder.app.util;

import java.io.IOException;
import java.io.InputStream;

/**
 * Streams a single contiguous byte slice [offset, offset + length) from an InputStream
 * without buffering the file in RAM or creating temporary files on disk.
 */
public final class BoundedInputStream extends InputStream {

    private final InputStream delegate;
    private long remaining;

    public BoundedInputStream(InputStream delegate, long offset, long length) throws IOException {
        if (delegate == null) {
            throw new IOException("Source stream is null");
        }
        this.delegate = delegate;
        this.remaining = Math.max(0L, length);
        skipFully(delegate, Math.max(0L, offset));
    }

    @Override
    public int read() throws IOException {
        if (remaining <= 0L) {
            return -1;
        }
        int b = delegate.read();
        if (b >= 0) {
            remaining--;
        }
        return b;
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
        if (remaining <= 0L) {
            return -1;
        }
        int toRead = (int) Math.min(len, remaining);
        int count = delegate.read(b, off, toRead);
        if (count > 0) {
            remaining -= count;
        }
        return count;
    }

    @Override
    public void close() throws IOException {
        delegate.close();
    }

    private static void skipFully(InputStream in, long bytesToSkip) throws IOException {
        long left = bytesToSkip;
        byte[] scratch = null;
        while (left > 0L) {
            long skipped = in.skip(left);
            if (skipped > 0L) {
                left -= skipped;
                continue;
            }
            if (scratch == null) {
                scratch = new byte[8192];
            }
            int read = in.read(scratch, 0, (int) Math.min(scratch.length, left));
            if (read < 0) {
                throw new IOException("Unexpected end of stream while seeking to chunk offset");
            }
            left -= read;
        }
    }
}
