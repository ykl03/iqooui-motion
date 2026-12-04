package dev.iqooui.motion;

public final class ReleaseVersionTest {
    private static void expect(boolean expected, String latest, String installed) {
        if (ReleaseVersion.isNewer(latest, installed) != expected)
            throw new AssertionError(latest + " vs " + installed);
    }

    public static void main(String[] args) {
        expect(true, "v2.10.0", "2.9.9");
        expect(true, "v2.2.2", "2.2.1");
        expect(true, "v2.2.2", "2.2.2-test");
        expect(false, "v2.2.2", "2.2.2");
        expect(false, "v2.2.2", "2.2.2+build-1");
        expect(false, "v2.2.1", "2.2.2");
        expect(false, "v2.2.3-rc1", "2.2.2");
        expect(false, "v2.2.3/../../", "2.2.2");
        expect(false, "v999999999999.0.0", "2.2.2");
        expect(false, null, "2.2.2");
        expect(false, "v2.2.3", "unknown");
        expect(true, "v2.3.0", "2.2.3-test");
        expect(false, "v2.3.0", "2.3");
        expect(true, "v2.3.1", "2.3");
        System.out.println("PASS: 14 release version cases");
    }
}
