package dev.arglasses.arsenal.client;

import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.logging.LogUtils;
import com.mojang.math.Axis;
import dev.arglasses.arsenal.ArsenalConfig;
import dev.arglasses.arsenal.ProjectionAirframe;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import org.joml.Quaternionf;

/** Renders host-baked vehicle instances and their named bones. No Entity is constructed. */
final class SuperbProjectionModels {
    private record Model(Object instance,ResourceLocation texture,Method reset,Method render,
                         Method bone,Field rotation,List<Object> wheels,Method applyPose,Clip idle,Clip fire,Clip altFire,
                         Clip gear,Tracks tracks,float scale,ProjectionDetail detail) {}
    private record Tracks(List<Link> links, Field y, Field z, Field rotation, float[][] curve, float interval) {
        private record Link(Object move,Object rotate,float baseY,float baseZ,int number) {}
        void pose(double distance) throws IllegalAccessException {
            for (var link : links) {
                double phase = (distance*8 + link.number*interval) % 100 * 4;
                int row = (int)phase;
                float f = (float)(phase - row);
                var a = curve[row];
                var b = curve[row + 1];
                y.setFloat(link.move, link.baseY + net.minecraft.util.Mth.lerp(f,a[0],b[0]));
                z.setFloat(link.move, link.baseZ + net.minecraft.util.Mth.lerp(f,a[1],b[1]));
                double angle = a[2] + Math.IEEEremainder(b[2]-a[2],360)*f;
                ((Quaternionf)rotation.get(link.rotate)).rotationX((float)Math.toRadians(-angle));
            }
        }
    }
    private record Clip(Object state,Method sample,float duration) {
        Object at(double seconds) throws ReflectiveOperationException {
            return sample.invoke(state,(float)Math.clamp(seconds,0,duration));
        }
    }
    private static final HashMap<ResourceLocation,Model> MODELS=new HashMap<>();
    private static boolean reported;
    private record LevelKey(ResourceLocation id,int tier){}
    private static final HashMap<LevelKey,Model> LEVELS=new HashMap<>();

    // Reduce a private copy of the host geometry, preserving bones, UVs and all polygon meshes.
    private static Model reduced(ResourceLocation id, Model full, int tier) {
        if(tier<2)return full;
        return LEVELS.computeIfAbsent(new LevelKey(id,tier),key->{
            try {
                var assets=Minecraft.getInstance().getResourceManager();
                var path=id.withPath(n->"sbw/vehicles/"+n+".json");
                ResourceLocation geometry;
                try(var in=assets.getResourceOrThrow(path).openAsReader()){
                    geometry=ResourceLocation.parse(JsonParser.parseReader(in).getAsJsonObject().getAsJsonArray("Models")
                        .get(0).getAsJsonObject().get("Model").getAsString());
                }
                com.google.gson.JsonObject file;
                try(var in=assets.getResourceOrThrow(geometry).openAsReader()){
                    file=JsonParser.parseReader(in).getAsJsonObject();
                }
                int count=0,removed=0;
                var bones=file.getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject().getAsJsonArray("bones");
                for(var item:bones){
                    var cubes=item.getAsJsonObject().getAsJsonArray("cubes");
                    if(cubes==null)continue;
                    count+=cubes.size();
                    for(int i=cubes.size()-1;i>=0;i--){
                        var size=cubes.get(i).getAsJsonObject().getAsJsonArray("size");
                        double longest=0;
                        for(var axis:size)longest=Math.max(longest,Math.abs(axis.getAsDouble()));
                        if(longest<(tier==2?3.5:6.0)){cubes.remove(i);removed++;}
                    }
                }
                if(removed==0||removed*4>count*3)return full;
                String pkg="com.github.mcmodderanchor.simplebedrockmodel.";
                var gson=(com.google.gson.Gson)Class.forName(pkg+"v1.common.resource.GsonUtil").getField("CLIENT_GSON").get(null);
                var pojo=Class.forName(pkg+"v1.common.resource.pojo.BedrockModelPOJO");
                var opts=Class.forName(pkg+"v2.common.model.baked.BakerOptions");
                var type=full.instance.getClass();
                var kept=new java.util.HashSet<String>();
                for(var state:(Object[])type.getMethod("getBoneIndexes").invoke(full.instance))
                    kept.add((String)state.getClass().getMethod("name").invoke(state));
                var options=opts.getMethod("ofAnimatedBones",java.util.Set.class).invoke(null,kept);
                var host=type.getMethod("baseModel").getReturnType();
                var baked=host.getMethod("bake",pojo,opts).invoke(null,gson.fromJson(file,pojo),options);
                var instance=host.getMethod("createInstance").invoke(baked);
                var wheels=new java.util.ArrayList<Object>();
                for(var name:kept){
                    var bone=full.bone.invoke(instance,name);
                    if(bone==null)throw new IllegalStateException("Missing bone "+name);
                    if(name.matches("wheel[LR][0-9](Turn)?"))wheels.add(bone);
                }
                var links=full.tracks==null?null:tracks(instance,full.bone,full.bone.getReturnType());
                if(full.tracks!=null && links==null)return full;
                if(Boolean.getBoolean("arglasses.arsenalFieldQa"))
                    LogUtils.getLogger().info("CP6 baked {} tier={} original={} remaining={}",id,tier,count,count-removed);
                return new Model(instance,full.texture,full.reset,full.render,full.bone,full.rotation,
                    List.copyOf(wheels),full.applyPose,full.idle,full.fire,full.altFire,full.gear,links,full.scale,new ProjectionDetail());
            }catch(Exception|LinkageError ex){
                LogUtils.getLogger().warn("Using original geometry for {} LOD {}",id,tier,ex);
                return full;
            }
        });
    }

