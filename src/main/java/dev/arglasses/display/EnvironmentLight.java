package dev.arglasses.display;

/** 采样层将 Minecraft 天空、方块光和水下状态映射到分别控制边框和玻璃的系数。 */
public final class EnvironmentLight {
    public record Material(float border, float background) {}

    private EnvironmentLight() {}

    public static Material sample(int sky, int block, int skyDarken, boolean water, float manual, boolean automatic) {
        return sample(sky, block, skyDarken, water, manual, automatic, 1);
    }

    public static Material sample(int sky, int block, int skyDarken, boolean water, float manual,
                                  boolean automatic, float adaptation) {
        float gain = Math.clamp(manual, .35f, 1.5f);
        if (!automatic) return new Material(gain, gain);
        float light = Math.clamp(Math.max(sky - skyDarken, block) / 15f, 0, 1);
        float border = (.62f + .53f * light) * (water ? 1.08f : 1);
        float background = .66f + .45f * light * light;
        float mix = Math.clamp(adaptation, 0, 1);
        return new Material(gain * (1 + (border - 1) * mix), gain * (1 + (background - 1) * mix));
    }

    public static float blend(float old, float target, float seconds, float speed) {
        return old + (target - old) * (float)-Math.expm1(-Math.max(0, seconds) * speed);
    }
}
