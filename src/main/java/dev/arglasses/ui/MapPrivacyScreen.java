package dev.arglasses.ui;

import dev.arglasses.ARGlasses;
import dev.arglasses.core.smart.MapPrivacy;
import dev.arglasses.core.smart.MapPrivacy.*;
import dev.arglasses.reconbird.client.HologramMapScreen;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** 死亡记录和共享数据由服务端发送。此界面不会把临时坐标写入个人图集。 */
@EventBusSubscriber(modid=ARGlasses.ID,value=Dist.CLIENT)
public final class MapPrivacyScreen extends ConsoleScreen {
    private static State snapshot=State.EMPTY;
    private static long receivedAt;
    private static List<Link> active=List.of();
    private static long activeUntil;
    private static final Set<String> warnings=new HashSet<>();
    private static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(ZoneId.systemDefault());
    private final boolean deaths;
    private final net.minecraft.core.BlockPos waypoint;
    private final HologramMapScreen parent;
    private EditBox name,time;
    private int scope,first,selected=-1;
    public MapPrivacyScreen(boolean deaths) {this(deaths,null,null);}
    public MapPrivacyScreen(boolean deaths,HologramMapScreen parent,net.minecraft.core.BlockPos waypoint) {
        super(deaths?"privacy.arglasses.deaths":"privacy.arglasses.sharing");
        this.deaths=deaths;this.parent=parent;this.waypoint=waypoint;
        if(waypoint!=null) scope=MapPrivacy.WAYPOINT;
    }
    public static void bind() {MapPrivacy.bindClient(MapPrivacyScreen::receive);}
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {snapshot=State.EMPTY;active=List.of();activeUntil=0;warnings.clear();BackpackScreen.receiveFavorites(Set.of());}
    private static long serverNow() {return snapshot.clock()+(System.nanoTime()-receivedAt)/1_000_000;}
    public static List<Point> deaths() {return snapshot.deaths();}
    public static List<Link> active() {
        if(snapshot.links().isEmpty()) return List.of();
        long now=serverNow();
        if(now>=activeUntil) {
            active=snapshot.links().stream().filter(link->!link.outgoing() && link.end()>now).toList();
            activeUntil=active.stream().mapToLong(Link::end).min().orElse(Long.MAX_VALUE);
        }
        return active;
    }
    private static void receive(State next) {
        long now=next.clock();
        receivedAt=System.nanoTime();
        for(var link:next.links()) {
            String id=link.name()+link.outgoing()+link.end();
            if(link.end()>now && link.end()-now<=60_000 && warnings.add(id))
                SmartCore.notice("map_until_"+id,key("ending",link.name()),2);
        }
        for(var previous:snapshot.links()) {
            if(previous.end()>0 && next.links().stream().noneMatch(link->link.end()>0 && samePeer(previous,link))) {
                SmartCore.notice("map_end_"+previous.name(),key("ended",previous.name()),1);
                warnings.remove(previous.name()+previous.outgoing()+previous.end());
            }
        }
        snapshot=next;
        activeUntil=0;
        warnings.removeIf(id->next.links().stream().noneMatch(link->id.equals(link.name()+link.outgoing()+link.end())));
    }
    private static boolean samePeer(Link a,Link b) {return a.outgoing()==b.outgoing() && a.name().equals(b.name());}
    private static Component key(String part,Object... args) {return Component.translatable("privacy.arglasses."+part,args);}

    @Override protected void init() {
        super.init();
        send(0,"",0,0,0);
        if(deaths) {
            buttons(new String[]{"map","guide","delete","close"},new Runnable[]{()->focus(false),()->focus(true),this::forget,this::onClose});
        } else {
            if(name==null) {
                name=new EditBox(font,left+8,top+24,94,16,key("player"));
                name.setMaxLength(16);name.setHint(key("player"));
                time=new EditBox(font,left+108,top+24,44,16,key("minutes"));
                time.setMaxLength(4);time.setValue("30");time.setFilter(s->s.matches("[0-9]*"));
            }
            name.setPosition(left+8,top+24);time.setPosition(left+108,top+24);
            addRenderableWidget(name);addRenderableWidget(time);
            int control=Math.max(10,(panelWidth-174)/3);
            int[] bits={MapPrivacy.POSITION,MapPrivacy.DEATH,MapPrivacy.WAYPOINT};
            for(int i=0;i<bits.length;i++) {
                int bit=bits[i];
                var toggle=addRenderableWidget(Button.builder(scopeLabel(bit),b->toggleScope(b,bit))
                        .bounds(left+158+i*(control+3),top+24,control,16).build());
                if(bit==MapPrivacy.WAYPOINT && waypoint==null) toggle.active=false;
            }
            buttons(new String[]{"invite","accept","extend","end","close"},
                    new Runnable[]{()->send(1),()->send(2),()->send(4),()->send(3),this::onClose});
        }
    }
    private void buttons(String[] keys,Runnable[] actions) {
        int size=(panelWidth-12)/keys.length;
        for(int i=0;i<keys.length;i++) {
            Runnable action=actions[i];
            addRenderableWidget(Button.builder(key(keys[i]),b->action.run()).bounds(left+6+i*size,top+panelHeight-23,size-3,17).build());
        }
    }
    private void toggleScope(Button button,int bit) {
        scope^=bit;
        button.setMessage(scopeLabel(bit));
    }
    private Component scopeLabel(int bit) {return key(bit==MapPrivacy.POSITION?"position":bit==MapPrivacy.DEATH?"death":"waypoint").copy().append((scope&bit)!=0?"  ✓":"  ○");}
    private void send(int action) {
        int minutes=time.getValue().isEmpty()?0:Integer.parseInt(time.getValue());
        send(action,name.getValue().strip(),scope,minutes,0,waypoint);
    }
    private static void send(int action,String name,int scope,int minutes,long record) {send(action,name,scope,minutes,record,null);}
    private static void send(int action,String name,int scope,int minutes,long record,net.minecraft.core.BlockPos pin) {
        PacketDistributor.sendToServer(new Request(action,name,scope,minutes,record,pin));
    }
    private Point selectedPoint() {return selected>=0 && selected<snapshot.deaths().size()?snapshot.deaths().get(selected):null;}
    private void forget() {
        Point point=selectedPoint();
        if(point!=null) send(5,"",0,0,point.time());
        selected=-1;
    }
    private void focus(boolean guide) {
        Point point=selectedPoint();
        if(point==null || minecraft.level==null || !minecraft.level.dimension().location().equals(point.dimension())) return;
        var map=new HologramMapScreen(HologramMapScreen.Command.OPEN);
        map.focusRecord(point,guide);
        minecraft.setScreen(map);
    }

