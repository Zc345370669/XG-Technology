package dev.arglasses.ui;

import dev.arglasses.storage.BackpackMenu;
import dev.arglasses.craft.HoloCraftNetwork;
import dev.arglasses.craft.HoloCraftConfig;
import dev.arglasses.ui.backpack.CraftBookPanel;
import dev.arglasses.warehouse.client.WarehousePanel;
import net.minecraft.client.Minecraft;
import dev.arglasses.ui.backpack.BackpackCanvas;
import dev.arglasses.ui.backpack.BackpackEditor;
import dev.arglasses.ui.backpack.BackpackLayout.Module;
import dev.arglasses.ui.backpack.BackpackLayout.Placement;
import dev.arglasses.ui.backpack.BackpackLayout.Point;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Button;
import java.util.Locale;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.recipebook.RecipeBookComponent;
import net.minecraft.client.gui.screens.recipebook.RecipeUpdateListener;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

/**
 * 【模块关系】服务端 BackpackMenu -> 背包界面 -> BackpackCanvas / 编辑器
 * 使用最近一帧的平面做鼠标反投影。由原版容器发送槽位操作，动画从不改写真正槽位。
 */
public final class BackpackScreen extends AbstractContainerScreen<BackpackMenu> implements RecipeUpdateListener {
    final ProjectedIngredients ingredients=SpaceBackpack.ingredientWindow();
    public boolean ingredientProjectionVisible() { return ingredients.visible(); }
    public boolean ownsIngredientCatalog() { return ingredients.ownsCatalog(); }
    public ItemStack projectedIngredientAt(double x,double y) { return ingredients.itemAt(x,y); }
    private final RecipeBookComponent recipeBook = new RecipeBookComponent();
    private final BackpackCanvas canvas;
    private final CraftBookPanel craftBook;
    private final WarehousePanel warehouse = new WarehousePanel();
    private static final int STORAGE_HEADER = 14;
    private String supplyName="";
    private long craftUnlock;
    private boolean craftAcknowledged;
    private static String requestCraft;
    public static void receiveCraft(HoloCraftNetwork.Reply state) {
        if (Minecraft.getInstance().screen instanceof BackpackScreen screen) screen.craftBook.receive(state);
    }
    static void openCraft(Minecraft mc, String mode) {
        requestCraft = mode;
        SpaceBackpack.requestCraft(mc);
    }
    private final Inventory playerInventory;
    private BackpackEditor editor;
    private Slot pointerSlot;
    private boolean canvasPending;
    private Slot cachedHit;
    private double hitX = Double.NaN, hitY = Double.NaN;
    private boolean swallowRelease;
    private float renderPartial;
    private boolean renderedGeometry;
    private boolean rotatingAvatar,scrollDragging;
    private static java.util.Set<net.minecraft.resources.ResourceLocation> favorites=java.util.Set.of();
    public static java.util.Set<net.minecraft.resources.ResourceLocation> favoriteIds() { return favorites; }

    public ItemStack itemAt(double x, double y) {
        if (!renderedGeometry || craftBook.accepts(x, y)) return ItemStack.EMPTY;
        var slot = slotAt(x, y);
        return slot == null ? ItemStack.EMPTY : slot.getItem();
    }

    public WarehousePanel warehouse() { return warehouse; }
    public String craftNetwork() { return menu.clientCraftNetwork(); }

    private Component craftSupplyLabel() {
        return Component.translatable("storage.arglasses.pages.craft_supply",craftNetwork().isEmpty()
                ? Component.translatable("storage.arglasses.all") : dev.arglasses.warehouse.WarehouseText.label(supplyName));
    }

    public net.minecraft.client.renderer.Rect2i recipeOverlayBounds() {
        return new net.minecraft.client.renderer.Rect2i(width / 9, 8, width - 2 * (width / 9), height - 16);
    }

