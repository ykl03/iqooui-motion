package dev.iqooui.motion;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import android.system.Os;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Settings UI: hero card, page backgrounds, playback options. */
public final class PickerActivity extends Activity {
    private static final int PICK_HERO = 101, PICK_BG = 102, PICK_AUDIO = 103, EXPORT_BACKUP = 104, IMPORT_BACKUP = 105;
    private static final int BG_COLOR = 0xFFF4F6FB, CARD = 0xFFFFFFFF, TEXT = 0xFF17181C,
            SUB = 0xFF6B7280, ACCENT = 0xFF4C63E6, LINE = 0xFFE8EAF1;
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final ExecutorService UPDATE_IO = Executors.newSingleThreadExecutor();
    private static final long UPDATE_INTERVAL = 24 * 60 * 60 * 1000L;
    private boolean checkingUpdates, resumed;
    private LinearLayout panel;
    private TextView heroStatus, bgStatus, volumeLabel, audioStatus;
    private Button heroPick, bgPick, heroClear, bgClear, audioPick, audioClear;
    private SeekBar volumeBar;
    private boolean busy;
    private Switch heroLoop, heroAutoplay, heroSound;
    private Switch homeBackground, aboutBackground, subBackground, dialerBackground, backgroundResume;

    private int dp(int value) { return (int)(value * getResources().getDisplayMetrics().density + .5f); }

