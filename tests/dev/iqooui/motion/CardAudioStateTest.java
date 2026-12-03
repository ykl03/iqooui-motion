package dev.iqooui.motion;

public final class CardAudioStateTest {
    private static int checks;
    private static void check(boolean value, String name) {
        if (!value) throw new AssertionError(name);
        checks++;
    }

    public static void main(String[] args) {
        CardAudioState state = new CardAudioState();
        check(state.begin(), "first start");
        check(!state.begin(), "rebind must not restart");
        check(state.isPlaying(), "playing");
        state.ended();
        check(!state.begin(), "finished track stays quiet on the same visit");
        check(!state.isPlaying(), "stopped after end");
        state.stop();
        check(state.begin(), "new visit replays the track");
        state.stop();
        check(!state.isPlaying(), "leave stops playback");
        check(state.begin(), "re-enter after leaving");
        state.failed();
        check(state.begin(), "a failed start may be retried");
        state.stop();
        check(state.begin(), "still allows replay after stop");
        System.out.println("PASS: " + checks + " card audio state assertions");
    }
}
