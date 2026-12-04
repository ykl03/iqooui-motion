package dev.iqooui.motion;

import android.content.ContentResolver;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import java.io.*;

/** Stages selected media without allocating an array the size of a video. */
final class MediaInput {
    static final int MAX_IMAGE_BYTES = 16 * 1024 * 1024;
    static final int MAX_MP4_BYTES = 500_000_000;
    static final String MP4_LIMIT = "500 MB";

    static boolean isMp4(byte[] header, int size) {
        return size >= 16 && header[4] == 'f' && header[5] == 't' && header[6] == 'y' && header[7] == 'p';
    }

    /** Declared size when the document provider reports one; -1 when unknown. */
    static long contentSize(ContentResolver resolver, Uri uri) {
        try (Cursor cursor = resolver.query(uri, new String[]{OpenableColumns.SIZE}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int column = cursor.getColumnIndex(OpenableColumns.SIZE);
                if (column >= 0 && !cursor.isNull(column)) return cursor.getLong(column);
            }
        } catch (RuntimeException ignored) { }
        return -1;
    }

    static boolean stage(InputStream input, File output) throws IOException {
        return stage(input, output, MAX_MP4_BYTES);
    }

    /** The limit is a parameter so the boundary logic can be tested with small fixtures. */
    static boolean stage(InputStream input, File output, int mp4Limit) throws IOException {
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
            boolean video = mp4 || MpkgImport.isHeader(head, size);
            long limit = video ? mp4Limit : MAX_IMAGE_BYTES;
            try (OutputStream out = new FileOutputStream(output)) {
                out.write(head, 0, size);
                byte[] buffer = new byte[64 * 1024];
                for (int n; (n = in.read(buffer)) != -1;) {
                    if (Thread.currentThread().isInterrupted()) throw new IOException("已取消");
                    if (n > limit - size)
                        throw new IOException(video ? "MP4 超过 " + MP4_LIMIT : "图片超过 16 MiB");
                    out.write(buffer, 0, n);
                    size += n;
                }
            }
            return video;
        }
    }

    private MediaInput() { }
}
