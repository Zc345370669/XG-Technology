package dev.arglasses.ui.backpack;

import dev.arglasses.ui.LayoutSettings.Element;
import dev.arglasses.ui.LayoutSettings.Layout;
import dev.arglasses.ui.LayoutSettings.Size;
import dev.arglasses.ui.LayoutSettings.Transform;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import dev.arglasses.projection.SpatialPlane;

/**
 * 【模块关系】背包布局 -> 空间平面 -> BackpackCanvas 绘制 / BackpackInput 命中
 * 只处理几何，不改动容器和 Slot ID。
 */
public final class BackpackLayout {
    public enum Module {
        STORAGE(Element.STORAGE, 182, 166),
        AVATAR(Element.AVATAR, 82, 92),
        EQUIPMENT(Element.EQUIPMENT, 168, 104),
        CRAFTING(Element.CRAFTING, 116, 70),
        HOTBAR(Element.BAG_HOTBAR, 178, 52),
        EFFECTS(Element.BAG_EFFECTS, 78, 56);

        public final Element element;
        public final Size defaultSize;

        Module(Element element, int width, int height) {
            this.element = element;
            defaultSize = new Size(width, height);
        }

        public static Module of(Element element) {
            if (element.gear()) return EQUIPMENT;
            for (var module : VALUES) if (module.element == element) return module;
            return null;
        }
    }

    private static final Module[] VALUES = Module.values();
    private BackpackLayout() {}

    public record Point(float x, float y) {}

    public record Placement(Module module, Transform style, float x, float y, float scale, int width, int height,
                            SpatialPlane plane) {
        public Point screen(double localX, double localY) {
            var at = plane.project(localX, localY);
            return new Point(at.x(), at.y());
        }

        public Point local(double screenX, double screenY) {
            var at = plane.intersect(screenX, screenY);
            return new Point(at.x(), at.y());
        }

        Placement offsetY(int dy) {
            return new Placement(module, style, x, y + dy, scale, width, height, plane.move(0,dy));
        }

        public boolean contains(Point p) { return p.x >= 0 && p.x < width && p.y >= 0 && p.y < height; }
    }

    public static Size size(Layout layout, Module module) {
        var requested = layout.sizes().getOrDefault(module.element, module.defaultSize);
        return switch (module) {
            case STORAGE -> new Size(requested.width(), Math.max(52, requested.height()));
            case CRAFTING -> new Size(Math.max(80, requested.width()), Math.max(62, requested.height()));
            case EQUIPMENT -> new Size(Math.max(156, requested.width()), Math.max(82, requested.height()));
            case AVATAR, HOTBAR, EFFECTS -> requested;
        };
    }

    /** Resolve independent panels directly in screen space. Compact viewports reduce presentation scale only. */
    public static List<Placement> resolve(Layout layout, int viewWidth, int viewHeight) {
        return resolve(layout, viewWidth, viewHeight, true, 0);
    }

    public static List<Placement> resolve(Layout layout, int viewWidth, int viewHeight, boolean spatial, float opening) {
        return resolve(layout, viewWidth, viewHeight, spatial, opening, false, false, 0, 0, 0);
    }

    static List<Placement> resolve(Layout layout, int viewWidth, int viewHeight, boolean spatial, float opening,
                                   boolean third, boolean compact, float parallaxX, float parallaxY, float pushZ) {
        // 统一视域内三维相机平面。侧边布局把原生人物准星区域留空。
        float fit = viewportScale(viewWidth, viewHeight) * (third ? .70f : compact ? .86f : 1);
        float w = viewWidth / fit, h = viewHeight / fit;
        var ordered = new ArrayList<Placement>(VALUES.length);
        var avatar = layout.get(Element.AVATAR);
        var avatarSize = size(layout, Module.AVATAR);
        float right = w * (third ? .80f : compact ? .79f : .73f);
        float avatarY = h * (third ? .12f : .045f);
        float avatarX = right - avatarSize.width() * avatar.scale() / 2;
        var avatarPlacement = place(Module.AVATAR, avatar, avatarSize, (avatarX + avatar.x()) * fit,
                (avatarY + avatar.y()) * fit, avatar.scale() * fit, viewWidth, viewHeight, spatial, opening, parallaxX, parallaxY, pushZ);
        for (var module : VALUES) {
            var style = layout.get(module.element);
            if (!style.visible() || compact && module == Module.HOTBAR) continue;
            var size = size(layout, module);
            float s = style.scale() * fit;
            float width = size.width() * style.scale();
            float height = size.height() * style.scale();
            float x;
            float y;
            switch (module) {
                case STORAGE -> { x = w * .055f; y = h * .055f; }
                case AVATAR -> { ordered.add(avatarPlacement); continue; }
                case EQUIPMENT -> {
                    if (layout.equipmentBound()) {
                        float inherited = avatarPlacement.scale();
                        x = avatarPlacement.x() / fit + (avatarSize.width() / 2f
                                - size.width() * style.scale() / 2f + style.x()) * inherited / fit;
                        y = avatarPlacement.y() / fit + (-4 + style.y()) * inherited / fit;
                        s = inherited * style.scale();
                    } else {
                        x = right - width / 2 + style.x();
                        y = avatarY - 4 + style.y();
                    }
                    ordered.add(place(module, style, size, x * fit, y * fit, s, viewWidth, viewHeight, spatial, opening, parallaxX, parallaxY, pushZ));
                    continue;
                }
                case CRAFTING -> { x = right - width / 2; y = h * .51f; }
                case HOTBAR -> { x = third ? w * .06f : (w - width) / 2; y = h - height * .62f - 22; }
                case EFFECTS -> { x = w * .055f; y = h * .79f; }
                default -> throw new IllegalStateException();
            }
            ordered.add(place(module, style, size, (x + style.x()) * fit, (y + style.y()) * fit, s, viewWidth, viewHeight, spatial, opening, parallaxX, parallaxY, pushZ));
        }
        ordered.sort(Comparator.comparingInt((Placement p) -> layout.layer(p.module.element))
                .thenComparing(Comparator.comparingDouble((Placement p) -> p.style.depth()).reversed()));
        return List.copyOf(ordered);
    }

