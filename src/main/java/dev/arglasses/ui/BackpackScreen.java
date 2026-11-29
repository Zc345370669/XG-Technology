package dev.arglasses.ui;

import dev.arglasses.storage.BackpackMenu;
import dev.arglasses.ui.backpack.BackpackCanvas;
import dev.arglasses.ui.backpack.BackpackEditor;
import dev.arglasses.ui.backpack.BackpackLayout.Module;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.recipebook.RecipeBookComponent;
import net.minecraft.client.gui.screens.recipebook.RecipeUpdateListener;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import org.lwjgl.glfw.GLFW;

/**
 * 【模块关系】服务端 BackpackMenu -> 背包界面 -> BackpackCanvas / 编辑器
 * 使用最近一帧的平面做鼠标反投影。由原版容器发送槽位操作，动画从不改写真正槽位。
 */
public final class BackpackScreen extends AbstractContainerScreen<BackpackMenu> implements RecipeUpdateListener {
    private final RecipeBookComponent recipeBook = new RecipeBookComponent();
    private final BackpackCanvas canvas;
    private final Inventory playerInventory;
    private BackpackEditor editor;
    private Slot pointerSlot;
    private boolean canvasPending;
    private Slot cachedHit;
    private double hitX = Double.NaN, hitY = Double.NaN;
    private boolean swallowRelease;
    private float renderPartial;
    private boolean renderedGeometry;
    private boolean rotatingAvatar;

    public BackpackScreen(BackpackMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        playerInventory = inventory;
        canvas = new BackpackCanvas(menu.slots, menu.firstGlassesSlot(), menu.extraSlots());
    }

    @Override protected void init() {
        renderedGeometry = false;
        imageWidth = width;
        imageHeight = height;
        super.init();
        recipeBook.init(width, height, minecraft, true, menu);
        recipeBook.updateScreenPosition(width, 0);
        updateScene();
    }

    private LayoutSettings.Layout arrangement() {
        return editor == null ? ClientEvents.backpackLayout(SpaceBackpack.third(minecraft)) : editor.layout();
    }

    private void updateScene() {
        hitX = Double.NaN;
        var preferences = ClientEvents.projection();
        canvas.update(arrangement(), width, height, minecraft, Util.getMillis(), preferences.hotbarSpeed, SpaceBackpack.presentation(minecraft, true));
    }

    @Override public void onClose() { end(false); }

    private void end(boolean toObservation) {
        SpaceBackpack.menuClose(minecraft, toObservation);
        super.onClose();
    }

