package dev.iqooui.motion;

import android.app.Application;
import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.Window;
import android.widget.ImageView;

import io.github.libxposed.api.XposedModule;

import java.io.IOException;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Image replacement for vivo Settings.
 *
 * Uses ONLY the modern libxposed API (io.github.libxposed.api). The earlier build
 * mixed in de.robv.android.xposed.* helpers, which do not exist at runtime for a
 * modern module, so every install threw NoClassDefFoundError and the framework
 * silently did nothing. No theme ZIP or partition is ever written here.
 */
public final class AboutHook {
    private static final String TAG = "AboutMotion";
    private static final String SETTINGS = "com.android.settings";

    private static volatile XposedModule MODULE;
    private static volatile Context appContext;
    private static volatile Handler MAIN;
    private static final Map<android.app.Activity, Object> PAGE_REQUEST = new WeakHashMap<>();
    private static final Map<android.app.Activity, java.lang.ref.WeakReference<View>> PAGE_ROOT = new WeakHashMap<>();
    private static final Map<View, View.OnAttachStateChangeListener> watchers = new WeakHashMap<>();
    private static final Map<View, Animatable> running = new WeakHashMap<>();
    private static final Map<Drawable, Boolean> replacements = new WeakHashMap<>();
    private static final Map<ImageView, HeroDrawable> oneShotBindings = new WeakHashMap<>();
    private static final java.util.Set<Animatable> oneShotImages =
            java.util.Collections.newSetFromMap(new WeakHashMap<Animatable, Boolean>());

    private static final java.util.Set<Animatable> oneShotPending =
            java.util.Collections.newSetFromMap(new WeakHashMap<Animatable, Boolean>());

    static void log(String msg) {
        XposedModule m = MODULE;
        if (m != null) { try { m.log(4, TAG, msg); return; } catch (Throwable ignored) { } }
        android.util.Log.i(TAG, msg);
    }

    public static boolean isTargetPackage(String pkg) {
        return pkg != null && (SETTINGS.equals(pkg)
                || "com.android.incallui".equals(pkg) || "com.android.phone".equals(pkg)
                || "com.greenpoint.android.mc10086.activity".equals(pkg) || ExternalSettings.supports(pkg));
    }

    private static Method method(Class<?> cls, String name, Class<?>... params) throws NoSuchMethodException {
        for (Class<?> current = cls; current != null; current = current.getSuperclass()) {
            try {
                Method m = current.getDeclaredMethod(name, params);
                m.setAccessible(true);
                return m;
            } catch (NoSuchMethodException ignored) { }
        }
        throw new NoSuchMethodException(cls.getName() + "." + name);
    }

    public static void install(XposedModule module, String packageName, ClassLoader classLoader) {
        MODULE = module;
        final String pkg = packageName;
        final ClassLoader cl = classLoader;

        // Only the process hosting the verified Settings Activities, never secondary services.
        if (ExternalSettings.supports(pkg) && !ExternalSettings.isUiProcess(pkg, Application.getProcessName())) return;
        hookApplicationAttach(pkg);

        if (SETTINGS.equals(pkg)) hookSettingsScreens(cl);

        if (SETTINGS.equals(pkg)) hookImageView(pkg);
        if (SETTINGS.equals(pkg)) {
            hookPageBackground(cl, "com.android.settings.homepage.SettingsHomepageActivity", "main_content", "home");
            hookPageBackground(cl, "com.vivo.settings.deviceinfo.OriginDeviceSettingsActivity", "device_setting_main", "about");
            hookSettingsSubPages();
            hookPageBackgroundPause();
            hookVisibility();
        } else if (ExternalSettings.supports(pkg)) {
            hookExternalSettingsPages();
            hookPageBackgroundPause();
            hookVisibility();
        } else if ("com.greenpoint.android.mc10086.activity".equals(pkg)) {
            hookPageBackground(cl, "com.dialer.activities.DialerActivity", "dialpad_coordinator", "dialer");
            hookPageBackgroundPause();
        }

        log("hooks installed in " + pkg);
    }

