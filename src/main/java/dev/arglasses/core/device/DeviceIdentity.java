package dev.arglasses.core.device;

import dev.arglasses.ARGlasses;
import dev.arglasses.equipment.Equipment;
import dev.arglasses.equipment.GlassesKind;
import dev.arglasses.equipment.GlassesNames;
import dev.arglasses.reconbird.item.ReconBirdItem;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

/** 设备实例身份。仅服务端分配，名称和 Minecraft 网络实体编号均不作为设备身份。 */
public final class DeviceIdentity {
    public static final DeferredRegister.DataComponents COMPONENTS =
            DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, ARGlasses.ID);
    public static final Supplier<DataComponentType<UUID>> UUID_COMPONENT = COMPONENTS.registerComponentType(
            "device_uuid", builder -> builder.persistent(UUIDUtil.CODEC).networkSynchronized(UUIDUtil.STREAM_CODEC));

    private DeviceIdentity() {}

    /** 返回已注册物品的设备类型。普通物品及旧刷怪蛋没有设备身份。 */
    public static DeviceType type(ItemStack stack) {
        if (stack.getItem() instanceof ReconBirdItem) return DeviceType.RECON_BIRD;
        GlassesKind kind = Equipment.kind(stack);
        if (kind == null) return null;
        return kind == GlassesKind.LEFT ? DeviceType.LEFT_GLASSES : DeviceType.DUAL_GLASSES;
    }

    /** 服务端首次取得、装备或部署时补齐旧栈；重复调用返回同一身份。 */
    public static UUID ensure(ItemStack stack) {
        UUID id = stack.get(UUID_COMPONENT.get());
        if (id == null) {
            id = UUID.randomUUID();
            stack.set(UUID_COMPONENT.get(), id);
        }
        return id;
    }

    public static void prepareDrop(EntityJoinLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity() instanceof ItemEntity drop
                && type(drop.getItem()) == DeviceType.RECON_BIRD) {
            var stack = drop.getItem();
            ensure(stack);
            GlassesNames.assign(stack, event.getLevel().getRandom());
        }
    }
}
