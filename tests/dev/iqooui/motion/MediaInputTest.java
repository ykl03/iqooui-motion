package dev.iqooui.motion;

import java.io.*;
import java.nio.file.Files;
import java.util.Arrays;

public final class MediaInputTest {
    private static InputStream fixture(int length, boolean mp4) {
        byte[] header = mp4 ? new byte[]{0, 0, 0, 16, 'f', 't', 'y', 'p'} : new byte[]{(byte)137, 'P', 'N', 'G'};
        return new InputStream() {
            int index;
            @Override public int read() { return index >= length ? -1 : value(index++); }
            private int value(int i) { return i < header.length ? header[i] & 255 : 0; }
            @Override public int read(byte[] b, int off, int len) {
                if (len == 0) return 0;
                int n = Math.min(len, length - index);
                if (n == 0) return -1;
                Arrays.fill(b, off, off + n, (byte)0);
                for (int i = 0; i < n && index + i < header.length; i++) b[off + i] = (byte)value(index + i);
                index += n;
                return n;
            }
        };
    }
    private static void check(File out, int length, boolean mp4, boolean allowed) throws Exception {
        try {
            boolean actual = MediaInput.stage(fixture(length, mp4), out);
            if (!allowed || actual != mp4 || out.length() != length) throw new AssertionError("Unexpected staged result: " + length);
        } catch (IOException ex) {
            if (allowed || !(ex.getMessage().contains("超过") || (length == 0 && ex.getMessage().contains("空")))) throw ex;
        }
    }
    public static void main(String[] args) throws Exception {
        File out = Files.createTempFile("media-stage", ".tmp").toFile();
        try {
            check(out, 100_000_000, true, true);
            check(out, 100_000_001, true, false);
            check(out, 16 * 1024 * 1024, false, true);
            check(out, 16 * 1024 * 1024 + 1, false, false);
            check(out, 0, false, false);
            System.out.println("PASS: MP4 100 MB, image 16 MiB, empty input");
        } finally { Files.deleteIfExists(out.toPath()); }
    }
}
