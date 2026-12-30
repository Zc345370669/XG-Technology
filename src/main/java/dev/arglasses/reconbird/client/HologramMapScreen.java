package dev.arglasses.reconbird.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexBuffer;
import dev.arglasses.client.camera.ReconWindow;
import dev.arglasses.arsenal.client.ArsenalClient;
import dev.arglasses.client.map.MapMeshes;
import dev.arglasses.core.config.FusionConfig;
import dev.arglasses.core.scheduler.MapPerformance;
import dev.arglasses.client.map.MapAtlas;
import dev.arglasses.equipment.Equipment;
import dev.arglasses.ui.ClientEvents;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

/** 全息地图使用地表样本网格和透视射线命中。路线与全部标记通过同一个三维相机投影。 */
public final class HologramMapScreen extends Screen {
    public enum Command { OPEN, TOP, PLAYER, BIRD }
    private record Surface(HologramProjection.Point a,HologramProjection.Point b,
                           HologramProjection.Point c,HologramProjection.Point d,Face projected,boolean legacy) {}
    private record Face(HologramProjection.Projected a,HologramProjection.Projected b,
                        HologramProjection.Projected c,HologramProjection.Projected d,int color,double depth) {}
    private static final int[] COLORS={0xff7cffff,0xffffc46e,0xffff7396,0xff9ef193,0xffb1adff,0xffffffff};
    private static final String[] ICONS={"◇","□","⚑","↑","⊕","△"};

    private final ClientLevel world;
    private final MapAtlas atlas;
    private Command initial;
    private dev.arglasses.core.smart.MapPrivacy.Point recordFocus;
    private boolean directionToRecord;
    private double x,y,z, yaw,pitch,zoom,heightScale;
    private int layers;
    private boolean follow, initialized, rotating, panning, moveMark, infoBird;
    private int selected=-1, style;
    private int viewRight, side, buttonWidth;
    private EditBox name;
    private boolean birdSelected, panelCollapsed, rightPress, rightDragged;
    private double rightStartX, rightStartY;
    private long lastActionAt;
    private final dev.arglasses.ui.window.HologramGesture mapClicks = new dev.arglasses.ui.window.HologramGesture();
    private MapWindowBounds bounds;
    private boolean leftPress, leftDragged;
    private double downX, downY;
    private int windowDrag;
    private BlockPos mapTarget;
    private record PanelAction(Component label, boolean enabled, boolean active, Runnable action) {}
    private final List<PanelAction> panelActions = new ArrayList<>();
    private final dev.arglasses.ui.window.HologramChrome.Feedback feedback = new dev.arglasses.ui.window.HologramChrome.Feedback();
    private record CommandRow(List<net.minecraft.util.FormattedCharSequence> lines, int y, int height, int color,
                              PanelAction action) {}
    private record CommandList(List<CommandRow> rows, int height) {}
    private int commandScroll;
    private final java.util.Map<Component,List<net.minecraft.util.FormattedCharSequence>> commandWrap = new LinkedHashMap<>();
    private final List<Surface> surfaces=new ArrayList<>();
    private final List<Face> faces=new ArrayList<>();
    private final List<MapMeshes.Chunk> activeMeshes=new ArrayList<>();
    private final List<MapMeshes.Cell> visibleCells=new ArrayList<>();
    private final int[] activeLods=new int[35*35];
    private HologramProjection projection;
    private VertexBuffer terrainBuffer, gridBuffer;
    private boolean terrainReady,gridReady;
    private record ViewKey(HologramProjection projection,double x,double y,double z,int radius,int layers,int stage,
                           long revision,int settings) {}
    private ViewKey buffered;
    private int uploads, observed;
    private long nextMeshScan;
    private MapMeshes.Cell[] coverage=new MapMeshes.Cell[0];
    private final int[] lodCounts=new int[5];
    private final LinkedHashMap<Long,Integer> previousLods=new LinkedHashMap<>(64,.75f,true);
    private double velocityX,velocityZ,velocityYaw,velocityPitch;
    private long motionAt;
    private record ChunkOffset(int x,int z,int distanceSquared) {}
    private static final List<ChunkOffset> CHUNK_ORDER=chunkOrder();
    private static List<ChunkOffset> chunkOrder() {
        var offsets=new ArrayList<ChunkOffset>();
        for (int z=-17;z<=17;z++) for (int x=-17;x<=17;x++) offsets.add(new ChunkOffset(x,z,x*x+z*z));
        offsets.sort(Comparator.comparingInt(ChunkOffset::distanceSquared));
        return List.copyOf(offsets);
    }

    public HologramMapScreen(Command initial) {
        super(label("title"));
        var mc=Minecraft.getInstance();
        this.world=mc.level;
        this.atlas=MapAtlas.current();
        this.initial=initial;
    }

    public void focusRecord(dev.arglasses.core.smart.MapPrivacy.Point record,boolean guide) {
        recordFocus=record;directionToRecord=guide;
    }

    private static Component label(String name) { return Component.translatable("map.arglasses."+name); }

    @Override protected void init() { layoutWindow(); }

    private void layoutWindow() {
        bounds=MapWindowBounds.fit(width,height,FusionConfig.MAP_IMMERSIVE.get(),
                FusionConfig.MAP_WINDOW_WIDTH.get(),FusionConfig.MAP_WINDOW_HEIGHT.get(),
                FusionConfig.MAP_WINDOW_X.get(),FusionConfig.MAP_WINDOW_Y.get());
        viewRight=bounds.right();
        side=viewRight+6;
        buttonWidth=Math.max(1,width-side-5);
        commandWrap.clear();
    }

    private void toggleMapSize() {
        FusionConfig.MAP_IMMERSIVE.set(!FusionConfig.MAP_IMMERSIVE.get());
        FusionConfig.CLIENT.save();
        layoutWindow();
    }

    private void resetMapSize() {
        FusionConfig.MAP_IMMERSIVE.set(true);
        FusionConfig.MAP_WINDOW_X.set(0d); FusionConfig.MAP_WINDOW_Y.set(0d);
        FusionConfig.MAP_WINDOW_WIDTH.set(1d); FusionConfig.MAP_WINDOW_HEIGHT.set(1d);
        FusionConfig.MAP_BACKGROUND.set(FusionConfig.MAP_BACKGROUND.getDefault());
        FusionConfig.CLIENT.save();
        layoutWindow();
    }

    private void feedback(Component message) {
        feedback.show(message, net.minecraft.Util.getMillis());
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float t) {
        int opacity=(int)(FusionConfig.MAP_BACKGROUND.get()*255);
        g.fill(0,0,width,height,opacity<<24|0x071b24);
        g.fill(bounds.x(),bounds.y(),bounds.right(),bounds.bottom(),opacity<<24|0x112430);
        if (MapPerformance.stage()==0)
            for (int k=bounds.contentTop();k<bounds.contentBottom();k+=8) g.fill(bounds.x()+1,k,viewRight-1,k+1,0x126693a9);
    }

    @Override public void tick() {
        if (world!=minecraft.level || minecraft.player==null || !minecraft.player.isAlive()
                || Equipment.kind(Equipment.worn(minecraft.player))==null) {
            onClose();
            return;
        }
        if (atlas==null || !atlas.ready()) return;
        if (!initialized) {
            var view=atlas.view();
            yaw=view.yaw(); pitch=view.pitch(); zoom=view.zoom(); heightScale=view.height(); layers=view.layers(); follow=view.follow();
            var p=minecraft.player.position();
            x=p.x; y=p.y; z=p.z;
            initialized=true;
            switch(initial) {
                case TOP -> pitch=Math.PI/2;
                case PLAYER -> focusPlayer();
                case BIRD -> focusBird();
                default -> { }
            }
            if(recordFocus!=null && recordFocus.dimension().equals(world.dimension().location())) {
                follow=false;
                var position=recordFocus.position();
                x=position.getX()+.5;y=position.getY();z=position.getZ()+.5;
                if(directionToRecord) ClientEvents.selectMapWaypoint(position);
            }
        }
    }

