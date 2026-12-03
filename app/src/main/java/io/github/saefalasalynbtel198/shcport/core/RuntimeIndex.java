package io.github.saefalasalynbtel198.shcport.core;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Integrity index of the runtime package built into the APK (0.8.0). Generated at build time from the exact,
 * checksum-verified runtime zip (scripts/ci/EmbedRuntime.java); the zip itself is not changed. Text format:
 *
 * <pre>
 * format\t1
 * version\t&lt;runtime version from SHC_RUNTIME_MANIFEST&gt;
 * payload\t&lt;asset name&gt;\t&lt;bytes&gt;\t&lt;sha256&gt;
 * totals\t&lt;files&gt;\t&lt;bytes&gt;\t&lt;symlinks&gt;\t&lt;executables&gt;
 * f\t&lt;sha256&gt;\t&lt;bytes&gt;\t&lt;relative path&gt;      one line per file entry of the zip (manifest included)
 * </pre>
 */
public final class RuntimeIndex {
    public static final class Entry {
        public final String sha256;
        public final long size;

        Entry(String sha256, long size) {
            this.sha256 = sha256;
            this.size = size;
        }
    }

    public final String version;
    public final String payloadName;
    public final long payloadSize;
    public final String payloadSha256;
    public final Map<String, Entry> files;
    public final long totalBytes;
    public final int symlinks, executables;

    private RuntimeIndex(String version, String payloadName, long payloadSize, String payloadSha256, Map<String, Entry> files,
                         long totalBytes, int symlinks, int executables) {
        this.version = version;
        this.payloadName = payloadName;
        this.payloadSize = payloadSize;
        this.payloadSha256 = payloadSha256;
        this.files = Collections.unmodifiableMap(files);
        this.totalBytes = totalBytes;
        this.symlinks = symlinks;
        this.executables = executables;
    }

