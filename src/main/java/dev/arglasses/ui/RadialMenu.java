package dev.arglasses.ui;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.arglasses.ARGlasses;
import dev.arglasses.client.camera.BirdLensRig;
import dev.arglasses.client.camera.ReconWindow;
import dev.arglasses.core.config.FusionConfig;
import dev.arglasses.equipment.Equipment;
import dev.arglasses.projection.ProjectionSettings.Feature;
import dev.arglasses.reconbird.client.BirdCameraView;
import dev.arglasses.reconbird.client.HologramMapScreen;
import dev.arglasses.reconbird.network.WheelCommandPayload;
import dev.arglasses.reconbird.registry.BirdItems;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import org.lwjgl.glfw.GLFW;

/** 主盘与子盘使用同一组动作、命中检测和退出流程。服务器权限由原有交互及机械鸟包验证。 */
@EventBusSubscriber(modid = ARGlasses.ID, value = Dist.CLIENT)
public final class RadialMenu extends Screen {
    private enum Page { ROOT, MORE, ROUTES, EYE, BIRD, BIRD_TASK, MAP, SCAN, COMBAT, STORAGE, CRAFTING, CONFIG, FAVORITES }

    private enum Action {
        MORE("…",Page.MORE), ROUTES("→",Page.ROUTES), PILOT("▶"), EYE("◇", Page.EYE), BIRD("△", Page.BIRD), MAP("▦", Page.MAP), SCAN("◎"),
        BACKPACK("▤"), COMBAT("⊕", Page.COMBAT), CONFIG("⚙", Page.CONFIG), FAVORITES("*",Page.FAVORITES),
        SCAN_MENU("◎",Page.SCAN), BAG_MENU("▤",Page.STORAGE), TECH_MENU("+"),
        CRAFT_MENU("◇",Page.CRAFTING), CRAFT_GRID("▦"), CRAFT_BOOK("≡"), CRAFT_SEARCH("⌕"), CRAFT_FAVORITES("*"), CRAFT_RECENT("↻"), CRAFT_SETTINGS("⚙"),
        SMART("⚙"), PRESETS("⇄"), NOTICES("i"), SORT_BAG("↕"), STACK_BAG("≡"), TRANSFER_BAG("⇣"), SEARCH_BAG("⌕"),
        WAREHOUSE("▤"), BIND_CONTAINER("+"), BIND_NEAR("◎"), QUICK_DEPOSIT("⇣"),
        SCENE_LOCK("⊡"), AVOIDANCE("↔"), IDENTIFICATION("⊙"), LENS("◉"), PERF("≈"), BINDS("⌨"),
        TECH_STORAGE("▤"),TECH_SCAN("◎"),TECH_COMMS("◉"),TECH_ID("⊙"),TECH_POWER("△"),TECH_NAV("◇"),TECH_OPTICS("⊡"),
        HUD("◈"), EQUIPMENT("+"), EDITOR("⋮"), PHYSICS("≈"), DETAILS("i"), LOCK("⊙"), LEAD("↗"),
        DEPLOY("▲"), VIEW("◉"), WINDOW("▣"), LOOK("↔"), CENTER("·"), TASK("→", Page.BIRD_TASK),
        ORBIT("↻"), FIXED("◌"), FOLLOW("⇢"), HOVER("◦"), PATROL("⋯"), RECALL("↶"), RECOVER("↓"), RETURN("⌂"),
        EXPLORE("◇"),ESCAPE("↑"),VEIL("◌"),TABLE("▧"), ATLAS("▦"), TOP("□"), PLAYER("▲"), LOCATE_BIRD("△"), NAV("◇"), CLEAR("×"), DEATHS("◇"), MAP_SHARE("↔"), SETTINGS("⚙");

        final String icon;
        final Page page;
        final KeyMapping shortcut;
        Action(String icon) { this(icon, null); }
        Action(String icon, Page page) {
            this.icon=icon;
            this.page=page;
            this.shortcut=page == null ? new KeyMapping("radial.arglasses."+id(), KeyConflictContext.IN_GAME,
                    InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN,
                    "key.categories.arglasses.radial."+group(this.name())) : null;
        }
        String id() { return name().toLowerCase(Locale.ROOT); }
        Component title() { return label(id()); }

        Action canonical() {
            return switch (this) {
                case NAV -> ATLAS;
                case EQUIPMENT -> TECH_MENU;
                default -> this;
            };
        }

        private static String group(String name) {
            return switch(name) {
                case "DEPLOY","ORBIT","FIXED","FOLLOW","HOVER","PATROL","RECALL","RECOVER","RETURN" -> "bird";
                case "VIEW","WINDOW","LOOK","CENTER" -> "camera";
                case "TABLE","ATLAS","TOP","PLAYER","LOCATE_BIRD","NAV","CLEAR" -> "map";
                case "LOCK","LEAD","DETAILS" -> "combat";
                default -> "visor";
            };
        }
    }