    public static void receiveFavorites(java.util.Set<net.minecraft.resources.ResourceLocation> next) {favorites=next;}
    private boolean storedSlot(Slot slot) {return slot!=null && slot.index>=9 && slot.index!=45 && slot.index<menu.firstGlassesSlot();}

    private EditBox search;
    private Button category;
    private BackpackCanvas.Filter filter = BackpackCanvas.Filter.ALL;
    private static boolean requestSearch;
    private static WarehousePanel.Page requestWarehouse;

    static void openSearch(net.minecraft.client.Minecraft mc) {
        requestSearch=true;
        SpaceBackpack.requestCraft(mc);
    }

    /** 指令转盘入口：打开同一全息背包，并切到智能仓储标签。 */
    static void openWarehouse(net.minecraft.client.Minecraft mc) {
        openWarehouse(mc,WarehousePanel.Page.STOCK);
    }

    static void openWarehouse(Minecraft mc, WarehousePanel.Page page) {
        requestWarehouse=page;
        SpaceBackpack.requestCraft(mc);
    }

    public BackpackScreen(BackpackMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        playerInventory = inventory;
        canvas = new BackpackCanvas(menu.slots, menu.firstGlassesSlot(), menu.extraSlots());
        craftBook = new CraftBookPanel(menu);
    }

    @Override protected void init() {
        renderedGeometry = false;
        imageWidth = width;
        imageHeight = height;
        super.init();
        recipeBook.init(width, height, minecraft, true, menu);
        recipeBook.updateScreenPosition(width, 0);
        craftBook.setup(minecraft, width, height);
        if (requestCraft != null && craftBook.available()) {
            if (!requestCraft.equals("CRAFT")) craftBook.show(requestCraft.equals("SEARCH"),
                    requestCraft.equals("SEARCH") ? "ALL" : requestCraft);
            requestCraft = null;
        }
        var previous = search == null ? "" : search.getValue();
        boolean shown = requestSearch || search != null && search.visible;
        requestSearch=false;
        search=new EditBox(font,8,28,128,16,Component.translatable("smart.arglasses.bag_search"));
        search.setMaxLength(48);
        search.setValue(previous);
        search.setHint(Component.translatable("smart.arglasses.bag_search"));
        search.setResponder(value -> canvas.filter(value,filter));
        category=Button.builder(categoryName(),b -> {
            var filters=BackpackCanvas.Filter.values();
            filter=filters[(filter.ordinal()+1)%filters.length];
            canvas.filter(search.getValue(),filter);
            b.setMessage(categoryName());
        }).bounds(140,28,88,16).build();
        searchVisible(shown);
        updateScene();
        if (requestWarehouse != null) {
            warehouse.show(requestWarehouse);
            requestWarehouse = null;
        }
    }

    private Component categoryName() {
        return Component.translatable("smart.arglasses.filter."+filter.name().toLowerCase(Locale.ROOT));
    }

    private void searchVisible(boolean visible) {
        search.visible=category.visible=visible;
        search.setFocused(visible);
        if (!visible) {
            filter=BackpackCanvas.Filter.ALL;
            search.setValue("");
            category.setMessage(categoryName());
            canvas.filter("",filter);
        }
    }

    private LayoutSettings.Layout arrangement() {
        return editor == null ? ClientEvents.backpackLayout(SpaceBackpack.third(minecraft)) : editor.layout();
    }

    private void updateScene() {
        hitX = Double.NaN;
        var preferences = ClientEvents.projection();
        canvas.update(arrangement(), editor==null && !recipeBook.isVisible() && !craftBook.open() ? ingredients.canvasWidth(width) : width, height, minecraft, Util.getMillis(), preferences.hotbarSpeed, SpaceBackpack.presentation(minecraft, true));
    }

    @Override public void onClose() { end(false); }

    private void end(boolean toObservation) {
        warehouse.close();
        SpaceBackpack.menuClose(minecraft, toObservation);
        super.onClose();
    }

