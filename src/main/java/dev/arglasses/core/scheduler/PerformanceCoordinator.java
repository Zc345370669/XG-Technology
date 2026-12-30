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

    /**
     * 地图和实时图传同开时，按实际离屏提交时间分摊 CPU。
     * 延迟只延后下一帧，避免在主帧之间补绘。始终给图传一个有限的最长等待。
     */
    public void account(long start,long end,double share) {
        if (!(share>0) || end<=start) return;
        long interval=Math.min(166_000_000L,(long)((end-start)/share));
        nextFrame=Math.max(nextFrame,start+interval);
    }

    public void reset() { nextFrame = 0; }
}
