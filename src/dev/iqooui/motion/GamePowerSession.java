package dev.iqooui.motion;

/** Main-thread deduplication for one overlapping wired and foreground interval. */
final class GamePowerSession {
    private boolean game, wired, requested, ownsCharge;
    boolean enter() { if (game) return false; game = true; return true; }
    void leave() { game = wired = requested = ownsCharge = false; }
    void power(boolean connected) { wired = game && connected; if (!wired) requested = ownsCharge = false; }
    boolean pending() { return game && wired && !requested; }
    boolean claim() { if (!pending()) return false; requested = true; return true; }
    void enabledByModule() { ownsCharge = game && wired && requested; }
    void relinquishCharge() { ownsCharge = false; }
    boolean takeOwnedCharge() {
        boolean owned = ownsCharge;
        relinquishCharge();
        return owned;
    }
    static boolean eligible(int level, int scale, boolean healthy) {
        return scale > 0 && level >= 0 && level <= scale && level * 5L >= scale
                && healthy;
    }
}
