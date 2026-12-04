package dev.iqooui.motion;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import java.io.File;
import java.io.FileNotFoundException;

public final class ImageStore extends ContentProvider {
    static final String[] CLIENTS = {"com.android.settings", "com.android.incallui", "com.android.phone", "com.greenpoint.android.mc10086.activity"};
    static final String AUTH = "io.github.ykl03.iqoo_motion.images";
    static final String HERO_LOOP = "hero_loop";
    static final String HERO_AUTOPLAY = "hero_autoplay";
    static final String HERO_SOUND = "hero_sound";
    static final String BG_RESUME = "bg_resume";
    static final String VOLUME = "volume";
    static final String HERO_AUDIO = "hero_audio";
    static final String CHARGE_ON_GAME = "experimental_charge_on_game";
    static final String CHARGE_MARKER = "experimental-charge.enabled";
    private static final String[] SCOPES = {"home", "about", "sub", "dialer", HERO_LOOP, HERO_AUTOPLAY, HERO_SOUND, BG_RESUME, CHARGE_ON_GAME};
    static Uri uri(String slot) { return new Uri.Builder().scheme("content").authority(AUTH).appendPath(slot).build(); }
    static Uri volumeUri() { return new Uri.Builder().scheme("content").authority(AUTH).appendPath(VOLUME).build(); }
    static Uri scopeUri(String scope) { return new Uri.Builder().scheme("content").authority(AUTH).appendPath("scope_" + scope).build(); }
    static boolean scopeEnabled(android.content.Context context, String scope) {
        try (java.io.InputStream in = context.getContentResolver().openInputStream(scopeUri(scope))) { return in != null; }
        catch (java.io.IOException | SecurityException e) { return false; }
    }
    @Override public boolean onCreate() {
        try {
            File f = new File(getContext().getCacheDir(), "scope_enabled");
            try (java.io.FileOutputStream out = new java.io.FileOutputStream(f)) { out.write(1); }
        } catch (java.io.IOException ignored) { }
        return true;
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode) || uri == null || !AUTH.equals(uri.getAuthority()) || uri.getPathSegments().size() != 1)
            throw new SecurityException("Read-only fixed slots only");
        int uid = Binder.getCallingUid();
        String caller = getCallingPackageSafely();
        String slot = uri.getLastPathSegment();
        if (HERO_AUDIO.equals(slot)) {
            // The selected audio is private to this app and the Settings card.
            if (uid != getContext().getApplicationInfo().uid
                    && !("com.android.settings".equals(normalizeCaller(caller)) && authorized(caller, uid)))
                throw new SecurityException("Not allowed to read card audio");
            return ParcelFileDescriptor.open(new File(getContext().getFilesDir(), HERO_AUDIO), ParcelFileDescriptor.MODE_READ_ONLY);
        }
        if (VOLUME.equals(slot)) {
            if (uid != getContext().getApplicationInfo().uid && !authorized(caller, uid))
                throw new SecurityException("Not allowed to read playback volume");
            return ParcelFileDescriptor.open(new File(getContext().getFilesDir(), VOLUME), ParcelFileDescriptor.MODE_READ_ONLY);
        }
        if (slot.startsWith("scope_")) {
            String scope = slot.substring(6);
            if (CHARGE_ON_GAME.equals(scope) && uid != getContext().getApplicationInfo().uid
                    && !(GameDirectCharge.PKG.equals(normalizeCaller(caller)) && authorized(caller, uid)))
                throw new SecurityException("GameCube preference is private");
            if (!isScope(scope) || !scopeEnabledLocal(scope)) throw new FileNotFoundException();
            if (uid != getContext().getApplicationInfo().uid && !authorized(caller, uid))
                throw new SecurityException("Not allowed to read scope state");
            return ParcelFileDescriptor.open(new File(getContext().getCacheDir(), "scope_enabled"), ParcelFileDescriptor.MODE_READ_ONLY);
        }
        if (!Media.valid(slot) || !authorized(caller, uid)
                || (("com.greenpoint.android.mc10086.activity".equals(normalizeCaller(caller))
                || ExternalSettings.supports(normalizeCaller(caller))) && Media.HERO.equals(slot)))
            throw new SecurityException("System UI clients may read selected images only");
        return ParcelFileDescriptor.open(new File(getContext().getFilesDir(), slot), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    private boolean isScope(String scope) { for (String s : SCOPES) if (s.equals(scope)) return true; return false; }
    private boolean scopeEnabledLocal(String scope) {
        if (CHARGE_ON_GAME.equals(scope))
            return new File(getContext().getFilesDir(), CHARGE_MARKER).isFile();
        File marker = new File(getContext().getFilesDir(), "scope_" + scope + ".disabled");
        return (scope.equals("dialer") || BG_RESUME.equals(scope)) ? marker.exists() : !marker.exists();
    }
    private String getCallingPackageSafely() {
        try { return getCallingPackage(); }
        catch(SecurityException ignored) { return null; }
    }
    private boolean authorized(String caller, int uid) {
        if(uid==Process.SYSTEM_UID && caller==null) return true;
        String normalized=normalizeCaller(caller);
        if(caller!=null && normalized==null) return false;
        if(normalized!=null) return hasAllowedPackageForUid(normalized,uid);
        // Settings may share uid=1000 with other platform packages; Android then cannot
        // identify one caller package, so validate the UID against the explicit allowlist.
        for(String allowed:CLIENTS) if(hasAllowedPackageForUid(allowed,uid)) return true;
        for(String allowed:ExternalSettings.PACKAGES) if(hasAllowedPackageForUid(allowed,uid)) return true;
        return false;
    }
    private String normalizeCaller(String caller) {
        if(caller==null) return null;
        for(String allowed:CLIENTS) if(caller.equals(allowed) || caller.startsWith(allowed+":" )) return allowed;
        for (String allowed : ExternalSettings.PACKAGES)
            if (caller.equals(allowed) || caller.startsWith(allowed + ":")) return allowed;
        return null;
    }
    private boolean hasAllowedPackageForUid(String pkg,int uid) {
        long identity=Binder.clearCallingIdentity();
        try {
            ApplicationInfo app=getContext().getPackageManager().getApplicationInfo(pkg,0);
            if (app.uid != uid) return false;
            if ((app.flags & ApplicationInfo.FLAG_SYSTEM) != 0) return true;
            if (!"com.greenpoint.android.mc10086.activity".equals(pkg)) return false;
            android.content.Intent dial = new android.content.Intent(android.content.Intent.ACTION_DIAL);
            android.content.pm.ResolveInfo resolved = getContext().getPackageManager()
                    .resolveActivity(dial, PackageManager.MATCH_DEFAULT_ONLY);
            return resolved != null && resolved.activityInfo != null
                    && pkg.equals(resolved.activityInfo.packageName);
        } catch(PackageManager.NameNotFoundException e) { return false; }
        finally { Binder.restoreCallingIdentity(identity); }
    }
    @Override public String getType(Uri u) { return null; }
    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String order) { throw new UnsupportedOperationException(); }
    @Override public Uri insert(Uri u, ContentValues v) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri u, String s, String[] a) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { throw new UnsupportedOperationException(); }
}
