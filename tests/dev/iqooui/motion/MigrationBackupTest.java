package dev.iqooui.motion;
import java.io.*;
import java.nio.file.*;
import java.util.zip.*;

public final class MigrationBackupTest {
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("iq-motion-test");
        try {
            Path old = Files.createDirectory(root.resolve("old")), next = Files.createDirectory(root.resolve("new"));
            Files.write(old.resolve("hero"), new byte[]{1, 2, 3});
            Files.write(old.resolve("volume"), new byte[]{'0', '.', '5'});
            Files.createFile(old.resolve("scope_hero_autoplay.disabled"));
            Files.write(old.resolve("scope_dialer.disabled"), new byte[]{1});
            Files.write(old.resolve("scope_sub.disabled"), new byte[]{1});
            Files.createFile(old.resolve("experimental-charge.enabled"));
            Files.createFile(next.resolve("bg"));
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            MigrationBackup.exportTo(old.toFile(), out);
            MigrationBackup.importFrom(next.toFile(), new ByteArrayInputStream(out.toByteArray()));
            for (String n : new String[]{"hero", "volume", "scope_hero_autoplay.disabled"})
                if (!java.util.Arrays.equals(Files.readAllBytes(old.resolve(n)), Files.readAllBytes(next.resolve(n)))) throw new AssertionError(n);
            for (String n : new String[]{"scope_dialer.disabled", "scope_sub.disabled"}) {
                if (Files.size(next.resolve(n)) != 0 || Files.size(old.resolve(n)) != 1)
                    throw new AssertionError("Marker normalization failed: " + n);
            }
            if (Files.exists(next.resolve("bg")) || Files.exists(next.resolve("experimental-charge.enabled"))) throw new AssertionError("unexpected files");
            for (String invalid : new String[]{"../hero", "unknown", "volume"}) {
                out.reset();
                try (ZipOutputStream zip = new ZipOutputStream(out)) {
                    zip.putNextEntry(new ZipEntry("iqooui-backup-v1")); zip.closeEntry();
                    zip.putNextEntry(new ZipEntry(invalid)); zip.write('x'); zip.closeEntry();
                }
                try { MigrationBackup.importFrom(next.toFile(), new ByteArrayInputStream(out.toByteArray())); throw new AssertionError(invalid); }
                catch (IOException expected) { if (Files.readAllBytes(next.resolve("hero"))[0] != 1) throw new AssertionError("original lost"); }
            }
            out.reset();
            try (ZipOutputStream zip = new ZipOutputStream(out)) {
                zip.putNextEntry(new ZipEntry("iqooui-backup-v1")); zip.closeEntry();
                zip.putNextEntry(new ZipEntry("hero")); zip.write(99); zip.closeEntry();
                // Valid ZIP structure, but missing this format's completion marker.
            }
            try {
                MigrationBackup.importFrom(next.toFile(), new ByteArrayInputStream(out.toByteArray()));
                throw new AssertionError("accepted incomplete backup");
            } catch (IOException expected) {
                if (Files.readAllBytes(next.resolve("hero"))[0] != 1) throw new AssertionError("original lost");
            }
            System.out.println("PASS: backup round-trip, exclusions, invalid/incomplete backups and preservation");
        } finally {
            try (java.util.stream.Stream<Path> paths = Files.walk(root)) {
                for (Path p : paths.sorted(java.util.Comparator.reverseOrder()).toArray(Path[]::new)) Files.delete(p);
            }
        }
    }
}
