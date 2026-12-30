package dev.arglasses.compat;

import com.mojang.logging.LogUtils;
import dev.arglasses.client.TickReadouts;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.ItemStack;

/** TaCZ Additions 激光指示器状态。宿主仍绘制真实激光和命中点。 */
public final class TaczAddonLaser {
    public enum Status { NONE, ON, OFF }
    private record Access(Method installed, Method enabled) {}
    private static final Access ACCESS = bind();
    private static final TickReadouts<Status> SAMPLES = new TickReadouts<>();
    private static boolean failed;

    private TaczAddonLaser() {}

    private static Access bind() {
        if (!OptionalHosts.installed("taczadditions")) return null;
        try {
            var loader = TaczAddonLaser.class.getClassLoader();
            var data = Class.forName("com.raiiiden.taczadditions.util.LaserToggleData",false,loader);
            var client = Class.forName("com.raiiiden.taczadditions.client.ClientLaserToggleState",false,loader);
            var installed = data.getMethod("hasLaser",HolderLookup.Provider.class,ItemStack.class);
            var enabled = client.getMethod("isLaserEnabled",ItemStack.class);
            for (var method : new Method[]{installed,enabled}) {
                if (method.getReturnType()!=boolean.class || !Modifier.isStatic(method.getModifiers()))
                    throw new NoSuchMethodException(method.toString());
            }
            return new Access(installed,enabled);
        } catch (ReflectiveOperationException | LinkageError error) {
            LogUtils.getLogger().warn("TaCZ Additions laser state unavailable",error);
            return null;
        }
    }

    public static Status read(LocalPlayer player, ItemStack gun) {
        if (ACCESS == null || failed || player == null || gun.isEmpty()) return Status.NONE;
        return SAMPLES.read(player.level(),player,player.tickCount,gun,() -> {
            try {
                if (!(boolean)ACCESS.installed.invoke(null,player.registryAccess(),gun)) return Status.NONE;
                return (boolean)ACCESS.enabled.invoke(null,gun) ? Status.ON : Status.OFF;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                failed = true;
                LogUtils.getLogger().warn("TaCZ Additions laser display returned to host",error);
                return Status.NONE;
            }
        });
    }

    public static void reset() { SAMPLES.clear(); }
}