    private SuperbProjectionModels() {}
    static void invalidate() { MODELS.clear();LEVELS.clear();reported=false; }

    static List<ResourceLocation> available() {
        return ProjectionAirframe.hosts().stream().map(ProjectionAirframe::id)
                .filter(id->model(id)!=null).toList();
    }

    private static Model model(ResourceLocation id) {
        if (!ModList.get().isLoaded("superbwarfare")) return null;
        if (MODELS.containsKey(id)) return MODELS.get(id);
        try {
            var assets=Minecraft.getInstance().getResourceManager();
            var profile=id.withPath(path->"sbw/vehicles/"+path+".json");
            var source=assets.getResource(profile).orElse(null);
            if (source==null) return null;
            try (var reader=source.openAsReader()) {
                var style=JsonParser.parseReader(reader).getAsJsonObject();
                var entry=style.getAsJsonArray("Models").get(0).getAsJsonObject();
                var geometry=ResourceLocation.parse(entry.get("Model").getAsString());
                var texture=ResourceLocation.parse(entry.get("Texture").getAsString());
                if (assets.getResource(texture).isEmpty()) return null;
                var loader=Class.forName("com.atsuishio.superbwarfare.resource.model.VehicleModelReloadListener");
                var resource=loader.getField("INSTANCE").get(null);
                var relative=geometry.withPath(path->path.replaceFirst("^models/bedrock/vehicle/","").replaceFirst("\\.geo\\.json$",""));
                var baked=loader.getMethod("getModel",ResourceLocation.class).invoke(resource,relative);
                if (baked==null) baked=loader.getMethod("getModel",ResourceLocation.class).invoke(resource,geometry);
                if (baked==null) throw new IllegalStateException("Missing host-baked model "+geometry);
                var instance=baked.getClass().getMethod("createInstance").invoke(baked);
                var model=instance.getClass();
                var bone=model.getMethod("getBone",String.class);
                var state=bone.getReturnType();
                var wheels=new java.util.ArrayList<Object>();
                var names=state.getMethod("name");
                for (var part:(Object[])model.getMethod("getBoneIndexes").invoke(instance)) {
                    if (String.valueOf(names.invoke(part)).matches("wheel[LR][0-9](Turn)?")) wheels.add(part);
                }
                var clips=new HashMap<String,Clip>();
                if (style.has("Animation")) {
                    var key=ResourceLocation.parse(style.get("Animation").getAsString());
                    var animations=loader.getMethod("getAnimation",ResourceLocation.class);
                    var sequence=(List<?>)animations.invoke(resource,key);
                    if (sequence==null || sequence.isEmpty()) sequence=(List<?>)animations.invoke(resource,
                            key.withPath(path->path.replaceFirst("^animations/bedrock/vehicle/","").replaceFirst("\\.animation\\.json$","")));
                    if (sequence!=null) for (var animation:sequence) {
                        var type=animation.getClass();
                        String name=(String)type.getMethod("getName").invoke(animation);
                        var duration=((Number)type.getMethod("getEndTimeS").invoke(animation)).floatValue();
                        if (Float.isFinite(duration)) clips.put(name,new Clip(animation,type.getMethod("evaluate",float.class),Math.max(0,duration)));
                    }
                }
                if (Boolean.getBoolean("arglasses.arsenalVehicleQa")) LogUtils.getLogger().info(
                        "STAGE40 loaded original clips {} {}",id,clips.keySet());
                boolean tracked = id.getPath().equals("bmp_2");
                Tracks trackAnimation = tracked ? tracks(instance,bone,state) : null;
                var loaded=new Model(instance,texture,model.getMethod("resetPose"),
                        model.getMethod("renderToBuffer",PoseStack.class,MultiBufferSource.class,RenderType.class,RenderType.class,
                                int.class,int.class,float.class,float.class,float.class,float.class),bone,state.getField("rotation"),
                        List.copyOf(wheels),model.getMethod("applyPose",Class.forName("com.maydaymemory.mae.basic.Pose")),
                        clips.get("animation.cannon.idle"),clips.get("animation.cannon.fire"),clips.get("animation.cannon.fire.1"),
                        clips.get("animation.a_10.gear_up"),trackAnimation,tracked?.9f:1f,ProjectionDetail.read(geometry,instance));
                MODELS.put(id,loaded);
                return loaded;
            }
        } catch (Exception | LinkageError failure) {
            MODELS.put(id,null);
            report(failure);
            return null;
        }
    }

