package dev.arglasses.client.camera;

/** 渲染通道标识。机械鸟识别层只接收显式的全屏或离屏摄像上下文。 */
public enum CameraContext {
    PLAYER, BIRD_FULLSCREEN, BIRD_WINDOW, BIRD_MAP;

    public boolean permitsDetection() { return this != PLAYER; }
}
