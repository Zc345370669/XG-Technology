package dev.arglasses.ui;

import static dev.arglasses.ui.WeaponVehicleHudTakeoverManager.Element.*;
import static dev.arglasses.ui.WeaponVehicleHudTakeoverManager.Source.*;
import dev.arglasses.display.WeaponPanelPolicy;

/** 真正取消宿主绘制前，验证渲染成功、元素隔离和帧归属。 */
public final class HudTakeoverChecks {
    public static void main(String[] args) {
        var ledger = new WeaponVehicleHudTakeoverManager();
        Object frame = new Object(), weapon = new Object(), nextWeapon = new Object();
        require(!ledger.replace(CROSSHAIR, TACZ_HIP_RETICLE, frame, weapon, () -> false));
        require(!ledger.consume(CROSSHAIR, TACZ_HIP_RETICLE, frame, weapon));
        require(!ledger.replace(CROSSHAIR, TACZ_HIP_RETICLE, frame, weapon,
                () -> WeaponPanelPolicy.commit(() -> { throw new IllegalStateException("draw failed"); })));
        require(ledger.replace(CROSSHAIR, TACZ_HIP_RETICLE, frame, weapon, () -> true));
        require(ledger.replace(AMMO_COUNT, TACZ_INFORMATION, frame, weapon, () -> true));
        require(!ledger.consume(AMMO_COUNT, SUPERB_HAND_AMMO, frame, weapon));
        require(!ledger.consume(CROSSHAIR, TACZ_HIP_RETICLE, frame, nextWeapon));
        require(!ledger.consume(CROSSHAIR, TACZ_HIP_RETICLE, new Object(), weapon));
        require(ledger.consume(CROSSHAIR, TACZ_HIP_RETICLE, frame, weapon));
        require(!ledger.consume(CROSSHAIR, TACZ_HIP_RETICLE, frame, weapon));
        require(ledger.committed(CROSSHAIR, TACZ_HIP_RETICLE, frame, weapon));
        require(!ledger.committed(CROSSHAIR, DNV_MOUNT_RETICLE, frame, weapon));
        require(!ledger.committed(CROSSHAIR, TACZ_HIP_RETICLE, frame, nextWeapon));
        require(!ledger.replace(CROSSHAIR, SUPERB_MOUNT_RETICLE, frame, weapon, () -> {
            throw new AssertionError("duplicate drawing ran");
        }));
        require(ledger.snapshot().elements().get(CROSSHAIR).status() ==
                WeaponVehicleHudTakeoverManager.Status.ACTIVE);
        ledger.beginFrame();
        require(!ledger.committed(CROSSHAIR, TACZ_HIP_RETICLE, frame, weapon));
        require(ledger.snapshot().elements().isEmpty());
        require(!ledger.consume(AMMO_COUNT, TACZ_INFORMATION, frame, weapon));
        require(ledger.replace(MOUNTED_WEAPON_STATUS, SUPERB_WEAPON_STRIP, frame, nextWeapon, () -> true));
        require(!ledger.consume(AMMO_COUNT, SUPERB_AIM_AMMO, frame, nextWeapon));
        require(ledger.consume(MOUNTED_WEAPON_STATUS, SUPERB_WEAPON_STRIP, frame, nextWeapon));
        require(!ledger.inline(TARGET_LOCK, SUPERB_GUIDANCE, () -> false));
        require(ledger.inline(TARGET_LOCK, SUPERB_GUIDANCE, () -> true));
        require(ledger.inline(TARGET_LOCK, SUPERB_GUIDANCE, () -> true));
        require(!ledger.consume(TARGET_LOCK, SUPERB_GUIDANCE, frame, weapon));
        require(ledger.snapshot().elements().get(TARGET_LOCK).status() ==
                WeaponVehicleHudTakeoverManager.Status.ACTIVE);
        ledger.beginFrame();
        require(ledger.snapshot().elements().isEmpty());
        System.out.println("PASS phase23 HUD isolation, payload identity, independent elements and render failure fallback");
    }

    private static void require(boolean value) {
        if (!value) throw new AssertionError("HUD 接管凭据回归");
    }
}
