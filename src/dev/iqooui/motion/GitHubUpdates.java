package dev.iqooui.motion;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;

/** Checks public release metadata only. Never downloads or installs APKs. */
final class GitHubUpdates {
    private static final String REPO = "ykl03/iqooui-motion";
    private static final int MAX_BYTES = 256 * 1024;

    static String releasePage(String tag) {
        if (!ReleaseVersion.validTag(tag)) throw new IllegalArgumentException("Invalid release tag");
        return "https://github.com/" + REPO + "/releases/tag/" + tag;
    }

    static String latestStableTag() throws Exception {
        URL url = new URL("https://api.github.com/repos/" + REPO + "/releases/latest");
        HttpsURLConnection conn = (HttpsURLConnection) url.openConnection();
        try {
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(5000);
            conn.setRequestProperty("Accept", "application/vnd.github+json");
            conn.setRequestProperty("User-Agent", "iqooui-motion-update-check");
            if (conn.getResponseCode() != 200) throw new IOException("GitHub response unavailable");
            try (InputStream in = conn.getInputStream()) {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                byte[] buffer = new byte[4096];
                for (int count; (count = in.read(buffer)) != -1; ) {
                    if (bytes.size() + count > MAX_BYTES) throw new IOException("Release metadata too large");
                    bytes.write(buffer, 0, count);
                }
                JSONObject json = new JSONObject(new String(bytes.toByteArray(), StandardCharsets.UTF_8));
                String tag = json.getString("tag_name");
                if (json.getBoolean("draft") || json.getBoolean("prerelease") || !ReleaseVersion.validTag(tag))
                    throw new IOException("No valid stable release");
                return tag;
            }
        } finally { conn.disconnect(); }
    }

    private GitHubUpdates() { }
}
