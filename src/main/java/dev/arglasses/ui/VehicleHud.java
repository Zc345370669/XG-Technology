package dev.arglasses.ui;

import dev.arglasses.projection.HologramPalette;
import dev.arglasses.projection.HologramRenderer;
import dev.arglasses.projection.SpatialPlane;
import dev.arglasses.vehicle.SuperbVehicleAdapter;
import dev.arglasses.vehicle.TakeoverSettings;
import dev.arglasses.vehicle.TakeoverSettings.Section;
import dev.arglasses.vehicle.TakeoverSettings.Toggle;
import dev.arglasses.vehicle.VehicleAdapters;
import dev.arglasses.vehicle.VehicleReading;
import dev.arglasses.vehicle.VehicleReading.Feed;
import java.util.List;
import java.util.Locale;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;

/** 主帧先提交可替代的数字，然后仅在同一宿主方法、同一车辆与同一图形上下文内确认替换。 */
public final class VehicleHud {
    static final ResourceLocation SLOTS=ResourceLocation.fromNamespaceAndPath("superbwarfare","vehicle_hud");
    static final ResourceLocation NATIVE_AIM_AMMO=ResourceLocation.fromNamespaceAndPath("superbwarfare","vehicle_main_weapon_hud");
    static final ResourceLocation DIRECT_FEED_LAV=ResourceLocation.fromNamespaceAndPath("superbwarfare","lav_150");
    static final ResourceLocation HAND_HEAT=ResourceLocation.fromNamespaceAndPath("superbwarfare","heat_bar");
    static final ResourceLocation HAND=ResourceLocation.fromNamespaceAndPath("superbwarfare","ammo_bar");
    private static Entity mount;
    private static VehicleReading current, riding;
    private static VehicleReading.Kind retracted;
    private static SuperbVehicleAdapter.Hand handheld;
    private static final dev.arglasses.display.AmmoMotion HAND_ROUNDS = new dev.arglasses.display.AmmoMotion();
    private static final dev.arglasses.display.WeaponHudMotion HAND_PANEL = new dev.arglasses.display.WeaponHudMotion();
    private static ItemStack held=ItemStack.EMPTY;
    private static int slot;
    private static long opened,closed;

    private static boolean panelDrawn;
    private static GuiGraphics directGraphics;
    private static int directCount = -1;
    private static GuiGraphics energyGraphics, hullGraphics, speedGraphics, mountedPanelGraphics;
    private static final java.util.Set<net.minecraft.world.entity.EntityType<?>> aimHooks =
            java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    private static boolean stripHookSeen;
    private static final boolean PROFILE=Boolean.getBoolean("arglasses.vehicleProfile");
    private static long cpuNanos;
    private static int frameCount;

    private VehicleHud() {}

    static void tick(Minecraft mc,boolean active) {
        Entity entity = active && mc.player != null ? mc.player.getVehicle() : null;
        if (entity != null && (!entity.isAlive() || entity.isRemoved())) entity = null;
        var config=ClientEvents.projection().takeover;
        long now=Util.getMillis();
        if(entity!=mount){
            retracted=active && entity==null && current!=null?current.kind():null;
            closed=now;
            opened=now;
            mount=entity;
        }
        riding=entity==null?null:VehicleAdapters.read(mc.player,entity);
        dev.arglasses.hologram.ProjectionFeedback.vehicleBank(entity, riding == null ? null : riding.roll());
        boolean selectedHost = riding != null && config.active(riding.kind())
                && (config.enabled(Toggle.SBW) || !superbVehicle(entity));
        // 关闭适配时同时归还宿主读数及弹道绘制。
        MountedAim.tick(mc,entity,selectedHost ? riding : null);
        dev.arglasses.hologram.VehicleWeaponImpulseTracker.tick(mc, entity, riding);
        if(entity!=null){
            var data=riding;
            if(selectedHost){
                if(current==null || current.kind()!=data.kind() || current.seat()!=data.seat())opened=now;
                current=data;
            }else current=null;
        } else current=null;
        if(!active)retracted=null;
        if(active && config.enabled(Toggle.SBW) && config.enabled(Toggle.NUMBERS)){
            sampleHand(mc, now);
        } else { handheld=null;held=ItemStack.EMPTY; HAND_ROUNDS.reset(); }
    }

