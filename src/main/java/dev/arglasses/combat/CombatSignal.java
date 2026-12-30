package dev.arglasses.combat;

import dev.arglasses.ARGlasses;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.phys.Vec3;

public record CombatSignal(int entityId, int kind, float amount, Vec3 anchor, java.util.UUID target,
        net.minecraft.resources.ResourceLocation world, double total,long sequence) implements CustomPacketPayload {
    public static final int TOTAL=5;
    public CombatSignal(int id,int kind,float amount,Vec3 anchor){
        this(id,kind,amount,anchor,null,null,0,0);
    }
    /** 增量跳字和累计快照均携带实体身份，防止重用数字编号时串账。 */
    static CombatSignal identified(net.minecraft.world.entity.LivingEntity mob,int flags,float delta,double sum,long seq){
        return new CombatSignal(mob.getId(),flags,delta,mob.position().add(0,mob.getBbHeight()+.38,0),
                mob.getUUID(),mob.level().dimension().location(),sum,seq);
    }
    /** 低三位沿用类别。高位表示其他来源与材质，接收方掩码后再走旧 HUD。 */
    public static final int OTHER=8,BLAST=16,PROJECTILE=32,BURN=64,TECH=128;
    public static final int DAMAGE = 0, CRITICAL = 1, HEAL = 2, KILL = 3, INCOMING = 4;
    public static final Type<CombatSignal> TYPE = new Type<>(ARGlasses.id("combat_signal"));
    public static final StreamCodec<RegistryFriendlyByteBuf, CombatSignal> CODEC = StreamCodec.of(
            (buf, value) -> {
                buf.writeVarInt(value.entityId);
                buf.writeByte(value.kind);
                buf.writeFloat(value.amount);
                buf.writeDouble(value.anchor.x);
                buf.writeDouble(value.anchor.y);
                buf.writeDouble(value.anchor.z);
                buf.writeBoolean(value.target!=null);
                if(value.target!=null){
                    buf.writeUUID(value.target);buf.writeResourceLocation(value.world);
                    buf.writeDouble(value.total);buf.writeVarLong(value.sequence);
                }
            },
            buf -> {
                int id=buf.readVarInt(),flags=buf.readUnsignedByte();
                float value=buf.readFloat();
                var at=new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
                return buf.readBoolean()?new CombatSignal(id,flags,value,at,buf.readUUID(),buf.readResourceLocation(),
                        buf.readDouble(),buf.readVarLong()):new CombatSignal(id,flags,value,at);
            });

    @Override public Type<CombatSignal> type() { return TYPE; }
}
