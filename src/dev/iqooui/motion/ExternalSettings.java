package dev.iqooui.motion;

/** Verified vendor settings destinations, not a wildcard over system applications. */
final class ExternalSettings {
    static final String[] PACKAGES = {
        "com.vivo.systemuiplugin", "com.vivo.upslide", "com.vivo.SmartKey",
        "com.vivo.upnpserver", "com.iqoo.powersaving",
        "com.vivo.smartmultiwindow", "com.vivo.gamecube", "com.vivo.familycare.local",
        "com.vivo.assistant", "com.android.phone", "com.vivo.connbase",
        "com.vivo.easyshare", "com.vivo.audiofx", "com.android.contacts"
    };

    static boolean supports(String pkg) {
        for (String supported : PACKAGES) if (supported.equals(pkg)) return true;
        return false;
    }

    static String backgroundScope(String pkg) {
        return "com.android.contacts".equals(pkg) ? "dialer" : "sub";
    }

    static boolean isUiProcess(String pkg, String process) {
        if (!supports(pkg)) return false;
        // connbase hosts its settings Activity in the shared "com.vivo.handoff" process.
        if ("com.vivo.connbase".equals(pkg)) return "com.vivo.handoff".equals(process) || pkg.equals(process);
        if ("com.vivo.smartmultiwindow".equals(pkg) || "com.vivo.familycare.local".equals(pkg))
            return (pkg + ":ui").equals(process);
        return pkg.equals(process);
    }

    static boolean isPage(String pkg, String cls) {
        if (cls == null) return false;
        if ("com.vivo.systemuiplugin".equals(pkg))
            return cls.startsWith("com.vivo.systemui.statusbar.notification.settings.");
        if ("com.vivo.upslide".equals(pkg))
            return cls.startsWith("com.vivo.upslide.navigation.settings.settings.")
                    && !cls.endsWith("GoogleLensBasicsActivity")
                    || cls.equals("com.vivo.upslide.navigation.settings.global.SystemNavigationSettingsActivity");
        if ("com.vivo.SmartKey".equals(pkg)) {
            // These pages have the common vivo window background. Splash/pickers are left alone.
            return cls.equals("com.vivo.SmartKey.smartkey.ui.MainActivity")
                    || cls.equals("com.vivo.SmartKey.backtap.ui.MainActivity")
                    || cls.equals("com.vivo.SmartKey.backtap.ui.SelectedActivity")
                    || cls.equals("com.vivo.SmartKey.actionbutton.ui.SelectedActivity");
        }
        if ("com.vivo.upnpserver".equals(pkg)) {
            // Settings screens only: exclude capture, projection permissions, pairing and remotes.
            return cls.equals("com.vivo.upnpserver.activity.UpnpMainActivity")
                    || cls.equals("com.vivo.upnpserver.activity.MoreActivity");
        }
        if ("com.vivo.smartmultiwindow".equals(pkg))
            return cls.equals("com.vivo.smartmultiwindow.activities.aboutSetting.AboutActiveSplitMainPad")
                    || cls.equals("com.vivo.smartmultiwindow.activities.aboutSetting.AboutActiveFreeformMainPad");
        if ("com.vivo.connbase".equals(pkg))
            return cls.equals("com.vivo.handoff.setting.set.view.HandOffOs5SettingActivity");
        if ("com.android.contacts".equals(pkg))
            // AOSP/vivo dialer page; contacts pickers are excluded.
            return cls.equals("com.android.dialer.TwelveKeyDialer")
                    || cls.equals("com.android.dialer.BBKTwelveKeyDialer");
        if ("com.vivo.connbase".equals(pkg)) {
            // Connection center pages; permission prompts and dialogs are excluded.
            return cls.startsWith("com.vivo.handoff.setting.")
                    || cls.equals("com.vivo.connbase.SettingsPrivacyDirectoryActivity");
        }
        if ("com.vivo.audiofx".equals(pkg)) {
            // Audio quality / effects settings; exclude sheets, dialogs and tip jumpers.
            if (cls.contains("VDialog") || cls.contains("Sheet") || cls.contains("ResponsiveModal")
                    || cls.contains("TipsJumper")) return false;
            return cls.startsWith("com.vivo.audiofx.");
        }
        if ("com.android.phone".equals(pkg)) {
            // Settings pages hosted by the phone process. Never SIM-lock, FDN/PIN,
            // hidden radio menus, password screens or contacts pickers.
            if (!cls.startsWith("com.android.phone") && !cls.startsWith("com.vivo.")) return false;
            if (cls.contains(".fdn.") || cls.contains("Passward") || cls.contains("hiddenmenu")
                    || cls.contains("SimLockUnlock") || cls.endsWith("RadioInfo")
                    || cls.contains("SatelliteConfigViewer") || cls.contains("SimContacts")
                    || cls.contains("PickSmsSubscription")) return false;
            return cls.contains("Setting");
        }
        if ("com.vivo.assistant".equals(pkg))
            return cls.equals("com.vivo.assistant.settings.AtomicNotificationSettingsActivity");
        if ("com.vivo.gamecube".equals(pkg))
            return cls.equals("com.vivo.gamecube.GameCubeMainActivity");
        if ("com.vivo.familycare.local".equals(pkg))
            // Default is the manifest alias; the runtime Activity class is the target.
            return cls.equals("com.vivo.familycare.local.view.TimeManagerForSettingActivity");
        if ("com.iqoo.powersaving".equals(pkg)) {
            // No service callbacks or battery calibration/permission/transition activities.
            return cls.equals("com.iqoo.powersaving.PowerSavingManagerActivity")
                    || cls.equals("com.iqoo.powersaving.BatteryHealthSettingsActivity")
                    || cls.equals("com.iqoo.powersaving.PowerDirectorManagerActivity")
                    || cls.equals("com.iqoo.powersaving.PowerManagerSettingsActivity")
                    || cls.equals("com.iqoo.powersaving.UpSlidePowerManagerActivity")
                    || cls.equals("com.iqoo.powersaving.BackgroundHighUsageActivity")
                    || cls.equals("com.iqoo.powersaving.Intelaie.BatterySmartChargeSettingsActivity")
                    || cls.equals("com.iqoo.powersaving.fuelgauge.PowerUsageSummaryActivity")
                    || cls.equals("com.iqoo.powersaving.PowerRankActivity");
        }
        return false;
    }

    private ExternalSettings() { }
}
