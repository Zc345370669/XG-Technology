package dev.arglasses.ui;

import java.util.EnumMap;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/** 一帧内的接管凭据。只允许已核对的宿主入口消费已绘制的元素。 */
final class WeaponVehicleHudTakeoverManager {
    enum Element {
        CROSSHAIR, AIMING_SCALE, BALLISTIC_IMPACT, TARGET_LEAD, TARGET_LOCK,
        AMMO_COUNT, MAGAZINE_INDICATOR, RELOAD_STATUS, WEAPON_STATUS,
        VEHICLE_SPEED, VEHICLE_HEADING, VEHICLE_ALTITUDE, VEHICLE_HEALTH,
        VEHICLE_ARMOR, VEHICLE_FUEL, MOUNTED_WEAPON_STATUS, WARNING, VEHICLE_ENERGY, STRIP_AMMO, HEAT, KILL_STREAK, HIT_MARKER
    }

    enum Source {
        TACZ_INFORMATION, TACZ_HIP_RETICLE, TACZ_HEAT, TACZ_KILL_STREAK, TACZ_HIT, SUPERB_HAND_AMMO, SUPERB_WEAPON_STRIP, SUPERB_AIM_AMMO,
        SUPERB_DIRECT_FEED, SUPERB_HAND_RETICLE, SUPERB_MOUNT_RETICLE, DNV_MOUNT_RETICLE, SUPERB_GUIDANCE, SUPERB_ENERGY, SUPERB_STRIP_DIGITS, DNV_ENERGY_WEAPON_DIGITS
    }
    enum Status { UNSUPPORTED, AVAILABLE, ACTIVE, FAILED }
    enum Reason {
        NOT_OBSERVED, HOST_DETAIL, HOST_OPTICS, HOST_RELOAD, OPT_OUT, READINGS_OR_VISIBILITY, READY, REPLACED
    }
    record Observation(Source source, Status status, Reason reason) {}
    private final EnumMap<Element, Observation> observations = new EnumMap<>(Element.class);
    private final EnumMap<Element, Drawn> committed = new EnumMap<>(Element.class);
    private TakeoverDiagnostics.Context context = TakeoverDiagnostics.Context.EMPTY;

    void context(TakeoverDiagnostics.Context next) { context = next; }
    TakeoverDiagnostics.Snapshot snapshot() {
        return new TakeoverDiagnostics.Snapshot(context, java.util.Map.copyOf(observations));
    }

    void report(Element element, Source source, Status status, Reason reason) {
        var previous = observations.get(element);
        if (previous == null || previous.status != Status.ACTIVE)
            observations.put(element, new Observation(source, status, reason));
    }

    // Inline host calls draw each native target in place and immediately decide whether that call is replaced.
    boolean inline(Element element, Source source, BooleanSupplier draw) {
        if (!draw.getAsBoolean()) {
            report(element, source, Status.FAILED, Reason.READINGS_OR_VISIBILITY);
            return false;
        }
        report(element, source, Status.ACTIVE, Reason.REPLACED);
        return true;
    }

    boolean committed(Element element, Source source, Object graphics, Object owner) {
        var token = committed.get(element);
        return token != null && token.source == source && token.graphics == graphics && token.owner == owner;
    }

    private record Drawn(Source source, Object graphics, Object owner) {}
    private final EnumMap<Element, Drawn> submitted = new EnumMap<>(Element.class);

    void beginFrame() {
        submitted.clear();
        committed.clear();
        observations.clear();
        context = TakeoverDiagnostics.Context.EMPTY;
    }

    /** 数据、可见性与当前对象的验证由调用方完成。绘制异常或失败时不提交凭据。 */
    boolean replace(Element element, Source source, Object graphics, Object owner, BooleanSupplier draw) {
        Objects.requireNonNull(graphics);
        Objects.requireNonNull(owner);
        if (submitted.containsKey(element) || committed.containsKey(element)) return false;
        if (!draw.getAsBoolean()) {
            report(element, source, Status.FAILED, Reason.READINGS_OR_VISIBILITY);
            return false;
        }
        report(element, source, Status.AVAILABLE, Reason.READY);
        submitted.put(element, new Drawn(source, graphics, owner));
        return true;
    }

    /** 已在宿主回调内绘制的替代层可立即提交，其余层继续使用延后消费凭据。 */
    boolean replaceNow(Element element, Source source, Object graphics, Object owner, BooleanSupplier draw) {
        return replace(element, source, graphics, owner, draw) && consume(element, source, graphics, owner);
    }

    boolean consume(Element element, Source source, Object graphics, Object owner) {
        var token = submitted.get(element);
        if (token == null || token.source != source || token.graphics != graphics || token.owner != owner) return false;
        submitted.remove(element);
        committed.put(element, token);
        report(element, source, Status.ACTIVE, Reason.REPLACED);
        return true;
    }
}
