package dev.arglasses.compat.crafting;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import net.minecraft.world.item.ItemStack;

/** 公开 JEI API 暂无作弊会话。仅在已安装宿主具备完整方法签名时委托其原生权限流程。 */
final class JeiCheatAccess {
    private final Object toggles;
    private final Method enabled, overlay, toggle, configs, clientConfig, connection, give;
    private final Constructor<?> commands;
    private final Object one, max;

    static JeiCheatAccess bind() {
        try { return new JeiCheatAccess(); }
        catch (ReflectiveOperationException | LinkageError | RuntimeException failure) {
            com.mojang.logging.LogUtils.getLogger().debug("JEI cheat bridge unavailable; use the native JEI panel", failure);
            return null;
        }
    }

    private JeiCheatAccess() throws ReflectiveOperationException {
        ClassLoader loader = JeiCheatAccess.class.getClassLoader();
        var host = Class.forName("mezz.jei.common.Internal",false,loader);
        var toggleSource = host.getMethod("getClientToggleState");
        enabled = toggleSource.getReturnType().getMethod("isCheatItemsEnabled");
        toggle = toggleSource.getReturnType().getMethod("toggleCheatItemsEnabled");
        overlay = toggleSource.getReturnType().getMethod("isOverlayEnabled");
        configs = host.getMethod("getJeiClientConfigs");
        clientConfig = configs.getReturnType().getMethod("getClientConfig");
        connection = host.getMethod("getServerConnection");
        var utility = Class.forName("mezz.jei.gui.util.CommandUtil",false,loader);
        var amount = Class.forName("mezz.jei.gui.util.GiveAmount",false,loader);
        one = amount.getField("ONE").get(null);
        max = amount.getField("MAX").get(null);
        commands = utility.getConstructor(clientConfig.getReturnType(),connection.getReturnType());
        give = utility.getMethod("giveStack",ItemStack.class,amount);
        if (enabled.getReturnType()!=boolean.class || overlay.getReturnType()!=boolean.class
                || give.getReturnType()!=void.class) throw new NoSuchMethodException("JEI cheat signatures");
        toggles = toggleSource.invoke(null);
    }

    void toggle() {
        try { toggle.invoke(toggles); }
        catch (ReflectiveOperationException error) { throw new IllegalStateException(error); }
    }

    boolean overlayEnabled() { return flag(overlay); }
    boolean enabled() { return flag(enabled); }

    private boolean flag(Method method) {
        try { return (boolean)method.invoke(toggles); }
        catch (ReflectiveOperationException failure) { throw new IllegalStateException(failure); }
    }

    void give(ItemStack stack, boolean single) {
        try {
            Object instance = commands.newInstance(clientConfig.invoke(configs.invoke(null)),connection.invoke(null));
            give.invoke(instance,stack,single ? one : max);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("JEI native item request failed",failure);
        }
    }
}
