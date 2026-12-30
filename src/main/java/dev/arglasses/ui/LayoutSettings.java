package dev.arglasses.ui;

import dev.arglasses.projection.HologramRenderer.Panel;
import dev.arglasses.projection.HologramPalette;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.EnumMap;
import java.util.Map;
import java.util.Properties;

public final class LayoutSettings {
    public enum Element { HOTBAR, SCANNER, BOSS, SLOT, DAMAGE, BALLISTIC, HEALTH, ARMOR, FOOD, AIR,
        EFFECTS, MOB_BARS, NAVIGATION, TACTICAL, KILL, XP, STORAGE, AVATAR, EQUIPMENT, CRAFTING, BAG_HOTBAR, BAG_EFFECTS, LEAD, ARTILLERY,
        SCAN_PULSE, SCAN_OUTLINE, GEAR_HEAD, GEAR_CHEST, GEAR_LEGS, GEAR_FEET, GEAR_HAND, CROSSHAIR, AMMO, WARNING, FLIGHT_INSTRUMENTS, FLIGHT_TIME, DROP_DISTANCE, RECON_CAMERA, WEAPON_PANEL, WEAPON_HEAT, WEAPON_CHARGE, JEI;

        public boolean worldScan() { return this == SCAN_PULSE || this == SCAN_OUTLINE; }
        public boolean gear() { return ordinal() >= GEAR_HEAD.ordinal() && ordinal() <= GEAR_HAND.ordinal(); }
    }
    public enum Preset { EXPLORATION, COMBAT, BUILDING, CUSTOM }

