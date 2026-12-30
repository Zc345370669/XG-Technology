package dev.arglasses.ui;

import dev.arglasses.combat.CombatOverlay;
import dev.arglasses.hotbar.HologramHotbar;
import dev.arglasses.projection.HologramRenderer;
import dev.arglasses.projection.HologramRenderer.Panel;
import dev.arglasses.scan.TargetScanner;
import dev.arglasses.storage.BackpackMenu;
import dev.arglasses.ui.backpack.BackpackCanvas;
import dev.arglasses.ui.backpack.BackpackLayout;
import dev.arglasses.ui.LayoutSettings.Element;
import dev.arglasses.ui.LayoutSettings.Layout;
import dev.arglasses.ui.LayoutSettings.Preset;
import dev.arglasses.ui.LayoutSettings.Transform;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.EnumSet;
import java.util.Comparator;
import java.io.IOException;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.lwjgl.glfw.GLFW;

public final class LayoutEditor extends ConsoleScreen {
    private static final String[] PROPERTIES = {"depth", "yaw", "scale", "opacity", "arc", "pitch", "roll", "perspective", "background", "border", "glow", "scan", "red", "green", "blue", "thickness", "parallax", "animation_strength", "panel_width", "panel_height"};
    private static final float[] STEPS = {4, 5, 0.05f, 0.05f, 0.25f, 5, 5, 0.1f, 0.1f, 0.1f, 0.1f, 0.1f, 8, 8, 8, .15f, .1f, .1f, 18, 18};
    private final Deque<Layout> undo = new ArrayDeque<>();
    private final Deque<Layout> redo = new ArrayDeque<>();
    private Layout layout;
    private BackpackCanvas backpackPreview;
    private int page;
    private boolean hexEntry;
    private String hex = "";
    private Element element = Element.SLOT;
    private final EnumSet<Element> selection = EnumSet.of(Element.SLOT);
    private String notice = "";
    private Transform copied;
    private boolean showAll;
    private enum View { PLANE, FRONT, THREE_D }
    private View view = View.THREE_D;
    private boolean dragging;
    private boolean dragRecorded;
    private double dragX;
    private double dragY;
    private Layout dragStart;
    private int state;
    private long unlockedAt = -1;
    private static final dev.arglasses.display.AmmoMotion STATIC_AMMO = new dev.arglasses.display.AmmoMotion();
    private final ItemStack previewItem = new ItemStack(Items.GRASS_BLOCK, 64);

    public LayoutEditor(Layout layout) { this(layout, null); }

    public LayoutEditor(Layout layout, BackpackMenu menu) {
        super("screen.arglasses.editor");
        this.layout = layout;
        if (menu == null) return;
        backpackPreview = new BackpackCanvas(menu.slots, menu.firstGlassesSlot(), menu.extraSlots());
        category = 3;
        element = Element.STORAGE;
        selection.clear();
        selection.add(element);
        showAll = true;
    }

    private int category;
    private static final Element[] ALL = Element.values();
    private static final Element[][] TREE = {
            {Element.HOTBAR, Element.SLOT, Element.NAVIGATION, Element.CROSSHAIR, Element.RECON_CAMERA},
            {Element.HEALTH, Element.ARMOR, Element.FOOD, Element.XP, Element.AIR, Element.EFFECTS},
            {Element.SCANNER, Element.MOB_BARS, Element.BOSS, Element.DAMAGE, Element.TACTICAL, Element.KILL, Element.WARNING},
            {Element.STORAGE, Element.AVATAR, Element.EQUIPMENT, Element.CRAFTING, Element.BAG_HOTBAR, Element.BAG_EFFECTS, Element.JEI},
            {Element.BALLISTIC, Element.LEAD, Element.ARTILLERY, Element.FLIGHT_TIME, Element.DROP_DISTANCE, Element.AMMO, Element.WEAPON_PANEL, Element.WEAPON_HEAT, Element.WEAPON_CHARGE, Element.FLIGHT_INSTRUMENTS},
            {Element.SCANNER, Element.SCAN_PULSE, Element.SCAN_OUTLINE},
            {Element.GEAR_HEAD, Element.GEAR_CHEST, Element.GEAR_LEGS, Element.GEAR_FEET, Element.GEAR_HAND}
    };
    private static final String[] CATEGORIES = {"inventory_group", "vitals_group", "combat_group", "backpack_group", "aim_group", "scan_group", "gear_group"};
    private record Row(Component text, int header, Element child, Preset preset) {}
    private final java.util.List<Row> navigation = new java.util.ArrayList<>();
    private int sidebar, scroll;
    private boolean thumbDrag;
    private double grab;
    private static final int LINE = 12;
    private int visibleRows() { return Math.max(1,(panelHeight-43)/LINE); }
    private int limit() { return Math.max(0,navigation.size()-visibleRows()); }
    private int track() { return visibleRows()*LINE; }
    private int thumb() { return track()*visibleRows()/Math.max(visibleRows(),navigation.size()); }
    private int thumbY() { return 19+(limit()==0 ? 0 : (track()-thumb())*scroll/limit()); }
    private void scrub(double y) { scroll=Math.clamp((int)Math.round((y-19-grab)*limit()/Math.max(1,track()-thumb())),0,limit()); }
    @Override protected void init() { super.init(); rebuildRows(); }

