package dev.iqooui.motion;

import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;

/** Modern (libxposed API 102) entry point. */
public final class ModernEntry extends XposedModule {

    @Override public void onPackageLoaded(XposedModuleInterface.PackageLoadedParam param) {
        String pkg = param.getPackageName();
        if (!AboutHook.isTargetPackage(pkg)) return;
        try {
            AboutHook.install(this, pkg, param.getDefaultClassLoader());
        } catch (Throwable t) {
            android.util.Log.w("AboutMotion", "Hooks not installed for " + pkg, t);
        }
    }
}