    /** 手持弹量独立采样。发射间隔和真实弹量同时变化才提交短时反馈。 */
    private static void sampleHand(Minecraft mc, long now) {
        var previous = handheld;
        var next = mc.player.getMainHandItem();
        int selected = mc.player.getInventory().selected;
        boolean changed = previous == null || next.getItem() != held.getItem() || selected != slot;
        held = next;
        slot = selected;
        handheld = SuperbVehicleAdapter.handheld(mc.player, held);
        if (handheld == null || changed) {
            HAND_ROUNDS.reset();
            HAND_PANEL.equip(now);
        }
        if (handheld == null) return;
        var weapon = handheld.data();
        boolean fired = !changed && weapon.cooldown() > 0 && weapon.rounds() < previous.data().rounds()
                && !previous.data().reloading() && !weapon.reloading();
        HAND_ROUNDS.observe(weapon.rounds(), weapon.capacity(), weapon.reloading(), fired, now);
        if (fired) {
            HAND_PANEL.fire(now);
            var look = mc.player.getLookAngle();
            dev.arglasses.hologram.ProjectionFeedback.externalImpulse(look.scale(-.065 * Math.min(4,
                    previous.data().rounds() - weapon.rounds())).add(0, .035, 0));
        }
        if (changed ? weapon.reloading() : previous.data().reloading() != weapon.reloading()) {
            if (weapon.reloading()) HAND_PANEL.beginReload(now);
            else HAND_PANEL.endReload(now);
        }
    }

    static void frame() {
        panelDrawn = false;
        directGraphics = null;
        directCount = -1;
        energyGraphics = hullGraphics = speedGraphics = mountedPanelGraphics = null;
    }

    /** 勿从接管开关推断座位状态。当前乘坐对象无效时立即归还个人 HUD。 */
    static boolean personalHidden(Minecraft mc) {
        return panelDrawn && replacesLegacy(mc);
    }

    /** Mixin 入口只确认已成功绘制的同一帧座位武器；未装配适配时永远执行原方法。 */
    public static boolean consumeSlotStrip(GuiGraphics graphics,Object target) {
        stripHookSeen=true;
        if (mount!=target || !enabled(Minecraft.getInstance()) || !sameMount(Minecraft.getInstance())) return false;
        return ClientEvents.TAKEOVER.consume(WeaponVehicleHudTakeoverManager.Element.MOUNTED_WEAPON_STATUS,
                WeaponVehicleHudTakeoverManager.Source.SUPERB_WEAPON_STRIP, graphics, target);
    }

    public static boolean consumeAimAmmo(GuiGraphics g,Object object) {
        if (object instanceof Entity e && e==mount) aimHooks.add(e.getType());
        if (object!=mount || !enabled(Minecraft.getInstance()) || !sameMount(Minecraft.getInstance())) return false;
        if (mountedPanelGraphics == g) return true;
        return ClientEvents.TAKEOVER.consume(WeaponVehicleHudTakeoverManager.Element.AMMO_COUNT,
                WeaponVehicleHudTakeoverManager.Source.SUPERB_AIM_AMMO, g, object);
    }

    /** LAV 的直供武器没有统一弹匣容量。保留宿主文字内容和热警告，仅替换实际文字绘制调用。 */
    public static boolean replaceDirectFeedText(GuiGraphics g, net.minecraft.client.gui.Font font,
                                                Component nativeText, int x, int y, int nativeColor) {
        Minecraft mc = Minecraft.getInstance();
        var data = current;
        if (!enabled(mc) || !sameMount(mc) || data == null || data.replacesSlots()
                || data.role() == VehicleReading.Role.PASSENGER
                || !net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(mount.getType())
                        .equals(DIRECT_FEED_LAV)) return false;
        var prefs = ClientEvents.projection();
        var style = prefs.takeover.style(data.kind());
        if (!prefs.ammoNumbers || !prefs.takeover.enabled(Toggle.NUMBERS) || !style.shows(Section.WEAPON)
                || style.alpha() < .5f) return false;
        int width = font.width(nativeText);
        if (width <= 0 || x < 5 || x + width + 4 >= g.guiWidth() || y < 4 || y + 13 >= g.guiHeight()) return false;
        int rgb = nativeColor & 0xffffff;
        boolean heatWarning = (rgb >>> 16) > (rgb >>> 8 & 255) * 1.25f;
        int ink = heatWarning ? nativeColor | 0xff000000 : HologramPalette.color(0xd7fbff, style.alpha());
        var element = WeaponVehicleHudTakeoverManager.Element.AMMO_COUNT;
        var source = WeaponVehicleHudTakeoverManager.Source.SUPERB_DIRECT_FEED;
        boolean replaced = ClientEvents.TAKEOVER.replace(element, source, g, mount, () ->
                dev.arglasses.display.WeaponPanelPolicy.commit(() -> {
                    g.fill(x - 3, y - 2, x + width + 3, y + 10, 0x88203545);
                    g.fill(x - 3, y - 2, x + width + 3, y - 1, 0x9959d6ed);
                    g.drawString(font, nativeText, x, y, ink, false);
                    return true;
                })) && ClientEvents.TAKEOVER.consume(element, source, g, mount);
        if (replaced && nativeText.getSiblings().isEmpty()
                && nativeText.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents text
                && directLavName(text.getKey()) && text.getArgs().length == 1
                && text.getArgs()[0] instanceof Integer count && count >= 0) {
            directGraphics = g;
            directCount = count;
        }
        return replaced;
    }

