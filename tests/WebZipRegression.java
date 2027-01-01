package com.mdovideo.share;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

public final class WebZipRegression {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
    private static WebZip.Item item(String name, byte[] bytes) {
        return new WebZip.Item(name, bytes.length, () -> new ByteArrayInputStream(bytes));
    }
    private static byte[] content(int i) {
        byte[] bytes = new byte[i == 0 ? 0 : (i + 1) * 1234];
        new Random(i).nextBytes(bytes);
        return bytes;
    }
    private static String line(InputStream in) throws IOException {
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        for (int c; (c = in.read()) != -1;) {
            if (c == '\r') {
                check(in.read() == '\n', "Invalid HTTP chunk delimiter");
                return data.toString(StandardCharsets.US_ASCII.name());
            }
            data.write(c);
        }
        throw new EOFException("Incomplete chunked transfer");
    }
    private static byte[] decode(byte[] wire) throws IOException {
        ByteArrayInputStream in = new ByteArrayInputStream(wire);
        ByteArrayOutputStream result = new ByteArrayOutputStream();
        while (true) {
            int length = Integer.parseInt(line(in), 16);
            if (length == 0) {
                check(line(in).isEmpty() && in.read() == -1, "Invalid final chunk");
                return result.toByteArray();
            }
            byte[] data = in.readNBytes(length);
            check(data.length == length && line(in).isEmpty(), "Invalid chunk");
            result.write(data);
        }
    }
    public static void main(String[] args) throws Exception {
        List<WebZip.Item> items = new ArrayList<>();
        for (int i = 0; i < 86; i++) {
            String name = i == 0 ? "foto.jpg" : i == 1 ? "Foto.JPG" : i == 2 ? "../foto.jpg"
                    : i == 3 ? "città e mare.mov" : i == 4 ? "CON.txt" : "file-" + i + ".bin";
            items.add(item(name, content(i)));
        }
        ByteArrayOutputStream wire = new ByteArrayOutputStream();
        WebZip.ChunkedOutput chunks = new WebZip.ChunkedOutput(wire);
        long[] reported = {0};
        WebZip.write(chunks, items, () -> true, n -> {check(n >= reported[0], "Progress not monotonic"); reported[0] = n;});
        check(reported[0] == items.stream().mapToLong(item -> item.size).sum(), "Progress total does not match original bytes");
        chunks.finish();
        byte[] archive = decode(wire.toByteArray());
        Path path = Paths.get(args[0]);
        Files.write(path, archive);
        try (ZipFile zip = new ZipFile(path.toFile())) {
            check(zip.size() == 86, "Missing archive entries");
            Enumeration<? extends ZipEntry> entries = zip.entries();
            Set<String> names = new HashSet<>();
            int i = 0;
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                check(!entry.getName().contains("/") && !entry.getName().contains("\\"), "Unsafe path");
                check(names.add(entry.getName().toLowerCase(Locale.ROOT)), "Duplicate entry");
                try (InputStream input = zip.getInputStream(entry)) {
                    check(Arrays.equals(content(i++), input.readAllBytes()), "Loss of source bytes");
                }
            }
            check(zip.getEntry("città e mare.mov") != null, "Unicode name lost");
            check(zip.getEntry("Foto (2).JPG") != null, "Duplicate filename not preserved");
        }
        ByteArrayOutputStream broken = new ByteArrayOutputStream();
        WebZip.ChunkedOutput incomplete = new WebZip.ChunkedOutput(broken);
        try {
            WebZip.write(incomplete, List.of(new WebZip.Item("short", 4, () -> new ByteArrayInputStream(new byte[1]))), () -> true);
            throw new AssertionError("Truncated source accepted");
        } catch (IOException expected) {}
        try {
            decode(broken.toByteArray());
            throw new AssertionError("Failed transfer marked complete");
        } catch (EOFException expected) {}
        try {
            WebZip.write(new ByteArrayOutputStream(), items, () -> false);
            throw new AssertionError("Closed session accepted");
        } catch (IOException expected) {}
        System.out.println("PASS: 86 original files, Unicode, duplicate names, safe paths, HTTP chunks and interruption.");
    }
}
