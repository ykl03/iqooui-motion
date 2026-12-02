package dev.iqooui.motion;

import android.graphics.ImageDecoder;
import android.graphics.drawable.AnimatedImageDrawable;
import android.graphics.drawable.Drawable;
import java.io.IOException;
import java.nio.ByteBuffer;

final class Media {
    static final int MAX_BYTES = 16 * 1024 * 1024;
    static final String HERO = "hero", BG = "bg";
    static boolean valid(String slot) { return HERO.equals(slot) || BG.equals(slot); }

    static Drawable decode(byte[] data, String slot) throws IOException {
        return decode(data, slot, true);
    }

    static Drawable decode(byte[] data, String slot, boolean loop) throws IOException {
        if (!valid(slot)) throw new IllegalArgumentException("unknown image slot");
        if (ClipFrames.isClip(data)) return new ClipFrames(data, loop);
        Drawable drawable = ImageDecoder.decodeDrawable(ImageDecoder.createSource(ByteBuffer.wrap(data)), (decoder, info, src) -> {
            String mime = info.getMimeType();
            if (!("image/gif".equals(mime) || "image/webp".equals(mime) ||
                  "image/png".equals(mime) || "image/jpeg".equals(mime)))
                throw new IllegalArgumentException("请选 GIF、WebP、PNG 或 JPEG");
            int w = info.getSize().getWidth(), h = info.getSize().getHeight();
            if (w <= 0 || h <= 0 || w > 8192 || h > 8192 || (long) w * h > 16_000_000)
                throw new IllegalArgumentException("图片尺寸太大，请缩小后导入");
            if (!valid(slot)) throw new IllegalArgumentException("unknown image slot");
            // Do NOT crop or reshape: the original card keeps its own size and scaleType.
            // Only downscale oversized images to bound memory, preserving aspect ratio.
            int maxSide = 2048;
            if (Math.max(w, h) > maxSide) {
                double ratio = (double) maxSide / Math.max(w, h);
                decoder.setTargetSize(Math.max(1, (int)Math.round(w * ratio)),
                                       Math.max(1, (int)Math.round(h * ratio)));
            }
        });
        if (drawable instanceof AnimatedImageDrawable)
            ((AnimatedImageDrawable) drawable).setRepeatCount(loop ? AnimatedImageDrawable.REPEAT_INFINITE : 0);
        return drawable;
    }

}