    public record Transform(float x, float y, float depth, float yaw, float scale,
                            float opacity, float arc, boolean visible, float pitch, float roll, float perspective,
                            int color, float background, float border, float glow, float scan, boolean locked, boolean animated,
                            float thickness, float parallax, float animationStrength) {
        public Transform(float x, float y, float depth, float yaw, float scale, float opacity, float arc, boolean visible) {
            this(x, y, depth, yaw, scale, opacity, arc, visible, 0, 0, 1, 0xffffff, 1, 1, 1, 1, false, true);
        }

        /** 旧调用和配置缺少空间材质时使用可读性优先的默认层厚。 */
        public Transform(float x, float y, float depth, float yaw, float scale, float opacity, float arc,
                         boolean visible, float pitch, float roll, float perspective, int color,
                         float background, float border, float glow, float scan, boolean locked, boolean animated) {
            this(x,y,depth,yaw,scale,opacity,arc,visible,pitch,roll,perspective,color,background,border,glow,scan,
                    locked,animated,1,1,1);
        }

        public Transform {
            x = bounded(x, -450, 450, 0);
            y = bounded(y, -300, 300, 0);
            depth = bounded(depth, -64, 240, 0);
            yaw = bounded(yaw, -60, 60, 0);
            scale = bounded(scale, 0.5f, 2, 1);
            opacity = bounded(opacity, 0.25f, 1, 1);
            arc = bounded(arc, -3, 3, 0);
            pitch = bounded(pitch, -60, 60, 0);
            roll = bounded(roll, -180, 180, 0);
            perspective = bounded(perspective, 0, 1.4f, 1);
            color &= 0xffffff;
            background = bounded(background, 0, 1, 1);
            border = bounded(border, 0, 1, 1);
            glow = bounded(glow, 0, 1, 1);
            scan = bounded(scan, 0, 1, 1);
            thickness = bounded(thickness, .25f, 2, 1);
            parallax = bounded(parallax, 0, 2, 1);
            animationStrength = bounded(animationStrength, 0, 2, 1);
        }

        public Panel panel() { return new Panel(x, y, depth, pitch, yaw, roll, scale, perspective); }
        public Transform move(float dx, float dy) {
            return new Transform(x + dx, y + dy, depth, yaw, scale, opacity, arc, visible, pitch, roll,
                    perspective, color, background, border, glow, scan, locked, animated, thickness, parallax, animationStrength);
        }

        public float property(int property) {
            return switch (property) {
                case 0 -> depth; case 1 -> yaw; case 2 -> scale; case 3 -> opacity; case 4 -> arc;
                case 5 -> pitch; case 6 -> roll; case 7 -> perspective;
                case 8 -> background; case 9 -> border; case 10 -> glow; case 11 -> scan;
                case 12 -> color >> 16 & 255; case 13 -> color >> 8 & 255; case 14 -> color & 255;
                case 15 -> thickness; case 16 -> parallax; case 17 -> animationStrength;
                default -> throw new IllegalArgumentException("Unknown layout property");
            };
        }
        public Transform update(int p, float n) {
            int rgb = color;
            if (p >= 12 && p <= 14) {
                int shift = (14 - p) * 8;
                rgb = color & ~(255 << shift) | Math.clamp(Math.round(property(p) + n), 0, 255) << shift;
            }
            return new Transform(x, y, depth + (p == 0 ? n : 0), yaw + (p == 1 ? n : 0),
                    scale + (p == 2 ? n : 0), opacity + (p == 3 ? n : 0), arc + (p == 4 ? n : 0),
                    visible, pitch + (p == 5 ? n : 0), roll + (p == 6 ? n : 0), perspective + (p == 7 ? n : 0),
                    rgb, background + (p == 8 ? n : 0), border + (p == 9 ? n : 0),
                    glow + (p == 10 ? n : 0), scan + (p == 11 ? n : 0), locked, animated,
                    thickness + (p == 15 ? n : 0), parallax + (p == 16 ? n : 0), animationStrength + (p == 17 ? n : 0));
        }
        public Transform flags(boolean shown, boolean lock) {
            return new Transform(x, y, depth, yaw, scale, opacity, arc, shown, pitch, roll,
                    perspective, color, background, border, glow, scan, lock, animated, thickness, parallax, animationStrength);
        }
        public Transform withAnimation(boolean value) {
            return new Transform(x, y, depth, yaw, scale, opacity, arc, visible, pitch, roll,
                    perspective, color, background, border, glow, scan, locked, value, thickness, parallax, animationStrength);
        }
        public Transform toggle() { return flags(!visible, locked); }
        public Transform tint(int rgb) {
            return new Transform(x, y, depth, yaw, scale, opacity, arc, visible, pitch, roll,
                    perspective, rgb, background, border, glow, scan, locked, animated, thickness, parallax, animationStrength);
        }
        public Transform fit(float width, float height, float contentX, float contentY) {
            float maxX = Math.max(0, width - contentX * scale);
            float maxY = Math.max(0, height - contentY * scale);
            return move(Math.clamp(x, -maxX, maxX) - x, Math.clamp(y, -maxY, maxY) - y);
        }
        public int tinted(int fallback) { return color == 0xffffff ? HologramPalette.tint(fallback) : color; }
        public int argb(float intensity, int fallback) {
            float alpha = opacity * HologramPalette.opacity() * HologramPalette.info() * Math.clamp(intensity, 0, 1);
            // 原版字体将 0–3 alpha 的 ARGB 当成未提供透明度；保留低于 2% 的安全边界。
            return HologramPalette.color(tinted(fallback), Math.max(4f / 255, alpha));
        }
        private static float bounded(float value, float min, float max, float fallback) {
            return Float.isFinite(value) ? Math.clamp(value, min, max) : fallback;
        }
    }

    public record Size(int width, int height) {
        public Size {
            width = Math.clamp(width, 56, 360);
            height = Math.clamp(height, 52, 520);
        }
    }

