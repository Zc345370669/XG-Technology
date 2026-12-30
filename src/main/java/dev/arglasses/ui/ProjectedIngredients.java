package dev.arglasses.ui;

import dev.arglasses.hologram.ProjectionFeedback;
import dev.arglasses.projection.HologramRenderer;
import dev.arglasses.projection.HudStyle;
import dev.arglasses.projection.SpatialPlane;
import dev.arglasses.ui.backpack.BackpackCanvas;
import dev.arglasses.ui.window.HologramChrome;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.joml.Vector2f;
import org.lwjgl.glfw.GLFW;

/** JEI 目录沿用布局设置和全息投影。仅绘制当前页，并用最后一帧的几何处理输入。 */
public final class ProjectedIngredients {
    public record Bookmark(ItemStack icon,Runnable openRecipe,Runnable remove) {}

    public interface Catalog {
        String query();
        void search(String text);
        List<ItemStack> items();
        void recipe(ItemStack item, boolean uses);
        default boolean hasBookmarks() { return false; }
        default int revision() { return 0; }
        default List<Bookmark> favorites() { return List.of(); }
        default void favorite(ItemStack stack) {}
        default boolean overlayEnabled() { return true; }
        default boolean canToggleCheat() { return false; }
        default boolean cheatEnabled() { return false; }
        default void toggleCheat() {}
        default boolean take(ItemStack item, boolean single) { return false; }
    }
    private static Catalog provider;

    public static void bind(Catalog catalog) { provider = catalog; }

    private final Vector2f fitScratch = new Vector2f();
    private Catalog observed;
    private String query;
    private List<ItemStack> items = List.of();
    private List<Bookmark> bookmarks = List.of();
    private SpatialPlane plane;
    private IngredientGrid grid;
    private int first, requestedFirst;
    private long opened;
    private boolean favorites, minimized, expanded, active;
    private SpatialPlane tab;
    private static final int TITLE_HEIGHT = 13;
    private LayoutSettings.Layout editing;
    private int dragButton = -1;
    private double dragX, dragY;

    static boolean large(Minecraft mc) {
        return switch (ClientEvents.projection().jeiView) {
            case LARGE -> true;
            case NORMAL -> false;
            case AUTO -> mc.player!=null && mc.player.getAbilities().instabuild;
        };
    }

    private boolean largeWindow(Minecraft mc) { return expanded || large(mc); }

    private LayoutSettings.Layout layout(Minecraft mc) {
        return editing == null ? ClientEvents.backpackLayout(SpaceBackpack.third(mc)) : editing;
    }

    private static boolean grip(IngredientGrid grid,SpatialPlane.Point p) {
        return p.y()>=grid.height()-12 && Math.abs(p.x()-grid.width()/2f)<7;
    }

    boolean drag(double dx,double dy,int button) {
        if (editing==null || button!=dragButton) return false;
        dragX+=dx;
        dragY+=dy;
        var style=editing.get(LayoutSettings.Element.JEI);
        if (button==0) {
            editing=editing.edit(LayoutSettings.Element.JEI,style.move((float)dragX,(float)dragY));
            dragX=dragY=0;
        } else {
            int w=(int)dragX,h=(int)dragY;
            if (w!=0 || h!=0) {
                var size=editing.sizes().getOrDefault(LayoutSettings.Element.JEI,new LayoutSettings.Size(grid.width(),grid.height()));
                editing=editing.resize(LayoutSettings.Element.JEI,new LayoutSettings.Size(size.width()+w,size.height()+h));
                dragX-=w;
                dragY-=h;
            }
        }
        return true;
    }

    boolean release(int button) {
        if (editing==null || dragButton!=button) return false;
        ClientEvents.saveBackpack(editing,SpaceBackpack.third(Minecraft.getInstance()));
        editing=null;
        dragButton=-1;
        return true;
    }
    private int revision, category;
    private double wheel;
    private static final String[] CATEGORIES={"all","blocks","gear","food","misc"};

