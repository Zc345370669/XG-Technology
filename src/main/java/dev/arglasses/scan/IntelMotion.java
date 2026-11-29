package dev.arglasses.scan;

/** 世界游戏刻驱动的展开和收拢。只改变边框宽度，文字和图标保持原始比例。 */
public record IntelMotion(float width, float text, float health, float state, float beam) {
    public static IntelMotion at(double age, int open, int hold, int contentFade, int close, boolean animated) {
        if (age < 0) return new IntelMotion(0, 0, 0, 0, 0);
        if (!animated) {
            float opacity = age < hold ? 1 : 0;
            return new IntelMotion(opacity, opacity, opacity, opacity, 0);
        }
        if (age >= hold + contentFade + close) return new IntelMotion(0, 0, 0, 0, 0);
        float closeFraction = ScanVisuals.smooth((age - hold - contentFade) / close);
        float width = ScanVisuals.smooth((age - 1) / Math.max(1, open - 1)) * (1 - closeFraction);
        float text = ScanVisuals.smooth((age - open * .61) / (open * .39))
                * (1 - ScanVisuals.smooth((age - hold) / contentFade));
        float health = ScanVisuals.smooth((age - open * .71) / (open * .29))
                * (1 - ScanVisuals.smooth((age - hold - .35) / Math.max(1, contentFade - .35)));
        float state = ScanVisuals.smooth((age - open * .83) / (open * .17))
                * (1 - ScanVisuals.smooth((age - hold - .6) / Math.max(1, contentFade - .6)));
        float beam = Math.max(1 - ScanVisuals.smooth(age / 4), closeFraction * (1 - closeFraction) * 2);
        return new IntelMotion(width, text, health, state, beam);
    }
}