    private static double follow(double from,double to,double speed) {
        return Math.abs(from-to)<.025 ? to : from+(to-from)*speed;
    }

    @Override public void render(GuiGraphics g,int mx,int my,float dt) {
        long start=System.nanoTime();
        super.render(g,mx,my,dt);
        drawWindowBar(g,mx,my);
        if (!initialized || minecraft.level==null) {
            g.drawString(font,label("loading"),bounds.x()+5,bounds.contentTop()+4,0xff95cbd8,false);
            return;
        }
        var player=minecraft.player;
        var bird=BirdCameraView.ownedBird(minecraft);
        drawWindowFooter(g,player);
        updateMotion(start);
        double opening=Math.min(1,(start-entered)/2e8);
        projection=projectionAt(zoom,Math.max(.72,opening));
        mesh();
        g.enableScissor(bounds.x()+1,bounds.contentTop(),viewRight-1,bounds.contentBottom());
        drawMesh(g);
        if ((layers&8)!=0 && FusionConfig.MAP_TRAIL.get()) {
            drawLine(g,atlas.history(),0x8876d9ff);
            if (bird!=null) {
                drawLine(g,bird.trackedPatrolRoute(),0xddf0bb64);
                bird.telemetryWaypoint().ifPresent(dst -> drawLine(g,List.of(bird.position(),dst),0xfff8d27a));
            }
        }
        var partial=minecraft.getTimer().getGameTimeDeltaPartialTick(false);
        playerMarker(g,player.getPosition(partial),player.getViewYRot(partial),0xff78ffd1,false);
        if (bird!=null) playerMarker(g,bird.getPosition(partial),bird.getViewYRot(partial),0xffa2e9ff,true);
        if ((layers&16)!=0) renderUnits(g);
        List<MapAtlas.Mark> marks=atlas.marks();
        for (int i=0;i<marks.size();i++) {
            var mark=marks.get(i);
            var point=projection.project(local(Vec3.atBottomCenterOf(mark.pos())));
            if (valid(point)) {
                g.drawCenteredString(font,ICONS[mark.style()],(int)point.x(),(int)point.y()-9,COLORS[mark.style()]);
                g.drawCenteredString(font,mark.name(),(int)point.x(),(int)point.y()+3,i==selected?0xfffff6ae:COLORS[mark.style()]);
            }
        }
        for(var death:dev.arglasses.ui.MapPrivacyScreen.deaths()) drawPrivacyPoint(g,death,"✕",
                Component.translatable("privacy.arglasses.death"),0xffff887e);
        for(var link:dev.arglasses.ui.MapPrivacyScreen.active()) {
            drawPrivacyPoint(g,link.location(),"◇",Component.literal(link.name()),0xff8cf3ca);
            drawPrivacyPoint(g,link.death(),"✕",Component.literal(link.name()),0xfff5be8c);
            drawPrivacyPoint(g,link.waypoint(),"⚑",Component.literal(link.name()),0xffa8eeff);
        }
        g.disableScissor();
        ReconWindow.drawMapInset(g,bounds.x(),bounds.contentTop(),viewRight,bounds.contentBottom(),mx,my);
        drawArsenal(g);
        drawCommandPanel(g,mx,my);
        dev.arglasses.projection.HologramRenderer.armorCorners(g,dev.arglasses.projection.HudStyle.Part.MAP,bounds.x(),bounds.y(),bounds.width(),bounds.height());
        MapPerformance.map(start,System.nanoTime(),faces.size(),uploads,observed,atlas.meshes().workMillis(),atlas.meshes().backlog());
        if (bounds.content(mx,my) && !ReconWindow.mapHit(mx,my)) {
            for (var mark:marks) {
                var pos=mark.pos();
                var point=projection.project(local(Vec3.atBottomCenterOf(pos)));
                if (Math.hypot(point.x()-mx,point.y()-my)>12) continue;
                var coordinates=String.format(Locale.ROOT,"%d / %d / %d  ·  %.1fm",pos.getX(),pos.getY(),pos.getZ(),
                        player.position().distanceTo(Vec3.atBottomCenterOf(pos)));
                g.renderTooltip(font,List.of(Component.literal(mark.name()).getVisualOrderText(),Component.literal(coordinates).getVisualOrderText()),mx,my);
                break;
            }
        }
        if (infoBird && bird!=null) {
            var text=bird.activityLabel().copy()
                    .append(String.format(Locale.ROOT,"  Y%.0f / %.0fm",bird.getY(),player.distanceTo(bird)))
                    .append(bird.telemetryEnergy()>=0? " · "+bird.telemetryEnergy()+"%":"");
            g.drawString(font,font.plainSubstrByWidth(text.getString(),bounds.width()-10),bounds.x()+5,bounds.contentTop()+3,0xffaff9f1,false);
        }
    }
    private HologramProjection projectionAt(double zoom, double opening) {
        return new HologramProjection(bounds.cx(),bounds.cy(),Math.min(bounds.width(),bounds.height())*2.35,
                (FusionConfig.MAP_IMMERSIVE.get()?146:122)/zoom/opening,yaw,pitch,
                heightScale*FusionConfig.MAP_HEIGHT.get());
    }

    private static final String[] BAR_ICONS={"+","◇","□","×"};
    private static final String[] BAR_KEYS={"player","locate_bird","window_size","close"};

    private int tool(double mx,double my) {
        if (my<bounds.y() || my>=bounds.y()+18 || mx<viewRight-64 || mx>=viewRight) return -1;
        return (int)(mx-viewRight+64)/16;
    }

    private void drawWindowBar(GuiGraphics g,int mx,int my) {
        g.fill(bounds.x(),bounds.y(),viewRight,bounds.y()+18,0xe41a3e4e);
        g.drawString(font,font.plainSubstrByWidth(getTitle().getString(),Math.max(0,bounds.width()-70)),
                bounds.x()+4,bounds.y()+5,0xffc1f8ff,false);
        for (int i=0;i<BAR_ICONS.length;i++) {
            int left=viewRight-64+16*i;
            if (tool(mx,my)==i) {
                g.fill(left,bounds.y()+1,left+16,bounds.y()+17,0xd8407d92);
                if (initialized) g.renderTooltip(font,label(BAR_KEYS[i]),mx,my);
            }
            g.drawCenteredString(font,BAR_ICONS[i],left+8,bounds.y()+5,0xffc8f9ff);
        }
    }

    private void drawWindowFooter(GuiGraphics g,net.minecraft.client.player.LocalPlayer player) {
        int left=bounds.x()+5, top=bounds.bottom()-22;
        int feedbackOpacity=feedback.opacity(net.minecraft.Util.getMillis());
        String text=feedbackOpacity>0 ? feedback.message().getString() : label("window_hint").getString();
        int opacity=feedbackOpacity>0 ? Math.max(16,feedbackOpacity) : 255;
        g.drawString(font,font.plainSubstrByWidth(text,bounds.width()-14),left,top,opacity<<24|0xa7dfef,false);
        var point=mapTarget==null?player.blockPosition():mapTarget;
        g.drawString(font,point.getX()+" / "+point.getY()+" / "+point.getZ(),left,top+10,0xffb8eced,false);
        g.drawString(font,"◢",viewRight-11,bounds.bottom()-10,0xff82cede,false);
    }