    private static boolean directLavName(String key) {
        return switch (key) {
            case "weapon.superbwarfare.20mm_cannon_ap", "weapon.superbwarfare.20mm_cannon_he",
                 "weapon.superbwarfare.20mm_cannon_gs", "weapon.superbwarfare.7_62mm_coax" -> true;
            default -> false;
        };
    }

    /** The native digit is for the active backpack-fed slot, after the host evaluated ammo and selection. */
    public static boolean duplicateStripDigits(GuiGraphics g, int count, boolean energy) {
        var mc = Minecraft.getInstance();
        if (count < 0 || !sameMount(mc) || !enabled(mc)) return false;
        var ledger = ClientEvents.TAKEOVER;
        var element = WeaponVehicleHudTakeoverManager.Element.STRIP_AMMO;
        if (energy) {
            var data = current;
            if (g != energyGraphics || !energy(data)
                    || !mount.getClass().getName().equals("com.liucodex.doggiesnewvehicle.armored.DnvBlizzardEntity")
                    || count != data.energy() / Math.max(1, data.maxEnergy() / 100)) return false;
            return ledger.inline(element, WeaponVehicleHudTakeoverManager.Source.DNV_ENERGY_WEAPON_DIGITS, () -> true);
        }
        if (count != directCount || g != directGraphics
                || !ledger.committed(WeaponVehicleHudTakeoverManager.Element.AMMO_COUNT,
                        WeaponVehicleHudTakeoverManager.Source.SUPERB_DIRECT_FEED, g, mount)) return false;
        return ledger.inline(element, WeaponVehicleHudTakeoverManager.Source.SUPERB_STRIP_DIGITS, () -> true);
    }

    public static boolean duplicateEnergy(GuiGraphics g) {
        var mc = Minecraft.getInstance();
        if (g != energyGraphics || !enabled(mc) || !sameMount(mc)) return false;
        return ClientEvents.TAKEOVER.inline(WeaponVehicleHudTakeoverManager.Element.VEHICLE_ENERGY,
                WeaponVehicleHudTakeoverManager.Source.SUPERB_ENERGY, () -> true);
    }

    /** 独立接管原车血条与速度文字，座位、起落架、光学遮罩和风险提示仍执行各自宿主函数。 */
    public static boolean duplicateHull(GuiGraphics g) {
        var mc = Minecraft.getInstance();
        return hullGraphics == g && sameMount(mc) && enabled(mc)
                && ClientEvents.TAKEOVER.inline(WeaponVehicleHudTakeoverManager.Element.VEHICLE_HEALTH,
                        WeaponVehicleHudTakeoverManager.Source.SUPERB_WEAPON_STRIP, () -> true);
    }

    /** 专用车载 HUD 所属的载具由宿主传入，共用仪表则可使用当前座位。 */
    public static boolean duplicateSpeed(GuiGraphics g, Object owner) {
        var mc = Minecraft.getInstance();
        return speedGraphics == g && owner == mount && sameMount(mc) && enabled(mc)
                && ClientEvents.TAKEOVER.inline(WeaponVehicleHudTakeoverManager.Element.VEHICLE_SPEED,
                        WeaponVehicleHudTakeoverManager.Source.SUPERB_WEAPON_STRIP, () -> true);
    }

    /** 为宿主烟幕提示留出左上方单独一行，只在基础全息面板已绘制时调整。 */
    public static boolean separatesCockpitWarning(GuiGraphics g, Object owner) {
        return (hullGraphics == g || speedGraphics == g) && owner == mount && sameMount(Minecraft.getInstance());
    }

    static boolean handActive() { return handheld != null; }

