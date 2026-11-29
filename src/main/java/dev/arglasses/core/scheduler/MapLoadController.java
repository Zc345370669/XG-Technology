package dev.arglasses.core.scheduler;

/** 使用连续超预算/富余采样以及独立的降低和恢复冷却。一次卡顿不会改变画质。 */
public final class MapLoadController {
    private int stage, overloaded, recovered, cooldown;

    public int stage() { return stage; }
    public void reset() { stage=overloaded=recovered=cooldown=0; }

    public int update(double millis,double target,double optionalMillis,int queue) {
        if (cooldown>0) cooldown--;
        boolean heavy = millis > target * 1.13 && optionalMillis > target*.10
                || optionalMillis > target*.53 || queue>=29 && optionalMillis>target*.22;
        boolean light = millis < target*1.02 && optionalMillis < target*.22 && queue<9;
        overloaded = heavy ? overloaded+1 : 0;
        recovered = light ? recovered+1 : 0;
        if (cooldown==0 && overloaded>=5 && stage<8) {
            stage++; cooldown=6; overloaded=0;
        } else if (cooldown==0 && recovered>=13 && stage>0) {
            stage--; cooldown=9; recovered=0;
        }
        return stage;
    }
}
