package dev.iqooui.motion;

import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.graphics.SurfaceTexture;
import android.net.Uri;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.ImageView;
import java.lang.ref.WeakReference;
import java.util.WeakHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** A texture laid over the OEM photo only; the original ImageView is never resized. */
final class HeroVideo implements TextureView.SurfaceTextureListener, View.OnAttachStateChangeListener,
        ViewTreeObserver.OnPreDrawListener {
    private static final WeakHashMap<View, HeroVideo> ACTIVE = new WeakHashMap<>();
    // The view owns its one-shot layer across temporary window detaches. Do not root it here.
    private static final WeakHashMap<View, WeakReference<HeroVideo>> ONE_SHOTS = new WeakHashMap<>();
    private static final java.util.concurrent.ExecutorService DECODERS =
            java.util.concurrent.Executors.newFixedThreadPool(3);
    // Page videos share one decoder per process. The hero card keeps its separate pool.
    private static final java.util.concurrent.ExecutorService BACKGROUND_DECODER =
            java.util.concurrent.Executors.newSingleThreadExecutor();
    private static HeroVideo foregroundBackground;
    private static final BackgroundProgress BACKGROUND_PROGRESS = new BackgroundProgress();
    private String backgroundIdentity;
    // Distinct from the old cache: earlier snapshots were stretched to the host ratio.
    private String backgroundPosterSlot = "bg-ratio";
    private BackgroundProgress.Track backgroundTrack;
    private BackgroundSurface backgroundSurface;
    private boolean pagePlaying;
    private static final class BackgroundSurface {
        final SurfaceTexture texture;
        AtomicBoolean stop;
        int users;
        boolean destroyed;
        BackgroundSurface(SurfaceTexture texture) { this.texture = texture; }
    }
    private final View photo;
    private final boolean background, oneShot;
    private java.util.function.BooleanSupplier callAllowed;
    private final ViewGroup host;
    private final Uri uri;
    private final TextureView texture;
    private ImageView poster, heldFrame;
    private final AtomicBoolean oneShotStarted = new AtomicBoolean();
    private boolean capturingFrame;
    private long finalFrameNs;
    private CountDownLatch finalFrameCaptured;
    private long posterSize;
    private boolean posterSaved;
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
    private final AtomicBoolean cancelled = new AtomicBoolean();
    private ViewTreeObserver observer;
    private AtomicBoolean session = new AtomicBoolean(true);
    private SurfaceTexture currentTexture;
    private final java.util.Set<SurfaceTexture> workers = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    private final java.util.Set<SurfaceTexture> detachedTextures = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    private boolean closed, firstFrame, snapshotPending, parentDetaching;
    private long statsStartNs, lastTextureNs;
    private int textureFrames;
    private android.media.MediaPlayer audio;
    private boolean sound, loopPlayback;
    private float volume = 0.5f;
    private int videoW, videoH, transformedW, transformedH, transformedVideoW, transformedVideoH;
    private final RectF bounds = new RectF();
    private final android.graphics.Rect clip = new android.graphics.Rect();
    private final Matrix crop = new Matrix();

    private static HeroVideo oneShotFor(View photo) {
        WeakReference<HeroVideo> ref = ONE_SHOTS.get(photo);
        return ref != null ? ref.get() : null;
    }
    static void show(ImageView photo, Uri uri, long size, boolean loop, boolean sound, float volume) {
        HeroVideo existing = ACTIVE.get(photo);
        if (existing == null) existing = oneShotFor(photo);
        if (existing != null && !existing.closed) return;
        ACTIVE.remove(photo);
        if (!photo.isHardwareAccelerated()) { AboutHook.log("hero video skip: software window"); return; }
        if (!photo.isAttachedToWindow()) { AboutHook.log("hero video skip: detached"); return; }
        if (!(photo.getParent() instanceof FrameLayout)) {
            AboutHook.log("hero video skip: parent=" + photo.getParent().getClass().getName());
            return;
        }
        if (photo.getDrawable() == null) { AboutHook.log("hero video skip: no poster drawable"); return; }
        HeroVideo player = new HeroVideo(photo, (FrameLayout) photo.getParent(), uri, false, !loop);
        player.sound = sound;
        player.volume = volume;
        player.loopPlayback = loop;
        player.posterSize = size;
        if (loop) ACTIVE.put(photo, player);
        else ONE_SHOTS.put(photo, new WeakReference<>(player));
        try { player.attach(); }
        catch (RuntimeException e) { player.close(false); AboutHook.log("video layer unavailable: " + e); }
    }
    static void showBackground(View root, Uri uri, long size, String identity, boolean resume) {
        BackgroundProgress.Track track = BACKGROUND_PROGRESS.select(identity, resume);
        HeroVideo existing = ACTIVE.get(root);
        if (existing != null && !existing.closed) {
            if (java.util.Objects.equals(existing.backgroundIdentity, identity) && existing.posterSize == size) {
                existing.backgroundTrack = track;
                existing.resumeBackground();
                return;
            }
            existing.close(false);
        }
        if (!root.isHardwareAccelerated() || !root.isAttachedToWindow()) return;
        if (!(root instanceof ViewGroup)) return;
        HeroVideo player = new HeroVideo(root, (ViewGroup) root, uri, true);
        player.posterSize = size;
        player.backgroundIdentity = identity;
        if (identity != null) player.backgroundPosterSlot += "_" + Integer.toHexString(identity.hashCode());
        player.backgroundTrack = track;
        ACTIVE.put(root, player);
        try { player.resumeBackground(); player.attach(); }
        catch (RuntimeException e) { player.close(false); AboutHook.log("background video layer unavailable: " + e); }
    }
    static void showCall(FrameLayout host, Uri uri, java.util.function.BooleanSupplier allowed) {
        if ((ACTIVE.get(host) != null && !ACTIVE.get(host).closed) || !host.isHardwareAccelerated() || !host.isAttachedToWindow()
                || !allowed.getAsBoolean()) return;
        HeroVideo player = new HeroVideo(host, host, uri, true);
        player.callAllowed = allowed;
        ACTIVE.put(host, player);
        try { player.attach(); } catch (RuntimeException e) { player.close(true); }
    }
    /** Keep the rendered surface and a still frame throughout the outgoing page animation. */
    static void hide(View photo) {
        HeroVideo player = ACTIVE.remove(photo);
        if (player == null) player = oneShotFor(photo);
        if (player != null) player.close(false);
    }
    private HeroVideo(View photo, ViewGroup host, Uri uri, boolean background) {
        this(photo, host, uri, background, false);
    }
    private HeroVideo(View photo, ViewGroup host, Uri uri, boolean background, boolean oneShot) {
        this.background = background;
        this.oneShot = oneShot;
        this.photo = photo;
        this.host = host;
        this.uri = uri;
        texture = new TextureView(photo.getContext());
        texture.setOpaque(false);
        // Keep TextureView in the render traversal so SurfaceTexture can be latched.
        // It is non-opaque; the stock image/poster remains visible until the first video frame.
        texture.setAlpha(1f);
        // OEM VGridFrameLayout can draw its stock photo after inserted siblings.
        // Raise only the hero texture; page backgrounds remain beneath controls.
        texture.setTranslationZ(background ? -1f : 4f);
        texture.setFocusable(false);
        texture.setClickable(false);
        texture.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        texture.setSurfaceTextureListener(this);
    }
    private void attach() {
        AboutHook.log("hero attach: host=" + host.getClass().getName() + " parentIndex=" + host.indexOfChild(photo));
        ViewGroup.LayoutParams initial = host instanceof FrameLayout
                ? new FrameLayout.LayoutParams(1, 1, android.view.Gravity.TOP | android.view.Gravity.LEFT)
                : new ViewGroup.LayoutParams(1, 1);
        if (background) {
            // Placeholder under the video: shows the last decoded frame instantly so the page
            // does not flash the stock background while the decoder starts.
            poster = new ImageView(photo.getContext());
            poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
            poster.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            poster.setTranslationZ(-2f); // Always below the live texture.
            android.graphics.Bitmap last = Posters.get(photo.getContext(), backgroundPosterSlot, posterSize);
            if (last != null) poster.setImageBitmap(last);
            ViewGroup.LayoutParams full = host instanceof FrameLayout
                    ? new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    : new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            host.addView(poster, 0, full);
            host.addView(texture, 1, initial);
        } else {
            if (oneShot) {
                heldFrame = new ImageView(photo.getContext());
                heldFrame.setScaleType(ImageView.ScaleType.CENTER_CROP);
                heldFrame.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                heldFrame.setTranslationZ(texture.getTranslationZ());
                heldFrame.setAlpha(0f);
                if (photo.getClipToOutline()) {
                    heldFrame.setOutlineProvider(photo.getOutlineProvider());
                    heldFrame.setClipToOutline(true);
                }
                host.addView(heldFrame, host.indexOfChild(photo) + 1, new FrameLayout.LayoutParams((FrameLayout.LayoutParams) initial));
            }
            host.addView(texture, host.indexOfChild(photo) + (oneShot ? 2 : 1), initial);
            texture.bringToFront();
        }
        if (photo.getClipToOutline()) {
            texture.setOutlineProvider(photo.getOutlineProvider());
            texture.setClipToOutline(true);
        }
        photo.addOnAttachStateChangeListener(this);
        observeLayout();
    }
    private void observeLayout() {
        observer = photo.getViewTreeObserver();
        observer.addOnPreDrawListener(this);
        onPreDraw();
    }
    @Override public boolean onPreDraw() {
        if (closed) return true;
        if (!photo.isShown()) {
            if (oneShot) { heldFrame.setAlpha(0f); texture.setAlpha(0f); }
            return true;
        }
        if (oneShot) {
            // Use a still only after the live texture has been lost.
            boolean held = heldFrame.getDrawable() != null && !firstFrame;
            heldFrame.setAlpha(held ? 1f : 0f);
            texture.setAlpha(held ? 0f : 1f);
        }
        if (!managedBackground()) resumeVisibleSurface();
        if (photo.getWidth() <= 0 || photo.getHeight() <= 0) return true;
        bounds.set(0, 0, photo.getWidth(), photo.getHeight());
        if (!background) {
            ImageView image = (ImageView) photo;
            if (image.getDrawable() == null) return true;
            bounds.set(image.getDrawable().getBounds());
            image.getImageMatrix().mapRect(bounds);
            bounds.offset(image.getPaddingLeft(), image.getPaddingTop());
        }
        if (bounds.isEmpty()) bounds.set(0,0,photo.getWidth(),photo.getHeight());
        int w = Math.max(1, Math.round(bounds.width())), h = Math.max(1, Math.round(bounds.height()));
        clip.set(Math.max(0,-Math.round(bounds.left)),
                Math.max(0,-Math.round(bounds.top)), Math.min(w,photo.getWidth()-Math.round(bounds.left)),
                Math.min(h,photo.getHeight()-Math.round(bounds.top)));
        layoutLayer(texture, w, h);
        if (heldFrame != null) layoutLayer(heldFrame, w, h);
        transform();
        return true;
    }
    private void layoutLayer(View layer, int w, int h) {
        ViewGroup.LayoutParams lp = layer.getLayoutParams();
        if (lp.width != w || lp.height != h) {
            lp.width = w;
            lp.height = h;
            layer.setLayoutParams(lp);
        }
        layer.setTranslationX((photo == host ? 0 : photo.getX())+bounds.left-layer.getLeft());
        layer.setTranslationY((photo == host ? 0 : photo.getY())+bounds.top-layer.getTop());
        layer.setClipBounds(clip);
    }
    private void transform() {
        int w=texture.getWidth(), h=texture.getHeight();
        if (w<=0 || h<=0 || videoW<=0 || videoH<=0) return;
        float scale=Math.max((float)w/videoW,(float)h/videoH);
        if (w == transformedW && h == transformedH && videoW == transformedVideoW && videoH == transformedVideoH) return;
        transformedW = w; transformedH = h; transformedVideoW = videoW; transformedVideoH = videoH;
        crop.setScale(videoW*scale/w,videoH*scale/h,w*.5f,h*.5f);
        texture.setTransform(crop);
    }
    private boolean managedBackground() { return background && callAllowed == null; }

    private void resumeBackground() {
        if (!managedBackground() || closed || pagePlaying) return;
        if (foregroundBackground != null && foregroundBackground != this)
            foregroundBackground.pauseBackground();
        foregroundBackground = this;
        pagePlaying = true;
        startBackgroundDecoder();
    }

    private void pauseBackground() {
        if (!managedBackground() || !pagePlaying) return;
        if (firstFrame) snapshot();
        statsStartNs = 0;
        // Keep the displayed texture and poster alive, including during the exit animation.
        pagePlaying = false;
        if (foregroundBackground == this) foregroundBackground = null;
        if (backgroundSurface != null && backgroundSurface.stop != null) {
            backgroundSurface.stop.set(true);
            backgroundSurface.stop = null;
        }
    }

    private void startBackgroundDecoder() {
        final BackgroundSurface state = backgroundSurface;
        if (closed || !pagePlaying || state == null || state.destroyed || state.stop != null) return;
        final AtomicBoolean stop = new AtomicBoolean();
        state.stop = stop;
        if (backgroundTrack != null && backgroundTrack.position() >= 0 && poster != null) {
            Bitmap last = Posters.get(photo.getContext(), backgroundPosterSlot, posterSize);
            if (last != null) {
                poster.setImageBitmap(last);
            }
        }
        state.users++;
        final android.content.Context context = photo.getContext().getApplicationContext();
        final BackgroundProgress.Track track = backgroundTrack;
        int[] origin = new int[2];
        host.getLocationInWindow(origin);
        android.util.Log.i("AboutMotion", "BG viewport=" + host.getWidth() + "x" + host.getHeight()
                + " at=" + origin[0] + "," + origin[1] + " page=" + photo.getContext().getClass().getSimpleName());
        BACKGROUND_DECODER.execute(() -> {
            Surface surface = null;
            try {
                if (!stop.get()) {
                    surface = new Surface(state.texture);
                    long resumeUs = track == null ? -1 : track.position();
                    android.util.Log.i("AboutMotion", "BG request resumeUs=" + resumeUs + " enabled=" + (track != null));
                    HardwareLoop.play(context, uri, surface, stop, true, resumeUs, new HardwareLoop.Listener() {
                        @Override public void onSize(int w, int h) {
                            main.post(() -> { if (!closed && state.stop == stop) {
                                videoW = w; videoH = h; transform();
                            }});
                        }
                        @Override public void onFrame() { }
                        @Override public void onSubmitted(long ptsUs) { if (track != null) track.rendered(ptsUs); }
                        @Override public void onError(Exception e) {
                            main.post(() -> { if (!closed && state.stop == stop)
                                AboutHook.log("page background playback failed: " + e); });
                        }
                    });
                }
            } catch (RuntimeException e) {
                AboutHook.log("page background surface failed: " + e);
            } finally {
                if (surface != null) surface.release();
                main.post(() -> {
                    if (state.stop == stop) state.stop = null;
                    if (--state.users == 0 && state.destroyed) state.texture.release();
                });
            }
        });
    }

    private boolean cardPaused, audioPrepared;

    /** Video soundtrack only. A selected custom audio file replaces it entirely. */
    private void prepareAudio(AtomicBoolean stop) {
        if (!sound || background || !Float.isFinite(volume) || volume <= 0f) return;
        android.content.Context context = photo.getContext();
        stopAudio();
        // Card audio has its own player and timeline; the MP4 track must stay silent.
        if (HeroAudio.configured(context)) return;
        android.media.MediaPlayer p = null;
        try {
            p = new android.media.MediaPlayer();
            p.setAudioAttributes(new android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MOVIE).build());
            p.setDataSource(context, uri);
            p.setLooping(loopPlayback);
            p.setVolume(volume, volume);
            p.setOnErrorListener((player, what, extra) -> {
                if (audio == player) stopAudio();
                AboutHook.log("hero audio unavailable: " + what + "/" + extra);
                return true;
            });
            p.setOnPreparedListener(player -> {
                if (audio != player || !canPlayAudio(stop)) return;
                audioPrepared = true;
                if (firstFrame) playPreparedAudio(player, stop);
            });
            audio = p;
            p.prepareAsync();
        } catch (Exception e) {
            if (audio == p) stopAudio();
            else if (p != null) p.release();
            AboutHook.log("hero audio unavailable: " + e);
        }
    }
    private boolean canPlayAudio(AtomicBoolean stop) {
        return !closed && !cardPaused && session == stop && !stop.get()
                && photo.isAttachedToWindow() && photo.isShown()
                && texture.getWindowVisibility() == View.VISIBLE;
    }
    private void playPreparedAudio(android.media.MediaPlayer p, AtomicBoolean stop) {
        if (p == null || audio != p || !audioPrepared || !canPlayAudio(stop)) return;
        try { p.start(); }
        catch (RuntimeException e) { stopAudio(); }
    }
    private void stopAudio() {
        android.media.MediaPlayer p = audio;
        audio = null;
        audioPrepared = false;
        if (p != null) try { p.release(); } catch (RuntimeException ignored) { }
    }
    /** Leaving the page: stop decoding and audio at once, keep the last frame on screen. */
    static void stopPlaybackIn(View root) {
        if (root == null) return;
        for (HeroVideo v : allPlayers()) {
            if (v == null || v.closed) continue;
            if (v.photo != root && !isDescendant(v.photo, root)) continue;
            if (v.managedBackground()) v.pauseBackground();
            else v.pauseNow();
        }
    }
    private static java.util.List<HeroVideo> allPlayers() {
        java.util.ArrayList<HeroVideo> out = new java.util.ArrayList<>();
        out.addAll(ACTIVE.values());
        for (java.lang.ref.WeakReference<HeroVideo> ref : ONE_SHOTS.values()) {
            HeroVideo v = ref == null ? null : ref.get();
            if (v != null) out.add(v);
        }
        return out;
    }
    private static boolean isDescendant(View child, View ancestor) {
        for (View p = child; p != null; ) {
            if (p == ancestor) return true;
            android.view.ViewParent parent = p.getParent();
            p = parent instanceof View ? (View) parent : null;
        }
        return false;
    }
    private void pauseNow() {
        if (!background) cardPaused = true;
        stopAudio();
        session.set(true);
        if (firstFrame) snapshot();
    }

    static void resumeCards(View root) {
        for (HeroVideo v : allPlayers()) {
            if (!v.background && isDescendant(v.photo, root)) {
                v.cardPaused = false;
                v.resumeVisibleSurface();
            }
        }
    }

    @Override public void onSurfaceTextureAvailable(SurfaceTexture st, int width, int height) {
        if (managedBackground()) {
            if (!closed) {
                backgroundSurface = new BackgroundSurface(st);
                startBackgroundDecoder();
            }
            return;
        }
        if (closed) return;
        session.set(true);
        currentTexture = st;
        resumeVisibleSurface();
    }

    private void resumeVisibleSurface() {
        SurfaceTexture st = currentTexture;
        if (closed || cardPaused || st == null || !session.get() || workers.contains(st)
                || (oneShot && (oneShotStarted.get() || !workers.isEmpty()))
                || !photo.isShown() || texture.getWindowVisibility() != View.VISIBLE) return;
        final AtomicBoolean stop = new AtomicBoolean();
        session = stop;
        firstFrame = false;
        if (!background) prepareAudio(stop);
        final Surface surface = new Surface(st);
        workers.add(st);
        DECODERS.execute(() -> {
            try {
                if (stop.get() || cancelled.get()) return;
                if (oneShot) oneShotStarted.set(true);
                // Queue time is not a decoder failure. Start the deadline only on a worker.
                main.postDelayed(() -> {
                    if (!closed && session == stop && !stop.get() && !firstFrame) {
                        AboutHook.log("video timeout after decoder worker start");
                        if (oneShot) { stop.set(true); stopAudio(); } else close(false);
                    }
                }, 5000);
                HardwareLoop.play(photo.getContext().getApplicationContext(), uri, surface,
                        stop, !oneShot, new HardwareLoop.Listener() {
                    @Override public void onSize(int w,int h) {
                        main.post(() -> { if (!closed && session == stop && !stop.get()) { videoW=w; videoH=h; transform(); } });
                    }
                    @Override public void onFrame() { }
                    @Override public void onEnd(long lastFrameNs) {
                        main.post(() -> { if (session == stop) stopAudio(); });
                        awaitFinalFrame(st, lastFrameNs);
                    }
                    @Override public void onError(Exception e) {
                        main.post(() -> { if (!closed && session == stop && !stop.get()) {
                            AboutHook.log("video playback failed: " + e);
                            if (oneShot) stopAudio(); else close(true);
                        } });
                    }
                });
            } finally {
                surface.release();
                main.post(() -> {
                    workers.remove(st);
                    if (detachedTextures.remove(st)) st.release();
                    resumeVisibleSurface();
                });
            }
        });
    }
    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st,int w,int h) { transform(); }
    @Override public void onSurfaceTextureUpdated(SurfaceTexture st) {
        if (!closed && (managedBackground() ? pagePlaying && backgroundSurface != null && backgroundSurface.texture == st
                : currentTexture == st && !session.get())) measureTexture(st);
        if (!closed && (managedBackground() ? backgroundSurface != null && backgroundSurface.texture == st : currentTexture == st) && !firstFrame) {
            if (callAllowed != null && !callAllowed.getAsBoolean()) { main.post(() -> close(false)); return; }
            firstFrame=true; texture.setAlpha(callAllowed == null ? 1f : .72f);
            if (currentTexture == st) playPreparedAudio(audio, session);
        }
        if (oneShot) {
            if (currentTexture == st) captureFinalFrame(st);
            return;
        }
        if (!posterSaved && !snapshotPending) {
            snapshotPending = true;
            main.postDelayed(this::snapshot, 400);
        }
    }
    // Diagnostic build: measure distinct frames acquired by TextureView, not screen refreshes.
    private void measureTexture(SurfaceTexture st) {
        long timestamp = st.getTimestamp(), now = System.nanoTime();
        if (timestamp <= 0 || timestamp == lastTextureNs) return;
        lastTextureNs = timestamp;
        if (statsStartNs == 0 || now - statsStartNs > 6_000_000_000L) {
            statsStartNs = now;
            textureFrames = 0;
        } else if (++textureFrames > 0 && now - statsStartNs >= 3_000_000_000L) {
            long ms = (now - statsStartNs) / 1_000_000L;
            android.util.Log.i("AboutMotion", "Video texture slot=" + uri.getLastPathSegment()
                    + " frames=" + textureFrames + " elapsedMs=" + ms);
            statsStartNs = now;
            textureFrames = 0;
        }
    }

    private void awaitFinalFrame(SurfaceTexture st, long lastFrameNs) {
        CountDownLatch captured = new CountDownLatch(1);
        main.post(() -> {
            if (closed || currentTexture != st) { captured.countDown(); return; }
            finalFrameNs = lastFrameNs;
            finalFrameCaptured = captured;
            captureFinalFrame(st);
        });
        // The codec submitted the frame, but TextureView may not have latched it yet.
        // Give the UI a bounded chance to read it before the codec releases its buffers.
        try { captured.await(500, TimeUnit.MILLISECONDS); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }
    private void captureFinalFrame(SurfaceTexture st) {
        if (finalFrameCaptured != null && !capturingFrame && firstFrame
                && st.getTimestamp() >= finalFrameNs && holdOneShotFrame()) {
            signalFrameCapture();
        }
    }
    private void signalFrameCapture() {
        if (finalFrameCaptured == null) return;
        finalFrameCaptured.countDown();
        finalFrameCaptured = null;
    }
    private boolean holdOneShotFrame() {
        if (capturingFrame || !texture.isAvailable()
                || texture.getWidth() <= 0 || texture.getHeight() <= 0) return false;
        capturingFrame = true; // getBitmap() can call onSurfaceTextureUpdated().
        try {
            Bitmap frame = texture.getBitmap();
            if (frame == null) return false;
            // Stash only. The live texture keeps showing the final frame, so the picture
            // does not visibly jump to a differently cropped copy when playback ends.
            heldFrame.setImageBitmap(frame);
            return true;
        } catch (RuntimeException e) {
            AboutHook.log("could not capture HERO video frame: " + e);
            return false;
        } finally { capturingFrame = false; }
    }
    /** Only when the surface is gone: fall back to the stashed still. */
    private void revealHeldFrame() {
        if (heldFrame == null || heldFrame.getDrawable() == null) return;
        heldFrame.setAlpha(photo.isShown() ? 1f : 0f);
        texture.setAlpha(0f);
    }
    private void snapshot() {
        snapshotPending = false;
        if (closed || !texture.isAvailable() || texture.getWidth() <= 0) return;
        try {
            int w = texture.getWidth(), h = texture.getHeight();
            if (background) {
                // TextureView readback ignores setTransform(). Request the video's aspect
                // ratio, then let the poster perform the same center crop as the live layer.
                if (videoW <= 0 || videoH <= 0 || !firstFrame) return;
                float scale = Math.min(1f, 1080f / Math.max(videoW, videoH));
                w = Math.max(1, Math.round(videoW * scale));
                h = Math.max(1, Math.round(videoH * scale));
            }
            android.graphics.Bitmap frame = texture.getBitmap(w, h);
            if (frame != null) {
                Posters.put(photo.getContext(), background ? backgroundPosterSlot : Media.HERO, posterSize, frame);
                posterSaved = true;
                if (poster != null) poster.setImageBitmap(frame);
            }
        } catch (RuntimeException ignored) { }
    }
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture st) {
        if (managedBackground()) {
            BackgroundSurface state = backgroundSurface;
            if (state == null || state.texture != st) return true;
            if (!closed && firstFrame) snapshot();
            firstFrame = false;
            posterSaved = false;
            backgroundSurface = null;
            state.destroyed = true;
            if (state.stop != null) state.stop.set(true);
            return state.users == 0;
        }
        if (currentTexture != st) return true;
        if (oneShot && !closed) {
            if (heldFrame.getDrawable() == null && firstFrame) holdOneShotFrame();
            signalFrameCapture();
            firstFrame = false;
            revealHeldFrame();
        }
        currentTexture = null;
        stopAudio();
        session.set(true);
        posterSaved = false;
        if (!workers.contains(st)) return true;
        detachedTextures.add(st);
        return false;
    }
    @Override public void onViewAttachedToWindow(View view) {
        if (oneShot && !closed && observer == null) observeLayout();
    }
    @Override public void onViewDetachedFromWindow(View view) {
        stopAudio();
        if (oneShot) {
            session.set(true);
            stopObservingLayout();
            main.post(() -> { if (photo.getParent() != host) close(false); });
            return;
        }
        parentDetaching = true;
        close(false);
    }
    private void stopObservingLayout() {
        if (observer != null && observer.isAlive()) observer.removeOnPreDrawListener(this);
        observer = null;
    }
    private void close(boolean keepFailure) {
        if (closed) return;
        stopAudio();
        pauseBackground();
        closed = true;
        cancelled.set(true);
        session.set(true);
        stopObservingLayout();
        signalFrameCapture();
        photo.removeOnAttachStateChangeListener(this);
        if (!parentDetaching && (oneShot || photo.isAttachedToWindow())) {
            if (texture.getParent() == host) host.removeView(texture);
            if (poster != null && poster.getParent() == host) host.removeView(poster);
            if (heldFrame != null && heldFrame.getParent() == host) host.removeView(heldFrame);
        }
        if (ACTIVE.get(photo) == this) ACTIVE.remove(photo);
        if (oneShotFor(photo) == this) ONE_SHOTS.remove(photo);
    }
}
