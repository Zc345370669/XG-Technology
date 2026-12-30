package dev.arglasses.ui.backpack;

import dev.arglasses.hotbar.Carousel;
import dev.arglasses.projection.HologramPalette;
import dev.arglasses.projection.HologramRenderer;
import dev.arglasses.projection.ProjectionSettings.Effect;
import dev.arglasses.ui.LayoutSettings.Element;
import dev.arglasses.ui.LayoutSettings.Layout;
import dev.arglasses.ui.LayoutSettings.Transform;
import dev.arglasses.ui.backpack.BackpackInput.Cell;
import dev.arglasses.ui.backpack.EquipmentRig.Joint;
import dev.arglasses.ui.ClientEvents;
import org.joml.Vector3f;
import dev.arglasses.ui.backpack.BackpackInput.Grid;
import dev.arglasses.ui.backpack.BackpackLayout.Module;
import dev.arglasses.ui.backpack.BackpackLayout.Placement;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.BlockItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import dev.arglasses.compat.YsmBridge;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.Slot;


/**
 * 本帧投影 --> 面板绘制/输入共用 -->
 *              人物关节采样 + 固定格外框 --> 装备连线
 * 存储、合成与装备沿用原始菜单槽号。
 */
public final class BackpackCanvas {
    public static final int FRONT_Z = 6 * 400;

    @FunctionalInterface
    /** 在个人背包面板的同一投影和材质内绘制附加内容。返回 true 时由调用方接管面板格子。 */
    public interface StorageContent { boolean render(GuiGraphics graphics, Placement placement); }

    public interface SlotPainter { void render(GuiGraphics graphics, Slot slot); }

    public record Panel(Placement placement, List<Cell> cells) {
        public Module module() { return placement.module(); }
    }

    private final List<Slot> nativeSlots;
    private final EnumMap<Module, List<Slot>> slots = new EnumMap<>(Module.class);
    private final int firstGlassesSlot;
    private final boolean expandedCraft;
    private long craftUpgrade = -1;
    private float craftStage = 1;

    public void craftUpgrade(long time) { craftUpgrade = time; }
    private final Cell[] visibleBySlot;
    private final Panel[] panelBySlot;
    private final dev.arglasses.hologram.HologramInteraction interaction = new dev.arglasses.hologram.HologramInteraction();
    private float liftDistance, clickCompression;
    private boolean clickRipples;

    public void pointer(Slot slot, double x, double y, long time, boolean active, boolean carrying) {
        var options = ClientEvents.projection();
        boolean enabled = active && !carrying && options.hoverFeedback;
        float reduced = options.reduceHover ? .35f : 1;
        liftDistance = enabled ? options.hoverDistance * reduced : 0;
        clickCompression = enabled ? options.hoverCompression * reduced : 0;
        clickRipples = enabled && options.hoverRipples && !options.reduceHover;
        int target = slot == null ? -1 : slot.index;
        int previous = interaction.hovered();
        // 未浮起的格面只用于稳定视觉状态；实际点击始终依据已绘制的格面。
        if (enabled && target < 0 && previous >= 0 && panelBySlot[previous] != null && progress >= .73f) {
            var point = panelBySlot[previous].placement.plane().intersect(x, y, hitPoint);
            if (visibleBySlot[previous].contains(point.x, point.y)) target = previous;
        }
        interaction.update(target, time, options.hoverSpeed, enabled);
    }

    public void press(Slot slot, long time) {
        if (slot != null) interaction.press(slot.index, time);
    }

    private float cellDepth(int slot) { return interaction.depth(slot, liftDistance, clickCompression); }

    private final Carousel carousel = new Carousel();
    private final org.joml.Vector2f hitPoint = new org.joml.Vector2f();
    private final AvatarJoints joints = new AvatarJoints();
    private final Vector3f lineStart = new Vector3f(), viewTop = new Vector3f(), viewBottom = new Vector3f();
    private float avatarYaw, avatarPitch, desiredYaw, desiredPitch;
    private long avatarFrame, linkFrame;
    private final float[] linkAlpha = new float[Joint.values().length];
    private final CraftFlip flip = new CraftFlip();
    private List<Panel> panels = List.of();
    private List<Placement> placements = List.of();
    private Layout layout;
    private int screenWidth, screenHeight, scroll, selectedHotbar;
    public record Presentation(boolean third, boolean interaction, float progress, float swayX, float swayY, float pushZ) {}
    private Presentation presentation;
    private boolean lastEffects;
    private long now;
    private float progress = 1;
    private float lastOpening = -1;
    private boolean lastDepth;
    private int lastScroll = -1, lastSelected = -1;
    private double lastOffset = Double.NaN;
    private boolean lastFace;
    private float lastGearHorizontal = Float.NaN, lastGearVertical = Float.NaN;
    public enum Filter { ALL, BLOCKS, EQUIPMENT, MATERIALS }
    private Grid grid;
    private String query = "";
    private Filter filter = Filter.ALL;
    private List<Slot> matches = List.of();
    private boolean filterChanged;

    public void filter(String input, Filter category) {
        String next = input.strip().toLowerCase(Locale.ROOT);
        if (next.equals(query) && category == filter) return;
        query = next;
        filter = category;
        filterChanged=true;
        scroll = 0;
        lastScroll = -1;
    }

    /** 内容在游戏刻刷新，拖拽时保留原命中布局；重新输入查询时允许立即重建。 */
    public void refreshFilter() {
        filterChanged=false;
        if(filter==Filter.ALL && query.isEmpty()) {matches=List.of();return;}
        var nextMatches=slots.getOrDefault(Module.STORAGE,List.of()).stream().filter(this::matches).toList();
        if(!nextMatches.equals(matches)) {matches=nextMatches;lastScroll=-1;}
    }