    private void buildPanel() {
        panelActions.clear();
        if (panelCollapsed) return;
        panelActions.add(new PanelAction(ArsenalClient.action(),true,ArsenalClient.aimingAtMap(),ArsenalClient::beginMap));
        var bird=BirdCameraView.ownedBird(minecraft);
        if (birdSelected && bird!=null) {
            addAction("follow", true, task("follow"), () -> commandBird(dev.arglasses.reconbird.network.WheelCommandPayload.FOLLOW));
            addAction("orbit", true, task("orbit"), () -> commandBird(dev.arglasses.reconbird.network.WheelCommandPayload.ORBIT));
            addAction("hover", true, task("hover"), () -> commandBird(dev.arglasses.reconbird.network.WheelCommandPayload.HOVER));
            addAction("goto", mapTarget!=null || selected>=0, false, this::goToTarget);
            addAction("observe", true, false, () -> {
                if (BirdCameraView.observeOwned(minecraft)) feedback(label("observing"));
                else feedback(label("no_bird"));
            });
            addAction("recall", true, task("recall"), () -> commandBird(dev.arglasses.reconbird.network.WheelCommandPayload.RECALL));
            addAction("recover_bird", minecraft.player.distanceToSqr(bird)<=16, false,
                    () -> commandBird(dev.arglasses.reconbird.network.WheelCommandPayload.RECOVER));
            addAction("autonomy", minecraft.getConnection()!=null
                            && net.neoforged.neoforge.network.registration.NetworkRegistry.hasChannel(minecraft.getConnection(),
                            dev.arglasses.reconbird.network.AutonomySettingsPayload.TYPE.id()), false,
                    () -> minecraft.setScreen(new AutonomyScreen(this, bird)));
            addAction("collapse", true, false, () -> { panelCollapsed=true; commandScroll=0; });
            return;
        }
        if (birdSelected) {
            addAction("collapse", true, false, () -> panelCollapsed=true);
            return;
        }
        if (mapTarget!=null) {
            BlockPos container=localContainer();
            if (container!=null) addAction("bind_container",true,false,
                    () -> dev.arglasses.warehouse.client.WarehousePanel.bindAt(container));
            addAction("goto", bird!=null, false, this::goToTarget);
            addAction("mark", true, false, () -> {
                if (atlas!=null && mapTarget!=null) {
                    var marks=atlas.marks();
                    atlas.putMark(new MapAtlas.Mark(mapTarget,label("waypoint").getString()+" "+(marks.size()+1),0),-1);
                    feedback(label("marked"));
                }
            });
            addAction("clear_target", true, false, () -> { mapTarget=null; position(false); });
            addAction("collapse", true, false, () -> panelCollapsed=true);
            return;
        }
        addAction("layers", true, false, () -> layers^=17);
        addAction("settings", true, false, () -> minecraft.setScreen(new MapSettingsScreen(this)));

    }

    private void addAction(String key, boolean enabled, boolean active, Runnable action) {
        panelActions.add(new PanelAction(label(key), enabled, active, action));
    }

    private boolean task(String key) {
        var bird=BirdCameraView.ownedBird(minecraft);
        if (bird==null) return false;
        String task=bird.telemetryTask().toLowerCase(Locale.ROOT);
        return switch (key) {
            case "follow" -> (bird.telemetryFlags() & dev.arglasses.reconbird.module.control.BirdTelemetry.FOLLOW)!=0;
            case "orbit" -> task.startsWith("orbit");
            case "hover" -> bird.getVisualFlightState()==dev.arglasses.reconbird.module.flight.FlightState.HOVERING && !task.startsWith("orbit");
            case "recall" -> (bird.telemetryFlags()&dev.arglasses.reconbird.module.control.BirdTelemetry.RECALL)!=0 || task.contains("return");
            default -> false;
        };
    }

    private void commandBird(byte command) {
        long now=System.currentTimeMillis();
        if (now-lastActionAt<180) return;
        lastActionAt=now;
        BirdCameraView.command(minecraft,command);
        feedback(Component.translatable("map.arglasses.sent"));
    }

    private void goToTarget() {
        var bird=BirdCameraView.ownedBird(minecraft);
        if (bird==null) { feedback(label("no_bird")); return; }
        BlockPos target=mapTarget;
        if (target==null && selected>=0 && atlas!=null && selected<atlas.marks().size())
            target=atlas.marks().get(selected).pos();
        if (target==null) { feedback(label("unknown")); return; }
        long now=System.currentTimeMillis();
        if (now-lastActionAt<180) return;
        lastActionAt=now;
        BirdCameraView.navigateTo(minecraft,Vec3.atBottomCenterOf(target).add(0,5,0));
        feedback(Component.translatable("map.arglasses.sent"));
    }

    private void position(boolean bird) {
        if (bird != birdSelected) commandScroll=0;
        birdSelected=bird;
        if (!bird) mapTarget=null;
    }

    private BlockPos localContainer() {
        if (mapTarget==null || minecraft.player.distanceToSqr(Vec3.atCenterOf(mapTarget))>8*8) return null;
        for (var position:List.of(mapTarget,mapTarget.below())) {
            if (world.hasChunkAt(position) && world.getBlockEntity(position) instanceof net.minecraft.world.Container) return position;
        }
        return null;
    }

    /** 面板滚动位置对绘制、悬停和命中使用完全相同的行边界。 */
    private CommandList commandList() {
        buildPanel();
        int y = 0;
        var rows = new ArrayList<CommandRow>();
        var bird = BirdCameraView.ownedBird(minecraft);
        if (birdSelected && bird != null) {
            y = commandRow(rows, bird.getName(), y, 0xff9ff8ef, null);
            y = commandRow(rows, bird.activityLabel().copy().append(" · "
                    + Math.round(minecraft.player.distanceTo(bird)) + " m"), y, 0xff82d9e6, null);
        } else if (birdSelected) {
            y = commandRow(rows, label("bird_offline"), y, 0xff9aa7ad, null);
        } else if (mapTarget != null) {
            y = commandRow(rows, Component.literal(mapTarget.getX()+" / "+mapTarget.getY()+" / "+mapTarget.getZ()),
                    y, 0xffc7f4ff, null);
        } else {
            y = commandRow(rows, label("select_hint"), y, 0xff78aebc, null);
        }
        var arsenal=ArsenalClient.status();
        if (!arsenal.getString().isEmpty()) y=commandRow(rows,arsenal,y,0xff8df5ff,null);
        for (var action : panelActions) {
            y = commandRow(rows, action.label(), y, action.enabled() ? 0xffc8f3fb : 0xff84949b, action);
        }
        return new CommandList(rows, y);
    }

    private int commandRow(List<CommandRow> rows, Component text, int y, int color, PanelAction action) {
        if (commandWrap.size()>=48) commandWrap.clear();
        var lines = commandWrap.computeIfAbsent(text, key -> font.split(key, Math.max(8, buttonWidth - 18)));
        int rowHeight = Math.max(font.lineHeight, lines.size() * font.lineHeight) + (action == null ? 4 : 7);
        rows.add(new CommandRow(lines, y, rowHeight, color, action));
        return y + rowHeight;
    }

    private static final int COMMAND_TOP = 26;
    private List<net.minecraft.util.FormattedCharSequence> commandTitle() {
        return font.split(label("command_panel"), Math.max(8, buttonWidth - 12));
    }
    private int commandBody() { return COMMAND_TOP + commandTitle().size()*font.lineHeight + 10; }
    private int commandVisible() { return Math.max(0, height - commandBody() - 8); }

