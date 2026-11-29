package dev.arglasses.network;

import dev.arglasses.ARGlasses;
import dev.arglasses.equipment.EquipmentTransactions;
import dev.arglasses.combat.CombatSignal;
import dev.arglasses.storage.BackpackWatch;
import java.util.function.Consumer;
import net.minecraft.world.item.ItemStack;
import dev.arglasses.upgrade.Upgrades;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public final class Requests {
    private Requests() {}

    public record Action(int operation, int index, int argument) implements CustomPacketPayload {
        public static final Type<Action> TYPE = new Type<>(ARGlasses.id("action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Action> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Action::operation, ByteBufCodecs.VAR_INT, Action::index,
                ByteBufCodecs.VAR_INT, Action::argument, Action::new);

        public static Action upgrade(int module, int current) { return new Action(2, module, current); }

        public static Action downgrade(int module, int current) { return new Action(4, module, current); }
        public static Action observe(int token, boolean active) { return new Action(6, token, active ? 1 : 0); }
        public static Action backpack() { return new Action(3, 0, 0); }

        @Override
        public Type<Action> type() { return TYPE; }
    }

    public record UpgradeReport(int status, int value, int xp) implements CustomPacketPayload {
        public static final Type<UpgradeReport> TYPE = new Type<>(ARGlasses.id("upgrade_report"));
        public static final StreamCodec<RegistryFriendlyByteBuf, UpgradeReport> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, UpgradeReport::status, ByteBufCodecs.VAR_INT, UpgradeReport::value, ByteBufCodecs.VAR_INT, UpgradeReport::xp, UpgradeReport::new);
        @Override public Type<UpgradeReport> type() { return TYPE; }
    }

    public record EquipmentClick(long id, int operation, boolean creative, int slot,
                                 ItemStack worn, ItemStack held, ItemStack source) implements CustomPacketPayload {
        public static final Type<EquipmentClick> TYPE = new Type<>(ARGlasses.id("equipment_click"));
        public static final StreamCodec<RegistryFriendlyByteBuf, EquipmentClick> CODEC = new StreamCodec<>() {
            @Override public EquipmentClick decode(RegistryFriendlyByteBuf buffer) {
                return new EquipmentClick(buffer.readVarLong(), buffer.readUnsignedByte(), buffer.readBoolean(), buffer.readVarInt(),
                        ItemStack.OPTIONAL_STREAM_CODEC.decode(buffer), ItemStack.OPTIONAL_STREAM_CODEC.decode(buffer),
                        ItemStack.OPTIONAL_STREAM_CODEC.decode(buffer));
            }
            @Override public void encode(RegistryFriendlyByteBuf buffer, EquipmentClick value) {
                buffer.writeVarLong(value.id);
                buffer.writeByte(value.operation);
                buffer.writeBoolean(value.creative);
                buffer.writeVarInt(value.slot);
                ItemStack.OPTIONAL_STREAM_CODEC.encode(buffer, value.worn);
                ItemStack.OPTIONAL_STREAM_CODEC.encode(buffer, value.held);
                ItemStack.OPTIONAL_STREAM_CODEC.encode(buffer, value.source);
            }
        };
        @Override public Type<EquipmentClick> type() { return TYPE; }
    }

    public record EquipmentReply(long id, boolean accepted, boolean creativeCursor,
                                 ItemStack cursor) implements CustomPacketPayload {
        public static final Type<EquipmentReply> TYPE = new Type<>(ARGlasses.id("equipment_reply"));
        public static final StreamCodec<RegistryFriendlyByteBuf, EquipmentReply> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_LONG, EquipmentReply::id, ByteBufCodecs.BOOL, EquipmentReply::accepted,
                ByteBufCodecs.BOOL, EquipmentReply::creativeCursor, ItemStack.OPTIONAL_STREAM_CODEC, EquipmentReply::cursor,
                EquipmentReply::new);
        @Override public Type<EquipmentReply> type() { return TYPE; }
    }

    public record EquipmentAcknowledgement(long id, boolean received) implements CustomPacketPayload {
        public static final Type<EquipmentAcknowledgement> TYPE = new Type<>(ARGlasses.id("equipment_ack"));
        public static final StreamCodec<RegistryFriendlyByteBuf, EquipmentAcknowledgement> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_LONG, EquipmentAcknowledgement::id, ByteBufCodecs.BOOL, EquipmentAcknowledgement::received,
                EquipmentAcknowledgement::new);
        @Override public Type<EquipmentAcknowledgement> type() { return TYPE; }
    }

    private static Consumer<CombatSignal> combat = ignored -> {};
    private static Consumer<BackpackWatch.Snapshot> backpack = ignored -> {};
    private static Consumer<UpgradeReport> upgrades = ignored -> {};
    private static Consumer<EquipmentReply> equipment = ignored -> {};

    /** 由客户端事件挂接界面处理器，共用网络注册不引用客户端类。 */
    public static void bindClient(Consumer<CombatSignal> combatReceiver, Consumer<BackpackWatch.Snapshot> backpackReceiver,
                                  Consumer<UpgradeReport> upgradeReceiver, Consumer<EquipmentReply> equipmentReceiver) {
        combat = combatReceiver;
        backpack = backpackReceiver;
        upgrades = upgradeReceiver;
        equipment = equipmentReceiver;
    }

    public static void register(PayloadRegistrar registrar) {
        registrar.playToClient(EquipmentReply.TYPE, EquipmentReply.CODEC, (reply, context) -> equipment.accept(reply));
        registrar.playToServer(EquipmentClick.TYPE, EquipmentClick.CODEC, (click, context) -> {
            if (context.player() instanceof ServerPlayer player) EquipmentTransactions.click(player, click);
        });
        registrar.playToServer(EquipmentAcknowledgement.TYPE, EquipmentAcknowledgement.CODEC, (ack, context) -> {
            if (context.player() instanceof ServerPlayer player) EquipmentTransactions.acknowledge(player, ack.id(), ack.received());
        });
        registrar.playToClient(dev.arglasses.combat.CombatSignal.TYPE, dev.arglasses.combat.CombatSignal.CODEC,
                (signal, context) -> combat.accept(signal));
        registrar.playToClient(dev.arglasses.storage.BackpackWatch.Snapshot.TYPE,
                dev.arglasses.storage.BackpackWatch.Snapshot.CODEC,
                (snapshot, context) -> backpack.accept(snapshot));
        registrar.playToClient(UpgradeReport.TYPE, UpgradeReport.CODEC,
                (report, context) -> upgrades.accept(report));
        registrar.playToServer(Action.TYPE, Action.CODEC, (action, context) -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            switch (action.operation()) {
                case 2 -> Upgrades.change(player, action.index(), action.argument(), true);
                case 3 -> dev.arglasses.storage.BackpackMenu.open(player);
                case 4 -> Upgrades.change(player, action.index(), action.argument(), false);
                case 6 -> dev.arglasses.storage.BackpackWatch.subscribe(player, action.index(), action.argument() == 1);
                default -> { }
            }
        });
    }
}
