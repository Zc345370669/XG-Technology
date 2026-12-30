package dev.arglasses.combat;

import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import dev.arglasses.projection.HologramRenderer;
import dev.arglasses.ui.ClientEvents;
import dev.arglasses.equipment.Equipment;
import dev.arglasses.projection.ProjectionSettings.Feature;
import dev.arglasses.upgrade.UpgradeModule;
import dev.arglasses.upgrade.Upgrades;
import dev.arglasses.ui.LayoutSettings.Transform;
import dev.arglasses.ui.LayoutSettings.Element;
import dev.arglasses.projection.HologramRenderer.Panel;
import dev.arglasses.scan.Targets;
import java.util.UUID;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import com.mojang.blaze3d.vertex.VertexConsumer;
import org.joml.Matrix4f;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

public final class CombatDisplay {
    private static final int MAX_NUMBERS = 48;
    private static final int LIFETIME = 1050;
    private static final List<Marker> markers = new ArrayList<>(MAX_NUMBERS);
    private static final MultiBufferSource.BufferSource buffer = MultiBufferSource.immediate(new ByteBufferBuilder(4096));
    private static final java.util.function.Predicate<Marker> EXPIRED = marker -> CombatDisplay.frameTime - marker.last >= LIFETIME;
    private static long frameTime;
    private static final MultiBufferSource.BufferSource barBuffer = MultiBufferSource.immediate(new ByteBufferBuilder(2048));
    private static Vec3 incoming = Vec3.ZERO;
    private static long sourceTime;
    private static long killTime;

    private CombatDisplay() {}

    private record Marker(int entity, UUID uuid, int kind, float amount, Vec3 position, long first, long last, String label) {}

    public static void receive(CombatSignal signal) {
        if (!ClientEvents.visible() || !Float.isFinite(signal.amount())) return;
        int flags=signal.kind();
        if(signal.target()!=null){
            var world=Minecraft.getInstance().level;
            if(world==null||!world.dimension().location().equals(signal.world())
                    ||!(world.getEntity(signal.entityId()) instanceof LivingEntity target)
                    ||!target.getUUID().equals(signal.target())||!ImpactLedger.accept(signal))return;
            if(flags==CombatSignal.TOTAL){
                if(ClientEvents.owns(Feature.DAMAGE))ImpactLedger.snapshot(signal,Util.getMillis());
                return;
            }
        }
        if((flags&CombatSignal.OTHER)!=0&&dev.arglasses.arsenal.ArsenalConfig.HIT_MINE.get())return;
        signal=new CombatSignal(signal.entityId(),flags&7,signal.amount(),signal.anchor());
        long now = Util.getMillis();
        if (signal.kind() == CombatSignal.INCOMING || signal.kind() == CombatSignal.DAMAGE
                || signal.kind() == CombatSignal.KILL || signal.kind() == CombatSignal.CRITICAL) ClientEvents.combatMoment(now);
        Feature feature = feature(signal.kind());
        if (feature == null || !ClientEvents.owns(feature)) return;
        if (signal.kind() == CombatSignal.INCOMING) {
            incoming = signal.anchor();
            sourceTime = now;
            return;
        }
        if (signal.kind() == CombatSignal.KILL) {
            killTime = now;
            return;
        }
        var observation = Targets.damage(Minecraft.getInstance(), signal.entityId());
        UUID observed = observation == null ? null : observation.id;
        if(signal.kind()==CombatSignal.DAMAGE||signal.kind()==CombatSignal.CRITICAL){
            ImpactLedger.hit(signal,flags,now);
            return;
        }
        for (int i = markers.size() - 1; i >= 0; i--) {
            Marker previous = markers.get(i);
            if (previous.entity == signal.entityId() && java.util.Objects.equals(previous.uuid, observed) && previous.kind == signal.kind() && signal.kind() != CombatSignal.KILL
                    && now - previous.last <= 340 && now - previous.first < 800) {
                float amount = previous.amount + signal.amount();
                markers.set(i, new Marker(previous.entity, previous.uuid, previous.kind, amount, signal.anchor(), previous.first,
                        now, label(previous.kind, amount)));
                return;
            }
        }
        int limit = ClientEvents.projection().markerBudget();
        while (markers.size() >= limit) markers.removeFirst();
        markers.add(new Marker(signal.entityId(), observed, signal.kind(), signal.amount(), signal.anchor(), now, now,
                label(signal.kind(), signal.amount())));
    }

    public static void clear() {
        markers.clear();ImpactLedger.clear();
        sourceTime = 0;
        killTime = 0;
    }

    public static void tick(Minecraft mc) {
        frameTime = Util.getMillis();ImpactLedger.tick(frameTime);
        markers.removeIf(EXPIRED);
    }

