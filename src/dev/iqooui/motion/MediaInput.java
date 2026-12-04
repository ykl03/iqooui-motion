package dev.iqooui.motion;

import java.io.*;

/** Stages selected media without allocating an array the size of a video. */
final class MediaInput {
    static final int MAX_IMAGE_BYTES = 16 * 1024 * 1024;
    static final int MAX_MP4_BYTES = 100_000_000;

    static boolean isMp4(byte[] header, int size) {
        return size >= 16 && header[4] == 'f' && header[5] == 't' && header[6] == 'y' && header[7] == 'p';
    }

    static boolean stage(InputStream input, File output) throws IOException {
        if (input == null) throw new IOException("无法打开素材");
        try (InputStream in = input) {
            byte[] head = new byte[16];
            int size = 0;
            while (size < head.length) {
                int n = in.read(head, size, head.length - size);
                if (n < 0) break;
                size += n;
            }
            if (size == 0) throw new IOException("素材是空文件");
            boolean mp4 = isMp4(head, size);
            int limit = mp4 ? MAX_MP4_BYTES : MAX_IMAGE_BYTES;
            try (OutputStream out = new FileOutputStream(output)) {
                out.write(head, 0, size);
                byte[] buffer = new byte[64 * 1024];
                for (int n; (n = in.read(buffer)) != -1;) {
                    if (Thread.currentThread().isInterrupted()) throw new IOException("已取消");
                    if (n > limit - size) throw new IOException(mp4 ? "MP4 超过 100 MB" : "图片超过 16 MiB");
                    out.write(buffer, 0, n);
                    size += n;
                }
            }
            return mp4;
        }
    }

    private MediaInput() { }
}