    private static final KeyMapping OPEN = new KeyMapping("radial.arglasses.open", KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_G, "key.categories.arglasses.radial");
    private static final KeyMapping BIRD_OPEN = new KeyMapping("radial.arglasses.bird_shortcut", KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, "key.categories.arglasses.radial.bird");

    private static List<Action> defaults(Page page) {
        return switch(page) {
            // 打开界面的操作直接进入目标，F8、E 和 V 保留各自的主入口。
            case ROOT -> List.of(Action.SCAN,Action.EXPLORE,Action.TABLE,Action.BIRD,Action.TECH_MENU,Action.MAP,Action.ROUTES,Action.ESCAPE);
            case MORE -> List.of(Action.EYE,Action.CONFIG,Action.BAG_MENU,Action.COMBAT,Action.SCAN_MENU,Action.LENS,Action.FAVORITES,Action.WAREHOUSE);
            case ROUTES -> List.of(Action.ATLAS,Action.TABLE,Action.EXPLORE,Action.CLEAR,Action.VEIL,Action.ESCAPE);
            case EYE -> List.of(Action.HUD,Action.SCENE_LOCK,Action.EDITOR,Action.PHYSICS,Action.AVOIDANCE,Action.SMART);
            case BIRD -> List.of(Action.DEPLOY,Action.PILOT,Action.VIEW,Action.WINDOW,Action.LOOK,Action.CENTER,Action.TASK,Action.RECOVER);
            case BIRD_TASK -> List.of(Action.ORBIT,Action.FIXED,Action.FOLLOW,Action.HOVER,Action.PATROL,Action.RECALL,Action.RETURN);
            case MAP -> List.of(Action.TABLE,Action.ATLAS,Action.TOP,Action.PLAYER,Action.LOCATE_BIRD,Action.DEATHS,Action.MAP_SHARE,Action.PERF);
            case SCAN -> List.of(Action.SCAN,Action.TECH_SCAN,Action.IDENTIFICATION);
            case COMBAT -> List.of(Action.LOCK,Action.LEAD,Action.DETAILS,Action.SCAN,Action.PRESETS,Action.NOTICES);
            case STORAGE -> List.of(Action.WAREHOUSE,Action.BIND_CONTAINER,Action.BIND_NEAR,Action.QUICK_DEPOSIT,
                    Action.SEARCH_BAG,Action.SORT_BAG,Action.STACK_BAG,Action.TRANSFER_BAG,Action.CRAFT_MENU);
            case CRAFTING -> List.of(Action.CRAFT_GRID,Action.CRAFT_BOOK,Action.CRAFT_SEARCH,Action.CRAFT_FAVORITES,Action.CRAFT_RECENT,Action.CRAFT_SETTINGS);
            case CONFIG -> List.of(Action.SMART,Action.IDENTIFICATION,Action.LENS,Action.PERF,Action.NOTICES,Action.BINDS,Action.SETTINGS,Action.FAVORITES);
            case FAVORITES -> List.of();
        };
    }
    /** 打开和关闭只响应物理按下沿。Screen 与 NeoForge 都会收到同一次键盘事件，
     * 因此键盘开关只在 InputEvent.Key 分发一次，忽略重复和松开。 */
    private static Action recent;
    private static final java.util.Map<Action,net.minecraft.resources.ResourceLocation> GLYPHS=new java.util.EnumMap<>(Action.class);
    static {
        for(var a:defaults(Page.ROOT)) GLYPHS.put(a,dev.arglasses.ARGlasses.id("textures/gui/vector/"+a.id()+".png"));
    }

    private Page page;
    private final net.minecraft.client.multiplayer.ClientLevel world;
    private final int releaseButton;
    private final boolean wornAtOpen;
    private long opened = System.nanoTime();
    private final java.util.ArrayDeque<Page> parentPages=new java.util.ArrayDeque<>();
    private static final java.util.EnumMap<Action,Long> LAST_EXECUTION=new java.util.EnumMap<>(Action.class);
    private static net.minecraft.client.multiplayer.ClientLevel executionWorld;
    private int mouseX, mouseY;
    private float shiftX, shiftY, pulse;
    private int selected = -1;
    private List<Action> ordered = List.of();
    private boolean ignoreOpeningRelease;