    public static void drawWorld(RenderLevelStageEvent event, Transform style, Transform bars) {
        Minecraft mc = Minecraft.getInstance();
        long now = Util.getMillis();
        if (bars != null) {
            for (var target : Targets.bars()) {
                if (ClientEvents.scannerShows(target.entity.getId()) || !Targets.valid(mc, target.entity)
                        || !event.getFrustum().isVisible(target.entity.getBoundingBox().inflate(.75))) continue;
                bar(event, target, .8f, bars);
            }
            barBuffer.endBatch();
        }
        if(style.visible())ImpactLedger.render(event,style,now);
        if (style.visible()) for (Marker marker : markers) {
            if (!ClientEvents.owns(feature(marker.kind))) continue;
            Vec3 base = marker.position;
            var tracked = marker.uuid == null ? null : Targets.observedEntity(mc, marker.entity, marker.uuid);
            if (tracked instanceof LivingEntity living && living.isAlive()) {
                if (living.isInvisibleTo(mc.player)) continue;
                if (living == mc.player) continue;
                base = living.getPosition(event.getPartialTick().getGameTimeDeltaPartialTick(false))
                        .add(0, living.getBbHeight() + 0.38, 0);
            }
            if (base.distanceToSqr(event.getCamera().getPosition()) > 576) continue;
            float fade = 1 - (now - marker.last) / (float) LIFETIME;
            int alpha = Math.clamp(Math.round(fade * 255 * style.opacity()), 5, 255);
            Vec3 at = base.add(style.x() * 0.01, 0.2 + (now - marker.first) * 0.00083 - style.y() * 0.01, 0);
            String value = marker.label;
            int color = style.color() == 0xffffff ? signalColor(marker.kind) : style.color();
            text(event, at, value, alpha << 24 | color,
                    Math.round(alpha * 0.35f * style.background()) << 24 | 0x041221, (marker.kind == CombatSignal.CRITICAL ? .030f : .024f) * style.scale(), style);
        }
        buffer.endBatch();
    }

    private static void bar(RenderLevelStageEvent event, Targets.Observation target, float factor, Transform style) {
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        var mob = target.entity;
        Vec3 at = mob.getPosition(partial).add(style.x() * .01, mob.getBbHeight() + .4 - style.y() * .01, 0);
        float fraction = Math.clamp(target.health() / Math.max(1, target.maxHealth()), 0, 1);
        int color = fraction < .3f ? 0xff8a78 : 0x8ef6e1;
        var pose = event.getPoseStack();
        HologramRenderer.world(pose, event.getCamera(), at, .022f * factor * style.scale(), style.panel(), () -> {
            VertexConsumer vertices = barBuffer.getBuffer(RenderType.debugQuads());
            Matrix4f matrix = pose.last().pose();
            if (HologramRenderer.configured(dev.arglasses.projection.ProjectionSettings.Effect.DEPTH)) {
                worldRect(vertices, matrix, -18, -2, 20, 4, -.8f, style.argb(.3f, color));
            }
            worldRect(vertices, matrix, -19, -3, 19, 3, 0, style.argb(style.background() * .78f, 0x06222e));
            worldRect(vertices, matrix, -18, -2, -18 + 36 * fraction, 2, .03f, style.argb(.94f, color));
            if (HologramRenderer.configured(dev.arglasses.projection.ProjectionSettings.Effect.GLOW)) {
                worldRect(vertices, matrix, -19, -3, 19, -2, .04f, style.argb(style.glow() * .75f, color));
            }
        });
    }

    private static void worldRect(VertexConsumer vertices, Matrix4f matrix, float x, float y, float right, float bottom,
                                  float z, int color) {
        if (right <= x || color >>> 24 == 0) return;
        vertices.addVertex(matrix, right, y, z).setColor(color);
        vertices.addVertex(matrix, x, y, z).setColor(color);
        vertices.addVertex(matrix, x, bottom, z).setColor(color);
        vertices.addVertex(matrix, right, bottom, z).setColor(color);
    }

    private static void text(RenderLevelStageEvent event, Vec3 at, String value, int color, int background, float scale, Transform style) {
        var options = Minecraft.getInstance();
        HologramRenderer.world(event.getPoseStack(), event.getCamera(), at, scale, style == null ? null : style.panel(), () ->
                options.font.drawInBatch(value, -options.font.width(value) / 2f, 0, color, false,
                        event.getPoseStack().last().pose(), buffer, Font.DisplayMode.NORMAL, background, LightTexture.FULL_BRIGHT));
    }

