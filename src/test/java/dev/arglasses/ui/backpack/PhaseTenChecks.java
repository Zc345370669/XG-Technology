package dev.arglasses.ui.backpack;

import dev.arglasses.equipment.GlassesKind;
import dev.arglasses.projection.ProjectionSettings;
import dev.arglasses.ui.LayoutSettings;
import java.nio.file.Files;
import java.util.EnumSet;

public final class PhaseTenChecks {
    public static void main(String[] args) throws Exception {
        for (var kind : GlassesKind.values()) {
            require(kind.fits(0) && !kind.fits(1) && !kind.fits(2), "款式必须共用唯一槽");
        }
        var joints = EnumSet.noneOf(EquipmentRig.Joint.class);
        for (int slot = 0; slot <= 94; slot++) {
            var joint = EquipmentRig.joint(slot, 91);
            if (joint != null) require(joints.add(joint), "关节与原生槽必须一对一");
        }
        require(joints.size() == 6 && EquipmentRig.joint(91, 91) == EquipmentRig.Joint.GLASSES
                && EquipmentRig.joint(92, 91) == null, "固定装备槽计数");
        System.out.println("PASS phase10 unique glasses slot and native slot mapping");

        var layout = LayoutSettings.preset(LayoutSettings.Preset.EXPLORATION);
        for (int width : new int[]{270, 360, 720, 960}) {
            for (float opening : new float[]{0, .3f, 1}) {
                var placement = BackpackLayout.resolve(layout, width, width * 9 / 16, true, opening)
                        .stream().filter(panel -> panel.module() == BackpackLayout.Module.EQUIPMENT).findFirst().orElseThrow();
                for (var joint : joints) {
                    var cell = EquipmentRig.cell(joint, placement.width(), placement.height(), 64, 28, -opening);
                    require(cell.x() >= 0 && cell.x() + 18 <= placement.width() && cell.y() >= 0
                            && cell.y() + 18 <= placement.height(), "固定格必须处于面板内");
                    var screen = placement.screen(cell.x() + 9, cell.y() + 9);
                    var local = placement.local(screen.x(), screen.y());
                    require(Math.abs(local.x() - cell.x() - 9) < .01 && Math.abs(local.y() - cell.y() - 9) < .01,
                            "绘制点经过射线求交必须回到相同格子");
                }
                var helmet = EquipmentRig.cell(EquipmentRig.Joint.HELMET, placement.width(), placement.height(), 64, 28, -opening);
                var chest = EquipmentRig.cell(EquipmentRig.Joint.CHEST, placement.width(), placement.height(), 64, 28, -opening);
                var glasses = EquipmentRig.cell(EquipmentRig.Joint.GLASSES, placement.width(), placement.height(), 64, 28, -opening);
                require(helmet.x() == chest.x() && glasses.y() == helmet.y() && glasses.x() - helmet.x() >= 86
                        && chest.y() - helmet.y() == 28, "装备格保持左右对齐且避开人物");
            }
        }
        System.out.println("PASS phase10 fixed columns and perspective hit under animation and scaled viewports");

        var path = Files.createTempFile("arglasses-equipment-test", ".properties");
        try {
            Files.writeString(path, "gear.horizontal=900\ngear.vertical=-1\ngear.lineWidth=200\ngear.speed=.65\n");
            var settings = ProjectionSettings.load(path);
            require(settings.gearHorizontal == 84 && settings.gearVertical == 19 && settings.gearLineWidth == 2.5f,
                    "配置边界必须受控");
            settings.gearLineAlpha = .49f;
            settings.gearHover = .72f;
            settings.save(path);
            var loaded = ProjectionSettings.load(path);
            require(loaded.gearSpeed == .65f && loaded.gearLineAlpha == .49f && loaded.gearHover == .72f,
                    "装备设置应正确持久化");
        } finally {
            Files.deleteIfExists(path);
        }
        System.out.println("PASS phase10 equipment projection preferences persisted");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