    public static float viewportScale(int width, int height) {
        return Math.max(.1f, Math.min(1, Math.min(width / 400f, height / 220f)));
    }

    private static Placement place(Module module, Transform style, Size size, float x, float y, float scale, int w, int h,
                                   boolean spatial, float opening, float parallaxX, float parallaxY, float pushZ) {
        float slide = style.animated() ? opening : 0;
        float sign = x + size.width() * scale * .5f < w * .5f ? -1 : 1;
        // 以面板左上角作为局部原点。场景层级与各格子在平面上的深度分别处理。
        float yaw = spatial ? Math.clamp(style.yaw() + sign * (6 + slide * 24), -66, 66) : 0;
        float pitch = spatial ? Math.clamp(style.pitch() + 4 + slide * 9, -62, 62) : 0;
        if (module == Module.AVATAR) {
            // 人物模型自己处理视角；这里的空间平面只控制其容器。
            yaw = spatial ? sign * (5 + slide * 10) : 0;
            pitch = spatial ? 3 + slide * 5 : 0;
        }
        float roll = spatial ? Math.clamp(style.roll(), -20, 20) : 0;
        float depth = spatial ? (style.depth() + moduleDepth(module)) * .55f + slide * 78 + pushZ : 0;
        scale = Math.min(scale, Math.min(Math.max(1, w - 12) / (size.width() * 1.15f),
                Math.max(1, h - 14) / (size.height() * 1.15f)));
        float focal = 330;
        var plane = SpatialPlane.create(0, 0, depth, scale * (1 - slide * .13f), pitch, yaw, roll, focal,
                Math.max(size.width(), size.height()) * 1.5f / Math.max(.5f, style.perspective()));
        float parallax = Math.clamp(1 - depth / 280, .45f, 1.4f);
        // 渲染和槽位命中共用修正后的透视平面。边缘余量同时容纳发光和背板。
        var fitted = plane.move(x + sign * slide * 11 + parallaxX * parallax, y + slide * 7 + parallaxY * parallax)
                .fitBounds(-3, -3, size.width() + 3, size.height() + 3,
                        14 * style.thickness() + 4, w, h - 3, 4, new org.joml.Vector2f());
        float fitRatio = (float)(Math.hypot(fitted.a(), fitted.c()) / Math.max(.0001, Math.hypot(plane.a(), plane.c())));
        return new Placement(module, style, fitted.x(), fitted.y(), scale * fitRatio,
                size.width(), size.height(), fitted);
    }

    private static int moduleDepth(Module module) {
        return switch (module) {
            case STORAGE, HOTBAR -> 0;
            case AVATAR -> 10;
            case EQUIPMENT -> -4;
            case CRAFTING -> 15;
            case EFFECTS -> 27;
        };
    }

    public static Module slotModule(int index, int firstGlassesSlot) {
        if (index < 5) return Module.CRAFTING;
        if (index < 9 || index == 45 || index >= firstGlassesSlot) return Module.EQUIPMENT;
        if (index >= 36 && index < 45) return Module.HOTBAR;
        return Module.STORAGE;
    }

    public static Element gearElement(int id) {
        return switch (id) {
            case 5 -> Element.GEAR_HEAD;
            case 6 -> Element.GEAR_CHEST;
            case 7 -> Element.GEAR_LEGS;
            case 8 -> Element.GEAR_FEET;
            case 45 -> Element.GEAR_HAND;
            default -> null;
        };
    }
}