    private void drawCommandPanel(GuiGraphics g,int mx,int my) {
        int x = side;
        int width = buttonWidth;
        if (panelCollapsed) {
            var tab = new dev.arglasses.ui.window.HologramChrome.Area(x, COMMAND_TOP, 20, 25);
            g.fill(x, COMMAND_TOP, x + 20, COMMAND_TOP + 25, 0xcc102630);
            dev.arglasses.ui.window.HologramChrome.button(g, font, tab, "▤", tab.contains(mx,my), 0xffbff6ff);
            return;
        }
        var list = commandList();
        int top = commandBody();
        int available = Math.min(commandVisible(), list.height());
        if (available <= 0) return;
        commandScroll = Math.clamp(commandScroll, 0, list.height() - available);
        int bottom = top + available;
        g.fill(x,COMMAND_TOP,x+width,bottom+3,0xd20a1820);
        g.fill(x,COMMAND_TOP,x+width,COMMAND_TOP+1,0xff54cbe0);
        g.fill(x,bottom+2,x+width,bottom+3,0xff2a7182);
        int headerY = COMMAND_TOP + 5;
        for (var line : commandTitle()) {
            g.drawString(font,line,x+5,headerY,0xffd9f9ff,false);
            headerY += font.lineHeight;
        }
        Component tooltip = null;
        g.enableScissor(x, top, x + width, bottom);
        try {
            for (var row : list.rows()) {
                int y = top + row.y() - commandScroll;
                if (y + row.height() <= top || y >= bottom) continue;
                boolean hover = mx >= x && mx < x+width && my >= top && my < bottom
                        && my >= y && my < y + row.height()-1;
                var action = row.action();
                if (action != null) {
                    g.fill(x+2,y,x+width-5,y+row.height()-2,hover && action.enabled()?0xaa2b8098:
                            action.active()?0x8834a4b9:0x55204958);
                    if (action.active()) g.fill(x+2,y,x+4,y+row.height()-2,0xff9ff7ff);
                    if (hover && !action.enabled()) tooltip=label("unavailable");
                }
                int lineY=y+(action == null ? 1 : 3);
                for (var line : row.lines()) {
                    g.drawString(font,line,x+6,lineY,row.color(),false);
                    lineY+=font.lineHeight;
                }
            }
        } finally { g.disableScissor(); }
        if (list.height() > available) {
            int grip = Math.max(6, available * available / list.height());
            int y = top + (available - grip) * commandScroll / (list.height() - available);
            g.fill(x+width-4,y,x+width-2,y+grip,0xff52bbce);
        }
        if (tooltip != null) g.renderTooltip(font,tooltip,mx,my);
    }

    private boolean clickCommandPanel(double mx,double my) {
        if (mx < side || mx >= side + buttonWidth || my < COMMAND_TOP) return false;
        if (panelCollapsed) {
            if (mx < side + 20 && my < COMMAND_TOP + 25) { panelCollapsed=false; return true; }
            return false;
        }
        var list = commandList();
        int top = commandBody();
        if (my < top) return true;
        if (my >= top + Math.min(commandVisible(), list.height())) return false;
        double target = my - top + commandScroll;
        for (var row : list.rows()) {
            if (row.action() != null && target >= row.y() && target < row.y()+row.height()-1) {
                if (row.action().enabled()) row.action().action().run();
                else feedback(label("unavailable"));
                break;
            }
        }
        return true;
    }

    /** 在现有地形投影上绘制任务真实半径和选中位置。 */
    private void drawArsenal(GuiGraphics graphics) {
        for (var snapshot:ArsenalClient.missions()) {
            var state=snapshot.state();
            drawArsenalArea(graphics,state.center(),state.radius(),0xd876f1ff);
        }
        if (ArsenalClient.aimingAtMap() && ArsenalClient.preview()!=null)
            drawArsenalArea(graphics,ArsenalClient.preview(),ArsenalClient.radius(),0xd6fff5bf);
    }

    private void drawArsenalArea(GuiGraphics graphics,BlockPos center,int radius,int color) {
        if (projection==null) return;
        var point=projection.project(local(Vec3.atCenterOf(center).add(0,.3,0)));
        if (!valid(point) || !bounds.content(point.x(),point.y())) return;
        var memory=Tesselator.getInstance().begin(VertexFormat.Mode.DEBUG_LINES,DefaultVertexFormat.POSITION_COLOR);
        var pose=graphics.pose().last().pose();
        int count=24;
        for (int i=0;i<count;i++) {
            double a=i*Math.TAU/count,b=(i+1)*Math.TAU/count;
            var origin=Vec3.atCenterOf(center);
            var from=projection.project(local(origin.add(Math.cos(a)*radius,.35,Math.sin(a)*radius)));
            var to=projection.project(local(origin.add(Math.cos(b)*radius,.35,Math.sin(b)*radius)));
            if (valid(from) && valid(to) && bounds.content(from.x(),from.y()) && bounds.content(to.x(),to.y()))
                segment(memory,pose,from,to,color);
        }
        var mesh=memory.build();
        if (mesh!=null) {
            RenderSystem.setShader(GameRenderer::getPositionColorShader);
            BufferUploader.drawWithShader(mesh);
        }
    }

    private void drawPrivacyPoint(GuiGraphics g,dev.arglasses.core.smart.MapPrivacy.Point mark,String icon,Component title,int color) {
        if(mark==null || !mark.dimension().equals(world.dimension().location())) return;
        var point=projection.project(local(Vec3.atBottomCenterOf(mark.position())));
        if(valid(point)) {
            g.drawCenteredString(font,icon,(int)point.x(),(int)point.y()-9,color);
            g.drawCenteredString(font,title,(int)point.x(),(int)point.y()+3,color);
        }
    }

    private final long entered=System.nanoTime();

    private void updateMotion(long now) {
        double elapsed=Math.clamp((now-motionAt)/1e9,0,.045);
        motionAt=now;
        if (follow && !panning && minecraft.player!=null) {
            var player=minecraft.player.getPosition(minecraft.getTimer().getGameTimeDeltaPartialTick(false));
            double fraction=1-Math.exp(-10*elapsed);
            x=follow(x,player.x,fraction); y=follow(y,player.y,fraction); z=follow(z,player.z,fraction);
        }
        if (rotating || panning) return;
        double decay=Math.pow(.015,elapsed/(.45+FusionConfig.MAP_INERTIA.get()));
        if (Math.abs(velocityX)+Math.abs(velocityZ)+Math.abs(velocityYaw)+Math.abs(velocityPitch)<.025) {
            clearMotion();
            return;
        }
        if (!follow) { x+=velocityX*elapsed; z+=velocityZ*elapsed; }
        yaw=Math.IEEEremainder(yaw+velocityYaw*elapsed,2*Math.PI);
        pitch=Math.clamp(pitch+velocityPitch*elapsed,.16,Math.PI/2);
        velocityX*=decay; velocityZ*=decay; velocityYaw*=decay; velocityPitch*=decay;
    }

    private void clearMotion() { velocityX=velocityZ=velocityYaw=velocityPitch=0; }

