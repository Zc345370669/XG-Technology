package dev.arglasses.ui;

import dev.arglasses.ui.LayoutSettings.Element;
import dev.arglasses.ui.LayoutSettings.Transform;
import dev.arglasses.projection.HologramRenderer;
import dev.arglasses.projection.HologramPalette;
import dev.arglasses.projection.HologramRenderer.Panel;
import dev.arglasses.projection.ProjectionSettings.Feature;
import dev.arglasses.upgrade.UpgradeModule;
import dev.arglasses.upgrade.Upgrades;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;

public final class PlayerHologram {
    private static final int BAR_WIDTH = 88;
    private static final int BAR_HEIGHT = 14;
    private static final java.util.EnumMap<Feature, Fill> FILLS = new java.util.EnumMap<>(Feature.class);
    private static net.minecraft.world.entity.player.Player owner;

    private record Fill(float value, long time) {}
    private record Reading(float value, float maximum, float extra, int level, int tint) {}

    private PlayerHologram() {}

    static Element layerElement(ResourceLocation layer) {
        if (layer.equals(VanillaGuiLayers.PLAYER_HEALTH)) return Element.HEALTH;
        if (layer.equals(VanillaGuiLayers.ARMOR_LEVEL)) return Element.ARMOR;
        if (layer.equals(VanillaGuiLayers.FOOD_LEVEL)) return Element.FOOD;
        if (layer.equals(VanillaGuiLayers.AIR_LEVEL)) return Element.AIR;
        if (layer.equals(VanillaGuiLayers.EXPERIENCE_BAR) || layer.equals(VanillaGuiLayers.EXPERIENCE_LEVEL)) return Element.XP;
        return layer.equals(VanillaGuiLayers.EFFECTS) ? Element.EFFECTS : null;
    }

    static boolean canReplace(GuiGraphics graphics, Minecraft client, Element element, boolean cancelled) {
        if (element == null || !ClientEvents.componentVisible(element)) return false;
        var feature = Feature.valueOf(element.name());
        if (cancelled && !ClientEvents.preferAr(feature)) return false;
        return ClientEvents.owns(feature) && (element == Element.EFFECTS
                || client.gameMode != null && client.gameMode.canHurtPlayer() && graphics.guiWidth() >= 98);
    }

    static void drawLayer(GuiGraphics g, Minecraft mc, Element element) {
        var player = mc.player;
        int x = g.guiWidth() / 2, y = g.guiHeight();
        if (element == Element.EFFECTS) {
            EffectPanel.hud(g,mc,ClientEvents.layout().get(Element.EFFECTS));
            return;
        }
        var feature = Feature.valueOf(element.name());
        if (feature == Feature.FOOD && player.getVehicle() instanceof net.minecraft.world.entity.LivingEntity) return;
        if (feature == Feature.AIR && !player.isEyeInFluid(net.minecraft.tags.FluidTags.WATER)
                && player.getAirSupply() >= player.getMaxAirSupply()) return;
        int left = feature == Feature.HEALTH || feature == Feature.ARMOR ? x - BAR_WIDTH - 4 : x + 4;
        int top = switch (feature) {
            case ARMOR, AIR -> y - 57;
            case XP -> y - 72;
            default -> y - 42;
        };
        if (feature != Feature.AIR && !ClientEvents.layout().legacyVitals().contains(element)) {
            left = 6;
            top = position(g.guiHeight(), ClientEvents.projection().vitalsGap, feature);
        }
        var style = fitAt(ClientEvents.layout().get(element), g, left, top, BAR_WIDTH, BAR_HEIGHT);
        var panel = new Panel(left, top, 0, 0, 0, 0, 1);
        var reading = reading(player, feature);
        float progress = progress(player, feature, reading, style.animated());
        HologramRenderer.screen(g, panel, () ->
                paint(g, mc, style, feature, reading, progress));
    }

    /** 经验条贴近底部边界，由槽位序号得到其余条的位置，不随状态图标数量移动。 */
    static int stackTop(int height, int gap) { return height - 7 - 4 * BAR_HEIGHT - 3 * gap; }

