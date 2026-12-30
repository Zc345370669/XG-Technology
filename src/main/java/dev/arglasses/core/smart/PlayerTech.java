package dev.arglasses.core.smart;

import com.mojang.serialization.Codec;
import dev.arglasses.ARGlasses;
import dev.arglasses.equipment.Equipment;
import dev.arglasses.storage.Storage;
import dev.arglasses.upgrade.UpgradeModule;
import dev.arglasses.upgrade.Upgrades;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/** 服务端 TP 账本、科技点数分配及旧版玩家附件迁移。 */
public final class PlayerTech {
    public enum Module {
        STORAGE(0), SCAN(4), COMMUNICATIONS(3.2), IDENTIFICATION(3.2), POWER(.025), NAVIGATION(.14), OPTICS(.055);
        final double step;
        Module(double step) { this.step = step; }
        public String id() { return name().toLowerCase(Locale.ROOT); }
    }

    public enum Action { QUERY, UPGRADE, DOWNGRADE, RESET, MAX_CREATIVE }

    public static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, ARGlasses.ID);
    // 保留旧附件注册 ID 与数据格式。新账本存在即代表迁移已提交。
    private static final Supplier<AttachmentType<Map<String, Integer>>> LEGACY = ATTACHMENTS.register("player_tech",
            () -> AttachmentType.<Map<String,Integer>>builder(Map::of)
                    .serialize(Codec.unboundedMap(Codec.STRING, Codec.INT)).copyOnDeath().build());
    private static final Supplier<AttachmentType<TechLedger>> LEDGER = ATTACHMENTS.register("technology_points",
            () -> AttachmentType.builder(() -> TechLedger.EMPTY).serialize(TechLedger.CODEC).copyOnDeath().build());
    private static final WeakHashMap<ServerPlayer, Boolean> LAST_MODE = new WeakHashMap<>();
    private static State clientState;
    private static Player clientPlayer;
    private static Consumer<State> receiver = ignored -> {};

    private PlayerTech() {}

    /** 历史默认值用于读取旧服配置。TP 使用固定 1 点定价。 */
    public static int defaultCost(int current) { return TechRules.cost(current); }
    public static int defaultExtra(int level) { return TechRules.extra(level); }

    public static State display(Player player) {
        return player != null && player == clientPlayer ? clientState : null;
    }

    public static int level(Player player, Module module) {
        if (player == null) return 0;
        if (!(player instanceof ServerPlayer server)) {
            State state = display(player);
            return state == null ? 0 : state.levels()[module.ordinal()];
        }
        TechLedger ledger = server.getData(LEDGER);
        return levels(server, ledger).getOrDefault(module.id(), 0);
    }

    private static Map<String, Integer> levels(ServerPlayer player, TechLedger ledger) {
        return player.isCreative() ? ledger.creative() : ledger.survival();
    }

    public static int extra(Player player) {
        State display = display(player);
        int base = player instanceof ServerPlayer server ? server.getData(LEDGER).legacySlots()
                : display == null ? 0 : display.legacySlots();
        return capacity(base, level(player, Module.STORAGE));
    }

    private static int capacity(int base, int level) {
        return Math.min(Storage.backingSlots(), base + Math.clamp(level, 0, TechConfig.maximum(Module.STORAGE)));
    }

    public static double bonus(Player player, Module module) {
        return player == null || !Equipment.canEquip(Equipment.worn(player)) ? 0 : TechConfig.bonus(module, level(player, module));
    }

    public static double communications(Player player) {
        return CommunicationRange.recon(bonus(player, Module.COMMUNICATIONS));
    }

    public static double communicationsSquared(Player player) {
        double d = communications(player);
        return d * d;
    }

    public static void register(PayloadRegistrar registrar) {
        registrar.playToServer(Request.TYPE, Request.CODEC, (packet, context) -> {
            if (context.player() instanceof ServerPlayer player) {
                if (packet.action() != Action.QUERY && player.isCreative() != packet.creative()) sync(player, 2);
                else apply(player, packet.action(), packet.module(), packet.revision());
            }
        });
        registrar.playToClient(State.TYPE, State.CODEC, (state, context) -> {
            if(clientPlayer==context.player()&&clientState!=null&&state.revision()<clientState.revision())return;
            clientState = state;
            clientPlayer = context.player();
            receiver.accept(state);
        });
    }

    public static void clearClient() { clientPlayer=null;clientState=null; }
    public static void changedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if(event.getEntity() instanceof ServerPlayer player)sync(player,0);
    }

    public static void bindClient(Consumer<State> listener) { receiver = listener; }

    public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) { observe(player); sync(player, 0); }
    }
    public static void respawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) { observe(player); sync(player, 0); }
    }
    public static void mode(PlayerEvent.PlayerChangeGameModeEvent event) {
        // 变更事件发生在模式切换前。记录旧模式下实际存在的 XP，避免创造经验越界记账。
        if (event.getEntity() instanceof ServerPlayer player) observe(player);
    }
    public static void tick(PlayerTickEvent.Post event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            boolean changed = observe(player);
            Boolean previous = LAST_MODE.put(player, player.isCreative());
            if (changed || previous == null || previous != player.isCreative()) sync(player, 0);
        }
    }

    /** 旧等级折算为已分配点数。一份实际旧等级只归入一个账本。 */
    public static void migrate(ServerPlayer player) {
        if (player.hasData(LEDGER)) return;
        var old = new HashMap<>(player.getData(LEGACY));
        if (!old.containsKey("migrated") && Equipment.canEquip(Equipment.worn(player))) {
            var legacy = Upgrades.levels(Equipment.worn(player));
            int scan = Math.max(legacy.level(UpgradeModule.TARGET_SCANNER), legacy.level(UpgradeModule.SCAN_DISTANCE) - 1);
            int storage = legacy.level(UpgradeModule.STORAGE_EXPANSION);
            old.merge(Module.SCAN.id(), scan, Math::max);
            old.merge(Module.STORAGE.id(), storage == 0 ? 0 : storage <= 18 ? 1 : 2, Math::max);
        }
        var levels = new HashMap<String, Integer>();
        for (var module : Module.values()) {
            int level = Math.clamp(old.getOrDefault(module.id(), 0), 0, 5);
            if (level > 0) levels.put(module.id(), level);
        }
        int storage = levels.getOrDefault(Module.STORAGE.id(), 0);
        int legacySlots = storage == 0 ? 0
                : Math.max(0, TechConfig.extra(Math.min(storage, TechConfig.maximum(Module.STORAGE))) - storage);
        int assigned = TechLedger.allocated(levels);
        // 最高经验未知。旧档当前等级和已知投入可能覆盖同一段历史，不叠发两份奖励。
        int xp = Math.max(0, player.experienceLevel);
        int total = player.isCreative() || player.isSpectator() ? assigned : Math.max(xp, assigned);
        player.setData(LEDGER, new TechLedger(xp, total, legacySlots, 1, levels, Map.of()));
    }

    private static boolean observe(ServerPlayer player) {
        migrate(player);
        var previous = player.getData(LEDGER);
        var next = previous.observe(player.experienceLevel, !player.isCreative() && !player.isSpectator());
        if (next == previous) return false;
        player.setData(LEDGER, next);
        return true;
    }

    /** 将一项变更原子提交至服务端账本。版本相同的重放只可生效一次。 */
    public static int apply(ServerPlayer player, Action action, int index, long expected) {
        observe(player);
        var ledger = player.getData(LEDGER);
        int status = change(player, action, index, expected, ledger);
        sync(player, status);
        return status;
    }

    private static int change(ServerPlayer player, Action action, int index, long expected, TechLedger ledger) {
        if (action == Action.QUERY) return 0;
        if (!player.isAlive() || player.isSpectator() || player.containerMenu != player.inventoryMenu
                || !Equipment.canEquip(Equipment.worn(player))) return 1;
        if (expected != ledger.revision()) return 2;
        boolean creative = player.isCreative();
        var current = levels(player, ledger);
        Map<String, Integer> next;
        if (action == Action.RESET) next = Map.of();
        else if (action == Action.MAX_CREATIVE) {
            if (!creative) return 1;
            next = new HashMap<>();
            for (var module : Module.values()) next.put(module.id(), TechConfig.maximum(module));
        } else {
            if (index < 0 || index >= Module.values().length) return 1;
            var module = Module.values()[index];
            int at = current.getOrDefault(module.id(), 0);
            boolean raise = action == Action.UPGRADE;
            if (raise && at >= TechConfig.maximum(module) || !raise && at == 0) return 3;
            if (raise && module==Module.STORAGE && capacity(ledger.legacySlots(),at)==capacity(ledger.legacySlots(),at+1))
                return 3;
            if (raise && !creative && ledger.available() == 0) return 4;
            next = TechLedger.set(current, module, at + (raise ? 1 : -1));
        }
        int before = capacity(ledger.legacySlots(), current.getOrDefault(Module.STORAGE.id(), 0));
        int after = capacity(ledger.legacySlots(), next.getOrDefault(Module.STORAGE.id(), 0));
        if (!Storage.canReduce(player, before, after)) return 6;
        player.setData(LEDGER, ledger.withLevels(creative, next));
        return 5;
    }

    public static long revision(ServerPlayer player) { return player.getData(LEDGER).revision(); }

    public static void sync(ServerPlayer player, int status) {
        PacketDistributor.sendToPlayer(player, snapshot(player,status));
    }

    /** 读出服务端当前分配及余额，不采样也不修改经验。 */
    public static State snapshot(ServerPlayer player, int status) {
        var ledger = player.getData(LEDGER);
        int[] levels = new int[Module.values().length];
        for (var module : Module.values()) levels[module.ordinal()] = level(player, module);
        return new State(status, levels, ledger.revision(), ledger.total(),
                ledger.available(), TechLedger.allocated(ledger.survival()), ledger.legacySlots(), player.isCreative());
    }

    public record Request(Action action, int module, long revision, boolean creative) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(ARGlasses.id("tech_request"));
        static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC = StreamCodec.of(
                (buf,p) -> { buf.writeEnum(p.action); buf.writeVarInt(p.module); buf.writeVarLong(p.revision); buf.writeBoolean(p.creative); },
                buf -> new Request(buf.readEnum(Action.class), buf.readVarInt(), buf.readVarLong(), buf.readBoolean()));
        @Override public Type<Request> type() { return TYPE; }
    }

    public record State(int status, int[] levels, long revision, int total, int available, int allocated,
                        int legacySlots, boolean creative) implements CustomPacketPayload {
        public static final Type<State> TYPE = new Type<>(ARGlasses.id("tech_state"));
        static final StreamCodec<RegistryFriendlyByteBuf, State> CODEC = StreamCodec.of((buf,p) -> {
            buf.writeVarInt(p.status);
            for (int level : p.levels) buf.writeByte(level);
            buf.writeVarLong(p.revision);
            buf.writeVarInt(p.total);
            buf.writeVarInt(p.available);
            buf.writeVarInt(p.allocated);
            buf.writeVarInt(p.legacySlots);
            buf.writeBoolean(p.creative);
        }, buf -> {
            int status = buf.readVarInt();
            var levels = new int[Module.values().length];
            for (int i = 0; i < levels.length; i++) levels[i] = Math.clamp(buf.readUnsignedByte(), 0, 5);
            return new State(status, levels, buf.readVarLong(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
                    buf.readVarInt(), buf.readBoolean());
        });
        @Override public Type<State> type() { return TYPE; }
    }
}