    private void mesh() {
        long now=System.nanoTime();
        var config=FusionConfig.MAP_QUALITY.get();
        int stage=config==FusionConfig.MapQuality.ULTRA?0:MapPerformance.stage();
        int radius=Math.min(FusionConfig.MAP_MAX_RANGE.get(),Math.clamp((int)((FusionConfig.MAP_IMMERSIVE.get()?100:69)/zoom),18,248));
        if (stage>=7) radius=Math.max(18,(int)(radius*(stage==8?.63:.81)));
        int settings=java.util.Objects.hash(config,FusionConfig.MAP_NEAR.get(),FusionConfig.MAP_MID.get(),FusionConfig.MAP_FAR.get(),
                FusionConfig.MAP_DISTANT.get(),FusionConfig.MAP_DETAIL_RANGE.get(),FusionConfig.MAP_WATER.get(),
                FusionConfig.MAP_COLOR.get(),FusionConfig.MAP_SHELL.get(),FusionConfig.MAP_SMOOTH.get(),FusionConfig.MAP_GRID.get(),
                FusionConfig.MAP_GLOW.get());
        var meshes=atlas.meshes();
        meshes.begin(now,stage>=6?4:10,stage>=4?140:65);
        var key=new ViewKey(projection,x,y,z,radius,layers,stage,meshes.sequence(),settings);
        uploads=0;
        boolean rebuild=!key.equals(buffered);
        if (!rebuild && now<nextMeshScan) return;
        nextMeshScan=now+(stage>=4?140_000_000L:65_000_000L);
        int bx=Mth.floor(x)>>4, bz=Mth.floor(z)>>4;
        activeMeshes.clear();
        double reach=radius+10;
        double scanLimit=(reach+Math.sqrt(128))/16;
        for (var offset:CHUNK_ORDER) {
            if(offset.distanceSquared()>scanLimit*scanLimit) break;
            int cx=bx+offset.x(),cz=bz+offset.z();
            double dx=cx*16+8-x,dz=cz*16+8-z;
            double squared=dx*dx+dz*dz;
            if(squared>reach*reach) continue;
            var chunk=meshes.get(cx,cz);
            if (chunk==null || !rebuild) continue;
            activeLods[activeMeshes.size()]=lod(MapAtlas.key(cx,cz),dx,dz,Math.sqrt(squared),stage,config);
            activeMeshes.add(chunk);
        }
        if (!rebuild) return;
        while (previousLods.size()>384) previousLods.pollFirstEntry();
        buffered=key;
        surfaces.clear();
        faces.clear();
        visibleCells.clear();
        observed=0;
        java.util.Arrays.fill(lodCounts,0);
        int span=Math.min(17,(radius+39)/16);
        int minimumX=(bx-span)*16, minimumZ=(bz-span)*16, dimension=(span*2+1)*16;
        int area=dimension*dimension;
        if (coverage.length<area) coverage=new MapMeshes.Cell[area];
        else java.util.Arrays.fill(coverage,0,area,null);
        var occupancy=coverage;
        for (int i=0;i<activeMeshes.size();i++) {
            int lod=activeLods[i];
            lodCounts[lod]++;
            for (var cell:activeMeshes.get(i).level(lod)) {
                double vx=cell.x()+cell.step()*.5-x, vz=cell.z()+cell.step()*.5-z;
                double limit=radius+cell.step();
                if (vx*vx+vz*vz>limit*limit) continue;
                var center=projection.project(vx,cell.y()-y,vz);
                double margin=20+projection.focal()*cell.step()/Math.max(12,center.depth());
                if (valid(center) && (center.x()<-margin || center.x()>viewRight+margin
                        || center.y()<-margin || center.y()>height+margin)) continue;
                visibleCells.add(cell);
                for (int z=0;z<cell.step();z++) for (int x=0;x<cell.step();x++)
                    occupancy[(cell.z()+z-minimumZ)*dimension+cell.x()+x-minimumX]=cell;
            }
        }
        int edge=Mth.floor(y)-5;
        addFace(local(x-radius,edge,z-radius),local(x+radius,edge,z-radius),
                local(x+radius,edge,z+radius),local(x-radius,edge,z+radius),0x88471d48);
        boolean smooth=FusionConfig.MAP_SMOOTH.get();
        for (var cell:visibleCells) {
            int ax=cell.x(),az=cell.z(), ay=cell.y(), step=cell.step(), color=color(cell,stage);
            var a=local(ax,corner(occupancy,dimension,minimumX,minimumZ,cell,ax,az,smooth),az);
            var b=local(ax+step,corner(occupancy,dimension,minimumX,minimumZ,cell,ax+step,az,smooth),az);
            var c=local(ax+step,corner(occupancy,dimension,minimumX,minimumZ,cell,ax+step,az+step,smooth),az+step);
            var d=local(ax,corner(occupancy,dimension,minimumX,minimumZ,cell,ax,az+step,smooth),az+step);
            var top=addFace(a,b,c,d,color);
            if(top!=null) surfaces.add(new Surface(a,b,c,d,top,cell.legacy()));
            observed+=step*step;
            if (cell.legacy()) continue;
            stitch(occupancy,dimension,minimumX,minimumZ,ax,az,1,0,0,-1,step,ay,color);
            stitch(occupancy,dimension,minimumX,minimumZ,ax+step,az,0,1,0,0,step,ay,color);
            stitch(occupancy,dimension,minimumX,minimumZ,ax,az+step,1,0,0,0,step,ay,color);
            stitch(occupancy,dimension,minimumX,minimumZ,ax,az,0,1,-1,0,step,ay,color);
            if ((layers&2)!=0 && FusionConfig.MAP_SHELL.get() && stage<8 && (stage<3 ||
                    Math.hypot(ax-x,az-z)<FusionConfig.MAP_DETAIL_RANGE.get()*.66))
                for (var side:cell.exterior()) exterior(ax,az,side,color);
        }
        faces.sort(Comparator.comparingDouble(Face::depth).reversed());
        upload();
    }

    private int lod(long key,double dx,double dz,double distance,int stage,FusionConfig.MapQuality config) {
        if (config==FusionConfig.MapQuality.ULTRA) return 0;
        var point=projection.project(new HologramProjection.Point(dx,0,dz));
        double px=projection.focal()/Math.max(1,point.depth());
        double near=FusionConfig.MAP_DETAIL_RANGE.get()*(stage>=7?.72:1);
        int slot=distance<near?0:distance<near*1.65?1:distance<near*2.55?2:3;
        int desired=switch(config) {
            case LOW -> Math.min(4,slot+2);
            case MEDIUM -> Math.min(4,slot+1);
            case HIGH -> slot;
            case CUSTOM -> switch(slot) {
                case 0 -> FusionConfig.MAP_NEAR.get();
                case 1 -> FusionConfig.MAP_MID.get();
                case 2 -> FusionConfig.MAP_FAR.get();
                default -> FusionConfig.MAP_DISTANT.get();
            };
            default -> Math.max(slot,px>3.7?0:px>1.9?1:px>1.05?2:px>.63?3:4);
        };
        if (slot>=2 && stage>=2) desired=Math.min(4,desired+(stage>=8?2:1));
        if (stage>=8 && zoom<1.25 && distance>20) desired=Math.max(1,desired);
        Integer last=previousLods.get(key);
        if (last!=null && last!=desired && (Math.abs(distance-near)<1.4 || Math.abs(distance-near*1.65)<1.4 ||
                Math.abs(distance-near*2.55)<1.4)) return last;
        previousLods.put(key,desired);
        return desired;
    }

    private static MapMeshes.Cell cellAt(MapMeshes.Cell[] cells,int size,int minX,int minZ,int x,int z) {
        int i=x-minX,j=z-minZ;
        return i<0||j<0||i>=size||j>=size?null:cells[j*size+i];
    }

    private static double corner(MapMeshes.Cell[] cells,int size,int minX,int minZ,MapMeshes.Cell base,int x,int z,boolean smooth) {
        if (!smooth || base.legacy() || base.step()!=1) return base.y();
        int low=Integer.MAX_VALUE,high=Integer.MIN_VALUE,total=0;
        for (int dz=-1;dz<=0;dz++) for (int dx=-1;dx<=0;dx++) {
            var cell=cellAt(cells,size,minX,minZ,x+dx,z+dz);
            if (cell==null || cell.step()!=1 || cell.legacy() || cell.material()==MapAtlas.WATER) return base.y();
            low=Math.min(low,cell.y()); high=Math.max(high,cell.y()); total+=cell.y();
        }
        return high-low<=1?total*.25:base.y();
    }

    private void stitch(MapMeshes.Cell[] cells,int size,int minX,int minZ,int x,int z,int dx,int dz,int nx,int nz,
                        int step,int top,int color) {
        int floor=top,start=0;
        for (int i=0;i<=step;i++) {
            var neighbor=i==step?null:cellAt(cells,size,minX,minZ,x+i*dx+nx,z+i*dz+nz);
            int next=neighbor==null || neighbor.legacy()?top:Math.min(top,neighbor.y());
            if (i!=0 && next!=floor && floor<top) addFace(local(x+start*dx,top,z+start*dz),local(x+i*dx,top,z+i*dz),
                    local(x+i*dx,floor,z+i*dz),local(x+start*dx,floor,z+start*dz),0xd1000000|((color&0x00fefefe)>>>1));
            if (next!=floor) { start=i; floor=next; }
        }
    }