    static long guidanceSelection() {
        return current == null ? -1 : ((long)current.seat()<<32) | (current.selected() & 0xffffffffL);
    }

    static boolean permitsGuidance(Minecraft mc) {
        return enabled(mc) && sameMount(mc) && current != null && current.selected() >= 0
                && current.role() != VehicleReading.Role.PASSENGER
                && ClientEvents.projection().takeover.enabled(Toggle.SBW);
    }

    /** 特殊多弹种仍保留原有换弹提示和武器清单，只接管已核实的中央弹药文字。 */
    static void drawAimAmmo(GuiGraphics g,Minecraft mc) {
        if (mountedPanelGraphics != g) drawMount(g, mc, true);
        if (mountedPanelGraphics == g) return;
        var data=current;
        if(!enabled(mc) || !sameMount(mc) || data==null || !aimHooks.contains(mount.getType())
                || data.selected()<0 || data.selected()>=data.weapons().size() || !ClientEvents.projection().ammoNumbers)
            return;
        var settings=ClientEvents.projection().takeover;
        var style=settings.style(data.kind());
        if(!settings.active(data.kind()) || !settings.enabled(Toggle.NUMBERS) || !style.shows(Section.WEAPON)
                || style.alpha()<.50f || g.guiWidth()<260 || g.guiHeight()<155)return;
        var weapon=data.weapons().get(data.selected());
        if(!weapon.complete())return;
        float scale=Math.min(.92f,style.scale());
        float x=Math.clamp(g.guiWidth()-133*scale-10+style.x(),g.guiWidth()*.53f,
                Math.max(g.guiWidth()*.53f,g.guiWidth()-133*scale-5));
        float y=Math.clamp(g.guiHeight()*.43f+style.y(),12,g.guiHeight()-65*scale);
        var plane=plane(x,y,scale,3,7);
        if(!frameFits(plane,133,55,g))return;
        ClientEvents.TAKEOVER.replace(WeaponVehicleHudTakeoverManager.Element.AMMO_COUNT,
                WeaponVehicleHudTakeoverManager.Source.SUPERB_AIM_AMMO, g, mount,
                () -> dev.arglasses.display.WeaponPanelPolicy.commit(() -> {
                    HologramRenderer.projectLocal(g,plane,1,0,()->weaponCard(g,0,0,132,style,1,List.of(weapon),0));
                    return true;
                }));
    }

    static VehicleReading riding(Minecraft mc) { return sameMount(mc) ? riding : null; }

    static boolean replacesLegacy(Minecraft mc) {
        return current != null && sameMount(mc) && enabled(mc)
                && ClientEvents.projection().takeover.active(current.kind());
    }

    private static boolean superbVehicle(Entity entity) {
        return entity != null && net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE
                .getKey(entity.getType()).getNamespace().equals("superbwarfare");
    }

    private static boolean sameMount(Minecraft mc) {
        return mount!=null && !mount.isRemoved() && mount.isAlive() && mc.player!=null && mc.player.getVehicle()==mount;
    }

    private static boolean enabled(Minecraft mc) {
        return ClientEvents.mainHudFrame(mc) && ClientEvents.scanGameplay(mc) && mc.screen==null
                && !mc.options.hideGui && !dev.arglasses.compat.Compatibility.phoneActive(mc)
                && ClientEvents.allows(dev.arglasses.projection.ProjectionSettings.Feature.FLIGHT_INSTRUMENTS)
                && ClientEvents.componentVisible(LayoutSettings.Element.FLIGHT_INSTRUMENTS);
    }