    /** 只有自动停靠时才预留侧栏。使用同一背包画布完成绘制和命中，不写回玩家布局。 */
    int canvasWidth(int width) {
        var options=layout(Minecraft.getInstance());
        var style=options.get(LayoutSettings.Element.JEI);
        if (minimized || provider==null || failed && provider==observed || nativeView || !docked(style,width) || !style.visible()
                || !dev.arglasses.craft.HoloCraftConfig.JEI.get()) return width;
        try {
            if (!provider.overlayEnabled()) return width;
            var size=options.sizes().get(LayoutSettings.Element.JEI);
            int requested=size==null || expanded
                    ? IngredientGrid.widthFor(width,largeWindow(Minecraft.getInstance())) : size.width();
            return Math.max(width*45/100,Math.round(width-requested*style.scale()-10+Math.min(0,style.x())));
        } catch (RuntimeException | LinkageError error) { fail(error); return width; }
    }

    /** 小范围拖动仍属于右侧停靠区，不能因一个像素的偏移失去避让。 */
    private static boolean docked(LayoutSettings.Transform style,int viewport) {
        return style.x()>-viewport*.20f;
    }

    private static int kind(ItemStack item) {
        if (item.getItem() instanceof net.minecraft.world.item.BlockItem) return 1;
        if (item.has(net.minecraft.core.component.DataComponents.FOOD)) return 3;
        if (item.isDamageableItem() || item.getItem() instanceof net.minecraft.world.item.Equipable) return 2;
        return 4;
    }

    /** 只在宿主搜索、类别和收藏变更时重新筛选。按物品索引后再核对组件。 */
    private void refresh(String current) {
        var matches=provider.items();
        if (!provider.hasBookmarks()) favorites=false;
        if (favorites) {
            var index=new java.util.IdentityHashMap<net.minecraft.world.item.Item,List<ItemStack>>();
            if (!current.isBlank()) for (var stack:matches)
                index.computeIfAbsent(stack.getItem(),key->new java.util.ArrayList<>()).add(stack);
            bookmarks=provider.favorites().stream().filter(entry -> {
                var stack=entry.icon();
                if (category!=0 && kind(stack)!=category) return false;
                if (current.isBlank()) return true;
                var variants=index.get(stack.getItem());
                return variants!=null && variants.stream().anyMatch(other->ItemStack.isSameItemSameComponents(stack,other));
            }).toList();
            items=bookmarks.stream().map(Bookmark::icon).toList();
        } else {
            bookmarks=List.of();
            items=category==0 ? matches : matches.stream().filter(stack->kind(stack)==category).toList();
        }
        if (!current.equals(query)) { requestedFirst=0; wheel=0; }
        query=current;
        revision=provider.revision();
    }
    private boolean focused, failed, nativeView;

    boolean visible() { return plane != null && observed == provider && provider != null; }
    SpatialPlane plane() { return visible() ? plane : null; }
    SpatialPlane.Point filterPoint(boolean star) { return plane.project(star ? grid.width()/2-8 : 0, -grid.height()/2+TITLE_HEIGHT+19); }
    SpatialPlane.Point chromePoint(int button) {
        return plane.project(grid.width()/2f-30+12*button,-grid.height()/2f+6);
    }
    SpatialPlane.Point restorePoint() { return tab == null ? null : tab.project(0,0); }
    SpatialPlane.Point titlePoint() { return plane.project(-grid.width()/2f+12,-grid.height()/2f+6); }
    SpatialPlane.Point gripPoint() { return plane.project(0,grid.height()/2-6); }
    SpatialPlane.Point modePoint() { return plane.project(-grid.width()/2+7,grid.height()/2-6); }
    int visibleRows() { return grid.rows(); }
    int visibleColumns() { return grid.columns(); }
    int rowOffset() { return first; }
    SpatialPlane.Point searchPoint() { return plane.project(0, -grid.height()*.5 + TITLE_HEIGHT + 5); }
    boolean cheatActive() { return provider != null && provider.cheatEnabled(); }
    SpatialPlane.Point cheatPoint() { return plane.project(grid.width()/4,grid.height()/2-6); }
    SpatialPlane.Point firstPoint() { return plane.project(-grid.width()*.5 + IngredientGrid.INSET + 5,
            -grid.height()*.5 + IngredientGrid.HEADER + 5); }
    /** 开启新背包会话时恢复接管，Alt 往返仍共享本次窗口状态。 */
    void newSession() {
        minimized = expanded = active = nativeView = false;
        hide();
    }

