package dev.arglasses.arsenal.client;

import com.google.gson.JsonParser;
import java.lang.reflect.Field;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;

/** Optional Bedrock leaf culling. Never change host-owned models or hide parent nodes. */
final class ProjectionDetail {
    private record Part(Object state,int tier,int cubes){}
    private final List<Part> parts=new ArrayList<>();
    private Field visible;
    private int current=-1;
    static ProjectionDetail read(ResourceLocation geometry,Object instance){
        var detail=new ProjectionDetail();
        try(var input=Minecraft.getInstance().getResourceManager().getResourceOrThrow(geometry).openAsReader()){
            var bones=JsonParser.parseReader(input).getAsJsonObject().getAsJsonArray("minecraft:geometry").get(0)
                .getAsJsonObject().getAsJsonArray("bones");
            var parents=new HashSet<String>();
            for(var e:bones)if(e.getAsJsonObject().has("parent"))parents.add(e.getAsJsonObject().get("parent").getAsString());
            var lookup=instance.getClass().getMethod("getBone",String.class);
            detail.visible=lookup.getReturnType().getField("visible");
            for(var e:bones){
                var b=e.getAsJsonObject();
                String name=b.get("name").getAsString();
                if(parents.contains(name)||!b.has("cubes")||b.has("rotation")&&b.has("locators"))continue;
                var cubes=b.getAsJsonArray("cubes");
                if(cubes.isEmpty())continue;
                double[] lo={1e8,1e8,1e8},hi={-1e8,-1e8,-1e8};
                for(var c:cubes)for(int i=0;i<3;i++){
                    var cube=c.getAsJsonObject();
                    double start=cube.getAsJsonArray("origin").get(i).getAsDouble();
                    lo[i]=Math.min(lo[i],start);hi[i]=Math.max(hi[i],start+cube.getAsJsonArray("size").get(i).getAsDouble());
                }
                double extent=Math.max(hi[0]-lo[0],Math.max(hi[1]-lo[1],hi[2]-lo[2]));
                Object part=lookup.invoke(instance,name);
                if(part!=null&&extent<=12)detail.parts.add(new Part(part,extent<=3?1:extent<=7?2:3,cubes.size()));
            }
        }catch(Exception|LinkageError failure){detail.parts.clear();com.mojang.logging.LogUtils.getLogger().warn("Full detail fallback {}",geometry,failure);}
        return detail;
    }
    void draw(int tier,java.util.concurrent.Callable<Void> render)throws Exception{
        if(tier==0||parts.isEmpty()){render.call();return;}
        int removed=0;
        var restore=new ArrayList<Object>();
        try{
            for(var p:parts)if(p.tier<=tier&&visible.getBoolean(p.state)){
                restore.add(p.state);visible.setBoolean(p.state,false);removed+=p.cubes;
            }
            render.call();
            if(current!=tier&&Boolean.getBoolean("arglasses.arsenalFieldQa"))
                com.mojang.logging.LogUtils.getLogger().info("CP5 geometry tier={} hiddenLeaves={} excludedCubes={}",tier,restore.size(),removed);
            current=tier;
        }finally{for(var part:restore)visible.setBoolean(part,true);}
    }
}
