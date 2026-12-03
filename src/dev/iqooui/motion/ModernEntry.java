package dev.iqooui.motion;

import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;

/** Modern (libxposed API 102) entry point. */
public final class ModernEntry extends XposedModule {
    private String processName;

    @Override public void onModuleLoaded(XposedModuleInterface.ModuleLoadedParam param) {
        processName = param.getProcessName();
    }

    @Override public void onPackageLoaded(XposedModuleInterface.PackageLoadedParam param) {
        String pkg = param.getPackageName();
        if (!AboutHook.isTargetPackage(pkg) || GameDirectCharge.target(pkg, processName)) return;
        try {
            AboutHook.install(this, pkg, param.getDefaultClassLoader());
        } catch (Throwable t) {
            android.util.Log.w("AboutMotion", "Hooks not installed for " + pkg, t);
        }
    }

    @Override public void onPackageReady(XposedModuleInterface.PackageReadyParam param) {
        if (!GameDirectCharge.target(param.getPackageName(), processName)) return;
        try {
            GameDirectCharge.install(this, param.getClassLoader());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            android.util.Log.w("IqoouiDirectCharge", "Stock charging hook unavailable; no request sent", e);
        }
    }
}
