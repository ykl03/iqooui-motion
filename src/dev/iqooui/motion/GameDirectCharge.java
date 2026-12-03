package dev.iqooui.motion;

import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Log;
import io.github.libxposed.api.XposedModule;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/** Uses only the matching stock GameCube sidebar action, including its confirmation. */
final class GameDirectCharge {
    static final String PKG = "com.vivo.gamecube";
    private static final String TAG = "IqoouiDirectCharge";
    static boolean target(String pkg, String process) {
        return PKG.equals(pkg) && (PKG + ":assistantui").equals(process);
    }

    static void install(XposedModule module, ClassLoader loader) throws ReflectiveOperationException {
        Class<?> manager = Class.forName("com.vivo.gameassistant.r", false, loader);
        Class<?> controller = Class.forName("if.c", false, loader);
        Class<?> callback = Class.forName("fi.e", false, loader);
        Method lifecycle = method(manager, "x1", void.class, boolean.class);
        Method current = method(manager, "c0", controller);
        Method open = method(controller, "isOpen", boolean.class);
        Method request = method(controller, "p0", void.class, boolean.class, callback);
        Field context = manager.getDeclaredField("U");
        if (context.getType() != Context.class || Modifier.isStatic(context.getModifiers())) return;
        context.setAccessible(true);
        Handler main = new Handler(Looper.getMainLooper());
        final class Watch extends BroadcastReceiver {
            final GamePowerSession session = new GamePowerSession();
            Object owner;
            Context app;
            final Runnable attempt = this::requestIfEligible;

            void enter(Object managerObject) {
                if (owner == managerObject) return;
                leave();
                try {
                    Context c = (Context) context.get(managerObject);
                    if (c == null || !PKG.equals(c.getPackageName())
                            || (c.getApplicationInfo().flags & ApplicationInfo.FLAG_SYSTEM) == 0
                            || !ImageStore.scopeEnabled(c, ImageStore.CHARGE_ON_GAME)) return;
                    Context application = c.getApplicationContext();
                    if (application == null) return;
                    IntentFilter filter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
                    filter.addAction(Intent.ACTION_POWER_DISCONNECTED);
                    filter.addAction(Intent.ACTION_SCREEN_OFF);
                    Intent battery = Build.VERSION.SDK_INT >= 33
                            ? application.registerReceiver(this, filter, Context.RECEIVER_NOT_EXPORTED)
                            : application.registerReceiver(this, filter);
                    app = application;
                    owner = managerObject;
                    session.enter();
                    update(battery);
                    Log.i(TAG, "Watching wired power in game");
                } catch (Exception | LinkageError e) { leave(); Log.w(TAG, "Watch unavailable", e); }
            }
            void leave() {
                main.removeCallbacks(attempt);
                session.leave();
                owner = null;
                Context previous = app;
                app = null;
                if (previous != null) try { previous.unregisterReceiver(this); }
                catch (RuntimeException ignored) { }
            }
            void update(Intent battery) {
                session.power(wired(battery));
                if (session.pending()) {
                    if (!main.hasCallbacks(attempt)) main.postDelayed(attempt, 250);
                } else main.removeCallbacks(attempt);
            }
            @Override public void onReceive(Context c, Intent event) {
                if (app == null || event == null) return;
                if (Intent.ACTION_SCREEN_OFF.equals(event.getAction())) leave();
                else if (Intent.ACTION_POWER_DISCONNECTED.equals(event.getAction())) update(null);
                else if (Intent.ACTION_BATTERY_CHANGED.equals(event.getAction())) update(event);
            }
            void requestIfEligible() {
                if (!session.pending() || app == null) return;
                try {
                    Intent battery = app.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
                    if (!wired(battery)) { update(null); return; }
                    // Evaluate only once for this entry or plug-in, even if we decide not to request.
                    // Later battery updates (for example crossing 20%) are not new triggers.
                    if (!session.claim()) return;
                    if (!ImageStore.scopeEnabled(app, ImageStore.CHARGE_ON_GAME)) { leave(); return; }
                    PowerManager pm = app.getSystemService(PowerManager.class);
                    KeyguardManager keyguard = app.getSystemService(KeyguardManager.class);
                    if (Build.VERSION.SDK_INT < 29 || pm == null || !pm.isInteractive()
                            || keyguard == null || keyguard.isKeyguardLocked()) return;
                    if (!GamePowerSession.eligible(battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1),
                            battery.getIntExtra(BatteryManager.EXTRA_SCALE, -1),
                            battery.getBooleanExtra(BatteryManager.EXTRA_PRESENT, false)
                                    && battery.getIntExtra(BatteryManager.EXTRA_HEALTH, -1) == BatteryManager.BATTERY_HEALTH_GOOD)) return;
                    Object stock = current.invoke(owner);
                    if (stock == null || Boolean.TRUE.equals(open.invoke(stock))) return;
                    request.invoke(stock, true, null);
                    Log.i(TAG, "Sent stock sidebar request; actual power mode is managed by OriginOS");
                } catch (Exception | LinkageError e) { Log.w(TAG, "Stock request skipped", e); }
            }
        }
        Watch watch = new Watch();
        module.hook(lifecycle).intercept(chain -> {
            boolean entering = Boolean.TRUE.equals(chain.getArg(0));
            Object owner = chain.getThisObject();
            boolean onMain = Looper.myLooper() == main.getLooper();
            if (!entering) {
                if (onMain) watch.leave(); else main.post(watch::leave);
            }
            Object result = chain.proceed();
            // Stock game UI lifecycle runs on main. Unknown threading is ignored for enable.
            if (entering && onMain) watch.enter(owner);
            return result;
        });
        Log.i(TAG, "Stock game lifecycle hook installed");
    }

    private static Method method(Class<?> owner, String name, Class<?> result, Class<?>... args)
            throws ReflectiveOperationException {
        Method m = owner.getDeclaredMethod(name, args);
        if (m.getReturnType() != result || Modifier.isStatic(m.getModifiers())) throw new NoSuchMethodException(name);
        m.setAccessible(true);
        return m;
    }
    private static boolean wired(Intent intent) {
        int plug = intent == null ? 0 : intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
        return plug == BatteryManager.BATTERY_PLUGGED_AC || plug == BatteryManager.BATTERY_PLUGGED_USB;
    }
    private GameDirectCharge() { }
}
