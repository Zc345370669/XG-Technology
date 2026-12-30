package dev.arglasses.ui;

import dev.arglasses.client.camera.ReconPanelProjection;
import dev.arglasses.hologram.ProjectionFeedback;
import dev.arglasses.vehicle.VehicleReading.Feed;
import dev.arglasses.vehicle.VehicleReading.Weapon;
import net.minecraft.network.chat.Component;

/** 卓越前线读数、状态色和小窗独立朝向回归。宿主注入由正式客户端另验。 */
public final class SuperbHudChecks {
    public static void main(String[] args) {
        verifyFeed();
        verifyTheme();
        verifyPanel();
    }

    private static void verifyFeed() {
        for (var feed: Feed.values()) {
            var weapon = new Weapon(Component.literal("Gun"), feed == Feed.INFINITE ? Integer.MAX_VALUE : 45,
                    feed == Feed.MAGAZINE ? 50 : 0, feed == Feed.MAGAZINE ? 60 : null,
                    0,false,null,null,feed,null,1);
            var expected=switch(feed) {
                case MAGAZINE -> new dev.arglasses.display.Ammunition("45","60");
                case DIRECT -> dev.arglasses.display.Ammunition.direct(45);
                case INFINITE -> dev.arglasses.display.Ammunition.infinite();
                case ENERGY, UNKNOWN -> dev.arglasses.display.Ammunition.none();
            };
            require(weapon.ammo().equals(expected),"两层真实弹量");
            require(weapon.complete() == (feed != Feed.UNKNOWN), "缺失资料不能接管");
        }
        var falseCapacity = new Weapon(Component.literal("Invalid"), 45, 0, 60, 0,false,null,null);
        require(!falseCapacity.complete(), "旧弹匣契约保持严格");
        System.out.println("PASS SBW magazine, direct feed, energy, unlimited and unavailable ammo");
    }

    private static void verifyTheme() {
        int tint=0x59d6ed;
        int instrument=0x7366ff00;
        require(SuperbHudTheme.ink(instrument,tint,true)==(0x73000000|tint),"保留透明度并替换仪表绿");
        require(SuperbHudTheme.ink(instrument,tint,false)==instrument,"敌我绿保持含义");
        for(int color:new int[]{0xffff2626,0xfffbd14d,0xffff6b00})
            require(SuperbHudTheme.ink(color,tint,true)==color,"风险颜色保持含义");
        System.out.println("PASS SBW scoped palette keeps semantic warning hues and alpha");
    }

    private static void verifyPanel() {
        var style = LayoutSettings.preset(LayoutSettings.Preset.EXPLORATION).get(LayoutSettings.Element.RECON_CAMERA);
        var plane = ReconPanelProjection.plane(style, 300, 55, ProjectionFeedback.Pose.STILL, false);
        require(plane.u()<0 && plane.project(0,0).x()==300 && plane.project(0,0).y()==55,"右侧面板朝向佩戴者且不移动锚点");
        var inside = plane.project(-60,25);
        require(ReconPanelProjection.hit(plane,inside.x(),inside.y()),"左右倾斜仍共用逆投影");
        System.out.println("PASS recon right-side inward default, stable center and projected interaction");
    }

    private static void require(boolean result, String message) {
        if (!result) throw new AssertionError(message);
    }
}