    public record Layout(Preset preset, Map<Element, Transform> transforms, Map<Element, Integer> groups,
                         Map<Element, Integer> order, boolean snap, boolean equipmentBound,
                         Map<Element, Size> sizes, boolean autoFlip, java.util.Set<Element> legacyVitals) {
        public Layout(Preset preset, Map<Element, Transform> transforms) {
            this(preset, transforms, Map.of(), Map.of(), false, true, Map.of(), false, java.util.Set.of());
        }

        public Layout {
            transforms = Map.copyOf(transforms);
            groups = Map.copyOf(groups);
            order = Map.copyOf(order);
            sizes = Map.copyOf(sizes);
            legacyVitals = java.util.Set.copyOf(legacyVitals);
        }
        public int group(Element element) { return groups.getOrDefault(element, 0); }
        public int layer(Element element) { return order.getOrDefault(element, element.ordinal()); }
        public Layout withSnap(boolean value) { return new Layout(preset, transforms, groups, order, value, equipmentBound, sizes, autoFlip, legacyVitals); }
        public Layout withEquipmentBound(boolean bound) {
            return new Layout(Preset.CUSTOM, transforms, groups, order, snap, bound, sizes, autoFlip, legacyVitals);
        }
        public Layout group(java.util.Set<Element> selection, int group) {
            EnumMap<Element, Integer> updated = new EnumMap<>(Element.class);
            updated.putAll(groups);
            for (Element element : selection) {
                if (group == 0) updated.remove(element);
                else updated.put(element, group);
            }
            return new Layout(Preset.CUSTOM, transforms, updated, order, snap, equipmentBound, sizes, autoFlip, legacyVitals);
        }
        public Layout layer(Element element, int offset) {
            EnumMap<Element, Integer> updated = new EnumMap<>(Element.class);
            updated.putAll(order);
            updated.put(element, Math.clamp(layer(element) + offset, -32, 32));
            return new Layout(Preset.CUSTOM, transforms, groups, updated, snap, equipmentBound, sizes, autoFlip, legacyVitals);
        }
        public Layout resize(Element element, Size size) {
            var next = new EnumMap<Element, Size>(Element.class);
            next.putAll(sizes);
            if (size == null) next.remove(element);
            else next.put(element, element==Element.JEI ? size : new Size(size.width(),Math.min(size.height(),260)));
            return new Layout(Preset.CUSTOM, transforms, groups, order, snap, equipmentBound, next, autoFlip, legacyVitals);
        }
        public Layout withAutoFlip(boolean enabled) {
            return new Layout(preset, transforms, groups, order, snap, equipmentBound, sizes, enabled, legacyVitals);
        }
        public Layout reset(Element element) {
            var defaults = LayoutSettings.preset(Preset.EXPLORATION);
            var layers = new EnumMap<Element, Integer>(Element.class);
            layers.putAll(order);
            layers.remove(element);
            var result = edit(element, defaults.get(element)).resize(element, null);
            var legacy = new java.util.HashSet<>(legacyVitals);
            legacy.remove(element);
            return new Layout(Preset.CUSTOM, result.transforms, groups, layers, snap, equipmentBound, result.sizes, autoFlip, legacy);
        }
        public Transform get(Element element) { return transforms.get(element); }
        public Layout edit(Element element, Transform value) {
            EnumMap<Element, Transform> next = new EnumMap<>(Element.class);
            next.putAll(transforms);
            next.put(element, value);
            return new Layout(Preset.CUSTOM, next, groups, order, snap, equipmentBound, sizes, autoFlip, legacyVitals);
        }
    }

    private LayoutSettings() {}

    public static Layout preset(Preset preset) {
        EnumMap<Element, Transform> values = new EnumMap<>(Element.class);
        for (Element element : Element.values()) values.put(element, new Transform(0, 0, 0, 0, 1, 1, 0, true));
        values.put(Element.HOTBAR, new Transform(0, 0, 0, 0, 1, 1, preset == Preset.COMBAT ? -.55f : 0, true));
        values.put(Element.SCANNER, new Transform(0, 20, 0, 0, 1, 1, 0, preset != Preset.BUILDING));
        values.put(Element.FLIGHT_TIME, values.get(Element.FLIGHT_TIME).move(0,-31));
        values.put(Element.DROP_DISTANCE, values.get(Element.DROP_DISTANCE).move(-48,-4));
        values.put(Element.WEAPON_PANEL, new Transform(0, 0, 9, 0, 1, 1, 0, true));
        values.put(Element.RECON_CAMERA, new Transform(0, 0, 0, 0, 1, .92f, 0, true));
        values.put(Element.BOSS, new Transform(0, 12, 0, 0, 1, 1, 0, true));
        return new Layout(preset, values);
    }

