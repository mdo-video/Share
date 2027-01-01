package com.mdovideo.share;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;
import java.util.zip.*;

/** A bounded-memory, lossless archive streamed to a native browser download. */
final class WebZip {
    @FunctionalInterface interface Input { InputStream open() throws IOException; }
    static final class Item {
        final String name;
        final long size;
        final Input input;
        Item(String name, long size, Input input) {
            this.name = name;
            this.size = size;
            this.input = input;
        }
    }

    private static String uniqueName(String original, Set<String> used) {
        // Flat archive: no absolute paths, traversal, backslashes or control characters.
        String base = Normalizer.normalize(original, Normalizer.Form.NFC)
                .replaceAll("[\\p{Cntrl}\\p{Cf}<>:\"/\\\\|?*]", "_")
                .trim().replaceAll("[. ]+$", "");
        if (base.isEmpty() || base.equals(".") || base.equals("..")) base = "file";
        int dot = base.lastIndexOf('.');
        String stem = dot > 0 ? base.substring(0, dot) : base;
        String ext = dot > 0 ? base.substring(dot) : "";
        // Avoid reserved DOS device names when a ZIP is also opened on Windows.
        if (stem.matches("(?i)CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9]")) {
            stem = "_" + stem;
            base = stem + ext;
        }
        String candidate = base;
        for (int n = 2; !used.add(candidate.toLowerCase(Locale.ROOT)); n++) {
            candidate = stem + " (" + n + ")" + ext;
        }
        return candidate;
    }

    static void write(OutputStream destination, List<Item> items, BooleanSupplier active) throws IOException {
        write(destination, items, active, ignored -> {});
    }

    /** Progress reports original bytes consumed, not the ZIP framing overhead. */
    static void write(OutputStream destination, List<Item> items, BooleanSupplier active, LongConsumer progress) throws IOException {
        long sent = 0;
        Set<String> names = new HashSet<>();
        byte[] buffer = new byte[256 * 1024];
        // DEFLATE level 0 preserves bytes without wasting CPU on already compressed media.
        // ZipOutputStream emits ZIP64 records automatically for large entries/archives.
        try (ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(destination, 64 * 1024))) {
            zip.setLevel(Deflater.NO_COMPRESSION);
            for (Item item : items) {
                if (!active.getAsBoolean()) throw new IOException("Session closed");
                if (item.size < 0) throw new IOException("Invalid file length");
                try (InputStream input = item.input.open()) {
                    if (input == null) throw new IOException("Missing file");
                    zip.putNextEntry(new ZipEntry(uniqueName(item.name, names)));
                    long remaining = item.size;
                    while (remaining > 0) {
                        if (!active.getAsBoolean()) throw new IOException("Session closed");
                        int n = input.read(buffer, 0, (int) Math.min(remaining, buffer.length));
                        if (n <= 0) throw new EOFException("File shortened or unreadable");
                        zip.write(buffer, 0, n);
                        remaining -= n;
                        sent += n;
                        progress.accept(sent);
                    }
                    if (input.read() != -1) throw new IOException("File length changed");
                    zip.closeEntry();
                }
            }
            if (!active.getAsBoolean()) throw new IOException("Session closed");
            zip.finish();
        }
    }

    /** HTTP/1.1 framing. A failed ZIP must never receive the terminal chunk. */
    static final class ChunkedOutput extends OutputStream {
        private final OutputStream out;
        ChunkedOutput(OutputStream out) { this.out = out; }
        @Override public void write(int b) throws IOException {
            write(new byte[]{(byte) b}, 0, 1);
        }
        @Override public void write(byte[] b, int offset, int len) throws IOException {
            if (len == 0) return;
            out.write((Integer.toHexString(len) + "\r\n").getBytes(StandardCharsets.US_ASCII));
            out.write(b, offset, len);
            out.write('\r');
            out.write('\n');
        }
        @Override public void flush() throws IOException { out.flush(); }
        @Override public void close() throws IOException { out.flush(); }
        void finish() throws IOException {
            out.write("0\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
            out.flush();
        }
    }
}