    static boolean drawHand(GuiGraphics g, Minecraft mc) {
        if (!ClientEvents.mainHudFrame(mc) || !ClientEvents.visible() || mc.player == null
                || !ClientEvents.allows(dev.arglasses.projection.ProjectionSettings.Feature.AMMO)
                || !ClientEvents.componentVisible(LayoutSettings.Element.AMMO)
                || !ClientEvents.projection().takeover.enabled(Toggle.SBW)
                || !ClientEvents.projection().takeover.enabled(Toggle.NUMBERS) || !ClientEvents.projection().ammoNumbers) return false;
        long now = Util.getMillis();
        if (mc.player.getMainHandItem() != held || mc.player.getInventory().selected != slot) sampleHand(mc, now);
        var snapshot = handheld;
        if (snapshot == null || !snapshot.replace()) return false;
        var layout = ClientEvents.layout().get(LayoutSettings.Element.AMMO);
        var panel = ClientEvents.layout().get(LayoutSettings.Element.WEAPON_PANEL);
        var options = ClientEvents.projection().weapon;
        var data = snapshot.data();
        if (!options.fields.contains(dev.arglasses.display.WeaponPanelOptions.Field.AMMO)
                || !data.complete()) return false;
        if (data.feed() == Feed.INFINITE && WeaponEffectsHud.reading().sample().heat() != null)
            return WeaponEffectsHud.hostHeat(g, mc, false);
        return dev.arglasses.display.WeaponPanelPolicy.commit(() -> {
            if (!StackedAmmoHud.draw(g, layout, HAND_ROUNDS, now, data.rounds(), data.capacity(), 1, 1,
                    options.fields.contains(dev.arglasses.display.WeaponPanelOptions.Field.WARNING),
                    data.feed() == Feed.INFINITE ? "∞" : null,
                    options.fields.contains(dev.arglasses.display.WeaponPanelOptions.Field.RESERVE)
                            && data.reserve() != null && data.reserve() >= 0
                            ? data.reserve() == Integer.MAX_VALUE ? "∞" : Integer.toString(data.reserve()) : null)) return false;
            if (!options.expanded || !panel.visible()) return true;
            float gain = panel.animated() && ClientEvents.projection().ammoAnimation
                    ? ClientEvents.projection().motionProfile.multiplier * panel.animationStrength() : 0;
            var frame = HAND_PANEL.frame(now, options.speed, gain);
            float size = Math.min(panel.scale() * frame.scale(), 1.2f);
            float x = g.guiWidth() - 133 * size - 13 + panel.x() + frame.x();
            float y = g.guiHeight() - 55 * size - 31 + panel.y() + frame.y();
            var plane = dev.arglasses.hologram.ProjectionFeedback.pose(panel, .85f).plane(x, y, panel.depth(),
                    size, panel.pitch()+5, panel.yaw()-8+frame.yaw(), panel.roll()+frame.roll(), 500, 300, panel.perspective());
            var style = TakeoverSettings.DEFAULT.changed(3, panel.opacity()).changed(4, panel.tinted(0x59d6ed))
                    .changed(5, panel.glow()).changed(6, 12 * panel.thickness());
            if (frame.alpha() >= .08f) {
                HologramRenderer.projectLocal(g, plane, 1, 0,
                        () -> HologramRenderer.material(panel, () -> weaponCard(g,0,0,133,style,frame.alpha(),List.of(data),0)));
            }
            return true;
        });
    }

    static void drawMount(GuiGraphics g, Minecraft mc, boolean hostWeaponLayer) {
        if(!enabled(mc))return;
        var data=current;
        boolean mounted=data!=null && sameMount(mc);
        var kind=mounted?data.kind():retracted;
        if(kind==null)return;
        var settings=ClientEvents.projection().takeover;
        if(!settings.active(kind))return;
        var style=settings.style(kind);
        long elapsed=Util.getMillis()-(mounted?opened:closed);
        boolean animate=ClientEvents.projection().effect(dev.arglasses.projection.ProjectionSettings.Effect.TRANSITION)
                && ClientEvents.projection().motionProfile.multiplier>0;
        float t=animate?dev.arglasses.display.WeaponPanelPolicy.unfold(elapsed,style.speed()):1;
        float open=mounted?t:1-t;
        if(open<=.025f || style.alpha() * HologramPalette.opacity() <= .025f)return;
        boolean weapons=hostWeaponLayer && mounted && stripHookSeen && style.shows(Section.WEAPON) && data.replacesSlots()
                && settings.enabled(Toggle.NUMBERS) && ClientEvents.projection().ammoNumbers
                && style.alpha()>=.50f && open>=.10f;
        if (hostWeaponLayer && (!weapons || mountedPanelGraphics == g)) return;
        long begin=PROFILE?System.nanoTime():0;
        java.util.function.BooleanSupplier render =
                () -> dev.arglasses.display.WeaponPanelPolicy.commit(() -> place(g,mounted?data:null,kind,style,open,weapons));
        boolean drawn = weapons ? ClientEvents.TAKEOVER.replace(
                WeaponVehicleHudTakeoverManager.Element.MOUNTED_WEAPON_STATUS,
                WeaponVehicleHudTakeoverManager.Source.SUPERB_WEAPON_STRIP, g, mount, render) : render.getAsBoolean();
        if (drawn && mounted && weapons) mountedPanelGraphics = g;
        if (drawn && mounted && !hostWeaponLayer && open >= .20f) panelDrawn = true;
        if(PROFILE && drawn){
            cpuNanos+=System.nanoTime()-begin;
            if(++frameCount==120){
                com.mojang.logging.LogUtils.getLogger().info("AR 载具面板 CPU 均值 {} ms；几何={}；类型={}",
                        cpuNanos/120_000_000d,ClientEvents.projection().geometry,kind);
                cpuNanos=0;frameCount=0;
            }
        }
    }

