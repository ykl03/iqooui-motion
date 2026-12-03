package dev.iqooui.motion;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.ParcelFileDescriptor;

/**
 * Custom card audio. Runs on its own timeline so the selected file keeps playing for its
 * full length, independent of the card media (static image, GIF or MP4) and its duration.
 */
final class HeroAudio {
    private static final CardAudioState state = new CardAudioState();
    private static MediaPlayer player;

    static boolean configured(Context context) {
        try (ParcelFileDescriptor fd = open(context)) {
            return fd != null;
        } catch (java.io.IOException | RuntimeException e) {
            return false;
        }
    }

    /** Idempotent: repeated card rebinding must not restart the track. */
    static void start(Context context) {
        if (!configured(context) || !state.begin()) return;
        Context app = context.getApplicationContext();
        if (app == null) app = context;
        float volume = AboutHook.heroVolume(app);
        if (!Float.isFinite(volume) || volume <= 0f) {
            state.failed();
            return;
        }
        final boolean loop = ImageStore.scopeEnabled(app, ImageStore.HERO_LOOP);
        MediaPlayer p = null;
        try {
            p = new MediaPlayer();
            player = p;
            p.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
            p.setLooping(loop);
            p.setVolume(volume, volume);
            p.setOnErrorListener((mp, what, extra) -> {
                AboutHook.log("card audio failed: " + what + "/" + extra);
                if (player == mp) stop();
                // A broken file must not be retried on every card rebind during this visit.
                state.ended();
                return true;
            });
            p.setOnPreparedListener(mp -> {
                if (player != mp) return;
                try {
                    mp.start();
                    AboutHook.log("card audio playing; loop=" + loop + " durationMs=" + mp.getDuration());
                } catch (RuntimeException e) {
                    AboutHook.log("card audio start failed: " + e);
                    stop();
                }
            });
            p.setOnCompletionListener(mp -> {
                AboutHook.log("card audio finished");
                state.ended();
                if (player == mp) {
                    player = null;
                    try { mp.release(); } catch (RuntimeException ignored) { }
                }
            });
            try (ParcelFileDescriptor fd = open(app)) {
                if (fd == null) { stop(); return; }
                p.setDataSource(fd.getFileDescriptor());
                p.prepareAsync();
            }
        } catch (Exception | LinkageError e) {
            AboutHook.log("card audio unavailable: " + e);
            if (player == p) player = null;
            if (p != null) try { p.release(); } catch (RuntimeException ignored) { }
            state.ended();
        }
    }

    static void stop() {
        MediaPlayer p = player;
        player = null;
        state.stop();
        if (p == null) return;
        AboutHook.log("card audio stopped");
        try { p.stop(); } catch (RuntimeException ignored) { }
        try { p.release(); } catch (RuntimeException ignored) { }
    }

    static boolean playing() { return state.isPlaying(); }

    private static ParcelFileDescriptor open(Context context) throws java.io.FileNotFoundException {
        return context.getContentResolver().openFileDescriptor(ImageStore.uri(ImageStore.HERO_AUDIO), "r");
    }

    private HeroAudio() { }
}