    static boolean render(ResourceLocation id,PoseStack pose,MultiBufferSource buffers,Vec3 body,Vec3 aim,
                          double time,double distance,double bank,double shotAge,int tier,boolean oppositeMuzzle,float r,float g,float b,float opacity,int overlay) {
        var profile = ProjectionAirframe.find(id);
        var original=model(id);
        if (profile==null || original==null) return false;
        var model=reduced(id,original,tier);
        pose.pushPose();
        try {
            model.reset.invoke(model.instance);
            if (model.gear!=null) model.applyPose.invoke(model.instance,model.gear.at(time/20));
            var clip = oppositeMuzzle && model.altFire != null ? model.altFire : model.fire;
            if (clip != null && shotAge/20 <= clip.duration) {
                model.applyPose.invoke(model.instance,clip.at(shotAge/20));
            } else if (model.idle!=null) model.applyPose.invoke(model.instance,model.idle.at(0));
            // Superb Warfare's original vehicle render frame puts the baked -Z nose toward the motion vector.
            pose.mulPose(Axis.YP.rotationDegrees(180));
            pose.scale(model.scale,model.scale,model.scale);
            if (profile.type() == dev.arglasses.arsenal.ArsenalPlan.Type.GROUND) {
                Vec3 localAim = dev.arglasses.arsenal.ProjectionPose.chassisAim(aim,body,bank);
                double yaw = Math.atan2(localAim.x,localAim.z);
                turn(model,"turret",0,(float)yaw,0);
                turn(model,"barrel",(float)Math.asin(Math.clamp(localAim.y,-1,1)),0,0);
                for (var wheel:model.wheels) rotate(model,wheel,(float)(-distance*2.0),0,0);
                if (model.tracks != null) model.tracks.pose(distance);
            } else if (profile.rotorcraft()) {
                turn(model,"move_propeller",0,(float)(time*.81),0);
                turn(model,"move_tailPropeller",(float)(-time*4.86),0,0);
            } else {
                if (model.fire==null) turn(model,"rot_barrel",0,0,(float)(Math.max(0,4-shotAge)*.75));
                for (String name:List.of("move_wingLR","move_wingRR","move_wingLR2","move_wingRR2",
                        "move_wingLB","move_wingRB")) turn(model,name,(float)(body.y*.35),0,0);
            }
            var layer=ProjectionMaterial.layer(model.texture);
            model.detail.draw(tier,()->{model.render.invoke(model.instance,pose,buffers,layer,ProjectionMaterial.triangles(model.texture),0xf000f0,overlay,r,g,b,opacity);return null;});
            return true;
        } catch (Exception | LinkageError failure) {
            report(failure);
            return false;
        } finally { pose.popPose(); }
    }