    /** 按当前语言与子项缩进测量左栏。绘制、滚动与命中共享同一行列表。 */
    private void rebuildRows() {
        int measured=72;
        navigation.clear();
        for (int i=0;i<TREE.length;i++) {
            var label=Component.translatable("layout.arglasses."+CATEGORIES[i]);
            measured=Math.max(measured,font.width(label)+22);
            navigation.add(new Row(Component.literal(i==category ? "− " : "+ ").append(label),i,null,null));
            for (var child:TREE[i]) {
                var title=Component.translatable("layout.arglasses."+child.name().toLowerCase(Locale.ROOT));
                measured=Math.max(measured,font.width(title)+30);
                if (i==category) navigation.add(new Row(title,-1,child,null));
            }
        }
        for (var preset:Preset.values()) navigation.add(new Row(Component.translatable("preset.arglasses."+preset.name().toLowerCase(Locale.ROOT)),-1,null,preset));
        navigation.add(new Row(Component.translatable("layout.arglasses.projection"),-1,null,null));
        sidebar=Math.min(measured,panelWidth/3);
        scroll=Math.clamp(scroll,0,limit());
    }

    @Override public boolean mouseScrolled(double x,double y,double horizontal,double vertical) {
        if (vertical==0 || !hit(x-left,y-top,2,19,sidebar-2,track())) return false;
        scroll=Math.clamp(scroll+(vertical<0 ? 1 : -1),0,limit());
        return true;
    }
    private int propertiesX() { return panelWidth - 89; }
    private int canvasX() { return (sidebar + 1 + propertiesX()) / 2; }
    private int canvasY() { return (18 + panelHeight - 22) / 2; }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        console(g);
        int right = propertiesX();
        g.fill(left + sidebar, top + 18, left + sidebar + 1, top + panelHeight - 21, 0xff204962);
        g.fill(left + right, top + 18, left + right + 1, top + panelHeight - 21, 0xff204962);
        for (int i=scroll;i<Math.min(navigation.size(),scroll+visibleRows());i++) {
            var row=navigation.get(i);
            int y=20+(i-scroll)*LINE, indent=row.child==null ? 5 : 14;
            boolean selected=row.child!=null && selection.contains(row.child);
            if (selected) g.fill(left+3,top+y-1,left+sidebar-5,top+y+10,0x88306379);
            var label=row.text;
            if (row.child!=null && layout.group(row.child)>0) label=label.copy().append(" · "+layout.group(row.child));
            fittedText(g,label,indent,y,sidebar-indent-6,selected || row.child==null ? TEXT : MUTED);
        }
        if (limit()>0) g.fill(left+sidebar-4,top+thumbY(),left+sidebar-1,top+thumbY()+thumb(),TEXT);
        Transform t = layout.get(element);
        int rows = rows();
        for (int i = 0; i < rows; i++) {
            int property = page * 5 + i;
            int y = 24 + i * 13;
            fittedText(g, Component.translatable(element == Element.JEI && property == 4 ? "layout.arglasses.jei.cell" : "property.arglasses." + PROPERTIES[property]), right + 4, y, 39, MUTED);
            String number = property >= 18 ? Integer.toString(property == 18 ? jeiSize().width() : jeiSize().height())
                    : property >= 12 && property <= 14 ? Integer.toString(Math.round(t.property(property)))
                    : String.format(Locale.ROOT, "%.1f", t.property(property));
            if (editable(property)) text(g, Component.literal(number), right + 45, y, TEXT);
            if (editable(property)) text(g, Component.literal("− +"), right + 69, y, t.locked() ? MUTED : TEXT);
        }
        text(g, Component.translatable("layout.arglasses.page", page + 1, Math.ceilDiv(PROPERTIES.length,5)), right + 4, 91, TEXT);
        text(g, element.worldScan() ? Component.translatable("layout.arglasses.world_effect")
                : Component.translatable("layout.arglasses.position", Math.round(t.x()), Math.round(t.y())), right + 4, 104, MUTED);
        text(g, Component.translatable(t.visible() ? "layout.arglasses.hide" : "layout.arglasses.show"), right + 4, 117, TEXT);
        text(g, Component.translatable(t.locked() ? "layout.arglasses.unlock" : "layout.arglasses.lock"), right + 4, 130, TEXT);
        text(g, Component.translatable("layout.arglasses.reset"), right + 4, 143, TEXT);
        String displayHex = hexEntry ? hex + "_" : String.format(Locale.ROOT, "%06X", t.color());
        text(g, Component.literal("#" + displayHex), right + 4, 156, hexEntry ? TEXT : 0xff000000 | t.color());
        if (element == Element.SLOT) {
            text(g, Component.translatable("state.arglasses." + state), right + 4, 169, TEXT);
        } else if (element == Element.EQUIPMENT) {
            text(g, Component.translatable(layout.equipmentBound() ? "layout.arglasses.bound" : "layout.arglasses.unbound"),
                    right + 4, 169, TEXT);
        } else {
            text(g, Component.translatable(t.animated() ? "layout.arglasses.animated" : "layout.arglasses.still"),
                    right + 4, 169, TEXT);
        }
        text(g, Component.translatable(layout.snap() ? "layout.arglasses.snap_on" : "layout.arglasses.snap_off"), 6, panelHeight - 14, TEXT);
        text(g, Component.translatable("layout.arglasses.undo"), 82, panelHeight - 14, TEXT);
        text(g, Component.translatable("layout.arglasses.redo"), 134, panelHeight - 14, TEXT);
        text(g, Component.translatable("layout.arglasses.save"), panelWidth - 49, panelHeight - 14, TEXT);
        fittedText(g, Component.translatable("layout.arglasses.layer", layout.layer(element)), right + 4, 181, 43, TEXT);
        fittedText(g, Component.translatable(showAll ? "layout.arglasses.preview_all" : "layout.arglasses.preview_selected"),
                sidebar + 4, 21, right-sidebar-76, TEXT);
        fittedText(g, Component.translatable("layout.arglasses.view."+view.name().toLowerCase(Locale.ROOT)),
                right-69,21,64,0xffa4e8ff);
        if (element == Element.WEAPON_PANEL || HologramModuleScreen.supports(element) || dev.arglasses.display.HudModule.of(element) != null || BackpackLayout.Module.of(element) == BackpackLayout.Module.EQUIPMENT)
            text(g, Component.literal("Ctrl+M"), right + 48, 181, MUTED);
        if (!notice.isEmpty()) text(g, Component.translatable(notice), sidebar + 4, panelHeight - 26, TEXT);
        drawCanvas(g);
        if (hit(mouseX-left,mouseY-top,right+3,141,84,13))
            g.renderTooltip(font,Component.translatable("layout.arglasses.reset_window_hint"),mouseX,mouseY);
    }

    /** 用同一套模块默认值恢复窗口，同时保留各项 HUD 功能开关和科技数据。 */
    private static Layout resetWindows(Layout current) {
        for (Element entry : ALL) {
            if (BackpackLayout.Module.of(entry)!=null || entry==Element.JEI || entry==Element.RECON_CAMERA)
                current=current.reset(entry);
        }
        return current;
    }

    private void confirmWindowReset() {
        minecraft.setScreen(new net.minecraft.client.gui.screens.ConfirmScreen(confirmed -> {
            if (confirmed) {
                var config=dev.arglasses.core.config.FusionConfig.CLIENT;
                var next=resetWindows(layout);
                boolean first=ClientEvents.save(next);
                boolean third=ClientEvents.saveBackpack(resetWindows(ClientEvents.backpackLayout(true)),true);
                if (first && third) {
                    resetWindowPositions();
                    config.save();
                    change(next);
                    notice="layout.arglasses.reset_window_ok";
                } else {
                    if (first) change(next);
                    notice="layout.arglasses.reset_window_error";
                }
            }
            minecraft.setScreen(this);
        },Component.translatable("layout.arglasses.reset_window_title"),
                Component.translatable("layout.arglasses.reset_window_desc")));
    }

    private static void resetWindowPositions() {
        var geometry=java.util.List.of(
                dev.arglasses.core.config.FusionConfig.MAP_WINDOW_X,dev.arglasses.core.config.FusionConfig.MAP_WINDOW_Y,
                dev.arglasses.core.config.FusionConfig.MAP_WINDOW_WIDTH,dev.arglasses.core.config.FusionConfig.MAP_WINDOW_HEIGHT,
                dev.arglasses.core.config.FusionConfig.MAP_INSET_X,dev.arglasses.core.config.FusionConfig.MAP_INSET_Y,
                dev.arglasses.core.config.FusionConfig.MAP_INSET_SCALE,dev.arglasses.core.config.FusionConfig.TECH_WINDOW_X,
                dev.arglasses.core.config.FusionConfig.TECH_WINDOW_Y,dev.arglasses.core.config.FusionConfig.TECH_WINDOW_SCALE);
        geometry.forEach(value -> value.set(value.getDefault()));
    }

    private LayoutSettings.Size jeiSize() {
        var window=minecraft.getWindow();
        return layout.sizes().getOrDefault(Element.JEI,
                new LayoutSettings.Size(IngredientGrid.widthFor(window.getGuiScaledWidth(),ProjectedIngredients.large(minecraft)),
                        IngredientGrid.heightFor(window.getGuiScaledHeight(),ProjectedIngredients.large(minecraft))));
    }

    private boolean editable(int property) {
        if (property >= 18) return element == Element.JEI;
        if (element.worldScan()) return property == 3 || property == 10 && element == Element.SCAN_PULSE || property >= 12 && property <= 14;
        if (element.gear()) return false;
        var module = BackpackLayout.Module.of(element);
        if (property == 4) return element == Element.HOTBAR || element == Element.JEI;
        if (element == Element.DAMAGE || element == Element.BALLISTIC) return property != 10 && property != 11 && property != 9;
        return true;
    }

    private int rows() { return Math.min(5, PROPERTIES.length - page * 5); }

    private void drawCanvas(GuiGraphics g) {
        int x0 = left + sidebar + 2;
        int x1 = left + propertiesX();
        int y0 = top + 34;
        int y1 = top + panelHeight - 21;
        for (int x = x0; x < x1; x += 8) g.fill(x, y0, x + 1, y1, 0x55245770);
        for (int y = y0; y < y1; y += 8) g.fill(x0, y, x1, y + 1, 0x55245770);
        g.enableScissor(x0, y0, x1, y1);
        try {
            int centerX = left + canvasX(), centerY = top + canvasY();
            g.fill(centerX, y0, centerX + 1, y1, 0x8664d9ed);
            g.fill(x0, centerY, x1, centerY + 1, 0x8664d9ed);
            // X/Y 原点和斜向 Z 轴仅作空间参考，不参与点击命中。
            HologramRenderer.stroke(g, centerX, centerY, centerX + 19, centerY - 14, .7f, 0x999de9a7, 0);
            g.drawString(font, "Z", centerX + 19, centerY - 21, 0xcb9de9a7, false);
            if (dragging) {
                var anchor = layout.get(element);
                int ax = centerX + Math.round(anchor.x() * previewScale());
                int ay = centerY + Math.round(anchor.y() * previewScale());
                g.fill(ax, y0, ax + 1, y1, 0xaaf5de94);
                g.fill(x0, ay, x1, ay + 1, 0xaaf5de94);
            }
            var backpack = BackpackLayout.Module.of(element);
            if (backpack != null) {
                if (backpackPreview == null && minecraft.player != null) {
                    var menu = minecraft.player.inventoryMenu;
                    var slots = new java.util.ArrayList<>(menu.slots);
                    int firstGlasses = BackpackMenu.VANILLA_SLOTS + dev.arglasses.storage.StorageCapacity.BACKPACK_EXTRA;
                    var extra = new net.minecraft.world.SimpleContainer(firstGlasses - slots.size());
                    while (slots.size() < firstGlasses) {
                        int index = slots.size();
                        var preview = new net.minecraft.world.inventory.Slot(extra, index - BackpackMenu.VANILLA_SLOTS, 0, 0);
                        preview.index = index;
                        slots.add(preview);
                    }
                    // 编辑器预览也使用统一尾槽，但不写入玩家存档或菜单。
                    var glasses = new net.minecraft.world.SimpleContainer(dev.arglasses.equipment.Equipment.worn(minecraft.player).copy());
                    var previewGlasses = new net.minecraft.world.inventory.Slot(glasses, 0, 1300, 0);
                    previewGlasses.index = firstGlasses;
                    slots.add(previewGlasses);
                    backpackPreview = new BackpackCanvas(slots, firstGlasses, extra.getContainerSize());
                }
                if (backpackPreview != null) {
                    g.pose().pushPose();
                    try {
                        float scale = previewScale();
                        int w = (int)((x1 - x0) / scale), h = (int)((y1 - y0) / scale);
                        g.pose().translate(x0, y0, 0);
                        g.pose().scale(scale, scale, 1);
                        backpackPreview.update(layout, w, h, minecraft, Util.getMillis(), ClientEvents.projection().hotbarSpeed);
                        backpackPreview.draw(g, minecraft, (graphics, slot) -> {
                            var item = slot.getItem();
                            graphics.renderItem(item, slot.x, slot.y);
                            graphics.renderItemDecorations(font, item, slot.x, slot.y);
                        }, null, showAll || element.gear() ? null : backpack, null, element, false, 0);
                    } finally {
                        g.pose().popPose();
                    }
                }
                return;
            }
            var ordered = java.util.Arrays.stream(ALL).filter(entry -> BackpackLayout.Module.of(entry) == null).filter(entry -> showAll || selection.contains(entry))
                    .sorted(Comparator.comparingInt(layout::layer)).toList();
            for (Element entry : ordered) {
                Transform transform = layout.get(entry);
                if (!transform.visible()) continue;
                int anchorY = entry == Element.HOTBAR ? y1 - 4 : entry == Element.BOSS ? y0 + 6 : centerY;
                g.pose().pushPose();
                try {
                    // 画布网格与空间预览分配不同的深度预算，旋转时文字保持在画布前面。
                    g.pose().translate(centerX, anchorY, 180);
                    g.pose().scale(previewScale(), previewScale(), 1);
                    var module = dev.arglasses.display.HudModule.of(entry);
                    if (entry == Element.RECON_CAMERA) {
                        HologramRenderer.projectLocal(g, cameraPreviewPlane(transform), 1, 0,
                                () -> dev.arglasses.client.camera.ReconWindow.preview(g, transform));
                    } else if (view != View.PLANE) {
                        // 正视与斜视使用同一几何截面，不改动游戏里的保存布局。
                        float pitch = view == View.FRONT ? 0 : transform.pitch() + 18;
                        float yaw = view == View.FRONT ? 0 : transform.yaw() - 28;
                        float roll = view == View.FRONT ? 0 : transform.roll();
                        var plane = dev.arglasses.projection.SpatialPlane.create(transform.x(), transform.y(),
                                (module==null?0:module.depth) + transform.depth(), 1, pitch, yaw, roll, 375,
                                225).perspective(transform.perspective());
                        var local = transform.move(-transform.x(), -transform.y());
                        HologramRenderer.panel(g,HologramRenderer.Space.INTERFACE,plane,0,0,1,module==null?null:module.feature,
                                () -> HologramRenderer.material(transform, () -> renderPreview(g, entry, local)));
                    } else renderPreview(g, entry, transform);
                    g.flush();
                } finally {
                    g.pose().popPose();
                }
            }
        } finally {
            g.disableScissor();
        }
    }

    private dev.arglasses.projection.SpatialPlane cameraPreviewPlane(Transform style) {
        var window = minecraft.getWindow();
        int w = window.getGuiScaledWidth(), h = window.getGuiScaledHeight();
        int height = dev.arglasses.client.camera.ReconWindow.canvasHeight();
        float panel = w * dev.arglasses.core.config.FusionConfig.CAMERA_WIDTH.get().floatValue() * style.scale();
        float x = dev.arglasses.client.camera.ReconWindow.defaultX(w, h, panel);
        float y = dev.arglasses.client.camera.ReconWindow.defaultY(w, h, panel, 144f / height);
        return dev.arglasses.client.camera.ReconPanelProjection.adaptive(style, x - w * .5f, y - h * .5f,
                dev.arglasses.hologram.ProjectionFeedback.Pose.STILL, view == View.FRONT, panel / (144 * style.scale()),
                dev.arglasses.client.camera.ReconWindow.side(x + style.x(), w),
                dev.arglasses.client.camera.ReconWindow.inwardTurn(),
                dev.arglasses.client.camera.ReconWindow.verticalTurn(), height);
    }

    private float previewScale() {
        float width = element == Element.RECON_CAMERA ? minecraft.getWindow().getGuiScaledWidth()
                : BackpackLayout.Module.of(element) == null ? 260f : 400f;
        return Math.clamp((propertiesX() - sidebar - 7) / width, .2f, .75f);
    }

    private void renderPreview(GuiGraphics g, Element entry, Transform transform) {
        long now = Util.getMillis();
        switch (entry) {
            case JEI -> ProjectedIngredients.preview(g, minecraft, transform, jeiSize());
            case RECON_CAMERA -> dev.arglasses.client.camera.ReconWindow.preview(g, transform);
            case WEAPON_HEAT, WEAPON_CHARGE -> WeaponEffectsHud.preview(g, entry, transform);
            case HOTBAR -> HologramHotbar.draw(g, minecraft.player.getInventory(), minecraft.player.getInventory().selected,
                    0, now, transform);
            case SCANNER -> TargetScanner.panel(g, transform, Component.translatable("layout.arglasses.demo_target"), 13, 20);
            case BOSS -> CombatOverlay.boss(g, transform, Component.translatable("layout.arglasses.demo_boss"), 0.68f);
            case SCAN_PULSE, SCAN_OUTLINE -> g.drawCenteredString(font,
                    Component.translatable("layout.arglasses.world_effect"), 0, 0, transform.argb(1, 0xa9eaff));
            case DAMAGE, BALLISTIC -> HologramRenderer.screen(g, transform.panel(), () -> {
                int color = transform.argb(1, entry == Element.DAMAGE ? 0xffa27d : 0x84defc);
                g.drawCenteredString(font, entry == Element.DAMAGE ? "✦ −7.5" : "·  ·  ◇  ×", 0, 0, color);
                g.fill(-21, 10, 21, 11, transform.argb(transform.scan() * 0.65f, 0x42abcc));
            });
            case HEALTH, ARMOR, FOOD, XP, AIR -> PlayerHologram.sample(g, minecraft, transform,
                    dev.arglasses.projection.ProjectionSettings.Feature.valueOf(entry.name()));
            case LEAD, ARTILLERY, FLIGHT_TIME, DROP_DISTANCE ->
                    dev.arglasses.ballistic.AimOverlay.editorPreview(g,transform,entry);
            case STORAGE, AVATAR, EQUIPMENT, CRAFTING, BAG_HOTBAR, BAG_EFFECTS, GEAR_HEAD, GEAR_CHEST, GEAR_LEGS, GEAR_FEET, GEAR_HAND -> {
                throw new IllegalStateException("Backpack preview is rendered by the container compositor");
            }
            case EFFECTS -> EffectPanel.preview(g,minecraft,transform);
            case WEAPON_PANEL -> TaczAmmoHud.preview(g, transform, ClientEvents.projection().weapon, 0, 0);
            case AMMO -> HologramRenderer.screen(g, transform.panel(), () ->
                    StackedAmmoHud.preview(g, transform, ClientEvents.projection().ammo, STATIC_AMMO,
                            now, 11, 30, 1, 0, false));
            case MOB_BARS, NAVIGATION, TACTICAL, KILL, CROSSHAIR, WARNING, FLIGHT_INSTRUMENTS -> HologramRenderer.screen(g, transform.panel(), () -> {
                String sample = switch (entry) {
                    case FLIGHT_INSTRUMENTS -> "SPD 24 · Y 100 · 045°";
                    case MOB_BARS -> "▰▰▰▰▰▰▱▱";
                    case NAVIGATION -> "N    24   68   6";
                    case TACTICAL -> "▲";
                    case CROSSHAIR -> "⊹";
                    case WARNING -> Component.translatable("hud.arglasses.warning_air").getString();
                    default -> Component.translatable("combat.arglasses.kill").getString();
                };
                int w = font.width(sample) + 10;
                HologramRenderer.surface(g, -w / 2, -2, w, 14, transform.tinted(0x63c8ed),
                        transform.opacity(), transform.background(), transform.glow(), transform.scan(), entry.ordinal());
                g.drawCenteredString(font, sample, 0, 1, transform.argb(1, 0xc8f5ff));
            });
            case SLOT -> HologramRenderer.screen(g, transform.panel(), () -> {
                HologramSlot.State effect = new HologramSlot.State(state == 1, state == 2, state == 3, state == 4, unlockedAt);
                HologramSlot.styled(g, -9, -9, effect, now, transform);
                if (state < 3 || state == 5) HologramSlot.item(g, previewItem, -9, -9, 0);
            });
        }
    }

    @Override
    public boolean mouseClicked(double px, double py, int button) {
        if (button != 0 && button != 1) return false;
        double x = px - left;
        double y = py - top;
        var t = layout.get(element);
        if (button==0 && limit()>0 && hit(x,y,sidebar-5,19,5,track())) {
            thumbDrag=true;
            grab=y>=thumbY() && y<thumbY()+thumb() ? y-thumbY() : thumb()/2.0;
            scrub(y);
            return true;
        }
        if (hit(x,y,2,19,sidebar-2,track())) {
            int i=scroll+(int)((y-19)/LINE);
            if (i>=navigation.size()) return false;
            var row=navigation.get(i);
            if (row.child==null) {
                if (row.header>=0) { category=category==row.header ? -1 : row.header; rebuildRows(); }
                else if (row.preset!=null) change(row.preset==Preset.CUSTOM ? layout.edit(element,t) : LayoutSettings.preset(row.preset).withSnap(layout.snap()));
                else minecraft.setScreen(new ProjectionScreen(this));
                return true;
            }
            Element next=row.child;
            if (hasControlDown() && button == 0) {
                if (!selection.remove(next)) selection.add(next);
                if (selection.isEmpty()) selection.add(next);
            } else {
                selection.clear();
                selection.add(next);
                int group = layout.group(next);
                if (group > 0 && !hasShiftDown()) {
                    for (Element candidate : ALL) if (layout.group(candidate) == group) selection.add(candidate);
                }
            }
            element = selection.contains(next) ? next : selection.iterator().next();
            hexEntry = false;
            return true;
        }
        if (hit(x, y, sidebar+2, 18, propertiesX() - sidebar-2, 15)) {
            if (x >= propertiesX()-72) nextView();
            else showAll = !showAll;
        } else if (hit(x, y, propertiesX() + 68, 22, 20, rows() * 13)) {
            int property = page * 5 + (int) (y - 22) / 13;
            float step = x >= propertiesX() + 78 ? STEPS[property] : -STEPS[property];
            if (property >= 18 && element == Element.JEI && !t.locked()) {
                var size=jeiSize();
                change(layout.resize(element,new LayoutSettings.Size(size.width()+(property==18 ? (int)step : 0),
                        Math.min(element==Element.JEI ? 520 : 260,size.height()+(property==19 ? (int)step : 0)))));
            } else if (editable(property) && property < 18) editSelection(value -> value.update(property, step));
        } else if (hit(x, y, propertiesX() + 3, 89, 84, 13)) {
            page = (page + 1) % Math.ceilDiv(PROPERTIES.length,5);
        } else if (hit(x, y, propertiesX() + 3, 115, 84, 13)) {
            Layout updated = layout;
            for (Element entry : selection) {
                var selected = updated.get(entry);
                updated = updated.edit(entry, selected.flags(!t.visible(), selected.locked()));
            }
            change(updated);
        } else if (hit(x, y, propertiesX() + 3, 128, 84, 13)) {
            Layout updated = layout;
            for (Element entry : selection) {
                var selected = updated.get(entry);
                updated = updated.edit(entry, selected.flags(selected.visible(), !t.locked()));
            }
            change(updated);
        } else if (hit(x, y, propertiesX() + 3, 141, 84, 13)) {
            if (button==1 && hasShiftDown()) confirmWindowReset();
            else change(layout.reset(element));
        } else if (hit(x, y, propertiesX() + 3, 154, 84, 13)) {
            if (!t.locked()) { hex = ""; hexEntry = true; }
        } else if (element == Element.SLOT && hit(x, y, propertiesX() + 3, 167, 84, 13)) {
            state = (state + 1) % 6;
            unlockedAt = state == 5 ? Util.getMillis() : -1;
        } else if (hit(x, y, propertiesX() + 3, 167, 84, 13)) {
            if (element == Element.EQUIPMENT && !hasShiftDown()) change(layout.withEquipmentBound(!layout.equipmentBound()));
            else editSelection(value -> value.withAnimation(!t.animated()));
        } else if (hit(x, y, 4, panelHeight - 17, 72, 16)) {
            change(layout.withSnap(!layout.snap()));
        } else if (hit(x, y, 79, panelHeight - 17, 50, 16)) {
            travel(undo, redo);
        } else if (hit(x, y, 130, panelHeight - 17, 50, 16)) {
            travel(redo, undo);
        } else if (hit(x, y, panelWidth - 53, panelHeight - 17, 52, 16)) {
            if (ClientEvents.save(layout)) onClose();
        } else if (hit(x,y,propertiesX()+48,179,40,12)) {
            openModuleSettings();
        } else if (hit(x, y, propertiesX() + 3, 179, 45, 12)) {
            change(layout.layer(element, button == 1 || hasShiftDown() ? -1 : 1));
        } else if (hit(x, y, sidebar+2, 34, propertiesX() - sidebar-2, panelHeight - 55)) {
            boolean projectedHit = element != Element.RECON_CAMERA || dev.arglasses.client.camera.ReconPanelProjection.hit(
                    cameraPreviewPlane(t), (x - canvasX()) / previewScale(), (y - canvasY()) / previewScale(),
                    dev.arglasses.client.camera.ReconWindow.canvasHeight());
            dragging = button == 0 && !t.locked() && !element.worldScan() && projectedHit;
            dragRecorded = false;
            dragX = px;
            dragY = py;
            dragStart = layout;
        }
        return true;
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (thumbDrag && button==0) { scrub(y-top); return true; }
        if (!dragging || button != 0) return false;
        Transform start = dragStart.get(element);
        float nextX = start.x() + (float) (x - dragX) / previewScale();
        float nextY = start.y() + (float) (y - dragY) / previewScale();
        if (dragStart.snap()) {
            nextX = Math.round(nextX / 8) * 8;
            nextY = Math.round(nextY / 8) * 8;
        }
        if (Math.abs(nextX) < 5) nextX = 0;
        if (Math.abs(nextY) < 5) nextY = 0;
        Layout next = moveSelection(dragStart, nextX - start.x(), nextY - start.y());
        if (!next.equals(layout)) {
            if (!dragRecorded) {
                remember();
                dragRecorded = true;
            }
            layout = next;
        }
        return true;
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        dragging = false;
        thumbDrag = false;
        return true;
    }

    private void openModuleSettings() {
        var module = dev.arglasses.display.HudModule.of(element);
        if (element == Element.FLIGHT_INSTRUMENTS) minecraft.setScreen(new TakeoverScreen(this,ClientEvents.editProjection()));
        else if (element == Element.AMMO) minecraft.setScreen(new AmmoSettingsScreen(this, layout.get(Element.AMMO)));
        else if (element == Element.WEAPON_PANEL)
            minecraft.setScreen(new WeaponPanelScreen(this, layout.get(Element.WEAPON_PANEL)));
        else if (HologramModuleScreen.supports(element)) minecraft.setScreen(new HologramModuleScreen(this, element, layout.get(element)));
        else if (module != null) minecraft.setScreen(new ProjectionScreen(this, module));
        else if (BackpackLayout.Module.of(element) == BackpackLayout.Module.EQUIPMENT)
            minecraft.setScreen(ProjectionScreen.equipment(this));
    }

    private void nextView() { view=View.values()[(view.ordinal()+1)%View.values().length]; }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (!hexEntry && key==GLFW.GLFW_KEY_P && !hasControlDown()) {
            nextView();
            return true;
        }
        if (!hexEntry && hasControlDown() && key >= GLFW.GLFW_KEY_1 && key <= GLFW.GLFW_KEY_3) {
            int slot = key - GLFW.GLFW_KEY_1 + 1;
            var path = net.neoforged.fml.loading.FMLPaths.CONFIGDIR.get().resolve("arglasses-preset-" + slot + ".properties");
            try {
                if (hasShiftDown()) {
                    LayoutSettings.save(path, layout);
                    notice = "layout.arglasses.preset_saved";
                } else if (java.nio.file.Files.isRegularFile(path)) {
                    change(LayoutSettings.load(path));
                    notice = "layout.arglasses.preset_loaded";
                } else {
                    notice = "layout.arglasses.preset_empty";
                }
            } catch (IOException | IllegalArgumentException failure) {
                notice = "layout.arglasses.transfer_failed";
            }
            return true;
        }
        if (hexEntry) {
            if (key == GLFW.GLFW_KEY_BACKSPACE && !hex.isEmpty()) hex = hex.substring(0, hex.length() - 1);
            if (key == GLFW.GLFW_KEY_ESCAPE) hexEntry = false;
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                if (hex.length() == 6) change(layout.edit(element, layout.get(element).tint(LayoutSettings.rgb(hex, 0xffffff))));
                hexEntry = false;
            }
            return true;
        }
        if (hasControlDown() && key == GLFW.GLFW_KEY_K) {
            minecraft.setScreen(new YsmCalibrationScreen(this));
            return true;
        }
        if (hasControlDown() && key == GLFW.GLFW_KEY_M) {
            openModuleSettings();
            return true;
        }
        if (hasControlDown() && key == GLFW.GLFW_KEY_G) {
            int group = 0;
            if (!hasShiftDown() && selection.size() > 1) {
                group = 1;
                while (layout.groups().containsValue(group)) group++;
            }
            change(layout.group(selection, group));
            return true;
        }
        if (hasControlDown() && key == GLFW.GLFW_KEY_C) {
            copied = layout.get(element);
            return true;
        }
        if (hasControlDown() && key == GLFW.GLFW_KEY_V) {
            if (copied != null) editSelection(value -> copied.move(value.x() - copied.x(), value.y() - copied.y())
                    .flags(value.visible(), value.locked()));
            return true;
        }
        if (hasControlDown() && (key == GLFW.GLFW_KEY_I || key == GLFW.GLFW_KEY_E)) {
            transfer(key == GLFW.GLFW_KEY_I);
            return true;
        }
        if (hasControlDown() && key == GLFW.GLFW_KEY_Z) {
            travel(undo, redo);
            return true;
        }
        if (hasControlDown() && key == GLFW.GLFW_KEY_Y) {
            travel(redo, undo);
            return true;
        }
        int x = (key == GLFW.GLFW_KEY_RIGHT ? 1 : 0) - (key == GLFW.GLFW_KEY_LEFT ? 1 : 0);
        int y = (key == GLFW.GLFW_KEY_DOWN ? 1 : 0) - (key == GLFW.GLFW_KEY_UP ? 1 : 0);
        if (x != 0 || y != 0) {
            if (element.worldScan()) return true;
            change(moveSelection(layout, x, y));
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override public boolean charTyped(char c, int modifiers) {
        if (!hexEntry) return super.charTyped(c, modifiers);
        if (hex.length() < 6 && Character.digit(c, 16) >= 0 && c < 128) hex += Character.toUpperCase(c);
        return true;
    }

    private Layout moveSelection(Layout source, float x, float y) {
        float limitX = Math.max(0, (propertiesX() - sidebar - 6) / (2 * previewScale()) - 12);
        float limitY = Math.max(0, (panelHeight - 58) / (2 * previewScale()) - 12);
        for (Element entry : selection) {
            Transform value = source.get(entry);
            if (value.locked() || entry.worldScan()) continue;
            float minY = entry == Element.HOTBAR ? -limitY : entry == Element.BOSS ? 0 : -limitY;
            float maxY = entry == Element.HOTBAR ? 0 : limitY;
            x = Math.clamp(x, Math.min(0, -limitX - value.x()), Math.max(0, limitX - value.x()));
            y = Math.clamp(y, Math.min(0, minY - value.y()), Math.max(0, maxY - value.y()));
        }
        Layout next = source;
        for (Element entry : selection) {
            Transform value = source.get(entry);
            if (value.locked() || (x == 0 && y == 0)) continue;
            if (entry == Element.EQUIPMENT && source.equipmentBound()) {
                if (selection.contains(Element.AVATAR) && !source.get(Element.AVATAR).locked()) continue;
                float avatarScale = source.get(Element.AVATAR).scale();
                next = next.edit(entry, value.move(x / avatarScale, y / avatarScale));
            } else {
                next = next.edit(entry, value.move(x, y));
            }
        }
        return next;
    }

    private void editSelection(java.util.function.UnaryOperator<Transform> edit) {
        Layout next = layout;
        for (Element entry : selection) {
            Transform value = layout.get(entry);
            if (!value.locked()) next = next.edit(entry, edit.apply(value));
        }
        change(next);
    }

    private void transfer(boolean importing) {
        try {
            if (importing) change(LayoutSettings.importLayout(minecraft.keyboardHandler.getClipboard()));
            else minecraft.keyboardHandler.setClipboard(LayoutSettings.exportLayout(layout));
            notice = importing ? "layout.arglasses.imported" : "layout.arglasses.exported";
        } catch (IOException | IllegalArgumentException failed) {
            notice = "layout.arglasses.transfer_failed";
        }
    }

    private void change(Layout next) {
        if (layout.equals(next)) return;
        remember();
        layout = next;
    }

    private void remember() {
        undo.push(layout);
        if (undo.size() > 40) undo.removeLast();
        redo.clear();
    }

    private void travel(Deque<Layout> from, Deque<Layout> to) {
        if (from.isEmpty()) return;
        to.push(layout);
        layout = from.pop();
    }
}