    private boolean matches(Slot slot) {
        var item = slot.getItem();
        if (item.isEmpty()) return false;
        boolean block = item.getItem() instanceof BlockItem;
        boolean equipment = item.isDamageableItem() || item.is(ItemTags.SWORDS);
        return switch (filter) {
            case ALL -> true;
            case BLOCKS -> block;
            case EQUIPMENT -> equipment;
            case MATERIALS -> !block && !equipment;
        } && (query.isEmpty() || item.getHoverName().getString().toLowerCase(Locale.ROOT).contains(query));
    }
    private boolean resultAvailable;

    public BackpackCanvas(List<Slot> source, int firstGlassesSlot, int ignoredCapacity) {
        nativeSlots = List.copyOf(source);
        visibleBySlot = new Cell[source.size()];
        panelBySlot = new Panel[source.size()];
        this.firstGlassesSlot = firstGlassesSlot;
        expandedCraft = source.size() > firstGlassesSlot + 1;
        for (Slot slot : source) {
            var module = slot.index > firstGlassesSlot ? Module.CRAFTING : BackpackLayout.slotModule(slot.index, firstGlassesSlot);
            slots.computeIfAbsent(module, ignored -> new ArrayList<>()).add(slot);
        }
    }

    public void update(Layout next, int width, int height, Minecraft client, long time, float hotbarSpeed) {
        update(next, width, height, client, time, hotbarSpeed, new Presentation(false, true, 1, 0, 0, 0));
    }

    public void update(Layout next, int width, int height, Minecraft client, long time, float hotbarSpeed, Presentation view) {
        var preferences = ClientEvents.projection();
        progress = view.progress();
        float opening = 1 - BackpackSession.ramp(progress, 0, 370);
        boolean depth = true;
        boolean geometryChanged = layout != next || width != screenWidth || height != screenHeight
                || depth != lastDepth || opening != lastOpening || !view.equals(presentation);
        // 返回编辑器时，间距配置可以改变而视口和布局实例仍相同。
        boolean effects=dev.arglasses.ui.EffectPanel.present(client);
        boolean effectsChanged=effects!=lastEffects;
        lastEffects=effects;
        boolean rigChanged = lastGearHorizontal != preferences.gearHorizontal || lastGearVertical != preferences.gearVertical;
        lastGearHorizontal = preferences.gearHorizontal;
        lastGearVertical = preferences.gearVertical;
        if (geometryChanged) {
            layout = next;
            screenWidth = width;
            screenHeight = height;
            lastDepth = depth;
            lastOpening = opening;
            presentation = view;
            float settle = BackpackSession.ramp(progress, 400, 550);
            float kick = (float)Math.sin(Math.PI * settle) * -17;
            placements = BackpackLayout.resolve(next, width, height, depth, opening, view.third, !view.interaction,
                    view.swayX, view.swayY, kick + view.pushZ);
        }
        now = time;
        float phase = craftUpgrade < 0 ? 1 : Math.clamp((time - craftUpgrade) / 750f, 0, 1);
        boolean upgradeFrame = phase != craftStage;
        craftStage = phase;
        if (client.player != null) selectedHotbar = client.player.getInventory().selected;
        double offset = carousel.update(selectedHotbar, time, next.get(Element.BAG_HOTBAR).animated() ? hotbarSpeed * dev.arglasses.ui.ClientEvents.projection().themeSpeed : 0);
        boolean face = flip.result(now);
        if(filterChanged) refreshFilter();
        // 静止时保留上帧的格子映射。翻面、滚动或快捷栏移动才重建受影响的数据。
        if (!geometryChanged && !rigChanged && !effectsChanged && !upgradeFrame && lastScroll == scroll && lastSelected == selectedHotbar
                && lastOffset == offset && lastFace == face) return;
        lastScroll = scroll;
        lastSelected = selectedHotbar;
        lastOffset = offset;
        lastFace = face;
        var visible = new ArrayList<Panel>(placements.size());
        for (var place : placements) {
            if (place.module()==Module.EFFECTS && !effects) continue;
            List<Slot> nativeModule = slots.getOrDefault(place.module(), List.of());
            var cells = switch (place.module()) {
                case STORAGE -> storage(place, filter == Filter.ALL && query.isEmpty() ? nativeModule : matches);
                case EQUIPMENT -> gear(place, nativeModule, -lastOpening);
                case CRAFTING -> craft(place);
                case HOTBAR -> hotbar(place, offset);
                case AVATAR, EFFECTS -> List.<Cell>of();
            };
            visible.add(new Panel(place, cells));
        }
        panels = List.copyOf(visible);
        java.util.Arrays.fill(visibleBySlot, null);
        java.util.Arrays.fill(panelBySlot, null);
        for (var panel : panels) for (var cell : panel.cells) {
            visibleBySlot[cell.slot()] = cell;
            panelBySlot[cell.slot()] = panel;
        }
    }

    public int visibleCells() {
        int count = 0;
        for (var panel : panels) count += panel.cells.size();
        return count;
    }

    /** 编辑可见格时，在目标中心被另一面板截获的地方显示遮挡提示。 */
    public boolean cellsObscured(Element element) {
        var panel = panel(Module.of(element));
        if (panel == null || panel.module() == Module.CRAFTING && flip.moving(now)) return false;
        for (var cell : panel.cells) {
            var center = panel.placement.screen(cell.x() + 9 * cell.scale(), cell.y() + 9 * cell.scale());
            var visible = hit(center.x(), center.y());
            if (visible == null || visible.index != cell.slot()) return true;
        }
        return false;
    }

