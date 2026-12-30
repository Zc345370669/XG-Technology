package dev.arglasses.craft;

import dev.arglasses.display.Ammunition;
import dev.arglasses.display.ReloadReveal;

public final class HoloCraftChecks {
    public static void main(String[] args) {
        var reload = new ReloadReveal();
        long now = 500;
        reload.observe(false, "50");
        require(reload.step(now) == 0 && reload.text() == null, "idle remains one line");
        reload.observe(true, "50");
        require(reload.step(now + 60) > 0 && "50".equals(reload.text()), "true reload reveals reserve");
        reload.observe(true, "31");
        require(reload.step(now + 120) > 0 && "31".equals(reload.text()), "reserve updates during reload");
        reload.observe(false, "31");
        require(reload.step(now + 160) > 0 && reload.step(now + 240) < 1, "completion fades");
        reload.reset();
        require(reload.step(now + 420) == 0 && reload.text() == null, "equipment change clears");
        reload.observe(true, null);
        require(reload.step(now + 500) == 0 && reload.text() == null, "missing host data stays hidden");
        require("50".equals(Ammunition.magazine(29, 50, false).reserve()), "reserve excludes magazine");
        require(Ammunition.direct(12).reserve() == null, "direct feed has no extra count");
        System.out.println("PASS stage38 dynamic reserve lifecycle, truthful count and direct feed");
    }
    private static void require(boolean ok, String behavior) {
        if (!ok) throw new AssertionError(behavior);
    }
}
