package dev.arglasses.reconbird.client;

import java.util.Map;
import java.util.HashMap;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;

/** 从原始 Blockbench v0.6 的旋转关键帧生成；仅客户端表现，不改变实体物理。 */
public final class BlockbenchClipPlayer {
  private BlockbenchClipPlayer() {}
  private record Key(float time,float x,float y,float z) {}
  private record Track(String path,Key[] keys) {}
  private record Clip(float length,boolean loop,Track[] tracks) {}
  private static final Map<String,Clip> CLIPS = new HashMap<>();
  static {
    CLIPS.put("idle_scan", new Clip(3.0f, true, new Track[]{
      new Track("body_root/neck/head",new Key[]{new Key(0.0f,0.0f,-12.0f,0.0f),new Key(1.5f,3.0f,14.0f,0.0f),new Key(3.0f,0.0f,-12.0f,0.0f)}),
      new Track("body_root/neck",new Key[]{new Key(0.0f,0.0f,0.0f,0.0f),new Key(1.5f,2.0f,0.0f,0.0f),new Key(3.0f,0.0f,0.0f,0.0f)}),
    }));
    CLIPS.put("wing_flap", new Clip(0.8f, true, new Track[]{
      new Track("body_root/left_wing_shoulder",new Key[]{new Key(0.0f,0.0f,0.0f,-15.0f),new Key(0.2f,0.0f,0.0f,48.0f),new Key(0.4f,0.0f,0.0f,-15.0f),new Key(0.8f,0.0f,0.0f,-15.0f)}),
      new Track("body_root/right_wing_shoulder",new Key[]{new Key(0.0f,0.0f,0.0f,15.0f),new Key(0.2f,0.0f,0.0f,-48.0f),new Key(0.4f,0.0f,0.0f,15.0f),new Key(0.8f,0.0f,0.0f,15.0f)}),
      new Track("body_root/left_wing_shoulder/left_wing_elbow",new Key[]{new Key(0.0f,0.0f,0.0f,-12.0f),new Key(0.2f,0.0f,0.0f,22.0f),new Key(0.4f,0.0f,0.0f,-12.0f),new Key(0.8f,0.0f,0.0f,-12.0f)}),
      new Track("body_root/right_wing_shoulder/right_wing_elbow",new Key[]{new Key(0.0f,0.0f,0.0f,12.0f),new Key(0.2f,0.0f,0.0f,-22.0f),new Key(0.4f,0.0f,0.0f,12.0f),new Key(0.8f,0.0f,0.0f,12.0f)}),
    }));
    CLIPS.put("wings_fold", new Clip(0.65f, false, new Track[]{
      new Track("body_root/left_wing_shoulder",new Key[]{new Key(0.0f,0.0f,0.0f,0.0f),new Key(0.65f,0.0f,18.0f,-62.0f)}),
      new Track("body_root/right_wing_shoulder",new Key[]{new Key(0.0f,0.0f,0.0f,0.0f),new Key(0.65f,0.0f,-18.0f,62.0f)}),
      new Track("body_root/left_wing_shoulder/left_wing_elbow",new Key[]{new Key(0.0f,0.0f,0.0f,0.0f),new Key(0.65f,0.0f,0.0f,-28.0f)}),
      new Track("body_root/right_wing_shoulder/right_wing_elbow",new Key[]{new Key(0.0f,0.0f,0.0f,0.0f),new Key(0.65f,0.0f,0.0f,28.0f)}),
    }));
    CLIPS.put("wings_unfold", new Clip(0.65f, false, new Track[]{
      new Track("body_root/left_wing_shoulder",new Key[]{new Key(0.0f,0.0f,18.0f,-62.0f),new Key(0.65f,0.0f,0.0f,0.0f)}),
      new Track("body_root/right_wing_shoulder",new Key[]{new Key(0.0f,0.0f,-18.0f,62.0f),new Key(0.65f,0.0f,0.0f,0.0f)}),
      new Track("body_root/left_wing_shoulder/left_wing_elbow",new Key[]{new Key(0.0f,0.0f,0.0f,-28.0f),new Key(0.65f,0.0f,0.0f,0.0f)}),
      new Track("body_root/right_wing_shoulder/right_wing_elbow",new Key[]{new Key(0.0f,0.0f,0.0f,28.0f),new Key(0.65f,0.0f,0.0f,0.0f)}),
    }));
    CLIPS.put("hover", new Clip(1.4f, true, new Track[]{
      new Track("body_root/left_wing_shoulder",new Key[]{new Key(0.0f,0.0f,0.0f,12.0f),new Key(0.7f,0.0f,0.0f,36.0f),new Key(1.4f,0.0f,0.0f,12.0f)}),
      new Track("body_root/right_wing_shoulder",new Key[]{new Key(0.0f,0.0f,0.0f,-12.0f),new Key(0.7f,0.0f,0.0f,-36.0f),new Key(1.4f,0.0f,0.0f,-12.0f)}),
      new Track("body_root/left_wing_shoulder/left_wing_elbow",new Key[]{new Key(0.0f,0.0f,0.0f,0.0f),new Key(0.7f,0.0f,0.0f,15.0f),new Key(1.4f,0.0f,0.0f,0.0f)}),
      new Track("body_root/right_wing_shoulder/right_wing_elbow",new Key[]{new Key(0.0f,0.0f,0.0f,0.0f),new Key(0.7f,0.0f,0.0f,-15.0f),new Key(1.4f,0.0f,0.0f,0.0f)}),
    }));
    CLIPS.put("projector_focus", new Clip(1.8f, true, new Track[]{
      new Track("body_root/neck/head",new Key[]{new Key(0.0f,0.0f,0.0f,0.0f),new Key(0.9f,-5.0f,0.0f,0.0f),new Key(1.8f,0.0f,0.0f,0.0f)}),
    }));
    CLIPS.put("flight_glide", new Clip(2.0f, true, new Track[]{
      new Track("body_root/left_wing_shoulder",new Key[]{new Key(0.0f,0.0f,0.0f,-12.0f),new Key(2.0f,0.0f,0.0f,-12.0f)}),
      new Track("body_root/right_wing_shoulder",new Key[]{new Key(0.0f,0.0f,0.0f,12.0f),new Key(2.0f,0.0f,0.0f,12.0f)}),
      new Track("body_root/neck/head",new Key[]{new Key(0.0f,-7.0f,0.0f,0.0f),new Key(2.0f,-7.0f,0.0f,0.0f)}),
    }));
    CLIPS.put("takeoff", new Clip(1.1f, false, new Track[]{
      new Track("body_root/left_wing_shoulder",new Key[]{new Key(0.0f,0.0f,0.0f,65.0f),new Key(0.5f,0.0f,0.0f,-35.0f),new Key(1.1f,0.0f,0.0f,12.0f)}),
      new Track("body_root/right_wing_shoulder",new Key[]{new Key(0.0f,0.0f,0.0f,-65.0f),new Key(0.5f,0.0f,0.0f,35.0f),new Key(1.1f,0.0f,0.0f,-12.0f)}),
    }));
    CLIPS.put("landing", new Clip(1.3f, false, new Track[]{
      new Track("body_root/left_wing_shoulder",new Key[]{new Key(0.0f,0.0f,0.0f,-20.0f),new Key(0.7f,0.0f,0.0f,55.0f),new Key(1.3f,0.0f,0.0f,15.0f)}),
      new Track("body_root/right_wing_shoulder",new Key[]{new Key(0.0f,0.0f,0.0f,20.0f),new Key(0.7f,0.0f,0.0f,-55.0f),new Key(1.3f,0.0f,0.0f,-15.0f)}),
    }));
    CLIPS.put("shoulder_perch", new Clip(2.0f, true, new Track[]{
      new Track("body_root/left_wing_shoulder",new Key[]{new Key(0.0f,0.0f,0.0f,70.0f),new Key(2.0f,0.0f,0.0f,70.0f)}),
      new Track("body_root/right_wing_shoulder",new Key[]{new Key(0.0f,0.0f,0.0f,-70.0f),new Key(2.0f,0.0f,0.0f,-70.0f)}),
      new Track("body_root/neck/head",new Key[]{new Key(0.0f,0.0f,-8.0f,0.0f),new Key(1.0f,0.0f,8.0f,0.0f),new Key(2.0f,0.0f,-8.0f,0.0f)}),
    }));
    CLIPS.put("talon_grip", new Clip(0.7f, false, new Track[]{
      new Track("body_root/left_leg_hip",new Key[]{new Key(0.0f,0.0f,0.0f,0.0f),new Key(0.7f,18.0f,0.0f,0.0f)}),
      new Track("body_root/right_leg_hip",new Key[]{new Key(0.0f,0.0f,0.0f,0.0f),new Key(0.7f,18.0f,0.0f,0.0f)}),
    }));
    CLIPS.put("flight_bank_left", new Clip(1.2f, false, new Track[]{
      new Track("body_root",new Key[]{new Key(0.0f,0.0f,0.0f,0.0f),new Key(0.6f,0.0f,0.0f,-14.0f),new Key(1.2f,0.0f,0.0f,0.0f)}),
      new Track("body_root/left_wing_shoulder",new Key[]{new Key(0.0f,0.0f,0.0f,0.0f),new Key(0.6f,0.0f,0.0f,20.0f),new Key(1.2f,0.0f,0.0f,0.0f)}),
    }));
    CLIPS.put("flight_bank_right", new Clip(1.2f, false, new Track[]{
      new Track("body_root",new Key[]{new Key(0.0f,0.0f,0.0f,0.0f),new Key(0.6f,0.0f,0.0f,14.0f),new Key(1.2f,0.0f,0.0f,0.0f)}),
      new Track("body_root/right_wing_shoulder",new Key[]{new Key(0.0f,0.0f,0.0f,0.0f),new Key(0.6f,0.0f,0.0f,-20.0f),new Key(1.2f,0.0f,0.0f,0.0f)}),
    }));
    CLIPS.put("projector_shutter_open", new Clip(0.6f, false, new Track[]{
      new Track("body_root/neck/head/projector_shutter",new Key[]{new Key(0.0f,0.0f,0.0f,0.0f),new Key(0.3f,0.0f,0.0f,15.0f),new Key(0.6f,0.0f,0.0f,24.0f)}),
    }));
    CLIPS.put("tail_steer", new Clip(1.2f, true, new Track[]{
      new Track("body_root/tail_root/tail_fan",new Key[]{new Key(0.0f,0.0f,-12.0f,0.0f),new Key(0.6f,0.0f,12.0f,0.0f),new Key(1.2f,0.0f,-12.0f,0.0f)}),
    }));
    CLIPS.put("left_wing_tip_flex", new Clip(0.8f, true, new Track[]{
      new Track("body_root/left_wing_shoulder/left_wing_elbow/left_wing_tip",new Key[]{new Key(0.0f,0.0f,0.0f,0.0f),new Key(0.4f,0.0f,-12.0f,0.0f),new Key(0.8f,0.0f,0.0f,0.0f)}),
    }));
    CLIPS.put("right_wing_tip_flex", new Clip(0.8f, true, new Track[]{
      new Track("body_root/right_wing_shoulder/right_wing_elbow/right_wing_tip",new Key[]{new Key(0.0f,0.0f,0.0f,0.0f),new Key(0.4f,0.0f,12.0f,0.0f),new Key(0.8f,0.0f,0.0f,0.0f)}),
    }));
    CLIPS.put("flight_to_perch", new Clip(0.9f, false, new Track[]{
      new Track("body_root/left_wing_shoulder",new Key[]{new Key(0.0f,0.0f,0.0f,0.0f),new Key(0.9f,0.0f,0.0f,-70.0f)}),
      new Track("body_root/right_wing_shoulder",new Key[]{new Key(0.0f,0.0f,0.0f,0.0f),new Key(0.9f,0.0f,0.0f,70.0f)}),
      new Track("body_root/left_wing_shoulder/left_wing_elbow",new Key[]{new Key(0.0f,0.0f,0.0f,0.0f),new Key(0.9f,0.0f,0.0f,-48.0f)}),
      new Track("body_root/right_wing_shoulder/right_wing_elbow",new Key[]{new Key(0.0f,0.0f,0.0f,0.0f),new Key(0.9f,0.0f,0.0f,48.0f)}),
      new Track("body_root/neck/head",new Key[]{new Key(0.0f,0.0f,0.0f,0.0f),new Key(0.9f,10.0f,0.0f,0.0f)}),
      new Track("body_root/left_leg_hip",new Key[]{new Key(0.0f,0.0f,0.0f,0.0f),new Key(0.9f,-18.0f,0.0f,0.0f)}),
      new Track("body_root/right_leg_hip",new Key[]{new Key(0.0f,0.0f,0.0f,0.0f),new Key(0.9f,-18.0f,0.0f,0.0f)}),
    }));
    CLIPS.put("perch_to_takeoff", new Clip(0.7f, false, new Track[]{
      new Track("body_root/left_wing_shoulder",new Key[]{new Key(0.0f,0.0f,0.0f,-70.0f),new Key(0.35f,0.0f,0.0f,-20.0f),new Key(0.7f,0.0f,0.0f,25.0f)}),
      new Track("body_root/right_wing_shoulder",new Key[]{new Key(0.0f,0.0f,0.0f,70.0f),new Key(0.35f,0.0f,0.0f,20.0f),new Key(0.7f,0.0f,0.0f,-25.0f)}),
      new Track("body_root/left_wing_shoulder/left_wing_elbow",new Key[]{new Key(0.0f,0.0f,0.0f,-48.0f),new Key(0.7f,0.0f,0.0f,15.0f)}),
      new Track("body_root/right_wing_shoulder/right_wing_elbow",new Key[]{new Key(0.0f,0.0f,0.0f,48.0f),new Key(0.7f,0.0f,0.0f,-15.0f)}),
      new Track("body_root/neck/head",new Key[]{new Key(0.0f,10.0f,0.0f,0.0f),new Key(0.7f,-8.0f,0.0f,0.0f)}),
    }));
    CLIPS.put("shoulder_perch_left", new Clip(1.0f, true, new Track[]{
      new Track("body_root",new Key[]{new Key(0.0f,0.0f,0.0f,0.0f),new Key(1.0f,0.0f,0.0f,-8.0f)}),
      new Track("body_root/neck/head",new Key[]{new Key(0.0f,0.0f,0.0f,0.0f),new Key(1.0f,0.0f,-18.0f,0.0f)}),
    }));
    CLIPS.put("shoulder_perch_right", new Clip(1.0f, true, new Track[]{
      new Track("body_root",new Key[]{new Key(0.0f,0.0f,0.0f,0.0f),new Key(1.0f,0.0f,0.0f,8.0f)}),
      new Track("body_root/neck/head",new Key[]{new Key(0.0f,0.0f,0.0f,0.0f),new Key(1.0f,0.0f,18.0f,0.0f)}),
    }));
    CLIPS.put("head_track_target", new Clip(1.2f, true, new Track[]{
      new Track("body_root/neck/head",new Key[]{new Key(0.0f,0.0f,-20.0f,0.0f),new Key(0.6f,0.0f,20.0f,0.0f),new Key(1.2f,0.0f,-20.0f,0.0f)}),
    }));
    CLIPS.put("tail_stabilize", new Clip(1.0f, true, new Track[]{
      new Track("body_root/tail_root",new Key[]{new Key(0.0f,0.0f,0.0f,-10.0f),new Key(0.5f,0.0f,0.0f,10.0f),new Key(1.0f,0.0f,0.0f,-10.0f)}),
    }));
  }
  public static boolean hasClip(String name) { return CLIPS.containsKey(name); }
  /** 播放原始关键帧，按骨骼层级寻址；动画只覆盖有轨道的骨骼。 */
  public static void apply(String name, ModelPart root, float seconds, float weight) {
    Clip clip=CLIPS.get(name); if(clip==null || clip.length<=0) return;
    float safeSeconds=Math.max(0f,seconds);
    float time=clip.loop ? safeSeconds % clip.length : Math.min(safeSeconds,clip.length);
    float blend=Mth.clamp(weight,0f,1f);
    for(Track track:clip.tracks) {
      ModelPart part=root; boolean found=true;
      for(String segment:track.path.split("/")) {
        if(!part.hasChild(segment)) {found=false;break;}
        part=part.getChild(segment);
      }
      if(!found || track.keys.length==0) continue;
      Key first=track.keys[0], last=track.keys[track.keys.length-1];
      for(int i=1;i<track.keys.length;i++) {
        if(time<=track.keys[i].time) {first=track.keys[i-1];last=track.keys[i];break;}
        first=last=track.keys[i];
      }
      float alpha=last.time>first.time ? Mth.clamp((time-first.time)/(last.time-first.time),0f,1f) : 0f;
      float rad=Mth.DEG_TO_RAD;
      part.xRot=Mth.lerp(blend,part.xRot,Mth.lerp(alpha,first.x,last.x)*rad);
      part.yRot=Mth.lerp(blend,part.yRot,Mth.lerp(alpha,first.y,last.y)*rad);
      part.zRot=Mth.lerp(blend,part.zRot,Mth.lerp(alpha,first.z,last.z)*rad);
    }
  }
}
