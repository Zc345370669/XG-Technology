package dev.arglasses.compat.firearm;

import dev.arglasses.display.WeaponReadout;
import java.util.Optional;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;

/**
 * 手持枪械适配器，只读取客户端实际枪械状态。弹射物数据来自已同步的射击样本。
 * 载具武器通过载具适配器处理，缺失的数据以 Optional.empty 明确表示。
 */
public interface FirearmAdapter {
    /** 读取实际弹匣、备弹、瞄准和换弹状态。 */
    Optional<WeaponReadout.Ammo> read(LocalPlayer player, ItemStack weapon);

    /** 读取当前枪械最近实际射出的弹射物，包含块/刻速度、重力与阻力。 */
    default Optional<ProjectileSample> lastProjectile(LocalPlayer player, ItemStack weapon) {
        return Optional.empty();
    }

    /** 最近一个已同步的本地玩家射击样本，不应用于其他枪支、载具或跨世界的预测。 */
    record ProjectileSample(double speed, double gravity, double drag, int lifetime) {}
}
