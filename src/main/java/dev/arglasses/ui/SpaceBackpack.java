package dev.arglasses.ui;

import dev.arglasses.compat.Compatibility;
import dev.arglasses.equipment.Equipment;
import dev.arglasses.network.Requests;
import dev.arglasses.projection.ProjectionSettings.Feature;
import dev.arglasses.projection.SpatialMotion;
import dev.arglasses.storage.BackpackMenu;
import dev.arglasses.storage.BackpackWatch;

import dev.arglasses.ui.backpack.BackpackCanvas;
import dev.arglasses.ui.backpack.BackpackSession;
import dev.arglasses.ui.backpack.BackpackSession.Mode;
import java.util.ArrayList;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.util.Mth;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.Slot;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/**
 * E -> 观察（游戏输入原样） -> Alt -> 请求服务端菜单 -> 互动
 *                             Alt <- 关闭原生菜单 <-/
 * 两条绘制路径共用投影几何；只有真实菜单持有点击和光标事务。
 */
public final class SpaceBackpack {
    private static final BackpackSession INPUT = new BackpackSession();
    private static final ProjectedIngredients INGREDIENT_WINDOW = new ProjectedIngredients();
    private static final SpatialMotion MOTION = new SpatialMotion();
    private static ClientLevel world;
    private static LocalPlayer actor;
    private static BackpackCanvas preview;
    private static SimpleContainer mirror;
    private static int token;
    private static boolean expandedPreview;
    private static BackpackMenu interactingMenu;
    private static boolean altHeld;
    private static long requestedAt, lastFrame;
    private static float openness, lastYaw, lastPitch;

    private SpaceBackpack() {}

    public static boolean eligible(Minecraft mc) {
        return mc.player != null && mc.player.isAlive() && !mc.player.isSpectator()
                && mc.getCameraEntity() == mc.player && Equipment.kind(Equipment.worn(mc.player)) != null
                && !Compatibility.phoneActive(mc);
    }

    static boolean third(Minecraft mc) { return !mc.options.getCameraType().isFirstPerson(); }
    static boolean active() { return INPUT.mode() != Mode.CLOSED; }
    static boolean observing() { return INPUT.mode() == Mode.OBSERVING; }
    static boolean altPressed() {
        if (altHeld) return false;
        altHeld = true;
        return true;
    }

    static void altReleased() { altHeld = false; }
    static boolean altKey(int key) { return key == GLFW.GLFW_KEY_LEFT_ALT || key == GLFW.GLFW_KEY_RIGHT_ALT; }

    static void opening(Minecraft mc, ScreenEvent.Opening event) {
        var next = event.getNewScreen();
        if (next instanceof BackpackScreen serverMenu) {
            if (eligible(mc) && mc.isWindowActive()) {
                var incoming = serverMenu.getMenu();
                boolean continuing = INPUT.mode() == Mode.INTERACTING && mc.player.containerMenu == incoming
                        && (incoming == interactingMenu || mc.screen == null && incoming.unlockAnimation());
                if (continuing || mc.screen == null && INPUT.menuArrived()) {
                    interactingMenu = incoming;
                    return;
                }
            }
            // 抵达过晚的菜单从未交给用户。按实际容器 ID 退回，保留其它正在使用的界面。
            event.setCanceled(true);
            if (mc.player != null && mc.player.containerMenu == serverMenu.getMenu()) {
                mc.player.connection.send(new ServerboundContainerClosePacket(serverMenu.getMenu().containerId));
                mc.player.containerMenu = mc.player.inventoryMenu;
            }
        } else if ((next instanceof InventoryScreen || next instanceof net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen) && mc.screen == null
                && interceptInventory(mc)) {
            event.setCanceled(true);
            toggle(mc);
        } else if (next != null && INPUT.mode() == Mode.REQUESTING) {
            INPUT.alt();
        }
    }

    static boolean interceptInventory(Minecraft mc) {
        // Shift+E 保留原版人物页入口，佩戴时可以从原版槽直接取下眼镜。
        return eligible(mc) && mc.isWindowActive() && !net.minecraft.client.gui.screens.Screen.hasShiftDown()
                && ClientEvents.allows(Feature.INVENTORY);
    }