    /** 预留右侧目录空间。只有与目录高度范围相交的投影面板占用宽度。 */
    public float occupiedRight(float top,float bottom,org.joml.Vector2f scratch) {
        float occupied=0;
        for (var panel : panels) {
            var place=panel.placement();
            float minY=Float.POSITIVE_INFINITY,maxY=Float.NEGATIVE_INFINITY,maxX=Float.NEGATIVE_INFINITY;
            for (int corner=0;corner<4;corner++) {
                place.plane().projectInto((corner&1)==0 ? 0 : place.width(),(corner&2)==0 ? 0 : place.height(),0,scratch);
                minY=Math.min(minY,scratch.y);
                maxY=Math.max(maxY,scratch.y);
                maxX=Math.max(maxX,scratch.x);
            }
            if (bottom>minY && top<maxY) occupied=Math.max(occupied,maxX);
        }
        return occupied;
    }

    public Panel panel(Module module) {
        for (var panel : panels) if (panel.module() == module) return panel;
        return null;
    }

    public Panel panelAt(double x, double y, boolean editor) {
        for (int i = panels.size() - 1; i >= 0; --i) {
            var panel = panels.get(i);
            var point = panel.placement.local(x, y);
            if (panel.module() == Module.EQUIPMENT || panel.module() == Module.AVATAR && !editor) {
                if (cellAt(panel, point) == null) continue;
            }
            if (panel.placement.contains(point)) return panel;
        }
        return null;
    }

    private static Cell cellAt(Panel panel, BackpackLayout.Point point) {
        for (int i = panel.cells.size() - 1; i >= 0; --i) {
            var cell = panel.cells.get(i);
            if (cell.contains(point.x(), point.y())) return cell;
        }
        return null;
    }

    /** 动画时拦截可见立体轮廓，命中其它面板的点击仍按其自身坐标处理。 */
    public boolean turningCraftAt(double x, double y) {
        if (!expandedCraft || !flip.moving(now)) return false;
        var panel=panel(Module.CRAFTING);
        if (panel==null) return false;
        var place=panel.placement();
        for (int face=0;face<4;face++) {
            var projected=CraftBlockProjection.face(place.plane(),place.width(),flip.position(now),face);
            if (!projected.visible()) continue;
            var point=projected.plane().intersect(x,y,hitPoint);
            if (point.x>=0 && point.x<projected.width() && point.y>=0 && point.y<place.height()) return true;
        }
        return false;
    }

    public Slot hit(double x, double y) {
        if (progress < .73f || turningCraftAt(x,y)) return null;
        // 和绘制层次相反，从最前面的可交互面板开始。交点只计算一次。
        for (int i = panels.size() - 1; i >= 0; --i) {
            var panel = panels.get(i);
            if (panel.module() == Module.AVATAR || panel.module() == Module.EFFECTS) continue;
            var place = panel.placement;
            int pressedBehind = -1;
            // 凸起格可能越过原平面边缘，先测试当前帧的格面。
            if (!flip.moving(now) || panel.module() != Module.CRAFTING) {
                int front = -1;
                float nearest = Float.POSITIVE_INFINITY;
                // 每个面板至多测试三个有动画的格，其余保留原有网格索引路径。
                for (int index = 0; index < 3; index++) {
                    int id = index == 0 ? interaction.hovered() : index == 1 ? interaction.leaving() : interaction.pressed();
                    if (id < 0 || panelBySlot[id] != panel) continue;
                    float depth = cellDepth(id);
                    if (depth == 0 || depth >= nearest) continue;
                    var raised = place.plane().intersect(x, y, depth, hitPoint);
                    if (visibleBySlot[id].contains(raised.x, raised.y)) {
                        front = id;
                        nearest = depth;
                    }
                }
                if (front >= 0 && nearest < 0) {
                    var slot = nativeSlots.get(front);
                    return slot.isActive() ? slot : null;
                }
                if (front >= 0) pressedBehind = front;
            }
            var point = place.plane().intersect(x, y, hitPoint);
            if (!(point.x >= 0 && point.x < place.width() && point.y >= 0 && point.y < place.height())) {
                if (pressedBehind >= 0 && nativeSlots.get(pressedBehind).isActive()) return nativeSlots.get(pressedBehind);
                continue;
            }
            if (panel.module() == Module.CRAFTING && flip.moving(now)) return null;
            Cell cell = null;
            if (panel.module() == Module.STORAGE) {
                int index = grid.visibleIndex(point.x, point.y);
                if (index >= 0) cell = panel.cells.get(index);
            } else {
                for (int j = panel.cells.size() - 1; j >= 0; j--) {
                    var candidate = panel.cells.get(j);
                    if (!candidate.contains(point.x, point.y)) continue;
                    cell = candidate;
                    break;
                }
            }
            if (cell != null && cellDepth(cell.slot()) != 0) cell = null;
            if (cell == null && pressedBehind >= 0 && nativeSlots.get(pressedBehind).isActive()) return nativeSlots.get(pressedBehind);
            if (cell == null && panel.module() == Module.EQUIPMENT) continue;
            if (cell == null) return null;
            var slot = nativeSlots.get(cell.slot());
            return slot.isActive() ? slot : null;
        }
        return null;
    }

    public Element select(double x, double y) {
        var panel = panelAt(x, y, true);
        if (panel == null) return null;
        if (panel.module() == Module.EQUIPMENT) {
            var cell = cellAt(panel, panel.placement.local(x, y));
            if (cell != null) {
                var element = BackpackLayout.gearElement(cell.slot());
                if (element != null) return element;
            }
        }
        return panel.module().element;
    }

    public boolean scroll(double delta) {
        if (grid == null || delta == 0) return false;
        int next = Math.clamp(scroll - (int)Math.signum(delta), 0, grid.maxScroll());
        if (next == scroll) return false;
        scroll = next;
        return true;
    }

    public boolean scrollbar(double x,double y,boolean dragging) {
        var panel=panel(Module.STORAGE);
        if(panel==null || grid==null || grid.maxScroll()==0) return false;
        var placement=panel.placement;
        var point=placement.local(x,y);
        int track=Math.max(1,placement.height()-21);
        if(!Float.isFinite(point.y())) return false;
        if(!dragging && (point.x()<placement.width()-9 || point.x()>=placement.width()
                || point.y()<15 || point.y()>=15+track)) return false;
        float fraction=(point.y()-15)/(float)track;
        scroll=Math.clamp(Math.round(fraction*grid.maxScroll()),0,grid.maxScroll());
        return true;
    }

