package dev.arglasses.ui;

import com.mojang.blaze3d.platform.InputConstants;
import dev.arglasses.projection.ProjectionSettings.Feature;
import dev.arglasses.scan.Targets;
import dev.arglasses.scan.ScanGesture;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import org.lwjgl.glfw.GLFW;

final class HologramInput {
    private enum Action {
        EDITOR("editor"), BACKPACK("backpack"),
        MODULES("upgrades"), MAP("map", GLFW.GLFW_KEY_F8), PULSE("pulse", GLFW.GLFW_KEY_V), LOCK("lock"),
        DETAILS("details"), WAYPOINT("waypoint"), ANALYSIS("mounted_analysis");

        final KeyMapping key;
        Action(String key) { this(key, GLFW.GLFW_KEY_UNKNOWN); }
        Action(String key, int defaultKey) {
            this.key = new KeyMapping("key.arglasses." + key, KeyConflictContext.IN_GAME,
                    InputConstants.Type.KEYSYM, defaultKey, "key.categories.arglasses");
        }
    }

    private static final ScanGesture SCAN = new ScanGesture();
    private static int scanButton;
    private static boolean scanMouse;

    private HologramInput() {}

    static boolean aiming() { return SCAN.mode() == ScanGesture.Mode.AIMING; }
    static void cancelScan() { SCAN.cancel(); }

    private static boolean scanAllowed(Minecraft mc) {
        return ClientEvents.scanGameplay(mc) && ClientEvents.allows(Feature.PULSE)
                && mc.screen == null && !mc.isPaused() && mc.isWindowActive();
    }

    static void scanKey(Minecraft mc,int code,int scan,int action,boolean mouse) {
        var key = Action.PULSE.key;
        boolean match= mouse ? key.matchesMouse(code):key.matches(code,scan);
        long now=net.minecraft.Util.getMillis();
        if (action==GLFW.GLFW_PRESS && match && key.isActiveAndMatches(mouse
                ? InputConstants.Type.MOUSE.getOrCreate(code):InputConstants.getKey(code,scan))) {
            if (SCAN.mode()==ScanGesture.Mode.IDLE) {
                scanButton=code;
                scanMouse=mouse;
            }
            SCAN.press(now,scanAllowed(mc));
        } else if(action==GLFW.GLFW_RELEASE && scanButton==code && scanMouse==mouse) {
            var config=ClientEvents.projection();
            var command=SCAN.release(now,config.scanLongPress,scanAllowed(mc));
            if(command==ScanGesture.Action.NONE) return;
            var result=Targets.start(mc,config,command==ScanGesture.Action.RAY);
            if (result != Targets.Start.STARTED) mc.player.displayClientMessage(Component.translatable(
                    result==Targets.Start.COOLDOWN ? "scan.arglasses.cooldown" : "scan.arglasses.invalid_surface"), true);
        }
    }

    static void scanFrame(Minecraft mc) {
        if (SCAN.mode()==ScanGesture.Mode.IDLE) return;
        long window=mc.getWindow().getWindow();
        boolean held=(scanMouse?GLFW.glfwGetMouseButton(window,scanButton):GLFW.glfwGetKey(window,scanButton))==GLFW.GLFW_PRESS;
        SCAN.update(net.minecraft.Util.getMillis(),ClientEvents.projection().scanLongPress,held,scanAllowed(mc));
    }

    static void register(RegisterKeyMappingsEvent event) {
        for (Action action : Action.values()) event.register(action.key);
    }

    static void tick(Minecraft mc, boolean gameplay) {
        for (Action action : Action.values()) {
            boolean pressed = false;
            while (action.key.consumeClick()) pressed = true;
            if (!pressed || action==Action.PULSE) continue;
            if (action == Action.BACKPACK && mc.screen == null && SpaceBackpack.interceptInventory(mc)) {
                SpaceBackpack.toggle(mc);
            } else if (action==Action.ANALYSIS && ClientEvents.mountedBallistics(mc)) {
                MountedAim.toggleAnalysis();
            } else if (gameplay && mc.screen == null) {
                switch (action) {
                    case EDITOR -> mc.setScreen(new LayoutEditor(ClientEvents.layout()));
                    case MODULES -> mc.setScreen(new TechTerminal());
                    case MAP -> {
                        if (mc.player != null && dev.arglasses.equipment.Equipment.kind(
                                dev.arglasses.equipment.Equipment.worn(mc.player)) != null)
                            mc.setScreen(new dev.arglasses.reconbird.client.HologramMapScreen(
                                    dev.arglasses.reconbird.client.HologramMapScreen.Command.OPEN));
                    }
                    case DETAILS -> ClientEvents.display().toggleDetails();
                    case WAYPOINT -> {
                        if (ClientEvents.allows(Feature.NAVIGATION)) ClientEvents.display().markWaypoint(mc);
                    }
                    case LOCK -> { if (ClientEvents.allows(Feature.LOCK)) Targets.toggleLock(); }
                    default -> { }
                }
            }
        }
    }
}
