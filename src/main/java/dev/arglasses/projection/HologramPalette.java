package dev.arglasses.projection;

/** Client-only presentation state. Accent tint never changes danger, warning or text semantics. */
public final class HologramPalette {
    public static final int CYAN = 0x6ddff4;
    public static final int ICE = 0xe0f7ff;
    public static final int DANGER = 0xff565f;
    public static final int WARNING = 0xffcf79;
    public static final int SPECIAL = 0xd597ff;
    public static final int GLASS = 0x081a28;

    private static int accent = CYAN;
    private static float opacity = 1, glow = 1, info = 1;
    private static long last;
    private static double phase;

    private HologramPalette() {}

    public static void frame(ProjectionSettings settings, long time) {
        accent = settings.themeAccent;
        opacity = settings.themeOpacity;
        glow = settings.themeGlow;
        info = settings.infoAlpha;
        phase += last == 0 ? 0 : Math.clamp(time - last, 0, 100) * settings.themeSpeed;
        last = time;
    }

    public static long animationMillis() { return (long)phase; }
    public static float opacity() { return opacity * HologramRenderer.moduleAlpha() * dev.arglasses.client.optic.OpticHud.recovery(); }
    public static float info() { return info * HologramRenderer.moduleInfo(); }
    public static float glow() { return glow; }
    public static float ease(float value) {
        float p = Math.clamp(value, 0, 1);
        return p * p * (3 - 2 * p);
    }

    public static int tint(int fallback) {
        int rgb = fallback & 0xffffff;
        int r = rgb >> 16 & 255, g = rgb >> 8 & 255, b = rgb & 255;
        // Shift decorative cyan hues while keeping semantic green, amber, red, purple and pale text.
        if (accent == CYAN || b < 108 || g < 100 || b < g - 36 || r * 1.48 > Math.min(g, b)) return rgb;
        return channel(r, CYAN >> 16 & 255, accent >> 16 & 255) << 16
                | channel(g, CYAN >> 8 & 255, accent >> 8 & 255) << 8
                | channel(b, CYAN & 255, accent & 255);
    }

    private static int channel(int original, int base, int destination) {
        return Math.clamp(original + destination - base, 0, 255);
    }

    public static int color(int rgb, float opacity) {
        return Math.round(255 * Math.clamp(opacity, 0, 1)) << 24 | (rgb & 0xffffff);
    }
}