    public boolean isFlipping(long time) { return flip.moving(time) || craftUpgrade >= 0 && time - craftUpgrade < 750; }
    public void flip(long time, int duration) { flip.toggle(time, duration); }
    public void editCraft(long fingerprint, long time, int duration) { flip.edit(fingerprint, time, duration); }
    public float craftTurn() { return flip.position(now); }
    public boolean craftResultFace() { return flip.result(now) && !flip.moving(now); }
    public void observeResult(boolean available, boolean auto, long fingerprint, long time, int duration) {
        if (expandedCraft) flip.observe(available, fingerprint, time, duration);
        else if (auto && available && !resultAvailable && !flip.result(time) && !flip.moving(time)) flip(time, duration);
        resultAvailable = available;
    }

    private List<Cell> storage(Placement place, List<Slot> nativeModule) {
        grid = BackpackInput.grid(place.width(), place.height(), nativeModule.size(), scroll);
        scroll = grid.firstRow();
        var cells = new ArrayList<Cell>(grid.end() - grid.first());
        for (int i = grid.first(); i < grid.end(); i++) cells.add(grid.cell(i, nativeModule.get(i).index));
        return cells;
    }

    private List<Cell> gear(Placement place, List<Slot> nativeModule, float opening) {
        var cells = new ArrayList<Cell>(6);
        var settings = ClientEvents.projection();
        for (var slot : nativeModule) {
            var joint = EquipmentRig.joint(slot.index, firstGlassesSlot);
            if (joint == null) continue;
            Element child = BackpackLayout.gearElement(slot.index);
            if (child != null && !layout.get(child).visible()) continue;
            var anchor = EquipmentRig.cell(joint, place.width(), place.height(), settings.gearHorizontal,
                    settings.gearVertical, place.style().animated() ? opening : 0);
            cells.add(new Cell(slot.index, anchor.x(), anchor.y(), anchor.scale()));
        }
        return cells;
    }

    public void rotateAvatar(double dx, double dy) {
        desiredYaw = Math.clamp(desiredYaw - (float)dx / 43, -3.5f, 3.5f);
        desiredPitch = Math.clamp(desiredPitch - (float)dy / 60, -1.2f, 1.2f);
    }

    private List<Cell> craft(Placement place) {
        if (expandedCraft) {
            if (flip.result(now)) return List.of(new Cell(0, (place.width() - 22.5f) * .5f,
                    (place.height() - 22.5f) * .5f, 1.25f));
            float spacing = Math.min(16, Math.min((place.width() - 8f) / 3, (place.height() - 17f) / 3));
            float x0 = (place.width() - 3 * spacing) * .5f;
            float y0 = 14 + (place.height() - 14 - 3 * spacing) * .5f;
            var cells = new ArrayList<Cell>(9);
            for (int i = 0; i < 9; i++) {
                int id = i < 4 ? i + 1 : firstGlassesSlot + i - 3;
                cells.add(new Cell(id, x0 + i % 3 * spacing, y0 + i / 3 * spacing, spacing / 18f));
            }
            return cells;
        }
        if (flip.result(now)) return List.of(new Cell(0, (place.width() - 23) / 2f, (place.height() - 10) / 2f, 1.25f));
        int x = (place.width() - 36) / 2, y = (place.height() - 36) / 2 + 5;
        return List.of(new Cell(1, x, y, 1), new Cell(2, x + 18, y, 1),
                new Cell(3, x, y + 18, 1), new Cell(4, x + 18, y + 18, 1));
    }

    private List<Cell> hotbar(Placement place, double offset) {
        if (slots.getOrDefault(Module.HOTBAR, List.of()).size() != 9) return List.of();
        var cells = new ArrayList<Cell>(9);
        float scale = Math.min((place.width() - 6) / 180f, (place.height() - 18) / 23f);
        float center = place.width() / 2f, y = 14 + (place.height() - 14 - 18 * scale) * .5f;
        for (int around = -4; around <= 4; around++) {
            if (around == 0) continue;
            double distance = Carousel.wrap(around + offset);
            if (Math.abs(distance) < .84 || Math.abs(distance) > 4.39) continue;
            cells.add(new Cell(36 + Carousel.index(selectedHotbar, around),
                    center + ((float)distance * 18 - 9) * scale, y, scale));
        }
        cells.add(new Cell(36 + selectedHotbar, center - 10.1f * scale, y - scale, 1.12f * scale));
        return cells;
    }

    public void draw(GuiGraphics g, Minecraft client, SlotPainter painter, Slot hovered, Module only,
                     Runnable recipeGhost, Element edited, boolean guides, int slotBudget) {
        draw(g, client, painter, hovered, only, recipeGhost, edited, guides, slotBudget, null, null);
    }