    private static Feature feature(int kind) {
        return switch (kind) {
            case CombatSignal.DAMAGE -> Feature.DAMAGE;
            case CombatSignal.HEAL -> Feature.HEALING;
            case CombatSignal.CRITICAL -> Feature.CRITICAL;
            case CombatSignal.KILL -> Feature.KILL;
            case CombatSignal.INCOMING -> Feature.TACTICAL;
            default -> null;
        };
    }

    private static String label(int kind, float amount) {
        String value = amount == (int) amount ? Integer.toString((int) amount)
                : String.format(Locale.ROOT, "%.1f", amount);
        return (kind == CombatSignal.HEAL ? "+" : kind == CombatSignal.CRITICAL ? "✦ −" : "−") + value;
    }

    private static int signalColor(int kind) {
        return switch (kind) {
            case CombatSignal.HEAL -> 0x90ffa7;
            case CombatSignal.CRITICAL, CombatSignal.KILL -> 0xffd78d;
            default -> 0xff9888;
        };
    }

    public static boolean active(Element element, long now) {
        return switch (element) {
            case TACTICAL -> sourceTime > 0 && now - sourceTime < 1850;
            case KILL -> killTime > 0 && now - killTime < 1300;
            case DAMAGE -> !markers.isEmpty()||!ImpactLedger.entries.isEmpty();
            default -> false;
        };
    }

    public static void drawHud(GuiGraphics g, Minecraft mc, Transform tacticalStyle, Transform killStyle, Transform numbers) {
        if (mc.screen != null) return;
        long now = Util.getMillis();
        int x = g.guiWidth() / 2, y = g.guiHeight() / 2;
        int tactical = ClientEvents.owns(Feature.TACTICAL)
                ? Upgrades.levels(Equipment.worn(mc.player)).level(UpgradeModule.TACTICAL_ANALYSIS) : 0;
        if (tacticalStyle != null && tacticalStyle.visible() && ClientEvents.owns(Feature.TACTICAL) && sourceTime != 0 && now - sourceTime < 1100 + tactical * 250L) {
            Vec3 forward = mc.player.getLookAngle();
            double angle = Math.atan2(incoming.z * forward.x - incoming.x * forward.z,
                    incoming.x * forward.x + incoming.z * forward.z);
            HologramRenderer.screen(g, new Panel(x, y, 0, 0, 0, 0, 1), () ->
                    HologramRenderer.screen(g, tacticalStyle.fit(x, y, 54, 54).panel(), () -> {
                        g.pose().mulPose(com.mojang.math.Axis.ZP.rotation((float) angle));
                        g.fill(-3, -44, 4, -41, tacticalStyle.argb(.85f, 0xff765f));
                        g.fill(-1, -47, 2, -44, tacticalStyle.argb(.98f, 0xffbe89));
                        if (tactical >= 2) {
                            g.fill(-6, -43, -4, -40, tacticalStyle.argb(.85f, 0xff765f));
                            g.fill(4, -43, 6, -40, tacticalStyle.argb(.85f, 0xff765f));
                        }
                        if (tactical >= 3) {
                            int ticks = Math.clamp(Math.round((1100 + tactical * 250 - (now - sourceTime)) / 160f), 0, 11);
                            g.fill(-5, -38, -5 + ticks, -37, tacticalStyle.argb(.85f, 0xffbc79));
                        }
                    }));
        }
        for (Marker marker : markers) {
            if (numbers == null || !numbers.visible() || marker.entity != mc.player.getId() || marker.kind != CombatSignal.HEAL || !ClientEvents.owns(Feature.HEALING)) continue;
            float age = Math.clamp((now - marker.last) / (float) LIFETIME, 0, 1);
            int alpha = Math.round(255 * numbers.opacity() * HologramRenderer.moduleAlpha() * (1 - age));
            if (alpha >= 5) g.drawCenteredString(mc.font, marker.label, x + 27,
                    y - 18 - Math.round(age * 19), alpha << 24 | signalColor(marker.kind));
        }
        if (killStyle != null && killStyle.visible() && ClientEvents.owns(Feature.KILL) && killTime != 0 && now - killTime < 1300) {
            var label = Component.translatable("combat.arglasses.kill");
            int width = mc.font.width(label) + 12;
            HologramRenderer.screen(g, new Panel(x, y + 35, 0, 0, 0, 0, 1), () ->
                    HologramRenderer.screen(g, killStyle.fit(x, Math.max(15, y - 35), width / 2f, 15).panel(), () -> {
                        HologramRenderer.surface(g, -width / 2, -4, width, 15, killStyle.tinted(0xffd78d),
                                .83f * killStyle.opacity(), killStyle.background(), killStyle.glow(), killStyle.scan(), 71);
                        g.drawCenteredString(mc.font, label, 0, 0, killStyle.argb(1, 0xffd78d));
                    }));
        }
    }
}
