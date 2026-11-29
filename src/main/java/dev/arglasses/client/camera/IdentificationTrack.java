package dev.arglasses.client.camera;

import dev.arglasses.compat.entity.EntityRelations.Relation;

/** 一只鸟对单个已投影目标的实时动画。暂时遮挡时保留时间线。 */
final class IdentificationTrack {
    enum Phase { UNSEEN, SCAN, ALERT, HOSTILE, FRIEND, NEUTRAL, UNKNOWN, FADE, OCCLUDED, INVALID }
    record Timing(long scan,long alert,long confirm,long fade,long cache) {}
    record Frame(Phase phase,double progress,Relation relation) {}
    private long started,lastSeen;
    private Relation relation=Relation.UNKNOWN;
    private boolean discovered,reanalyzing;

    void observe(long now,Relation observed,long cache) {
        if (!discovered || expired(now,cache)) {
            started=now;
            discovered=true;
            reanalyzing=false;
        } else if (relation!=observed && (relation!=Relation.UNKNOWN || now-started>=300_000_000L)) {
            started=now;
            reanalyzing=true;
        }
        relation=observed;
        lastSeen=now;
    }

    boolean expired(long now,long cache) { return discovered && (now<lastSeen || now-lastSeen>cache); }
    Relation relation() { return relation; }

    Frame frame(long now,Timing timing,boolean keep,boolean visible,boolean valid) {
        if (!valid || expired(now,timing.cache())) return new Frame(Phase.INVALID,1,relation);
        if (!discovered) return new Frame(Phase.UNSEEN,0,relation);
        if (!visible) return new Frame(Phase.OCCLUDED,0,relation);
        long elapsed=Math.max(0,now-started);
        long scan=reanalyzing?0:timing.scan();
        if (elapsed<scan) return new Frame(Phase.SCAN,progress(elapsed,scan),relation);
        elapsed-=scan;
        if (elapsed<timing.alert()) return new Frame(Phase.ALERT,progress(elapsed,timing.alert()),relation);
        elapsed-=timing.alert();
        var confirmed=switch(relation) {
            case HOSTILE -> Phase.HOSTILE;
            case FRIEND -> Phase.FRIEND;
            case NEUTRAL -> Phase.NEUTRAL;
            default -> Phase.UNKNOWN;
        };
        if (keep || elapsed<timing.confirm())
            return new Frame(confirmed,progress(elapsed,timing.confirm()),relation);
        return new Frame(Phase.FADE,progress(elapsed-timing.confirm(),timing.fade()),relation);
    }

    private static double progress(long tick,long duration) {
        return duration<=0?1:Math.clamp(tick/(double)duration,0,1);
    }
}
