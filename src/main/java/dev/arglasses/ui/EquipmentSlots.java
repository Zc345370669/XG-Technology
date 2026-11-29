package dev.arglasses.ui;

import dev.arglasses.equipment.Equipment;
import dev.arglasses.equipment.EquipmentTransactions;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.inventory.Slot;
import dev.arglasses.network.Requests;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.event.ContainerScreenEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** 原版人物界面中的统一眼镜槽。服务端 WORN 附件拥有装备与光标事务。 */
public final class EquipmentSlots {
    private static AbstractContainerScreen<?> intercepted;
    private static int interceptedButtons;
    private record Drag(AbstractContainerScreen<?> screen, int button, double x, double y) {}
    private record Pending(AbstractContainerScreen<?> screen, LocalPlayer player, long id, ItemStack cursor) {}
    private static Drag drag;
    private static Pending pending;
    private static long serial;

    private static boolean eligible(Screen screen) {
        return screen.getClass() == InventoryScreen.class
                || screen instanceof CreativeModeInventoryScreen creative && creative.isInventoryOpen();
    }
    private EquipmentSlots() {}
    private static int x(AbstractContainerScreen<?> screen) {
        return screen.getGuiLeft() + (screen instanceof CreativeModeInventoryScreen ? 144 : 131);
    }

    private static int y(AbstractContainerScreen<?> screen) {
        // 两种原版菜单保留各自的空白：创造页右上，生存页合成输出下方。
        return screen.getGuiTop() + (screen instanceof CreativeModeInventoryScreen ? 24 : 60);
    }

