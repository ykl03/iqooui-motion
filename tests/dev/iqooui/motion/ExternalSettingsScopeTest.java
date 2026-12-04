package dev.iqooui.motion;

public final class ExternalSettingsScopeTest {
    private static void check(boolean ok) { if (!ok) throw new AssertionError(); }

    public static void main(String[] args) {
        String contacts = "com.android.contacts";
        check(ExternalSettings.supports(contacts));
        check(ExternalSettings.isPage(contacts, "com.android.dialer.BBKTwelveKeyDialer"));
        check(ExternalSettings.isPage(contacts, "com.android.dialer.TwelveKeyDialer"));
        check(!ExternalSettings.isPage(contacts, "com.android.contacts.ContactPickerActivity"));
        check("dialer".equals(ExternalSettings.backgroundScope(contacts)));
        for (String pkg : ExternalSettings.PACKAGES) {
            if (!contacts.equals(pkg)) check("sub".equals(ExternalSettings.backgroundScope(pkg)));
        }
        System.out.println("PASS: dialer routing and other vendor scopes");
    }
}
