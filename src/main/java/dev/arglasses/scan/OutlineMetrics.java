package dev.arglasses.scan;

import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;

/** 可选采样窗口只计实际轮廓提交。CPU 时间涵盖渲染线程调用，不等待 GPU。 */
final class OutlineMetrics {
    private final String pass;
    private long started, nanos;
    private int frames, peak, fps;
    OutlineMetrics(String pass) { this.pass=pass; }

    void sample(Minecraft mc, long begin, int models, int width, int height) {
        long now = System.nanoTime();
        if (started == 0) started = now;
        nanos += now-begin;
        frames++;
        peak = Math.max(peak,models);
        fps += mc.getFps();
        if (now-started < 3_000_000_000L) return;
        var runtime=Runtime.getRuntime();
        long heap=(runtime.totalMemory()-runtime.freeMemory())/(1024*1024);
        double mip=width*(double)height*8/(1024*1024);
        LogUtils.getLogger().info("AR 轮廓 [{}] 提交={} 峰值模型={} 客户端FPS均值={} CPU均值ms={} Java堆MiB={} 遮罩估算MiB={}",
                pass, frames, peak, fps/frames, (nanos/1_000_000d)/frames, heap, mip);
        reset();
    }

    void reset() { started=0; nanos=0; frames=0; peak=0; fps=0; }
}
