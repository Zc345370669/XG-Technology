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
    private enum Page { ROOT, EYE, BIRD, BIRD_TASK, MAP, COMBAT, CONFIG, FAVORITES }

    private enum Action {
        EYE("◇", Page.EYE), BIRD("△", Page.BIRD), MAP("▦", Page.MAP), SCAN("◎"),
        BACKPACK("▤"), COMBAT("⊕", Page.COMBAT), CONFIG("⚙", Page.CONFIG), FAVORITES("*",Page.FAVORITES),
        HUD("◈"), EQUIPMENT("+"), EDITOR("⋮"), PHYSICS("≈"), DETAILS("i"), LOCK("⊙"), LEAD("↗"),
        DEPLOY("▲"), VIEW("◉"), WINDOW("▣"), LOOK("↔"), CENTER("·"), TASK("→", Page.BIRD_TASK),
        ORBIT("↻"), FIXED("◌"), FOLLOW("⇢"), HOVER("◦"), PATROL("⋯"), RECALL("↶"), RECOVER("↓"), RETURN("⌂"),
        ATLAS("▦"), TOP("□"), PLAYER("▲"), LOCATE_BIRD("△"), NAV("◇"), CLEAR("×"), SETTINGS("⚙");

        final String icon;
        final Page page;
        final KeyMapping shortcut;
        Action(String icon) { this(icon, null); }
        Action(String icon, Page page) {
            this.icon=icon;
            this.page=page;
            this.shortcut=page == null ? new KeyMapping("radial.arglasses."+id(), KeyConflictContext.IN_GAME,
                    InputConstants.Type.KEYSYM, this.name().equals("ATLAS") ? GLFW.GLFW_KEY_F8 : GLFW.GLFW_KEY_UNKNOWN,
                    "key.categories.arglasses.radial."+group(this.name())) : null;
        }
        String id() { return name().toLowerCase(Locale.ROOT); }
        Component title() { return label(id()); }

        private static String group(String name) {
            return switch(name) {
                case "DEPLOY","ORBIT","FIXED","FOLLOW","HOVER","PATROL","RECALL","RECOVER","RETURN" -> "bird";
                case "VIEW","WINDOW","LOOK","CENTER" -> "camera";
                case "ATLAS","TOP","PLAYER","LOCATE_BIRD","NAV","CLEAR" -> "map";
                case "LOCK","LEAD","DETAILS" -> "combat";
                default -> "visor";
            };
        }
    }

    private static final KeyMapping OPEN = new KeyMapping("radial.arglasses.open", KeyConflictContext.IN_GAME,
            InputConstants.Type.MOUSE, GLFW.GLFW_MOUSE_BUTTON_MIDDLE, "key.categories.arglasses.radial");
    private static final KeyMapping BIRD_OPEN = new KeyMapping("radial.arglasses.bird_shortcut", KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_U, "key.categories.arglasses.radial.bird");

    private static final List<List<Action>> PAGES = List.of(
            List.of(Action.EYE, Action.BIRD, Action.MAP, Action.SCAN, Action.BACKPACK, Action.COMBAT, Action.CONFIG, Action.FAVORITES),
            List.of(Action.HUD, Action.SCAN, Action.BACKPACK, Action.EQUIPMENT, Action.EDITOR, Action.PHYSICS, Action.ATLAS),
            List.of(Action.DEPLOY, Action.VIEW, Action.WINDOW, Action.LOOK, Action.CENTER, Action.TASK, Action.RECOVER),
            List.of(Action.ORBIT, Action.FIXED, Action.FOLLOW, Action.HOVER, Action.PATROL, Action.RECALL, Action.RETURN),
            List.of(Action.ATLAS, Action.TOP, Action.PLAYER, Action.LOCATE_BIRD, Action.NAV, Action.CLEAR),
            List.of(Action.LOCK, Action.LEAD, Action.DETAILS, Action.SCAN),
            List.of(Action.EDITOR, Action.EQUIPMENT, Action.PHYSICS, Action.SETTINGS), List.of());

    private Page page;
    private final net.minecraft.client.multiplayer.ClientLevel world;
    private final int releaseButton;
    private final KeyMapping releaseKey;
    private long opened = System.nanoTime();
    private final java.util.ArrayDeque<Page> parentPages=new java.util.ArrayDeque<>();
    private static final java.util.EnumMap<Action,Long> LAST_EXECUTION=new java.util.EnumMap<>(Action.class);
    private static net.minecraft.client.multiplayer.ClientLevel executionWorld;
    private int mouseX, mouseY;
    private float shiftX, shiftY, pulse;
    private int selected = -1;
    private List<Action> ordered = List.of();
    private boolean fromHold, ignoreOpeningRelease;

    private RadialMenu(Minecraft mc, Page page, int releaseButton, KeyMapping releaseKey) {
        super(label("title"));
        this.world=mc.level;
        this.page=page;
        this.releaseButton=releaseButton;
        this.releaseKey=releaseKey;
        this.fromHold=!FusionConfig.RADIAL_TOGGLE.get();
        this.ignoreOpeningRelease=!fromHold;
        reloadOrder();
    }

    private void reloadOrder() {
        var configured=page==Page.FAVORITES ? FusionConfig.RADIAL_FAVORITES.get() : savedOrder(page);
        var defaults=PAGES.get(page.ordinal());
        var list=new java.util.ArrayList<Action>();
        for (String id:configured.split(",",16)) {
            try {
                Action action=Action.valueOf(id);
                if ((page==Page.FAVORITES ? action.page==null : defaults.contains(action)) && !list.contains(action))
                    list.add(action);
            } catch(IllegalArgumentException ignored) {
                // 忽略其他版本存下的动作 ID。
            }
        }
        for(Action action:defaults) if(!list.contains(action)) list.add(action);
        ordered=List.copyOf(list);
    }

    private static String savedOrder(Page section) {
        for(String entry:FusionConfig.RADIAL_ORDER.get().split(";",16))
            if(entry.startsWith(section.name()+":")) return entry.substring(section.name().length()+1);
        return "";
    }

    private void updateOrder(List<Action> actions) {
        String orders=java.util.Arrays.stream(FusionConfig.RADIAL_ORDER.get().split(";",16))
                .filter(entry -> !entry.isBlank() && !entry.startsWith(page.name()+":"))
                .collect(java.util.stream.Collectors.joining(";"));
        FusionConfig.RADIAL_ORDER.set(orders+";"+page.name()+":"+encode(actions));
        FusionConfig.CLIENT.save();
        reloadOrder();
    }

    private void toggleFavorite(Action action) {
        if (action.page!=null) return;
        var values=new java.util.ArrayList<>(List.of(FusionConfig.RADIAL_FAVORITES.get().split(",",16)));
        values.removeIf(String::isBlank);
        if(!values.remove(action.name()) && values.size()<8) values.add(action.name());
        FusionConfig.RADIAL_FAVORITES.set(String.join(",",values));
        FusionConfig.CLIENT.save();
        reloadOrder();
    }

    private static String encode(List<Action> values) {
        return values.stream().map(Action::name).collect(java.util.stream.Collectors.joining(","));
    }

    private static Component label(String key) { return Component.translatable("radial.arglasses."+key); }
    private static boolean active(Minecraft mc) {
        return mc.screen == null && mc.level != null && mc.player != null && mc.player.isAlive() && !mc.player.isSpectator()
                && mc.mouseHandler.isMouseGrabbed();
    }

    @SubscribeEvent public static void register(RegisterKeyMappingsEvent e) {
        e.register(OPEN);
        e.register(BIRD_OPEN);
        for (Action action : Action.values()) if (action.shortcut!=null) e.register(action.shortcut);
    }

    @SubscribeEvent(priority = EventPriority.HIGH) public static void mouse(InputEvent.MouseButton.Pre e) {
        var mc=Minecraft.getInstance();
        if (e.getAction()!=GLFW.GLFW_PRESS || !OPEN.matchesMouse(e.getButton()) || !active(mc)
                || Screen.hasShiftDown() && mc.player.isCreative()) return;
        mc.setScreen(new RadialMenu(mc,Page.ROOT,e.getButton(),null));
        e.setCanceled(true);
    }

    @SubscribeEvent public static void keyboard(InputEvent.Key e) {
        var mc=Minecraft.getInstance();
        if (e.getAction()!=GLFW.GLFW_PRESS || !active(mc)) return;
        if (BIRD_OPEN.matches(e.getKey(),e.getScanCode()))
            mc.setScreen(new RadialMenu(mc,Page.BIRD,-1,BIRD_OPEN));
        else if (OPEN.matches(e.getKey(),e.getScanCode()))
            mc.setScreen(new RadialMenu(mc,Page.ROOT,-1,OPEN));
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
        if (minecraft.level!=world || minecraft.player==null || !minecraft.player.isAlive() || !minecraft.isWindowActive()) onClose();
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
        float amount=(float)(1-Math.exp(-(System.nanoTime()-opened)/1e8*FusionConfig.RADIAL_SPEED.get()));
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
            float inner=radius*.36f, outer=radius*(focus?.97f+.04f*pulse:.94f);
            int base=fade(focus?0xcc16657a:available[i]?0xbd123b4a:0xbb26313a,FusionConfig.RADIAL_BACKGROUND.get()*amount);
            int stroke=fade(focus?0xeebfffff:0xc068d8e5,FusionConfig.RADIAL_GLOW.get()*amount);
            for (int n=0;n<12;n++) {
                double a=angle-Math.PI/count+.028+(2*Math.PI/count-.056)*n/12;
                double b=angle-Math.PI/count+.028+(2*Math.PI/count-.056)*(n+1)/12;
                quad(buffer,matrix,cx+shiftX*1.35f+1.5f,cy+shiftY*1.35f+2.5f,inner,outer+1,a,b,fade(base,.4));
                quad(buffer,matrix,cx+shiftX,cy+shiftY,inner,outer,a,b,base);
                float sweep=inner+(outer-inner)*((System.nanoTime()-opened)/12_000_000L%110)/110;
                if (sweep>inner+1 && available[i]) quad(buffer,matrix,cx,cy,sweep-.6f,sweep,a,b,fade(stroke,.18));
                if (available[i]) quad(buffer,matrix,cx,cy,outer-1.4f,outer,a,b,stroke);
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
            gui.pose().translate(x,y-9,0);
            gui.pose().scale(icon,icon,1);
            gui.drawCenteredString(font,action.icon,0,0,color);
            gui.pose().popPose();
            gui.drawCenteredString(font,action.title(),x,y+3,color);
        }
        var title=page==Page.ROOT?getTitle():label(page.name().toLowerCase(Locale.ROOT));
        gui.drawCenteredString(font,title,(int)cx,(int)cy-13,0xffcef8ff);
        var instruction=selected<0?label(parentPages.isEmpty()?"cancel":"back"):
                available[selected]?label(fromHold?"release":"click"):unavailable(mc,actions.get(selected),bird);
        gui.drawCenteredString(font,instruction,(int)cx,(int)cy+1,selected>=0&&!available[selected]?0xfff0b38c:0xff7fbcca);
        if (bird!=null && (page==Page.BIRD||page==Page.BIRD_TASK))
            gui.drawCenteredString(font,Component.translatable("map.arglasses.task."+bird.telemetryTask().toLowerCase(Locale.ROOT)),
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
        if (!allowed(minecraft,action)) { feedback(minecraft,unavailable(minecraft,action,BirdCameraView.ownedBird(minecraft))); return; }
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
        if (!fromHold && button==releaseButton) { onClose(); return true; }
        if (button==1) {
            int i=hit(x,y);
            if (i>=0) toggleFavorite(ordered.get(i));
            else if (!fromHold) back();
            return true;
        }
        if (fromHold && button==releaseButton || !fromHold && button==0) {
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
    @Override public boolean keyReleased(int key,int scancode,int modifiers) {
        if (fromHold && releaseKey!=null && releaseKey.matches(key,scancode)) {
            var window=minecraft.getWindow();
            choose(minecraft.mouseHandler.xpos()*width/window.getScreenWidth(),
                    minecraft.mouseHandler.ypos()*height/window.getScreenHeight());
            return true;
        }
        return super.keyReleased(key,scancode,modifiers);
    }
    private void changePage(Page next) {
        page=next; fromHold=false; selected=-1; pulse=0; opened=System.nanoTime(); reloadOrder();
    }

    private void back() {
        if (parentPages.isEmpty()) onClose();
        else changePage(parentPages.pop());
    }

    @Override public boolean keyPressed(int key,int scan,int modifiers) {
        if (key==GLFW.GLFW_KEY_BACKSPACE) { back(); return true; }
        if (!fromHold && (OPEN.matches(key,scan)||BIRD_OPEN.matches(key,scan))) { onClose(); return true; }
        return super.keyPressed(key,scan,modifiers);
    }

    private static boolean allowed(Minecraft mc,Action action) { return allowed(mc,action,BirdCameraView.ownedBird(mc)); }
    private static boolean allowed(Minecraft mc,Action action,dev.arglasses.reconbird.entity.ReconBirdEntity bird) {
        boolean visor=Equipment.kind(Equipment.worn(mc.player))!=null;
        return switch (action) {
            case BIRD, SETTINGS, CONFIG, FAVORITES -> true;
            case DEPLOY -> hand(mc)!=null;
            case VIEW, ORBIT, FIXED, FOLLOW, HOVER, PATROL, RECALL, RETURN, TASK -> bird!=null;
            case RECOVER -> bird!=null && mc.player.distanceToSqr(bird)<=16;
            case LOOK, CENTER -> BirdCameraView.hasBirdCamera(mc);
            case WINDOW, LOCATE_BIRD -> visor && bird!=null;
            case BACKPACK -> visor && SpaceBackpack.interceptInventory(mc);
            case SCAN -> visor && ClientEvents.scanGameplay(mc) && ClientEvents.allows(Feature.PULSE);
            default -> visor;
        };
    }

    private static Component unavailable(Minecraft mc,Action action,dev.arglasses.reconbird.entity.ReconBirdEntity bird) {
        return label(switch(action) {
            case DEPLOY -> "needs_item";
            case LOOK, CENTER -> "needs_view";
            case RECOVER -> bird==null?"needs_bird":"too_far";
            case VIEW, ORBIT, FIXED, FOLLOW, HOVER, PATROL, RECALL, RETURN, TASK -> "needs_bird";
            case WINDOW, LOCATE_BIRD -> bird==null?"needs_bird":"needs_visor";
            case SCAN, BACKPACK -> Equipment.kind(Equipment.worn(mc.player))==null?"needs_visor":"needs_upgrade";
            default -> "needs_visor";
        });
    }

    private static void feedback(Minecraft mc,Component message) {
        if (mc.player!=null) mc.player.displayClientMessage(message,true);
    }

    private static void execute(Minecraft mc,Action action) {
        var bird=BirdCameraView.ownedBird(mc);
        if (!allowed(mc,action,bird)) { feedback(mc,unavailable(mc,action,bird)); return; }
        if (executionWorld!=mc.level) { executionWorld=mc.level; LAST_EXECUTION.clear(); }
        long now=System.nanoTime();
        Long previous=LAST_EXECUTION.get(action);
        if (previous!=null && now-previous>=0 && now-previous<220_000_000L) return;
        LAST_EXECUTION.put(action,now);
        run(mc,action);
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
            case EQUIPMENT -> mc.setScreen(new UpgradeConsole());
            case SCAN -> dev.arglasses.scan.Targets.start(mc,ClientEvents.projection(),false);
            case BACKPACK -> SpaceBackpack.toggle(mc);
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
            case ATLAS -> mc.setScreen(new HologramMapScreen(HologramMapScreen.Command.OPEN));
            case TOP -> mc.setScreen(new HologramMapScreen(HologramMapScreen.Command.TOP));
            case PLAYER -> mc.setScreen(new HologramMapScreen(HologramMapScreen.Command.PLAYER));
            case LOCATE_BIRD -> mc.setScreen(new HologramMapScreen(HologramMapScreen.Command.BIRD));
            case NAV -> mc.setScreen(new HologramMapScreen(HologramMapScreen.Command.OPEN));
            case CLEAR -> ClientEvents.selectMapWaypoint(null);
            case SETTINGS -> mc.setScreen(new RadialSettings());
            default -> { }
        }
    }
}