    static dev.arglasses.display.HudSpace.Rectangle measure(GuiGraphics g, Feature feature) {
        return new dev.arglasses.display.HudSpace.Rectangle(6 + BAR_WIDTH*.5f,
                position(g.guiHeight(), ClientEvents.projection().vitalsGap, feature) + BAR_HEIGHT*.5f,
                BAR_WIDTH*.5f,BAR_HEIGHT*.5f);
    }

    private static int position(int height, int gap, Feature feature) {
        int index = switch (feature) {
            case HEALTH -> 0;
            case ARMOR -> 1;
            case FOOD -> 2;
            case XP -> 3;
            default -> throw new IllegalArgumentException(feature.name());
        };
        return stackTop(height,gap) + index * (BAR_HEIGHT + gap);
    }

    private static Reading reading(net.minecraft.world.entity.player.Player p, Feature feature) {
        return switch (feature) {
            case HEALTH -> new Reading(p.getHealth(), p.getMaxHealth(), p.getAbsorptionAmount(), -1, 0xff7587);
            case ARMOR -> new Reading(p.getArmorValue(), 20, 0, -1, 0x83d5ff);
            case FOOD -> new Reading(p.getFoodData().getFoodLevel(), 20, 0, -1, 0xffc482);
            case AIR -> new Reading(Math.max(0, p.getAirSupply()), p.getMaxAirSupply(), 0, -1, 0x75ecff);
            case XP -> {
                int needed = p.getXpNeededForNextLevel();
                yield new Reading(Math.round(p.experienceProgress * needed), needed, 0, p.experienceLevel, 0xb5fb82);
            }
            default -> throw new IllegalArgumentException("Not a status bar: " + feature);
        };
    }

    private static float progress(net.minecraft.world.entity.player.Player player, Feature feature, Reading current, boolean animated) {
        if (owner != player) {
            owner = player;
            FILLS.clear();
        }
        long time = net.minecraft.Util.getMillis();
        float target = Math.clamp(current.value / Math.max(1, current.maximum), 0, 1);
        Fill previous = FILLS.get(feature);
        float value = previous == null || !animated ? target
                : previous.value + Math.clamp((time - previous.time) / 105f, 0, 1) * (target - previous.value);
        FILLS.put(feature, new Fill(value, time));
        return value;
    }

    static void sample(GuiGraphics g, Minecraft mc, Transform style, Feature feature) {
        if (mc.player == null) return;
        var live = reading(mc.player, feature);
        paint(g, mc, style.move(-BAR_WIDTH / 2f, -BAR_HEIGHT / 2f), feature, live,
                Math.clamp(live.value / Math.max(1, live.maximum), 0, 1));
    }

    private static void paint(GuiGraphics g, Minecraft mc, Transform style, Feature feature, Reading reading, float progress) {
        HologramRenderer.screen(g, style.panel(), () -> {
            int tint = reading.tint;
            HologramRenderer.surface(g, 0, 0, BAR_WIDTH, BAR_HEIGHT, style.tinted(tint), .88f * style.opacity(),
                    .6f * style.background(), .75f * style.glow(), style.animated() ? .7f * style.scan() : 0, feature.ordinal());
            int length = Math.round((BAR_WIDTH - 4) * progress);
            HologramRenderer.cavity(g,2,9.4f,BAR_WIDTH-4,4,1.1f,3.7f,.8f,
                    style.argb(.77f,0x0a2634),style.argb(.47f,0x286780),style.argb(.4f,tint),0,0);
            HologramRenderer.energy(g, 2, 10, length, 3, style.argb(1, tint));
            if (reading.extra > 0) {
                int shield = Math.max(1, Math.round((BAR_WIDTH - 4) * Math.clamp(reading.extra / Math.max(1, reading.maximum), 0, 1)));
                g.fill(BAR_WIDTH - 2 - shield, 9, BAR_WIDTH - 2, 10, style.argb(1, HologramPalette.WARNING));
            }
            var label = Component.translatable("hud.arglasses." + feature.name().toLowerCase(java.util.Locale.ROOT));
            drawIcon(g, feature, style.argb(1, tint));
            int labelWidth = reading.level >= 0 ? 23 : 38;
            fitLabel(g, mc, label.getString(), 11, labelWidth, -1, style.argb(1, HologramPalette.ICE));
            if (reading.level >= 0)
                fitLabel(g, mc, Integer.toString(reading.level), 36, 13, 0, style.argb(1, tint));
            String text = Math.round(reading.value) + "/" + Math.round(reading.maximum);
            fitLabel(g, mc, text, 51, BAR_WIDTH - 54, 1, style.argb(1, tint));
        });
    }