    private RadialMenu(Minecraft mc, Page page, int releaseButton) {
        super(label("title"));
        this.world=mc.level;
        this.page=page;
        this.releaseButton=releaseButton;
        this.wornAtOpen=Equipment.kind(Equipment.worn(mc.player))!=null;
        this.ignoreOpeningRelease=releaseButton>=0;
        OpticAudio.play("open");
        reloadOrder();
    }

    private void reloadOrder() {
        var configured=page==Page.FAVORITES ? FusionConfig.RADIAL_FAVORITES.get() : savedOrder(page);
        var defaults=defaults(page);
        var list=new java.util.ArrayList<Action>();
        for (String id:configured.split(",",16)) {
            try {
                Action action=Action.valueOf(id).canonical();
                if ((page==Page.FAVORITES ? action.page==null : defaults.contains(action)||page==Page.ROOT&&action.page==null) && !list.contains(action))
                    list.add(action);
            } catch(IllegalArgumentException ignored) {
                // 忽略其他版本存下的动作 ID。
            }
        }
        for(Action action:defaults) if(!list.contains(action)) list.add(action);
        var client = Minecraft.getInstance();
        if (page==Page.ROOT&&list.size()>8) {
            list.subList(8,list.size()).clear();
            if(!list.contains(Action.ESCAPE))list.set(7,Action.ESCAPE);
        }
        if(page==Page.BIRD&&BirdCameraView.ownedBird(client)!=null)list.remove(Action.DEPLOY);
        ordered=List.copyOf(list);
    }

    private static String orderKey(Page p){return p==Page.ROOT?"ROOT5":p.name();}
    private static String savedOrder(Page section) {
        for(String entry:FusionConfig.RADIAL_ORDER.get().split(";",16))
            if(entry.startsWith(orderKey(section)+":")) return entry.substring(orderKey(section).length()+1);
        return "";
    }

    private void updateOrder(List<Action> actions) {
        String orders=java.util.Arrays.stream(FusionConfig.RADIAL_ORDER.get().split(";",16))
                .filter(entry -> !entry.isBlank() && !entry.startsWith(orderKey(page)+":"))
                .collect(java.util.stream.Collectors.joining(";"));
        FusionConfig.RADIAL_ORDER.set(orders+";"+orderKey(page)+":"+encode(actions));
        FusionConfig.CLIENT.save();
        reloadOrder();
    }

    private void toggleFavorite(Action action) {
        if (action.page != null) return;
        var values = new java.util.LinkedHashSet<String>();
        for (String id : FusionConfig.RADIAL_FAVORITES.get().split(",", 16)) {
            if (id.isBlank()) continue;
            try { values.add(Action.valueOf(id).canonical().name()); }
            catch (IllegalArgumentException unknown) { values.add(id); }
        }
        String key = action.canonical().name();
        if (!values.remove(key) && values.size() < 8) values.add(key);
        FusionConfig.RADIAL_FAVORITES.set(String.join(",", values));
        FusionConfig.CLIENT.save();
        reloadOrder();
    }

    private static String encode(List<Action> values) {
        return values.stream().map(Action::name).collect(java.util.stream.Collectors.joining(","));
    }

    private static Component label(String key) { return Component.translatable("radial.arglasses."+key); }
    private static boolean active(Minecraft mc) {
        return mc.screen == null && mc.level != null && mc.player != null && mc.player.isAlive() && !mc.player.isSpectator()
                && mc.isWindowActive() && mc.mouseHandler.isMouseGrabbed();
    }

    @SubscribeEvent public static void register(RegisterKeyMappingsEvent e) {
        e.register(OPEN);
        e.register(BIRD_OPEN);
        for (Action action : Action.values()) if (action.shortcut!=null) e.register(action.shortcut);
    }

    @SubscribeEvent(priority=EventPriority.HIGH) public static void mouse(InputEvent.MouseButton.Pre e) {
        var mc=Minecraft.getInstance();
        if(e.getAction()==GLFW.GLFW_PRESS&&OPEN.matchesMouse(e.getButton())&&active(mc)){
            mc.setScreen(new RadialMenu(mc,Page.ROOT,e.getButton()));
            e.setCanceled(true);
        }
    }

    @SubscribeEvent public static void zoom(InputEvent.MouseScrollingEvent e) {
        var mc=Minecraft.getInstance();
        if(BirdCameraView.hasBirdCamera(mc)&&mc.getCameraEntity() instanceof dev.arglasses.reconbird.entity.ReconBirdEntity bird
            &&!Screen.hasControlDown()&&mc.screen==null&&BirdLensRig.adjust(bird,e.getScrollDeltaY())){e.setCanceled(true);return;}
        if(Screen.hasControlDown() && e.getScrollDeltaY()!=0 && BirdLensRig.zoom(Minecraft.getInstance(),e.getScrollDeltaY()))
            e.setCanceled(true);
    }