    public void draw(GuiGraphics g, Minecraft client, SlotPainter painter, Slot hovered, Module only,
                     Runnable recipeGhost, Element edited, boolean guides, int slotBudget, StorageContent storage,
                     dev.arglasses.projection.HudStyle.Part storageSkin) {
        int z = 35;
        Panel equipmentPanel = null;
        boolean avatarDrawn = false;
        int[] remaining = {slotBudget};
        for (var panel : panels) {
            if (only != null && panel.module() != only) continue;
            var place = panel.placement;
            var style = place.style();
            if (panel.module() == Module.EQUIPMENT) equipmentPanel = panel;
            int layer = z;
            float stage = progress;
            int delay = panel.module().ordinal() * 12;
            float framework = BackpackSession.ramp(stage, 100 + delay / 3f, 220 + delay / 3f);
            float alpha = style.animated() ? Math.max(.13f, framework) : 1;
            boolean craftBlock = panel.module() == Module.CRAFTING && expandedCraft;
            var plane = place.plane();
            if (craftBlock && flip.moving(now)) {
                float turn = flip.position(now);
                drawCraftSides(g, place, turn, alpha, layer);
                var active = CraftBlockProjection.face(plane, place.width(), turn, flip.result(now) ? 2 : 0);
                if (!active.visible()) { z += 400; continue; }
                plane = active.plane();
            }
            HologramRenderer.projectLocal(g, plane, alpha, layer, () -> HologramRenderer.material(style, () -> {
              g.pose().pushPose();
              try {
                g.pose().translate(0, 0, layer);
                if (panel.module() == Module.CRAFTING && !craftBlock && flip.moving(now)) {
                    float half = place.width() * .5f;
                    g.pose().translate(half, 0, 0);
                    g.pose().mulPose(new org.joml.Matrix4f().m00(flip.width(now))
                            .m01(.13f * (1 - flip.width(now)) * (flip.result(now) ? -1 : 1)));
                    g.pose().translate(-half, 0, 0);
                }
                if (framework < 1) {
                    drawLocator(g,place,stage,framework);
                    if(panel.module()!=Module.AVATAR && panel.module()!=Module.EQUIPMENT) {
                        float plate=BackpackSession.ramp(stage,55+delay,130+delay)*(1-framework);
                        HologramRenderer.solid(g,0,0,place.width(),place.height(),6,.7f,
                                style.argb(plate*.16f,HologramPalette.GLASS),0);
                    }
                }
                if (framework < .08f) return;
                drawBody(g, client, panel, storage != null, storageSkin);
                if (panel.module() == Module.STORAGE && storage != null && storage.render(g, place)) {
                    g.flush();
                    return;
                }
                for (var cell : panel.cells) {
                    float offset = Math.abs(cell.x() + 9 - place.width()*.5f) + Math.abs(cell.y() + 9 - place.height()*.5f);
                    float cellsReady = BackpackSession.ramp(stage, 220 + delay + Math.min(75,offset*.42f), 410 + delay);
                    if (cellsReady <= .04f) continue;
                    var slot = nativeSlots.get(cell.slot());
                    if (!slot.isActive()) continue;
                    var child = BackpackLayout.gearElement(slot.index);
                    float opacity = child == null ? style.opacity() : style.opacity() * layout.get(child).opacity();
                    boolean active = slot == hovered || edited != null && edited == child;
                    boolean hotbar = panel.module() == Module.HOTBAR && slot.index == 36 + selectedHotbar;
                    boolean animated = remaining[0] > 0 && style.animated() && (slot.index & 7) == (now / 180L & 7);
                    if (animated) remaining[0]--;
                    drawCellFrame(g, style, cell, slot, active, hotbar, opacity*cellsReady, animated);
                }
                // 空壳先作为单批绘制，原版物品和数量叠层随后提交，避免每格清空材质缓冲。
                g.flush();
                for (var cell : panel.cells) {
                    var slot=nativeSlots.get(cell.slot());
                    if(!slot.isActive()) continue;
                    float offset=Math.abs(cell.x()+9-place.width()*.5f)+Math.abs(cell.y()+9-place.height()*.5f);
                    float itemsReady=BackpackSession.ramp(stage,270+delay+Math.min(75,offset*.42f),470+delay);
                    if(itemsReady<=.04f) continue;
                    var child=BackpackLayout.gearElement(slot.index);
                    float opacity=style.opacity()*(child==null ? 1 : layout.get(child).opacity());
                    drawCellItem(g,style,cell,slot,painter,opacity*itemsReady);
                }
                if (panel.module() == Module.CRAFTING && !flip.result(now) && !flip.moving(now) && recipeGhost != null) {
                    var first = panel.cells.getFirst();
                    g.pose().pushPose();
                    try {
                        g.pose().translate(first.x() + 1 - 98, first.y() + 1 - 18, 0);
                        recipeGhost.run();
                    } finally {
                        g.pose().popPose();
                    }
                }
                if (edited != null && Module.of(edited) == panel.module()) {
                    corners(g, place.width(), place.height(), HologramPalette.color(HologramPalette.WARNING, .9f));
                    g.fill(place.width() - 5, place.height() - 5, place.width(), place.height(), 0xccffcf79);
                }
                g.flush();
              } finally {
                g.pose().popPose();
              }
            }));
            if (panel.module() == Module.AVATAR && client.player != null && framework > .10f) {
                drawAvatar(g, client, place, layer, alpha);
                avatarDrawn = true;
            }
            z += 400;
        }
        if (avatarDrawn && equipmentPanel != null) drawLinks(g, equipmentPanel, hovered, lastOpening, BackpackSession.ramp(progress, 230, 420));
        if (edited != null && guides) {
            var selected = panel(Module.of(edited));
            if (selected != null) {
                var anchor = selected.placement();
                int x = Math.round(anchor.x()), y = Math.round(anchor.y());
                g.pose().pushPose();
                try {
                    g.pose().translate(0, 0, FRONT_Z);
                    g.fill(x, 0, x + 1, screenHeight, 0x55ffe2a4);
                    g.fill(0, y, screenWidth, y + 1, 0x55ffe2a4);
                    g.flush();
                } finally {
                    g.pose().popPose();
                }
            }
        }
    }

    private static void drawCraftSides(GuiGraphics g, Placement place, float turn, float alpha, int layer) {
        var style = place.style();
        for (int side = 1; side <= 3; side += 2) {
            var face = CraftBlockProjection.face(place.plane(), place.width(), turn, side);
            if (!face.visible()) continue;
            HologramRenderer.projectLocal(g, face.plane(), alpha, layer - 8, () -> {
                g.pose().pushPose();
                try {
                    g.pose().translate(0, 0, layer - 8);
                    g.fill(0, 0, face.width(), place.height(), style.argb(.62f, 0x12313d));
                    corners(g, face.width(), place.height(), style.argb(.65f, HologramPalette.CYAN));
                } finally {
                    g.flush();
                    g.pose().popPose();
                }
            });
        }
    }