    public static Layout load(Path path) throws IOException {
        if (!Files.exists(path)) return preset(Preset.EXPLORATION);
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            return read(reader);
        }
    }

    private static Layout read(Reader reader) throws IOException {
        Properties p = new Properties();
        p.load(reader);
        Preset preset;
        try {
            preset = Preset.valueOf(p.getProperty("preset", ""));
        } catch (IllegalArgumentException ignored) {
            preset = Preset.EXPLORATION;
        }
        Layout defaults = preset(preset);
        EnumMap<Element, Transform> values = new EnumMap<>(Element.class);
        EnumMap<Element, Integer> groups = new EnumMap<>(Element.class);
        EnumMap<Element, Integer> order = new EnumMap<>(Element.class);
        var sizes = new EnumMap<Element, Size>(Element.class);
        for (Element e : Element.values()) {
            Transform t = defaults.get(e);
            String k = e.name().toLowerCase(java.util.Locale.ROOT) + ".";
            // 旧布局把数字跟随刻度尺。仅在缺少新键时迁移偏移和可见性。
            Element ruler=e==Element.FLIGHT_TIME?Element.LEAD:e==Element.DROP_DISTANCE?Element.ARTILLERY:null;
            if(ruler!=null && !p.containsKey(k+"x") && values.containsKey(ruler)) {
                var previous=values.get(ruler);
                t=new Transform(t.x()+previous.x(),t.y()+previous.y(),0,0,previous.scale(),
                        previous.opacity(),0,previous.visible());
            }
            if (p.containsKey(k + "width") && p.containsKey(k + "height")) {
                // 旧默认窗口从视口计算，从未保存宽高。仅存在于文件的宽高视为明确编辑。
                int height = Math.round(number(p, k + "height", 80));
                sizes.put(e, new Size(Math.round(number(p, k + "width", 100)), e==Element.JEI ? height : Math.min(height,260)));
            }
            if (p.containsKey(k + "group")) {
                int group = Math.clamp(Math.round(number(p, k + "group", 0)), 0, 99);
                if (group > 0) groups.put(e, group);
            }
            if (p.containsKey(k + "layer")) order.put(e, Math.clamp(Math.round(number(p, k + "layer", e.ordinal())), -32, 32));
            values.put(e, new Transform(number(p, k + "x", t.x), number(p, k + "y", t.y),
                    number(p, k + "depth", t.depth), number(p, k + "yaw", t.yaw),
                    number(p, k + "scale", t.scale), number(p, k + "opacity", t.opacity),
                    number(p, k + "arc", t.arc), flag(p, k + "visible", t.visible),
                    number(p, k + "pitch", t.pitch), number(p, k + "roll", t.roll),
                    number(p, k + "perspective", t.perspective), rgb(p.getProperty(k + "color"), t.color),
                    number(p, k + "background", t.background), number(p, k + "border", t.border),
                    number(p, k + "glow", t.glow), number(p, k + "scan", t.scan), flag(p, k + "locked", t.locked), flag(p, k + "animated", t.animated),
                    number(p,k+"thickness",t.thickness), number(p,k+"parallax",t.parallax), number(p,k+"animation_strength",t.animationStrength)));
        }
        // 旧文件的像素偏移依赖旧锚点，逐项保留，重置单项时才采用新锚点。
        var legacy = java.util.EnumSet.noneOf(Element.class);
        for (var element : java.util.List.of(Element.HEALTH,Element.ARMOR,Element.FOOD,Element.XP,Element.EFFECTS)) {
            if (flag(p, "anchor.legacy." + element.name().toLowerCase(java.util.Locale.ROOT),
                    !p.containsKey("anchor.vitals_version"))) legacy.add(element);
        }
        return new Layout(preset, values, groups, order, flag(p, "snap", false), flag(p, "equipment.bound", true),
                sizes, flag(p, "craft.auto_flip", false), legacy);
    }

    public static String exportLayout(Layout layout) throws IOException {
        var writer = new java.io.StringWriter();
        write(writer, layout);
        return writer.toString();
    }

    public static Layout importLayout(String text) throws IOException {
        if (text.length() > 32768 || !text.startsWith("#AR Glasses first-person layout")) {
            throw new IOException("Unrecognized AR Glasses layout");
        }
        return read(new java.io.StringReader(text));
    }

    private static void write(Writer writer, Layout layout) throws IOException {
        Properties p = new Properties();
        p.setProperty("preset", layout.preset.name());
        p.setProperty("snap", Boolean.toString(layout.snap));
        p.setProperty("equipment.bound", Boolean.toString(layout.equipmentBound));
        p.setProperty("craft.auto_flip", Boolean.toString(layout.autoFlip));
        p.setProperty("anchor.vitals_version", "1");
        for (var element : layout.legacyVitals)
            p.setProperty("anchor.legacy." + element.name().toLowerCase(java.util.Locale.ROOT), "true");
        for (Element e : Element.values()) {
            Transform t = layout.get(e);
            String k = e.name().toLowerCase(java.util.Locale.ROOT) + ".";
            if (layout.groups.containsKey(e)) p.setProperty(k + "group", Integer.toString(layout.group(e)));
            if (layout.order.containsKey(e)) p.setProperty(k + "layer", Integer.toString(layout.layer(e)));
            var size = layout.sizes.get(e);
            if (size != null) {
                p.setProperty(k + "width", Integer.toString(size.width()));
                p.setProperty(k + "height", Integer.toString(size.height()));
            }
            p.setProperty(k + "x", Float.toString(t.x));
            p.setProperty(k + "y", Float.toString(t.y));
            p.setProperty(k + "depth", Float.toString(t.depth));
            p.setProperty(k + "yaw", Float.toString(t.yaw));
            p.setProperty(k + "scale", Float.toString(t.scale));
            p.setProperty(k + "opacity", Float.toString(t.opacity));
            p.setProperty(k + "arc", Float.toString(t.arc));
            p.setProperty(k + "visible", Boolean.toString(t.visible));
            p.setProperty(k + "pitch", Float.toString(t.pitch));
            p.setProperty(k + "roll", Float.toString(t.roll));
            p.setProperty(k + "perspective", Float.toString(t.perspective));
            p.setProperty(k + "color", String.format(java.util.Locale.ROOT, "%06X", t.color));
            p.setProperty(k + "background", Float.toString(t.background));
            p.setProperty(k + "border", Float.toString(t.border));
            p.setProperty(k + "glow", Float.toString(t.glow));
            p.setProperty(k + "scan", Float.toString(t.scan));
            p.setProperty(k + "locked", Boolean.toString(t.locked));
            p.setProperty(k + "animated", Boolean.toString(t.animated));
            p.setProperty(k + "thickness", Float.toString(t.thickness));
            p.setProperty(k + "parallax", Float.toString(t.parallax));
            p.setProperty(k + "animation_strength", Float.toString(t.animationStrength));
        }
        p.store(writer, "AR Glasses first-person layout");
    }

    public static void save(Path path, Layout layout) throws IOException {
        Files.createDirectories(path.toAbsolutePath().getParent());
        Path temporary = Files.createTempFile(path.toAbsolutePath().getParent(), "arglasses-layout-", ".tmp");
        try {
            try (Writer writer = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8)) {
                write(writer, layout);
            }
            try {
                Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    public static int rgb(String text, int fallback) {
        if (text == null) return fallback;
        String value = text.startsWith("#") ? text.substring(1) : text;
        if (!value.matches("[0-9A-Fa-f]{6}")) return fallback;
        return Integer.parseInt(value, 16);
    }

    private static boolean flag(Properties p, String key, boolean fallback) {
        String value = p.getProperty(key);
        if ("true".equalsIgnoreCase(value)) return true;
        if ("false".equalsIgnoreCase(value)) return false;
        return fallback;
    }

    private static float number(Properties p, String key, float fallback) {
        try {
            return Float.parseFloat(p.getProperty(key, Float.toString(fallback)));
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }
}