    @Override protected void containerTick() {
        if (!SpaceBackpack.eligible(minecraft)) {
            onClose();
            return;
        }
        recipeBook.tick();
        if (editor == null && !isQuickCrafting && !recipeBook.isVisible()) {
            canvas.observeResult(menu.getSlot(0).hasItem(), arrangement().autoFlip(), Util.getMillis(),
                    flipDuration());
        }
    }

    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        boolean debug = ClientEvents.projection().backpackDebug;
        long started = debug ? System.nanoTime() : 0;
        updateScene();
        renderPartial = partial;
        if (recipeBook.isVisible()) {
            renderBackground(g, mouseX, mouseY, partial);
            recipeBook.render(g, mouseX, mouseY, partial);
            recipeBook.renderTooltip(g, 0, 0, mouseX, mouseY);
            return;
        }
        renderedGeometry = true;
        hitX = mouseX;
        hitY = mouseY;
        cachedHit = editor == null ? canvas.hit(mouseX, mouseY) : null;
        canvas.pointer(cachedHit, mouseX, mouseY, Util.getMillis(), editor == null, !menu.getCarried().isEmpty() || isQuickCrafting);
        cachedHit = editor == null ? canvas.hit(mouseX, mouseY) : null;
        pointerSlot = cachedHit;
        super.render(g, mouseX, mouseY, partial);
        g.pose().pushPose();
        try {
            g.pose().translate(0, 0, BackpackCanvas.FRONT_Z + 400);
            if (editor == null) {
                g.drawString(font, Component.translatable("screen.arglasses.edit_hint"), 6, height - 10, 0xa8a6e9fa, false);
                renderTooltip(g, mouseX, mouseY);
                if (pointerSlot != null && !pointerSlot.hasItem() && menu.getCarried().isEmpty()) {
                    var joint = dev.arglasses.ui.backpack.EquipmentRig.joint(pointerSlot.index, menu.firstGlassesSlot());
                    if (joint != null) g.renderTooltip(font,
                            Component.translatable("slot.arglasses." + joint.name().toLowerCase(java.util.Locale.ROOT)), mouseX, mouseY);
                }
            } else editor.render(g, font, width, height, canvas);
            if (debug) {
                long trial = (System.nanoTime() - started) / 1000;
                String sample = canvas.visibleCells() + " slots · " + trial + " µs CPU";
                g.drawString(font, sample, Math.max(4, width - font.width(sample) - 5), height - 24, 0xffbbf7ff, true);
            }
            g.flush();
        } finally {
            g.pose().popPose();
        }
    }

    @Override public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {
        renderBg(g, partial, mouseX, mouseY);
    }

    @Override protected void renderBg(GuiGraphics g, float partial, int mouseX, int mouseY) { canvasPending = true; }

    private void paintSlot(GuiGraphics graphics, Slot slot) { super.renderSlot(graphics, slot); }

    @Override protected void renderSlot(GuiGraphics g, Slot slot) {
        if (!canvasPending) return;
        canvasPending = false;
        canvas.draw(g, minecraft, this::paintSlot, pointerSlot, null,
                () -> recipeBook.renderGhostRecipe(g, 0, 0, false, renderPartial),
                editor == null ? null : editor.selected(), editor != null, dev.arglasses.projection.HologramRenderer.slotBudget(ClientEvents.projection().slotBudget()));
    }

    @Override protected void renderSlotHighlight(GuiGraphics g, Slot slot, int x, int y, float partial) {}

    @Override protected void renderLabels(GuiGraphics g, int x, int y) {
        g.pose().translate(0, 0, BackpackCanvas.FRONT_Z);
    }

    @Override protected boolean isHovering(int x, int y, int w, int h, double mouseX, double mouseY) {
        if (!renderedGeometry || editor != null || recipeBook.isVisible()) return false;
        // Render and event paths share the same projected hit map.
        if (hitX != mouseX || hitY != mouseY) {
            hitX = mouseX;
            hitY = mouseY;
            cachedHit = canvas.hit(mouseX, mouseY);
        }
        return cachedHit != null && cachedHit.x == x && cachedHit.y == y;
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        // 鼠标事件不得推进动画。只使用用户已经看到的那一帧。
        if (editor != null) {
            if (button == 0) {
                var action = editor.button(x, y, width, height);
                if (action == BackpackEditor.Control.SAVE) {
                    if (ClientEvents.saveBackpack(editor.layout(), SpaceBackpack.third(minecraft))) editor = null;
                } else if (action == BackpackEditor.Control.CANCEL) editor = null;
                else if (action == null) editor.press(canvas, x, y);
                else editor.apply(action);
            }
            swallowRelease = true;
            return true;
        }
        if (recipeBook.isVisible()) {
            recipeBook.mouseClicked(x, y, button);
            swallowRelease = true;
            return true;
        }
        if (!renderedGeometry) return true;
        if (button == 1 && menu.getCarried().isEmpty() && canvas.hit(x, y) == null) {
            var avatar = canvas.panel(Module.AVATAR);
            if (avatar != null && avatar.placement().contains(avatar.placement().local(x, y))) {
                rotatingAvatar = true;
                return true;
            }
        }
        var panel = canvas.panelAt(x, y, false);
        if (button == 0 && panel != null && panel.module() == Module.CRAFTING) {
            var place = panel.placement();
            var local = place.local(x, y);
            if (local.y() < 13 && local.x() >= place.width() - 36) {
                if (!isQuickCrafting && !canvas.isFlipping(Util.getMillis())) {
                    if (local.x() >= place.width() - 19) flip();
                    else recipeBook.toggleVisibility();
                }
                swallowRelease = true;
                return true;
            }
        }
        if (button == 0 || button == 1) canvas.press(canvas.hit(x, y), Util.getMillis());
        return super.mouseClicked(x, y, button);
    }

    @Override public boolean mouseReleased(double x, double y, int button) {
        if (rotatingAvatar && button == 1) {
            rotatingAvatar = false;
            return true;
        }
        if (editor != null) editor.release();
        if (swallowRelease || !renderedGeometry || editor != null || recipeBook.isVisible()) {
            swallowRelease = false;
            return true;
        }
        return super.mouseReleased(x, y, button);
    }

    @Override public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (rotatingAvatar && button == 1) {
            canvas.rotateAvatar(dx, dy);
            return true;
        }
        if (editor != null) {
            if (button == 0) editor.drag(x, y, width, height);
            return true;
        }
        if (swallowRelease || recipeBook.isVisible()) return true;
        return super.mouseDragged(x, y, button, dx, dy);
    }

    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (editor != null) {
            editor.wheel(vertical, hasShiftDown(), hasControlDown(), hasAltDown());
            return true;
        }
        if (recipeBook.isVisible()) return false;
        if (!renderedGeometry) return true;
        var panel = canvas.panelAt(x, y, false);
        if (panel != null && panel.module() == Module.STORAGE) {
            if (!isQuickCrafting) canvas.scroll(vertical);
            return true;
        }
        if (panel != null && panel.module() == Module.HOTBAR && menu.getCarried().isEmpty() && vertical != 0) {
            playerInventory.selected = Math.floorMod(playerInventory.selected - (int)Math.signum(vertical), 9);
            return true;
        }
        return super.mouseScrolled(x, y, horizontal, vertical);
    }

    private int flipDuration() {
        var settings = ClientEvents.projection();
        return Math.round(settings.craftFlipMillis / settings.themeSpeed);
    }

    private void flip() { canvas.flip(Util.getMillis(), flipDuration()); }

    @Override public boolean keyPressed(int key, int scan, int mods) {
        if (editor != null) {
            if (key == GLFW.GLFW_KEY_ESCAPE) editor = null;
            else if (key == GLFW.GLFW_KEY_ENTER && ClientEvents.saveBackpack(editor.layout(), SpaceBackpack.third(minecraft))) editor = null;
            else if (hasControlDown() && key == GLFW.GLFW_KEY_I) {
                var imported = ClientEvents.exchangeBackpack(null, SpaceBackpack.third(minecraft));
                if (imported != null) editor.importLayout(imported);
            } else if (hasControlDown() && key == GLFW.GLFW_KEY_E) {
                ClientEvents.exchangeBackpack(editor.layout(), SpaceBackpack.third(minecraft));
            } else if (hasControlDown() && key == GLFW.GLFW_KEY_Z) editor.history(false);
            else if (hasControlDown() && key == GLFW.GLFW_KEY_Y) editor.history(true);
            else if (key == GLFW.GLFW_KEY_LEFT) editor.move(-1, 0);
            else if (key == GLFW.GLFW_KEY_RIGHT) editor.move(1, 0);
            else if (key == GLFW.GLFW_KEY_UP) editor.move(0, -1);
            else if (key == GLFW.GLFW_KEY_DOWN) editor.move(0, 1);
            return true;
        }
        if (SpaceBackpack.altKey(key)) {
            if (SpaceBackpack.altPressed()) end(true);
            return true;
        }
        if (recipeBook.isVisible()) {
            if (key == GLFW.GLFW_KEY_ESCAPE) recipeBook.toggleVisibility();
            else recipeBook.keyPressed(key, scan, mods);
            return true;
        }
        if (minecraft.options.keyTogglePerspective.matches(key, scan)) {
            minecraft.options.setCameraType(minecraft.options.getCameraType().cycle());
            renderedGeometry = false;
            return true;
        }
        if ((mods & GLFW.GLFW_MOD_CONTROL) != 0 && key == GLFW.GLFW_KEY_H) {
            if (!isQuickCrafting && menu.getCarried().isEmpty()) editor = new BackpackEditor(arrangement());
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override public boolean charTyped(char ch, int modifiers) {
        return recipeBook.isVisible() ? recipeBook.charTyped(ch, modifiers) : super.charTyped(ch, modifiers);
    }

    @Override protected boolean hasClickedOutside(double x, double y, int left, int top, int button) {
        // Gaps between modules are neutral so a moving card cannot turn a release into a drop.
        return false;
    }

    @Override protected void slotClicked(Slot slot, int index, int button, ClickType type) {
        if (editor != null || recipeBook.isVisible() || index >= 0 && index < 5 && canvas.isFlipping(Util.getMillis())) return;
        super.slotClicked(slot, index, button, type);
        if (index >= 0 && index < BackpackMenu.VANILLA_SLOTS) recipeBook.slotClicked(slot);
    }

    @Override public void recipesUpdated() { recipeBook.recipesUpdated(); }
    @Override public RecipeBookComponent getRecipeBookComponent() { return recipeBook; }
}
