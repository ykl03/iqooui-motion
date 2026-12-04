package dev.iqooui.motion;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Wallpaper Engine style "PKGM" container: a little-endian table of name/offset/size,
 * followed by the payload. Only the first MP4 entry is extracted; nothing else is trusted.
 */
final class MpkgImport {
    private static final int MAX_ENTRIES = 64, MAX_NAME = 255;

    static boolean isHeader(byte[] head, int length) {
        return length >= 12 && head[0] == 8 && head[1] == 0 && head[2] == 0 && head[3] == 0
                && head[4] == 'P' && head[5] == 'K' && head[6] == 'G' && head[7] == 'M';
    }

    static boolean looksLike(File file) {
        try (RandomAccessFile in = new RandomAccessFile(file, "r")) {
            byte[] head = new byte[12];
            if (in.read(head) != head.length) return false;
            return isHeader(head, head.length);
        } catch (IOException e) {
            return false;
        }
    }

    static void extractMp4(File pkg, File output) throws IOException {
        try (RandomAccessFile in = new RandomAccessFile(pkg, "r")) {
            long total = in.length();
            byte[] head = new byte[12];
            if (in.read(head) != head.length || !isHeader(head, head.length))
                throw new IOException("不是可识别的 mpkg 文件");
            long position = 4 + 8;
            int count = readInt(in, position);
            position += 4;
            if (count <= 0 || count > MAX_ENTRIES) throw new IOException("mpkg 条目数量异常");
            String chosen = null;
            long offset = -1, size = -1;
            for (int i = 0; i < count; i++) {
                int nameLength = readInt(in, position);
                position += 4;
                if (nameLength <= 0 || nameLength > MAX_NAME) throw new IOException("mpkg 条目名无效");
                byte[] name = new byte[nameLength];
                in.seek(position);
                in.readFully(name);
                position += nameLength;
                long entryOffset = readInt(in, position) & 0xffffffffL;
                position += 4;
                long entrySize = readInt(in, position) & 0xffffffffL;
                position += 4;
                String text = new String(name, StandardCharsets.UTF_8);
                if (text.indexOf('/') >= 0 || text.indexOf('\\') >= 0 || text.indexOf(':') >= 0)
                    throw new IOException("mpkg 包含非法路径");
                if (chosen == null && text.toLowerCase(Locale.ROOT).endsWith(".mp4")) {
                    chosen = text;
                    offset = entryOffset;
                    size = entrySize;
                }
            }
            if (chosen == null) throw new IOException("mpkg 内没有 MP4 视频");
            if (size <= 0 || size > MediaInput.MAX_MP4_BYTES)
                throw new IOException("mpkg 内视频不能为空或大于 " + MediaInput.MP4_LIMIT);
            if (offset < 0 || position + offset < position || position + offset + size > total)
                throw new IOException("mpkg 数据范围无效，文件可能不完整");
            in.seek(position + offset);
            try (OutputStream out = new FileOutputStream(output)) {
                byte[] buffer = new byte[256 * 1024];
                long left = size;
                while (left > 0) {
                    if (Thread.currentThread().isInterrupted()) throw new IOException("已取消");
                    int read = in.read(buffer, 0, (int) Math.min(buffer.length, left));
                    if (read < 0) throw new IOException("mpkg 视频数据不完整");
                    out.write(buffer, 0, read);
                    left -= read;
                }
            }
        }
        byte[] check = new byte[16];
        try (RandomAccessFile verify = new RandomAccessFile(output, "r")) {
            if (verify.read(check) != check.length || !MediaInput.isMp4(check, check.length))
                throw new IOException("mpkg 内视频不是标准 MP4");
        } catch (IOException e) {
            output.delete();
            throw e;
        }
    }

    private static int readInt(RandomAccessFile in, long position) throws IOException {
        in.seek(position);
        int b0 = in.read(), b1 = in.read(), b2 = in.read(), b3 = in.read();
        if ((b0 | b1 | b2 | b3) < 0) throw new IOException("mpkg 文件不完整");
        return b0 | (b1 << 8) | (b2 << 16) | (b3 << 24);
    }

    private MpkgImport() { }
}
