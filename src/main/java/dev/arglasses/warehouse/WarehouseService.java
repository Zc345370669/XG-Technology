package dev.arglasses.warehouse;

import dev.arglasses.core.smart.PlayerTech;
import dev.arglasses.equipment.Equipment;
import dev.arglasses.warehouse.WarehouseNetwork.Action;
import dev.arglasses.warehouse.WarehouseNetwork.Candidate;
import dev.arglasses.warehouse.WarehouseNetwork.ContainerInfo;
import dev.arglasses.warehouse.WarehouseNetwork.Link;
import dev.arglasses.warehouse.WarehouseNetwork.NetworkInfo;
import dev.arglasses.warehouse.WarehouseNetwork.Snapshot;
import dev.arglasses.warehouse.WarehouseNetwork.Source;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.ItemStackHandler;
import dev.arglasses.warehouse.InventoryTransaction.Slot;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 服务端仓储事务。所有物品数量均从真实容器重新读取；客户端快照只用于显示。
 *
 * <p>事务顺序：先验证权限与距离，再模拟容量，最后在服务端主线程执行。
 * 任一步失败时把已经从玩家或容器取出的物品放回原处，不产生虚拟物品。</p>
 */
public final class WarehouseService {
    private static final int PLAYER_SLOTS = 36;
    private static int revision;

    private WarehouseService() {}

    public static int range(ServerPlayer player) {
        return rangeForLevel(PlayerTech.level(player, PlayerTech.Module.COMMUNICATIONS));
    }

    /** 纯函数便于回归测试；服务端配置只限制基准与上限。 */
    public static int rangeForLevel(int level) {
        return rangeForLevel(level, WarehouseConfig.BASE_RANGE.get(), WarehouseConfig.MAX_RANGE.get());
    }

    public static int rangeForLevel(int level, int base, int maximum) {
        return dev.arglasses.core.smart.CommunicationRange.storage(level, base, maximum);
    }

    public static void handle(ServerPlayer player, WarehouseNetwork.Request request) {
        if (!operational(player)) return;
        var store = WarehouseStore.of(player);
        if (WarehouseRecovery.of(player.server).playerBlocked(player.getUUID())
                && java.util.EnumSet.of(Action.BATCH, Action.BIND, Action.UNBIND, Action.DELETE,
                Action.DEPOSIT, Action.DEPOSIT_ALL, Action.WITHDRAW, Action.TRANSFER).contains(request.action())) {
            sync(player, request.network(), List.of(), msg("message.recovery_locked"));
            return;
        }
        if (request.action() == Action.OPEN) {
            store.defaultNetwork(player);
            sync(player, request.network(), List.of(), Component.empty());
            return;
        }
        if (request.action() == Action.AUTOMATION || request.action() == Action.SET_REFILL || request.action() == Action.REMOVE_REFILL) {
            boolean accepted=automation(player, store, request);
            sync(player,request.network(),List.of(),msg(accepted ? "pages.saved" : "message.invalid"));
            return;
        }
        if (request.action() == Action.SHARE) {
            var network=store.network(uuid(request.network()));
            var parts=request.text().strip().split("\\s+");
            if (parts.length == 2 && store.canManage(network, player.getUUID())) {
                if ("limit".equalsIgnoreCase(parts[0])) {
                    int limit;
                    try { limit = Integer.parseInt(parts[1]); }
                    catch (NumberFormatException invalid) { limit = -1; }
                    boolean saved = store.setDailyLimit(network, player.getUUID(), limit);
                    sync(player, request.network(), List.of(), saved ? msg("pages.saved") : msg("message.share_denied"));
                    return;
                }
                UUID target = uuid(parts[0]);
                ServerPlayer online = target == null ? player.server.getPlayerList().getPlayerByName(parts[0])
                        : player.server.getPlayerList().getPlayer(target);
                if (online != null) target = online.getUUID();
                // 已有成员可通过已验证 UUID 离线管理，陌生 UUID 不会凭空授予权限。
                if (target != null && (online != null || network.access(target) != null)) {
                    try {
                        WarehouseStore.Access access = "remove".equalsIgnoreCase(parts[1]) ? null :
                                WarehouseStore.Access.valueOf(parts[1].toUpperCase(java.util.Locale.ROOT));
                        if (store.share(player, network.id(), target, access)) {
                            String label = online == null ? target.toString() : online.getGameProfile().getName();
                            store.audit(player, "storage.arglasses.action.access", label, 1,
                                    network.name(), access == null ? "storage.arglasses.action.remove" : access.name());
                            sync(player, request.network(), List.of(), msg("message.share_changed", label));
                            return;
                        }
                    } catch (IllegalArgumentException invalid) {
                        sync(player, request.network(), List.of(), msg("message.access_modes"));
                        return;
                    }
                }
            }
            sync(player,request.network(),List.of(),msg("message.share_denied"));
            return;
        }
        if (request.action() == Action.CREATE) {
            var network = store.create(player, request.text(), "storage.arglasses.category.custom");
            sync(player, network == null ? request.network() : network.id().toString(), List.of(),
                    network == null ? Component.translatable("storage.arglasses.message.network_limit") : Component.translatable("storage.arglasses.message.created"));
            return;
        }
        if (request.action() == Action.RENAME) {
            boolean ok = store.rename(player, uuid(request.network()), request.text());
            sync(player, request.network(), List.of(), ok ? Component.translatable("storage.arglasses.message.renamed") : Component.translatable("storage.arglasses.message.no_manage"));
            return;
        }
        if (request.action() == Action.DELETE) {
            var id = uuid(request.network());
            boolean ok = store.delete(player, id);
            sync(player, "", List.of(), ok ? Component.translatable("storage.arglasses.message.deleted") : Component.translatable("storage.arglasses.message.delete_denied"));
            return;
        }
        if (request.action() == Action.SCAN || request.action() == Action.BIND_NEAR) {
            var candidates = scan(player, store);
            if (request.action() == Action.SCAN || candidates.isEmpty()) {
                sync(player, request.network(), candidates, candidates.isEmpty() ? Component.translatable("storage.arglasses.message.no_containers") : Component.translatable("storage.arglasses.message.pick_container"));
                return;
            }
            sync(player, request.network(), candidates, Component.translatable("storage.arglasses.message.near_confirm"));
            return;
        }
        if (request.action() == Action.BATCH) {
            batch(player, store, request);
            return;
        }
        if (request.action() == Action.BIND) {
            bind(player, store, request);
            return;
        }
        if (request.action() == Action.UNBIND) {
            var id = uuid(request.text());
            boolean ok = store.unbind(player, id);
            sync(player, request.network(), List.of(), ok ? Component.translatable("storage.arglasses.message.unbound") : Component.translatable("storage.arglasses.message.unbind_denied"));
            return;
        }
        if (request.action() == Action.WITHDRAW) {
            withdraw(player, store, request);
            return;
        }
        if (request.action() == Action.DEPOSIT || request.action() == Action.DEPOSIT_ALL) {
            deposit(player, store, request);
            return;
        }
        if (request.action() == Action.LOCATE) {
            locate(player, store, request);
            return;
        }
        sync(player, request.network(), List.of(), Component.translatable("storage.arglasses.message.invalid"));
    }