    private void exterior(int x,int z,MapAtlas.Facade side,int color) {
        int y=side.y(), shade=0xe7000000|mix(color,side.color(),.6);
        switch (side.direction()) {
            case 4 -> addFace(local(x,y,z),local(x+1,y,z),local(x+1,y,z+1),local(x,y,z+1),shade);
            case 0 -> addFace(local(x,y,z),local(x+1,y,z),local(x+1,y+1,z),local(x,y+1,z),shade);
            case 2 -> addFace(local(x,y,z+1),local(x+1,y,z+1),local(x+1,y+1,z+1),local(x,y+1,z+1),shade);
            case 3 -> addFace(local(x,y,z),local(x,y,z+1),local(x,y+1,z+1),local(x,y+1,z),shade);
            case 1 -> addFace(local(x+1,y,z),local(x+1,y,z+1),local(x+1,y+1,z+1),local(x+1,y+1,z),shade);
            default -> { }
        }
    }

    private int color(MapMeshes.Cell cell,int stage) {
        if (cell.legacy()) return 0xd5735a43;
        if (cell.material()==MapAtlas.WATER && (layers&1)!=0 && FusionConfig.MAP_WATER.get()) return 0xe22766a9;
        int shade=cell.discovery()==MapAtlas.BIRD?0x378293:0x286376;
        if (cell.material()==MapAtlas.STRUCTURE && (layers&2)!=0) shade=0x408a88;
        if (cell.material()==MapAtlas.PATH && (layers&4)!=0) shade=0x709685;
        if (FusionConfig.MAP_COLOR.get()) shade=mix(shade,cell.rgb(),stage>0?.51:.49+FusionConfig.MAP_GLOW.get()*.11);
        return 0xee000000|shade;
    }

    private static int mix(int first,int second,double amount) {
        int result=0;
        for (int shift=0;shift<=16;shift+=8) {
            int a=first>>shift&255, b=second>>shift&255;
            result|=(int)(a+(b-a)*amount)<<shift;
        }
        return result;
    }

    private Face addFace(HologramProjection.Point a,HologramProjection.Point b,HologramProjection.Point c,
                         HologramProjection.Point d,int color) {
        var pa=projection.project(a);var pb=projection.project(b);var pc=projection.project(c);var pd=projection.project(d);
        if (!valid(pa)||!valid(pb)||!valid(pc)||!valid(pd)) return null;
        var face=new Face(pa,pb,pc,pd,color,(pa.depth()+pb.depth()+pc.depth()+pd.depth())*.25);
        faces.add(face);
        return face;
    }

    private void upload() {
        BufferUploader.reset();
        var identity=new Matrix4f();
        var mesh=Tesselator.getInstance().begin(VertexFormat.Mode.QUADS,DefaultVertexFormat.POSITION_COLOR);
        for (Face f:faces) {
            vertex(mesh,identity,f.a(),f.color()); vertex(mesh,identity,f.b(),f.color());
            vertex(mesh,identity,f.c(),f.color()); vertex(mesh,identity,f.d(),f.color());
        }
        var built=mesh.build();
        terrainReady=built!=null;
        if (built!=null) {
            if (terrainBuffer==null) terrainBuffer=new VertexBuffer(VertexBuffer.Usage.DYNAMIC);
            terrainBuffer.bind();
            terrainBuffer.upload(built);
            uploads++;
        }
        gridReady=false;
        double opacity=FusionConfig.MAP_GRID.get();
        if (opacity>0) {
            var grid=Tesselator.getInstance().begin(VertexFormat.Mode.DEBUG_LINES,DefaultVertexFormat.POSITION_COLOR);
            for (Surface s:surfaces) {
                // 格线与地表共用同一组投影点，避免重算以及画面与命中偏离。
                var a=s.projected.a;var b=s.projected.b;var c=s.projected.c;var d=s.projected.d;
                int ink=(int)((s.legacy?96:150)*opacity)<<24|(s.legacy?0xdcac7c:0x68cedb);
                segment(grid,identity,a,b,ink); segment(grid,identity,b,c,ink);
                segment(grid,identity,c,d,ink); segment(grid,identity,d,a,ink);
            }
            var lines=grid.build();
            if (lines!=null) {
                if (gridBuffer==null) gridBuffer=new VertexBuffer(VertexBuffer.Usage.DYNAMIC);
                gridReady=true;
                gridBuffer.bind();
                gridBuffer.upload(lines);
                uploads++;
            }
        }
        VertexBuffer.unbind();
    }

    private void drawMesh(GuiGraphics g) {
        g.flush();
        BufferUploader.reset();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.disableDepthTest();
        try {
            var pose=new Matrix4f(RenderSystem.getModelViewMatrix()).mul(g.pose().last().pose());
            var matrix=RenderSystem.getProjectionMatrix();
            var shader=GameRenderer.getPositionColorShader();
            if (terrainReady) {
                terrainBuffer.bind();
                terrainBuffer.drawWithShader(pose,matrix,shader);
            }
            if (gridReady) {
                gridBuffer.bind();
                gridBuffer.drawWithShader(pose,matrix,shader);
            }
        } finally {
            BufferUploader.reset();
            VertexBuffer.unbind();
            RenderSystem.enableDepthTest();
            RenderSystem.enableCull();
            RenderSystem.disableBlend();
        }
    }

    private void drawLine(GuiGraphics g,List<Vec3> points,int color) {
        if (points.size()<2) return;
        g.flush();
        RenderSystem.enableBlend(); RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        var lines=Tesselator.getInstance().begin(VertexFormat.Mode.DEBUG_LINES,DefaultVertexFormat.POSITION_COLOR);
        var mat=g.pose().last().pose();
        for(int i=1;i<points.size();i++)
            segment(lines,mat,projection.project(local(points.get(i-1))),projection.project(local(points.get(i))),color);
        var built=lines.build(); if(built!=null) BufferUploader.drawWithShader(built);
        RenderSystem.disableBlend();
    }

    private static void segment(BufferBuilder b,Matrix4f m,HologramProjection.Projected a,HologramProjection.Projected c,int color) {
        if (valid(a)&&valid(c)) { vertex(b,m,a,color); vertex(b,m,c,color); }
    }
    private static boolean valid(HologramProjection.Projected a) { return Double.isFinite(a.x()) && Double.isFinite(a.y()); }
    private static void vertex(BufferBuilder b,Matrix4f m,HologramProjection.Projected p,int color) {
        b.addVertex(m,(float)p.x(),(float)p.y(),0).setColor(color);
    }

    private void playerMarker(GuiGraphics g,Vec3 point,float heading,int color,boolean bird) {
        var p=projection.project(local(point));
        if (!valid(p)) return;
        var q=projection.project(local(point.add(Vec3.directionFromRotation(0,heading).scale(2.4))));
        g.drawCenteredString(font,bird?"◇":"▲",(int)p.x(),(int)p.y()-4,color);
        if (valid(q)) drawLine(g,List.of(point,point.add(Vec3.directionFromRotation(0,heading).scale(2.4))),color);
        var entity=bird?BirdCameraView.ownedBird(minecraft):minecraft.player;
        if (entity!=null && entity.getDeltaMovement().horizontalDistanceSqr()>.009 && MapPerformance.stage()<7) {
            var velocity=entity.getDeltaMovement().scale(9);
            drawLine(g,List.of(point,point.add(velocity)),bird?0x99f0b369:0x9988caff);
        }
    }