    private static void hookApplicationAttach(final String pkg) {
        try {
            MODULE.hook(method(Application.class, "attach", Context.class)).intercept(chain -> {
                Object r = chain.proceed();
                try {
                    Context context = (Context) chain.getArg(0);
                    if (context != null && pkg.equals(context.getPackageName())) {
                        appContext = context.getApplicationContext();
                        Looper main = context.getMainLooper();
                        if (main != null) MAIN = new Handler(main);
                        log("Application.attach ready");
                    }
                } catch (Throwable t) { log("attach post failed: " + t); }
                return r;
            });
        } catch (Throwable t) { log("attach hook failed: " + t); }
    }

    private static void hookSettingsScreens(ClassLoader cl) {
        try {
            final Class<?> frag = Class.forName(
                    "com.vivo.settings.aboutphone.deviceinfo.VivoAboutPhoneFragment", false, cl);
            MODULE.hook(method(frag, "onViewCreated", View.class, Bundle.class)).intercept(chain -> {
                Object r = chain.proceed();
                try {
                    final View root = (View) chain.getArg(0);
                    // At onViewCreated time the card has not been measured yet (0x0), so a
                    // replacement set here gets overwritten by the upcoming layout pass.
                    // Wait until the view tree is actually laid out, then swap.
                    root.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                        @Override public void onLayoutChange(View v, int l, int t, int rr, int b,
                                int ol, int ot, int orr, int ob) {
                            if (rr - l <= 0 || b - t <= 0) return;
                            v.removeOnLayoutChangeListener(this);
                            int found = replaceHeroViewsInTree(root);
                            log("layout done, hero views=" + found);
                        }
                    });
                    Handler main = MAIN;
                    if (main != null) main.postDelayed(() -> {
                        int f2 = replaceHeroViewsInTree(root);
                        if (f2 > 0) log("delayed hero sweep, views=" + f2);
                    }, 800);
                    log("fragment onViewCreated hooked");
                } catch (Throwable t) { log("fragment post failed: " + t); }
                return r;
            });
        } catch (Throwable t) { log("fragment hook failed: " + t); }

        try {
            final Class<?> act = Class.forName(
                    "com.vivo.settings.deviceinfo.OriginDeviceSettingsActivity", false, cl);
            MODULE.hook(method(act, "onCreate", Bundle.class)).intercept(chain -> {
                Object r = chain.proceed();
                schedule(chain.getThisObject());
                return r;
            });
            MODULE.hook(method(act, "onResume")).intercept(chain -> {
                Object r = chain.proceed();
                if (chain.getThisObject() instanceof android.app.Activity) {
                    android.app.Activity activity = (android.app.Activity) chain.getThisObject();
                    if (act.isInstance(activity)) HeroVideo.resumeCards(activity.getWindow().getDecorView());
                }
                schedule(chain.getThisObject());
                return r;
            });
            // Some OriginOS releases override lifecycle methods without calling the
            // framework implementation. Hook the concrete Activity too, so Home always
            // stops card audio even when the generic Activity hook is bypassed.
            hookDeclaredLifecycle(act, "onPause");
            hookDeclaredLifecycle(act, "onStop");
            hookDeclaredFocusLoss(act);
        } catch (Throwable t) { log("activity hook failed: " + t); }
    }

    private static void hookDeclaredLifecycle(Class<?> activityClass, String name) {
        try {
            Method lifecycle = activityClass.getDeclaredMethod(name);
            lifecycle.setAccessible(true);
            MODULE.hook(lifecycle).intercept(chain -> {
                stopActivityPlayback((android.app.Activity) chain.getThisObject());
                return chain.proceed();
            });
            log("hooked concrete " + activityClass.getName() + "." + name);
        } catch (NoSuchMethodException ignored) {
            // The framework implementation is inherited; the generic hook is enough.
        } catch (Throwable t) {
            log("concrete lifecycle hook failed for " + name + ": " + t);
        }
    }

    private static void hookDeclaredFocusLoss(Class<?> activityClass) {
        try {
            Method focus = activityClass.getDeclaredMethod("onWindowFocusChanged", boolean.class);
            focus.setAccessible(true);
            MODULE.hook(focus).intercept(chain -> {
                if (!((Boolean) chain.getArg(0)))
                    stopActivityPlayback((android.app.Activity) chain.getThisObject());
                return chain.proceed();
            });
            log("hooked concrete " + activityClass.getName() + ".onWindowFocusChanged");
        } catch (NoSuchMethodException ignored) {
            // The framework implementation is inherited; pause/stop hooks remain active.
        } catch (Throwable t) {
            log("concrete focus hook failed: " + t);
        }
    }

    private static void schedule(Object activity) {
        try {
            if (!(activity instanceof android.app.Activity)) return;
            final android.app.Activity a = (android.app.Activity) activity;
            Handler main = MAIN;
            if (main == null) return;
            main.postDelayed(() -> {
                if (a.getWindow() == null) return;
                applyHeroFromActivity(a, a.getWindow().getDecorView(), 0);
            }, 500);
        } catch (Throwable t) { log("schedule failed: " + t); }
    }

    private static void hookImageView(final String pkg) {
        try {
            MODULE.hook(method(ImageView.class, "setImageResource", int.class)).intercept(chain -> {
                Object r = chain.proceed();
                try {
                    ImageView v = (ImageView) chain.getThisObject();
                    if (!isReplacement(v.getDrawable()) && isHeroImageView(v)) replaceHeroImage(v);
                } catch (Throwable t) { log("setImageResource post failed: " + t); }
                return r;
            });
        } catch (Throwable t) { log("setImageResource hook failed: " + t); }

        try {
            MODULE.hook(method(ImageView.class, "setImageDrawable", Drawable.class)).intercept(chain -> {
                Object r = chain.proceed();
                try {
                    ImageView v = (ImageView) chain.getThisObject();
                    Drawable d = (Drawable) chain.getArg(0);
                    if (isHeroImageView(v) && !isReplacement(d)) replaceHeroImage(v);

                } catch (Throwable t) { log("setImageDrawable post failed: " + t); }
                return r;
            });
        } catch (Throwable t) { log("setImageDrawable hook failed: " + t); }

        try {
            MODULE.hook(method(ImageView.class, "setImageBitmap", Bitmap.class)).intercept(chain -> {
                Object r = chain.proceed();
                try {
                    ImageView v = (ImageView) chain.getThisObject();
                    if (isHeroImageView(v) && !isReplacement(v.getDrawable())) replaceHeroImage(v);
                } catch (Throwable t) { log("setImageBitmap post failed: " + t); }
                return r;
            });
        } catch (Throwable t) { log("setImageBitmap hook failed: " + t); }
    }

    private static void hookPageBackground(ClassLoader loader, String activityName, String rootName, String scope) {
        try {
            Class<?> type = Class.forName(activityName, false, loader);
            MODULE.hook(method(type, "onCreate", Bundle.class)).intercept(chain -> {
                Object result = chain.proceed();
                refreshPageBackground((android.app.Activity) chain.getThisObject(), rootName, scope, 0);
                return result;
            });
            MODULE.hook(method(type, "onResume")).intercept(chain -> {
                Object result = chain.proceed();
                Object instance = chain.getThisObject();
                if (type.isInstance(instance))
                    refreshPageBackground((android.app.Activity) instance, rootName, scope, 0);
                return result;
            });
        } catch (ReflectiveOperationException | RuntimeException e) { log("page hook failed: " + e); }
    }

    private static void hookSettingsSubPages() {
        try {
            MODULE.hook(method(android.app.Activity.class, "onResume")).intercept(chain -> {
                Object result = chain.proceed();
                try {
                    android.app.Activity a = (android.app.Activity) chain.getThisObject();
                    String name = a.getClass().getName();
                    if (SETTINGS.equals(a.getPackageName())
                            && !name.endsWith(".SettingsHomepageActivity")
                            && !name.endsWith(".OriginDeviceSettingsActivity")
                            && isFullScreenPage(a))
                        refreshPageBackground(a, null, "sub", 0);
                } catch (RuntimeException e) { log("sub-page background failed: " + e); }
                return result;
            });
        } catch (ReflectiveOperationException | RuntimeException e) { log("sub-page hook failed: " + e); }
    }

    /** Verified vendor SETTINGS Activities, never the notification shade or lock screen. */
    private static boolean isExternalSettingsPage(android.app.Activity activity) {
        return ExternalSettings.isPage(activity.getPackageName(), activity.getClass().getName());
    }

    private static void hookExternalSettingsPages() {
        try {
            MODULE.hook(method(android.app.Activity.class, "onPostResume")).intercept(chain -> {
                Object result = chain.proceed();
                try {
                    android.app.Activity activity = (android.app.Activity) chain.getThisObject();
                    if (isExternalSettingsPage(activity) && isFullScreenPage(activity))
                        refreshPageBackground(activity, null, ExternalSettings.backgroundScope(activity.getPackageName()), 0);
                } catch (RuntimeException e) { log("plugin settings resume failed: " + e); }
                return result;
            });
        } catch (ReflectiveOperationException | RuntimeException e) { log("plugin settings hook failed: " + e); }
    }

    private static void hookPageBackgroundPause() {
        try {
            // Some vendor Activities never reach onPostResume/onResume through super.
            for (String[] trigger : new String[][]{{"onCreate", "android.os.Bundle"}, {"onStart", null}, {"onResume", null}}) {
                try {
                    java.lang.reflect.Method m = trigger[1] == null
                            ? method(android.app.Activity.class, trigger[0])
                            : method(android.app.Activity.class, trigger[0], android.os.Bundle.class);
                    MODULE.hook(m).intercept(chain -> {
                        Object result = chain.proceed();
                        try {
                            android.app.Activity activity = (android.app.Activity) chain.getThisObject();
                            if (isExternalSettingsPage(activity) && isFullScreenPage(activity))
                                refreshPageBackground(activity, null, ExternalSettings.backgroundScope(activity.getPackageName()), 0);
                        } catch (RuntimeException e) { log("external trigger failed: " + e); }
                        return result;
                    });
                } catch (ReflectiveOperationException | RuntimeException ignore) { }
            }
            MODULE.hook(method(android.app.Activity.class, "onPause")).intercept(chain -> {
                stopActivityPlayback((android.app.Activity) chain.getThisObject());
                return chain.proceed();
            });
            // A few OriginOS builds keep the Activity visible while it is paused and
            // only complete the transition in onStop. Stop again there as a final
            // lifecycle backstop so an audio-only card cannot outlive the page.
            MODULE.hook(method(android.app.Activity.class, "onStop")).intercept(chain -> {
                stopActivityPlayback((android.app.Activity) chain.getThisObject());
                return chain.proceed();
            });
        } catch (ReflectiveOperationException | RuntimeException e) { log("page pause hook failed: " + e); }
    }

    private static void stopActivityPlayback(android.app.Activity activity) {
        if (activity == null) return;
        PAGE_REQUEST.remove(activity);
        java.lang.ref.WeakReference<View> ref = PAGE_ROOT.remove(activity);
        View root = ref == null ? null : ref.get();
        if (root != null) HeroVideo.stopPlaybackIn(root);
        if (activity.getClass().getName().endsWith(".OriginDeviceSettingsActivity")) {
            try { HeroVideo.stopPlaybackIn(activity.getWindow().getDecorView()); }
            catch (RuntimeException ignored) { }
        }
        // Leaving the card page stops the custom track even when the card is a still image.
        HeroAudio.stop();
    }

    /** Dialogs and translucent pages keep the stock look. */
    private static boolean isFullScreenPage(android.app.Activity a) {
        android.content.res.TypedArray t = a.getTheme().obtainStyledAttributes(
                new int[]{android.R.attr.windowIsFloating, android.R.attr.windowIsTranslucent});
        try { return !t.getBoolean(0, false) && !t.getBoolean(1, false); }
        finally { t.recycle(); }
    }

    private static View pageBackgroundRoot(android.app.Activity activity, String rootName) {
        if (rootName == null && "com.iqoo.powersaving".equals(activity.getPackageName())) {
            int id = activity.getResources().getIdentifier("activity_root_view", "id", activity.getPackageName());
            View root = id == 0 ? null : activity.findViewById(id);
            // Verified full-screen background containers; do not insert into weighted LinearLayouts.
            if (root instanceof android.widget.FrameLayout || root instanceof android.widget.RelativeLayout)
                return root;
        }
        int id = rootName == null ? android.R.id.content
                : activity.getResources().getIdentifier(rootName, "id", activity.getPackageName());
        return id == 0 ? null : activity.findViewById(id);
    }

    private static void refreshPageBackground(android.app.Activity activity, String rootName, String scope, int attempt) {
        final Object request = new Object();
        PAGE_REQUEST.put(activity, request);
        refreshPageBackground(activity, rootName, scope, attempt, request);
    }

    private static void refreshPageBackground(android.app.Activity activity, String rootName, String scope, int attempt, Object request) {
        Handler main = MAIN;
        if (main == null || activity.isFinishing() || activity.isDestroyed()) return;
        main.postDelayed(() -> {
            if (PAGE_REQUEST.get(activity) != request || activity.isFinishing() || activity.isDestroyed()) return;
            View root = pageBackgroundRoot(activity, rootName);
            if (root == null || !root.isAttachedToWindow()) {
                if (attempt < 5) refreshPageBackground(activity, rootName, scope, attempt + 1, request);
                return;
            }
            PAGE_ROOT.put(activity, new java.lang.ref.WeakReference<>(root));
            if (ImageStore.scopeEnabled(activity, scope)) {
                replaceBackground(root);
                if ("com.iqoo.powersaving".equals(activity.getPackageName()))
                    BatteryBackdrop.prepare(root);
                if (PageCanvas.applies(activity.getPackageName(), scope)) PageCanvas.prepare(root, scope);
            }
            else {
                HeroVideo.hide(root);
                if ("com.iqoo.powersaving".equals(activity.getPackageName())) BatteryBackdrop.restore(root);
                if (PageCanvas.applies(activity.getPackageName(), scope)) PageCanvas.restore(root);
                if (root.getBackground() instanceof HeroDrawable) {
                    Animatable animation = running.remove(root);
                    if (animation != null) animation.stop();
                    root.setBackground(((HeroDrawable) root.getBackground()).original);
                }
            }
        }, attempt == 0 ? 0 : 200);
    }

    private static void hookVisibility() {
        try {
            MODULE.hook(method(View.class, "onVisibilityChanged", View.class, int.class)).intercept(chain -> {
                Object r = chain.proceed();
                try { sync((View) chain.getThisObject()); } catch (Throwable ignored) { }
                return r;
            });
            MODULE.hook(method(View.class, "onWindowVisibilityChanged", int.class)).intercept(chain -> {
                Object r = chain.proceed();
                try { sync((View) chain.getThisObject()); } catch (Throwable ignored) { }
                return r;
            });
        } catch (Throwable t) { log("visibility hook failed: " + t); }
    }

    private static void applyHeroFromActivity(android.app.Activity activity, View root, int attempt) {
        try {
            if (activity.isFinishing() || activity.isDestroyed() || !root.isAttachedToWindow()) return;
            int found = replaceHeroViewsInTree(root);
            log("activity sweep attempt=" + attempt + " live=" + found);
            Handler main = MAIN;
            if (found == 0 && main != null && attempt < 5 && !activity.isFinishing() && !activity.isDestroyed())
                main.postDelayed(() -> applyHeroFromActivity(activity, root, attempt + 1), 400);
        } catch (Throwable t) { log("activity lookup failed: " + t); }
    }

    private static int replaceHeroViewsInTree(View root) {
        int found = 0;
        ArrayDeque<View> todo = new ArrayDeque<>();
        todo.add(root);
        while (!todo.isEmpty()) {
            View view = todo.removeFirst();
            if (view instanceof ImageView && isHeroImageView((ImageView) view)) {
                ImageView image = (ImageView) view;
                // Only the instance actually attached to a window is on screen. vivo
                // pre-inflates fragments, so onViewCreated may hand us a detached 0x0
                // copy; replacing that one has no visible effect.
                boolean live = image.isAttachedToWindow()
                        && image.getWidth() > 0 && image.getHeight() > 0;
                if (live) found++;
                if (live) {
                    log("hero candidate " + image.getWidth() + "x" + image.getHeight()
                            + " vis=" + image.getVisibility() + " shown=" + image.isShown()
                            + " cur=" + (image.getDrawable() == null ? "null"
                                : image.getDrawable().getClass().getSimpleName()));
                    replaceHeroImage(image);
                }
            }
            if (view instanceof android.view.ViewGroup) {
                android.view.ViewGroup g = (android.view.ViewGroup) view;
                for (int i = 0; i < g.getChildCount(); i++) todo.addLast(g.getChildAt(i));
            }
        }
        return found;
    }

    private static boolean isHeroImageView(ImageView image) {
        if (image == null) return false;
        try {
            Resources res = image.getResources();
            int id = image.getId();
            if (id == 0) return false;
            if (!SETTINGS.equals(res.getResourcePackageName(id))) return false;
            String entry = res.getResourceEntryName(id);
            return "origin_logo_image".equals(entry);
        } catch (Resources.NotFoundException ignored) { return false; }
    }

    static float heroVolume(Context context) {
        try (java.io.InputStream in = context.getContentResolver().openInputStream(ImageStore.volumeUri())) {
            if (in == null) return 0.5f;
            byte[] b = PickerActivity.load(in);
            String text = new String(b, java.nio.charset.StandardCharsets.UTF_8).trim();
            float v = Float.parseFloat(text);
            return Math.max(0f, Math.min(1f, v));
        } catch (IOException | RuntimeException e) { return 0.5f; }
    }

    private static void replaceHeroImage(ImageView image) {
        try {
            Drawable original = image.getDrawable();
            if (original == null) return;
            Uri uri = ImageStore.uri(Media.HERO);
            SlotInfo info = slotInfo(image.getContext(), uri);
            if (info == null) return;
            final boolean loop = ImageStore.scopeEnabled(image.getContext(), ImageStore.HERO_LOOP);
            final boolean autoplay = ImageStore.scopeEnabled(image.getContext(), ImageStore.HERO_AUTOPLAY);
            final boolean sound = ImageStore.scopeEnabled(image.getContext(), ImageStore.HERO_SOUND);
            // Custom audio is independent of the card media, so it also plays for a still image.
            if (autoplay && sound && image.isAttachedToWindow() && image.isShown())
                HeroAudio.start(image.getContext());
            if (!autoplay || info.mp4) unwatch(image);
            if (info.mp4) {
                if (!isReplacement(original)) {
                    // Show the last decoded frame at once so the stock photo never flashes.
                    android.graphics.Bitmap last = Posters.get(image.getContext(), Media.HERO, info.size);
                    if (last != null) {
                        Drawable wrapper = new HeroDrawable(original,
                                new android.graphics.drawable.BitmapDrawable(image.getResources(), last));
                        markReplacement(wrapper);
                        image.setImageDrawable(wrapper);
                    }
                }
                if (autoplay && image.isAttachedToWindow() && image.getWidth() > 0 && image.isShown())
                    HeroVideo.show(image, uri, info.size, loop, sound, sound ? heroVolume(image.getContext()) : 0f);
                return;
            }
            HeroDrawable prior = oneShotBindings.get(image);
            if (!loop && prior != null) {
                // OEM rebinding of the same card must not restart a one-shot animation.
                if (image.getDrawable() != prior) image.setImageDrawable(prior);
                if (autoplay) watchHeroAnimation(image, prior);
                return;
            }
            if (isReplacement(original) && prior == null) {
                if (autoplay && original instanceof HeroDrawable) watchHeroAnimation(image, (HeroDrawable) original);
                return;
            }
            if (prior != null) {
                oneShotBindings.remove(image);
                original = prior.original;
            }
            byte[] bytes = readSlot(image.getContext(), uri);
            if (bytes == null) return;
            HeroVideo.hide(image);
            Drawable replacement = Media.decode(bytes, Media.HERO, loop);
            if (replacement == null) return;
            HeroDrawable wrapper = new HeroDrawable(original, replacement);
            markReplacement(wrapper);
            image.setImageDrawable(wrapper);
            if (replacement instanceof Animatable) {
                Animatable animated = (Animatable) replacement;
                if (!loop) {
                    oneShotBindings.put(image, wrapper);
                    oneShotImages.add(animated);
                    oneShotPending.add(animated);
                }
                if (autoplay) watchHeroAnimation(image, wrapper);
            }
            log("hero photo replaced; original intrinsic=" + original.getIntrinsicWidth()
                    + "x" + original.getIntrinsicHeight());
        } catch (Throwable t) { log("hero replacement failed: " + t); }
    }

    static final class HeroDrawable extends Drawable implements Drawable.Callback {
        private final Drawable original;
        private final Drawable media;
        HeroDrawable(Drawable original, Drawable media) {
            this.original = original;
            this.media = media;
            media.setCallback(this);
        }
        @Override public int getIntrinsicWidth() { return original == null ? -1 : original.getIntrinsicWidth(); }
        @Override public int getIntrinsicHeight() { return original == null ? -1 : original.getIntrinsicHeight(); }
        @Override public int getMinimumWidth() { return original == null ? 0 : original.getMinimumWidth(); }
        @Override public int getMinimumHeight() { return original == null ? 0 : original.getMinimumHeight(); }
        @Override public void draw(android.graphics.Canvas canvas) {
            final int saved = canvas.save();
            try {
                if (canvas.clipRect(getBounds())) media.draw(canvas);
            } finally { canvas.restoreToCount(saved); }
        }
        @Override protected void onBoundsChange(android.graphics.Rect b) {
            int w = media.getIntrinsicWidth(), h = media.getIntrinsicHeight();
            if (w <= 0 || h <= 0 || b.isEmpty()) { media.setBounds(b); return; }
            // Cover the original photo rectangle without stretching the media or resizing the card.
            float scale = Math.max((float) b.width() / w, (float) b.height() / h);
            int dw = Math.round(w * scale), dh = Math.round(h * scale);
            int left = b.left + (b.width() - dw) / 2, top = b.top + (b.height() - dh) / 2;
            media.setBounds(left, top, left + dw, top + dh);
        }
        @Override public void setAlpha(int alpha) { media.setAlpha(alpha); }
        @Override public void setColorFilter(android.graphics.ColorFilter filter) { media.setColorFilter(filter); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
        @Override public boolean setVisible(boolean visible, boolean restart) {
            return media.setVisible(visible, restart) | super.setVisible(visible, restart);
        }
        @Override public void invalidateDrawable(Drawable who) { invalidateSelf(); }
        @Override public void scheduleDrawable(Drawable who, Runnable task, long when) { scheduleSelf(task, when); }
        @Override public void unscheduleDrawable(Drawable who, Runnable task) { unscheduleSelf(task); }
    }

    private static void replaceBackground(View view) {
        try {
            if (view == null || isReplacement(view.getBackground())) return;
            Uri uri = ImageStore.uri(Media.BG);
            SlotInfo info = slotInfo(view.getContext(), uri);
            if (info == null) return;
            if (info.mp4) {
                HeroVideo.showBackground(view, uri, info.size, info.identity,
                        ImageStore.scopeEnabled(view.getContext(), ImageStore.BG_RESUME));
                return;
            }
            byte[] bytes = readSlot(view.getContext(), uri);
            if (bytes == null) return;
            Drawable replacement = Media.decode(bytes, Media.BG);
            if (replacement == null) return;
            Drawable wrapper = new HeroDrawable(view.getBackground(), replacement);
            markReplacement(wrapper);
            view.setBackground(wrapper);
            if (replacement instanceof Animatable)
                watch(view, (Animatable) replacement);
            log("background installed");
        } catch (Throwable t) { log("background replacement failed: " + t); }
    }

    private static Drawable decode(Context context, String slot) throws IOException {
        byte[] bytes = readSlot(context, ImageStore.uri(slot));
        return bytes == null || ClipFrames.isMp4(bytes) ? null : Media.decode(bytes, slot);
    }

    static final class SlotInfo {
        final boolean mp4; final long size; final String identity;
        SlotInfo(boolean mp4, long size, String identity) { this.mp4 = mp4; this.size = size; this.identity = identity; }
    }

    /** Reads only the file header and size, so page resumes stay cheap. */
    static SlotInfo slotInfo(Context context, Uri uri) {
        if (context == null) return null;
        try {
            android.os.ParcelFileDescriptor pfd = context.getContentResolver().openFileDescriptor(uri, "r");
            if (pfd == null) return null;
            long size = pfd.getStatSize();
            byte[] head = new byte[16];
            int n;
            String identity = null;
            try (java.io.InputStream in = new android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd)) {
                try {
                    android.system.StructStat stat = android.system.Os.fstat(pfd.getFileDescriptor());
                    identity = stat.st_dev + ":" + stat.st_ino + ":" + stat.st_mtim.tv_sec
                            + ":" + stat.st_mtim.tv_nsec + ":" + size;
                } catch (android.system.ErrnoException ignored) { }
                n = in.read(head);
            }
            if (n < 12) return null;
            return new SlotInfo(ClipFrames.isMp4(head), size, identity);
        } catch (IOException | RuntimeException absent) {
            return null;
        }
    }

    static byte[] readSlot(Context context, Uri uri) throws IOException {
        if (context == null) return null;
        try {
            java.io.InputStream in = context.getContentResolver().openInputStream(uri);
            return in == null ? null : PickerActivity.load(in);
        } catch (java.io.FileNotFoundException absent) {
            return null;
        }
    }

    private static void markReplacement(Drawable d) {
        if (d == null) return;
        synchronized (replacements) { replacements.put(d, Boolean.TRUE); }
    }

    private static boolean isReplacement(Drawable d) {
        if (d == null) return false;
        synchronized (replacements) { return replacements.containsKey(d); }
    }

    private static void sync(View view) {
        Animatable d;
        synchronized (watchers) { d = running.get(view); }
        if (d == null) return;
        if (oneShotImages.contains(d)) {
            // Start exactly once, only after the drawable can actually be drawn.
            if (!d.isRunning() && view.isAttachedToWindow() && view.isShown()
                    && view.getWindowVisibility() == View.VISIBLE && view.getWidth() > 0
                    && view.getHeight() > 0 && oneShotPending.remove(d)) d.start();
            return;
        }
        if (view.isAttachedToWindow() && view.isShown() && view.getWindowVisibility() == View.VISIBLE) { if (!d.isRunning()) d.start(); }
        else if (d.isRunning()) d.stop();
    }

    private static void watchHeroAnimation(ImageView image, HeroDrawable wrapper) {
        if (!(wrapper.media instanceof Animatable)) return;
        Animatable drawable = (Animatable) wrapper.media;
        if (running.get(image) == drawable) sync(image);
        else watch(image, drawable);
    }

    private static void unwatch(View view) {
        synchronized (watchers) {
            View.OnAttachStateChangeListener listener = watchers.remove(view);
            if (listener != null) view.removeOnAttachStateChangeListener(listener);
            Animatable drawable = running.remove(view);
            if (drawable != null && drawable.isRunning()) drawable.stop();
        }
    }

    private static void watch(View view, Animatable drawable) {
        synchronized (watchers) {
            View.OnAttachStateChangeListener prior = watchers.remove(view);
            if (prior != null) view.removeOnAttachStateChangeListener(prior);
            Animatable old = running.put(view, drawable);
            if (old != null && old != drawable) old.stop();
            View.OnAttachStateChangeListener listener = new View.OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(View v) { sync(v); }
                @Override public void onViewDetachedFromWindow(View v) {
                    if (!oneShotImages.contains(drawable)) drawable.stop();
                }
            };
            watchers.put(view, listener);
            view.addOnAttachStateChangeListener(listener);
            Handler main = MAIN;
            if (main != null && view.isAttachedToWindow())
                main.post(() -> sync(view));
        }
    }
}
