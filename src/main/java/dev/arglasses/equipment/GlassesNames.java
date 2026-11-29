package dev.arglasses.equipment;

import com.mojang.serialization.Codec;
import dev.arglasses.ARGlasses;
import java.util.LinkedHashMap;
import java.util.function.Supplier;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.util.RandomSource;
import net.neoforged.neoforge.registries.DeferredRegister;

/** 设备共享的确定性名称生成器，沿用眼镜旧种子组件和原后缀算法。 */
public final class GlassesNames {
    public static final DeferredRegister.DataComponents COMPONENTS = DeferredRegister.createDataComponents(net.minecraft.core.registries.Registries.DATA_COMPONENT_TYPE, ARGlasses.ID);
    public static final Supplier<DataComponentType<Long>> SEED = COMPONENTS.registerComponentType("name_seed",
            builder -> builder.persistent(Codec.LONG).networkSynchronized(ByteBufCodecs.VAR_LONG));

    private static final int[] RAINBOW = {0xff626e, 0xffae5d, 0xffe776, 0x94fb8b, 0x59efff, 0x8fa7ff, 0xdb8bff};
    private record TitleKey(long seed, String prefix) {}
    private static final LinkedHashMap<TitleKey, Component> CACHE = new LinkedHashMap<>(128, .75f, true);

    private GlassesNames() {}

    public static boolean assign(ItemStack stack, RandomSource random) {
        if (dev.arglasses.core.device.DeviceIdentity.type(stack) == null) return false;
        boolean needsIdentity = !stack.has(dev.arglasses.core.device.DeviceIdentity.UUID_COMPONENT.get());
        dev.arglasses.core.device.DeviceIdentity.ensure(stack);
        if (stack.has(SEED.get())) return needsIdentity;
        stack.set(SEED.get(), random.nextLong());
        return true;
    }

    /** 依据种子和设备前缀生成稳定显示名，玩家自定义名由原版优先处理。 */
    public static synchronized Component colored(long seed, String prefix) {
        var key = new TitleKey(seed, prefix);
        var existing = CACHE.get(key);
        if (existing != null) return existing;
        var name = GlassesTitles.describe(seed);
        var result = Component.translatable(prefix).withStyle(ChatFormatting.GOLD).append(" ");
        if (name.mythic()) {
            var title = name.sections().getFirst();
            int hue = 0;
            for (int i = 0; i < title.length();) {
                int point = title.codePointAt(i);
                result.append(Component.literal(Character.toString(point)).withColor(RAINBOW[hue++ % RAINBOW.length]));
                i += Character.charCount(point);
            }
        } else {
            result.append(Component.literal(String.join(" ", name.sections())).withColor(name.accent()));
        }
        CACHE.put(key, result);
        if (CACHE.size() > 512) CACHE.remove(CACHE.keySet().iterator().next());
        return result;
    }

    static final class GlassesItem extends Item {
        GlassesItem(Properties properties) { super(properties); }

        @Override public Component getName(ItemStack stack) {
            Long seed = stack.get(SEED.get());
            return seed == null ? super.getName(stack).copy().withStyle(ChatFormatting.GOLD) : colored(seed, "item.arglasses.series");
        }

        @Override public void inventoryTick(ItemStack stack, Level level, Entity entity, int slot, boolean selected) {
            if (!level.isClientSide) assign(stack, level.getRandom());
        }
    }
}
