package dev.iqooui.motion;

/** One play per visit to the card page; a finished track is not restarted by layout rebinds. */
final class CardAudioState {
    private boolean playing;
    private boolean finished;

    synchronized boolean begin() {
        if (playing || finished) return false;
        playing = true;
        return true;
    }

    /** Track played to its end: keep the page visit quiet until the user leaves and returns. */
    synchronized void ended() {
        playing = false;
        finished = true;
    }

    /** Start failed; allow a later attempt. */
    synchronized void failed() {
        playing = false;
    }

    synchronized void stop() {
        playing = false;
        finished = false;
    }

    synchronized boolean isPlaying() { return playing; }
}