    /** 三个固定文字区域，各自缩放以容纳本地语言和长数值。 */
    private static void fitLabel(GuiGraphics g, Minecraft mc, String text, int x, int width, int alignment, int color) {
        int glyphs = mc.font.width(text);
        float scale = Math.min(1, width / (float)Math.max(1,glyphs));
        float space = width - glyphs * scale;
        float offset = alignment < 0 ? 0 : alignment == 0 ? space*.5f : space;
        g.pose().pushPose();
        try {
            g.pose().translate(x + offset, 1 + (1-scale)*4, 0);
            g.pose().scale(scale,scale,1);
            g.drawString(mc.font,text,0,0,color,false);
        } finally { g.pose().popPose(); }
    }

    private static void drawIcon(GuiGraphics g, Feature feature, int color) {
        switch (feature) {
            case HEALTH -> {
                g.fill(3,2,5,4,color);
                g.fill(6,2,8,4,color);
                g.fill(3,3,8,5,color);
                g.fill(4,5,7,6,color);
                g.fill(5,6,6,7,color);
            }
            case ARMOR -> {
                g.fill(3,2,8,5,color);
                g.fill(4,5,7,6,color);
                g.fill(5,6,6,7,color);
            }
            case FOOD -> {
                g.fill(5,2,8,5,color);
                g.fill(4,4,7,6,color);
                g.fill(3,6,5,7,color);
            }
            default -> {
                g.fill(5,2,6,7,color);
                g.fill(3,4,8,5,color);
            }
        }
    }

    static void navigation(GuiGraphics g, Minecraft mc, int y) {
        if (!ClientEvents.owns(Feature.NAVIGATION)) return;
        var player = mc.player;
        int level = Upgrades.level(player, UpgradeModule.NAVIGATION);
        Transform style = ClientEvents.layout().get(Element.NAVIGATION);
        if (level == 0 || !style.visible()) return;
        String direction = player.getDirection().name().substring(0, 1);
        var pos = player.blockPosition();
        String details = level == 1 ? direction : direction + "   " + pos.getX() + "  " + pos.getY() + "  " + pos.getZ();
        if (level >= 3) details += "   " + mc.level.dimension().location().getPath();
        var waypoint = ClientEvents.display().waypoint();
        if (waypoint != null) {
            double dx = waypoint.getX() + .5 - player.getX(), dz = waypoint.getZ() + .5 - player.getZ();
            double angle = Math.toDegrees(Math.atan2(-dx, dz));
            double yaw = net.minecraft.util.Mth.wrapDegrees(angle - player.getYRot());
            String marker = Math.abs(yaw) < 10 ? "↑" : yaw > 0 ? "→" : "←";
            details = marker + " " + Math.round(Math.hypot(dx, dz)) + "m   " + details;
        }
        int width = mc.font.width(details) + 14, x = (g.guiWidth() - width) / 2;
        String label = details;
        Transform fitted = fitAt(style, g, x, y, width, 14);
        HologramRenderer.screen(g, new Panel(x, y, 0, 0, 0, 0, 1), () ->
                HologramRenderer.screen(g, fitted.panel(), () -> {
                    HologramRenderer.surface(g, 0, 0, width, 14, fitted.tinted(0x62c9eb), .95f * fitted.opacity(),
                            fitted.background(), fitted.glow(), fitted.scan(), 19);
                    g.drawCenteredString(mc.font, label, width / 2, 3, fitted.argb(1, 0xc7f7ff));
                }));
    }

    private static Transform fitAt(Transform style, GuiGraphics g, int x, int y, int width, int height) {
        float right = Math.max(-x, g.guiWidth() - x - width * style.scale());
        float bottom = Math.max(-y, g.guiHeight() - y - height * style.scale());
        float dx = Math.clamp(style.x(), -x, right);
        float dy = Math.clamp(style.y(), -y, bottom);
        return style.move(dx - style.x(), dy - style.y());
    }
}