    private GradientDrawable rounded(int color, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radius * getResources().getDisplayMetrics().density);
        return d;
    }
    private TextView label(String value, int size, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(value); v.setTextSize(size); v.setTextColor(color);
        if (bold) v.setTypeface(v.getTypeface(), android.graphics.Typeface.BOLD);
        return v;
    }
    private LinearLayout card() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(rounded(CARD, 20));
        box.setPadding(dp(18), dp(16), dp(18), dp(16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(14);
        panel.addView(box, lp);
        return box;
    }
    private TextView section(LinearLayout parent, String title) {
        TextView t = label(title, 13, SUB, true);
        t.setPadding(dp(6), dp(2), 0, dp(8));
        parent.addView(t);
        return t;
    }
    private Switch switchRow(LinearLayout parent, String title, String note, boolean checked,
            android.widget.CompoundButton.OnCheckedChangeListener listener) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, dp(10), 0, dp(6));
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView t = label(title, 16, TEXT, false);
        head.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Switch sw = new Switch(this);
        sw.setChecked(checked);
        head.addView(sw);
        row.addView(head);
        if (note != null) {
            TextView n = label(note, 12, SUB, false);
            n.setPadding(0, dp(2), dp(8), 0);
            row.addView(n);
        }
        parent.addView(row);
        sw.setOnCheckedChangeListener(listener);
        return sw;
    }
    private Button button(LinearLayout parent, String title, boolean primary, View.OnClickListener action) {
        Button b = new Button(this);
        b.setText(title);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setTextColor(primary ? Color.WHITE : ACCENT);
        b.setBackground(rounded(primary ? ACCENT : 0xFFEFF1FE, 14));
        b.setStateListAnimator(null);
        b.setOnClickListener(action);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
        lp.topMargin = dp(8);
        parent.addView(b, lp);
        return b;
    }
    private LinearLayout buttonRow(LinearLayout parent) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(6);
        parent.addView(row, lp);
        return row;
    }
    private Button rowButton(LinearLayout row, String title, boolean primary, View.OnClickListener action) {
        Button b = new Button(this);
        b.setText(title);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setTextColor(primary ? Color.WHITE : ACCENT);
        b.setBackground(rounded(primary ? ACCENT : 0xFFEFF1FE, 14));
        b.setStateListAnimator(null);
        b.setOnClickListener(action);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(44), 1f);
        lp.rightMargin = dp(6);
        row.addView(b, lp);
        return b;
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG_COLOR);
        scroll.setFitsSystemWindows(true);
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(16), dp(18), dp(16), dp(28));
        scroll.addView(panel);
        setContentView(scroll);

        // Header
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(0, dp(4), 0, dp(18));
        ImageView icon = new ImageView(this);
        icon.setImageResource(getApplicationInfo().icon);
        header.addView(icon, new LinearLayout.LayoutParams(dp(52), dp(52)));
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(dp(14), 0, 0, 0);
        titles.addView(label("iqooui动图", 22, TEXT, true));
        titles.addView(label("顶部卡片与设置页面动图背景", 13, SUB, false));
        header.addView(titles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        panel.addView(header);

        // Playback card
        LinearLayout play = card();
        section(play, "顶部卡片播放");
        heroLoop = switchRow(play, "循环播放", "关闭后只播一次，停在最后一帧", ImageStore.scopeEnabled(this, ImageStore.HERO_LOOP), null);
        heroAutoplay = switchRow(play, "进入关于本机时自动播放", "关闭后只显示静态封面", ImageStore.scopeEnabled(this, ImageStore.HERO_AUTOPLAY), null);
        heroSound = switchRow(play, "播放 MP4 音频", "自定义音频优先；GIF、WebP 和页面背景始终无声", ImageStore.scopeEnabled(this, ImageStore.HERO_SOUND), null);
        LinearLayout volumeRow = new LinearLayout(this);
        volumeRow.setOrientation(LinearLayout.VERTICAL);
        volumeRow.setPadding(0, dp(8), 0, 0);
        volumeLabel = label("音量 50%", 14, SUB, false);
        volumeRow.addView(volumeLabel);
        volumeBar = new SeekBar(this);
        volumeBar.setMax(100);
        volumeBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                volumeLabel.setText("音量 " + value + "%");
                if (fromUser) writeVolume(value / 100f);
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { }
        });
        int saved = Math.round(readVolume() * 100);
        volumeBar.setProgress(saved);
        volumeLabel.setText("音量 " + saved + "%");
        volumeRow.addView(volumeBar);
        play.addView(volumeRow);
        audioStatus = label("", 13, SUB, false);
        audioStatus.setPadding(0, dp(10), 0, 0);
        play.addView(audioStatus);
        LinearLayout audioRow = buttonRow(play);
        audioPick = rowButton(audioRow, "选择音频", true, v -> {
            try { startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType("audio/*"), PICK_AUDIO); }
            catch (RuntimeException e) { notifyUser("找不到系统文件选择器"); }
        });
        audioClear = rowButton(audioRow, "恢复原声", false, v -> clear(ImageStore.HERO_AUDIO));

        // Hero card
        LinearLayout hero = card();
        section(hero, "顶部卡片图片");
        heroStatus = label("", 15, SUB, false);
        hero.addView(label("推荐尺寸：1248 × 699 像素以上（约 16:9），横图效果最好", 12, SUB, false));
        hero.addView(heroStatus);
        LinearLayout heroRow = buttonRow(hero);
        heroPick = rowButton(heroRow, "选择", true, v -> pick(PICK_HERO));
        heroClear = rowButton(heroRow, "清除", false, v -> clear(Media.HERO));

        // Page backgrounds
        LinearLayout pages = card();
        section(pages, "页面背景");
        homeBackground = switchRow(pages, "设置主页", null, ImageStore.scopeEnabled(this, "home"), null);
        aboutBackground = switchRow(pages, "关于本机", null, ImageStore.scopeEnabled(this, "about"), null);
        subBackground = switchRow(pages, "二级及更深页面", null, ImageStore.scopeEnabled(this, "sub"), null);
        dialerBackground = switchRow(pages, "拨号器", "默认关闭", ImageStore.scopeEnabled(this, "dialer"), null);
        backgroundResume = switchRow(pages, "视频背景续播", "默认关闭。同一进程内进出设置页面时接着上次位置播放，离开时暂停。",
                ImageStore.scopeEnabled(this, ImageStore.BG_RESUME), null);
        pages.addView(label("推荐尺寸：1440 × 3168 像素（与屏幕同比例，竖图更清晰）", 12, SUB, false));
        bgStatus = label("", 15, SUB, false);
        bgStatus.setPadding(0, dp(10), 0, 0);
        pages.addView(bgStatus);
        LinearLayout bgRow = buttonRow(pages);
        bgPick = rowButton(bgRow, "选择背景", true, v -> pick(PICK_BG));
        bgClear = rowButton(bgRow, "清除", false, v -> clear(Media.BG));

        LinearLayout charge = card();
        section(charge, "游戏直驱供电");
        Switch chargeSwitch = switchRow(charge, "游戏前台自动请求直驱供电",
                "默认关闭。先插线再进游戏、或游戏中插线均可触发。保留原厂确认，实际状态由系统决定。",
                ImageStore.scopeEnabled(this, ImageStore.CHARGE_ON_GAME), null);
        chargeSwitch.setOnCheckedChangeListener((button, checked) -> {
            File marker = new File(getFilesDir(), ImageStore.CHARGE_MARKER);
            try {
                if (checked && !marker.isFile() && !marker.createNewFile()) throw new IOException();
                if (!checked && marker.exists() && !marker.delete()) throw new IOException();
            } catch (IOException | SecurityException ex) {
                notifyUser("无法保存直驱供电设置，请重新进入页面确认");
            }
        });

        LinearLayout updates = card();
        section(updates, "应用更新");
        updates.addView(label("当前版本：" + installedVersion(), 13, SUB, false));
        switchRow(updates, "自动检查更新", "打开应用时检查 GitHub 正式版，最多每天一次。",
                updatePrefs().getBoolean("auto", true), (button, enabled) -> {
                    updatePrefs().edit().putBoolean("auto", enabled).apply();
                    if (enabled) checkUpdates(false);
                });
        button(updates, "检查更新", false, v -> checkUpdates(true));

        LinearLayout migration = card();
        section(migration, "素材与设置迁移");
        migration.addView(label("备份包含卡片、背景、音频及显示设置。直驱供电、更新偏好和 LSPosed 作用域不迁移。", 13, SUB, false));
        button(migration, "导出备份", false, v -> pickBackup(true));
        button(migration, "导入备份", false, v -> pickBackup(false));

        // Footer
        LinearLayout footer = card();
        section(footer, "说明");
        TextView note = label("支持图片、GIF、WebP 和 MP4。MP4 或壁纸引擎 mpkg 最大 500 MB，不限制时长，长边不超过 3840 像素；mpkg 只取其中内嵌的 MP4。自定义音频最大 16 MiB，页面背景保持静音。"
                + "清除仅还原系统图，不会改动主题包。修改后重新进入对应页面生效。", 13, SUB, false);
        note.setLineSpacing(dp(3), 1f);
        footer.addView(note);
        button(footer, "打开关于手机", false, v -> openAbout());

        bindSwitch(heroLoop, ImageStore.HERO_LOOP);
        bindSwitch(heroAutoplay, ImageStore.HERO_AUTOPLAY);
        bindSwitch(heroSound, ImageStore.HERO_SOUND);
        bindSwitch(homeBackground, "home");
        bindSwitch(aboutBackground, "about");
        bindSwitch(subBackground, "sub");
        bindSwitch(dialerBackground, "dialer");
        bindSwitch(backgroundResume, ImageStore.BG_RESUME);
        refresh();
    }

    private void bindSwitch(Switch sw, String scope) {
        if (sw == null) return;
        sw.setOnCheckedChangeListener((button, enabled) -> {
            setScope(scope, enabled);
            if (ImageStore.HERO_SOUND.equals(scope)) updateVolumeState();
        });
    }
    private void updateVolumeState() {
        boolean enabled = heroSound != null && heroSound.isChecked();
        if (volumeBar != null) volumeBar.setEnabled(enabled);
        if (volumeLabel != null) volumeLabel.setAlpha(enabled ? 1f : .4f);
    }
    private float readVolume() {
        try (InputStream in = new java.io.FileInputStream(new File(getFilesDir(), ImageStore.VOLUME))) {
            return Math.max(0f, Math.min(1f, Float.parseFloat(new String(load(in), StandardCharsets.UTF_8).trim())));
        } catch (IOException | RuntimeException e) { return 0.5f; }
    }
    private void writeVolume(float value) {
        try (FileOutputStream out = new FileOutputStream(new File(getFilesDir(), ImageStore.VOLUME))) {
            out.write(String.valueOf(value).getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) { notifyUser("无法保存音量"); }
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        if (heroStatus != null) refresh();
        checkUpdates(false);
    }

    @Override protected void onPause() {
        resumed = false;
        super.onPause();
    }

    private android.content.SharedPreferences updatePrefs() {
        return getSharedPreferences("updates", MODE_PRIVATE);
    }

    private String installedVersion() {
        try {
            String version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            return version == null ? "未知" : version;
        } catch (android.content.pm.PackageManager.NameNotFoundException e) { return "未知"; }
    }

    private void checkUpdates(boolean manual) {
        if (checkingUpdates) { if (manual) notifyUser("正在检查更新…"); return; }
        android.content.SharedPreferences prefs = updatePrefs();
        long now = System.currentTimeMillis(), last = prefs.getLong("last_check", 0L);
        if (!manual && (!prefs.getBoolean("auto", true)
                || (now >= last && now - last < UPDATE_INTERVAL))) return;
        prefs.edit().putLong("last_check", now).apply();
        checkingUpdates = true;
        if (manual) notifyUser("正在检查更新…");
        UPDATE_IO.execute(() -> {
            String tag = null;
            try { tag = GitHubUpdates.latestStableTag(); }
            catch (Exception ignored) { }
            final String latest = tag;
            runOnUiThread(() -> {
                checkingUpdates = false;
                if (!resumed || isFinishing() || isDestroyed()) return;
                if (!manual && !prefs.getBoolean("auto", true)) return;
                if (latest == null) {
                    if (manual) notifyUser("无法连接 GitHub 或读取正式版，请稍后重试");
                } else if (ReleaseVersion.isNewer(latest, installedVersion())) {
                    if (manual || !latest.equals(prefs.getString("skipped_tag", ""))) showUpdate(latest);
                } else if (manual) notifyUser("没有可用的正式版更新");
            });
        });
    }

    private void showUpdate(String tag) {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(24), dp(14), dp(24), 0);
        body.addView(label("当前：" + installedVersion() + "    最新：" + tag.substring(1)
                + "\n前往 GitHub 下载新版 APK。", 15, TEXT, false));
        android.widget.CheckBox skip = new android.widget.CheckBox(this);
        skip.setText("不再提醒此版本");
        skip.setChecked(tag.equals(updatePrefs().getString("skipped_tag", "")));
        skip.setOnCheckedChangeListener((button, checked) -> {
            android.content.SharedPreferences.Editor editor = updatePrefs().edit();
            if (checked) editor.putString("skipped_tag", tag);
            else editor.remove("skipped_tag");
            editor.apply();
        });
        body.addView(skip);
        new android.app.AlertDialog.Builder(this).setTitle("发现新版本").setView(body)
                .setNegativeButton("稍后", null)
                .setPositiveButton("前往 GitHub", (dialog, which) -> {
                    try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(GitHubUpdates.releasePage(tag)))); }
                    catch (RuntimeException e) { notifyUser("无法打开 GitHub 发布页"); }
                }).show();
    }

    private void setScope(String scope, boolean enabled) {
        File marker = new File(getFilesDir(), "scope_" + scope + ".disabled");
        if (ImageStore.HERO_LOOP.equals(scope) || ImageStore.HERO_AUTOPLAY.equals(scope)
                || ImageStore.HERO_SOUND.equals(scope)) {
            try {
                if (enabled) {
                    if (marker.exists() && !marker.delete()) throw new IOException("preference");
                } else if (!marker.isFile() && !marker.createNewFile()) {
                    throw new IOException("preference");
                }
            } catch (IOException | SecurityException e) {
                notifyUser("无法保存播放设置");
                refresh();
            }
            return;
        }
        if (ImageStore.BG_RESUME.equals(scope)) {
            try {
                if (enabled && !marker.isFile() && !marker.createNewFile()) throw new IOException();
                if (!enabled && marker.exists() && !marker.delete()) throw new IOException();
            } catch (IOException | SecurityException e) { notifyUser("无法保存视频背景续播设置"); refresh(); }
            return;
        }
        if (scope.equals("dialer")) {
            if (enabled) {
                try (FileOutputStream out = new FileOutputStream(marker)) { out.write(1); }
                catch (IOException e) { notifyUser("无法启用拨号器背景"); }
            } else if (marker.exists()) marker.delete();
        } else if (enabled) {
            if (marker.exists()) marker.delete();
        } else {
            try (FileOutputStream out = new FileOutputStream(marker)) { out.write(1); }
            catch (IOException e) { notifyUser("无法关闭背景"); }
        }
    }
    private File file(String slot) { return new File(getFilesDir(), slot); }
    private void refresh() {
        boolean h = file(Media.HERO).isFile(), b = file(Media.BG).isFile();
        sync(homeBackground, "home");
        sync(aboutBackground, "about");
        sync(subBackground, "sub");
        sync(dialerBackground, "dialer");
        sync(backgroundResume, ImageStore.BG_RESUME);
        sync(heroLoop, ImageStore.HERO_LOOP);
        sync(heroAutoplay, ImageStore.HERO_AUTOPLAY);
        sync(heroSound, ImageStore.HERO_SOUND);
        updateVolumeState();
        if (heroStatus != null) heroStatus.setText(h ? "已选择自定义媒体" : "跟随系统默认图片");
        if (bgStatus != null) bgStatus.setText(b ? "已选择自定义背景" : "跟随系统默认背景");
        if (heroPick != null) heroPick.setEnabled(!busy);
        if (bgPick != null) bgPick.setEnabled(!busy);
        if (heroClear != null) heroClear.setEnabled(!busy && h);
        if (bgClear != null) bgClear.setEnabled(!busy && b);
        boolean custom = file(ImageStore.HERO_AUDIO).isFile();
        if (audioStatus != null) audioStatus.setText(custom ? "已设置自定义音频，不播放视频原声" : "未设置自定义音频，使用视频原声");
        if (audioPick != null) audioPick.setEnabled(!busy);
        if (audioClear != null) audioClear.setEnabled(!busy && custom);
    }
    private void sync(Switch sw, String scope) {
        if (sw == null) return;
        android.widget.CompoundButton.OnCheckedChangeListener listener = null;
        sw.setOnCheckedChangeListener(null);
        sw.setChecked(ImageStore.scopeEnabled(this, scope));
        sw.setOnCheckedChangeListener((button, enabled) -> {
            setScope(scope, enabled);
            if (ImageStore.HERO_SOUND.equals(scope)) updateVolumeState();
        });
    }
    private void notifyUser(String value) { Toast.makeText(this, value, Toast.LENGTH_LONG).show(); }
    private void openAbout() {
        try { startActivity(new Intent(android.provider.Settings.ACTION_DEVICE_INFO_SETTINGS)); }
        catch (RuntimeException e) { notifyUser("请从系统设置打开关于手机"); }
    }
    private void clear(String slot) {
        File f = file(slot);
        if (f.exists() && !f.delete()) notifyUser("清除失败");
        else notifyUser("已清除，重新进入关于手机查看");
        refresh();
    }
    private void pick(int code) {
        new android.app.AlertDialog.Builder(this).setTitle("选择媒体类型")
                .setItems(new String[]{"图片 / GIF / WebP", "视频（MP4 / mpkg）"},
                        (dialog, which) -> openPicker(code, which == 1)).show();
    }
    private void openPicker(int code, boolean video) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType(video ? "*/*" : "image/*");
        if (video) i.putExtra(android.provider.DocumentsContract.EXTRA_INITIAL_URI,
                android.provider.DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Documents"));
        Intent documents = new Intent(i).setPackage("com.android.documentsui");
        try { startActivityForResult(documents, code); return; }
        catch (android.content.ActivityNotFoundException ignored) { }
        try { startActivityForResult(i, code); }
        catch (RuntimeException e) { notifyUser("找不到系统文件选择器"); }
    }
    private static boolean hasAudio(File file) {
        android.media.MediaExtractor ex = new android.media.MediaExtractor();
        try {
            ex.setDataSource(file.getAbsolutePath());
            for (int i = 0; i < ex.getTrackCount(); i++) {
                String mime = ex.getTrackFormat(i).getString(android.media.MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) return true;
            }
        } catch (IOException | RuntimeException ignored) { }
        finally { ex.release(); }
        return false;
    }
    static byte[] load(InputStream in) throws IOException {
        if (in == null) throw new IOException("无法打开图片");
        try (InputStream source = in; ByteArrayOutputStream out = new ByteArrayOutputStream(64 * 1024)) {
            byte[] buffer = new byte[32 * 1024];
            for (int n; (n = source.read(buffer)) != -1;) {
                if (Thread.currentThread().isInterrupted()) throw new IOException("已取消");
                if (n > Media.MAX_BYTES - out.size()) throw new IOException("文件大于 16 MiB");
                out.write(buffer, 0, n);
            }
            if (out.size() == 0) throw new IOException("图片是空文件");
            return out.toByteArray();
        }
    }
    private void importAudio(Uri source) {
        busy = true; refresh();
        IO.execute(() -> {
            File temp = null;
            String result;
            try {
                byte[] bytes = load(getContentResolver().openInputStream(source));
                temp = File.createTempFile("import-audio-", ".tmp", getFilesDir());
                try (FileOutputStream out = new FileOutputStream(temp)) {
                    out.write(bytes); out.getFD().sync();
                }
                if (!hasAudio(temp)) throw new IOException("未识别到音频轨");
                android.media.MediaPlayer validator = new android.media.MediaPlayer();
                try {
                    validator.setDataSource(temp.getAbsolutePath());
                    validator.prepare(); // Verify local playback support without starting output.
                } finally { validator.release(); }
                Os.rename(temp.getAbsolutePath(), file(ImageStore.HERO_AUDIO).getAbsolutePath());
                result = "自定义音频已保存，重新进入关于本机后生效";
            } catch (Exception | OutOfMemoryError e) {
                result = "无法导入音频，原设置未变。请选择系统支持且不超过 16 MiB 的音频文件。";
            } finally { if (temp != null) temp.delete(); }
            final String feedback = result;
            runOnUiThread(() -> {
                busy = false;
                if (!isFinishing() && !isDestroyed()) { refresh(); notifyUser(feedback); }
            });
        });
    }

    private void pickBackup(boolean export) {
        if (busy) return;
        Intent intent = new Intent(export ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType(export ? "application/zip" : "*/*");
        if (export) intent.putExtra(Intent.EXTRA_TITLE, "iqooui-motion-backup.zip");
        try { startActivityForResult(intent, export ? EXPORT_BACKUP : IMPORT_BACKUP); }
        catch (RuntimeException e) { notifyUser("找不到系统文件选择器"); }
    }

    private void transferBackup(Uri uri, boolean export) {
        if (busy) return;
        busy = true;
        refresh();
        IO.execute(() -> {
            String message;
            try {
                if (export) MigrationBackup.exportTo(getFilesDir(), getContentResolver().openOutputStream(uri, "wt"));
                else MigrationBackup.importFrom(getFilesDir(), getContentResolver().openInputStream(uri));
                message = export ? "备份已导出" : "导入完成，请重新打开对应的系统页面";
            } catch (IOException | RuntimeException e) {
                android.util.Log.w("AboutMotion", export ? "Backup export failed" : "Backup import failed", e);
                if (export) message = "导出未完成。已生成的 ZIP 可能不完整，请勿用于恢复";
                else if ("Incomplete backup".equals(e.getMessage()))
                    message = "备份不完整：缺少完成标记，未修改现有素材";
                else message = "导入失败，请检查备份格式和可用空间";
            }
            final String result = message;
            runOnUiThread(() -> {
                busy = false;
                if (!isDestroyed() && !isFinishing()) {
                    refresh(); notifyUser(result);
                }
            });
        });
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code,result,data);
        if (result != RESULT_OK || data == null || busy) return;
        Uri src = data.getData();
        if (src == null || !"content".equals(src.getScheme())) return;
        if (code == EXPORT_BACKUP) { transferBackup(src, true); return; }
        if (code == IMPORT_BACKUP) {
            new android.app.AlertDialog.Builder(this).setTitle("导入备份？")
                    .setMessage("这会替换当前应用内的素材和显示设置，不会修改旧包的数据。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("导入", (dialog, which) -> transferBackup(src, false)).show();
            return;
        }
        if (code == PICK_AUDIO) { importAudio(src); return; }
        if (code != PICK_HERO && code != PICK_BG) return;
        String slot = code == PICK_HERO ? Media.HERO : Media.BG;
        busy = true; refresh();
        IO.execute(() -> {
            String message;
            boolean saved = false;
            File temp = null, input = null;
            long start = android.os.SystemClock.elapsedRealtime();
            try {
                input = File.createTempFile("import-media-", ".tmp", getCacheDir());
                long declared = MediaInput.contentSize(getContentResolver(), src);
                if (declared > MediaInput.MAX_MP4_BYTES)
                    throw new IOException("文件大于 " + MediaInput.MP4_LIMIT);
                long usable = getCacheDir().getUsableSpace();
                if (declared > 0 && usable < declared * 2 + (64L << 20))
                    throw new IOException("存储空间不足，导入这段视频至少需要 "
                            + ((declared * 2 + (64L << 20)) >> 20) + " MB 可用空间");
                boolean video = MediaInput.stage(getContentResolver().openInputStream(src), input);
                temp = File.createTempFile("import-", ".tmp", getFilesDir());
                if (video) {
                    File source = input;
                    boolean packed = false;
                    if (MpkgImport.looksLike(input)) {
                        source = File.createTempFile("mpkg-video-", ".mp4", getCacheDir());
                        packed = true;
                        MpkgImport.extractMp4(input, source);
                    }
                    boolean sourceAudio, keptAudio;
                    try {
                        VideoImport.remux(source, temp);
                        sourceAudio = hasAudio(source);
                        keptAudio = hasAudio(temp);
                    } finally {
                        if (packed) source.delete();
                    }
                    try (RandomAccessFile out = new RandomAccessFile(temp, "rw")) { out.getFD().sync(); }
                    String prefix = packed ? "mpkg 内视频已保存" : "视频已保存";
                    message = prefix + (!sourceAudio ? "（该文件没有音轨）"
                            : keptAudio ? "（含原声）"
                            : "（音轨编码不受支持，已静音）");
                } else {
                    byte[] bytes = load(new java.io.FileInputStream(input));
                    if (ClipFrames.isClip(bytes)) throw new IOException("请选择 GIF、WebP、PNG、JPEG 或 MP4");
                    Drawable validated = Media.decode(bytes, slot);
                    try (FileOutputStream out = new FileOutputStream(temp)) {
                        out.write(bytes); out.getFD().sync();
                    }
                    message = validated instanceof Animatable ? "动图已保存" : "静态图片已保存";
                }
                Os.rename(temp.getAbsolutePath(), file(slot).getAbsolutePath());
                saved = true;
                if (video) android.util.Log.i("AboutMotion", "Video import finished slot=" + slot
                        + " bytes=" + file(slot).length() + " elapsedMs=" + (android.os.SystemClock.elapsedRealtime() - start));
            } catch (Exception | OutOfMemoryError e) {
                message = "导入失败，保留原有媒体。 " + (e.getMessage() == null ? "请选择更小的文件" : e.getMessage());
            } finally {
                if (temp != null && temp.exists()) temp.delete();
                if (input != null) input.delete();
            }
            final String feedback = message;
            final boolean open = saved;
            runOnUiThread(() -> {
                busy = false;
                if (!isFinishing() && !isDestroyed()) {
                    refresh();
                    notifyUser(feedback);
                    if (open) openAbout();
                }
            });
        });
    }
}