    static ProjectedIngredients ingredientWindow() { return INGREDIENT_WINDOW; }

    static void toggle(Minecraft mc) {
        long now = Util.getMillis();
        INPUT.advance(now, ClientEvents.projection().bagAnimation);
        if (!INPUT.toggle()) {
            unsubscribe(mc);
            return;
        }
        INGREDIENT_WINDOW.newSession();
        if (preview == null || world != mc.level || actor != mc.player) {
            world = mc.level;
            actor = mc.player;
            createPreview(actor,0,false);
        }
        token = token == Integer.MAX_VALUE ? 1 : token + 1;
        PacketDistributor.sendToServer(Requests.Action.observe(token, true));
    }

    static void requestCraft(Minecraft mc) {
        if (!eligible(mc) || mc.screen != null || !mc.isWindowActive()) return;
        if (!active()) toggle(mc);
        if (INPUT.alt()) {
            requestedAt = Util.getMillis();
            PacketDistributor.sendToServer(Requests.Action.backpack());
        }
    }

    static void requestInteraction(Minecraft mc) {
        if (!eligible(mc) || mc.screen != null || !mc.isWindowActive() || !active() || !altPressed()) return;
        if (INPUT.alt()) {
            requestedAt = Util.getMillis();
            PacketDistributor.sendToServer(Requests.Action.backpack());
        }
    }

    static void menuClose(Minecraft mc, boolean toObservation) {
        interactingMenu = null;
        if (toObservation && INPUT.mode() == Mode.INTERACTING) {
            INPUT.alt();
        } else {
            INPUT.close();
            unsubscribe(mc);
        }
    }

    private static void unsubscribe(Minecraft mc) {
        if (mc.getConnection() != null && world == mc.level && token > 0)
            PacketDistributor.sendToServer(Requests.Action.observe(token, false));
    }

    static void tick(Minecraft mc) {
        long window = mc.getWindow().getWindow();
        if (GLFW.glfwGetKey(window, GLFW.GLFW_KEY_LEFT_ALT) == GLFW.GLFW_RELEASE
                && GLFW.glfwGetKey(window, GLFW.GLFW_KEY_RIGHT_ALT) == GLFW.GLFW_RELEASE) altReleased();
        if (world != mc.level || actor != mc.player || !eligible(mc) || !mc.isWindowActive()) {
            if (active()) unsubscribe(mc);
            if (mc.screen instanceof BackpackScreen bag) bag.onClose();
            INPUT.stop();
            interactingMenu = null;
            openness = 0;
            world = mc.level;
            actor = mc.player;
            preview = null;
            INGREDIENT_WINDOW.hide();
            mirror = null;
            MOTION.reset(0);
            lastFrame = 0;
        } else if (INPUT.mode() == Mode.REQUESTING && Util.getMillis() - requestedAt > 1800) {
            INPUT.alt();
        } else if (INPUT.mode() == Mode.INTERACTING && !(mc.screen instanceof BackpackScreen) && !recipeOverlay(mc)) {
            menuClose(mc, false);
        }
    }

    private static boolean recipeOverlay(Minecraft mc) {
        if (mc.screen == null || interactingMenu == null || mc.player.containerMenu != interactingMenu) return false;
        String screen = mc.screen.getClass().getName();
        return screen.startsWith("mezz.jei.") || screen.startsWith("dev.emi.emi.");
    }

