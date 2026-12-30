package dev.arglasses.ui;

import com.mojang.logging.LogUtils;
import dev.arglasses.ARGlasses;
import dev.arglasses.combat.CombatOverlay;
import dev.arglasses.client.optic.OpticHud;
import dev.arglasses.compat.Compatibility;
import dev.arglasses.equipment.Equipment;
import dev.arglasses.display.DisplayProfile;
import dev.arglasses.display.HudModule;
import dev.arglasses.display.HudSpace;
import dev.arglasses.display.SmartDisplay;
import dev.arglasses.equipment.GlassesRenderLayer;
import dev.arglasses.hotbar.HologramHotbar;
import dev.arglasses.projection.HologramRenderer;
import dev.arglasses.projection.HologramRenderer.Panel;
import dev.arglasses.projection.ProjectionGate;
import dev.arglasses.projection.ProjectionSettings;
import dev.arglasses.projection.ProjectionSettings.Feature;
import dev.arglasses.upgrade.Upgrades;
import dev.arglasses.upgrade.UpgradeModule;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import dev.arglasses.scan.TargetScanner;
import dev.arglasses.scan.Targets;
import dev.arglasses.scan.ScanWorld;
import dev.arglasses.scan.TargetPanels;
import dev.arglasses.display.MountedReadout;
import dev.arglasses.scan.ModelHalo;
import dev.arglasses.ui.LayoutSettings.Element;
import dev.arglasses.ui.LayoutSettings.Layout;
import dev.arglasses.ui.LayoutSettings.Preset;
import java.io.IOException;
import java.nio.file.Path;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.HumanoidArm;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ContainerScreenEvent;
import net.neoforged.neoforge.client.event.CustomizeGuiOverlayEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;

/**
 * 【模块关系】NeoForge 客户端事件 -> 兼容归属 -> 显示策略 -> HUD 空间 / 世界效果
 * 服务端装备与物品栏状态始终由原有容器协议维护。
 */
@EventBusSubscriber(modid = ARGlasses.ID, value = Dist.CLIENT)
public final class ClientEvents {
    private static final SmartDisplay DISPLAY = new SmartDisplay();
    private static final HudSpace SPACE = new HudSpace();
    private static final HudModule[] COMBAT_UI = {HudModule.TACTICAL, HudModule.KILL, HudModule.DAMAGE};
    private static final java.util.EnumSet<HudModule> REQUESTED = java.util.EnumSet.noneOf(HudModule.class);
    private static dev.arglasses.display.WeaponReadout.Ammo lastAmmo;
    private static final List<Component> WARNINGS = new ArrayList<>(3);
    private static final List<Component> LAST_WARNINGS = new ArrayList<>(3);
    private static final java.util.EnumMap<HudModule, HudSpace.Rectangle> MEASURED =
            new java.util.EnumMap<>(HudModule.class);
    private record ScanCard(Component name, float health, float maximum, Component details) {}
    private static ScanCard scanCard;
    static void clearTransientScanCard() { scanCard = null; }
    private static boolean wasVisible;
    private static final HologramHotbar HOTBAR = new HologramHotbar();
    private record BossEntry(int y, Component name, float progress) {}
    private static final List<BossEntry> BOSSES = new ArrayList<>(8);
    private static List<Element> drawOrder = List.of();
    private static int bossBottom;
    private static Layout layout, thirdBackpack;
    private static Path backpackPath() { return FMLPaths.CONFIGDIR.get().resolve("arglasses-backpack-third.properties"); }

    static Layout backpackLayout(boolean third) {
        if (!third) return layout();
        if (thirdBackpack == null) {
            try { thirdBackpack = LayoutSettings.load(backpackPath()); }
            catch (IOException | IllegalArgumentException invalid) { thirdBackpack = LayoutSettings.preset(Preset.EXPLORATION); }
        }
        return thirdBackpack;
    }

    static LayoutSettings.Layout exchangeBackpack(LayoutSettings.Layout export, boolean third) {
        var mc = Minecraft.getInstance();
        var file = mc.gameDirectory.toPath().resolve("config").resolve(
                third ? "arglasses-backpack-third.exchange.properties" : "arglasses-backpack-first.exchange.properties");
        try {
            if (export == null && !java.nio.file.Files.isRegularFile(file)) throw new java.io.IOException("Missing " + file);
            if (export != null) LayoutSettings.save(file, export);
            var result = export == null ? LayoutSettings.load(file) : export;
            if (mc.player != null) mc.player.displayClientMessage(Component.translatable(
                    "screen.arglasses.exchange_ok", file.getFileName().toString()), false);
            return result;
        } catch (java.io.IOException e) {
            if (mc.player != null) mc.player.displayClientMessage(Component.translatable(
                    "screen.arglasses.exchange_error", file.getFileName().toString()), false);
            return null;
        }
    }

    static boolean saveBackpack(Layout updated, boolean third) {
        if (!third) return save(updated);
        try {
            LayoutSettings.save(backpackPath(), updated);
            thirdBackpack = updated;
            return true;
        } catch (IOException failure) {
            LogUtils.getLogger().warn("Unable to save third-person backpack layout", failure);
            return false;
        }
    }
    private static ProjectionSettings projection;
    private static float projectionGain = 1;
    private static net.minecraft.client.multiplayer.ClientLevel previousLevel;
    private static net.minecraft.client.player.LocalPlayer previousPlayer;
    private static boolean wasScanning;

    private ClientEvents() {}

    @SubscribeEvent
    public static void keys(RegisterKeyMappingsEvent event) {
        dev.arglasses.scan.PulseNetwork.bindClient(reply -> Targets.receive(reply, Minecraft.getInstance(), projection()));
        dev.arglasses.network.Requests.bindClient(dev.arglasses.combat.CombatDisplay::receive,
                SpaceBackpack::receive, ClientEvents::legacyUpgradeReport, EquipmentSlots::receive);
        dev.arglasses.core.smart.PlayerTech.bindClient(TechTerminal::receive);
        MapPrivacyScreen.bind();
        dev.arglasses.storage.Favorites.bindClient(BackpackScreen::receiveFavorites);
        dev.arglasses.craft.HoloCraftNetwork.bindClient(BackpackScreen::receiveCraft);
        dev.arglasses.warehouse.WarehouseNetwork.bindClient(
                dev.arglasses.warehouse.client.WarehousePanel::dispatch);
        HologramInput.register(event);
    }

    /** 保留旧服务端回执与物品迁移。现代升级统一由 TP 控制台处理。 */
    private static void legacyUpgradeReport(dev.arglasses.network.Requests.UpgradeReport report) {
        var player = Minecraft.getInstance().player;
        if (player != null) player.displayClientMessage(
                Component.translatable("module.arglasses.result." + report.status(), report.value(), report.xp()), true);
    }

    @SubscribeEvent
    public static void scanShaders(net.neoforged.neoforge.client.event.RegisterShadersEvent event) throws IOException {
        ModelHalo.register(event);
    }

    @SubscribeEvent
    public static void screens(net.neoforged.neoforge.client.event.RegisterMenuScreensEvent event) {
        event.register(dev.arglasses.storage.BackpackMenu.TYPE.get(), BackpackScreen::new);
    }

    @SubscribeEvent
    public static void openBackpack(ScreenEvent.Opening event) {
        if(event.getNewScreen()!=null) HologramInput.cancelScan();
        SpaceBackpack.opening(Minecraft.getInstance(), event);
    }

