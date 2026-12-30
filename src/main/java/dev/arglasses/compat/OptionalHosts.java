package dev.arglasses.compat;

import net.neoforged.fml.ModList;

/** 可选宿主的识别入口。宿主存在时允许能力探测，不表示接管或绘制已经成功。 */
public final class OptionalHosts {
    private OptionalHosts() {}

    public static boolean installed(String id) {
        return ModList.get().isLoaded(id);
    }

    public static boolean tacz() { return Installed.TACZ; }
    public static boolean superb() { return Installed.SUPERB; }
    public static boolean lensZoom() { return Installed.LENS; }

    private static final class Installed {
        static final boolean TACZ = installed("tacz");
        static final boolean SUPERB = installed("superbwarfare");
        static final boolean LENS = installed("scope_lens_zoom");
    }
}
