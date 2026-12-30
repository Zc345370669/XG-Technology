package dev.arglasses.arsenal.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.util.valueproviders.ConstantFloat;
import net.minecraft.world.phys.Vec3;

/** 在投影坐标播放宿主枪声。直接使用当前资源管理器中的 TaCZ 声音，省去临时声音实体。 */
final class ProjectionSound extends AbstractSoundInstance {
    private static final FileToIdConverter HOST_SOUNDS=new FileToIdConverter("tacz_sounds",".ogg");
    private final boolean nativeFile;

    static void play(Minecraft mc,ResourceLocation id,Vec3 point,float volume,float pitch) {
        if (id==null || volume<=0 || mc.player==null || mc.player.distanceToSqr(point)>64*64) return;
        var sound=new ProjectionSound(id,point,volume,pitch,mc.getResourceManager().getResource(HOST_SOUNDS.idToFile(id)).isPresent());
        if (sound.nativeFile || mc.getSoundManager().getSoundEvent(id)!=null) mc.getSoundManager().play(sound);
    }

    private ProjectionSound(ResourceLocation id,Vec3 point,float volume,float pitch,boolean nativeFile) {
        super(id,SoundSource.PLAYERS,RandomSource.create());
        x=point.x;y=point.y;z=point.z;
        this.volume=volume;
        this.pitch=pitch;
        this.nativeFile=nativeFile;
    }

    @Override public WeighedSoundEvents resolve(SoundManager manager) {
        if (!nativeFile) return super.resolve(manager);
        sound=new Sound(getLocation(),ConstantFloat.of(1),ConstantFloat.of(1),1,Sound.Type.FILE,false,false,48) {
            @Override public ResourceLocation getPath() { return HOST_SOUNDS.idToFile(getLocation()); }
        };
        var sounds=new WeighedSoundEvents(getLocation(),null);
        sounds.addSound(sound);
        return sounds;
    }
}