    @Override protected void containerTick() {
        if (!SpaceBackpack.eligible(minecraft)) {
            onClose();
            return;
        }
        recipeBook.tick();
        craftBook.tick();
        if(editor==null && !isQuickCrafting && !scrollDragging && menu.getCarried().isEmpty()) canvas.refreshFilter();
        if (editor == null && !isQuickCrafting && !recipeBook.isVisible()) {
            canvas.observeResult(menu.getSlot(0).hasItem(), arrangement().autoFlip(), craftPattern(),
                    Util.getMillis(), flipDuration());
        }
    }

    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        boolean debug = ClientEvents.projection().backpackDebug;
        long started = debug ? System.nanoTime() : 0;
        long now = Util.getMillis();
        if (menu.unlockAnimation() && !craftAcknowledged) {
            if (craftUnlock == 0) {
                craftUnlock = now;
                if (HoloCraftConfig.ANIMATE.get()) canvas.craftUpgrade(now);
            }
            if (now - craftUnlock >= 830) {
                craftAcknowledged = true;
                craftBook.acknowledge();
            }
        }
        updateScene();
        renderPartial = partial;
        if (editor!=null || recipeBook.isVisible() || craftBook.open()) ingredients.hide();
        if (recipeBook.isVisible()) {
            renderBackground(g, mouseX, mouseY, partial);
            recipeBook.render(g, mouseX, mouseY, partial);
            recipeBook.renderTooltip(g, 0, 0, mouseX, mouseY);
            return;
        }
        renderedGeometry = true;
        hitX = mouseX;
        hitY = mouseY;
        cachedHit = editor == null ? slotAt(mouseX, mouseY) : null;
        canvas.pointer(cachedHit, mouseX, mouseY, Util.getMillis(), editor == null, !menu.getCarried().isEmpty() || isQuickCrafting);
        cachedHit = editor == null ? slotAt(mouseX, mouseY) : null;
        pointerSlot = cachedHit;
        super.render(g, mouseX, mouseY, partial);
        g.pose().pushPose();
        try {
            g.pose().translate(0, 0, BackpackCanvas.FRONT_Z + 400);
            if (editor == null) {
                g.drawString(font, Component.translatable("screen.arglasses.edit_hint"), 6, height - 10, 0xa8a6e9fa, false);
                if(storedSlot(pointerSlot) && pointerSlot.hasItem() && menu.getCarried().isEmpty()) {
                    boolean saved=dev.arglasses.storage.Favorites.contains(favorites,pointerSlot.getItem());
                    g.drawString(font,Component.translatable(saved?"smart.arglasses.favorite_remove":"smart.arglasses.favorite_add"),
                            6,height-22,saved?0xffffd37e:0xffa8d3dd,false);
                }
                if (storedSlot(pointerSlot) && menu.craftLocks().contains(pointerSlot.index))
                    g.drawString(font, CraftBookPanel.text("locked"), 6, height - 34, 0xffffd37e, false);
                search.render(g,mouseX,mouseY,partial);
                category.render(g,mouseX,mouseY,partial);
                if (!search.isMouseOver(mouseX,mouseY) && !category.isMouseOver(mouseX,mouseY)) renderTooltip(g, mouseX, mouseY);
                if (pointerSlot != null && !pointerSlot.hasItem() && menu.getCarried().isEmpty()) {
                    var joint = dev.arglasses.ui.backpack.EquipmentRig.joint(pointerSlot.index, menu.firstGlassesSlot());
                    if (joint != null) g.renderTooltip(font,
                            Component.translatable("slot.arglasses." + joint.name().toLowerCase(java.util.Locale.ROOT)), mouseX, mouseY);
                }
            } else editor.render(g, font, width, height, canvas);
            if (editor == null) {
                craftBook.render(g, mouseX, mouseY, partial);
                if (!craftBook.open()) ingredients.render(g,minecraft,canvas,mouseX,mouseY);
                if (craftUnlock != 0 && now - craftUnlock < 2650)
                    g.drawCenteredString(font, CraftBookPanel.text("unlocked"), width / 2, 9, 0xff89ffee);
            }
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

    /** 该控件与格子共用屏幕投影，局部坐标只在最终绘制帧上用于输入。 */
    private boolean drawStorage(GuiGraphics g, Placement place) {
        int half = place.width() / 2;
        drawStorageTab(g, 2, half - 2, "personal", !warehouse.open());
        drawStorageTab(g, half + 1, place.width() - 2, "tab_warehouse", warehouse.open());
        if (!warehouse.open()) return false;
        Point at = place.local(hitX, hitY);
        if (storageAt(hitX, hitY) == null) at = new Point(-1, -1);
        g.pose().pushPose();
        try {
            g.pose().translate(0, STORAGE_HEADER, 0);
            g.pose().scale(place.width() / (float) WarehousePanel.WIDTH,
                    (place.height() - STORAGE_HEADER) / (float) WarehousePanel.HEIGHT, 1);
            warehouse.renderLocal(g, (int)Math.floor(at.x() * WarehousePanel.WIDTH / place.width()),
                    (int)Math.floor((at.y() - STORAGE_HEADER) * WarehousePanel.HEIGHT / (place.height() - STORAGE_HEADER)),
                    craftSupplyLabel());
        } finally {
            g.pose().popPose();
        }
        return true;
    }

    private void drawStorageTab(GuiGraphics g, int from, int to, String id, boolean selected) {
        if (to <= from + 4) return;
        g.fill(from, 1, to, 12, selected ? 0x90245261 : 0x56152d38);
        if (selected) g.fill(from, 11, to, 12, 0xb09deef5);
        String label = Component.translatable("storage.arglasses.pages." + id).getString();
        g.drawCenteredString(font, font.plainSubstrByWidth(label, to - from - 4), (from + to) / 2, 3, 0xffdaf9ff);
    }

    private Placement storageAt(double x, double y) {
        if (!renderedGeometry || editor != null || craftBook.accepts(x, y) || canvas.turningCraftAt(x, y)) return null;
        var panel = canvas.panelAt(x, y, false);
        return panel != null && panel.module() == Module.STORAGE ? panel.placement() : null;
    }

    private Slot slotAt(double x, double y) {
        if (ingredients.covers(x,y) || warehouse.open() && storageAt(x, y) != null) return null;
        var slot = canvas.hit(x, y);
        return warehouse.open() && slot != null && dev.arglasses.ui.backpack.BackpackLayout.slotModule(slot.index,
                menu.firstGlassesSlot()) == Module.STORAGE ? null : slot;
    }

    @Override public void removed() {
        ingredients.hide();
        super.removed();
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {
        renderBg(g, partial, mouseX, mouseY);
    }

    @Override protected void renderBg(GuiGraphics g, float partial, int mouseX, int mouseY) { canvasPending = true; }

    private void paintSlot(GuiGraphics graphics, Slot slot) { super.renderSlot(graphics, slot); }

    @Override protected void renderSlot(GuiGraphics g, Slot slot) {
        if (!canvasPending) return;
        canvasPending = false;
        canvas.draw(g, minecraft, this::paintSlot, pointerSlot, null,
                craftBook.available() ? null : () -> recipeBook.renderGhostRecipe(g, 0, 0, false, renderPartial),
                editor == null ? null : editor.selected(), editor != null, dev.arglasses.projection.HologramRenderer.slotBudget(ClientEvents.projection().slotBudget()),
                editor == null ? this::drawStorage : null,
                editor == null && warehouse.open() ? warehouse.skin() : null);
    }

    @Override protected void renderSlotHighlight(GuiGraphics g, Slot slot, int x, int y, float partial) {}

    @Override protected void renderLabels(GuiGraphics g, int x, int y) {
        g.pose().translate(0, 0, BackpackCanvas.FRONT_Z);
    }

    @Override protected boolean isHovering(int x, int y, int w, int h, double mouseX, double mouseY) {
        if (!renderedGeometry || editor != null || recipeBook.isVisible() || craftBook.accepts(mouseX, mouseY)) return false;
        // Render and event paths share the same projected hit map.
        if (hitX != mouseX || hitY != mouseY) {
            hitX = mouseX;
            hitY = mouseY;
            cachedHit = slotAt(mouseX, mouseY);
        }
        return cachedHit != null && cachedHit.x == x && cachedHit.y == y;
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (ingredients.covers(x,y)) {
            // 目录在可操作窗口的前景。拿着物品时禁止目录取物，避免点穿到下方库存。
            if (menu.getCarried().isEmpty() && !isQuickCrafting) ingredients.click(x,y,button);
            if (!isQuickCrafting) swallowRelease=true;
            return true;
        }
        ingredients.defocus();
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
        if (canvas.turningCraftAt(x,y)) { swallowRelease=true; return true; }
        if (craftBook.click(x, y, button, hasShiftDown())) {
            swallowRelease = true;
            return true;
        }
        var storage = storageAt(x, y);
        if (storage != null && !isQuickCrafting) {
            var point = storage.local(x, y);
            if (point.y() < STORAGE_HEADER && button == 0) {
                // 当前光标和合成材料始终属于原菜单。持有物品时保留当前标签。
                if (menu.getCarried().isEmpty()) {
                    if (point.x() < storage.width() * .5f) warehouse.hide();
                    else if (!warehouse.open()) warehouse.show();
                    search.setFocused(false);
                    hitX = Double.NaN;
                }
                swallowRelease = true;
                return true;
            }
            if (warehouse.open()) {
                if (menu.getCarried().isEmpty()) {
                    double localX = point.x() * WarehousePanel.WIDTH / storage.width();
                    double localY = (point.y() - STORAGE_HEADER) * WarehousePanel.HEIGHT / (storage.height() - STORAGE_HEADER);
                    if (warehouse.supplyAt(localX, localY) && button == 0) {
                        if (warehouse.selectedId().isEmpty()) {
                            if (!craftNetwork().isEmpty()) menu.clientCraftNetwork("");
                            else warehouse.show(WarehousePanel.Page.NETWORK);
                        }
                        else {
                            // 固定 UUID，列表排序或成员撤权都不能悄悄切到另一个来源。
                            String id=warehouse.selectedId();
                            menu.clientCraftNetwork(id.equals(craftNetwork()) ? "" : id);
                            supplyName=warehouse.selectedName();
                        }
                    } else {
                        warehouse.mouseClicked(localX, localY, button);
                    }
                }
                swallowRelease = true;
                return true;
            }
        }
        warehouse.blur();
        if (search.visible) {
            boolean focus=search.isMouseOver(x,y);
            search.setFocused(focus);
            if (focus || category.mouseClicked(x,y,button)) {
                if(focus) search.mouseClicked(x,y,button);
                swallowRelease=true;
                return true;
            }
        }
        if(button==0 && !warehouse.open() && !isQuickCrafting && menu.getCarried().isEmpty() && canvas.scrollbar(x,y,false)) {
            scrollDragging=true;
            return true;
        }
        if (button == 1 && menu.getCarried().isEmpty() && slotAt(x, y) == null) {
            var avatar = canvas.panel(Module.AVATAR);
            if (avatar != null && avatar.placement().contains(avatar.placement().local(x, y))) {
                rotatingAvatar = true;
                return true;
            }
        }
        var panel = canvas.panelAt(x, y, false);
        if (panel != null && panel.module() == Module.CRAFTING && menu.getGridWidth() == 3) {
            if (canvas.isFlipping(Util.getMillis())) { swallowRelease = true; return true; }
            if (button == 1 && menu.getCarried().isEmpty()) {
                if (canvas.craftResultFace()) canvas.editCraft(craftPattern(), Util.getMillis(), flipDuration());
                else if (panel.placement().local(x, y).y() < 13 && craftBook.available()) craftBook.toggle();
                else return super.mouseClicked(x, y, button);
                swallowRelease = true;
                return true;
            }
        }
        if (button == 0 && panel != null && panel.module() == Module.CRAFTING && menu.getGridWidth() != 3) {
            var place = panel.placement();
            var local = place.local(x, y);
            if (local.y() < 13 && local.x() >= place.width() - 36) {
                if (!isQuickCrafting && !canvas.isFlipping(Util.getMillis())) {
                    if (local.x() >= place.width() - 19) {
                        // 2×2 与 3×3 共用同一个 CraftFlip 控制器；尺寸只影响投影中心与范围。
                        flip();
                    } else if (craftBook.available()) craftBook.toggle();
                    else recipeBook.toggleVisibility();
                }
                swallowRelease = true;
                return true;
            }
        }
        if (button == 0 || button == 1) canvas.press(slotAt(x, y), Util.getMillis());
        return super.mouseClicked(x, y, button);
    }

    @Override public boolean mouseReleased(double x, double y, int button) {
        if (ingredients.release(button)) { swallowRelease=false; return true; }
        if(scrollDragging && button==0) {
            scrollDragging=false;
            return true;
        }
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
        if (ingredients.drag(dx,dy,button)) return true;
        if(scrollDragging && button==0) return canvas.scrollbar(x,y,true);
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
        if (ingredients.scroll(x,y,vertical)) return true;
        if (editor != null) {
            editor.wheel(vertical, hasShiftDown(), hasControlDown(), hasAltDown());
            return true;
        }
        if (recipeBook.isVisible()) return false;
        if (craftBook.scroll(x, y, vertical)) return true;
        if (!renderedGeometry) return true;
        var panel = canvas.panelAt(x, y, false);
        if (panel != null && panel.module() == Module.STORAGE) {
            if (!isQuickCrafting) {
                if (warehouse.open()) return warehouse.mouseScrolled(vertical);
                canvas.scroll(vertical);
            }
            return true;
        }
        if (panel != null && panel.module() == Module.HOTBAR && menu.getCarried().isEmpty() && vertical != 0) {
            playerInventory.selected = Math.floorMod(playerInventory.selected - (int)Math.signum(vertical), 9);
            return true;
        }
        return super.mouseScrolled(x, y, horizontal, vertical);
    }

    // 仅供真实窗口输入验收使用，输出已渲染投影中的标签中心。
    Point captureStorageTab() {
        var panel = canvas.panel(Module.STORAGE);
        return panel == null ? null : panel.placement().screen(panel.placement().width() * .75, 7);
    }

    java.util.List<Point> captureCompanionPanels() {
        return java.util.stream.Stream.of(Module.AVATAR, Module.EQUIPMENT, Module.CRAFTING)
                .map(canvas::panel).map(panel -> panel.placement().screen(0, 0)).toList();
    }

    float captureCraftTurn() { return canvas.craftTurn(); }

    boolean captureTakeCraftResult() {
        if (!canvas.craftResultFace()) return false;
        var crafting=canvas.panel(Module.CRAFTING);
        if (crafting==null) return false;
        var position=crafting.placement().screen(crafting.placement().width()*.5,crafting.placement().height()*.5);
        Slot hit=canvas.hit(position.x(),position.y());
        if (hit==null || hit.index!=0) return false;
        slotClicked(hit,0,0,ClickType.QUICK_MOVE);
        return true;
    }

    private long craftPattern() {
        long signature = 1;
        for (int index = 0; index < menu.getGridWidth() * menu.getGridHeight(); ++index) {
            ItemStack stack = menu.getSlot(menu.craftSlot(index)).getItem();
            signature = 31 * signature + ItemStack.hashItemAndComponents(stack);
            signature = 31 * signature + stack.getCount();
        }
        return signature;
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
        if (!SpaceBackpack.altKey(key) && ingredients.key(key)) return true;
        if (SpaceBackpack.altKey(key)) {
            if (SpaceBackpack.altPressed()) end(true);
            return true;
        }
        if (recipeBook.isVisible()) {
            if (key == GLFW.GLFW_KEY_ESCAPE) recipeBook.toggleVisibility();
            else recipeBook.keyPressed(key, scan, mods);
            return true;
        }
        if (warehouse.capturesTextInput() && warehouse.keyPressed(key, scan, mods)) return true;
        if (minecraft.options.keyInventory.matches(key, scan)) {
            onClose();
            return true;
        }
        if (warehouse.open() && warehouse.keyPressed(key, scan, mods)) return true;
        if (craftBook.key(key, scan, mods)) return true;
        if (key==GLFW.GLFW_KEY_F && hasControlDown() && !isQuickCrafting && menu.getCarried().isEmpty()) {
            searchVisible(!search.visible);
            return true;
        }
        if (search.visible && search.isFocused()) {
            if (key==GLFW.GLFW_KEY_ESCAPE) searchVisible(false);
            else search.keyPressed(key,scan,mods);
            return true;
        }
        if(key==GLFW.GLFW_KEY_P && hasControlDown()) {
            if (hasShiftDown()) {
                if (craftBook.available() && storedSlot(pointerSlot) && !isQuickCrafting && menu.getCarried().isEmpty()) {
                    int slot = pointerSlot.index;
                    dev.arglasses.ui.backpack.CraftClient.request(menu, HoloCraftNetwork.Action.LOCK_SLOT,
                            HoloCraftNetwork.NONE, menu.craftLocks().contains(slot) ? -slot : slot);
                }
                return true;
            }
            if(storedSlot(pointerSlot) && pointerSlot.hasItem() && !isQuickCrafting && !scrollDragging && menu.getCarried().isEmpty()) {
                var item=pointerSlot.getItem();
                var change=new dev.arglasses.storage.Favorites.Change(menu.containerId,pointerSlot.index,
                        dev.arglasses.storage.Favorites.itemId(item),!dev.arglasses.storage.Favorites.contains(favorites,item));
                net.neoforged.neoforge.network.PacketDistributor.sendToServer(change);
            }
            return true;
        }
        if (minecraft.options.keyTogglePerspective.matches(key, scan)) {
            minecraft.options.setCameraType(minecraft.options.getCameraType().cycle());
            renderedGeometry = false;
            return true;
        }
        if ((mods & GLFW.GLFW_MOD_CONTROL) != 0 && key == GLFW.GLFW_KEY_H) {
            if (!isQuickCrafting && menu.getCarried().isEmpty()) {
                searchVisible(false);
                editor = new BackpackEditor(arrangement());
            }
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override public boolean charTyped(char ch, int modifiers) {
        if (ingredients.type(ch)) return true;
        if (warehouse.open() && warehouse.charTyped(ch, modifiers)) return true;
        if (recipeBook.isVisible()) return recipeBook.charTyped(ch, modifiers);
        if (craftBook.type(ch, modifiers)) return true;
        if (search.visible && search.isFocused()) return search.charTyped(ch,modifiers);
        return super.charTyped(ch, modifiers);
    }

    @Override protected boolean hasClickedOutside(double x, double y, int left, int top, int button) {
        // Gaps between modules are neutral so a moving card cannot turn a release into a drop.
        return false;
    }

    @Override protected void slotClicked(Slot slot, int index, int button, ClickType type) {
        if (editor != null || recipeBook.isVisible() || (index == 0 || menu.craftInput(index)) && canvas.isFlipping(Util.getMillis())) return;
        super.slotClicked(slot, index, button, type);
        if (!craftBook.available() && index >= 0 && index < BackpackMenu.VANILLA_SLOTS) recipeBook.slotClicked(slot);
    }

    @Override public void recipesUpdated() {
        recipeBook.recipesUpdated();
        craftBook.recipesUpdated();
    }
    @Override public RecipeBookComponent getRecipeBookComponent() { return recipeBook; }
}