    private static boolean place(GuiGraphics g,VehicleReading data,VehicleReading.Kind kind,
                                 TakeoverSettings.Style style,float open,boolean weapons) {
        int w=g.guiWidth(),h=g.guiHeight();
        if(w<250 || h<154)return false;
        boolean air=kind==VehicleReading.Kind.PLANE || kind==VehicleReading.Kind.HELICOPTER;
        int weaponHeight = data == null ? 50 : 20 + data.weapons().size() * 17;
        boolean showHull = style.shows(Section.HULL), showMotion = style.shows(Section.MOTION);
        int leftHeight = (showHull ? 56 : 0) + (showMotion ? air ? 50 : 39 : 0);
        float scale = Math.min(style.scale(), Math.min((w - 28) / 260f,(h - 44) / 159f));
        boolean superb = data != null && superbVehicle(mount);
        if (superb) scale = Math.min(scale * (air ? .81f : .92f), air ? w / 465f : w / 400f);
        if (weapons) scale = Math.min(scale, (h * .51f - 10) / weaponHeight);
        if (scale < .48f) return false;
        // 飞机的左侧速度带与全息状态栏并列，缩窄侧栏以免覆盖原火控标尺。
        int leftWidth = superb && air ? 88 : 112;
        float x1 = Math.clamp(9 + style.x(), 5, Math.max(5, w * .39f - leftWidth * scale));
        float x2 = Math.clamp(w - 132 * scale - 15 + style.x(), w * .46f, Math.max(w * .46f, w - 132 * scale - 12));
        // 顶部留给指南针和烟幕警报，右上留给机械鸟，右下是可配置的武器栏。
        float y1 = Math.clamp((superb ? (air ? 30 : 36) : h * .19f) + style.y(), 12, Math.max(12, h - (leftHeight + 35) * scale));
        float y2 = Math.clamp(h * (air ? .47f : .56f) + style.y(), 12, Math.max(12, h - weaponHeight * scale - 17));
        var cockpitLayout = ClientEvents.layout().get(LayoutSettings.Element.FLIGHT_INSTRUMENTS);
        var left = dev.arglasses.hologram.ProjectionFeedback.pose(cockpitLayout, .62f)
                .plane(x1,y1,0,scale,4,-8,0,500,300,1);
        var right = dev.arglasses.hologram.ProjectionFeedback.pose(cockpitLayout, .82f)
                .plane(x2,y2,0,scale,4,8,0,500,300,1);
        if (weapons) {
            if (!frameFits(right,132,weaponHeight,g)) return false;
            HologramRenderer.projectLocal(g,right,1,0,()->weaponCard(g,0,0,132,style,open,data.weapons(),data.selected()));
            return true;
        }
        if (leftHeight == 0 || !frameFits(left, leftWidth, leftHeight, g)) return false;
        HologramRenderer.projectLocal(g,left,1,0,()->{
            if(showHull) hull(g,0,0,leftWidth,style,open,data);
            if(showMotion) motion(g,0,showHull?56:0,leftWidth,style,open,data,air);
        });
        if (open >= .20f && data != null && data == current && style.alpha() * HologramPalette.opacity() >= .50f
                && superbVehicle(mount)) {
            if (showHull) {
                hullGraphics = g;
                if (energy(data)) energyGraphics = g;
            }
            if (showMotion) speedGraphics = g;
        } else if (open >= .20f && data == current && showHull && energy(data)
                && style.alpha() * HologramPalette.opacity() >= .50f) energyGraphics = g;
        return true;
    }

    private static SpatialPlane plane(float x,float y,float scale,float pitch,float yaw) {
        return SpatialPlane.create(x,y,0,scale,pitch,yaw,0,500,300);
    }

    private static boolean frameFits(SpatialPlane plane,int width,int height,GuiGraphics g){
        for(int i=0;i<4;i++){
            var p=plane.project((i&1)==0?0:width,(i&2)==0?0:height);
            if(!Float.isFinite(p.x()) || !Float.isFinite(p.y()) || p.x()<1 || p.y()<1 || p.x()>g.guiWidth()-1 || p.y()>g.guiHeight()-1)return false;
        }
        return true;
    }

