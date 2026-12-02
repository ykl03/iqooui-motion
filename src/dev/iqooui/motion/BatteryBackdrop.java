package dev.iqooui.motion;

import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import java.util.ArrayDeque;
import java.util.WeakHashMap;

/** Remove only verified whole-page list canvas colors, never preference/card backgrounds. */
final class BatteryBackdrop {
    private static final WeakHashMap<View, Drawable> SAVED = new WeakHashMap<>();
    static void prepare(View root) {
        walk(root, true);
        // Preferences can inflate after Activity.onPostResume. Keep retries bounded and scope-aware.
        for (long delay : new long[]{200, 600}) root.postDelayed(() -> {
            if (root.isAttachedToWindow() && ImageStore.scopeEnabled(root.getContext(), "sub"))
                walk(root, true);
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
                } else if (isPageCanvas(view)
                        && root.getWidth() > 0 && root.getHeight() > 0
                        && view.getWidth() >= root.getWidth() * .85f
                        && view.getHeight() >= root.getHeight() * .85f
                        && view.getBackground() instanceof ColorDrawable) {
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
    private static boolean isPageCanvas(View view) {
        // Observed preference wrapper: anonymous full-screen LinearLayout directly under
        // content_container, with the framework list_container as its direct child.
        if (view.getId() == View.NO_ID && view instanceof LinearLayout
                && view.getParent() instanceof View && hasId((View)view.getParent(),
                        "com.iqoo.powersaving", "content_container")) {
            ViewGroup group = (ViewGroup)view;
            for (int i=0; i<group.getChildCount(); i++)
                if (hasId(group.getChildAt(i), "android", "list_container")) return true;
        }
        return hasId(view, "android", "list_container")
                || hasId(view, "com.iqoo.powersaving", "content_container")
                || hasId(view, "com.iqoo.powersaving", "recycler_view_nested_layout_container")
                || hasId(view, "com.iqoo.powersaving", "recycler_view_setting");
    }
    private static boolean hasId(View view, String owner, String entry) {
        try {
            return owner.equals(view.getResources().getResourcePackageName(view.getId()))
                    && entry.equals(view.getResources().getResourceEntryName(view.getId()));
        } catch (RuntimeException absent) { return false; }
    }
    private BatteryBackdrop() { }
}
