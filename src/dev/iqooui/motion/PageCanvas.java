package dev.iqooui.motion;

import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import java.util.ArrayDeque;
import java.util.WeakHashMap;

/** Clears only verified full-screen opaque page canvases on whitelisted vendor settings pages. */
final class PageCanvas {
    private static final WeakHashMap<View, Drawable> SAVED = new WeakHashMap<>();

    static boolean applies(String pkg) {
        return "com.vivo.gamecube".equals(pkg) || "com.vivo.assistant".equals(pkg)
                || "com.android.phone".equals(pkg) || "com.vivo.connbase".equals(pkg)
                || "com.android.contacts".equals(pkg);
    }

    static void prepare(final View root) {
        walk(root, true);
        // Preference lists inflate after onPostResume; retry briefly, scoped only.
        for (long delay : new long[]{250, 700}) root.postDelayed(() -> {
            if (root.isAttachedToWindow() && ImageStore.scopeEnabled(root.getContext(), "sub")) {
                walk(root, true);
            }
        }, delay);
    }

    static void restore(View root) { walk(root, false); }

    private static void walk(View root, boolean enable) {
        ArrayDeque<View> todo = new ArrayDeque<>(); todo.add(root);
        while (!todo.isEmpty()) {
            View view = todo.removeFirst();
            if (view != root) {
                if (!enable) {
                    Drawable original = SAVED.remove(view);
                    if (original != null && view.getBackground() == null) view.setBackground(original);
                } else if (root.getWidth() > 0 && root.getHeight() > 0
                        && view.getWidth() >= root.getWidth() * .85f
                        && view.getHeight() >= root.getHeight() * .85f
                        && view.getBackground() != null
                        && isPageCanvas(view)) {
                    SAVED.put(view, view.getBackground());
                    view.setBackground(null);
                }
            }
            if (view instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) view;
                for (int i=0; i<group.getChildCount(); i++) todo.add(group.getChildAt(i));
            }
        }
    }

    /** Only verified page-root containers, never cards, toolbars or preference rows. */
    private static boolean isPageCanvas(View view) {
        try {
            String owner = view.getResources().getResourcePackageName(view.getId());
            String entry = view.getResources().getResourceEntryName(view.getId());
            if ("com.android.contacts".equals(owner))
                return !entry.contains("toolbar") && !entry.contains("tool_bar")
                        && !entry.contains("title") && !entry.contains("dialpad_key");
            if ("com.android.phone".equals(owner))
                return "preferenceContent".equals(entry) || "recycler_view_nested_layout".equals(entry)
                        || "recycler_view".equals(entry);
            if ("com.vivo.assistant".equals(owner))
                return "base_group".equals(entry) || "atomic_notification_settings".equals(entry);
            if ("com.vivo.gamecube".equals(owner))
                return "main_activity_root".equals(entry) || "settings_rootview".equals(entry)
                        || "settings_list_fragment".equals(entry) || "container".equals(entry);
            return false;
        } catch (RuntimeException noId) {
            // Anonymous full-screen color wrapper observed on the GameCube settings list.
            return view.getId() == View.NO_ID && view instanceof ViewGroup
                    && view.getBackground() instanceof ColorDrawable;
        }
    }

    private PageCanvas() { }
}