    /** 设置预览使用同一几何和排版；调用方只提供编辑器示例快照。 */
    static void preview(GuiGraphics g,float x,float y,float scale,VehicleReading data,TakeoverSettings.Style style) {
        HologramRenderer.projectLocal(g,plane(x,y,scale,13,-15),1,0,()->{
            if(style.shows(Section.HULL)) hull(g,0,0,112,style,1,data);
            if(style.shows(Section.MOTION)) motion(g,0,50,112,style,1,data,
                    data.kind()==VehicleReading.Kind.PLANE||data.kind()==VehicleReading.Kind.HELICOPTER);
            if(style.shows(Section.WEAPON)) weaponCard(g,119,17,132,style,1,data.weapons(),data.selected());
        });
    }

    private static boolean energy(VehicleReading data) {
        return data != null && data.energy() != null && data.maxEnergy() != null
                && data.maxEnergy() > 0 && data.energy() >= 0 && data.energy() <= data.maxEnergy();
    }

    private static void hull(GuiGraphics g,int x,int y,int w,TakeoverSettings.Style s,float open,VehicleReading d){
        boolean energy=energy(d);
        shell(g,x,y,w,energy?51:44,s,open);
        if(d==null || open<.20f)return;
        label(g,d.name(),x+6,y+6,w-12,ink(s,1));
        var role=d.role()==VehicleReading.Role.DRIVER
                && (d.kind()==VehicleReading.Kind.PLANE || d.kind()==VehicleReading.Kind.HELICOPTER)
                ? "pilot" : TakeoverSettings.id(d.role());
        label(g,key("role."+role,d.seat()+1),x+6,y+17,w-12,ink(s,.73f));
        if (Float.isFinite(d.hull()) && Float.isFinite(d.maxHull()) && d.maxHull() > 0) {
            int color = d.hull()/d.maxHull() < .35f ? rgba(0xff7975,s.alpha()) : ink(s,1);
            label(g,key("hull",Math.round(d.hull()),Math.round(d.maxHull())),x+6,y+28,w-12,color);
            HologramRenderer.energy(g,x+6,y+38,Math.clamp(Math.round((w-12)*d.hull()/d.maxHull()),0,w-12),2,color);
        }
        if(energy)label(g,key("energy_exact",d.energy(),d.maxEnergy()),x+6,y+41,w-12,ink(s,.85f));
    }

    private static void motion(GuiGraphics g,int x,int y,int w,TakeoverSettings.Style s,float open,VehicleReading d,boolean air){
        shell(g,x,y,w,air?50:39,s,open);
        if(d==null || open<.20f)return;
        label(g,key(d.kind()==VehicleReading.Kind.SHIP?"water_speed":"speed",num(d.speed()*3.6)),x+6,y+6,w-12,ink(s,1));
        label(g,key("heading",Math.round(d.yaw())),x+6,y+17,w-12,ink(s,.90f));
        if(air){
            label(g,key("altitude",Math.round(d.altitude()),num(d.vertical())),x+6,y+27,w-12,ink(s,.88f));
            label(g,key("attitude",Math.round(d.pitch()),d.roll()==null?"—":Math.round(d.roll())),x+6,y+38,w-12,ink(s,.88f));
        }else{
            if(d.turret()!=null)label(g,key("turret",Math.round(d.turret())),x+60,y+17,w-66,ink(s,.75f));
            if(d.role()==VehicleReading.Role.DRIVER)
                label(g,key(d.forward()>.15?"forward":d.forward()<-.15?"reverse":"stopped"),x+6,y+25,w-12,ink(s,.72f));
        }
    }