    /** Samples the host's geometry-only track curves once. No VehicleEntity or rendering callback is invoked. */
    private static Tracks tracks(Object instance, Method bone, Class<?> state) {
        try {
            var mc = Minecraft.getInstance();
            var dispatcher = mc.getEntityRenderDispatcher();
            var context = new net.minecraft.client.renderer.entity.EntityRendererProvider.Context(dispatcher,mc.getItemRenderer(),
                    mc.getBlockRenderer(),dispatcher.getItemInHandRenderer(),mc.getResourceManager(),mc.getEntityModels(),mc.font);
            var host = Class.forName("com.atsuishio.superbwarfare.client.renderer.entity.Bmp2Renderer");
            var renderer = host.getConstructor(context.getClass()).newInstance(context);
            var getY = host.getMethod("getBoneMoveY",float.class);
            var getZ = host.getMethod("getBoneMoveZ",float.class);
            var getRotation = host.getMethod("getBoneRotX",float.class);
            float interval = ((Number)host.getMethod("getTrackDistance").invoke(renderer)).floatValue();
            var y = state.getField("y");
            var z = state.getField("z");
            var rotation = state.getField("rotation");
            var links = new java.util.ArrayList<Tracks.Link>();
            for (String side : List.of("L","R")) {
                for (int i=0; i<100; i++) {
                    var move = bone.invoke(instance, "trackMov"+side+i);
                    var turn = bone.invoke(instance, "trackRot"+side+i);
                    if (move == null || turn == null) break;
                    links.add(new Tracks.Link(move,turn,y.getFloat(move),z.getFloat(move),i));
                }
            }
            if (links.isEmpty() || !Float.isFinite(interval) || interval<=0) return null;
            float[][] curve = new float[401][3];
            for (int i=0;i<curve.length;i++) {
                float x = (i%400)*.25f;
                curve[i][0] = ((Number)getY.invoke(renderer,x)).floatValue();
                curve[i][1] = ((Number)getZ.invoke(renderer,x)).floatValue();
                curve[i][2] = ((Number)getRotation.invoke(renderer,x)).floatValue();
            }
            if (Boolean.getBoolean("arglasses.arsenalVehicleQa")) LogUtils.getLogger().info(
                    "STAGE40 cached {} BMP-2 native track links",links.size());
            return new Tracks(List.copyOf(links),y,z,rotation,curve,interval);
        } catch (Exception | LinkageError failure) {
            LogUtils.getLogger().warn("Superb Warfare projection track curves unavailable; retaining the original hull",failure);
            return null;
        }
    }

    private static void turn(Model model,String name,float x,float y,float z) throws ReflectiveOperationException {
        var bone=model.bone.invoke(model.instance,name);
        if (bone!=null) rotate(model,bone,x,y,z);
    }

    private static void rotate(Model model,Object bone,float x,float y,float z) throws IllegalAccessException {
        ((Quaternionf)model.rotation.get(bone)).rotateXYZ(x,y,z);
    }

    static void sound(ResourceLocation id,Vec3 point) {
        var mc=Minecraft.getInstance();
        if (mc.level==null) return;
        var profile = ProjectionAirframe.find(id);
        if (profile == null) return;
        var key = id.withPath(profile.sound());
        var sound=net.minecraft.core.registries.BuiltInRegistries.SOUND_EVENT.get(key);
        if (sound!=null) mc.level.playLocalSound(point.x,point.y,point.z,sound,net.minecraft.sounds.SoundSource.PLAYERS,
                ArsenalConfig.VOLUME.get().floatValue(),1,false);
    }

    private static void report(Throwable error) {
        if (reported) return;
        reported=true;
        LogUtils.getLogger().warn("Superb Warfare projection model unavailable",error);
    }
}
