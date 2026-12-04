package dev.iqooui.motion;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.zip.*;

/** Explicit, bounded backup of user-selected media and display settings. */
final class MigrationBackup {
    private static final String FORMAT = "iqooui-backup-v1";
    private static final List<String> SLOTS = Arrays.asList("hero", "bg", "hero_audio", "volume",
            "scope_home.disabled", "scope_about.disabled", "scope_sub.disabled", "scope_dialer.disabled",
            "scope_hero_loop.disabled", "scope_hero_autoplay.disabled", "scope_hero_sound.disabled");
    private static long limit(String name) {
        if ("volume".equals(name)) return 64;
        if ("hero".equals(name) || "bg".equals(name)) return MediaInput.MAX_MP4_BYTES;
        return name.startsWith("scope_") ? 0 : MediaInput.MAX_IMAGE_BYTES;
    }
    private static void copy(InputStream from, OutputStream to, long max) throws IOException {
        byte[] buf = new byte[8192];
        long total = 0;
        for (int n; (n = from.read(buf)) != -1;) {
            total += n;
            if (total > max) throw new IOException("Backup entry too large");
            to.write(buf, 0, n);
        }
    }
    static void exportTo(File dir, OutputStream output) throws IOException {
        if (output == null) throw new IOException("Cannot open output");
        try (ZipOutputStream zip = new ZipOutputStream(output)) {
            zip.putNextEntry(new ZipEntry(FORMAT));
            zip.closeEntry();
            for (String name : SLOTS) {
                File src = new File(dir, name);
                if (!src.isFile()) continue;
                zip.putNextEntry(new ZipEntry(name));
                // Switch markers encode presence only. Older UI versions write a byte to some
                // markers; normalize those into the empty entries required by backup-v1.
                if (!name.startsWith("scope_")) {
                    try (InputStream in = new FileInputStream(src)) { copy(in, zip, limit(name)); }
                }
                zip.closeEntry();
            }
            zip.putNextEntry(new ZipEntry("backup-complete"));
            zip.closeEntry();
        }
    }
    static void importFrom(File dir, InputStream input) throws IOException {
        if (input == null) throw new IOException("Cannot open input");
        File stage = null;
        boolean keep = false;
        try (ZipInputStream zip = new ZipInputStream(input)) {
            stage = Files.createTempDirectory(dir.toPath(), "migration-").toFile();
            ZipEntry entry = zip.getNextEntry();
            if (entry == null || !FORMAT.equals(entry.getName()) || zip.read() != -1)
                throw new IOException("Unknown backup format");
            Set<String> seen = new HashSet<>();
            boolean complete = false;
            while ((entry = zip.getNextEntry()) != null) {
                if ("backup-complete".equals(entry.getName())) {
                    if (zip.read() != -1 || zip.getNextEntry() != null) throw new IOException("Invalid backup ending");
                    complete = true;
                    break;
                }
                String name = entry.getName();
                if (!SLOTS.contains(name) || entry.isDirectory() || !seen.add(name))
                    throw new IOException("Invalid backup entry");
                File dest = new File(stage, name);
                try (OutputStream out = new FileOutputStream(dest)) { copy(zip, out, limit(name)); }
                zip.closeEntry();
                if ("volume".equals(name)) {
                    try {
                        float v = Float.parseFloat(new String(Files.readAllBytes(dest.toPath()), java.nio.charset.StandardCharsets.UTF_8));
                        if (!Float.isFinite(v) || v < 0 || v > 1) throw new NumberFormatException();
                    } catch (NumberFormatException ex) { throw new IOException("Invalid volume", ex); }
                }
            }
            if (!complete) throw new IOException("Incomplete backup");
            File original = new File(stage, "original");
            if (!original.mkdir()) throw new IOException("Cannot stage old settings");
            List<String> changed = new ArrayList<>();
            for (String name : SLOTS) {
                File target = new File(dir, name);
                if (target.exists()) Files.copy(target.toPath(), new File(original, name).toPath());
            }
            try {
                for (String name : SLOTS) {
                    File target = new File(dir, name), source = new File(stage, name);
                    if (source.isFile()) Files.move(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
                    else Files.deleteIfExists(target.toPath());
                    changed.add(name);
                }
            } catch (IOException ex) {
                for (String name : changed) {
                    File backup = new File(original, name), target = new File(dir, name);
                    try {
                        if (backup.isFile()) Files.move(backup.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
                        else Files.deleteIfExists(target.toPath());
                    } catch (IOException recoveryError) { keep = true; ex.addSuppressed(recoveryError); }
                }
                throw ex;
            }
        } finally { if (stage != null && !keep) clean(stage); }
    }
    private static void clean(File f) {
        File[] children = f.listFiles();
        if (children != null) for (File child : children) clean(child);
        f.delete();
    }
    private MigrationBackup() { }
}
