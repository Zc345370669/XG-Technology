package dev.arglasses.sandbox;

import dev.arglasses.client.map.MapAtlas;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.RejectedExecutionException;
import static dev.arglasses.sandbox.TableScene.*;

/** Private camera state, isolated by world, dimension, user and desk UUID. No shared authority. */
final class Bookmarks {
    private static final int MAGIC=0x58475033;
    private record Pose(int x,int z,int width,int cut,int mode,float size,float yaw,float up,
                        float exaggeration,float offset,float depth,float alpha,float glow,float tilt,
                        boolean half,boolean locked,boolean mini){
        Pose(View v){
            this(v.x,v.z,v.width,v.cut,v.mode,v.size,v.yaw,v.up,v.exaggeration,v.offset,v.depth,v.alpha,v.glow,v.tilt,v.half,v.locked,v.mini);
        }
        void put(DataOutputStream out)throws IOException{
            out.writeInt(x);out.writeInt(z);out.writeInt(width);out.writeInt(cut);out.writeInt(mode);
            for(float f:new float[]{size,yaw,up,exaggeration,offset,depth,alpha,glow,tilt})out.writeFloat(f);
            out.writeBoolean(half);out.writeBoolean(locked);out.writeBoolean(mini);
        }
        static Pose get(DataInputStream in)throws IOException{
            int x=in.readInt(),z=in.readInt(),w=in.readInt(),cut=in.readInt(),mode=in.readInt();
            if(Math.abs((long)x)>30000000||Math.abs((long)z)>30000000||w<16||w>65536||Math.abs((long)cut)>4096||mode<0||mode>4)
                throw new IOException("Corrupt view");
            float[] f=new float[9];
            for(int i=0;i<f.length;i++){
                f[i]=in.readFloat();if(!Float.isFinite(f[i]))throw new IOException("Invalid transform");
            }
            return new Pose(x,z,w,cut,mode,f[0],f[1],f[2],f[3],f[4],f[5],f[6],f[7],f[8],in.readBoolean(),in.readBoolean(),in.readBoolean());
        }
        void apply(View v,Desk.Node n,boolean main){
            v.x=x;v.z=z;v.mode=mode;v.cut=Math.clamp(cut,level.getMinBuildHeight()-n.center.getY(),level.getMaxBuildHeight()-1-n.center.getY());
            v.size=main?n.size:Math.clamp(size,1f,12f);
            v.width=v.rim.fits(width,v.size,Desk.extent(mc.player),Desk.physical(mc.player))?width:main?n.span:64;
            v.yaw=yaw;v.up=Math.clamp(up,1f,12f);v.exaggeration=Math.clamp(exaggeration,.25f,5f);
            v.offset=Math.clamp(offset,-66f,66f);v.depth=Math.clamp(depth,-66f,66f);
            v.alpha=Math.clamp(alpha,.05f,1f);v.glow=Math.clamp(glow,0f,2f);v.tilt=Math.clamp(tilt,-1.1f,1.1f);
            v.half=half;v.locked=locked;v.mini=!main&&mini;
        }
    }
    private static Path file(Desk.Node n){
        var a=MapAtlas.current();
        if(mc.player==null||n.getLevel()!=level||!MapAtlas.attachedTo(level,mc.player.getUUID())||!a.ready()||!a.writable())return null;
        return a.tableFolder().resolve(n.id+".view");
    }
    static void write(Desk.Node n,Sheet sheet){
        var file=file(n);if(file==null||n.isRemoved()||sheet.main.frame!=null)return;
        List<Pose> poses=new ArrayList<>();poses.add(new Pose(sheet.main));
        for(var child:sheet.children)if(child.frame==null)poses.add(new Pose(child));
        int[] depths=java.util.stream.Stream.concat(java.util.stream.Stream.of(sheet.main),sheet.children.stream().filter(v->v.frame==null)).mapToInt(v->v.thickness).toArray();
        long anchor=n.center.asLong();int span=n.span;
        try{
            Archive.io.execute(()->{
                var tmp=file.resolveSibling(file.getFileName()+".part");
                try{
                    Files.createDirectories(file.getParent());
                    try(var out=new DataOutputStream(Files.newOutputStream(tmp))){
                        out.writeInt(MAGIC);out.writeLong(anchor);out.writeInt(span);out.writeInt(poses.size());
                        for(var pose:poses)pose.put(out);
                        for(int d:depths)out.writeByte(d);
                    }
                    Files.move(tmp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
                }catch(IOException e){com.mojang.logging.LogUtils.getLogger().warn("View save skipped",e);}
            });
        }catch(RejectedExecutionException ignored){}
    }
    static void read(Desk.Node n,Sheet sheet){
        Path file=file(n);if(file==null)return;
        sheet.loaded=true;
        try{
            Archive.io.execute(()->{
                if(!Files.isRegularFile(file))return;
                try(var in=new DataInputStream(Files.newInputStream(file))){
                    if(in.readInt()!=MAGIC)return;
                    long anchor=in.readLong();int span=in.readInt(),count=in.readInt();
                    if(count<1||count>4)return;
                    var poses=new ArrayList<Pose>();for(int i=0;i<count;i++)poses.add(Pose.get(in));
                    // CP3 在姿态记录处结束，新版尾部增加每个视图的剖层厚度。
                    var depths=in.readNBytes(count+1);if(depths.length!=0&&depths.length!=count)return;
                    mc.execute(()->{
                        if(n.isRemoved()||mc.player==null||mc.level!=n.getLevel()||sheets.get(n.id)!=sheet||!file.equals(file(n))
                            ||n.center.asLong()!=anchor||n.span!=span||mc.screen instanceof Controls||!sheet.children.isEmpty())return;
                        poses.getFirst().apply(sheet.main,n,true);if(depths.length>0)sheet.main.thickness=Math.clamp(depths[0],1,96);
                        for(int i=1;i<count;i++){var child=new View();poses.get(i).apply(child,n,false);if(depths.length>0)child.thickness=Math.clamp(depths[i],1,96);sheet.children.add(child);}
                    });
                }catch(IOException ignored){} // Truncated or invalid files never partially replace the view.
            });
        }catch(RejectedExecutionException ex){sheet.loaded=false;}
    }
}
