package dev.arglasses.display;

import java.util.Properties;

/** 不需要 TaCZ、窗口或世界即可验证武器面板接管规则。 */
public final class WeaponPanelChecks {
    private static void require(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static boolean replace(boolean item, boolean live, boolean canceled, boolean current, boolean reserve,
                                   int rounds, int capacity, boolean known) {
        return WeaponPanelPolicy.canReplace(item, live, canceled, current, reserve, rounds, capacity, known);
    }

    public static void main(String[] args) {
        require(replace(true,true,false,true,true,0,30,true), "空弹不能隐藏");
        require(!replace(false,true,false,true,true,3,30,true), "切枪未同步");
        require(!replace(true,false,false,true,true,3,30,true), "宿主优先");
        require(!replace(true,true,true,true,true,3,30,true), "先前已被取消");
        require(!replace(true,true,false,false,true,3,30,true), "缺少当前弹药");
        require(!replace(true,true,false,true,false,3,30,true), "缺少备用弹药");
        require(!replace(true,true,false,true,true,3,30,false), "未知备用弹药");
        require(!replace(true,true,false,true,true,3,0,true), "未知弹匣容量");
        require(!replace(true,true,false,true,true,31,30,true), "弹匣读数超容量时保留宿主层");
        require(replace(true,true,false,true,true,30,30,true), "满弹匣读数可接管");
        require(WeaponPanelPolicy.commit(()->true) && !WeaponPanelPolicy.commit(()->false), "只允许成功绘制接管");
        require(!WeaponPanelPolicy.commit(()->{throw new IllegalStateException("模拟绘制异常");}), "异常回退");
        require(!WeaponPanelPolicy.commit(()->{throw new NoClassDefFoundError("模拟适配缺失");}), "链接错误回退");
        System.out.println("PASS phase18.2 native ownership fallback, held-stack identity, zero ammo and drawing errors");

        require(WeaponPanelPolicy.unfold(-10,1)==0 && WeaponPanelPolicy.unfold(400,1)==1, "动画范围");
        require(WeaponPanelPolicy.unfold(100,1)>WeaponPanelPolicy.unfold(80,1), "动画更新");
        require(WeaponPanelPolicy.reloadFraction(400,800)==.5f, "真实剩余时间");
        require(WeaponPanelPolicy.reloadFraction(2000,800)<0 && WeaponPanelPolicy.reloadFraction(-1,800)<0, "未知进度");
        System.out.println("PASS phase18.2 clamped geometry unfold and unavailable reload timing");

        require(WeaponPanelPolicy.canReplaceCount(true, false, true, 160, 0, true)
                && !WeaponPanelPolicy.canReplaceCount(true, false, true, 160, 0)
                && !WeaponPanelPolicy.canReplaceCount(true, false, true, 160, 35), "区分直供弹与弹匣");
        var motion = new WeaponHudMotion();
        motion.equip(1000);
        var opening = motion.frame(1000, 1, 1);
        var idle = motion.frame(1700, 1, 1);
        require(opening.x() > 25 && opening.yaw() > 25 && opening.layers() < .5f && idle.x() == 0
                && idle.yaw() == 0 && idle.alpha() == 1, "装备位移、扭转、分层和稳定终点");
        motion.fire(1800);
        var recoil = motion.frame(1800, 1, 1);
        require(recoil.x() >= 9 && recoil.y() < -5 && recoil.flash() > .9f, "射击冲击");
        require(motion.frame(2200, 1, 1).x() == 0, "反冲回位");
        motion.beginReload(2300);
        require(motion.frame(2550, 1, 1).loading() == 1 && motion.frame(2550, 1, 1).yaw() < -10,
                "换弹倾斜保持至真实结束");
        motion.endReload(2600);
        require(motion.frame(2600, 1, 1).flash() > .5f && motion.frame(3000, 1, 1).flash() == 0, "换弹末端闭合脉冲");
        require(motion.frame(2600, 1, 0).roll() == 0, "关闭运动效果");
        motion.stow(3000);
        require(motion.frame(3120, 1, 1).alpha() < .3f && motion.stowed(3300), "收枪淡出");
        System.out.println("PASS 武器栏分层展开、冲击和回位、真实换弹、收枪及直供计数");

        var options = new WeaponPanelOptions();
        var data = new Properties();
        data.setProperty("weapon.field.reserve", "false");
        options.load(data);
        require(options.fields.contains(WeaponPanelOptions.Field.AMMO),
                "废弃的横向备弹开关不影响新版整体弹药可见性");
        options.edgeColor = 0x27aacc;
        options.aim = WeaponPanelOptions.Aim.HOST;
        options.fields.remove(WeaponPanelOptions.Field.ICON);
        options.speed = 1.9f;
        options.save(data);
        var restored = new WeaponPanelOptions();
        restored.load(data);
        require(restored.edgeColor == options.edgeColor && restored.aim == options.aim && restored.speed == options.speed
                && restored.fields.equals(options.fields), "配置回读");
        data.setProperty("weapon.separation", "NaN");
        data.setProperty("weapon.aim", "invalid");
        restored.load(data);
        require(restored.separation==1 && restored.aim == WeaponPanelOptions.Aim.AVOID, "局部无效配置");
        System.out.println("PASS phase18.2 weapon options round trip, legacy defaults and invalid fields");
    }
}
