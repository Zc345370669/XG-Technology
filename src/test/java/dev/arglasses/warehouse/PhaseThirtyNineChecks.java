package dev.arglasses.warehouse;

import dev.arglasses.core.smart.TechRules;
import dev.arglasses.physics.GravityMode;
import dev.arglasses.projection.HudStyle;
import java.util.UUID;

/**
 * 阶段 39 不依赖渲染环境的规则检查。
 *
 * <p>这些检查不替代真实游戏测试，只锁定仓储通信半径、科技经验消耗、
 * 七模块数量、HUD 风格和重力模式的纯数据规则。</p>
 */
public final class PhaseThirtyNineChecks {
    private PhaseThirtyNineChecks() {}

    public static void main(String[] args) {
        int failures = 0;
        failures += check("storage range Lv0", WarehouseService.rangeForLevel(0, 16, 512), 16);
        failures += check("storage range Lv1", WarehouseService.rangeForLevel(1, 16, 512), 32);
        failures += check("storage range Lv2", WarehouseService.rangeForLevel(2, 16, 512), 64);
        failures += check("storage range Lv3", WarehouseService.rangeForLevel(3, 16, 512), 128);
        failures += check("storage range Lv4", WarehouseService.rangeForLevel(4, 16, 512), 256);
        failures += check("storage range Lv5", WarehouseService.rangeForLevel(5, 16, 512), 512);
        failures += check("storage range clamp", WarehouseService.rangeForLevel(99, 16, 512), 512);
        failures += check("warehouse config cap", WarehouseService.rangeForLevel(5, 32, 300), 300);

        for (int level = 0; level < 5; level++) {
            failures += check("XP cost index " + level, TechRules.cost(level), 1);
        }
        failures += check("seven modules", TechRules.moduleCount(), 7);
        failures += check("storage extra Lv5", TechRules.extra(5), 108);
        failures += check("module max", TechRules.levelCount(), 5);

        failures += check("default HUD style", HudStyle.PURE.id(), "pure");
        failures += check("HUD style toggle", HudStyle.PURE.next(), HudStyle.ARMOR);
        failures += check("HUD style parse", HudStyle.parse("ARMOR"), HudStyle.ARMOR);
        failures += check("gravity auto", GravityMode.active(), GravityMode.AUTO);
        failures += check("gravity cycle", GravityMode.AUTO.next(), GravityMode.VANILLA);
        failures += check("gravity parse", GravityMode.parse("dynamic"), GravityMode.DYNAMIC);

        var empty = WarehouseStore.empty();
        failures += check("empty networks", empty.networks(UUID.randomUUID()).size(), 0);
        failures += check("safe name", WarehouseStore.clean("  test\u0000  ", 8, "x"), "test");
        failures += check("safe fallback", WarehouseStore.clean("   ", 8, "fallback"), "fallback");
        var owner = UUID.randomUUID();
        var network = new WarehouseStore.Network(UUID.randomUUID(), "Test", owner, "通用", 1L);
        failures += check("owner access", network.access(owner), WarehouseStore.Access.OWNER);
        failures += check("stranger access", network.access(UUID.randomUUID()), null);
        failures += check("owner can manage", empty.canManage(network, owner), true);
        failures += check("owner can extract", empty.canExtract(network, owner), true);
        var settings = new WarehouseSettings();
        settings.rule(owner, "minecraft:cobblestone", 16, 64, "");
        settings.autoRefill(owner, true);
        var settingsTag = settings.save(new net.minecraft.nbt.CompoundTag(), null);
        var loadedSettings = WarehouseSettings.load(settingsTag, null);
        failures += check("auto refill persisted", loadedSettings.player(owner).autoRefill(), true);
        failures += check("refill rule count", loadedSettings.player(owner).rules().size(), 1);
        failures += check("refill target", loadedSettings.player(owner).rules().getFirst().target(), 64);
        var tag = empty.save(new net.minecraft.nbt.CompoundTag(), null);
        var loaded = WarehouseStore.load(tag, null);
        failures += check("nbt version", tag.getInt("version"), WarehouseStore.DATA_VERSION);
        failures += check("nbt networks", loaded.networks(UUID.randomUUID()).size(), 0);

        if (failures == 0) System.out.println("Phase 39 checks: ALL PASS");
        else {
            System.out.println("Phase 39 checks: " + failures + " FAILED");
            System.exit(1);
        }
    }

    private static int check(String label, Object actual, Object expected) {
        boolean pass = actual == null ? expected == null : actual.equals(expected);
        System.out.println((pass ? "PASS " : "FAIL ") + label + " = " + actual + " (expected " + expected + ")");
        return pass ? 0 : 1;
    }
}
