package dev.iqooui.motion;

public final class GamePowerSessionTest {
    static void check(boolean ok, String label) { if (!ok) throw new AssertionError(label); }
    public static void main(String[] args) {
        GamePowerSession s = new GamePowerSession();
        s.power(true); check(!s.claim(), "not in game");
        check(s.enter(), "enter while wired");
        s.power(true); check(s.claim(), "first wired request");
        s.power(true); check(!s.claim(), "duplicate wired broadcast");
        s.power(false); check(!s.claim(), "unplug cancels");
        s.power(true); check(s.claim(), "replug in game");
        s.leave(); check(!s.claim(), "exit cancels");
        s.enter(); s.power(false); check(!s.claim(), "enter unplugged");
        s.power(true); check(s.claim(), "plug in after entry");
        check(!s.enter(), "duplicate foreground does not rearm");
        check(!s.claim(), "duplicate foreground leaves attempt consumed");
        s.leave(); s.enter(); s.power(true);
        check(s.claim(), "new foreground with cable still attached");
        check(!GamePowerSession.eligible(19, 100, true), "initial event below threshold");
        s.power(true);
        check(GamePowerSession.eligible(20, 100, true) && !s.claim(), "later battery update cannot retry");
        check(GamePowerSession.eligible(20, 100, true), "threshold");
        check(!GamePowerSession.eligible(19, 100, true), "low battery");
        check(!GamePowerSession.eligible(50, 100, false), "unhealthy battery");
        check(!GamePowerSession.eligible(50, 0, true), "invalid scale");
        s.leave(); s.enter(); s.power(true);
        check(!s.takeOwnedCharge(), "preexisting or manual charge is not owned");
        check(s.claim(), "attempt stock enable");
        check(!s.takeOwnedCharge(), "unconfirmed request is not owned");
        s.enabledByModule();
        check(s.takeOwnedCharge(), "exit takes module-owned charge");
        check(!s.takeOwnedCharge(), "repeated exit must not send another off request");
        s.enabledByModule(); s.relinquishCharge();
        check(!s.takeOwnedCharge(), "manual takeover relinquishes ownership");
        s.enabledByModule(); s.power(false);
        check(!s.takeOwnedCharge(), "unplug leaves shutdown to OriginOS");
        System.out.println("PASS: 24 game power assertions");
    }
}