    void hide() {
        plane = null;
        tab = null;
        focused = false;
        opened = 0;
        editing = null;
        dragButton = -1;
    }

    private void fail(Throwable error) {
        failed = true;
        hide();
        com.mojang.logging.LogUtils.getLogger().warn("JEI projection unavailable; restoring host layout",error);
    }

    void render(GuiGraphics g, Minecraft mc, BackpackCanvas canvas, int mouseX, int mouseY) {
        render(g,mc,canvas,mouseX,mouseY,null);
    }

    void observe(GuiGraphics g,Minecraft mc,BackpackCanvas canvas,BackpackCanvas.Presentation frame) {
        render(g,mc,canvas,-1,-1,frame);
    }

    private void render(GuiGraphics g,Minecraft mc,BackpackCanvas canvas,int mouseX,int mouseY,
                        BackpackCanvas.Presentation frame) {
        if (provider != observed) {
            observed = provider;
            query = null;
            failed = false;
            hide();
        }
        var options = layout(mc);
        var style = options.get(LayoutSettings.Element.JEI);
        if (failed || nativeView || provider == null || !style.visible() || !dev.arglasses.craft.HoloCraftConfig.JEI.get()) {
            hide();
            return;
        }
        try {
            if (!provider.overlayEnabled()) { hide(); return; }
            if (minimized) {
                plane = null;
                tab = SpatialPlane.create(g.guiWidth()-25,g.guiHeight()-19,0,1,0,-8,0,420,42);
                HologramRenderer.projectLocal(g,tab,style.opacity()*(frame==null?1:frame.progress()),0,() -> {
                    g.fill(-20,-7,20,7,0xd010303c);
                    var b = new HologramChrome.Area(-20,-7,40,14);
                    HologramChrome.button(g,mc.font,b,"JEI ↗",tabHit(mouseX,mouseY),0xffadf4ff);
                });
                return;
            }
            tab = null;
            String current = provider.query();
            if (!current.equals(query) || revision!=provider.revision()) refresh(current);
            int cell = Math.clamp(Math.round(18 + style.arc() * 3), 12, 27);
            var size = options.sizes().get(LayoutSettings.Element.JEI);
            boolean large=largeWindow(mc);
            int rail = IngredientGrid.widthFor(g.guiWidth(),large);
            int height = Math.min(size == null || expanded ? IngredientGrid.heightFor(g.guiHeight(),large) : size.height(), g.guiHeight()-8);
            float scale = style.scale(), y = g.guiHeight()*(large ? .50f : .66f)+style.y();
            int width = size == null || expanded ? rail : size.width();
            if (docked(style,g.guiWidth())) {
                float margin = height*scale*.5f+3;
                float occupied = canvas.occupiedRight(y-margin,y+margin,fitScratch);
                width = Math.min(width,(int)((g.guiWidth()+Math.min(0,style.x())-occupied-10)/scale));
            }
            if (width<56) { hide(); return; }
            var nextGrid = IngredientGrid.fit(Math.min(width,g.guiWidth()-8),
                    Math.max(IngredientGrid.HEADER+IngredientGrid.FOOTER+cell,height),cell);
            if (nextGrid.capacity() == 0) { hide(); return; }
            grid = nextGrid;
            first = Math.min(grid.maxFirst(items.size()), requestedFirst / grid.columns() * grid.columns());
            requestedFirst=first;
            float halfWidth = grid.width()*.5f, halfHeight = grid.height()*.5f;
            float x = g.guiWidth()-halfWidth*scale-4+style.x();
            var avoid = ClientEvents.avoidExternal("jei",g,
                    new dev.arglasses.display.HudSpace.Rectangle(x,y,halfWidth*scale,halfHeight*scale),true);
            // 手动布局保留其原始偏移，避让和边界夹紧只作用于这一帧。
            if (docked(style,g.guiWidth())) x += avoid.x();
            y += docked(style,g.guiWidth()) ? avoid.y() : 0;
            x = HologramChrome.fitCenter(x,halfWidth*scale,g.guiWidth(),3);
            y = HologramChrome.fitCenter(y,halfHeight*scale,g.guiHeight(),3);
            long now = net.minecraft.Util.getMillis();
            if (opened == 0) opened = now;
            float entrance = style.animated() ? Math.clamp((now-opened)/180f,.15f,1f) : 1f;
            float swayX=frame==null ? 0 : frame.swayX()*.55f*style.parallax();
            float swayY=frame==null ? 0 : frame.swayY()*.55f*style.parallax();
            float push=frame==null ? 0 : frame.pushZ()*.55f;
            float progress=frame==null ? 1 : frame.progress();
            var next = ProjectionFeedback.pose(style,frame==null ? .3f : 0).plane(x+swayX,y+swayY,
                    style.depth()+push,scale*(.9f+.1f*entrance),style.pitch(),style.yaw()-8,style.roll(),420,
                    Math.max(halfWidth,halfHeight),style.perspective())
                    .fit(halfWidth,halfHeight,1,g.guiWidth(),g.guiHeight(),3,fitScratch);
            boolean cheatAvailable = frame==null && provider.canToggleCheat();
            boolean cheat = cheatAvailable && provider.cheatEnabled();
            plane = next;
            SpatialPlane.Point hover = frame == null ? point(mouseX,mouseY) : null;
            HologramRenderer.projectLocal(g,next,style.opacity()*entrance*progress*(active || hover != null ? 1f : .87f),0,
                    ()->draw(g,mc,style,grid,items,bookmarks,first,query,focused,cheatAvailable,cheat,category,
                            provider.hasBookmarks(),favorites,hover,expanded));
            if (frame!=null) return;
            ItemStack hovered = itemAt(mouseX,mouseY);
            if (!hovered.isEmpty()) g.renderTooltip(mc.font,hovered,mouseX,mouseY);
            else {
                var point = point(mouseX,mouseY);
                if (point!=null && point.y()>=TITLE_HEIGHT+14 && point.y()<IngredientGrid.HEADER)
                    g.renderTooltip(mc.font,Component.translatable("layout.arglasses.jei."+
                            (point.x()<15 ? "mod" : point.x()>=grid.width()-15 ? provider.hasBookmarks() ? "stars" : "native" : CATEGORIES[category])),mouseX,mouseY);
                else if (point!=null && grip(grid,point))
                    g.renderTooltip(mc.font,Component.translatable("layout.arglasses.jei.resize"),mouseX,mouseY);
                else if (point!=null && cheatAvailable && cheatButton(point))
                    g.renderTooltip(mc.font,Component.translatable("layout.arglasses.jei.cheat"),mouseX,mouseY);
                else if (point!=null && point.y()>=grid.height()-12 && point.x()<grid.width()/2f)
                    g.renderTooltip(mc.font,Component.translatable("layout.arglasses.jei.mode"),mouseX,mouseY);
            }
        } catch (RuntimeException | LinkageError error) { fail(error); }
    }

