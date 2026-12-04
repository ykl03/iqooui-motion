package dev.iqooui.motion;

/** A single paused timeline per host process. Decoder callbacks can outlive their views. */
final class BackgroundProgress {
    static final class Track {
        private volatile long positionUs = -1;
        long position() { return positionUs; }
        void rendered(long ptsUs) { positionUs = ptsUs; }
    }
    private String key;
    private Track track;

    synchronized Track select(String mediaIdentity, boolean enabled) {
        if (!enabled || mediaIdentity == null) {
            key = null;
            track = null;
        } else if (!mediaIdentity.equals(key)) {
            key = mediaIdentity;
            track = new Track();
        }
        return track;
    }
}