    private static void drawLocator(GuiGraphics g, Placement place, float time, float framework) {
        int x = place.width() / 2, y = place.height() / 2;
        if (time > 0) g.fill(x - 1, y - 1, x + 2, y + 2, 0xbef1ffff);
        for (int i = 0; i < 4; i++) {
            float visible = BackpackSession.ramp(time, i * 22, i * 22 + 30);
            int px = Math.round(x + (i % 2 == 0 ? -1 : 1) * x * framework);
            int py = Math.round(y + (i < 2 ? -1 : 1) * y * framework);
            int tint = HologramPalette.color(HologramPalette.CYAN, visible * (1 - framework));
            g.fill(px - 3, py, px + 4, py + 1, tint);
            g.fill(px, py - 3, px + 1, py + 4, tint);
        }
    }

    /** 旧菜单关闭布局，可通过渲染接口复用。 */
    public void drawClosing(GuiGraphics g, Minecraft client, float progress) {
        float closing = HologramPalette.ease(progress);
        if (closing >= 1 || layout == null || client.player == null) return;
        var closingPlacements = BackpackLayout.resolve(layout, g.guiWidth(), g.guiHeight(),
                HologramRenderer.configured(Effect.DEPTH), closing);
        Panel equipment = null;
        boolean avatar = false;
        for (var placement : closingPlacements) {
            var style = placement.style();
            if (!style.animated()) continue;
            if (placement.module() == Module.AVATAR) {
                drawAvatar(g, client, placement, 50, 1 - closing);
                avatar = true;
                continue;
            }
            if (placement.module() == Module.EQUIPMENT) {
                var cells = gear(placement, slots.getOrDefault(Module.EQUIPMENT, List.of()), -closing);
                equipment = new Panel(placement, cells);
                HologramRenderer.projectLocal(g, placement.plane(), 1 - closing, 0, () -> {
                    for (var cell : cells) {
                        g.pose().pushPose();
                        try {
                            g.pose().translate(cell.x(), cell.y(), 0);
                            corners(g, 18, 18, style.argb(.58f, HologramPalette.CYAN));
                        } finally {
                            g.pose().popPose();
                        }
                    }
                });
                continue;
            }
            HologramRenderer.projectLocal(g, placement.plane(), 1 - closing, 0, () ->
                    corners(g, placement.width(), placement.height(), style.argb(.28f, HologramPalette.CYAN)));
        }
        if (avatar && equipment != null) drawLinks(g, equipment, null, closing, 1 - closing);
    }

    private void drawBody(GuiGraphics g, Minecraft client, Panel panel, boolean storageControls, dev.arglasses.projection.HudStyle.Part storageSkin) {
        var place = panel.placement;
        var style = place.style();
        int w = place.width(), h = place.height();
        if (panel.module() == Module.AVATAR) {
            if (HologramRenderer.configured(Effect.SCAN)) {
                int center = w / 2;
                g.fill(center - 16, h - 6, center + 16, h - 5, style.argb(.48f, HologramPalette.CYAN));
                g.fill(center - 11, h - 4, center + 11, h - 3, style.argb(.24f, HologramPalette.CYAN));
            }
            return;
        }
        if (panel.module() == Module.EQUIPMENT) {
            HologramRenderer.armorCorners(g,dev.arglasses.projection.HudStyle.Part.EQUIPMENT,1,1,w-2,h-2);
            int tint = style.argb(.18f, HologramPalette.CYAN);
            var settings = ClientEvents.projection();
            for (var joint : new Joint[]{Joint.HELMET, Joint.GLASSES}) {
                var top = EquipmentRig.cell(joint, w, h, settings.gearHorizontal, settings.gearVertical,
                        style.animated() ? -lastOpening : 0);
                float x = top.x() + (joint == Joint.GLASSES ? 19 : -2);
                HologramRenderer.stroke(g, x, top.y(), x, h - top.y(), .65f, tint, .2f);
            }
            return;
        }
        if (panel.module() == Module.CRAFTING && expandedCraft && flip.result(now)) return;
        int layers = ClientEvents.projection().bagTransparencyLayers;
        if (HologramRenderer.configured(Effect.DEPTH) && layers > 1) {
            g.pose().pushPose();
            for (int layer = layers - 1; layer > 0; layer--) {
                g.pose().pushPose();
                g.pose().translate(0, 0, -layer * 8);
                corners(g, w, h, style.argb(.14f / layer, HologramPalette.CYAN));
                g.pose().popPose();
            }
            g.pose().popPose();
        }
        HologramRenderer.surface(g, 0, 0, w, h, style.tinted(HologramPalette.CYAN),
                style.opacity(), style.background(), style.glow(), style.animated() ? style.scan() : 0, panel.module().ordinal(),
                panel.module() == Module.CRAFTING ? dev.arglasses.projection.HudStyle.Part.CRAFT
                        : panel.module() == Module.STORAGE && storageSkin != null ? storageSkin
                        : dev.arglasses.projection.HudStyle.Part.BACKPACK);
        g.fill(4, 12, w - 4, 13, style.argb(presentation.interaction ? .32f : .20f, HologramPalette.CYAN));
        if (panel.module() == Module.STORAGE && storageControls) return;
        String title = switch (panel.module()) {
            case STORAGE -> "screen.arglasses.tray";
            case CRAFTING -> expandedCraft ? "holocraft.arglasses.workspace" : flip.result(now) ? "screen.arglasses.result_face" : "screen.arglasses.input_face";
            case HOTBAR -> "layout.arglasses.bag_hotbar";
            case EFFECTS -> "layout.arglasses.effects";
            default -> throw new IllegalStateException();
        };
        int reserved = panel.module() == Module.CRAFTING && !expandedCraft ? 36 : panel.module() == Module.STORAGE ? 26 : 6;
        g.drawString(client.font, client.font.plainSubstrByWidth(Component.translatable(title).getString(), Math.max(0, w - reserved - 5)),
                5, 3, style.argb(1, HologramPalette.ICE), false);
        if (panel.module() == Module.STORAGE && grid != null) {
            g.drawString(client.font, Integer.toString(grid.count()), w - 18, 3, style.argb(1, HologramPalette.CYAN), false);
            if (grid.maxScroll() > 0) {
                int track = Math.max(1, h - 21), grip = Math.max(3, track * grid.rows() / (grid.rows() + grid.maxScroll()));
                int top = 15 + (track - grip) * grid.firstRow() / grid.maxScroll();
                g.fill(w - 8, 15, w - 3, 15 + track, style.argb(.16f, HologramPalette.CYAN));
                g.fill(w - 8, top, w - 3, top + grip, style.argb(.84f, HologramPalette.CYAN));
            }
        } else if (panel.module() == Module.CRAFTING && !expandedCraft) {
            g.drawString(client.font, "R", w - 31, 3, style.argb(.8f, HologramPalette.ICE), false);
            g.drawString(client.font, expandedCraft ? "×" : "F", w - 13, 3, style.argb(.9f, HologramPalette.WARNING), false);
        } else if (panel.module() == Module.EFFECTS && client.player != null) {
            dev.arglasses.ui.EffectPanel.drawRows(g,client,style,w,h,16,1);
        }
    }

