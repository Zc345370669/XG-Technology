package dev.arglasses.combat;

import dev.arglasses.ARGlasses;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.phys.Vec3;

public record CombatSignal(int entityId, int kind, float amount, Vec3 anchor) implements CustomPacketPayload {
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
            },
            buf -> new CombatSignal(buf.readVarInt(), buf.readUnsignedByte(), buf.readFloat(),
                    new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble())));

    @Override public Type<CombatSignal> type() { return TYPE; }
}
