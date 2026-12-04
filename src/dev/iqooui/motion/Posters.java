package dev.iqooui.motion;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import java.io.File;
import java.io.FileOutputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Last decoded video frame per slot, shown instantly while the decoder restarts.
 * Kept in memory and in the host app's own cache directory, keyed by the slot file size
 * so a newly selected video never reuses an old poster.
 */
final class Posters {
    private static final Map<String, Bitmap> MEMORY = new HashMap<>();
    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor();

    private Posters() { }

    private static String key(String slot, long size) { return slot + "-" + size; }

    private static File file(Context context, String key) {
        return new File(context.getCacheDir(), "aboutmotion-poster-" + key + ".jpg");
    }

    static synchronized Bitmap get(Context context, String slot, long size) {
        if (context == null || size <= 0) return null;
        String k = key(slot, size);
        Bitmap cached = MEMORY.get(k);
        if (cached != null) return cached;
        File f = file(context, k);
        if (!f.isFile()) return null;
        Bitmap loaded = BitmapFactory.decodeFile(f.getPath());
        if (loaded != null) MEMORY.put(k, loaded);
        return loaded;
    }

    static synchronized void put(Context context, String slot, long size, Bitmap frame) {
        if (context == null || size <= 0 || frame == null) return;
        String k = key(slot, size);
        String family = slot.startsWith("bg-ratio") ? "bg-ratio" : slot + "-";
        MEMORY.keySet().removeIf(name -> name.startsWith(family) && !name.equals(k));
        MEMORY.put(k, frame);
        final File dir = context.getCacheDir();
        final File target = file(context, k);
        WRITER.execute(() -> {
            File temp = new File(dir, target.getName() + ".tmp");
            try (FileOutputStream out = new FileOutputStream(temp)) {
                frame.compress(Bitmap.CompressFormat.JPEG, 88, out);
                out.getFD().sync();
            } catch (Exception e) {
                temp.delete();
                return;
            }
            if (!temp.renameTo(target)) { temp.delete(); return; }
            File[] old = dir.listFiles((d, name) -> name.startsWith("aboutmotion-poster-" + family)
                    && !name.equals(target.getName()));
            if (old != null) for (File f : old) f.delete();
        });
    }
}
