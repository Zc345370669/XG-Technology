package dev.arglasses.equipment;

import dev.arglasses.network.Requests.EquipmentClick;
import dev.arglasses.network.Requests.EquipmentReply;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** 原版菜单眼镜槽的服务端事务。所有请求在服务端主线程执行。 */
public final class EquipmentTransactions {
    public static final int CURSOR = 0, QUICK_EQUIP = 1, QUICK_REMOVE = 2;
    private static final WeakHashMap<ServerPlayer, Session> SESSIONS = new WeakHashMap<>();

    static final class Session {
        private long last;
        long returning;

        boolean begin(long id) {
            if (id <= last) return false;
            last = id;
            return true;
        }

        boolean takeReceipt(long id) {
            if (returning == 0 || returning != id) return false;
            returning = 0;
            return true;
        }
    }

    private EquipmentTransactions() {}

    public static void click(ServerPlayer player, EquipmentClick request) {
        Session session = SESSIONS.computeIfAbsent(player, ignored -> new Session());
        if (!session.begin(request.id())) return;
        var menu = player.inventoryMenu;
        ItemStack previous = Equipment.worn(player);
        boolean accepted = false;
        boolean creativeCursor = false;
        if (session.returning == 0 && player.isAlive() && !player.isSpectator()
                && player.containerMenu == menu && request.creative() == player.isCreative()
                && ItemStack.matches(previous, request.worn())
                && (previous.isEmpty() || Equipment.canEquip(previous))) {
            switch (request.operation()) {
                case CURSOR -> {
                    ItemStack cursor = player.isCreative() ? request.held() : menu.getCarried();
                    boolean consistent = player.isCreative() ? menu.getCarried().isEmpty()
                            : ItemStack.matches(cursor, request.held());
                    if (consistent && (cursor.isEmpty() || Equipment.canEquip(cursor))
                            && (!previous.isEmpty() || !cursor.isEmpty())) {
                        ItemStack outgoing = Equipment.migrateLegacy(previous).copy();
                        if (player.isCreative()) {
                            // 创造光标由客户端持有。旧眼镜保留到回执确认，关闭或断线后可归还。
                            player.setData(Equipment.RETURNING, outgoing);
                            session.returning = request.id();
                            creativeCursor = true;
                        } else {
                            menu.setCarried(outgoing);
                        }
                        Equipment.setWorn(player, cursor);
                        accepted = true;
                    }
                }
                case QUICK_EQUIP -> {
                    int index = request.slot();
                    if (previous.isEmpty() && request.held().isEmpty() && menu.getCarried().isEmpty()
                            && index >= 0 && index < menu.slots.size()) {
                        var source = menu.getSlot(index);
                        ItemStack stack = source.getItem();
                        if (source.container == player.getInventory() && source.getSlotIndex() < 36
                                && source.mayPickup(player) && Equipment.canEquip(stack)
                                && ItemStack.matches(stack, request.source())) {
                            source.set(ItemStack.EMPTY);
                            Equipment.setWorn(player, stack);
                            accepted = true;
                        }
                    }
                }
                case QUICK_REMOVE -> {
                    int empty = player.getInventory().getFreeSlot();
                    if (!previous.isEmpty() && request.held().isEmpty() && menu.getCarried().isEmpty() && empty >= 0) {
                        player.getInventory().setItem(empty, Equipment.migrateLegacy(previous).copy());
                        Equipment.setWorn(player, ItemStack.EMPTY);
                        accepted = true;
                    }
                }
                default -> { }
            }
        }
        menu.broadcastChanges();
        ItemStack cursor = creativeCursor ? player.getData(Equipment.RETURNING).copy() : ItemStack.EMPTY;
        PacketDistributor.sendToPlayer(player, new EquipmentReply(request.id(), accepted, creativeCursor, cursor));
    }

    /** 一次回执只能结算对应的请求。 */
    public static void acknowledge(ServerPlayer player, long id, boolean received) {
        Session session = SESSIONS.get(player);
        if (session == null || !session.takeReceipt(id)) return;
        if (received) player.setData(Equipment.RETURNING, ItemStack.EMPTY);
        else recover(player);
    }

    public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) recover(player);
    }

    public static void respawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) recover(player);
    }

    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            SESSIONS.remove(player);
            recover(player);
        }
    }

    private static void recover(ServerPlayer player) {
        ItemStack stack = player.getData(Equipment.RETURNING);
        if (stack.isEmpty()) return;
        if (!Equipment.canEquip(stack)) {
            player.setData(Equipment.RETURNING, ItemStack.EMPTY);
            return;
        }
        // 先尝试库存。背包满时使用有玩家归属的掉落物，失败则保留待归还附件。
        ItemStack copy = Equipment.migrateLegacy(stack).copy();
        int empty = player.getInventory().getFreeSlot();
        if (empty >= 0) {
            player.getInventory().setItem(empty, copy);
        } else {
            var dropped = player.drop(copy, false, true);
            if (dropped == null) return;
            dropped.setTarget(player.getUUID());
        }
        player.setData(Equipment.RETURNING, ItemStack.EMPTY);
        player.inventoryMenu.broadcastChanges();
    }
}
