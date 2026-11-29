package dev.arglasses.core.permission;

import dev.arglasses.core.persistence.DeviceDirectory;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;

/** 读取服务端身份和设备目录并进行逐项授权。玩家名称与客户端 UI 不能授予权限。 */
public final class DeviceAccess {
    private DeviceAccess() {}

    public static boolean allows(ServerPlayer player, UUID deviceId, UUID owner, DevicePermission permission) {
        boolean owns = player.getUUID().equals(owner);
        boolean admin = player.hasPermissions(2);
        return switch (permission) {
            case OWNER, CONTROL -> owns;
            case ADMIN -> admin;
            case CONFIGURE -> owns || admin;
            case VIEW -> owns || admin || DeviceDirectory.of(player.server).mayView(deviceId, player.getUUID());
        };
    }
}
