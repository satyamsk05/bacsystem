package com.smsforwarder.app.util;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

public class BoundedInputStreamTest {

    @Test
    public void slicesAndRejoinsExactBytes() throws IOException {
        byte[] source = new byte[1024 * 10 + 37];
        for (int i = 0; i < source.length; i++) {
            source[i] = (byte) ((i * 31 + 17) & 0xFF);
        }

        long chunkSize = 4096;
        int totalParts = (int) ((source.length + chunkSize - 1) / chunkSize);
        assertEquals(3, totalParts);

        ByteArrayOutputStream rejoined = new ByteArrayOutputStream();
        for (int part = 1; part <= totalParts; part++) {
            long offset = (part - 1) * chunkSize;
            long len = Math.min(chunkSize, source.length - offset);
            try (BoundedInputStream in = new BoundedInputStream(
                    new ByteArrayInputStream(source), offset, len)) {
                byte[] buf = new byte[1024];
                ByteArrayOutputStream chunkOut = new ByteArrayOutputStream();
                int r;
                while ((r = in.read(buf)) != -1) {
                    chunkOut.write(buf, 0, r);
                }
                assertEquals(len, chunkOut.size());
                byte[] expected = Arrays.copyOfRange(source, (int) offset, (int) (offset + len));
                assertArrayEquals(expected, chunkOut.toByteArray());
                rejoined.write(chunkOut.toByteArray());
            }
        }
        assertArrayEquals(source, rejoined.toByteArray());
    }
}