    static void preview(GuiGraphics g, Minecraft mc, LayoutSettings.Transform style, LayoutSettings.Size size) {
        int cell = Math.clamp(Math.round(18+style.arc()*3),12,27);
        var sample = IngredientGrid.fit(size.width(),size.height(),cell);
        HologramRenderer.screen(g,style.panel(),()->draw(g,mc,style,sample,
                List.of(new ItemStack(net.minecraft.world.item.Items.CRAFTING_TABLE),
                        new ItemStack(net.minecraft.world.item.Items.REDSTONE),
                        new ItemStack(net.minecraft.world.item.Items.OBSERVER)),List.of(),0,"",false,true,false,0,true,false,null,false));
    }

    private static void draw(GuiGraphics g,Minecraft mc,LayoutSettings.Transform style,IngredientGrid grid,
                             List<ItemStack> items,List<Bookmark> bookmarks,int first,String query,boolean focused,boolean cheatAvailable,boolean cheat,int category,boolean supported,boolean favorites,SpatialPlane.Point hover,boolean expanded) {
        int x = -grid.width()/2, y = -grid.height()/2;
        HologramRenderer.surface(g,x,y,grid.width(),grid.height(),style.color(),1,style.background(),
                style.glow(),style.scan(),12,HudStyle.Part.JEI);
        int titleColor = style.argb(1,focused ? 0xffffff : 0x99e9ff);
        g.fill(x,y,x+grid.width(),y+TITLE_HEIGHT,style.argb(.62f,0x143541));
        g.drawString(mc.font,"JEI",x+4,y+2,titleColor,false);
        for (int i=0;i<3;i++) {
            int controlX=grid.width()-36+12*i;
            var area=new HologramChrome.Area(x+controlX,y,12,TITLE_HEIGHT);
            String icon=i==0?"−":i==1?(expanded?"◈":"□"):"×";
            HologramChrome.button(g,mc.font,area,icon,
                    hover!=null && hover.y()<TITLE_HEIGHT && hover.x()>=controlX && hover.x()<controlX+12,titleColor);
        }
        if (query.isEmpty()) g.drawString(mc.font,mc.font.plainSubstrByWidth(
                Component.translatable("layout.arglasses.jei.search").getString(),grid.width()-8),x+4,y+TITLE_HEIGHT+3,titleColor,false);
        else g.drawString(mc.font,mc.font.plainSubstrByWidth(query,grid.width()-8),x+4,y+TITLE_HEIGHT+3,titleColor,false);
        g.drawString(mc.font,"@",x+4,y+TITLE_HEIGHT+16,titleColor,false);
        var label=Component.translatable("layout.arglasses.jei."+CATEGORIES[category]).getString();
        g.drawCenteredString(mc.font,mc.font.plainSubstrByWidth(label,grid.width()-32),0,y+TITLE_HEIGHT+16,titleColor);
        if (supported) g.drawString(mc.font,favorites?"★":"☆",x+grid.width()-13,y+TITLE_HEIGHT+16,
                favorites ? style.argb(1,0xffdb78) : titleColor,false);
        for (int i=0; i<grid.capacity() && first+i<items.size(); i++) {
            int cellX = x+IngredientGrid.INSET+i%grid.columns()*grid.cell();
            int cellY = y+IngredientGrid.HEADER+i/grid.columns()*grid.cell();
            float icon = Math.min(1.4f,(grid.cell()-2)/16f);
            g.pose().pushPose();
            try {
                g.pose().translate(cellX+(grid.cell()-16*icon)/2,cellY+(grid.cell()-16*icon)/2,0);
                g.pose().scale(icon,icon,1);
                g.renderItem(items.get(first+i),0,0);
            } finally { g.pose().popPose(); }
            if (first+i<bookmarks.size() && bookmarks.get(first+i).openRecipe()!=null)
                g.drawString(mc.font,"R",cellX+1,cellY+1,0xffffe39d,true);
        }
        int footer = y+grid.height()-22;
        String count=(items.isEmpty()?0:first+1)+"/"+items.size();
        if (mc.font.width(count)<=grid.width()-28) g.drawCenteredString(mc.font,count,0,footer,titleColor);
        g.drawString(mc.font,"<",x+4,footer,style.argb(1,0x99e9ff),false);
        g.drawString(mc.font,"...",x+3,footer+10,style.argb(1,0x99e9ff),false);
        g.drawCenteredString(mc.font,"↔",0,footer+10,titleColor);
        if (cheatAvailable) g.drawString(mc.font,cheat ? "◆" : "◇",x+grid.width()-10,footer+10,
                style.argb(1,cheat ? 0xffc77d : 0x99e9ff),false);
        g.drawString(mc.font,">",x+grid.width()-10,footer,style.argb(1,0x99e9ff),false);
    }