    @SubscribeEvent public static void keyboard(InputEvent.Key e) {
        var mc=Minecraft.getInstance();
        if(e.getAction()!=GLFW.GLFW_PRESS)return;
        boolean root=OPEN.matches(e.getKey(),e.getScanCode());
        boolean bird=BIRD_OPEN.matches(e.getKey(),e.getScanCode());
        if(!root&&!bird)return;
        if(mc.screen instanceof RadialMenu menu)menu.onClose();
        else if(active(mc))mc.setScreen(new RadialMenu(mc,root?Page.ROOT:Page.BIRD,-1));
    }

    @SubscribeEvent public static void shortcuts(ClientTickEvent.Post e) {
        var mc=Minecraft.getInstance();
        for (Action action: Action.values()) {
            if (action.shortcut==null) continue;
            boolean pressed=false;
            while (action.shortcut.consumeClick()) pressed=true;
            if (pressed && active(mc)) execute(mc,action);
        }
    }

    @Override public void tick() {
        if (minecraft.level!=world || minecraft.player==null || !minecraft.player.isAlive() || !minecraft.isWindowActive() || wornAtOpen&&Equipment.kind(Equipment.worn(minecraft.player))==null) onClose();
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void renderBackground(GuiGraphics gui,int x,int y,float tick) { gui.fill(0,0,width,height,0x44000d14); }

    private float cx() { return width*(.5f+FusionConfig.RADIAL_X.get().floatValue()); }
    private float cy() { return height*(.5f+FusionConfig.RADIAL_Y.get().floatValue()); }
    private float radius() {
        return Math.min(Math.min(cx(),width-cx())-10, Math.min(cy(),height-cy())-12)
                * Math.min(1f,FusionConfig.RADIAL_SCALE.get().floatValue()*.91f);
    }
    private int hit(double x,double y) {
        double dx=x-cx(),dy=y-cy(), distance=Math.hypot(dx,dy), radius=radius();
        double dead=radius*.35/FusionConfig.RADIAL_SENSITIVITY.get();
        if (distance<dead || distance>radius*1.13) return -1;
        int size=ordered.size();
        if(size==0) return -1;
        double angle=(Math.atan2(dy,dx)+Math.PI/2)*size/(2*Math.PI);
        int candidate=Math.floorMod((int)Math.floor(angle+.5),size);
        double slack=.07/FusionConfig.RADIAL_SENSITIVITY.get();
        if (selected>=0 && selected<size && Math.abs(Math.IEEEremainder(angle-selected,size))<.5+slack)
            return selected;
        return candidate;
    }

    @Override public void render(GuiGraphics gui,int mx,int my,float dt) {
        super.render(gui,mx,my,dt);
        var mc=minecraft;
        if (mc.player==null) return;
        List<Action> actions=ordered;
        int next=hit(mx,my);
        if (selected!=next) { selected=next; pulse=0; }
        pulse += (1-pulse)*.22f;
        long elapsed=System.nanoTime()-opened;
        float amount=(float)(1-Math.exp(-elapsed/1e8*FusionConfig.RADIAL_SPEED.get()));
        float inertia=FusionConfig.RADIAL_INERTIA.get().floatValue();
        shiftX+=(Math.clamp((mouseX-mx)*inertia*.18f,-5,5)-shiftX)*.23f;
        shiftY+=(Math.clamp((mouseY-my)*inertia*.18f,-5,5)-shiftY)*.23f;
        mouseX=mx; mouseY=my;
        float cx=cx(),cy=cy(),radius=radius()*amount;
        boolean[] available=new boolean[actions.size()];
        int count=actions.size();
        var bird=BirdCameraView.ownedBird(mc);
        if (count==0) { gui.drawCenteredString(font,label("no_favorites"),(int)cx,(int)cy,0xffc8f6ff); return; }
        gui.flush();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        var buffer=Tesselator.getInstance().begin(VertexFormat.Mode.QUADS,DefaultVertexFormat.POSITION_COLOR);
        var matrix=gui.pose().last().pose();
        for (int i=0;i<count;i++) {
            var action=actions.get(i);
            available[i]=allowed(mc,action,bird);
            boolean focus=available[i] && selected==i;
            double angle=-Math.PI/2+i*2*Math.PI/count;
            float inner=radius*(focus?.36f-.05f*pulse:.36f), outer=radius*(focus?.97f+.04f*pulse:.94f);
            int base=fade(focus?0xcc16657a:available[i]?0xbd123b4a:0xbb26313a,FusionConfig.RADIAL_BACKGROUND.get()*amount);
            if(action==Action.ESCAPE)base=fade(focus?0xedab361a:0xd46e271e,amount);
            int stroke=fade(action==Action.ESCAPE?0xffff794c:focus?0xeebfffff:0xc068d8e5,FusionConfig.RADIAL_GLOW.get()*amount);
            for (int n=0;n<12;n++) {
                double a=angle-Math.PI/count+.028+(2*Math.PI/count-.056)*n/12;
                double b=angle-Math.PI/count+.028+(2*Math.PI/count-.056)*(n+1)/12;
                quad(buffer,matrix,cx+shiftX*1.35f+1.5f,cy+shiftY*1.35f+2.5f,inner,outer+1,a,b,fade(base,.4));
                quad(buffer,matrix,cx+shiftX,cy+shiftY,inner,outer,a,b,base);
                if(focus){
                    float expands=(float)Math.sin(Math.PI*(n+.5)/12);
                    quad(buffer,matrix,cx+shiftX,cy+shiftY,outer-radius*.16f*expands*pulse,outer,
                         a,b,fade(stroke,.12*expands*pulse));
                }
                float sweep=inner+(outer-inner)*(elapsed/12_000_000L%110)/110;
                if (sweep>inner+1 && available[i]) quad(buffer,matrix,cx,cy,sweep-.6f,sweep,a,b,fade(stroke,.18));
                if (available[i]) {
                    quad(buffer,matrix,cx,cy,outer-1.4f,outer,a,b,stroke);
                    if(n==5||n==6||action==recent)quad(buffer,matrix,cx,cy,inner,inner+1.8f,a,b,stroke);
                    if(n%3==1)quad(buffer,matrix,cx,cy,outer-5,outer-3,a,a+.008,stroke);
                }
            }
        }
        BufferUploader.drawWithShader(buffer.buildOrThrow());
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
        for (int i=0;i<count;i++) {
            var action=actions.get(i);
            double angle=-Math.PI/2+i*2*Math.PI/count;
            int x=(int)(cx+Math.cos(angle)*radius*.66), y=(int)(cy+Math.sin(angle)*radius*.66);
            int color=fade(!available[i]?0xff80939d:selected==i||highlight(bird,action)?0xfffff8b0:0xffc0effa,
                    FusionConfig.RADIAL_TEXT.get()*amount);
            float icon=FusionConfig.RADIAL_ICON.get().floatValue();
            gui.pose().pushPose();
            var glyph=GLYPHS.get(action);
            if(glyph!=null){
                int side=(int)Math.clamp(radius*.19*icon*(selected==i?1+.12*pulse:1),10,34);
                gui.pose().translate(x-side*.5,y-side*.8,0);
                gui.pose().scale(side/64f,side/64f,1);
                RenderSystem.enableBlend();
                gui.setColor(1,1,1,available[i]?amount:amount*.34f);
                gui.blit(glyph,0,0,0,0,64,64,64,64);
                gui.setColor(1,1,1,1);
            }else{
                gui.pose().translate(x,y-10,0);
                gui.pose().scale(icon,icon,1);
                gui.drawCenteredString(font,action.icon,0,0,color);
            }
            gui.pose().popPose();
            var text=action.title();
            float scale=Math.min(1,radius*.51f/Math.max(1,font.width(text)));
            gui.pose().pushPose();gui.pose().translate(x,y+7,0);gui.pose().scale(scale,scale,1);
            gui.drawCenteredString(font,text,0,0,action==Action.ESCAPE?0xffffab81:color);
            gui.pose().popPose();
        }
        var title=page==Page.ROOT?getTitle():label(page.name().toLowerCase(Locale.ROOT));
        gui.drawCenteredString(font,title,(int)cx,(int)cy-13,0xffcef8ff);
        var instruction=selected<0?label(parentPages.isEmpty()?"cancel":"back"):
                available[selected]?label("click"):unavailable(mc,actions.get(selected),bird);
        gui.drawCenteredString(font,instruction,(int)cx,(int)cy+1,selected>=0&&!available[selected]?0xfff0b38c:0xff7fbcca);
        if(page==Page.ROOT)gui.drawCenteredString(font,label("aux"),(int)cx,(int)cy+14,0xff9de6c0);
        if (bird!=null && (page==Page.BIRD||page==Page.BIRD_TASK))
            gui.drawCenteredString(font,bird.activityLabel(),
                    (int)cx,(int)cy+14,0xff9de6c0);
    }

    private static void quad(com.mojang.blaze3d.vertex.BufferBuilder buffer,org.joml.Matrix4f matrix,
                             float x,float y,float near,float far,double a,double b,int color) {
        buffer.addVertex(matrix,x+(float)Math.cos(a)*near,y+(float)Math.sin(a)*near,0).setColor(color);
        buffer.addVertex(matrix,x+(float)Math.cos(a)*far,y+(float)Math.sin(a)*far,0).setColor(color);
        buffer.addVertex(matrix,x+(float)Math.cos(b)*far,y+(float)Math.sin(b)*far,0).setColor(color);
        buffer.addVertex(matrix,x+(float)Math.cos(b)*near,y+(float)Math.sin(b)*near,0).setColor(color);
    }

    private static int fade(int color,double gain) {
        return color&0xffffff | ((int)((color>>>24)*Math.clamp(gain,0,1)))<<24;
    }
    private void choose(double x,double y) {
        int picked=hit(x,y);
        if (picked<0) { back(); return; }
        var action=ordered.get(picked);
        if (!allowed(minecraft,action)) {
            feedback(minecraft,unavailable(minecraft,action,BirdCameraView.ownedBird(minecraft)));
            // 已经释放打开键，仍可用鼠标选另一条指令或退出。
            OpticAudio.play("deny");
            return;
        }
        recent=action; OpticAudio.play("accept");
        if (action.page!=null) { parentPages.push(page); changePage(action.page); return; }
        if (action==Action.SETTINGS) { minecraft.setScreen(new RadialSettings()); return; }
        onClose();
        execute(minecraft,action);
    }

    @Override public boolean mouseReleased(double x,double y,int button) {
        if (button==releaseButton && ignoreOpeningRelease) {
            ignoreOpeningRelease=false;
            return true;
        }
        if (OPEN.matchesMouse(button)) { onClose(); return true; }
        if (button==1) {
            int i=hit(x,y);
            if(i>=0&&hasShiftDown()&&ordered.get(i).page==null){
                var action=ordered.get(i);
                parentPages.clear();changePage(Page.ROOT);
                var next=new java.util.ArrayList<>(ordered);
                if(!next.contains(action)){
                    int slot=next.get(6)==Action.ESCAPE?5:6;
                    next.set(slot,action);updateOrder(next);
                }
            }else if(i>=0)toggleFavorite(ordered.get(i));
            else if(page==Page.ROOT){parentPages.push(page);changePage(Page.MORE);}
            else back();
            return true;
        }
        if (button==0) {
            choose(x,y);
            return true;
        }
        return true;
    }
    @Override public boolean mouseScrolled(double x,double y,double dx,double dy) {
        if (hasControlDown() && page!=Page.FAVORITES && ordered.size()>1) {
            int index=hit(x,y);
            if(index>=0 && dy!=0) {
                var next=new java.util.ArrayList<>(ordered);
                java.util.Collections.swap(next,index,Math.floorMod(index+(dy>0?-1:1),next.size()));
                updateOrder(next);
            }
        }
        return true;
    }
    @Override public void onClose(){
        selected=-1;parentPages.clear();OpticAudio.play("close");super.onClose();
    }
    private void changePage(Page next) {
        page=next; selected=-1; pulse=0; opened=System.nanoTime(); reloadOrder();
    }

    private void back() {
        if (parentPages.isEmpty()) onClose();
        else changePage(parentPages.pop());
    }

    @Override public boolean keyPressed(int key,int scan,int modifiers) {
        if (key==GLFW.GLFW_KEY_BACKSPACE) { back(); return true; }
        if(key==GLFW.GLFW_KEY_ESCAPE){back();return true;}
        // 返回 false 才能让 KeyboardHandler 继续派发带 PRESS / REPEAT 区别的输入事件。
        if(OPEN.matches(key,scan)||BIRD_OPEN.matches(key,scan))return false;
        if(key==GLFW.GLFW_KEY_TAB){if(page==Page.ROOT){parentPages.push(page); changePage(Page.MORE);}else back();return true;}
        return super.keyPressed(key,scan,modifiers);
    }

    private static boolean allowed(Minecraft mc,Action action) { return allowed(mc,action,BirdCameraView.ownedBird(mc)); }
    private static boolean allowed(Minecraft mc,Action action,dev.arglasses.reconbird.entity.ReconBirdEntity bird) {
        boolean visor=Equipment.kind(Equipment.worn(mc.player))!=null;
        return switch (action) {
            case BIRD, SETTINGS, CONFIG, FAVORITES, SMART, BINDS -> true;
            case DEPLOY -> hand(mc)!=null;
            case PILOT, VIEW, ORBIT, FIXED, FOLLOW, HOVER, PATROL, RECALL, RETURN, TASK -> bird!=null;
            case RECOVER -> bird!=null && mc.player.distanceToSqr(bird)<=16;
            case LOOK, CENTER -> BirdCameraView.hasBirdCamera(mc);
            case WINDOW, LOCATE_BIRD -> visor && bird!=null;
            case BACKPACK, SEARCH_BAG, CRAFT_MENU, CRAFT_GRID, CRAFT_BOOK, CRAFT_SEARCH, CRAFT_FAVORITES, CRAFT_RECENT, CRAFT_SETTINGS -> visor && SpaceBackpack.interceptInventory(mc);
            case SCAN -> visor && ClientEvents.scanGameplay(mc) && ClientEvents.allows(Feature.PULSE);
            default -> visor;
        };
    }

    private static Component unavailable(Minecraft mc,Action action,dev.arglasses.reconbird.entity.ReconBirdEntity bird) {
        return label(switch(action) {
            case DEPLOY -> "needs_item";
            case LOOK, CENTER -> "needs_view";
            case RECOVER -> bird==null?"needs_bird":"too_far";
            case PILOT, VIEW, ORBIT, FIXED, FOLLOW, HOVER, PATROL, RECALL, RETURN, TASK -> "needs_bird";
            case WINDOW, LOCATE_BIRD -> bird==null?"needs_bird":"needs_visor";
            case SCAN, BACKPACK -> "needs_visor";
            default -> "needs_visor";
        });
    }

    private static void feedback(Minecraft mc,Component message) {
        if (mc.player!=null) mc.player.displayClientMessage(message,true);
    }

    private static void execute(Minecraft mc,Action action) {
        action = action.canonical();
        var bird=BirdCameraView.ownedBird(mc);
        if (!allowed(mc,action,bird)) { feedback(mc,unavailable(mc,action,bird)); return; }
        if (executionWorld!=mc.level) { executionWorld=mc.level; LAST_EXECUTION.clear(); }
        long now=System.nanoTime();
        Long previous=LAST_EXECUTION.get(action);
        if (previous!=null && now-previous>=0 && now-previous<220_000_000L) {
            OpticAudio.play("deny");feedback(mc,label("cooling"));return;
        }
        LAST_EXECUTION.put(action,now);
        if(action==Action.SCAN){
            var start=dev.arglasses.scan.Targets.start(mc,ClientEvents.projection(),false);
            if(start!=dev.arglasses.scan.Targets.Start.STARTED){
                feedback(mc,label(start==dev.arglasses.scan.Targets.Start.COOLDOWN?"cooling":"invalid"));return;
            }
        }else run(mc,action);
        if (mc.screen==null) feedback(mc,Component.translatable("radial.arglasses.selected",action.title()));
    }

    private static boolean highlight(dev.arglasses.reconbird.entity.ReconBirdEntity bird,Action action) {
        if (bird==null) return action==Action.HUD && !ClientEvents.visorPaused();
        return switch(action) {
            case ORBIT -> bird.telemetryTask().equals("ORBIT_PLAYER");
            case FIXED -> bird.telemetryTask().equals("ORBIT_FIXED");
            case FOLLOW -> (bird.telemetryFlags()&1)!=0;
            case RECALL -> (bird.telemetryFlags()&2)!=0;
            case HOVER -> bird.getVisualFlightState()==dev.arglasses.reconbird.module.flight.FlightState.HOVERING;
            case HUD -> !ClientEvents.visorPaused();
            default -> false;
        };
    }

    private static InteractionHand hand(Minecraft mc) {
        for (var hand:InteractionHand.values()) if (mc.player.getItemInHand(hand).is(BirdItems.RECON_BIRD.get())) return hand;
        return null;
    }

    private static void run(Minecraft mc, Action action) {
        switch(action) {
            case DEPLOY -> {
                var hand=hand(mc);
                if (hand!=null && mc.gameMode!=null) mc.gameMode.useItem(mc.player,hand);
            }
            case PILOT -> {
                if(!BirdCameraView.exitWithEscape(mc))BirdCameraView.enter(mc,BirdCameraView.ownedBird(mc),true);
            }
            case VIEW -> BirdCameraView.cameraToggle(mc);
            case LOOK -> BirdLensRig.toggle(BirdCameraView.ownedBird(mc));
            case CENTER -> BirdLensRig.center(BirdCameraView.ownedBird(mc));
            case WINDOW -> ReconWindow.toggleMinimized();
            case ORBIT -> BirdCameraView.command(mc,WheelCommandPayload.ORBIT);
            case FIXED -> BirdCameraView.command(mc,WheelCommandPayload.ORBIT_FIXED);
            case FOLLOW -> BirdCameraView.command(mc,WheelCommandPayload.FOLLOW);
            case HOVER -> BirdCameraView.command(mc,WheelCommandPayload.HOVER);
            case RECALL -> BirdCameraView.command(mc,WheelCommandPayload.RECALL);
            case RECOVER -> BirdCameraView.command(mc,WheelCommandPayload.RECOVER);
            case RETURN -> BirdCameraView.command(mc,WheelCommandPayload.RETURN_HOME);
            case PATROL -> BirdCameraView.patrolEditor(mc);
            case HUD -> ClientEvents.toggleVisor();
            case EDITOR -> mc.setScreen(new LayoutEditor(ClientEvents.layout()));
            case TECH_MENU -> mc.setScreen(new TechTerminal());
            case TECH_STORAGE, TECH_SCAN, TECH_COMMS, TECH_ID, TECH_POWER, TECH_NAV, TECH_OPTICS ->
                    mc.setScreen(new TechTerminal(dev.arglasses.core.smart.PlayerTech.Module.values()[action.ordinal()-Action.TECH_STORAGE.ordinal()]));
            case SMART -> mc.setScreen(SmartScreens.settings(null));
            case PRESETS -> mc.setScreen(new EquipmentPresets());
            case NOTICES -> mc.setScreen(SmartScreens.history(null));
            case IDENTIFICATION -> mc.setScreen(new dev.arglasses.client.camera.IdentificationScreen(null));
            case LENS -> mc.setScreen(new BirdLensScreen(null));
            case PERF -> mc.setScreen(new dev.arglasses.reconbird.client.MapSettingsScreen(null));
            case BINDS -> mc.setScreen(new net.minecraft.client.gui.screens.options.controls.KeyBindsScreen(null,mc.options));
            case SCENE_LOCK -> SmartCore.lock();
            case AVOIDANCE -> {
                var option=dev.arglasses.core.smart.SmartSettings.AVOID;
                option.set(!option.get());FusionConfig.CLIENT.save();
            }
            case SORT_BAG -> SmartScreens.bagCommand(1,0);
            case STACK_BAG -> SmartScreens.bagCommand(2,0);
            case TRANSFER_BAG -> SmartScreens.bagCommand(3,0);
            case SEARCH_BAG -> BackpackScreen.openSearch(mc);
            case WAREHOUSE -> BackpackScreen.openWarehouse(mc);
            case BIND_CONTAINER -> dev.arglasses.warehouse.client.WarehousePanel.bindLooked(mc);
            case BIND_NEAR -> BackpackScreen.openWarehouse(mc, dev.arglasses.warehouse.client.WarehousePanel.Page.NETWORK);
            case QUICK_DEPOSIT -> dev.arglasses.warehouse.client.WarehousePanel.quickDeposit(mc);
            case BACKPACK -> SpaceBackpack.toggle(mc);
            case CRAFT_GRID -> BackpackScreen.openCraft(mc, "CRAFT");
            case CRAFT_BOOK -> BackpackScreen.openCraft(mc, "ALL");
            case CRAFT_SEARCH -> BackpackScreen.openCraft(mc, "SEARCH");
            case CRAFT_FAVORITES -> BackpackScreen.openCraft(mc, "FAVORITES");
            case CRAFT_RECENT -> BackpackScreen.openCraft(mc, "RECENT");
            case CRAFT_SETTINGS -> mc.setScreen(new HoloCraftSettingsScreen(null));
            case LOCK -> dev.arglasses.scan.Targets.toggleLock();
            case DETAILS -> ClientEvents.display().toggleDetails();
            case PHYSICS -> {
                var p=ClientEvents.projection(); p.physicsFeedback=!p.physicsFeedback; ClientEvents.saveProjection(p);
            }
            case LEAD -> {
                var p=ClientEvents.projection();
                if (!p.enabled.remove(Feature.LEAD)) p.enabled.add(Feature.LEAD);
                ClientEvents.saveProjection(p);
            }
            case ESCAPE,EXPLORE -> dev.arglasses.sandbox.FieldGuide.open(action==Action.ESCAPE);
            case VEIL -> dev.arglasses.sandbox.FieldGuide.hide();
            case TABLE -> dev.arglasses.sandbox.Controls.openTable();
            case ATLAS -> mc.setScreen(new HologramMapScreen(HologramMapScreen.Command.OPEN));
            case TOP -> mc.setScreen(new HologramMapScreen(HologramMapScreen.Command.TOP));
            case PLAYER -> mc.setScreen(new HologramMapScreen(HologramMapScreen.Command.PLAYER));
            case LOCATE_BIRD -> mc.setScreen(new HologramMapScreen(HologramMapScreen.Command.BIRD));
            case CLEAR -> ClientEvents.selectMapWaypoint(null);
            case DEATHS -> mc.setScreen(new MapPrivacyScreen(true));
            case MAP_SHARE -> mc.setScreen(new MapPrivacyScreen(false));
            case SETTINGS -> mc.setScreen(new RadialSettings());
            default -> { }
        }
    }
}
