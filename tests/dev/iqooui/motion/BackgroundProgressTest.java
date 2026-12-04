package dev.iqooui.motion;

public final class BackgroundProgressTest {
    public static void main(String[] args) {
        BackgroundProgress progress = new BackgroundProgress();
        if (progress.select("a", false) != null) throw new AssertionError("must be opt-in");
        BackgroundProgress.Track a = progress.select("a", true);
        if (a.position() != -1) throw new AssertionError("new material starts at beginning");
        a.rendered(4200000);
        if (progress.select("a", true).position() != 4200000) throw new AssertionError("same material must resume");
        BackgroundProgress.Track b = progress.select("b", true);
        a.rendered(5000000);
        if (b.position() != -1 || b == a) throw new AssertionError("old decoder leaked into new material");
        b.rendered(300000);
        progress.select("b", false);
        if (progress.select("b", true).position() != -1) throw new AssertionError("toggle did not reset");
        if (progress.select(null, true) != null) throw new AssertionError("unknown file identity");
        System.out.println("PASS: background resume, changed media, stale callbacks and reset");
    }
}