    static void frame(Minecraft mc, long time) {
        if (preview == null) return;
        var config = ClientEvents.projection();
        openness = INPUT.advance(time, config.bagAnimation);
        if (openness == 0 && !active()) {
            preview = null;
            INGREDIENT_WINDOW.hide();
            mirror = null;
            MOTION.reset(0);
            lastFrame = 0;
            return;
        }
        if (mc.getCameraEntity() == null) return;
        var view = config.bagMotion(third(mc));
        var cam = mc.gameRenderer.getMainCamera();
        float yaw = cam.getYRot(), pitch = cam.getXRot();
        float dt = lastFrame == 0 ? 0 : Math.clamp((time - lastFrame) * .001f, 0, .08f);
        // 以参考帧时长换算角速度，背包在不同刷新率下使用相同的转头输入。
        float reference = dt > .001f ? (1f / 60) / dt : 0;
        float x = Math.clamp(-Mth.wrapDegrees(yaw - lastYaw) * reference, -15, 15);
        float y = Math.clamp(-(pitch - lastPitch) * reference, -12, 12);
        MOTION.step(dt * view.follow(), x * view.parallax(), y * view.parallax(), INPUT.mode() == Mode.INTERACTING ? -13 : 0, 1, 0, view.damping());
        lastFrame = time;
        lastYaw = yaw;
        lastPitch = pitch;
    }

    static BackpackCanvas.Presentation presentation(Minecraft mc, boolean interaction) {
        var options = ClientEvents.projection();
        var pose = dev.arglasses.hologram.ProjectionFeedback.pose(
                ClientEvents.backpackLayout(third(mc)).get(LayoutSettings.Element.STORAGE), interaction ? 0 : .74f);
        float gain = interaction || !options.physicsFeedback ? 0 : options.moveInertia;
        return new BackpackCanvas.Presentation(third(mc), interaction, openness,
                MOTION.x * gain + pose.x(), MOTION.y * gain + pose.y(), MOTION.slide * gain + pose.depth());
    }

    private static void createPreview(LocalPlayer player,int extra,boolean expanded) {
        mirror = new SimpleContainer(extra + 1);
        expandedPreview = expanded;
        var slots = new ArrayList<Slot>(BackpackMenu.VANILLA_SLOTS + extra + 1 + (expanded ? 5 : 0));
        slots.addAll(player.inventoryMenu.slots);
        for (int i = 0; i <= extra; i++) {
            var slot = new Slot(mirror, i, 0, 0);
            slot.index = slots.size();
            slots.add(slot);
        }
        if (expanded) {
            var empty = new SimpleContainer(5);
            for (int i = 0; i < 5; i++) {
                var slot = new Slot(empty, i, 0, 0);
                slot.index = slots.size();
                slots.add(slot);
            }
        }
        preview = new BackpackCanvas(slots, BackpackMenu.VANILLA_SLOTS + extra, extra);
    }

    public static void receive(BackpackWatch.Snapshot data) {
        var mc = Minecraft.getInstance();
        if (!active() || mirror == null || data.token() != token || mc.level != world || mc.player != actor) return;
        if (mirror.getContainerSize() != data.items().length + 1 || expandedPreview != data.expanded())
            createPreview(actor, data.items().length, data.expanded());
        for (int i = 0; i < data.items().length; i++) mirror.setItem(i, data.items()[i]);
    }

    static void draw(GuiGraphics g, Minecraft mc) {
        if (preview == null || openness <= 0 || mc.screen != null || !eligible(mc) || mc.options.hideGui
                || world != mc.level || actor != mc.player) return;
        int glasses=mirror.getContainerSize()-1;
        if(mirror.getItem(glasses)!=Equipment.worn(mc.player)) mirror.setItem(glasses,Equipment.worn(mc.player));
        var config = ClientEvents.projection();
        var frame = presentation(mc, false);
        preview.update(ClientEvents.backpackLayout(frame.third()), INGREDIENT_WINDOW.canvasWidth(g.guiWidth()), g.guiHeight(), mc, Util.getMillis(),
                config.hotbarSpeed, frame);
        preview.draw(g, mc, (graphics, slot) -> {
            var stack = slot.getItem();
            if (stack.isEmpty()) return;
            graphics.renderItem(stack, slot.x, slot.y, slot.index);
            graphics.renderItemDecorations(mc.font, stack, slot.x, slot.y);
        }, null, null, null, null, false, config.slotBudget());
        INGREDIENT_WINDOW.observe(g,mc,preview,frame);
        if (active() && openness > .65f)
            g.drawString(mc.font, Component.translatable("screen.arglasses.observe"), 6, g.guiHeight() - 10, 0xaba6e9fa, false);
    }
}