    private final int[] unitLabelX=new int[24], unitLabelY=new int[24], unitLabelWidth=new int[24];
    private void renderUnits(GuiGraphics g) {
        int labels=0;
        long now=net.minecraft.Util.getMillis();
        for (var unit:atlas.units()) {
            var entity=world.getEntity(unit.entityId());
            if (entity==null || !entity.isAlive() || !entity.getUUID().equals(unit.id())) continue;
            var p=projection.project(local(unit.at(now)));
            if (!valid(p)) continue;
            int sx=(int)Math.round(p.x()), sy=(int)Math.round(p.y()), width=font.width(unit.label());
            g.fill(sx-1,sy,sx+2,sy+2,unit.color());
            boolean overlap=false;
            for (int i=0;i<labels;++i) {
                if (Math.abs(unitLabelX[i]-sx)*2<unitLabelWidth[i]+width+4 && Math.abs(unitLabelY[i]-sy)<12) {
                    overlap=true;
                    break;
                }
            }
            if (overlap || labels>=unitLabelX.length) continue;
            unitLabelX[labels]=sx; unitLabelY[labels]=sy; unitLabelWidth[labels++]=width;
            g.drawCenteredString(font,unit.label(),sx,sy-10,unit.color());
        }
    }

    private HologramProjection.Point local(double px,double py,double pz) { return new HologramProjection.Point(px-x,py-y,pz-z); }
    private HologramProjection.Point local(Vec3 p) { return local(p.x,p.y,p.z); }

    private BlockPos at(double mx,double my) {
        if (projection==null) return null;
        var ray=projection.ray(mx,my);
        double best=Double.POSITIVE_INFINITY;
        boolean known=false;
        for (Surface s:surfaces) {
            double t=Math.min(ray.triangle(s.a,s.b,s.c),ray.triangle(s.a,s.c,s.d));
            if (t<best) { best=t; known=!s.legacy; }
        }
        if (!known || !Double.isFinite(best)) return null;
        var hit=ray.at(best);
        var tile=atlas.tile(Mth.floor(hit.x()+x),Mth.floor(hit.z()+z));
        return tile==null?null:new BlockPos(tile.x(),tile.y(),tile.z());
    }

    @Override public boolean mouseClicked(double mx,double my,int button) {
        if (super.mouseClicked(mx,my,button)) return true;
        if (button==0 && clickCommandPanel(mx,my)) return true;
        if (ReconWindow.mapClick(mx,my,button)) { mapClicks.reset(); return true; }
        int tool=tool(mx,my);
        if (tool>=0) {
            if (button==1 && tool==2) {
                if (hasShiftDown()) {
                    minecraft.setScreen(new ConfirmScreen(ok -> {
                        if (ok) {
                            ClientEvents.resetWindowLayouts();
                            resetMapSize();
                            ReconWindow.resetWindowPreferences();
                        }
                        minecraft.setScreen(this);
                    },label("window_reset_all"),label("window_reset_confirmation")));
                } else resetMapSize();
            }
            if (button==0 && initialized) switch (tool) {
                case 0 -> { position(false); focusPlayer(); feedback(label("player")); }
                case 1 -> { focusBird(); birdSelected=BirdCameraView.ownedBird(minecraft)!=null; }
                case 2 -> toggleMapSize();
                case 3 -> onClose();
                default -> { }
            }
            return true;
        }
        if (button==0 && bounds.contains(mx,my) && (my<bounds.y()+18 ||
                mx>bounds.right()-13 && my>bounds.bottom()-13)) {
            windowDrag=my<bounds.y()+18 ? 1 : 2;
            downX=mx;downY=my;
            mapClicks.reset();
            return true;
        }
        if (projection==null || !bounds.content(mx,my)) return false;
        if (button==1) {
            rightPress=true;
            rightDragged=false;
            rightStartX=mx;
            rightStartY=my;
            mapClicks.reset();
            return true;
        }
        if (button==2) { clearMotion(); panning=true; follow=false; mapClicks.reset(); return true; }
        if (button!=0) return false;
        leftPress=true;leftDragged=false;
        downX=mx;downY=my;
        return true;
    }

    private boolean selectPosition(double mx,double my) {
        if(hasAltDown() && dev.arglasses.sandbox.Controls.fromMap(at(mx,my)))return true;
        if (ArsenalClient.aimingAtMap() && ArsenalClient.selectMap(at(mx,my))) return true;
        if (hasShiftDown() || moveMark) {
            var point=at(mx,my);
            if (point==null) { feedback(label("unknown")); return true; }
            var current=atlas.marks();
            if (!moveMark) {
                if (atlas.putMark(new MapAtlas.Mark(point,label("waypoint").getString()+" "+(current.size()+1),0),-1)) select(current.size());
            } else if (selected>=0 && selected<current.size()) {
                var mark=current.get(selected); atlas.putMark(new MapAtlas.Mark(point,mark.name(),mark.style()),selected);
                moveMark=false;
            }
            return true;
        }
        var bird=BirdCameraView.ownedBird(minecraft);
        if (bird!=null) {
            var projected=projection.project(local(bird.position()));
            if (Math.hypot(mx-projected.x(),my-projected.y())<10) {
                if (mapClicks.click(bird.getUUID(),mx,my,net.minecraft.Util.getMillis())) {
                    BirdCameraView.observeOwned(minecraft);
                } else {
                    birdSelected=true;
                    mapTarget=null;
                    infoBird=true;
                    feedback(label("bird_selected"));
                }
                return true;
            }
        }
        var marks=atlas.marks();
        for (int i=0;i<marks.size();i++) {
            var p=projection.project(local(Vec3.atBottomCenterOf(marks.get(i).pos())));
            if (Math.hypot(mx-p.x(),my-p.y())<10) { select(i); break; }
        }
        var hit=at(mx,my);
        if (hit!=null && mapClicks.click("terrain",mx,my,net.minecraft.Util.getMillis())) {
            clearMotion();
            follow=false;
            x=hit.getX()+.5;y=hit.getY();z=hit.getZ()+.5;
            feedback(label("map_focused"));
        }
        return true;
    }
    @Override public boolean mouseDragged(double x,double y,int button,double dx,double dy) {
        if (ReconWindow.mapDrag(button,dx,dy)) return true;
        if (button==0 && windowDrag!=0) {
            boolean big=FusionConfig.MAP_IMMERSIVE.get();
            if (windowDrag==1) {
                FusionConfig.MAP_WINDOW_X.set(Math.clamp(dev.arglasses.ui.window.HologramGesture.snap(
                        (bounds.x()+dx-5)/width,5d/width),0d,1d));
                FusionConfig.MAP_WINDOW_Y.set(Math.clamp(dev.arglasses.ui.window.HologramGesture.snap(
                        (bounds.y()+dy-5)/height,5d/height),0d,1d));
            } else {
                FusionConfig.MAP_WINDOW_WIDTH.set(Math.clamp((bounds.width()+dx)/(width*(big?.83:.69)),.35,1.6));
                FusionConfig.MAP_WINDOW_HEIGHT.set(Math.clamp((bounds.height()+dy)/(height*(big?.95:.79)),.35,1.6));
            }
            layoutWindow();
            return true;
        }
        if (button==0 && leftPress && !leftDragged && Math.hypot(x-downX,y-downY)>3) {
            leftDragged=true;panning=true;follow=false;clearMotion();mapClicks.reset();
        }
        if (button==1 && rightPress && !rightDragged && Math.hypot(x-rightStartX,y-rightStartY)>3) {
            rightDragged=true;
            rotating=true;
            clearMotion();
        }
        if (rotating && button==1) {
            yaw=Math.IEEEremainder(yaw+dx*.013,2*Math.PI); pitch=Math.clamp(pitch+dy*.012,.16,Math.PI/2);
            velocityYaw=dx*.10*FusionConfig.MAP_INERTIA.get();
            velocityPitch=dy*.08*FusionConfig.MAP_INERTIA.get();
            return true;
        }
        if (panning && (button==0 || button==2)) {
            double rate=.38/zoom;
            double moveX=(-Math.cos(yaw)*dx-Math.sin(yaw)*dy)*rate;
            double moveZ=(Math.sin(yaw)*dx-Math.cos(yaw)*dy)*rate;
            this.x+=moveX; this.z+=moveZ;
            velocityX=moveX*8*FusionConfig.MAP_INERTIA.get();
            velocityZ=moveZ*8*FusionConfig.MAP_INERTIA.get();
            return true;
        }
        return super.mouseDragged(x,y,button,dx,dy);
    }
    @Override public boolean mouseReleased(double x,double y,int button) {
        if (ReconWindow.mapRelease(button)) return true;
        if (button==0 && windowDrag!=0) { windowDrag=0; FusionConfig.CLIENT.save(); return true; }
        if (button==0 && leftPress) {
            leftPress=false;panning=false;
            if (!leftDragged && bounds.content(x,y)) selectPosition(x,y);
            return true;
        }
        if (button==1 && rightPress) {
            if (!rightDragged && bounds.content(x,y)) rightClickMap(x,y);
            rightPress=false;rightDragged=false;rotating=false;
            return true;
        }
        if (button==2 && panning) { panning=false;return true; }
        return super.mouseReleased(x,y,button);
    }

