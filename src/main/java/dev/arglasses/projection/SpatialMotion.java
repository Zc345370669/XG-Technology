package dev.arglasses.projection;

/**
 * 相机与玩家运动 --> 阻尼积分 --> 各模块的视差与位移
 *                     ^
 *                  用户参数
 *
 * 每帧采用固定时间步长，透明度用解析指数函数，低帧率下也按实际时间收拢。
 */
public final class SpatialMotion {
    public float x, y, slide, slideY, visibility, avoidance;
    private float vx, vy, slideVelocity, verticalVelocity, remainder;
    private static final float STEP = 1f / 180;

    public void reset(float initialVisibility) {
        x = y = slide = slideY = avoidance = vx = vy = slideVelocity = verticalVelocity = remainder = 0;
        visibility = initialVisibility;
    }

    public void step(float dt, float targetX, float targetY, float targetSlide, float fade, float avoid, float damping) {
        step(dt, targetX, targetY, Math.clamp(targetSlide, -29, 29), 0, fade, avoid, damping, 1);
        slide = Math.clamp(slide, -29, 29);
    }

    public void step(float dt, float targetX, float targetY, float targetSlide, float verticalSlide,
                     float fade, float avoid, float damping, float animationSpeed) {
        float seconds = Math.clamp(dt, 0, .25f);
        remainder += seconds;
        float friction = (float)Math.exp(-damping * STEP);
        while (remainder >= STEP) {
            vx = (vx + (targetX - x) * 155 * STEP) * friction;
            vy = (vy + (targetY - y) * 155 * STEP) * friction;
            slideVelocity = (slideVelocity + (targetSlide - slide) * 155 * STEP) * friction;
            verticalVelocity = (verticalVelocity + (verticalSlide - slideY) * 155 * STEP) * friction;
            x = Math.clamp(x + vx * STEP, -14, 14);
            y = Math.clamp(y + vy * STEP, -12, 12);
            slide = Math.clamp(slide + slideVelocity * STEP, -40, 40);
            slideY = Math.clamp(slideY + verticalVelocity * STEP, -40, 40);
            if (Math.abs(x) >= 14) vx = 0;
            if (Math.abs(y) >= 12) vy = 0;
            if (Math.abs(slide) >= 40) slideVelocity = 0;
            if (Math.abs(slideY) >= 40) verticalVelocity = 0;
            remainder -= STEP;
        }
        float blend = (float)-Math.expm1(-12 * animationSpeed * seconds);
        visibility += (fade - visibility) * blend;
        avoidance += (avoid - avoidance) * blend;
    }
}
