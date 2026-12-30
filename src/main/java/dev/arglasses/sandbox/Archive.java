package dev.arglasses.sandbox;

import dev.arglasses.client.map.MapAtlas;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.*;
import net.minecraft.client.Minecraft;
import static dev.arglasses.sandbox.TableScene.*;

/** Display-only history. Identical column pages are referenced by index across local captures. */
final class Archive {
    record Page(int[] y,String[] block){
        @Override public int hashCode(){return 31*Arrays.hashCode(y)+Arrays.hashCode(block);}
        @Override public boolean equals(Object other){return other instanceof Page p&&Arrays.equals(y,p.y)&&Arrays.equals(block,p.block);}
    }
    record Frame(long time,int x,int z,int width,int cut,Desk.Rim rim,Map<Long,Page> pages){ @Override public int hashCode(){return Long.hashCode(time);} }
    static final ExecutorService io=new ThreadPoolExecutor(1,1,0,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<>(12),
        r->{var thread=new Thread(r,"XG local history");thread.setDaemon(true);return thread;});
    static final int MAGIC=0x58473432;
    static String action(Desk.Node n,View v,String op){
        var atlas=MapAtlas.current();
        if(atlas==null||!atlas.ready()||!atlas.writable())return Controls.tr("unavailable").getString();
        Path path=atlas.tableFolder().resolve("history.v1.gz");
        Map<Long,Page> pages=new LinkedHashMap<>();
        if(op.equals("save")){
            if(v.frame!=null)return Controls.tr("unavailable").getString();
            var plan=plans.get(v);
            if(plan!=null)for(var part:plan.parts){
                var t=Relief.tiles.get(new Relief.Key(part.x(),part.z(),v.lodAt(part),v.bottom(n),v.ceiling(n),null));
                if(t==null||t.old||t.blocks==null)continue;
                var ids=t.blocks.clone();
                for(int i=0;i<256;i++){
                    int dx=part.x()*16+(i&15)-v.x,dz=part.z()*16+(i>>4)-v.z;
                    if(!v.inside(dx,dz))ids[i]=null;
                }
                pages.put(MapAtlas.key(part.x(),part.z()),new Page(t.heights,ids));
                if(pages.size()==768)break;
            }
            if(pages.isEmpty())return Controls.tr("unavailable").getString();
        }
        Frame snap=new Frame(System.currentTimeMillis(),v.x,v.z,v.width,v.cut,v.rim,Map.copyOf(pages));
        long previous=v.frame==null?-1:v.frame.time;
        if("forget".equals(op)&&previous==-1)return Controls.tr("history").getString();
        try{
            io.execute(()->{
                try{
                    List<Frame> all=Files.isRegularFile(path)?load(path):new ArrayList<>();
                    Frame next=null;
                    if(op.equals("save")){
                        all.addFirst(snap);if(all.size()>6)all.removeLast();
                        write(path,all);
                    }else if(op.equals("forget")){
                        all.removeIf(f->f.time==previous);write(path,all);
                    }else{
                        if(all.isEmpty())throw new IOException("No local history");
                        int i=0;
                        if(previous!=-1){while(i<all.size()&&all.get(i).time!=previous)i++;i++;}
                        if(i<all.size())next=all.get(i);
                    }
                    var result=next;
                    mc.execute(()->{
                        if(n.isRemoved()||n.getLevel()!=mc.level)return;
                        v.frame=result;
                        if(result!=null){v.x=result.x;v.z=result.z;v.width=result.width;v.cut=result.cut;v.rim=result.rim;}else if(previous!=-1){v.rim=Desk.Rim.ZERO;v.x=n.center.getX();v.z=n.center.getZ();v.width=n.span;v.cut=0;}
                        notifyUser("done");
                    });
                }catch(Exception failure){mc.execute(()->notifyUser("unavailable"));}
            });
        }catch(RejectedExecutionException ex){return Controls.tr("unavailable").getString();}
        return Controls.tr("reading").getString();
    }
    static void notifyUser(String key){
        if(mc.screen instanceof Controls c)c.message=Controls.tr(key).getString();
        else if(mc.player!=null)mc.player.displayClientMessage(Controls.tr(key),true);
    }
    static void write(Path file,List<Frame> all)throws IOException{
        Files.createDirectories(file.getParent());
        var dictionary=new LinkedHashMap<Page,Integer>();
        for(Frame f:all)for(Page p:f.pages.values())dictionary.computeIfAbsent(p,key->dictionary.size());
        var temp=file.resolveSibling("history.part");
        try{
            try(var out=new DataOutputStream(new BufferedOutputStream(new GZIPOutputStream(Files.newOutputStream(temp))))){
                out.writeInt(MAGIC+1);out.writeInt(dictionary.size());
                for(Page page:dictionary.keySet()){
                    for(int i=0;i<256;i++){
                        out.writeInt(page.y[i]);out.writeUTF(page.block[i]==null?"":page.block[i]);
                    }
                }
                out.writeInt(all.size());
                for(var f:all){
                    out.writeLong(f.time);out.writeInt(f.x);out.writeInt(f.z);out.writeInt(f.width);out.writeInt(f.cut);out.writeInt(f.rim.west());out.writeInt(f.rim.east());out.writeInt(f.rim.north());out.writeInt(f.rim.south());out.writeInt(f.pages.size());
                    for(var entry:f.pages.entrySet()){out.writeLong(entry.getKey());out.writeInt(dictionary.get(entry.getValue()));}
                }
            }
            if(Files.size(temp)>16*1024*1024)throw new IOException("History budget");
            Files.move(temp,file,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
        }finally{Files.deleteIfExists(temp);}
    }
    static int count(DataInputStream in,int limit)throws IOException{
        int n=in.readInt();if(n<0||n>limit)throw new IOException("Invalid history");return n;
    }
    static List<Frame> load(Path file)throws IOException{
        var frames=new ArrayList<Frame>();var pages=new ArrayList<Page>();
        try(var in=new DataInputStream(new BufferedInputStream(new GZIPInputStream(Files.newInputStream(file))))){
            int version=in.readInt();if(version!=MAGIC&&version!=MAGIC+1)throw new IOException("Unknown format");
            var names=new HashMap<String,String>();
            for(int p=count(in,4608);p>0;p--){
                int[] y=new int[256];String[] ids=new String[256];
                for(int i=0;i<256;i++){
                    y[i]=in.readInt();String b=in.readUTF();
                    if(b.length()>256||names.size()>16384)throw new IOException("Invalid block palette");
                    if(!b.isEmpty())ids[i]=names.computeIfAbsent(b,key->key);
                }
                pages.add(new Page(y,ids));
            }
            for(int i=count(in,6);i>0;i--){
                long t=in.readLong();int x=in.readInt(),z=in.readInt(),width=count(in,65536),cut=in.readInt();
                Desk.Rim rim=version==MAGIC?Desk.Rim.ZERO:new Desk.Rim(count(in,65536),count(in,65536),count(in,65536),count(in,65536));
                if(width+rim.extra()>65536||width<16||Math.abs((long)cut)>4096)throw new IOException("Invalid extent");
                var map=new HashMap<Long,Page>();
                for(int j=count(in,768);j>0;j--)map.put(in.readLong(),pages.get(count(in,pages.size()-1)));
                frames.add(new Frame(t,x,z,width,cut,rim,Map.copyOf(map)));
            }
            if(in.read()!=-1)throw new IOException("Unconsumed data");
        }
        return frames;
    }
}
