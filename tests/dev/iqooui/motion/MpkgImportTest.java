package dev.iqooui.motion;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

public final class MpkgImportTest {
    private static byte[] mp4(int payload) {
        byte[] data = new byte[16 + payload];
        data[3] = (byte) data.length;
        System.arraycopy(new byte[]{'f','t','y','p','i','s','o','m'}, 0, data, 4, 8);
        return data;
    }

    private static File build(File dir, String name, List<String> names, List<byte[]> payloads,
            boolean corruptSize, boolean corruptMagic) throws IOException {
        File file = new File(dir, name);
        ByteArrayOutputStream table = new ByteArrayOutputStream();
        int base = 12 + 4;
        int nameBytes = 0;
        for (String entry : names) nameBytes += 4 + entry.getBytes(StandardCharsets.UTF_8).length + 8;
        base += nameBytes;
        int offset = 0;
        table.write(new byte[]{'P','K','G','M','0','0','1','4'});
        writeInt(table, names.size());
        for (int i = 0; i < names.size(); i++) {
            byte[] entry = names.get(i).getBytes(StandardCharsets.UTF_8);
            writeInt(table, entry.length);
            table.write(entry);
            writeInt(table, offset);
            writeInt(table, corruptSize && i == 0 ? payloads.get(i).length + 4096 : payloads.get(i).length);
            offset += payloads.get(i).length;
        }
        try (OutputStream out = new FileOutputStream(file)) {
            byte[] tableBytes = table.toByteArray();
            writeInt(out, corruptMagic ? 9 : 8);
            out.write(tableBytes);
            for (byte[] payload : payloads) out.write(payload);
        }
        return file;
    }

    private static void writeInt(OutputStream out, int value) throws IOException {
        out.write(value & 255);
        out.write((value >>> 8) & 255);
        out.write((value >>> 16) & 255);
        out.write((value >>> 24) & 255);
    }

    public static void main(String[] args) throws Exception {
        File dir = Files.createTempDirectory("mpkg-test").toFile();
        try {
            byte[] video = mp4(64), gif = "GIF89a-preview".getBytes(StandardCharsets.UTF_8),
                    json = "{\"file\":1}".getBytes(StandardCharsets.UTF_8);
            File good = build(dir, "good.mpkg", Arrays.asList("H264_clip.mp4", "preview.gif", "project.json"),
                    Arrays.asList(video, gif, json), false, false);
            if (!MpkgImport.looksLike(good)) throw new AssertionError("header not detected");
            File out = new File(dir, "out.mp4");
            MpkgImport.extractMp4(good, out);
            if (!Arrays.equals(Files.readAllBytes(out.toPath()), video)) throw new AssertionError("payload mismatch");

            expectFailure(build(dir, "no-mp4.mpkg", Arrays.asList("preview.gif"), Arrays.asList(gif), false, false), dir);
            expectFailure(build(dir, "bad-range.mpkg", Arrays.asList("clip.mp4"), Arrays.asList(video), true, false), dir);
            expectFailure(build(dir, "bad-magic.mpkg", Arrays.asList("clip.mp4"), Arrays.asList(video), false, true), dir);
            File truncated = new File(dir, "truncated.mpkg");
            byte[] all = Files.readAllBytes(good.toPath());
            Files.write(truncated.toPath(), Arrays.copyOf(all, all.length - 32));
            expectFailure(truncated, dir);
            System.out.println("PASS: mpkg extraction, missing/invalid/truncated containers rejected");
        } finally {
            for (File f : Objects.requireNonNull(dir.listFiles())) f.delete();
            dir.delete();
        }
    }

    private static void expectFailure(File pkg, File dir) throws IOException {
        File out = new File(dir, "reject.mp4");
        try {
            MpkgImport.extractMp4(pkg, out);
            throw new AssertionError("accepted invalid container: " + pkg.getName());
        } catch (IOException expected) {
            if (out.exists()) throw new AssertionError("left output behind: " + pkg.getName());
        }
    }
}
