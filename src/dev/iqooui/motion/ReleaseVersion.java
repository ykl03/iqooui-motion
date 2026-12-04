package dev.iqooui.motion;

final class ReleaseVersion {
    private static final String PART = "(0|[1-9][0-9]{0,8})";
    private static final String CORE = PART + "\\." + PART;
    private static final String PATCH = "\\." + PART;
    private static final java.util.regex.Pattern TAG = java.util.regex.Pattern.compile("v" + CORE + PATCH);
    private static final java.util.regex.Pattern INSTALLED = java.util.regex.Pattern.compile(CORE + "(?:" + PATCH + ")?" + "(?:[-+][0-9A-Za-z][0-9A-Za-z.+-]{0,63})?");

    static boolean validTag(String tag) { return tag != null && TAG.matcher(tag).matches(); }

    static boolean isNewer(String tag, String installed) {
        if (tag == null || installed == null) return false;
        java.util.regex.Matcher remote = TAG.matcher(tag), local = INSTALLED.matcher(installed);
        if (!remote.matches() || !local.matches()) return false;
        for (int i = 1; i <= 3; i++) {
            int comparison = Integer.compare(Integer.parseInt(remote.group(i)), local.group(i) == null ? 0 : Integer.parseInt(local.group(i)));
            if (comparison != 0) return comparison > 0;
        }
        // Same version with build metadata is already stable; a prerelease is not.
        return installed.indexOf('-') >= 0 && (installed.indexOf('+') < 0 || installed.indexOf('-') < installed.indexOf('+'));
    }

    private ReleaseVersion() { }
}