    private static void corners(GuiGraphics g, int w, int h, int color) {
        final int l = 8;
        g.fill(0, 0, l, 1, color); g.fill(0, 0, 1, l, color);
        g.fill(w - l, 0, w, 1, color); g.fill(w - 1, 0, w, l, color);
        g.fill(0, h - 1, l, h, color); g.fill(0, h - l, 1, h, color);
        g.fill(w - l, h - 1, w, h, color); g.fill(w - 1, h - l, w, h, color);
    }

    private void drawAvatar(GuiGraphics g, Minecraft client, Placement place, int z, float alpha) {
        var matrix = g.pose().last().pose();
        // 使用所有四角计算预览视口，滚转或缩放不会把模型原点挤到连线边界。
        float x0=Float.POSITIVE_INFINITY,y0=x0,x1=Float.NEGATIVE_INFINITY,y1=x1;
        for(int i=0;i<4;i++) {
            var p=place.screen((i&1)==0?0:place.width(),(i&2)==0?1:place.height()-6);
            matrix.transformPosition(p.x(),p.y(),0,viewTop);
            x0=Math.min(x0,viewTop.x);y0=Math.min(y0,viewTop.y);
            x1=Math.max(x1,viewTop.x);y1=Math.max(y1,viewTop.y);
        }
        var topScreen=viewTop.set(x0,y0,0);
        var bottomScreen=viewBottom.set(x1,y1,0);
        var style = place.style();
        float yaw = style.yaw() / 36f;
        if (style.animated()) yaw += (float)Math.sin(HologramPalette.animationMillis() / 1500.0) * .30f;
        float elapsed = Math.clamp((now - avatarFrame) * .001f, 0, .15f);
        avatarFrame = now;
        float response = (float)-Math.expm1(-16 * elapsed);
        avatarYaw += (desiredYaw - avatarYaw) * response;
        avatarPitch += (desiredPitch - avatarPitch) * response;
        final float viewYaw = yaw + avatarYaw;
        g.pose().pushPose();
        try {
            g.pose().setIdentity();
            g.pose().translate(0, 0, z);
            int modelScale = Math.max(1, Math.round(Math.min((bottomScreen.x - topScreen.x) * .57f, (bottomScreen.y - topScreen.y) * .49f)));
            g.setColor(1, 1, 1, alpha * style.opacity() * HologramPalette.opacity() * HologramPalette.info());
            joints.capture(client.player, () -> YsmBridge.preview(g, Math.round(topScreen.x), Math.round(topScreen.y),
                    Math.round(bottomScreen.x), Math.round(bottomScreen.y), modelScale, viewYaw,
                    style.pitch() / 45f + avatarPitch, client.player));
        } finally {
            g.setColor(1, 1, 1, 1);
            g.pose().popPose();
        }
    }