    private SpatialPlane.Point point(double x,double y) {
        if (!visible()) return null;
        var p = plane.intersect(x,y);
        float px=p.x()+grid.width()/2, py=p.y()+grid.height()/2;
        return px>=0 && px<grid.width() && py>=0 && py<grid.height() ? new SpatialPlane.Point(px,py) : null;
    }

    private Bookmark bookmarkAt(SpatialPlane.Point point) {
        int cell=grid.itemAt(point.x(),point.y());
        return cell>=0 && first+cell<bookmarks.size() ? bookmarks.get(first+cell) : null;
    }

    ItemStack itemAt(double x,double y) {
        var p = point(x,y);
        if (p == null) return ItemStack.EMPTY;
        int cell = grid.itemAt(p.x(),p.y());
        return cell >= 0 && first+cell < items.size() ? items.get(first+cell) : ItemStack.EMPTY;
    }

    private boolean tabHit(double x, double y) {
        if (tab == null) return false;
        var p = tab.intersect(x,y);
        return new HologramChrome.Area(-20,-7,40,14).contains(p.x(),p.y());
    }

    boolean ownsCatalog() { return visible() || minimized && tab != null && !nativeView && !failed; }

    boolean covers(double x,double y) { return point(x,y) != null || tabHit(x,y); }
    void defocus() { active = focused = false; }