    private int rows() {return Math.max(1,(panelHeight-(deaths?55:75))/19);}
    private int topRows() {return top+(deaths?23:45);}
    @Override public void render(GuiGraphics g,int mx,int my,float partial) {
        console(g);super.render(g,mx,my,partial);
        int size=deaths?snapshot.deaths().size():snapshot.links().size();
        first=Math.clamp(first,0,Math.max(0,size-rows()));
        if(size==0) text(g,key(deaths?"no_deaths":"no_links"),9,topRows()-top+3,MUTED);
        long now=serverNow();
        for(int n=first;n<Math.min(size,first+rows());n++) {
            int y=topRows()-top+(n-first)*19;
            g.fill(left+8,top+y,left+panelWidth-8,top+y+17,n==selected?0x884babbb:0x403f7f9a);
            if(deaths) {
                var p=snapshot.deaths().get(n);
                var pos=p.position();
                var direction="";
                if(minecraft.player!=null && minecraft.level.dimension().location().equals(p.dimension())) {
                    int dx=pos.getX()-minecraft.player.getBlockX(),dz=pos.getZ()-minecraft.player.getBlockZ();
                    direction=String.format(java.util.Locale.ROOT," · %.0fm %s",Math.hypot(dx,dz),
                            Math.abs(dx)>=Math.abs(dz)?(dx>=0?"E":"W"):(dz>=0?"S":"N"));
                }
                fittedText(g,Component.literal(DATE.format(Instant.ofEpochMilli(p.time()))+" · "+p.dimension()+" "
                        +pos.getX()+"/"+pos.getY()+"/"+pos.getZ()+direction+" · "+p.label()),11,y+4,panelWidth-22,TEXT);
            } else {
                var link=snapshot.links().get(n);
                var scopes=Component.empty();
                for(int bit:new int[]{MapPrivacy.POSITION,MapPrivacy.DEATH,MapPrivacy.WAYPOINT}) if((link.scope()&bit)!=0) {
                    if(!scopes.getSiblings().isEmpty()) scopes.append(" + ");
                    scopes.append(key(bit==MapPrivacy.POSITION?"position":bit==MapPrivacy.DEATH?"death":"waypoint"));
                }
                var title=key(link.outgoing()?"outgoing":"incoming",link.name(),scopes,
                        link.end()>now?format(link.end()-now):key("pending"));
                if(link.end()>now && link.invitation()>now) title=title.copy().append(" · ").append(key("pending"));
                fittedText(g,title,11,y+3,panelWidth-22,TEXT);
                if(link.end()>now) {
                    int bar=(int)Math.clamp((link.end()-now)/60_000,1,panelWidth-20);
                    g.fill(left+10,top+y+14,left+10+bar,top+y+15,0xff82e5f8);
                }
            }
        }
    }
    private static String format(long millis) {
        long seconds=Math.max(0,millis/1000);
        return String.format(java.util.Locale.ROOT,"%02d:%02d:%02d",seconds/3600,seconds/60%60,seconds%60);
    }
    @Override public boolean mouseClicked(double x,double y,int button) {
        int row=(int)(y-topRows())/19;
        int count=deaths?snapshot.deaths().size():snapshot.links().size();
        if(button==0 && x>=left+8 && x<left+panelWidth-8 && y>=topRows() && row<rows() && first+row<count) {
            selected=first+row;
            if(!deaths) name.setValue(snapshot.links().get(selected).name());
            return true;
        }
        return super.mouseClicked(x,y,button);
    }
    @Override public boolean mouseScrolled(double x,double y,double dx,double dy) {
        first=Math.clamp(first-(int)Math.signum(dy),0,Math.max(0,(deaths?snapshot.deaths().size():snapshot.links().size())-rows()));
        return true;
    }
    @Override public void onClose() {minecraft.setScreen(parent);}
    @Override public void renderBackground(GuiGraphics g,int x,int y,float dt) {}
}