    @SubscribeEvent
    public static void backpackKeys(net.neoforged.neoforge.client.event.InputEvent.Key event) {
        HologramInput.scanKey(Minecraft.getInstance(),event.getKey(),event.getScanCode(),event.getAction(),false);
        if (!SpaceBackpack.altKey(event.getKey())) return;
        if (event.getAction() == org.lwjgl.glfw.GLFW.GLFW_RELEASE) SpaceBackpack.altReleased();
        else if (event.getAction() == org.lwjgl.glfw.GLFW.GLFW_PRESS) {
            var mc=Minecraft.getInstance();
            if (SpaceBackpack.active()) SpaceBackpack.requestInteraction(mc);
            else dev.arglasses.client.camera.ReconWindow.openPointer(mc);
        }
    }

    @SubscribeEvent
    public static void scanMouse(net.neoforged.neoforge.client.event.InputEvent.MouseButton.Post event) {
        HologramInput.scanKey(Minecraft.getInstance(), event.getButton(), 0, event.getAction(), true);
    }

    @SubscribeEvent
    public static void opticMaterials(net.neoforged.neoforge.client.event.RegisterNamedRenderTypesEvent event) {
        var atlas = net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS;
        var emissive = net.minecraft.client.renderer.RenderType.entityTranslucentEmissive(atlas);
        event.register(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(ARGlasses.ID, "optics_light"),
                net.minecraft.client.renderer.RenderType.translucent(), emissive);
    }

    @SubscribeEvent
    public static void layers(EntityRenderersEvent.AddLayers event) {
        for (var model : event.getSkins()) {
            if (event.getSkin(model) instanceof PlayerRenderer renderer) {
                renderer.addLayer(new GlassesRenderLayer(renderer));
            }
        }
    }

    private static boolean visorPaused;
    public static void toggleVisor() { visorPaused = !visorPaused; }
    public static boolean visorPaused() { return visorPaused; }
    public static net.minecraft.core.BlockPos destination(){return DISPLAY.waypoint();}
    public static void selectMapWaypoint(net.minecraft.core.BlockPos point) { DISPLAY.setWaypoint(point); }

    public static boolean visible() {
        if (visorPaused) return false;
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null && mc.player.isAlive() && ProjectionGate.visible(Equipment.kind(Equipment.worn(mc.player)) != null,
                mc.options.getCameraType().isFirstPerson() && mc.getCameraEntity() == mc.player,
                mc.player.isSpectator(), mc.options.hideGui);
    }

    static boolean scanGameplay(Minecraft mc) {
        return mc.level!=null && mc.player!=null && mc.player.isAlive() && !mc.player.isSpectator()
                && mc.getCameraEntity()==mc.player && Equipment.kind(Equipment.worn(mc.player))!=null
                && !Compatibility.phoneActive(mc);
    }

    public static Layout layout() {
        if (layout == null) {
            try {
                layout = LayoutSettings.load(path());
            } catch (IOException | IllegalArgumentException e) {
                LogUtils.getLogger().warn("Could not read AR Glasses layout", e);
                layout = LayoutSettings.preset(Preset.EXPLORATION);
            }
            updateOrder();
        }
        return layout;
    }

    public static ProjectionSettings projection() {
        if (projection == null) {
            try {
                projection = ProjectionSettings.load(projectionPath());
            } catch (IOException | IllegalArgumentException invalid) {
                LogUtils.getLogger().warn("Could not read AR Glasses projection preferences", invalid);
                projection = new ProjectionSettings();
            }
        }
        return projection;
    }

    public static boolean owns(Feature feature) {
        return Compatibility.owns(projection(), feature, Minecraft.getInstance());
    }

    public static boolean allows(Feature feature) {
        return owns(feature) && projection().display.mode(feature) != DisplayProfile.Mode.OFF;
    }

    static SmartDisplay display() { return DISPLAY; }
    public static void combatMoment(long now) { DISPLAY.markCombat(now); }

    public static boolean preferAr(Feature feature) {
        var mc = Minecraft.getInstance();
        if (!visible() || mc.screen != null || Compatibility.phoneActive(mc) || !allows(feature)
                || projection().ownership.get(feature) != ProjectionSettings.Ownership.AR) return false;
        return switch (feature) {
            case HOTBAR -> layout().get(Element.HOTBAR).visible();
            case BOSS -> layout().get(Element.BOSS).visible();
            case DAMAGE -> layout().get(Element.DAMAGE).visible();
            case HEALTH, ARMOR, FOOD, AIR, XP -> mc.gameMode != null && mc.gameMode.canHurtPlayer()
                    && componentVisible(Element.valueOf(feature.name()));
            case EFFECTS, MOB_BARS -> componentVisible(Element.valueOf(feature.name()));
            default -> true;
        };
    }

    private static void updateOrder() {
        drawOrder = java.util.Arrays.stream(HudModule.VALUES).map(module -> module.element)
                .sorted(Comparator.<Element>comparingInt(layout::layer)
                        .thenComparing(Comparator.comparingDouble((Element el) -> HudModule.of(el).depth + layout.get(el).depth()).reversed()))
                .toList();
    }

    public static float projectionGain() { return projectionGain; }

    static ProjectionSettings editProjection() {
        try {
            return ProjectionSettings.load(projectionPath());
        } catch (IOException | IllegalArgumentException invalid) {
            return new ProjectionSettings();
        }
    }

    static boolean saveProjection(ProjectionSettings updated) {
        try {
            updated.save(projectionPath());
            projection = updated;
            return true;
        } catch (IOException failed) {
            LogUtils.getLogger().error("Could not save AR Glasses projection preferences", failed);
            var player = Minecraft.getInstance().player;
            if (player != null) player.displayClientMessage(Component.translatable("layout.arglasses.save_failed"), false);
            return false;
        }
    }

    private static Path projectionPath() { return FMLPaths.CONFIGDIR.get().resolve("arglasses-projection.properties"); }

    private static Path path() { return FMLPaths.CONFIGDIR.get().resolve("arglasses-layout.properties"); }

    /** 用户确认后重置一二人称布局。主题、设备和仓储配置独立保留。 */
    public static void resetWindowLayouts() {
        var initial=LayoutSettings.preset(Preset.EXPLORATION);
        save(initial);
        saveBackpack(initial,true);
    }

