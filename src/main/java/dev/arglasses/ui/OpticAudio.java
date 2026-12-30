package dev.arglasses.ui;

import dev.arglasses.arsenal.ArsenalConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.*;
import java.util.HashMap;

/** 仅客户端反馈。按声源限流，避免路径高频重算时压掉危险提示。 */
public final class OpticAudio {
    private static final HashMap<String,Long> last=new HashMap<>();
    public static void play(String id){
        var mc=Minecraft.getInstance();
        if(mc.level==null||mc.player==null)return;
        long now=net.minecraft.Util.getMillis();
        long cooldown=switch(id){case "impact"->180;case "critical"->255;case "replan","route"->3500; case "danger","boost"->1200;default->145;};
        if(now-last.getOrDefault(id,-5000L)<cooldown)return;
        last.put(id,now);
        var pos=mc.gameRenderer.getMainCamera().getPosition();
        mc.level.playLocalSound(pos.x,pos.y,pos.z,SoundEvent.createVariableRangeEvent(dev.arglasses.ARGlasses.id("optic."+id)),
                SoundSource.PLAYERS,ArsenalConfig.OPTIC_VOLUME.get().floatValue(),1f,false);
    }
}
