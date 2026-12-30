package dev.arglasses.warehouse;

import com.mojang.logging.LogUtils;
import dev.arglasses.ARGlasses;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.WeakHashMap;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

/**
 * 在首笔仓储库存写入前持久化恢复标记。异常重启后禁用仓储写入，留出核对存档的机会。
 * 玩家存档、区块和限额分别刷盘，不能根据服务器进程是否仍存活自动补发物品。
 */
@EventBusSubscriber(modid = ARGlasses.ID)
public final class WarehouseRecovery {
    private static final WeakHashMap<MinecraftServer, State> SERVERS = new WeakHashMap<>();

    private WarehouseRecovery() {}

    static State of(MinecraftServer server) {
        return SERVERS.computeIfAbsent(server, key -> new State(key.getWorldPath(LevelResource.ROOT)
                .resolve("xg-storage-recovery.pending")));
    }

    @SubscribeEvent
    public static void start(ServerStartedEvent event) {
        of(event.getServer());
    }

    @SubscribeEvent
    public static void stopping(ServerStoppingEvent event) {
        of(event.getServer()).stopping = true;
    }

    /** 仅在正常停止、世界关闭完成且存档锁仍在手中时清理本次标记。 */
    public static void shutdown(MinecraftServer server) {
        var state = SERVERS.remove(server);
        if (state != null && state.stopping && !state.blocked) state.clear();
    }

    /** 世界关档时记录被 Minecraft 捕获的 I/O 失败。 */
    public static void saveFailure(MinecraftServer server) {
        var state = SERVERS.get(server);
        if (state != null && state.armed) state.failed();
    }

    static final class State {
        private final Path file;
        final CraftReservations reservations = new CraftReservations();
        private boolean armed;
        private boolean blocked;
        private boolean stopping;
        private final Path isolation;
        private WarehouseFootprint scope = new WarehouseFootprint();

        private final WarehouseSegments segments;
        State(Path file) { this(file,WarehouseSegments.LIMIT); }
        State(Path file,long limit) {
            this.file = file;
            segments=new WarehouseSegments(file,limit);
            isolation=file.toAbsolutePath().resolveSibling(file.getFileName()+".isolation");
            recover();

            if (blocked) LogUtils.getLogger().warn("XG Storage writes locked by recovery marker: {}", file);
        }

        private void recover() {
            try {
                scope=WarehouseReconciliation.load(isolation);
                var paths=segments.unfinished();
                if (paths.isEmpty()) return;
                var uncertain=WarehouseReconciliation.read(paths);
                if (uncertain.empty()) {
                    segments.archive("reconciled");
                } else {
                    scope.addAll(uncertain);
                    WarehouseReconciliation.persist(isolation,scope);
                    segments.archive("isolated");
                    LogUtils.getLogger().warn("XG Storage quarantined {} player or inventory keys at {}",
                            scope.keys().size(),isolation);
                }
            } catch (IOException | RuntimeException error) {
                blocked=true;
                LogUtils.getLogger().warn("Cannot scope warehouse recovery; protecting entire journal",error);
            }
        }

        boolean blocked() { return blocked; }
        boolean needsReview() { return blocked || !scope.empty(); }
        boolean playerBlocked(UUID actor) { return blocked || scope.player(actor); }
        boolean stockBlocked(String location) { return blocked || !scope.empty() && scope.intersects(location); }

        boolean arm(String operation) {
            if (blocked || stopping) return false;
            if (armed) return true;
            try {
                segments.open();
                armed = true;
                return true;
            } catch (IOException failure) {
                blocked = true;
                LogUtils.getLogger().error("XG Storage cannot write recovery marker {}", file, failure);
                return false;
            }
        }

        /** 保留意图、原槽、目标槽和进程内结果。只有整个世界正常保存关闭后才能确认落盘。 */
        InventoryTransaction.Journal journal(HolderLookup.Provider registries, String operation) {
            return new InventoryTransaction.Journal() {
                private final UUID id = UUID.randomUUID();
                private long checksum;

                @Override public boolean prepare(List<InventoryTransaction.Snapshot> edits) {
                    if (edits.stream().anyMatch(edit -> stockBlocked(edit.location())) || !arm(operation)) return false;
                    try {
                        var record = new StringBuilder("PREPARED ").append(id).append(' ').append(encode(operation)).append('\n');
                        for (var edit : edits) {
                            record.append("SLOT ").append(id).append(' ').append(encode(edit.location())).append(' ')
                                    .append(edit.slot()).append(' ')
                                    .append(encode(edit.before().saveOptional(registries).toString())).append(' ')
                                    .append(encode(edit.after().saveOptional(registries).toString())).append('\n');
                        }
                        var crc=new java.util.zip.CRC32C();
                        crc.update(record.toString().getBytes(StandardCharsets.UTF_8));
                        checksum=crc.getValue();
                        segments.prepare(record.append("READY ").append(id).append(' ').append(checksum).append('\n').toString());
                        return true;
                    } catch (IOException | RuntimeException failure) {
                        failed();
                        LogUtils.getLogger().error("Unable to persist warehouse intent {}",id,failure);
                        return false;
                    }
                }

                @Override public boolean outcome(boolean applied, boolean rolledBack) {
                    if (blocked && applied) return false;
                    String phase=applied ? "APPLIED" : rolledBack ? "ROLLED_BACK" : "UNCERTAIN";
                    try {
                        segments.append((phase+" "+id+" "+checksum+"\n").getBytes(StandardCharsets.UTF_8));
                        return true;
                    } catch (IOException | RuntimeException error) {
                        failed();
                        LogUtils.getLogger().error("Warehouse result write failed {}",id,error);
                        return false;
                    }
                }
            };
        }

        private static String encode(String record) {
            return Base64.getEncoder().encodeToString(record.getBytes(StandardCharsets.UTF_8));
        }

        void failed() {
            blocked = true;
            LogUtils.getLogger().error("XG Storage stopped inventory writes after an incomplete rollback or save failure: {}", file);
        }

        boolean acknowledge() {
            if (!needsReview() || stopping) return false;
            try {
                // 不能归档本次运行中尚未落盘的正常交易。
                if (blocked) segments.archive("reviewed");
                if (!java.nio.file.Files.notExists(isolation)) java.nio.file.Files.move(isolation,
                        isolation.resolveSibling(isolation.getFileName()+".reviewed-"+UUID.randomUUID()));
                scope=new WarehouseFootprint();
                if (blocked) armed=false;
                blocked = false;
                return true;
            } catch (IOException error) {
                LogUtils.getLogger().error("Cannot archive reviewed warehouse journal {}",file,error);
                return false;
            }
        }

        boolean clear() {
            try {
                if (!armed || blocked) return false;
                segments.archive("closed");
                armed = false;
                return true;
            } catch (IOException failure) {
                LogUtils.getLogger().error("XG Storage cannot clear recovery marker {}", file, failure);
                return false;
            }
        }
    }
}
