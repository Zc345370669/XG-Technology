package dev.arglasses.core.scheduler;

import dev.arglasses.core.config.FusionConfig.CameraQuality;

/** 附加摄像头的调度预算。由客户端渲染线程调用，主循环不等待附加任务。 */
public final class PerformanceCoordinator {
    private long nextFrame;

    /** 避免掉帧后连续补绘，给主画面和客户端输入优先执行机会。 */
    public boolean frameDue(long now, CameraQuality quality) {
        return frameDue(now,quality.fps);
    }

    public boolean frameDue(long now,int fps) {
        if (now < nextFrame) return false;
        nextFrame = now + 1_000_000_000L / fps;
        return true;
    }

    public void reset() { nextFrame = 0; }
}
