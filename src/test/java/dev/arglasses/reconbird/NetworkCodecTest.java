package dev.arglasses.reconbird;

import dev.arglasses.reconbird.network.BirdRequest;
import dev.arglasses.reconbird.network.ObservationPayload;
import dev.arglasses.reconbird.network.PatrolRoutePayload;
import dev.arglasses.reconbird.network.RemoteControlPayload;
import dev.arglasses.reconbird.network.TargetFollowPayload;
import dev.arglasses.reconbird.network.WheelCommandPayload;
import io.netty.buffer.Unpooled;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.connection.ConnectionType;

/** Round-trip all registered wire formats using the actual Minecraft packet buffer. */
public final class NetworkCodecTest {
    private static final BirdRequest HEADER = new BirdRequest(12345, new UUID(2, 61), 42);

    public static void main(String[] args) {
        roundTrip(RemoteControlPayload.STREAM_CODEC,
                new RemoteControlPayload(HEADER, (byte) 1, (byte) -1, (byte) 1, -122.5F, 35F, true));
        roundTrip(RemoteControlPayload.STREAM_CODEC,
                new RemoteControlPayload(HEADER,(byte)0,(byte)1,(byte)-1,48F,-12F,true,true,true));
        roundTrip(RemoteControlPayload.STREAM_CODEC,
                new RemoteControlPayload(HEADER, (byte) 0, (byte) 0, (byte) 0, 0, 0, false));
        roundTrip(TargetFollowPayload.STREAM_CODEC, new TargetFollowPayload(HEADER, new UUID(12, 34), true));
        roundTrip(WheelCommandPayload.STREAM_CODEC, new WheelCommandPayload(HEADER, WheelCommandPayload.RECALL));
        roundTrip(PatrolRoutePayload.STREAM_CODEC, new PatrolRoutePayload(HEADER, List.of(
                new Vec3(1.5, 80, -3.25), new Vec3(-5, 82, 6))));
        roundTrip(PatrolRoutePayload.STREAM_CODEC, new PatrolRoutePayload(HEADER,
                Collections.nCopies(16, new Vec3(1.5, 80, -3.25))));
        roundTrip(ObservationPayload.STREAM_CODEC, new ObservationPayload(HEADER, true));
        roundTrip(ObservationPayload.STREAM_CODEC, new ObservationPayload(HEADER, false));
        if (BirdRequest.isNewer(42, 42) || BirdRequest.isNewer(41, 42)
                || BirdRequest.isNewer(-1, 0) || !BirdRequest.isNewer(43, 42)) {
            throw new AssertionError("Invalid sequence behavior");
        }
        var device = new UUID(12, 50);
        roundTrip(dev.arglasses.integration.connection.CameraSessions.Request.CODEC,
                new dev.arglasses.integration.connection.CameraSessions.Request(device, true, true));
        for (var status : dev.arglasses.integration.connection.CameraSessions.Status.values()) {
            roundTrip(dev.arglasses.integration.connection.CameraSessions.State.CODEC,
                    new dev.arglasses.integration.connection.CameraSessions.State(status, device, 17));
        }
        rejectRouteCount(0);
        rejectRouteCount(17);
        System.out.println("NetworkCodecTest: PASS (control and camera codecs, identity, sequencing, remote release, route bounds)");
    }

    private static <T> void roundTrip(StreamCodec<RegistryFriendlyByteBuf, T> codec, T expected) {
        RegistryFriendlyByteBuf buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY, ConnectionType.NEOFORGE);
        try {
            codec.encode(buffer, expected);
            T actual = codec.decode(buffer);
            if (!expected.equals(actual) || buffer.isReadable()) {
                throw new AssertionError("Packet round trip failed: " + expected + " -> " + actual);
            }
        } finally {
            buffer.release();
        }
    }

    private static void rejectRouteCount(int count) {
        RegistryFriendlyByteBuf buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY, ConnectionType.NEOFORGE);
        try {
            HEADER.write(buffer);
            buffer.writeVarInt(count);
            try {
                PatrolRoutePayload.STREAM_CODEC.decode(buffer);
                throw new AssertionError("Accepted invalid waypoint count " + count);
            } catch (IllegalArgumentException expected) {
                // Rejected the count before reading or allocating any waypoints.
            }
        } finally {
            buffer.release();
        }
    }
}