    public static boolean save(Layout updated) {
        try {
            LayoutSettings.save(path(), updated);
            layout = updated;
            updateOrder();
            return true;
        } catch (IOException e) {
            LogUtils.getLogger().error("Could not save AR Glasses layout", e);
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null) mc.player.displayClientMessage(Component.translatable("layout.arglasses.save_failed"), false);
            return false;
        }
    }

    @SubscribeEvent
    public static void endSession(net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut event){
        dev.arglasses.core.smart.PlayerTech.clearClient();
        dev.arglasses.combat.CombatDisplay.clear();
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        SpaceBackpack.tick(mc);
        boolean active = visible();
        boolean changedWorld = previousLevel != mc.level || previousPlayer != mc.player;
        Calibration.tick(mc,changedWorld);
        previousLevel = mc.level;
        previousPlayer = mc.player;
        boolean phone = Compatibility.phoneActive(mc);
        boolean scanning = !phone && scanGameplay(mc);
        boolean gameplay = active && mc.screen == null && !phone;
        boolean worldDisplay = scanning && mc.screen == null && !mc.isPaused() && !mc.options.hideGui;
        dev.arglasses.hologram.ProjectionFeedback.tick(mc, scanning, projection(), Util.getMillis());
        if (changedWorld || mc.player != null && !mc.player.isAlive()) HostGuidance.clear();
        if (changedWorld) {
            dev.arglasses.display.TaczFeedback.clear();
            TAKEOVER.beginFrame();
            VehicleHud.frame();
            lastTakeover = TakeoverDiagnostics.Snapshot.EMPTY;
            diagnosticContext = TakeoverDiagnostics.Context.EMPTY;
            diagnosticLevel = null;
            gameplayHud = false;
        }
        if (changedWorld || wasScanning && !scanning) {
            Targets.clear();
            dev.arglasses.client.camera.ReconContacts.clear();
            ModelHalo.release();
            TargetPanels.clear();
            EffectPanel.reset();
            dev.arglasses.display.WeaponReadout.clearClient();
            dev.arglasses.hologram.WeaponImpulseTracker.reset();
            TaczAmmoHud.reset();
            MountedReadout.clear();
            dev.arglasses.vehicle.VehicleAdapters.clearClient();
            dev.arglasses.ballistic.VanillaTrajectory.clear();
            HologramInput.cancelScan();
        }
        wasScanning = scanning;
        if (changedWorld || !active) {
            if (changedWorld || wasVisible) {
                var savedNavigation=changedWorld?null:DISPLAY.waypoint();
                DISPLAY.reset();
                DISPLAY.setWaypoint(savedNavigation);
                lastAmmo = null;
                dev.arglasses.hologram.WeaponImpulseTracker.reset();
                LAST_WARNINGS.clear();
                scanCard = null;
            }
            HOTBAR.reset();
            dev.arglasses.combat.CombatDisplay.clear();
            if (!active && mc.screen instanceof ConsoleScreen) mc.setScreen(null);
        }
        wasVisible = active;
        HudTransitionGuard.tick(mc, worldDisplay);
        if (!gameplay || mc.isPaused()) DISPLAY.tick(mc, false);
        if (worldDisplay)
            Targets.tick(mc, projection(), allows(Feature.PULSE), allows(Feature.LOCK),
                    active && allows(Feature.MOB_BARS) && componentVisible(Element.MOB_BARS));
        if (gameplay && !mc.isPaused()) {
            DISPLAY.tick(mc, allows(Feature.AMMO) || allows(Feature.WARNING));
            dev.arglasses.hologram.WeaponImpulseTracker.tick(mc, DISPLAY.ammo());
            TaczAmmoHud.sample(mc,DISPLAY.ammo());
            dev.arglasses.combat.CombatDisplay.tick(mc);
        }
        VehicleHud.tick(mc, worldDisplay);
        long smartStarted=dev.arglasses.core.scheduler.MapPerformance.profiling()?System.nanoTime():0;
        SmartCore.tick(mc);
        dev.arglasses.core.scheduler.MapPerformance.smart(smartStarted);
        WeaponEffectsHud.tick(mc, active && !phone && !mc.isPaused());
        HologramInput.scanFrame(mc);
        HologramInput.tick(mc, gameplay);
    }

    @SubscribeEvent
    public static void frame(RenderFrameEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        dev.arglasses.core.scheduler.MapPerformance.frame(System.nanoTime(), mc.level != null,
                mc.screen instanceof dev.arglasses.reconbird.client.HologramMapScreen);
        boolean active = visible();
        projectionGain = active && owns(Feature.ENHANCEMENT)
                ? 1 + Upgrades.levels(Equipment.worn(mc.player)).level(UpgradeModule.PROJECTION_ENHANCEMENT) * .15f : 1;
        OpticHud.begin(mc);
        worldFramebuffer=mc.getMainRenderTarget().frameBufferId;
        MountedAim.frame();
        HologramRenderer.frame(mc, active);
        HologramInput.scanFrame(mc);
        long now = Util.getMillis();
        dev.arglasses.hologram.ProjectionFeedback.frame(mc, projection(), now);
        SpaceBackpack.frame(mc, now);
        SPACE.frame(mc, projection(), active && mc.screen == null && !Compatibility.phoneActive(mc), DISPLAY.combat(now), now);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void hud(RenderGuiLayerEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        GuiGraphics g = event.getGuiGraphics();
        if (OpticHud.focused(mc) && mc.screen == null) {
            if (PlayerHologram.layerElement(event.getName()) != null || event.getName().equals(VanillaGuiLayers.HOTBAR))
                event.setCanceled(true);
            return;
        }
        if (event.getName().equals(VehicleHud.SLOTS)) {
            if (!event.isCanceled()) VehicleHud.drawMount(g,mc,true);
            return;
        }
        if (event.getName().equals(VehicleHud.NATIVE_AIM_AMMO)) {
            if (!event.isCanceled()) VehicleHud.drawAimAmmo(g,mc);
            return;
        }
        if (personalHudHidden() && (PlayerHologram.layerElement(event.getName())!=null
                || event.getName().equals(VanillaGuiLayers.HOTBAR))) {
            event.setCanceled(true);
            return;
        }
        if (!visible()) return;
        var settings = layout();
        if (mc.screen instanceof BackpackScreen) {
            var element = PlayerHologram.layerElement(event.getName());
            if (element != null || event.getName().equals(VanillaGuiLayers.HOTBAR)
                    || event.getName().equals(VanillaGuiLayers.CROSSHAIR)) event.setCanceled(true);
            return;
        }
        if (mc.screen != null || Compatibility.phoneActive(mc)) return;
        if (event.getName().equals(VehicleHud.HAND_HEAT)) {
            if (!event.isCanceled() && WeaponEffectsHud.hostHeat(g, mc, false)) event.setCanceled(true);
            return;
        }
        if (event.getName().equals(VehicleHud.HAND)) {
            if (!event.isCanceled() && mc.player != null && mc.player.getVehicle() == null
                    && net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(mc.player.getMainHandItem().getItem())
                            .getNamespace().equals("superbwarfare")) {
                var owner = mc.player.getMainHandItem();
                var element = WeaponVehicleHudTakeoverManager.Element.AMMO_COUNT;
                var source = WeaponVehicleHudTakeoverManager.Source.SUPERB_HAND_AMMO;
                if (TAKEOVER.replaceNow(element, source, g, owner, () -> VehicleHud.drawHand(g, mc))) event.setCanceled(true);
            }
            return;
        }
        if (event.getName().equals(TaczAmmoHud.HEAT_LAYER) || event.getName().equals(TaczAmmoHud.KILL_LAYER)) {
            boolean heat = event.getName().equals(TaczAmmoHud.HEAT_LAYER);
            if (event.isCanceled()) return;
            boolean drawn = heat ? WeaponEffectsHud.hostHeat(g, mc, true) : TaczAmmoHud.replacedKills(g);
            if (drawn) {
                TAKEOVER.report(heat ? WeaponVehicleHudTakeoverManager.Element.HEAT
                                : WeaponVehicleHudTakeoverManager.Element.KILL_STREAK,
                        heat ? WeaponVehicleHudTakeoverManager.Source.TACZ_HEAT
                                : WeaponVehicleHudTakeoverManager.Source.TACZ_KILL_STREAK,
                        WeaponVehicleHudTakeoverManager.Status.ACTIVE, WeaponVehicleHudTakeoverManager.Reason.REPLACED);
                event.setCanceled(true);
            }
            return;
        }
        if (event.getName().equals(TaczAmmoHud.LAYER)) {
            if (!event.isCanceled() && TaczAmmoHud.active(mc) && TaczAmmoHud.prepareCurrentGun(mc)) {
                var owner = mc.player.getMainHandItem();
                var element = WeaponVehicleHudTakeoverManager.Element.AMMO_COUNT;
                var source = WeaponVehicleHudTakeoverManager.Source.TACZ_INFORMATION;
                if (TAKEOVER.replaceNow(element, source, g, owner, () -> TaczAmmoHud.renderReplacement(g, mc))) event.setCanceled(true);
            }
            return;
        }
        if (event.getName().equals(VanillaGuiLayers.CROSSHAIR)) {
            if (!event.isCanceled() && !mc.player.isScoping()
                    && Compatibility.aimOwnership(mc)==Compatibility.Decision.PASS
                    && settings.get(Element.CROSSHAIR).opacity()>0
                    && wants(HudModule.CROSSHAIR,true,true)) {
                REQUESTED.add(HudModule.CROSSHAIR);
                event.setCanceled(true);
            }
            return;
        }
        if (!event.getName().equals(VanillaGuiLayers.HOTBAR)) {
            Element element = PlayerHologram.layerElement(event.getName());
            if (PlayerHologram.canReplace(g, mc, element, event.isCanceled())) {
                var module = HudModule.of(element);
                if (wants(module, element!=Element.EFFECTS || EffectPanel.hudPresent(mc), playerCondition(mc,module))) {
                    REQUESTED.add(module);
                    event.setCanceled(true);
                } else if (immersiveOwns(module.feature)) event.setCanceled(true);
            }
            return;
        }
        if ((!event.isCanceled() || preferAr(Feature.HOTBAR)) && owns(Feature.HOTBAR) && settings.get(Element.HOTBAR).visible()) {
            if (wants(HudModule.HOTBAR, true, true)) {
                REQUESTED.add(HudModule.HOTBAR);
                event.setCanceled(true);
            } else if (immersiveOwns(Feature.HOTBAR)) event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void beginHud(RenderGuiEvent.Pre event) {
        // 聊天、字幕和第三方 GUI 层保持独立，背包只接管相关原版层。
        var mc = Minecraft.getInstance();
        if (!mainHudFrame(mc)) return;
        OpticHud.beginGui(mc);
        TaczAmmoHud.beginFrame();
        WeaponEffectsHud.beginFrame();
        if (mc.level == null || mc.player == null || !mc.player.isAlive()) {
            lastTakeover = TakeoverDiagnostics.Snapshot.EMPTY;
            diagnosticLevel = null;
            diagnosticContext = TakeoverDiagnostics.Context.EMPTY;
            gameplayHud = false;
        } else if (mc.screen != null && gameplayHud) {
            lastTakeover = TAKEOVER.snapshot();
            gameplayHud = false;
        }
        TAKEOVER.beginFrame();
        HostGuidance.begin(event.getGuiGraphics(), mc);
        if (mc.screen == null && mc.player != null && mc.player.isAlive()) {
            gameplayHud = true;
            int tick = mc.player.tickCount;
            if (diagnosticTick != tick || diagnosticPlayer != mc.player.getId() || diagnosticLevel != mc.level) {
                diagnosticContext = TakeoverDiagnostics.Context.read(mc, DISPLAY.ammo());
                diagnosticTick = tick;
                diagnosticPlayer = mc.player.getId();
                diagnosticLevel = mc.level;
            }
            TAKEOVER.context(diagnosticContext);
        }
        VehicleHud.frame();
        if (!OpticHud.focused(mc)) VehicleHud.drawMount(event.getGuiGraphics(), mc, false);
        BOSSES.clear();
        bossBottom = 0;
        REQUESTED.clear();
    }

    public static dev.arglasses.display.SpatialAvoidance.Decision avoidExternal(String id,GuiGraphics g,
            HudSpace.Rectangle bounds,boolean high) {
        return SPACE.external(id,g,bounds,projection(),high);
    }

    private static void hotbar(GuiGraphics g, Minecraft mc, LayoutSettings.Transform style) {
        HologramRenderer.screen(g, new Panel(g.guiWidth() / 2f, g.guiHeight(), 0, 0, 0, 0, 1), () -> {
            var hotbar = style;
            float safeY = Math.clamp(hotbar.y(), -g.guiHeight() + 40, -2);
            float fit = Math.min(hotbar.scale(), (g.guiWidth() - 18) / (9 * projection().hotbarSpacing));
            float safeX = Math.max(0, g.guiWidth() / 2f - 4.5f * projection().hotbarSpacing * fit - 6);
            HOTBAR.draw(g, mc.player.getInventory(), Util.getMillis(),
                    hotbar.update(2, fit - hotbar.scale()).move(Math.clamp(hotbar.x(), -safeX, safeX) - hotbar.x(), safeY - hotbar.y()));
            var offhand = mc.player.getOffhandItem();
            if (!offhand.isEmpty()) {
                int x = mc.player.getMainArm() == HumanoidArm.RIGHT ? -120 : 104;
                HologramRenderer.surface(g, x - 2, -23, 20, 20, 0x4bc8ed, 1, 1, 1, 1, 41);
                g.renderItem(offhand, x, -21);
                g.renderItemDecorations(mc.font, offhand, x, -21);
            }
            if (mc.options.attackIndicator().get() == net.minecraft.client.AttackIndicatorStatus.HOTBAR) {
                float strength = mc.player.getAttackStrengthScale(0);
                if (strength < 1) {
                    int x = mc.player.getMainArm() == HumanoidArm.RIGHT ? 107 : -109;
                    g.fill(x, -21, x + 2, -3, 0xde17394b);
                    g.fill(x, -3 - Math.round(strength * 18), x + 2, -3, 0xff8bfaff);
                }
            }
        });
    }

    @SubscribeEvent
    public static void overlays(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        GuiGraphics g = event.getGuiGraphics();
        Calibration.draw(g,mc);
        if (mainHudFrame(mc) && mc.screen == null && OpticHud.focused(mc)) {
            if (!mc.options.hideGui) OpticHud.focus(g, mc, () -> {
                var settings = layout();
                dev.arglasses.ballistic.AimOverlay.drawLabels(g, settings, allows(Feature.LEAD), allows(Feature.ARTILLERY));
                if (allows(Feature.LEAD) && settings.get(Element.LEAD).visible())
                    dev.arglasses.ballistic.AimOverlay.draw(g, settings.get(Element.LEAD), false);
                if (allows(Feature.ARTILLERY) && settings.get(Element.ARTILLERY).visible())
                    dev.arglasses.ballistic.AimOverlay.draw(g, settings.get(Element.ARTILLERY), true);
            });
            return;
        }
        OpticHud.ordinary(g, mc, () -> {
            HostGuidance.finish(g);
            WeaponEffectsHud.draw(g, mc);
            TaczAmmoHud.drawStow(g, mc);
        });
        boolean mounted=personalHudHidden();
        // 载具炮口拥有可信弹道时，只保留载具预测，避免与手持武器预测重叠。
        boolean mountedBallistics = mountedBallistics(mc);
        if (mainHudFrame(mc) && scanGameplay(mc) && mc.screen==null && !mc.options.hideGui && !mc.isPaused()) {
            if (mountedBallistics) MountedAim.draw(g,mc,event.getPartialTick().getGameTimeDeltaPartialTick(false));
            OpticHud.ordinary(g, mc, () -> {
                TargetPanels.drawHud(g,mc);
                if (!mountedBallistics)
                    dev.arglasses.ballistic.AimOverlay.drawLabels(g,layout(),allows(Feature.LEAD),allows(Feature.ARTILLERY));
            });
        }
        if (!visible() || mc.screen != null || Compatibility.phoneActive(mc)) {
            if(mainHudFrame(mc) && scanGameplay(mc) && mc.screen==null && !mc.options.hideGui && !mc.options.getCameraType().isFirstPerson()) {
                var settings=layout();
                if(!mountedBallistics && dev.arglasses.ballistic.VanillaTrajectory.ready(mc) && allows(Feature.CROSSHAIR)
                        && settings.get(Element.CROSSHAIR).visible()) HudReadouts.crosshair(g,mc,settings.get(Element.CROSSHAIR));
                if(!mountedBallistics && allows(Feature.LEAD)) dev.arglasses.ballistic.AimOverlay.draw(g,settings.get(Element.LEAD),false);
                if(!mountedBallistics && allows(Feature.ARTILLERY)) dev.arglasses.ballistic.AimOverlay.draw(g,settings.get(Element.ARTILLERY),true);
                if(allows(Feature.FLIGHT_INSTRUMENTS) && settings.get(Element.FLIGHT_INSTRUMENTS).visible())
                    HudReadouts.flight(g,mc,settings.get(Element.FLIGHT_INSTRUMENTS),legacyMount(mc));
            }
            SpaceBackpack.draw(g,mc);
            return;
        }
        var settings = layout();
        long now = Util.getMillis();
        var ammo = DISPLAY.ammo();
        // 切枪或空手后不保留旧武器的数字。警告和目标文本可随面板一起淡出。
        lastAmmo = ammo;
        var flight=legacyMount(mc);
        DISPLAY.warnings(mc, WARNINGS);
        if (!WARNINGS.isEmpty()) {
            LAST_WARNINGS.clear();
            LAST_WARNINGS.addAll(WARNINGS);
        }
        boolean tracked = updateScanCard(mc);
        measure(g, mc);
        request(HudModule.SCANNER, scanInfo(), tracked);
        request(HudModule.NAVIGATION, allows(Feature.NAVIGATION), DISPLAY.waypoint() != null);
        // 弓弩装弹维持旧组件；任何 TaCZ 回退只交回已验证的宿主面板。
        boolean arrows = ammo != null && !ammo.gun() && projection().takeover.enabled(dev.arglasses.vehicle.TakeoverSettings.Toggle.VANILLA);
        if (!arrows) lastAmmo = null;
        request(HudModule.AMMO, contextual(HudModule.AMMO, arrows), arrows);
        request(HudModule.FLIGHT_INSTRUMENTS,flight!=null,flight!=null);
        request(HudModule.WARNING, contextual(HudModule.WARNING, !WARNINGS.isEmpty()), !WARNINGS.isEmpty());
        for (var module : COMBAT_UI) {
            request(module, true, dev.arglasses.combat.CombatDisplay.active(module.element, now));
        }
        var aim = dev.arglasses.ballistic.AimOverlay.available(false);
        var artillery = dev.arglasses.ballistic.AimOverlay.available(true);
        request(HudModule.LEAD, !mountedBallistics && aim, !mountedBallistics && aim);
        request(HudModule.ARTILLERY, !mountedBallistics && artillery, !mountedBallistics && artillery);
        SPACE.prepare(g, settings, projection(), REQUESTED::contains, MEASURED);
        if (!SPACE.ready(HudModule.WARNING)) LAST_WARNINGS.clear();
        if (!SPACE.ready(HudModule.SCANNER)) scanCard = null;
        int z = 40;
        for (Element element : drawOrder) {
            var module = HudModule.of(element);
            if (!SPACE.ready(module) || (mounted && personalModule(element))) continue;
            if (element == Element.CROSSHAIR && !REQUESTED.contains(module)) continue;
            var style = settings.get(element);
            g.pose().pushPose();
            try {
                float unfolding=Calibration.deploy(element.ordinal());
                if(unfolding<.01f)continue;
                if(unfolding<1){
                    float cx=g.guiWidth()*.5f,cy=g.guiHeight()*.5f;
                    g.pose().translate(cx,cy,0);
                    g.pose().scale(.62f+.38f*unfolding,unfolding,1);
                    g.pose().translate(-cx,-cy,0);
                }
                g.pose().translate(0, 0, z);
                OpticHud.ordinary(g, mc, () -> SPACE.draw(g, module, () -> {
                    switch (element) {
                        case CROSSHAIR -> HudReadouts.crosshair(g, mc, style);
                        case FLIGHT_INSTRUMENTS -> HudReadouts.flight(g,mc,style,flight);
                        case AMMO -> HudReadouts.ammo(g, mc, style, lastAmmo);
                        case WARNING -> HudReadouts.warning(g, mc, style, LAST_WARNINGS);
                        case HOTBAR -> hotbar(g, mc, style);
                        case SCANNER -> scanner(g, mc, style);
                        case BOSS -> bosses(g, style);
                        case NAVIGATION -> PlayerHologram.navigation(g, mc, Math.clamp(bossBottom + 3, 3, g.guiHeight() / 3));
                        case LEAD, ARTILLERY -> dev.arglasses.ballistic.AimOverlay.draw(g, style, element == Element.ARTILLERY);
                        case HEALTH, ARMOR, FOOD, AIR, XP, EFFECTS -> PlayerHologram.drawLayer(g, mc, element);
                        case TACTICAL, KILL, DAMAGE -> dev.arglasses.combat.CombatDisplay.drawHud(g, mc,
                                element == Element.TACTICAL ? style : null, element == Element.KILL ? style : null,
                                element == Element.DAMAGE ? style : null);
                        default -> { }
                    }
                }));
            } finally {
                g.pose().popPose();
            }
            z += 160;
        }
        SpaceBackpack.draw(g, mc);
        SmartCore.draw(g,mc);
    }

    private static boolean contextual(HudModule module, boolean live) {
        return live || projection().display.mode(module.feature) == DisplayProfile.Mode.AUTO;
    }

    private static boolean wants(HudModule module, boolean ready, boolean trigger) {
        return componentVisible(module.element) && (module == HudModule.SCANNER ? scanInfo() : allows(module.feature))
                && DISPLAY.show(projection(), module.feature, ready, trigger, Util.getMillis());
    }

    private static void request(HudModule module, boolean ready, boolean trigger) {
        if (wants(module, ready, trigger)) REQUESTED.add(module);
    }

    private static boolean immersiveOwns(Feature feature) {
        return projection().display.active == DisplayProfile.Preset.IMMERSIVE
                && projection().display.mode(feature) == DisplayProfile.Mode.OFF
                && owns(feature) && componentVisible(Element.valueOf(feature.name()));
    }

    private static boolean playerCondition(Minecraft mc, HudModule module) {
        return switch (module) {
            case AIR -> mc.player.getAirSupply() < mc.player.getMaxAirSupply();
            case EFFECTS -> EffectPanel.hudPresent(mc);
            default -> true;
        };
    }

    private static final HudModule[] VITAL_STACK = {HudModule.HEALTH,HudModule.ARMOR,HudModule.FOOD,HudModule.XP};

    /** 收集可变面积的模块边界，计算实际警告数量、状态效果列和 Boss 行。 */
    private static void measure(GuiGraphics g, Minecraft mc) {
        MEASURED.clear();
        if (!LAST_WARNINGS.isEmpty()) {
            float h = (LAST_WARNINGS.size() * 14 + 1) * .5f;
            MEASURED.put(HudModule.WARNING, new HudSpace.Rectangle(g.guiWidth() / 2f,
                    g.guiHeight() / 2f - 72 + h, HudReadouts.warningWidth(g, mc, LAST_WARNINGS) * .5f, h));
        }
        for (var vital : VITAL_STACK) {
            if (!layout().legacyVitals().contains(vital.element)) MEASURED.put(vital,PlayerHologram.measure(g,vital.feature));
        }
        var effects=EffectPanel.measure(g,mc);
        if(effects!=null) MEASURED.put(HudModule.EFFECTS,effects);
        if (!BOSSES.isEmpty()) {
            int y = BOSSES.getFirst().y(), end = BOSSES.getLast().y() + 18;
            MEASURED.put(HudModule.BOSS, new HudSpace.Rectangle(g.guiWidth() / 2f, (y + end) * .5f, 75, (end - y) * .5f));
        }
    }

    private static boolean updateScanCard(Minecraft mc) {
        var optic=dev.arglasses.scan.OpticScan.read(mc);
        if (HologramInput.aiming() || optic!=null && (optic.separatePass() || optic.zoom()>=2.5f)) {
            scanCard=null;
            return false;
        }
        if (!scanInfo() || !componentVisible(Element.SCANNER)) {
            scanCard=null;
            return false;
        }
        var target = primary(mc);
        int level = Upgrades.level(mc.player, UpgradeModule.TARGET_SCANNER);
        if (target != null) {
            if (target.entity instanceof net.minecraft.world.entity.LivingEntity) {
                scanCard=null;
                return false;
            }
            boolean health = !(target.entity instanceof net.minecraft.world.entity.Mob) || !Compatibility.hostMobBars(projection());
            scanCard = new ScanCard(target.entity.getDisplayName(), health ? target.health() : 0,
                    health ? target.maxHealth() : 0, TargetScanner.details(target, level, health));
            return true;
        }
        var surface = Targets.surface(mc, allows(Feature.SCANNER),
                level == 0 ? 5 : 8 + 5 * level);
        if (surface == null) {
            scanCard=null;
            return false;
        }
        scanCard = new ScanCard(surface.name(), 0, 0,
                Component.translatable("scan.arglasses.kind." + surface.kind().name().toLowerCase(java.util.Locale.ROOT))
                        .append(" · ").append(Component.translatable("scan.arglasses.distance",Math.round(mc.player.position().distanceTo(surface.position())))));
        return true;
    }

    private static void scanner(GuiGraphics g, Minecraft mc, LayoutSettings.Transform style) {
        var card = scanCard;
        if (card == null || !style.visible() || !scanInfo()) return;
        HologramRenderer.screen(g, new Panel(g.guiWidth() / 2f, g.guiHeight() / 2f, 0, 0, 0, 0, 1), () ->
                TargetScanner.panel(g, style.fit(g.guiWidth() / 2f, g.guiHeight() / 2f, 96, 34),
                        card.name, card.health, card.maximum, card.details));
    }

    /** 只在 TaCZ 已决定绘制普通准星时使用宿主给出的精确像素中心。 */
    public static boolean replaceTaczReticle(GuiGraphics g, net.minecraft.resources.ResourceLocation texture, int x, int y) {
        var mc = Minecraft.getInstance();
        var p = projection();
        if (!visible() || !mainHudFrame(mc) || mc.player == null || mc.screen != null || mc.options.hideGui
                || OpticHud.focused(mc)
                || mc.isPaused() || !mc.options.getCameraType().isFirstPerson()
                || mc.player.getVehicle() != null || mc.player.isScoping() || Compatibility.phoneActive(mc)
                || !p.takeover.enabled(dev.arglasses.vehicle.TakeoverSettings.Toggle.TACZ)
                || !p.enabled.contains(Feature.CROSSHAIR) || p.display.mode(Feature.CROSSHAIR) == DisplayProfile.Mode.OFF
                || p.ownership.get(Feature.CROSSHAIR) == ProjectionSettings.Ownership.HOST
                || !texture.getNamespace().equals("tacz") || !texture.getPath().startsWith("textures/crosshair/normal/")
                || texture.getPath().endsWith("/empty.png")) return false;
        var reticle = dev.arglasses.display.WeaponReadout.taczReticle(mc.player);
        boolean hostOptics = reticle == dev.arglasses.display.WeaponReadout.Reticle.ADS
                && p.weapon.aim == dev.arglasses.display.WeaponPanelOptions.Aim.HOST;
        if (hostOptics || reticle == dev.arglasses.display.WeaponReadout.Reticle.RELOAD
                || reticle == dev.arglasses.display.WeaponReadout.Reticle.UNAVAILABLE
                || dev.arglasses.compat.PipCapture.pass() != dev.arglasses.compat.PipCapture.Pass.WORLD) {
            TAKEOVER.report(WeaponVehicleHudTakeoverManager.Element.CROSSHAIR,
                    WeaponVehicleHudTakeoverManager.Source.TACZ_HIP_RETICLE,
                    WeaponVehicleHudTakeoverManager.Status.AVAILABLE,
                    switch (reticle) {
                        case ADS -> WeaponVehicleHudTakeoverManager.Reason.HOST_OPTICS;
                        case RELOAD -> WeaponVehicleHudTakeoverManager.Reason.HOST_RELOAD;
                        default -> WeaponVehicleHudTakeoverManager.Reason.READINGS_OR_VISIBILITY;
                    });
            return false;
        }
        var owner = mc.player.getMainHandItem();
        var style = layout().get(Element.CROSSHAIR);
        if (!style.visible() || style.opacity() < .25f
                || x < 9 || y < 9 || x > g.guiWidth()-9 || y > g.guiHeight()-9) return false;
        var element = WeaponVehicleHudTakeoverManager.Element.CROSSHAIR;
        var source = WeaponVehicleHudTakeoverManager.Source.TACZ_HIP_RETICLE;
        return TAKEOVER.replaceNow(element, source, g, owner, () -> dev.arglasses.display.WeaponPanelPolicy.commit(() -> {
            HudReadouts.reticle(g, style, x, y);
            return true;
        }));
    }

    /** 已核对的 TaCZ 射击事件只驱动表现。 */
    /** 仅在当前帧完成实际替代后告知已验证的 TaCZ 原生绘制点。 */
    public static boolean replacedTaczHud(GuiGraphics g, boolean ammunition) {
        return ammunition ? TaczAmmoHud.replacedNumbers(g) : TaczAmmoHud.replacedStatus(g);
    }

    public static void taczShotFeedback() { TaczAmmoHud.fire(); }

    /** 只有宿主报告的实际命中才绘制标记。瞄具图层和非玩家摄像视角走宿主流程。 */
    public static boolean replaceTaczHit(GuiGraphics g, int x, int y) {
        var mc = Minecraft.getInstance();
        if (!TaczAmmoHud.active(mc) || !TaczAmmoHud.hasCurrentGun(mc) || !allows(Feature.CROSSHAIR)
                || OpticHud.focused(mc)) return false;
        var style = layout().get(Element.CROSSHAIR);
        if (!style.visible()) return false;
        long now = Util.getMillis();
        float remaining = dev.arglasses.display.TaczFeedback.flash(now);
        if (remaining <= 0) return false;
        boolean killed = dev.arglasses.display.TaczFeedback.killed(now);
        boolean head = dev.arglasses.display.TaczFeedback.headshot(now);
        float offset = 4 + (1 - remaining) * 7;
        float length = killed ? 5 : 3;
        int color = style.argb(remaining, head ? 0xff7e71 : killed ? 0xffc881 : 0xc4f8ff);
        for (int i = 0; i < 4; i++) {
            int dx = (i & 1) == 0 ? -1 : 1, dy = (i & 2) == 0 ? -1 : 1;
            HologramRenderer.stroke(g, x + dx * offset, y + dy * offset,
                    x + dx * (offset + length), y + dy * (offset + length), 1.1f, color, style.glow() * .65f);
        }
        TAKEOVER.report(WeaponVehicleHudTakeoverManager.Element.HIT_MARKER, WeaponVehicleHudTakeoverManager.Source.TACZ_HIT,
                WeaponVehicleHudTakeoverManager.Status.ACTIVE, WeaponVehicleHudTakeoverManager.Reason.REPLACED);
        return true;
    }

    /** 摄像窗的低频布局采样使用当前帧可见信息及原版 HUD 安全区。 */
    public static void cameraReservations(Minecraft mc, int w, int h,
                                          java.util.List<dev.arglasses.client.camera.ReconPlacement.Zone> areas) {
        var effects = layout().get(Element.EFFECTS);
        var box = EffectPanel.bounds(mc, w, h, effects);
        if (box != null && mc.player != null && !mc.player.getActiveEffects().isEmpty()) {
            areas.add(new dev.arglasses.client.camera.ReconPlacement.Zone(box.x() + effects.x(), box.y() + effects.y(),
                    box.halfWidth() + 4, box.halfHeight() + 3, 1.4f));
            areas.add(new dev.arglasses.client.camera.ReconPlacement.Zone(w - 47, 16, 45, 16, 1.1f));
        }
        if (bossBottom > 0)
            areas.add(new dev.arglasses.client.camera.ReconPlacement.Zone(w * .5f, bossBottom * .5f,
                    Math.min(w * .41f, 102), bossBottom * .5f, 2));
        if (DISPLAY.waypoint() != null && layout().get(Element.NAVIGATION).visible())
            areas.add(new dev.arglasses.client.camera.ReconPlacement.Zone(w * .5f, 22 + bossBottom, w * .24f, 12, 1.4f));
        if (mc.player != null && mc.player.getVehicle() != null) {
            areas.add(new dev.arglasses.client.camera.ReconPlacement.Zone(w * .16f, h * .31f, w * .16f, h * .20f, 1.4f));
            areas.add(new dev.arglasses.client.camera.ReconPlacement.Zone(w * .84f, h * .63f, w * .16f, h * .15f, 1.4f));
        }
        var reading = WeaponEffectsHud.reading().sample();
        var heat = layout().get(Element.WEAPON_HEAT);
        if (reading.heat() != null && reading.heat().ratio() > 0 && heat.visible()) {
            float r = (dev.arglasses.core.config.FusionConfig.HEAT_RADIUS.get().floatValue() + 12) * heat.scale();
            areas.add(new dev.arglasses.client.camera.ReconPlacement.Zone(w * .5f + heat.x(), h * .5f + heat.y(), r, r, 2));
        }
        var charge = layout().get(Element.WEAPON_CHARGE);
        if (reading.charge() != null && reading.charge().ratio() > 0 && charge.visible()) {
            float r = dev.arglasses.core.config.FusionConfig.CHARGE_RANGE.get().floatValue() * charge.scale() + 10;
            areas.add(new dev.arglasses.client.camera.ReconPlacement.Zone(w * .5f + charge.x(), h * .5f + charge.y(), r, r, 1.8f));
        }
        var ammo = layout().get(Element.AMMO);
        if (ammo.visible() && (DISPLAY.ammo() != null || VehicleHud.handActive())) {
            areas.add(new dev.arglasses.client.camera.ReconPlacement.Zone(w * .5f + WeaponEffectsHud.ammoOffset() + ammo.x(),
                    h * .5f + ammo.y(), 32 * ammo.scale(), 14 * ammo.scale(), 2));
        }
        TargetPanels.reserve(areas);
    }

    static final WeaponVehicleHudTakeoverManager TAKEOVER = new WeaponVehicleHudTakeoverManager();
    private static TakeoverDiagnostics.Snapshot lastTakeover = TakeoverDiagnostics.Snapshot.EMPTY;
    private static TakeoverDiagnostics.Context diagnosticContext = TakeoverDiagnostics.Context.EMPTY;
    private static boolean gameplayHud;
    private static int diagnosticTick = Integer.MIN_VALUE, diagnosticPlayer = Integer.MIN_VALUE;
    private static net.minecraft.client.multiplayer.ClientLevel diagnosticLevel;

    static TakeoverDiagnostics.Snapshot takeoverDiagnostics() { return lastTakeover; }
    private static int worldFramebuffer = -1;
    public static boolean mainHudFrame(Minecraft mc) {
        return mc.getMainRenderTarget().frameBufferId==worldFramebuffer;
    }
    private static MountedReadout.Reading legacyMount(Minecraft mc) {
        if(VehicleHud.replacesLegacy(mc))return null;
        if(mc.player!=null && mc.player.getVehicle()!=null
                && !projection().takeover.enabled(dev.arglasses.vehicle.TakeoverSettings.Toggle.AIR))return null;
        return MountedReadout.read(mc);
    }

    private static boolean scanInfo() { return allows(Feature.SCANNER) || allows(Feature.PULSE) || allows(Feature.LOCK); }

    public static boolean scannerShows(int entityId) {
        return TargetPanels.showing(entityId);
    }

    private static Targets.Observation primary(Minecraft mc) {
        int level = Upgrades.level(mc.player, UpgradeModule.TARGET_SCANNER);
        return Targets.primary(allows(Feature.SCANNER), allows(Feature.PULSE), level == 0 ? 5 : 8 + 5 * level);
    }

    private static void bosses(GuiGraphics g, LayoutSettings.Transform style) {
        var fitted = style.fit(g.guiWidth() / 2f, g.guiHeight() / 2f, 75, 18);
        for (BossEntry entry : BOSSES) {
            HologramRenderer.screen(g, new Panel(g.guiWidth() / 2f, entry.y(), 0, 0, 0, 0, 1),
                    () -> CombatOverlay.boss(g, fitted.move(0, Math.max(-entry.y() + 3, fitted.y() - 12) - fitted.y()),
                            entry.name(), entry.progress()));
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void boss(CustomizeGuiOverlayEvent.BossEventProgress event) {
        if (OpticHud.focused(Minecraft.getInstance())) {
            event.setCanceled(true);
            return;
        }
        var client = Minecraft.getInstance();
        if (!visible() || client.screen != null || Compatibility.phoneActive(client)) return;
        bossBottom = Math.max(bossBottom, event.getY() + 19);
        if ((event.isCanceled() && !preferAr(Feature.BOSS)) || !owns(Feature.BOSS)
                || !layout().get(Element.BOSS).visible() || BOSSES.size() >= 8) return;
        bossBottom = Math.max(bossBottom, event.getY() + Math.round(layout().get(Element.BOSS).y()) + 10);
        if (!wants(HudModule.BOSS, true, true)) return;
        REQUESTED.add(HudModule.BOSS);
        BOSSES.add(new BossEntry(event.getY(), event.getBossEvent().getName(), event.getBossEvent().getProgress()));
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void world(RenderLevelStageEvent event) {
        if (dev.arglasses.client.camera.ReconCameraRenderer.capturing()) return;
        var stage=event.getStage();
        if(stage!=RenderLevelStageEvent.Stage.AFTER_ENTITIES && stage!=RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        Minecraft mc = Minecraft.getInstance();
        var pass=dev.arglasses.compat.PipCapture.pass();
        boolean lens=pass==dev.arglasses.compat.PipCapture.Pass.LENS;
        // 镜内只描边。沿用宿主独立世界通道的摄像机、视口和投影，避免刷新主屏目标卡或轨迹。
        if(lens) {
            if(stage!=RenderLevelStageEvent.Stage.AFTER_PARTICLES || !scanGameplay(mc) || mc.screen!=null
                    || mc.options.hideGui || !projection().opticScan || !projection().pipOutline
                    || mc.getMainRenderTarget().frameBufferId==worldFramebuffer) return;
            var style=layout().get(Element.SCAN_OUTLINE);
            if(allows(Feature.OUTLINE) && style.visible()) {
                float partial=event.getPartialTick().getGameTimeDeltaPartialTick(false);
                ModelHalo.draw(event,mc,projection(),style,Targets.opticTarget(partial,projection().scanOutlineLife),true);
            }
            return;
        }
        if(pass!=dev.arglasses.compat.PipCapture.Pass.WORLD || stage!=RenderLevelStageEvent.Stage.AFTER_ENTITIES
                || mc.getMainRenderTarget().frameBufferId!=worldFramebuffer) return;
        if (!scanGameplay(mc) || mc.screen != null || mc.options.hideGui || mc.isPaused()) {
            TargetPanels.clear();
            dev.arglasses.ballistic.VanillaTrajectory.clear();
            SPACE.resetTarget();
            return;
        }
        MountedAim.camera(event);
        var settings = layout();
        if (!OpticHud.focused(mc) && allows(Feature.PULSE) && settings.get(Element.SCAN_PULSE).visible())
            ScanWorld.draw(event,mc,projection(),settings.get(Element.SCAN_PULSE),HologramInput.aiming());
        var config=projection();
        var optic=dev.arglasses.scan.OpticScan.read(mc);
        boolean safeOptic=!OpticHud.focused(mc) && (optic==null || config.opticScan && !optic.separatePass());
        boolean compact=optic!=null && config.opticCompact && optic.zoom()>=2.5f;
        float partial=event.getPartialTick().getGameTimeDeltaPartialTick(false);
        var focused=optic!=null ? Targets.opticTarget(partial,config.scanOutlineLife) : null;
        if (safeOptic && allows(Feature.OUTLINE) && settings.get(Element.SCAN_OUTLINE).visible())
            ModelHalo.draw(event,mc,config,settings.get(Element.SCAN_OUTLINE),focused,false);
        if (safeOptic && scanInfo())
            TargetPanels.capture(event,mc,config,settings.get(Element.SCANNER),
                    HologramInput.aiming() ? Targets.lockedTarget() : primary(mc),focused,compact);
        else if(!OpticHud.focused(mc) && compact && scanInfo() && config.pipOutline && config.opticScan
                && dev.arglasses.compat.PipCapture.available())
            TargetPanels.captureScopeIntel(event,mc,config,settings.get(Element.SCANNER),focused);
        else TargetPanels.clear();
        var trajectory = settings.get(Element.BALLISTIC);
        var elevation = settings.get(Element.ARTILLERY);
        if (mountedBallistics(mc)) dev.arglasses.ballistic.VanillaTrajectory.clear();
        else dev.arglasses.ballistic.VanillaTrajectory.draw(event, Targets.aim(), trajectory, elevation,
                trajectory.visible() && allows(Feature.BALLISTIC),
                (settings.get(Element.LEAD).visible() || settings.get(Element.FLIGHT_TIME).visible()) && allows(Feature.LEAD),
                (elevation.visible() || settings.get(Element.DROP_DISTANCE).visible()) && allows(Feature.ARTILLERY));
        if (!visible() || OpticHud.focused(mc)) return;
        var aimTarget = Targets.aim();
        if (config.spatialAvoidance && dev.arglasses.core.smart.SmartSettings.AVOID.get()) SPACE.captureTarget(event, aimTarget == null ? null : aimTarget.entity);
        else SPACE.resetTarget();
        boolean bars = allows(Feature.MOB_BARS) && settings.get(Element.MOB_BARS).visible();
        dev.arglasses.combat.CombatDisplay.drawWorld(event, settings.get(Element.DAMAGE), bars ? settings.get(Element.MOB_BARS) : null);

    }

    static boolean mountedBallistics(Minecraft mc) {
        return VehicleHud.replacesLegacy(mc) && MountedAim.ownsBallisticOverlay(mc);
    }

    public static boolean personalHudHidden() {
        return VehicleHud.personalHidden(Minecraft.getInstance());
    }

    public static boolean personalFeature(Feature feature) {
        return switch(feature) {
            case HEALTH, ARMOR, FOOD, AIR, XP, EFFECTS, HOTBAR -> true;
            default -> false;
        };
    }

    private static boolean personalModule(Element element) {
        return switch(element) {
            case HEALTH, ARMOR, FOOD, AIR, XP, EFFECTS, HOTBAR, AMMO -> true;
            default -> false;
        };
    }

    public static boolean componentVisible(Element element) { return layout().get(element).visible(); }

    static LayoutSettings.Transform slotStyle() { return layout().get(Element.SLOT); }

    @SubscribeEvent
    public static void containers(ContainerScreenEvent.Render.Background event) { ContainerSlots.render(event); }
    @SubscribeEvent
    public static void equipment(ContainerScreenEvent.Render.Foreground event) {
        ContainerSlots.foreground(event);
        EquipmentSlots.render(event);
    }
    @SubscribeEvent
    public static void tooltip(ScreenEvent.Render.Post event) { EquipmentSlots.tooltip(event); }
    @SubscribeEvent
    public static void click(ScreenEvent.MouseButtonPressed.Pre event) { EquipmentSlots.click(event); }
    @SubscribeEvent
    public static void release(ScreenEvent.MouseButtonReleased.Pre event) { EquipmentSlots.release(event); }
    @SubscribeEvent
    public static void equipmentKey(ScreenEvent.KeyPressed.Pre event) {
        if (EquipmentSlots.waiting(event.getScreen())) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void equipmentScroll(ScreenEvent.MouseScrolled.Pre event) {
        if (EquipmentSlots.waiting(event.getScreen())) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void closing(ScreenEvent.Closing event) { EquipmentSlots.closing(event); }
}