    boolean scroll(double x,double y,double dy) {
        if (point(x,y)==null || dy==0) return false;
        wheel+=Math.clamp(dy,-20d,20d);
        int rows=(int)wheel;
        wheel-=rows;
        requestedFirst=Math.clamp(requestedFirst-rows*grid.columns(),0,grid.maxFirst(items.size()));
        return true;
    }

    private boolean cheatButton(SpatialPlane.Point point) {
        return point.y()>=grid.height()-12 && point.x()>=grid.width()/2f+7;
    }

    boolean click(double x,double y,int button) {
        if (tabHit(x,y)) {
            if (button==0) { minimized=false; active=true; opened=0; }
            return true;
        }
        var p = point(x,y);
        active = p!=null;
        focused = p!=null && p.y()>=TITLE_HEIGHT && p.y()<TITLE_HEIGHT+14;
        if (p==null) return false;
        if (p.y()<TITLE_HEIGHT) {
            int control = (int)p.x() - (grid.width()-36);
            if (button==0 && control>=24) { nativeView=true; hide(); }
            else if (button==0 && control>=12) { expanded=!expanded; opened=0; }
            else if (button==0 && control>=0) { minimized=true; hide(); }
            else if (control<0 && (button==0 || button==1)) {
                var mc=Minecraft.getInstance();
                if (button==1) {
                    ClientEvents.saveBackpack(layout(mc).reset(LayoutSettings.Element.JEI),SpaceBackpack.third(mc));
                    expanded=false;
                } else if (!layout(mc).get(LayoutSettings.Element.JEI).locked()) {
                    editing=layout(mc);
                    dragX=dragY=0;
                    dragButton=button;
                }
            }
            return true;
        }
        try {
            if (focused) { if (button==1) provider.search(""); return true; }
            if (p.y()<IngredientGrid.HEADER) {
                if (p.x()<15) {
                    focused=true;
                    if (!query.startsWith("@")) provider.search("@"+query);
                } else if (p.x()>=grid.width()-15) {
                    if (provider.hasBookmarks()) favorites=!favorites;
                } else category=Math.floorMod(category+(button==1?-1:1),CATEGORIES.length);
                query=null;
                return true;
            }
            if (button==2 && provider.hasBookmarks()) {
                var entry=bookmarkAt(p);
                var target=itemAt(x,y);
                if (entry!=null) entry.remove().run();
                else if (!target.isEmpty()) provider.favorite(target);
                return true;
            }
        } catch (RuntimeException | LinkageError error) { fail(error); return true; }
        if (button<=1 && grip(grid,p)) {
            var mc=Minecraft.getInstance();
            if (!layout(mc).get(LayoutSettings.Element.JEI).locked()) {
                editing=layout(mc);
                dragX=dragY=0;
                dragButton=button;
            }
            return true;
        }
        if (button==1 && p.y()>=grid.height()-12 && p.x()<grid.width()/2f) {
            var preferences=ClientEvents.editProjection();
            preferences.jeiView=switch (preferences.jeiView) {
                case AUTO -> large(Minecraft.getInstance()) ? dev.arglasses.projection.ProjectionSettings.JeIView.NORMAL
                        : dev.arglasses.projection.ProjectionSettings.JeIView.LARGE;
                case NORMAL -> dev.arglasses.projection.ProjectionSettings.JeIView.LARGE;
                case LARGE -> dev.arglasses.projection.ProjectionSettings.JeIView.AUTO;
            };
            ClientEvents.saveProjection(preferences);
            return true;
        }
        if (button>1) return true;
        if (p.y()>=grid.height()-IngredientGrid.FOOTER) {
            if (button!=0) return true;
            if (p.y()>=grid.height()-12) {
                if (grip(grid,p)) return true;
                if (cheatButton(p)) {
                    try { if (provider.canToggleCheat()) provider.toggleCheat(); }
                    catch (RuntimeException | LinkageError error) { fail(error); }
                } else { nativeView=true; hide(); }
            } else if (p.x()<grid.width()/2f)
                requestedFirst = Math.max(0,requestedFirst-grid.capacity());
            else
                requestedFirst = Math.min(grid.maxFirst(items.size()),requestedFirst+grid.capacity());
            return true;
        }
        var stack = itemAt(x,y);
        if (stack.isEmpty()) return true;
        try {
            var entry=bookmarkAt(p);
            if (entry!=null && entry.openRecipe()!=null && button==0) entry.openRecipe().run();
            else if (entry!=null && entry.openRecipe()!=null) provider.recipe(stack,true);
            else if (!provider.take(stack,button==1)) provider.recipe(stack,button==1);
        } catch (RuntimeException | LinkageError error) { fail(error); }
        return true;
    }

    boolean key(int key) {
        if (!visible() || !focused) return false;
        try {
            if (key==GLFW.GLFW_KEY_BACKSPACE) {
                String text = provider.query();
                if (!text.isEmpty()) provider.search(text.substring(0,text.offsetByCodePoints(text.length(),-1)));
            }
        } catch (RuntimeException | LinkageError error) { fail(error); }
        if (key==GLFW.GLFW_KEY_ESCAPE || key==GLFW.GLFW_KEY_ENTER) focused=false;
        return true;
    }

    boolean type(char character) {
        if (!visible() || !focused) return false;
        try {
            String text = provider.query();
            if (!Character.isISOControl(character) && text.length()<96) provider.search(text+character);
        } catch (RuntimeException | LinkageError error) { fail(error); }
        return true;
    }
}