    public static RuntimeIndex parse(String text) throws IOException {
        String version = null, payloadName = null, payloadSha = null;
        long payloadSize = -1, totalBytes = -1;
        int totalFiles = -1, links = -1, exes = -1;
        boolean format = false;
        Map<String, Entry> files = new LinkedHashMap<>();
        BufferedReader r = new BufferedReader(new StringReader(text));
        String line;
        int n = 0;
        long sum = 0;
        while ((line = r.readLine()) != null) {
            n++;
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] f = line.split("\t", -1);
            try {
                switch (f[0]) {
                    case "format":
                        if (f.length != 2 || !f[1].equals("1")) throw bad(n, "unsupported format");
                        format = true;
                        break;
                    case "version":
                        if (f.length != 2 || f[1].isEmpty()) throw bad(n, "bad version");
                        version = f[1];
                        break;
                    case "payload":
                        if (f.length != 4) throw bad(n, "bad payload line");
                        payloadName = f[1];
                        payloadSize = Long.parseLong(f[2]);
                        payloadSha = sha(f[3], n);
                        break;
                    case "totals":
                        if (f.length != 5) throw bad(n, "bad totals line");
                        totalFiles = Integer.parseInt(f[1]);
                        totalBytes = Long.parseLong(f[2]);
                        links = Integer.parseInt(f[3]);
                        exes = Integer.parseInt(f[4]);
                        break;
                    case "f":
                        if (f.length != 4) throw bad(n, "bad file line");
                        String path = RuntimeArchive.checkRelative(f[3]);
                        long size = Long.parseLong(f[2]);
                        if (size < 0) throw bad(n, "negative size");
                        if (files.put(path, new Entry(sha(f[1], n), size)) != null) throw bad(n, "duplicate path " + path);
                        sum += size;
                        break;
                    default:
                        throw bad(n, "unknown record '" + f[0] + "'");
                }
            } catch (NumberFormatException e) {
                throw bad(n, "bad number");
            }
        }
        if (!format || version == null || payloadName == null || totalFiles < 0) throw new IOException("Runtime index is incomplete");
        if (totalFiles != files.size() || totalBytes != sum) {
            throw new IOException("Runtime index totals do not match its entries (" + files.size() + " files, " + sum + " bytes)");
        }
        if (!files.containsKey(RuntimeArchive.MANIFEST_NAME)) throw new IOException("Runtime index lists no " + RuntimeArchive.MANIFEST_NAME);
        return new RuntimeIndex(version, payloadName, payloadSize, payloadSha, files, totalBytes, links, exes);
    }

    /**
     * Builds the index of a runtime zip, refusing it unless its SHA-256 is {@code expectedSha256}, every entry reads
     * back with a correct CRC, all paths are safe, and the runtime manifest is valid (build time and tests).
     */
    public static String fromZip(File zip, String payloadName, String expectedSha256) throws IOException {
        String sha = sha256(zip);
        if (!sha.equals(expectedSha256)) {
            throw new IOException("Runtime package SHA-256 is " + sha + ", expected " + expectedSha256 + ": not the verified runtime");
        }
        StringBuilder lines = new StringBuilder();
        long total = 0;
        int count = 0;
        RuntimeArchive.Manifest manifest = null;
        Map<String, Boolean> seen = new LinkedHashMap<>();
        try (ZipFile zf = new ZipFile(zip)) {
            Enumeration<? extends ZipEntry> en = zf.entries();
            byte[] buf = new byte[1 << 16];
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                if (e.isDirectory()) {
                    RuntimeArchive.checkRelative(e.getName().substring(0, e.getName().length() - 1));
                    continue;
                }
                String name = RuntimeArchive.checkRelative(e.getName());
                if (seen.put(name, Boolean.TRUE) != null) throw new IOException("Duplicate zip entry: " + name);
                MessageDigest md = digest();
                long size = 0;
                java.util.zip.CRC32 crc = new java.util.zip.CRC32();
                try (InputStream in = zf.getInputStream(e)) {
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        md.update(buf, 0, n);
                        crc.update(buf, 0, n);
                        size += n;
                    }
                }
                if (e.getCrc() != -1 && crc.getValue() != e.getCrc()) throw new IOException("CRC mismatch in " + name);
                if (e.getSize() != -1 && size != e.getSize()) throw new IOException("Size mismatch in " + name);
                if (name.equals(RuntimeArchive.MANIFEST_NAME)) {
                    try (InputStream in = zf.getInputStream(e)) {
                        manifest = RuntimeArchive.Manifest.parse(new String(RuntimeArchive.readAll(in, 4 << 20), StandardCharsets.UTF_8));
                    }
                }
                lines.append("f\t").append(hex(md.digest())).append('\t').append(size).append('\t').append(name).append('\n');
                total += size;
                count++;
            }
        }
        if (manifest == null) throw new IOException("Not a runtime package: " + RuntimeArchive.MANIFEST_NAME + " missing");
        for (String x : manifest.executables) if (!seen.containsKey(x)) throw new IOException("Executable listed but missing: " + x);
        for (String l : manifest.symlinks.keySet()) if (seen.containsKey(l)) throw new IOException("Entry is also declared as symlink: " + l);
        return "format\t1\nversion\t" + manifest.version + "\npayload\t" + payloadName + "\t" + zip.length() + "\t" + sha + "\n"
                + "totals\t" + count + "\t" + total + "\t" + manifest.symlinks.size() + "\t" + manifest.executables.size() + "\n" + lines;
    }

    public String describe() {
        return String.format(Locale.ROOT, "runtime %s, %s (%d bytes, SHA-256 %s), %d files, %d MB unpacked, %d symlinks, %d executables",
                version, payloadName, payloadSize, payloadSha256, files.size(), totalBytes >> 20, symlinks, executables);
    }

    // ------------------------------------------------------------------------------------------------ hashing

    public static MessageDigest digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public static String sha256(File f) throws IOException {
        MessageDigest md = digest();
        try (InputStream in = new FileInputStream(f)) {
            byte[] b = new byte[1 << 16];
            int n;
            while ((n = in.read(b)) > 0) md.update(b, 0, n);
        }
        return hex(md.digest());
    }

    public static String hex(byte[] d) {
        StringBuilder sb = new StringBuilder(d.length * 2);
        for (byte b : d) sb.append(Character.forDigit((b >> 4) & 15, 16)).append(Character.forDigit(b & 15, 16));
        return sb.toString();
    }

    private static String sha(String s, int line) throws IOException {
        if (!s.matches("[0-9a-f]{64}")) throw bad(line, "bad SHA-256");
        return s;
    }

    private static IOException bad(int line, String why) {
        return new IOException("Runtime index line " + line + ": " + why);
    }
}