    /** 右键短击选择真实地表坐标；超过 3 像素的右键拖动继续旋转地图。 */
    private void rightClickMap(double mx,double my) {
        var point=at(mx,my);
        if (point==null) { feedback(label("unknown")); return; }
        mapTarget=point;
        birdSelected=false;
        selected=-1;
        if (BirdCameraView.ownedBird(minecraft)!=null) {
            BirdCameraView.navigateTo(minecraft,Vec3.atBottomCenterOf(point).add(0,5,0));
            feedback(label("sent"));
        } else {
            feedback(label("target_set"));
        }
        var survey = new dev.arglasses.client.map.SurveyProfile(dev.arglasses.core.smart.PlayerTech.level(minecraft.player,
                dev.arglasses.core.smart.PlayerTech.Module.NAVIGATION));
        var tile = survey.showsTerrainDetails() ? atlas.tile(point.getX(), point.getZ()) : null;
        if (tile != null && !tile.legacy()) {
            var key = net.minecraft.resources.ResourceLocation.tryParse(tile.block());
            if (key != null && net.minecraft.core.registries.BuiltInRegistries.BLOCK.containsKey(key))
                feedback(Component.translatable("map.arglasses.survey_detail", feedback.message(),
                        net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(key).getName(), tile.y()));
        }
    }
    @Override public boolean mouseScrolled(double mx,double my,double sx,double sy) {
        if (bounds.content(mx,my) && ArsenalClient.scrollMap(sy)) return true;
        if (!panelCollapsed && mx >= side && mx < side + buttonWidth && my >= commandBody() && sy != 0) {
            int overflow = Math.max(0, commandList().height() - commandVisible());
            commandScroll = Math.clamp(commandScroll - (int)Math.round(sy * 19), 0, overflow);
            return true;
        }
        if (bounds.contains(mx,my) && hasShiftDown()) {
            FusionConfig.MAP_BACKGROUND.set(Math.clamp(FusionConfig.MAP_BACKGROUND.get()+sy*.05,.35,1));
            FusionConfig.CLIENT.save();
            return true;
        }
        if (!bounds.content(mx,my) || ReconWindow.mapHit(mx,my) || projection==null || sy==0)
            return super.mouseScrolled(mx,my,sx,sy);
        double next=Math.clamp(zoom*Math.pow(1.12,sy),.26,4.0);
        var tile=at(mx,my);
        double planeY=tile==null?0:tile.getY()-y;
        var before=projection.ray(mx,my).atHeight(planeY);
        var after=projectionAt(next,Math.max(.72,Math.min(1,(System.nanoTime()-entered)/2e8))).ray(mx,my).atHeight(planeY);
        if (before!=null && after!=null && Math.hypot(before.x()-after.x(),before.z()-after.z())<256) {
            x+=before.x()-after.x(); z+=before.z()-after.z();
        }
        follow=false;
        clearMotion();
        zoom=next;
        return true;
    }

    private void select(int index) {
        selected=index;
        birdSelected=false;
        var mark=atlas.marks().get(index);
        if(name!=null) name.setValue(mark.name());
        style=mark.style();
        mapTarget=mark.pos();
    }
    private void updateMark() {
        if (atlas==null || selected<0 || selected>=atlas.marks().size()) return;
        var mark=atlas.marks().get(selected);
        String text=name.getValue().strip();
        if (!text.isEmpty()) atlas.putMark(new MapAtlas.Mark(mark.pos(),text,style),selected);
    }
    private void guide() {
        if (atlas!=null && selected>=0 && selected<atlas.marks().size()) {
            var position=atlas.marks().get(selected).pos();
            ClientEvents.selectMapWaypoint(position);
            feedback(Component.translatable("map.arglasses.guide_set",Math.round(minecraft.player.position().distanceTo(Vec3.atBottomCenterOf(position)))));
        }
    }
    private void route(boolean multiple) {
        if (atlas==null || BirdCameraView.ownedBird(minecraft)==null) { feedback(label("no_bird")); return; }
        var marks=atlas.marks();
        if (marks.isEmpty() || !multiple && (selected<0 || selected>=marks.size())) return;
        var chosen=multiple?marks.subList(0,Math.min(16,marks.size())):List.of(marks.get(selected));
        var points=chosen.stream().map(mark->Vec3.atBottomCenterOf(mark.pos()).add(0,6,0)).toList();
        if (multiple) BirdCameraView.assignRoute(minecraft,points);
        else BirdCameraView.navigateTo(minecraft,points.getFirst());
        feedback(label("sent"));
    }

    private void focusPlayer() { clearMotion(); follow=true; if(minecraft.player!=null) {var p=minecraft.player.position();x=p.x;y=p.y;z=p.z;} }
    private void focusBird() {
        var bird=BirdCameraView.ownedBird(minecraft);
        if (bird==null) { feedback(label("no_bird")); return; }
        clearMotion(); follow=false; x=bird.getX(); y=bird.getY()-5; z=bird.getZ(); infoBird=true;
    }
    private void clearMap() {
        if(atlas==null || !atlas.ready()) return;
        minecraft.setScreen(new ConfirmScreen(accepted -> {
            if(accepted) { atlas.clear(); selected=-1; }
            minecraft.setScreen(this);
        },label("erase"),label("erase_confirm")));
    }
    public double[] testMap() {
        if (!initialized || projection==null) return null;
        BlockPos probe=null;
        double px=0,py=0;
        for (int i=2;i<=8 && probe==null;i++) for (int j=2;j<=7 && probe==null;j++) {
            double tx=bounds.x()+bounds.width()*i*.1, ty=bounds.contentTop()
                    +(bounds.contentBottom()-bounds.contentTop())*j*.1;
            if (!ReconWindow.mapHit(tx,ty) && at(tx,ty)!=null) { probe=at(tx,ty);px=tx;py=ty; }
        }
        return new double[]{x,z,zoom,bounds.width(),bounds.height(),bounds.x(),bounds.y(),bounds.cx(),
                bounds.cy(),viewRight,px,py,probe==null?0:1};
    }

    @Override public void removed() {
        if (atlas!=null && initialized) {
            atlas.setView(new MapAtlas.View(yaw,pitch,zoom,heightScale,layers,follow));
            atlas.flush();
        }
        leftPress=rightPress=rightDragged=rotating=panning=false;
        windowDrag=0;
        mapClicks.reset();
        ReconWindow.resetMapInput();
        if (terrainBuffer!=null) terrainBuffer.close();
        if (gridBuffer!=null) gridBuffer.close();
        terrainBuffer=gridBuffer=null;
        terrainReady=gridReady=false;
        buffered=null;
        previousLods.clear();
        surfaces.clear();
        faces.clear();
        activeMeshes.clear();
        visibleCells.clear();
        coverage=new MapMeshes.Cell[0];
        nextMeshScan=0;
        if(atlas!=null) atlas.meshes().suspend();
    }
    @Override public void onClose() {
        if(atlas!=null && initialized) {
            atlas.setView(new MapAtlas.View(yaw,pitch,zoom,heightScale,layers,follow));
            atlas.flush();
        }
        super.onClose();
    }
}
