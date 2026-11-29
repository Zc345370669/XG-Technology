package dev.arglasses.equipment;

import java.util.List;
import java.util.SplittableRandom;

/** Stable title lookup for a persisted server-issued seed. */
public final class GlassesTitles {
    private GlassesTitles() {}

    private static final String[] TECHNOLOGY = {"Pro", "Max", "Ultra", "Plus", "5G", "AI", "Turbo", "RS", "Ultimate",
            "Quantum", "Photon", "Fusion", "Orbit", "XR", "Holo", "Zero", "Neo", "Optic", "Hyper"};
    private static final String[] EDITION = {"典藏版", "限定版", "量子", "至尊", "旗舰", "未来科技", "星际版", "终极版",
            "下界限定", "末地特别版", "红石工程版", "钻石典藏", "紫水晶光谱", "附魔原型", "TNT 特仕", "苦力怕认证",
            "方块纪念版", "雪傀儡街机版", "鞘翅竞速", "监守者静音", "信标矩阵"};
    private static final String[] MYTHIC = {"彩虹信标 · Γ∞", "末影之眼 · 0xC0FFEE", "创世红石 · Ω", "七色方块之王"};

    private static final int[] ACCENTS = {0x58efff, 0xef91ff, 0x8afca9, 0xff835d};

    public record Name(List<String> sections, int accent, boolean mythic) {}

    public static Name describe(long seed) {
        var random = new SplittableRandom(seed);
        if (random.nextInt(2048) == 0) return new Name(List.of(MYTHIC[random.nextInt(MYTHIC.length)]), ACCENTS[2], true);
        String tech = TECHNOLOGY[random.nextInt(TECHNOLOGY.length)];
        String edition = EDITION[random.nextInt(EDITION.length)];
        String model = switch (random.nextInt(4)) {
            case 0 -> "X" + random.nextInt(10, 1000);
            case 1 -> random.nextInt(2000, 10000) + " MK" + random.nextInt(2, 21);
            case 2 -> "0x" + Integer.toHexString(random.nextInt(256, 65536)).toUpperCase(java.util.Locale.ROOT);
            default -> "V" + random.nextInt(2, 100) + "." + random.nextInt(10);
        };
        return new Name(List.of(tech, model, edition), ACCENTS[random.nextInt(ACCENTS.length)], false);
    }

}