    /** 在原版 GUI 坐标下绘制连线。格子位置取本帧固定布局，终点取人物真实绘制姿态。 */
    private void drawLinks(GuiGraphics g, Panel panel, Slot hovered, float animation, float fade) {
        var p = panel.placement;
        var settings = ClientEvents.projection();
        float opening = p.style().animated() ? animation : 0;
        float base = settings.gearLineAlpha * p.style().opacity() * HologramPalette.opacity() * (1 - opening * .86f) * fade;
        if (base <= 0) return;
        var outer = g.pose().last().pose();
        g.pose().pushPose();
        try {
            g.pose().setIdentity();
            g.pose().translate(0, 0, FRONT_Z - 35);
            int theme = p.style().tinted(HologramPalette.CYAN);
            float elapsed=Math.clamp((now-linkFrame)*.001f,0,.1f);
            linkFrame=now;
            float blend=(float)-Math.expm1(-18*elapsed);
            var hotbar=panel(Module.HOTBAR);
            for (Joint slotJoint : EquipmentRig.joints()) {
                Panel source=slotJoint==Joint.MAIN_HAND?hotbar:panel;
                if(source==null) continue;
                Cell cell=null;
                for(var candidate:source.cells) {
                    if(EquipmentRig.visibleJoint(candidate.slot(),firstGlassesSlot,selectedHotbar)==slotJoint){
                        cell=candidate;
                        break;
                    }
                }
                if(cell==null) continue;
                Joint joint=slotJoint;
                if (joint == null) continue;
                boolean left = joint.ordinal() < 3;
                boolean active = hovered != null && hovered.index == cell.slot();
                int id=joint.ordinal();
                linkAlpha[id]+=((active ? 1 : 0)-linkAlpha[id])*blend;
                float alpha=base * linkAlpha[id] * (.80f + .70f*settings.gearHover);
                if (alpha<.016f) continue;
                boolean main=joint==Joint.MAIN_HAND;
                var start=source.placement.plane().project(cell.x()+(main?9:left?18:0)*cell.scale(),
                        cell.y()+(main?0:9)*cell.scale(),active?-.45f:0);
                outer.transformPosition(start.x(),start.y(),0,lineStart);
                var end=joints.point(joint);
                if(end==null || !lineStart.isFinite() || end.x<0 || end.y<0 || end.x>g.guiWidth() || end.y>g.guiHeight())
                    continue;
                boolean light=HologramRenderer.lightGeometry();
                int strands=light ? 2 : 3;
                int steps=light ? 9 : 14;
                for (int strand=0;strand<strands;strand++) {
                    float x=lineStart.x,y=lineStart.y;
                    float amplitude=(3+strand*1.25f)*Math.min(1,p.style().animationStrength());
                    int tint=HologramPalette.color(theme,Math.min(.97f,alpha)*(strand==0?1:.55f));
                    for (int step=1;step<=steps;step++) {
                        float t=(float)step/steps;
                        float envelope=4*t*(1-t);
                        float nextX=lineStart.x+(end.x-lineStart.x)*t;
                        float nextY=lineStart.y+(end.y-lineStart.y)*t+
                                envelope*(amplitude*waveNoise(id,strand,step,now*settings.gearSpeed/77.0)+(strand-1)*1.1f);
                        HologramRenderer.linkStroke(g,x,y,nextX,nextY,settings.gearLineWidth*(strand==0 ? .78f : .52f),
                                tint,light ? 0 : settings.gearLineGlow*.16f);
                        x=nextX; y=nextY;
                    }
                }
            }
            g.flush();
        } finally {
            g.pose().popPose();
        }
    }

    /** 时间轴在相邻随机采样之间平滑插值，每个波峰使用独立种子。 */
    static float waveNoise(int joint,int strand,int point,double clock) {
        long tick=(long)Math.floor(clock);
        float fraction=(float)(clock-tick);
        float t=fraction*fraction*(3-2*fraction);
        long identity=joint*102019L+strand*31337L+point*1531L;
        float a=noise(identity+tick*16411), b=noise(identity+(tick+1)*16411);
        return a+(b-a)*t;
    }

    private static float noise(long value) {
        value=(value^(value>>>17))*0x9e3779b97f4a7c15L;
        return ((value>>>41)&0xffff)/32767.5f-1;
    }

    private void drawCellFrame(GuiGraphics g,Transform style,Cell cell,Slot slot,
                               boolean hovered,boolean hotbar,float opacity,boolean animated) {
        opacity*=HologramPalette.opacity();
        g.pose().pushPose();
        try {
            g.pose().translate(cell.x(),cell.y(),0);
            g.pose().scale(cell.scale(),cell.scale(),1);
            boolean gear=BackpackLayout.slotModule(slot.index,firstGlassesSlot)==Module.EQUIPMENT;
            int rim=HologramPalette.color(style.tinted(hovered || hotbar ? HologramPalette.ICE : HologramPalette.CYAN),
                    opacity*(hovered || hotbar ? .88f : .47f)*style.border());
            // 渲染和交点都使用当前格面深度，仍映射到原有的 18×18 局部区域。
            float lift = interaction.hover(slot.index);
            float face = cellDepth(slot.index);
            HologramRenderer.cavity(g,0,0,18,18,face,gear ? 6.8f : 4.9f,1.85f,
                    HologramPalette.color(HologramPalette.GLASS,opacity*.52f*style.background()),
                    HologramPalette.color(0x1f607e,opacity*(hovered?.62f:.39f)*style.border()),
                    rim, (hotbar ? style.glow() : lift * ClientEvents.projection().hoverGlow * HologramRenderer.adaptiveGlow()),0);
            float pulse = clickRipples ? interaction.pulse(slot.index, now) : 0;
            if (pulse > 0) {
                float inset = 8*pulse;
                HologramRenderer.stroke(g,inset,inset,18-inset,inset,.8f,
                        HologramPalette.color(HologramPalette.ICE,opacity*pulse*.7f),0);
            }
            if (animated && HologramRenderer.configured(Effect.SCAN)) {
                int y=2+Math.floorMod(now/85+slot.index,14);
                HologramRenderer.stroke(g,2,y,16,y,.52f,
                        HologramPalette.color(HologramPalette.CYAN,.16f*opacity*style.scan()),0);
            }
        } finally { g.pose().popPose(); }
    }

    private void drawCellItem(GuiGraphics g,Transform style,Cell cell,Slot slot,SlotPainter painter,float opacity) {
        g.pose().pushPose();
        try {
            HologramRenderer.itemDepth(g.pose(), cellDepth(slot.index));
            g.pose().translate(cell.x(),cell.y(),0);
            g.pose().scale(cell.scale(),cell.scale(),1);
            if(slot.index==firstGlassesSlot && !slot.hasItem())
                dev.arglasses.ui.EquipmentSlots.glassesIcon(g,0,0,style.argb(.7f,HologramPalette.ICE));
            // 单片眼镜已在烘焙模型的 GUI 变换中居中。
            g.pose().translate(1-slot.x,1-slot.y,-1);
            g.setColor(1,1,1,opacity*HologramPalette.opacity()*HologramPalette.info());
            try { painter.render(g,slot); }
            finally { g.setColor(1,1,1,1); }
        } finally { g.pose().popPose(); }
    }
}