    private static boolean glasses(ServerPlayer player) {
        return Equipment.canEquip(Equipment.worn(player));
    }

    private static UUID uuid(String value) {
        try {
            return value == null ? null : UUID.fromString(value);
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    static Component msg(String key,Object... args) {
        return Component.translatable("storage.arglasses."+key,args);
    }

    public static void notice(ServerPlayer player, Component message) {
        if (player != null) sync(player, "", List.of(), message);
    }

    /** 所有者把默认网络分享给在线玩家；权限字符串由服务端枚举校验。 */
    public static void shareDefault(ServerPlayer owner, ServerPlayer target, String accessName) {
        var store = WarehouseStore.of(owner);
        if (!operational(owner) || target == null) return;
        var network = store.defaultNetwork(owner);
        if (network == null) return;
        WarehouseStore.Access access;
        try {
            access = "remove".equalsIgnoreCase(accessName) ? null
                    : WarehouseStore.Access.valueOf(accessName.toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException invalid) {
            notice(owner, Component.translatable("storage.arglasses.message.access_modes"));
            return;
        }
        if (access == WarehouseStore.Access.OWNER) {
            notice(owner, Component.translatable("storage.arglasses.message.owner_transfer"));
            return;
        }
        boolean ok = store.share(owner, network.id(), target.getUUID(), access);
        if (ok) {
            store.audit(owner, "storage.arglasses.action.access", target.getGameProfile().getName(), 1, network.name(),
                    access == null ? "storage.arglasses.action.remove" : access.name());
            notice(owner, ok ? msg("message.share_changed", target.getGameProfile().getName()) : Component.translatable("storage.arglasses.message.share_failed"));
        } else {
            notice(owner, Component.translatable("storage.arglasses.message.share_denied"));
        }
    }

    private static void sync(ServerPlayer player, String selected, List<Candidate> candidates, Component message) {
        var store = WarehouseStore.of(player);
        var visible = store.networks(player.getUUID());
        // 空 selected 是“全部仓储”视图；不能偷偷改成第一个网络。
        if (selected == null) selected = "";
        UUID selectedId = uuid(selected);
        int online = 0, slots = 0, used = 0;
        var containers = new ArrayList<ContainerInfo>();
        var items = new WarehouseSnapshotItems();
        var networkStats = new java.util.HashMap<UUID, int[]>();
        int communications = range(player);
        // 一次遍历实际绑定。所选网络负责货品；其他已授权网络只计算连接数量。
        for (var binding : store.bindings(player, null)) {
            var network = store.network(binding.network());
            if (network == null) continue;
            var reading = probe(player, store, binding, communications, false);
            var stock = reading.stock();
            Link availability = reading.link();
            boolean connected = online(availability) || availability == Link.READ_ONLY || availability == Link.FULL;
            var stats = networkStats.computeIfAbsent(network.id(), unused -> new int[2]);
            stats[0]++;
            if (connected) stats[1]++;
            if (selectedId != null && !selectedId.equals(network.id())) continue;

            int countSlots = stock == null ? 0 : stock.slots();
            int countUsed = 0, distance = reading.distance();
            String bindingId = binding.id().toString(), networkId = network.id().toString();
            if (stock != null) {
                for (int i = 0; i < countSlots; i++) {
                    var stack = stock.get(i);
                    if (stack.isEmpty()) continue;
                    countUsed++;
                    if (connected) items.add(stack, new Source(bindingId, networkId, stack.getCount(), distance, availability));
                }
                slots += countSlots;
                used += countUsed;
                if (connected) online++;
            }
            containers.add(new ContainerInfo(bindingId, networkId, binding.name(), binding.category(), binding.priority(),
                    distance, availability, countSlots, countUsed, binding.pos().asLong()));
        }
        var itemView = items.items(WarehouseConfig.MAX_SNAPSHOT_ITEMS.get());
        var distinct = new java.util.HashMap<String, Integer>();
        for (var item : itemView) {
            var networks = new java.util.HashSet<String>();
            for (var source : item.sources()) {
                if (networks.add(source.network())) distinct.merge(source.network(), 1, Integer::sum);
            }
        }
        var networkViews = new ArrayList<NetworkInfo>(visible.size());
        for (var network : visible) {
            var stats = networkStats.get(network.id());
            String id = network.id().toString();
            networkViews.add(new NetworkInfo(id, network.name(), network.category(), network.access(player.getUUID()).name(),
                    stats == null ? 0 : stats[0], stats == null ? 0 : stats[1], distinct.getOrDefault(id, 0)));
        }
        var audit = store.audit().stream().filter(record -> record.player().equals(player.getUUID())).toList();
        var history = audit.subList(Math.max(0, audit.size() - 8), audit.size()).stream().map(WarehouseText::audit).toList();
        var settings = WarehouseSettings.of(player).player(player.getUUID());
        var policy = settings.logistics;
        var automation = new WarehouseNetwork.Automation(settings.autoDeposit(), settings.autoRefill(), settings.autoSort(),
                settings.combatPause(), logisticsPowered(player, policy), policy.signal.name(),
                profileName(store, player, policy.source), profileName(store, player, policy.target),
                policy.allowedCount(), policy.deniedCount(),
                WarehouseAutomation.budget(PlayerTech.level(player, PlayerTech.Module.STORAGE), 5), settings.rules());
        PacketDistributor.sendToPlayer(player, new Snapshot(++revision, selected, List.copyOf(networkViews),
                List.copyOf(containers), itemView, List.copyOf(candidates), containers.size(), online, slots, used,
                history, message, automation, memberView(player, store, store.network(selectedId))));
    }

    private static WarehouseNetwork.MemberView memberView(ServerPlayer player, WarehouseStore store, WarehouseStore.Network network) {
        if (network == null || !store.canRead(network, player.getUUID()))
            return new WarehouseNetwork.MemberView(List.of(), 0, 0, 0, false);
        var members = network.members();
        var entries = new ArrayList<WarehouseNetwork.MemberInfo>();
        if (store.canManage(network, player.getUUID())) {
            members.entrySet().stream().sorted(java.util.Map.Entry.comparingByKey()).limit(WarehouseStore.MAX_MEMBERS)
                    .forEach(entry -> {
                        var id = entry.getKey();
                        var online = player.server.getPlayerList().getPlayer(id);
                        var cache = player.server.getProfileCache();
                        String name = online != null ? online.getGameProfile().getName() : cache == null ? id.toString()
                                : cache.get(id).map(com.mojang.authlib.GameProfile::getName).orElse(id.toString());
                        entries.add(new WarehouseNetwork.MemberInfo(id.toString(), name, entry.getValue().name(), online != null));
                    });
        }
        return new WarehouseNetwork.MemberView(List.copyOf(entries), members.size(), store.dailyLimit(network),
                store.withdrawalRemaining(network, player.getUUID(), WarehouseAllowance.currentDay()),
                network.owner().equals(player.getUUID()));
    }

    private static String profileName(WarehouseStore store, ServerPlayer player, UUID id) {
        if (id == null) return "";
        var network = store.network(id);
        return store.canRead(network, player.getUUID()) ? network.name() : "storage.arglasses.message.no_source";
    }

    private static boolean automation(ServerPlayer player, WarehouseStore store, WarehouseNetwork.Request request) {
        var settings=WarehouseSettings.of(player);
        UUID actor=player.getUUID();
        if (settings.readOnly()) return false;
        if (request.action()==Action.AUTOMATION) {
            var config = settings.player(actor);
            var policy = config.logistics;
            var command = request.text().strip().split("\\s+");
            switch (command[0]) {
                case "deposit", "refill", "sort", "combat" -> {
                    if (command.length != 1) return false;
                    switch (command[0]) {
                        case "deposit" -> config.autoDeposit = !config.autoDeposit;
                        case "refill" -> config.autoRefill = !config.autoRefill;
                        case "sort" -> config.autoSort = !config.autoSort;
                        case "combat" -> config.combatPause = !config.combatPause;
                    }
                }
                case "source", "target" -> {
                    if (command.length != 1) return false;
                    var id = uuid(request.network());
                    var network = store.network(id);
                    if (!request.network().isEmpty() && !(command[0].equals("source")
                            ? store.canExtract(network, actor) : store.canInsert(network, actor))) return false;
                    if (command[0].equals("source")) policy.source = id;
                    else policy.target = id;
                }
                case "allow", "deny", "unallow", "undeny" -> {
                    if (command.length != 2) return false;
                    var key = ResourceLocation.tryParse(WarehouseSettings.normalize(command[1]));
                    if (key == null || !BuiltInRegistries.ITEM.containsKey(key)
                            || BuiltInRegistries.ITEM.get(key) == net.minecraft.world.item.Items.AIR) return false;
                    if (!policy.filter(key, command[0].endsWith("allow"), !command[0].startsWith("un"))) return false;
                }
                case "signal" -> {
                    if (command.length == 2 && command[1].equals("off")) {
                        policy.signal = LogisticsPolicy.Signal.OFF;
                        policy.controller = null;
                    } else {
                        if (command.length != 3 || !(command[1].equals("high") || command[1].equals("low"))) return false;
                        var binding = store.binding(uuid(command[2]));
                        if (!managedOnline(player, store, binding)) return false;
                        policy.controller = binding.id();
                        policy.signal = command[1].equals("high") ? LogisticsPolicy.Signal.HIGH : LogisticsPolicy.Signal.LOW;
                    }
                }
                default -> { return false; }
            }
            settings.setDirty();
            return true;
        }
        String[] words=request.text().strip().split("\\s+");
        String item=WarehouseSettings.normalize(words[0]);
        if (item.isBlank() || item.length()>96) return false;
        if (request.action()==Action.REMOVE_REFILL) return words.length==1 && settings.removeRule(actor,item);
        var key=ResourceLocation.parse(item);
        if (words.length!=3 || !BuiltInRegistries.ITEM.containsKey(key) || key.equals(ResourceLocation.withDefaultNamespace("air")))
            return false;
        var rules=settings.player(actor).rules();
        if (rules.size()>=64 && rules.stream().noneMatch(r -> r.item().equals(item))) return false;
        if (!request.network().isBlank() && !store.canExtract(store.network(uuid(request.network())),actor)) return false;
        try {
            int low=Integer.parseInt(words[1]), high=Integer.parseInt(words[2]);
            if (low<1 || high<low || high>4096) return false;
            settings.rule(actor,item,low,high,request.network());
            return true;
        } catch (NumberFormatException invalid) {
            return false;
        }
    }

    private static List<Candidate> scan(ServerPlayer player, WarehouseStore store) {
        var result = new ArrayList<Candidate>();
        int radius = WarehouseConfig.MAX_BIND_DISTANCE.get();
        var origin = player.blockPosition();
        var bound = new HashSet<Long>();
        for (var binding : store.bindings(player, null)) bound.add(binding.pos().asLong());
        for (BlockPos pos : BlockPos.betweenClosed(origin.offset(-radius, -radius, -radius), origin.offset(radius, radius, radius))) {
            if (result.size() >= 64) break;
            if (!player.level().isLoaded(pos)) continue;
            double distance = Math.sqrt(player.distanceToSqr(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5));
            if (distance > radius) continue;
            var state = player.level().getBlockState(pos);
            if (!hasStorage(player.level(), pos)) continue;
            if (isTwinChest(player.level(), pos) && twinBound(player.level(), pos, bound)) continue;
            result.add(new Candidate(pos.asLong(), state.getBlock().getDescriptionId(),
                    (int)Math.ceil(distance), bound.contains(pos.asLong())));
        }
        result.sort(Comparator.comparingInt(Candidate::distance));
        return List.copyOf(result);
    }


    private static void bind(ServerPlayer player, WarehouseStore store, WarehouseNetwork.Request request) {
        var target = request.network().isBlank() ? store.defaultNetwork(player) : store.network(uuid(request.network()));
        String result = bindOne(player, store, target, BlockPos.of(request.container()));
        sync(player, request.network(), List.of(), msg(result));
    }

    private static String bindOne(ServerPlayer player, WarehouseStore store, WarehouseStore.Network network, BlockPos pos) {
        if (!store.canManage(network, player.getUUID())) return "message.no_manage";
        var view = distance(player, pos) <= WarehouseConfig.MAX_BIND_DISTANCE.get() ? ContainerIdentity.view(player.serverLevel(), pos) : null;
        if (view == null || !view.usable(player) || !player.mayInteract(player.serverLevel(), pos)
                || view.partner() != null && (!player.mayInteract(player.serverLevel(), view.partner())
                || distance(player, view.partner()) > WarehouseConfig.MAX_BIND_DISTANCE.get())) return "message.container_denied";
        var hit = player.level().clip(new net.minecraft.world.level.ClipContext(player.getEyePosition(),
                net.minecraft.world.phys.Vec3.atCenterOf(pos), net.minecraft.world.level.ClipContext.Block.OUTLINE,
                net.minecraft.world.level.ClipContext.Fluid.NONE, player));
        if (hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().equals(pos)) return "message.container_denied";
        var state = player.level().getBlockState(pos);
        var binding = store.bind(player, network, player.level().dimension(), view.anchor(), view.partner(),
                state.getBlock().getDescriptionId(), category(state), 50, true, true, view.fingerprint(true));
        if (binding == null) return "message.bind_denied";
        store.audit(player, "storage.arglasses.action.bind", state.getBlock().getDescriptionId(), 1, network.name(), "storage.arglasses.action.success");
        return "message.bound";
    }

    private static final int BATCH_LIMIT = 12;

    /** 每项复用原操作的服务端检查，只合并响应。局部失败保留已完成项。 */
    private static void batch(ServerPlayer player, WarehouseStore store, WarehouseNetwork.Request request) {
        var words = request.text().strip().split("\\s+");
        if (words.length < 2 || words.length > BATCH_LIMIT + 1 || !player.containerMenu.getCarried().isEmpty()) {
            sync(player, request.network(), List.of(), msg("message.invalid"));
            return;
        }
        var network = request.network().isBlank() ? store.defaultNetwork(player) : store.network(uuid(request.network()));
        var targets = new java.util.LinkedHashSet<>(java.util.Arrays.asList(words).subList(1, words.length));
        int accepted = 0, items = 0;
        for (String target : targets) {
            if ("bind".equals(words[0])) {
                try {
                    if ("message.bound".equals(bindOne(player, store, network, BlockPos.of(Long.parseLong(target))))) accepted++;
                } catch (NumberFormatException invalid) {
                    // 单项格式错误不影响其他已经通过授权的绑定。
                }
                continue;
            }
            if ("take".equals(words[0]) || "put".equals(words[0])) {
                int moved = batchTransfer(player, store, network, target, "take".equals(words[0]));
                if (moved > 0) { accepted++; items += moved; }
                continue;
            }
            var binding = store.binding(uuid(target));
            if (binding == null || !binding.dimension().equals(player.level().dimension())
                    || !store.canManage(store.network(binding.network()), player.getUUID())) continue;
            boolean ok = switch (words[0]) {
                case "unbind" -> store.unbind(player, binding.id());
                case "move" -> managedOnline(player, store, binding) && store.moveBinding(player, binding, network);
                case "sort" -> compactBinding(player, store, binding,
                        stack -> automaticItem(player, WarehouseSettings.of(player).player(player.getUUID()).logistics, stack));
                default -> false;
            };
            if (ok) accepted++;
        }
        sync(player, request.network(), List.of(), msg("message.batch", accepted, targets.size(), items));
    }

    private static int batchTransfer(ServerPlayer player, WarehouseStore store, WarehouseStore.Network network,
                                     String entry, boolean taking) {
        int split = entry.lastIndexOf('=');
        if (split <= 0 || !entry.substring(split + 1).matches("[1-9][0-9]{0,3}")) return 0;
        var type = ResourceLocation.tryParse(entry.substring(0, split));
        if (type == null || !BuiltInRegistries.ITEM.containsKey(type)) return 0;
        var sample = new ItemStack(BuiltInRegistries.ITEM.get(type));
        if (sample.isEmpty() || !(taking ? store.canExtract(network, player.getUUID()) : store.canInsert(network, player.getUUID()))) return 0;
        int count = Math.min(4096, Integer.parseInt(entry.substring(split + 1)));
        int moved = taking ? withdrawInternal(player, store, network, sample, count)
                : move(player, null, store.bindings(player, network.id()), sample, count, 0, PLAYER_SLOTS);
        if (moved > 0) store.audit(player, taking ? "storage.arglasses.action.take" : "storage.arglasses.action.put",
                sample.getDescriptionId(), moved, network.name(), "storage.arglasses.action.success");
        return moved;
    }

    private static String category(BlockState state) {
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        String path = id.getPath();
        if (path.contains("barrel")) return "storage.arglasses.category.barrel";
        if (path.contains("chest")) return "storage.arglasses.category.chest";
        if (path.contains("crate")) return "storage.arglasses.category.crate";
        return "storage.arglasses.category.storage";
    }


    private static void withdraw(ServerPlayer player, WarehouseStore store, WarehouseNetwork.Request request) {
        if (!player.containerMenu.getCarried().isEmpty()) {
            sync(player, request.network(), List.of(), Component.translatable("storage.arglasses.message.cursor"));
            return;
        }
        ItemStack sample = request.stack();
        var network = store.network(uuid(request.network()));
        if (sample.isEmpty() || !request.network().isBlank() && !store.canExtract(network, player.getUUID())) {
            sync(player, request.network(), List.of(), Component.translatable("storage.arglasses.message.take_denied"));
            return;
        }
        var bindings = store.bindings(player, network == null ? null : network.id());
        int count = Math.clamp(request.count(), 1, sample.getMaxStackSize() * 4);
        int moved = move(player, bindings, null, sample, count, 0, PLAYER_SLOTS);
        if (moved > 0) store.audit(player, "storage.arglasses.action.take", sample.getDescriptionId(), moved, request.network(), "storage.arglasses.action.success");
        sync(player, request.network(), List.of(), moved > 0 ? msg("message.taken",moved) : Component.translatable("storage.arglasses.message.take_empty"));
    }

    static boolean operational(ServerPlayer player) {
        return player != null && player.server.isSameThread() && player.isAlive() && !player.isSpectator()
                && !player.hasDisconnected() && glasses(player);
    }

    private record Selection(List<Slot> slots, List<WarehouseStore.Binding> bindings, boolean inserting,
                             java.util.Map<InventoryTransaction.Stock, WarehouseStore.Binding> origins) {
        boolean valid(ServerPlayer player) {
            if (!operational(player) || !player.containerMenu.getCarried().isEmpty()) return false;
            return valid(player, bindings);
        }

        boolean valid(ServerPlayer player, java.util.Collection<WarehouseStore.Binding> checked) {
            if (!operational(player) || !player.containerMenu.getCarried().isEmpty()) return false;
            var store = WarehouseStore.of(player);
            int communications = range(player);
            for (var binding : checked) {
                if (!binding.equals(store.binding(binding.id()))) return false;
                if (!online(probe(player, store, binding, communications, inserting).link())) return false;
                if (!inserting && (!binding.extract() || !store.canExtract(store.network(binding.network()), player.getUUID()))) return false;
            }
            return true;
        }
    }

    private static Selection select(ServerPlayer player, List<WarehouseStore.Binding> bindings, boolean inserting) {
        var slots = new ArrayList<Slot>();
        var authorized = new ArrayList<WarehouseStore.Binding>();
        var origins = new java.util.IdentityHashMap<InventoryTransaction.Stock, WarehouseStore.Binding>();
        var reservations = WarehouseRecovery.of(player.server).reservations;
        var store = WarehouseStore.of(player);
        int communications = range(player);
        for (var binding : bindings) {
            var reading = probe(player, store, binding, communications, inserting);
            var stock = reading.stock();
            if (stock == null || !online(reading.link())
                    || !inserting && (!binding.extract() || !store.canExtract(store.network(binding.network()), player.getUUID()))) continue;
            for (int i = 0; i < stock.slots(); i++)
                if (!reservations.holds(new CraftReservations.Key(binding.id(), i))) slots.add(new Slot(stock,i));
            authorized.add(binding);
            origins.put(stock, binding);
        }
        return new Selection(List.copyOf(slots), List.copyOf(authorized), inserting, origins);
    }

    private static boolean online(Link link) { return link == Link.NORMAL || link == Link.NEAR_BOUNDARY; }

    private static int move(ServerPlayer player, List<WarehouseStore.Binding> source,
                            List<WarehouseStore.Binding> destination, ItemStack sample, int amount, int first, int end) {
        if (!operational(player) || !player.containerMenu.getCarried().isEmpty() || sample.isEmpty() || amount <= 0) return 0;
        var recovery = WarehouseRecovery.of(player.server);
        if (recovery.playerBlocked(player.getUUID())) return 0;
        var to = destination == null ? new Selection(playerSlots(player,0,PLAYER_SLOTS),List.of(),true,java.util.Map.of())
                : select(player,destination,true);
        int moved = 0;
        if (source == null) {
            moved = InventoryTransaction.move(playerSlots(player,first,end), to.slots(), sample, amount,
                    () -> to.valid(player), recovery.journal(player.registryAccess(),"deposit " + player.getUUID()), recovery::failed);
        } else {
            var store = WarehouseStore.of(player);
            long day = WarehouseAllowance.currentDay();
            UUID actor = player.getUUID();
            var groups = new java.util.LinkedHashMap<UUID, List<WarehouseStore.Binding>>();
            for (var binding : source) groups.computeIfAbsent(binding.network(), id -> new ArrayList<>()).add(binding);
            for (var group : groups.entrySet()) {
                if (moved == amount) break;
                var network = store.network(group.getKey());
                int limit = Math.min(amount - moved, store.withdrawalRemaining(network, actor, day));
                if (limit == 0) continue;
                var from = select(player, group.getValue(), false);
                int transferred = InventoryTransaction.move(from.slots(), to.slots(), sample, limit,
                        () -> from.valid(player) && to.valid(player),
                        recovery.journal(player.registryAccess(),"withdraw " + player.getUUID() + " " + group.getKey()), recovery::failed);
                store.recordWithdrawal(network, actor, day, transferred);
                moved += transferred;
            }
        }
        if (moved > 0) player.containerMenu.broadcastChanges();
        return moved;
    }

    private static List<Slot> playerSlots(ServerPlayer player, int first, int end) {
        var result = new ArrayList<Slot>(end-first);
        var stock = new ContainerStock(player.getInventory(),"player " + player.getUUID());
        for (int slot = first; slot < end; slot++) result.add(new Slot(stock,slot));
        return result;
    }


    public record LocalSlotEdit(int slot, ItemStack before, ItemStack after) {}

    /** 本菜单一次有效配方规划的真实仓储来源。保留绑定和快照，确认时重新检查。 */
    public static final class CraftMaterials {
        private final Selection selection;
        private final List<Slot> slots;
        private final List<ItemStack> items;
        private final List<ItemStack> originals;

        private CraftMaterials(Selection selection, List<Slot> slots, List<ItemStack> items, List<ItemStack> originals) {
            this.selection = selection;
            this.slots = slots;
            this.items = items;
            this.originals = originals;
        }
        public List<ItemStack> stacks() { return items.stream().map(ItemStack::copy).toList(); }
    }

    public static CraftMaterials findCraftMaterials(ServerPlayer player, List<net.minecraft.world.item.crafting.Ingredient> needed, String selected) {
        if (!operational(player) || !player.containerMenu.getCarried().isEmpty() || needed.isEmpty()
                || WarehouseRecovery.of(player.server).playerBlocked(player.getUUID()))
            return new CraftMaterials(new Selection(List.of(),List.of(),false,java.util.Map.of()),List.of(),List.of(),List.of());
        var store=WarehouseStore.of(player);
        UUID id=uuid(selected);
        if (!selected.isEmpty() && (id==null || !store.canExtract(store.network(id),player.getUUID())))
            return new CraftMaterials(new Selection(List.of(),List.of(),false,java.util.Map.of()),List.of(),List.of(),List.of());
        var selection = select(player,store.bindings(player,id),false);
        var slots = new ArrayList<Slot>();
        var stacks = new ArrayList<ItemStack>();
        var originals = new ArrayList<ItemStack>();
        var allowances = new java.util.HashMap<UUID, Integer>();
        long day = WarehouseAllowance.currentDay();
        for (Slot slot : selection.slots()) {
            var stack = slot.get();
            if (stack.isEmpty() || !stack.getComponentsPatch().isEmpty() || needed.stream().noneMatch(i -> i.test(stack))) continue;
            var network = selection.origins().get(slot.stock()).network();
            int allowed = allowances.computeIfAbsent(network,
                    key -> store.withdrawalRemaining(store.network(key), player.getUUID(), day));
            if (allowed == 0) continue;
            int count = Math.min(allowed, stack.getCount());
            allowances.put(network, allowed - count);
            slots.add(slot);
            stacks.add(stack.copyWithCount(count));
            originals.add(stack.copy());
            if (stacks.size() >= 256) break;
        }
        return new CraftMaterials(selection, List.copyOf(slots), List.copyOf(stacks), List.copyOf(originals));
    }

    public static boolean commitCraftPlan(ServerPlayer player, dev.arglasses.storage.BackpackMenu menu,
                                          List<LocalSlotEdit> local, CraftMaterials sources, ItemStack[] remaining) {
        if (!operational(player) || player.containerMenu!=menu || !menu.getCarried().isEmpty()) return false;
        var transaction = new InventoryTransaction();
        int used = 0;
        var withdrawals = new java.util.HashMap<UUID, Integer>();
        var store = WarehouseStore.of(player);
        long day = WarehouseAllowance.currentDay();
        UUID actor = player.getUUID();
        var keys = new ArrayList<CraftReservations.Key>();
        var checked = new java.util.LinkedHashSet<WarehouseStore.Binding>();
        if (sources != null && (remaining == null || remaining.length != sources.items.size())) return false;
        if (sources != null) for (int i = 0; i < remaining.length; i++) {
            var before = sources.items.get(i);
            var after = remaining[i];
            if (ItemStack.matches(before, after)) continue;
            if (!after.isEmpty() && (!ItemStack.isSameItemSameComponents(before, after)
                    || after.getCount() > before.getCount())) return false;
            var slot = sources.slots.get(i);
            var binding = sources.selection.origins().get(slot.stock());
            int count = before.getCount() - after.getCount();
            var original = sources.originals.get(i);
            if (binding == null || !transaction.replace(slot, original, original.copyWithCount(original.getCount() - count))) return false;
            keys.add(new CraftReservations.Key(binding.id(), slot.index()));
            checked.add(binding);
            used += count;
            withdrawals.merge(binding.network(), count, Integer::sum);
        }
        var stock = new MenuStock(menu,actor);
        var seen = new java.util.HashSet<Integer>();
        for (var edit : local) {
            if (edit.slot()<=0 || edit.slot()>=menu.slots.size() || !seen.add(edit.slot())) return false;
            var target=menu.getSlot(edit.slot());
            if (!edit.after().isEmpty() && (edit.after().getCount()>target.getMaxStackSize(edit.after())
                    || !target.mayPlace(edit.after()))) return false;
            if (!transaction.replace(new Slot(stock,edit.slot()),edit.before(),edit.after())) return false;
        }
        if (!transaction.balanced()) return false;
        boolean remote = !keys.isEmpty();
        if (!remote && local.isEmpty()) return true;
        var recovery = WarehouseRecovery.of(player.server);
        if (remote && recovery.playerBlocked(actor)) return false;
        var claim = recovery.reservations.reserve(keys);
        if (claim == null) return false;
        try (claim) {
            boolean committed = menu.applyInventoryJournal(() -> transaction.commit(() ->
                    player.containerMenu == menu && menu.stillValid(player) && menu.getCarried().isEmpty()
                            && (!remote || day == WarehouseAllowance.currentDay() && sources.selection.valid(player, checked)
                            && withdrawals.entrySet().stream().allMatch(entry ->
                            entry.getValue() <= store.withdrawalRemaining(store.network(entry.getKey()), actor, day))),
                    remote ? recovery.journal(player.registryAccess(),"craft-grid " + actor + " day " + day + " " + withdrawals) : edits -> true,
                    () -> { if (remote) recovery.failed(); }));
            if (committed && remote) {
                withdrawals.forEach((id, count) -> store.recordWithdrawal(store.network(id), actor, day, count));
                if (used > 0) store.audit(player, "storage.arglasses.action.craft", "storage.arglasses.item.craft",
                        used, "storage.arglasses.online", "storage.arglasses.action.success");
            }
            return committed;
        }
    }

    private record MenuStock(dev.arglasses.storage.BackpackMenu menu, UUID actor) implements InventoryTransaction.Stock {
        @Override public String journalLocation() { return "menu " + actor + " " + menu.containerId; }
        @Override public int slots() { return menu.slots.size(); }
        @Override public ItemStack get(int slot) { return menu.getSlot(slot).getItem(); }
        @Override public int room(int slot, ItemStack stack) { return 0; }
        @Override public void set(int slot, ItemStack stack) { menu.getSlot(slot).set(stack); }
    }

    private static void deposit(ServerPlayer player, WarehouseStore store, WarehouseNetwork.Request request) {
        if (!player.containerMenu.getCarried().isEmpty()) {
            sync(player, request.network(), List.of(), Component.translatable("storage.arglasses.message.cursor"));
            return;
        }
        var network = request.network().isBlank() ? store.defaultNetwork(player) : store.network(uuid(request.network()));
        if (!store.canInsert(network, player.getUUID())) {
            sync(player, request.network(), List.of(), Component.translatable("storage.arglasses.message.put_denied"));
            return;
        }
        var bindings = store.bindings(player, network.id());
        int moved = 0;
        if (request.action() == Action.DEPOSIT_ALL) {
            for (int slot = 9; slot < PLAYER_SLOTS; slot++) {
                var stack = player.getInventory().getItem(slot).copy();
                if (!stack.isEmpty() && !Equipment.canEquip(stack))
                    moved += move(player,null,bindings,stack,stack.getCount(),slot,slot+1);
            }
        } else if (!request.stack().isEmpty()) {
            int wanted = Math.clamp(request.count(), 1, request.stack().getMaxStackSize());
            moved = move(player,null,bindings,request.stack(),wanted,0,PLAYER_SLOTS);
        }
        if (moved > 0) store.audit(player, "storage.arglasses.action.put", request.stack().isEmpty() ? "storage.arglasses.item.all" : request.stack().getDescriptionId(),
                moved, network.name(), "storage.arglasses.action.success");
        sync(player, network.id().toString(), List.of(), moved > 0 ? msg("message.put",moved) : Component.translatable("storage.arglasses.message.put_full"));
    }










    private static void locate(ServerPlayer player, WarehouseStore store, WarehouseNetwork.Request request) {
        if (request.stack().isEmpty()) {
            sync(player, request.network(), List.of(), Component.translatable("storage.arglasses.message.select_item"));
            return;
        }
        var best = (WarehouseStore.Binding)null;
        int bestCount = 0;
        int bestDistance = Integer.MAX_VALUE;
        int communications = range(player);
        for (var binding : store.bindings(player, null)) {
            var reading = probe(player, store, binding, communications, false);
            var stock = reading.stock();
            if (stock == null) continue;
            int count = 0;
            for (int i = 0; i < stock.slots(); i++) {
                var stack = stock.get(i);
                if (ItemStack.isSameItemSameComponents(stack, request.stack())) count += stack.getCount();
            }
            int distance = reading.distance();
            if (count > 0 && (count > bestCount || count == bestCount && distance < bestDistance)) {
                best = binding;
                bestCount = count;
                bestDistance = distance;
            }
        }
        if (best == null) sync(player, request.network(), List.of(), Component.translatable("storage.arglasses.message.no_source"));
        else sync(player, best.network().toString(), List.of(), msg("message.located", WarehouseText.label(best.name()),bestDistance));
    }


    private record Probe(InventoryTransaction.Stock stock, Link link, int distance) {}

    /** 每次请求读取一次真实容器身份。提交事务时仍须重新读取，快照不会授权写入。 */
    private static Probe probe(ServerPlayer player, WarehouseStore store, WarehouseStore.Binding binding,
                               int range, boolean inserting) {
        int distance = distance(player, binding.pos());
        var network = store.network(binding.network());
        if (!store.canRead(network, player.getUUID())
                || inserting && (!binding.insert() || !store.canInsert(network, player.getUUID())))
            return new Probe(null, Link.NO_PERMISSION, distance);
        if (!binding.dimension().equals(player.level().dimension()) || distance > range)
            return new Probe(null, Link.OUT_OF_RANGE, distance);
        if (!player.serverLevel().isLoaded(binding.pos())) return new Probe(null, Link.UNLOADED, distance);
        if (binding.identity().isBlank()) return new Probe(null, Link.IDENTITY_CHANGED, distance);
        var view = ContainerIdentity.view(player.serverLevel(), binding.pos());
        if (view == null) return new Probe(null, Link.BROKEN, distance);
        if (!binding.identity().equals(view.fingerprint(false))) return new Probe(null, Link.IDENTITY_CHANGED, distance);
        if (!view.usable(player) || view.partner() != null && distance(player, view.partner()) > range)
            return new Probe(null, Link.BROKEN, distance);
        String location = "binding " + binding.id() + " " + binding.dimension().location() + " "
                + binding.pos().asLong() + " " + binding.identity();
        if (WarehouseRecovery.of(player.server).stockBlocked(location)) return new Probe(null,Link.READ_ONLY,distance);
        InventoryTransaction.Stock stock = view.container() != null
                ? new ContainerStock(view.container(),location) : new HandlerStock(view.handler(),location);
        return new Probe(stock, !stock.writable() ? Link.READ_ONLY
                : distance * 100 >= range * 82 ? Link.NEAR_BOUNDARY : Link.NORMAL, distance);
    }

    private static boolean hasStorage(ServerLevel level, BlockPos pos) {
        if (!level.isLoaded(pos)) return false;
        var entity = level.getBlockEntity(pos);
        if (entity == null) return false;
        return level.getCapability(Capabilities.ItemHandler.BLOCK, pos, null) != null || entity instanceof Container;
    }

    private static boolean hasStorage(net.minecraft.world.level.Level level, BlockPos pos) {
        if (!level.isLoaded(pos)) return false;
        var entity = level.getBlockEntity(pos);
        if (entity == null) return false;
        return level.getCapability(Capabilities.ItemHandler.BLOCK, pos, null) != null || entity instanceof Container;
    }

    /** 双箱两侧共享同一个库存；绑定任一侧时拒绝另一侧，避免重复统计。 */
    private static boolean isTwinChest(net.minecraft.world.level.Level level, BlockPos pos) {
        var state = level.getBlockState(pos);
        return state.getBlock() instanceof ChestBlock
                && state.hasProperty(ChestBlock.TYPE) && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE;
    }

    private static boolean twinBound(net.minecraft.world.level.Level level, BlockPos pos, HashSet<Long> bound) {
        for (var direction : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            var other = pos.relative(direction);
            if (bound.contains(other.asLong()) && isTwinChest(level, other)) return true;
        }
        return false;
    }


    /**
     * 自动入库只处理主背包（9..35），跳过快捷栏、装备、单件工具及收藏物品。
     * 默认设置关闭，不会在没有玩家规则时自动运行。
     */

    /** 仅使用在当前权限、维度和通信距离下可验证的控制容器。 */
    static boolean logisticsPowered(ServerPlayer player, LogisticsPolicy policy) {
        if (policy.signal == LogisticsPolicy.Signal.OFF) return true;
        var store = WarehouseStore.of(player);
        var binding = store.binding(policy.controller);
        boolean valid = managedOnline(player, store, binding);
        if (!valid) return false;
        for (var direction : net.minecraft.core.Direction.values()) {
            if (!player.serverLevel().hasChunkAt(binding.pos().relative(direction))) return false;
        }
        return policy.powered(true, player.serverLevel().hasNeighborSignal(binding.pos()));
    }

    private static boolean managedOnline(ServerPlayer player, WarehouseStore store, WarehouseStore.Binding binding) {
        return binding != null && store.canManage(store.network(binding.network()), player.getUUID())
                && probe(player, store, binding, range(player), false).stock() != null;
    }

    private static WarehouseStore.Network logisticsNetwork(ServerPlayer player, WarehouseStore store, UUID selected) {
        return selected == null ? store.defaultNetwork(player) : store.network(selected);
    }

    private static boolean automaticItem(ServerPlayer player, LogisticsPolicy policy, ItemStack stack) {
        return !stack.isEmpty() && stack.getMaxStackSize() > 1 && stack.getComponentsPatch().isEmpty()
                && !Equipment.canEquip(stack) && policy.accepts(BuiltInRegistries.ITEM.getKey(stack.getItem()))
                && !dev.arglasses.storage.Favorites.contains(dev.arglasses.storage.Favorites.items(player), stack);
    }

    /** 仅处理背包主区的有界窗口，跳过快捷栏、收藏和带自定义组件的物品。 */
    static int autoDeposit(ServerPlayer player, WarehouseSettings.Player settings, int cursor, int budget) {
        if (!operational(player) || !player.containerMenu.getCarried().isEmpty()) return 0;
        var store = WarehouseStore.of(player);
        var network = logisticsNetwork(player, store, settings.logistics.target);
        if (!store.canInsert(network, player.getUUID())) return 0;
        var bindings = store.bindings(player, network.id());
        int moved = 0;
        for (int offset = 0; offset < budget; offset++) {
            int slot = 9 + (cursor + offset) % (PLAYER_SLOTS - 9);
            var stack = player.getInventory().getItem(slot).copy();
            if (!automaticItem(player, settings.logistics, stack)) continue;
            var itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
            var rule = settings.rule(itemId);
            int available = rule == null ? stack.getCount() : Math.max(0, countInPlayer(player, stack) - rule.target());
            moved += move(player, null, bindings, stack, Math.min(stack.getCount(), available), slot, slot + 1);
        }
        if (moved > 0) store.audit(player, "storage.arglasses.action.auto", "storage.arglasses.item.main", moved, network.name(), "storage.arglasses.action.success");
        return moved;
    }

    /** 自动补货从已授权网络读取真实库存，显式指定的网络失效时暂停该规则。 */
    static int autoRefill(ServerPlayer player, WarehouseSettings.Player settings, WarehouseSettings.Rule rule) {
        if (!operational(player)) return 0;
        var id = ResourceLocation.tryParse(rule.item());
        if (id == null || !BuiltInRegistries.ITEM.containsKey(id)) return 0;
        ItemStack sample = new ItemStack(BuiltInRegistries.ITEM.get(id));
        if (!automaticItem(player, settings.logistics, sample)) return 0;
        int count = countInPlayer(player, sample);
        if (count >= rule.minimum()) return 0;
        int need = Math.min(4096, rule.target() - count);
        var store = WarehouseStore.of(player);
        var network = logisticsNetwork(player, store, rule.network().isBlank() ? settings.logistics.source : uuid(rule.network()));
        if (!rule.network().isBlank() && uuid(rule.network()) == null || !store.canExtract(network, player.getUUID())) return 0;
        int moved = withdrawInternal(player, store, network, sample, need);
        if (moved > 0) store.audit(player, "storage.arglasses.action.refill", sample.getDescriptionId(), moved, network.name(), "storage.arglasses.action.success");
        return moved;
    }

    /** 原版箱子和木桶的整理只合并同类型栈，且通过普通库存事务提交。 */
    static boolean compactBinding(ServerPlayer player, WarehouseStore store, WarehouseStore.Binding binding,
                                  java.util.function.Predicate<ItemStack> accepted) {
        if (!operational(player) || !player.containerMenu.getCarried().isEmpty()
                || WarehouseRecovery.of(player.server).playerBlocked(player.getUUID())
                || !managedOnline(player, store, binding) || !binding.insert() || !binding.extract()) return false;
        var state = player.serverLevel().getBlockState(binding.pos());
        if (!state.is(net.minecraft.world.level.block.Blocks.CHEST)
                && !state.is(net.minecraft.world.level.block.Blocks.TRAPPED_CHEST)
                && !state.is(net.minecraft.world.level.block.Blocks.BARREL)) return false;
        var view = select(player, List.of(binding), true);
        if (view.slots().isEmpty()) return false;
        var recovery = WarehouseRecovery.of(player.server);
        boolean changed = InventoryTransaction.compact(view.slots(), accepted,
                () -> view.valid(player) && store.canManage(store.network(binding.network()), player.getUUID()),
                recovery.journal(player.registryAccess(),"sort " + player.getUUID() + " " + binding.id()), recovery::failed);
        if (changed) store.audit(player, "storage.arglasses.action.sort", binding.name(), 1,
                store.network(binding.network()).name(), "storage.arglasses.action.success");
        return changed;
    }

    static void autoSort(ServerPlayer player, WarehouseSettings.Player settings, int cursor, int budget) {
        var store = WarehouseStore.of(player);
        var target = logisticsNetwork(player, store, settings.logistics.target);
        if (!store.canManage(target, player.getUUID())) return;
        var bindings = store.bindings(player, target.id());
        for (int i = 0; i < Math.min(budget, bindings.size()); i++) {
            var binding = bindings.get((int)((cursor + (long)i) % bindings.size()));
            compactBinding(player, store, binding, stack -> automaticItem(player, settings.logistics, stack));
        }
    }

    public static boolean insertCraftOutput(ServerPlayer player, ItemStack stack) {
        if (stack.isEmpty() || !operational(player) || !player.containerMenu.getCarried().isEmpty()
                || WarehouseRecovery.of(player.server).playerBlocked(player.getUUID())) return false;
        var store = WarehouseStore.of(player);
        var network = store.defaultNetwork(player);
        if (!store.canInsert(network, player.getUUID())) return false;
        var destinations = select(player,store.bindings(player,network.id()),true);
        var transaction = new InventoryTransaction();
        var recovery = WarehouseRecovery.of(player.server);
        if (transaction.insert(destinations.slots(),stack,stack.getCount()) != stack.getCount()
                || !transaction.commit(() -> destinations.valid(player),
                recovery.journal(player.registryAccess(),"craft-output " + player.getUUID()), recovery::failed)) return false;
        store.audit(player, "storage.arglasses.action.craft_output", stack.getDescriptionId(), stack.getCount(), network.name(), "storage.arglasses.action.success");
        return true;
    }




    public static int transfer(ServerPlayer player, String fromKey, String toKey, ItemStack sample, int requested) {
        if (sample.isEmpty() || requested <= 0 || !operational(player)) return 0;
        var store = WarehouseStore.of(player);
        var from = store.find(player.getUUID(), fromKey);
        var to = store.find(player.getUUID(), toKey);
        if (!store.canExtract(from,player.getUUID()) || !store.canInsert(to,player.getUUID()) || from.id().equals(to.id())) {
            notice(player, Component.translatable("storage.arglasses.message.transfer_denied"));
            return 0;
        }
        int moved = move(player,store.bindings(player,from.id()),store.bindings(player,to.id()),sample,
                Math.min(requested,sample.getMaxStackSize()*8),0,PLAYER_SLOTS);
        if (moved > 0) store.audit(player, "storage.arglasses.action.transfer", sample.getDescriptionId(), moved, from.name()+" → "+to.name(), "storage.arglasses.action.success");
        notice(player, moved > 0 ? msg("message.moved",moved) : Component.translatable("storage.arglasses.message.transfer_empty"));
        return moved;
    }


    /** 物资预设；只使用玩家已授权在线仓储中的真实物品。 */
    public static void preset(ServerPlayer player, String name) {
        var presets = new LinkedHashMap<String, List<String>>();
        presets.put("building", List.of("minecraft:cobblestone:64", "minecraft:oak_planks:64",
                "minecraft:glass:32", "minecraft:torch:32", "minecraft:crafting_table:1"));
        presets.put("mining", List.of("minecraft:torch:64", "minecraft:cooked_beef:16",
                "minecraft:water_bucket:1", "minecraft:stone_pickaxe:1"));
        presets.put("combat", List.of("minecraft:arrow:64", "minecraft:golden_apple:8",
                "minecraft:cooked_beef:16", "minecraft:shield:1"));
        presets.put("repair", List.of("minecraft:iron_ingot:16", "minecraft:copper_ingot:16",
                "minecraft:crafting_table:1"));
        var entries = presets.get(name.toLowerCase(java.util.Locale.ROOT));
        if (entries == null) {
            notice(player, Component.translatable("storage.arglasses.message.preset_names"));
            return;
        }
        var missing = new ArrayList<String>();
        int filled = 0;
        for (String entry : entries) {
            var parts = entry.split(":");
            if (parts.length < 3) continue;
            int count = Integer.parseInt(parts[2]);
            var id = ResourceLocation.tryParse(parts[0] + ":" + parts[1]);
            var item = id == null ? net.minecraft.world.item.Items.AIR : BuiltInRegistries.ITEM.get(id);
            if (item == net.minecraft.world.item.Items.AIR) continue;
            var sample = new ItemStack(item);
            int have = countInPlayer(player, sample);
            if (have >= count) continue;
            int want = count - have;
            int moved = 0;
            var store = WarehouseStore.of(player);
            for (var network : store.networks(player.getUUID())) {
                if (moved >= want) break;
                moved += withdrawInternal(player, store, network, sample, want - moved);
            }
            filled += moved;
            if (moved < want) missing.add(sample.getDescriptionId() + " ×" + (want - moved));
        }
        notice(player, missing.isEmpty() ? msg("message.preset_ok",filled)
                : msg("message.preset_partial",filled,String.join(", ",missing)));
    }

    public static void log(ServerPlayer player) {
        var records = WarehouseStore.of(player).audit().stream()
                .filter(record -> record.player().equals(player.getUUID()))
                .skip(Math.max(0, WarehouseStore.of(player).audit().stream()
                        .filter(record -> record.player().equals(player.getUUID())).count() - 10))
                .toList();
        if (records.isEmpty()) {
            notice(player, Component.translatable("storage.arglasses.message.history_empty"));
            return;
        }
        var history = Component.empty();
        records.forEach(record -> {
            if (!history.getSiblings().isEmpty()) history.append(" · ");
            history.append(WarehouseText.audit(record));
        });
        notice(player,history);
    }

    private static int countInPlayer(ServerPlayer player, ItemStack sample) {
        int count = 0;
        for (int slot = 0; slot < PLAYER_SLOTS; slot++) {
            var stack = player.getInventory().getItem(slot);
            if (ItemStack.isSameItemSameComponents(stack, sample)) count += stack.getCount();
        }
        return count;
    }


    private static int withdrawInternal(ServerPlayer player, WarehouseStore store, WarehouseStore.Network network,
                                        ItemStack sample, int requested) {
        if (!store.canExtract(network, player.getUUID())) return 0;
        return move(player,store.bindings(player,network.id()),null,sample,
                Math.min(requested,sample.getMaxStackSize()*4),0,PLAYER_SLOTS);
    }


    private static int distance(ServerPlayer player, BlockPos pos) {
        return (int)Math.ceil(Math.sqrt(player.distanceToSqr(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5)));
    }

    /** 可读取通用能力。写入仅交给有已知单槽语义的原版容器和标准 ItemStackHandler。 */
    private record HandlerStock(net.neoforged.neoforge.items.IItemHandler handler, String journalLocation) implements InventoryTransaction.Stock {
        @Override public int slots() { return handler.getSlots(); }
        @Override public ItemStack get(int slot) { return handler.getStackInSlot(slot); }
        @Override public boolean writable() { return handler.getClass() == ItemStackHandler.class; }
        @Override public int room(int slot, ItemStack stack) {
            if (!writable()) return 0;
            return stack.getMaxStackSize() - handler.insertItem(slot, stack.copyWithCount(stack.getMaxStackSize()),true).getCount();
        }
        @Override public void set(int slot, ItemStack stack) { ((ItemStackHandler)handler).setStackInSlot(slot,stack); }
    }

    private record ContainerStock(Container container, String journalLocation) implements InventoryTransaction.Stock {
        @Override public int slots() { return container.getContainerSize(); }
        @Override public ItemStack get(int slot) { return container.getItem(slot); }
        @Override public int room(int slot, ItemStack stack) {
            if (!container.canPlaceItem(slot, stack)) return 0;
            var current = container.getItem(slot);
            return current.isEmpty() || ItemStack.isSameItemSameComponents(current,stack)
                    ? Math.max(0,Math.min(container.getMaxStackSize(),stack.getMaxStackSize())-current.getCount()) : 0;
        }
        @Override public void set(int slot, ItemStack stack) { container.setItem(slot,stack); container.setChanged(); }
    }

    /** 客户端显示用的距离/状态辅助，也供测试。 */
    public static Link status(ServerPlayer player, WarehouseStore.Binding binding) {
        return probe(player, WarehouseStore.of(player), binding, range(player), false).link();
    }

    /** 批量扫描结果哈希，便于测试重复绑定防护。 */
    public static int candidateHash(List<Candidate> candidates) {
        return candidates.stream().mapToInt(candidate -> Long.hashCode(candidate.pos())).reduce(0, (a, b) -> a * 31 + b);
    }
}