    private static void weaponCard(GuiGraphics g,int x,int y,int w,TakeoverSettings.Style s,float open,
                                   List<VehicleReading.Weapon> weapons,int selected){
        boolean handheld = weapons.size() == 1 && w == 133;
        shell(g,x,y,w,handheld?55:20+weapons.size()*17,s,open);
        if(open<.08f)return;
        var modeKey = SuperbVehicleAdapter.modeKey();
        if (handheld) {
            var gun = weapons.getFirst();
            label(g,Component.translatable("layout.arglasses.weapon_panel"),x+6,y+5,w-12,ink(s,.82f));
            icon(g, gun.icon(), x+w-48, y+16, 42, 10);
            label(g,gun.name(),x+6,y+16,w-56,ink(s,1));
            if (gun.reloading() && gun.reserve() != null && ClientEvents.projection().weapon.fields
                    .contains(dev.arglasses.display.WeaponPanelOptions.Field.RESERVE)) {
                label(g,key("reserve",count(gun.reserve())),x+6,y+28,w-12,ink(s,.86f));
            } else if (modeKey != null && gun.ammoChoices() > 1) {
                label(g,key("ammo_key",modeKey),x+6,y+28,w-12,ink(s,.76f));
            }
            var status=gun.reloading()?key("reloading"):gun.cooldown()>0?key("cooldown",gun.cooldown()):
                    Component.literal(gun.mode()==null?"":gun.mode());
            label(g,status,x+6,y+42,68,ink(s,.84f));
            if(gun.heat()!=null && gun.heat()>0) label(g,key("heat",gun.heat()),x+79,y+42,w-84,
                    gun.heat()>=65?rgba(0xff7373,s.alpha()):ink(s,.8f));
            else if (modeKey != null && gun.mode() != null)
                label(g,Component.literal("[").append(modeKey).append("]"),x+83,y+42,w-88,ink(s,.8f));
            return;
        }
        var active = selected >= 0 && selected < weapons.size() ? weapons.get(selected) : null;
        boolean showsKey = active != null && modeKey != null && active.ammoChoices() > 1;
        label(g,Component.translatable("layout.arglasses.weapon_panel"),x+6,y+5,showsKey ? 61 : w-12,ink(s,.82f));
        if (showsKey) label(g,key("ammo_key",modeKey),x+75,y+5,w-80,ink(s,.75f));
        for (int i=0;i<weapons.size();i++) {
            var item = weapons.get(i);
            int at = y+17+i*17;
            float weight = i==selected?1:.62f;
            label(g,Component.literal((i==selected?"› ":"  ")+(i+1)+" ").append(item.name()),x+5,at,70,ink(s,weight));
            label(g,Component.literal(item.readout()),x+77,at,w-81,
                    rgba(item.rounds()==0?0xff7373:0xe3fbff,s.alpha()*weight));
            if (item.reloading() || item.cooldown() > 0 || item.heat() != null && item.heat() >= 1) {
                var state = item.reloading()?key("reloading"):item.heat()!=null && item.heat()>0
                        ?key("heat",item.heat()):key("cooldown",item.cooldown());
                label(g,state,x+10,at+7,62,ink(s,.7f));
            }
        }
    }

    private static void icon(GuiGraphics g, ResourceLocation icon, int x, int y, int w, int h) {
        if (icon == null) return;
        // SBW 枪械图标为 64×16，载具武器仍以宿主提供的名称为主。
        g.pose().pushPose();
        try {
            g.pose().translate(x,y,3);
            g.pose().scale(w / 64f,h / 16f,1);
            g.blit(icon,0,0,0,0,64,16,64,16);
        } finally { g.pose().popPose(); }
    }

    private static void shell(GuiGraphics g,int x,int y,int w,int h,TakeoverSettings.Style s,float open){
        float expand=6*(1-open);
        HologramRenderer.cavity(g,x+expand,y,w-expand*2,h,1,s.depth()*s.spacing()*(.28f+.72f*open),
                4.1f,rgba(0x081726,s.alpha()*.70f*open),rgba(s.color(),s.alpha()*s.walls()*.63f*open),
                rgba(s.color(),s.alpha()*.86f*open),s.glow()*open,0);
    }
    private static void label(GuiGraphics g,Component value,int x,int y,int width,int color){
        if(width<1)return;
        var font=Minecraft.getInstance().font;
        float scale=Math.min(1,width/(float)Math.max(1,font.width(value)));
        g.pose().pushPose();
        try{
            g.pose().translate(x,y+(1-scale)*4,5);
            g.pose().scale(scale,scale,1);
            g.drawString(font,value,0,0,color,false);
        }finally{g.pose().popPose();}
    }

    static Component key(String suffix,Object... args){return Component.translatable("vehicle.arglasses."+suffix,args);}
    private static int ink(TakeoverSettings.Style s,float a){return rgba(0xdaf8ff,s.alpha()*a);}
    private static int rgba(int val,float a){return HologramPalette.color(val,Math.clamp(a,0,1));}
    private static String count(Integer n){return n==null?"—":n==Integer.MAX_VALUE?"∞":n.toString();}
    private static String num(double v){return String.format(Locale.ROOT,"%.1f",v);}
}
