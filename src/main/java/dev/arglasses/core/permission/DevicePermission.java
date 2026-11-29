package dev.arglasses.core.permission;

/** 设备操作权限。控制、配置和只读摄像分别校验，管理员使用服务端原版权限。 */
public enum DevicePermission {
    OWNER, CONTROL, VIEW, CONFIGURE, ADMIN
}