    public static void render(ContainerScreenEvent.Render.Foreground event) {
        if (!eligible(event.getContainerScreen())) return;
        var screen = event.getContainerScreen();
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.isSpectator()) return;
        GuiGraphics g = event.getGuiGraphics();
        ItemStack worn = Equipment.worn(mc.player);
        int gx = x(screen) - screen.getGuiLeft();
        int gy = y(screen) - screen.getGuiTop();
        boolean hover = over(screen, event.getMouseX(), event.getMouseY());
        boolean occupied = Equipment.kind(worn) != null;
        // 复用原版物品格的亮边和凹槽，前景悬停与点击使用相同的矩形。
        g.fill(gx, gy, gx + 18, gy + 18, 0xff373737);
        g.fill(gx + 1, gy + 1, gx + 17, gy + 17, hover ? 0xffaaaaaa : 0xff8b8b8b);
        g.fill(gx + 1, gy + 17, gx + 18, gy + 18, 0xffffffff);
        g.fill(gx + 17, gy + 1, gx + 18, gy + 17, 0xffffffff);
        if (occupied) HologramSlot.item(g, worn, gx, gy, 0);
        else glassesIcon(g, gx, gy, 0xffabbac1);
    }

    public static void glassesIcon(GuiGraphics g, int x, int y, int color) {
        g.renderOutline(x + 3, y + 7, 5, 4, color);
        g.renderOutline(x + 10, y + 7, 5, 4, color);
        g.fill(x + 8, y + 8, x + 10, y + 9, color);
    }

    private static boolean over(AbstractContainerScreen<?> screen, double mouseX, double mouseY) {
        return ConsoleScreen.hit(mouseX, mouseY, x(screen), y(screen), 18, 18);
    }

    public static void tooltip(ScreenEvent.Render.Post event) {
        if (!eligible(event.getScreen())) return;
        var screen = (AbstractContainerScreen<?>) event.getScreen();
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.isSpectator() || !screen.getMenu().getCarried().isEmpty()) return;
        if (!over(screen, event.getMouseX(), event.getMouseY())) return;
        var stack = Equipment.worn(mc.player);
        if (stack.isEmpty()) event.getGuiGraphics().renderTooltip(mc.font, Component.translatable(
                "slot.arglasses.glasses"),
                event.getMouseX(), event.getMouseY());
        else event.getGuiGraphics().renderTooltip(mc.font, stack, event.getMouseX(), event.getMouseY());
    }

    public static boolean waiting(Screen screen) {
        return pending != null && pending.screen() == screen && pending.player() == Minecraft.getInstance().player;
    }

    public static void click(ScreenEvent.MouseButtonPressed.Pre event) {
        if (!eligible(event.getScreen())) return;
        var screen = (AbstractContainerScreen<?>) event.getScreen();
        var player = Minecraft.getInstance().player;
        if (player == null || player.isSpectator()) return;
        int button = event.getButton();
        if (waiting(screen)) {
            consumePress(event, screen);
            return;
        }
        if (button != 0 && button != 1) return;
        drag = null;
        var held = screen.getMenu().getCarried();
        if (over(screen, event.getMouseX(), event.getMouseY())) {
            request(screen, player, Screen.hasShiftDown() ? EquipmentTransactions.QUICK_REMOVE
                    : EquipmentTransactions.CURSOR, -1, ItemStack.EMPTY);
            consumePress(event, screen);
            return;
        }
        if (!held.isEmpty()) return;
        Slot clicked = slotAt(screen, event.getMouseX(), event.getMouseY());
        if (clicked == null || !Equipment.canEquip(clicked.getItem())) return;
        if (!Screen.hasShiftDown()) {
            // 原版先在按下时拾取，抬起时若指针在眼镜槽则提交这次拖放。
            drag = new Drag(screen, button, event.getMouseX(), event.getMouseY());
            return;
        }
        if (!Equipment.worn(player).isEmpty() || clicked.container != player.getInventory()) return;
        // 创造模式包装槽的菜单编号不是实际的玩家库存索引。
        int inventoryIndex = clicked.getSlotIndex();
        for (Slot source : player.inventoryMenu.slots) {
            if (source.container != player.getInventory() || source.getSlotIndex() != inventoryIndex
                    || inventoryIndex >= 36) continue;
            request(screen, player, EquipmentTransactions.QUICK_EQUIP, source.index, source.getItem());
            consumePress(event, screen);
            break;
        }
    }

    private static Slot slotAt(AbstractContainerScreen<?> screen, double x, double y) {
        for (Slot slot : screen.getMenu().slots) {
            if (slot.isActive() && ConsoleScreen.hit(x, y, screen.getGuiLeft() + slot.x,
                    screen.getGuiTop() + slot.y, 16, 16)) return slot;
        }
        return null;
    }

    private static void request(AbstractContainerScreen<?> screen, LocalPlayer player, int operation, int slot, ItemStack source) {
        if (pending != null && pending.player() == player) return;
        ItemStack held = screen.getMenu().getCarried().copy();
        pending = new Pending(screen, player, ++serial, held);
        PacketDistributor.sendToServer(new Requests.EquipmentClick(serial, operation, player.isCreative(), slot,
                Equipment.worn(player).copy(), held, source.copy()));
    }

    /** 配对消费按下和抬起，避免原版将界面外的眼镜槽当作丢弃区。 */
    private static void consumePress(ScreenEvent.MouseButtonPressed.Pre event, AbstractContainerScreen<?> screen) {
        if (intercepted != screen) interceptedButtons = 0;
        intercepted = screen;
        interceptedButtons |= 1 << event.getButton();
        event.setCanceled(true);
    }

    public static void release(ScreenEvent.MouseButtonReleased.Pre event) {
        int button = event.getButton();
        if (intercepted == event.getScreen() && (interceptedButtons & (1 << button)) != 0) {
            interceptedButtons &= ~(1 << button);
            if (interceptedButtons == 0) intercepted = null;
            event.setCanceled(true);
            return;
        }
        Drag start = drag;
        if (start == null || start.button() != button || start.screen() != event.getScreen()) return;
        drag = null;
        var player = Minecraft.getInstance().player;
        var screen = start.screen();
        if (player == null || waiting(screen) || !over(screen, event.getMouseX(), event.getMouseY())
                || Math.hypot(start.x() - event.getMouseX(), start.y() - event.getMouseY()) < 3
                || !Equipment.canEquip(screen.getMenu().getCarried())) return;
        request(screen, player, EquipmentTransactions.CURSOR, -1, ItemStack.EMPTY);
        event.setCanceled(true);
    }

    static void receive(Requests.EquipmentReply reply) {
        Pending awaiting = pending;
        var mc = Minecraft.getInstance();
        if (awaiting == null || awaiting.id() != reply.id() || awaiting.player() != mc.player) return;
        pending = null;
        if (!reply.accepted() || !reply.creativeCursor()) return;
        boolean same = mc.screen == awaiting.screen() && mc.player.isCreative()
                && ItemStack.matches(awaiting.screen().getMenu().getCarried(), awaiting.cursor());
        PacketDistributor.sendToServer(new Requests.EquipmentAcknowledgement(reply.id(), same));
        if (same) awaiting.screen().getMenu().setCarried(reply.cursor().copy());
    }

    public static void closing(ScreenEvent.Closing event) {
        if (intercepted == event.getScreen()) {
            intercepted = null;
            interceptedButtons = 0;
        }
        if (drag != null && drag.screen() == event.getScreen()) drag = null;
    }
}
