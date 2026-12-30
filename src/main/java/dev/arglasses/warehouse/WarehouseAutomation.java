package dev.arglasses.warehouse;

import dev.arglasses.core.smart.PlayerTech;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/** 服务器主线程按低频轮转启用的规则。科技只增加单轮预算。 */
public final class WarehouseAutomation {
    private static final int COMBAT_TICKS = 100;
    private static final WeakHashMap<ServerPlayer, Cursor> CURSORS = new WeakHashMap<>();

    private static final class Cursor {
        int deposits;
        int refills;
        int containers;
    }

    private WarehouseAutomation() {}

    static int budget(int level, int base) {
        return base + 2 * Math.clamp(level, 0, 5);
    }

    static int serviceInterval(int base, int level) {
        return Math.max(20,base - 20*(Math.clamp(level,0,5)/2));
    }

    private static boolean recent(int now, int tick) {
        return tick > 0 && now >= tick && now - tick <= COMBAT_TICKS;
    }

    public static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.tickCount % 20 != 0
                || !WarehouseService.operational(player) || !player.containerMenu.getCarried().isEmpty()) return;
        var settings = WarehouseSettings.of(player).player(player.getUUID());
        if (!settings.autoDeposit() && !settings.autoRefill() && !settings.autoSort()) return;
        int tick = player.tickCount;
        if (settings.combatPause() && (recent(tick, player.getLastHurtByMobTimestamp())
                || recent(tick, player.getLastHurtMobTimestamp()))) return;
        if (!WarehouseService.logisticsPowered(player, settings.logistics)) return;
        var cursor = CURSORS.computeIfAbsent(player, unused -> new Cursor());
        int level = PlayerTech.level(player, PlayerTech.Module.STORAGE);
        if (tick % serviceInterval(100,level) == 0) {
            if (settings.autoDeposit()) {
                int budget = budget(level, 5);
                WarehouseService.autoDeposit(player, settings, cursor.deposits, budget);
                cursor.deposits = (cursor.deposits + budget) % 27;
            }
            if (settings.autoSort()) {
                int budget = 1 + Math.clamp(level, 0, 5) / 2;
                WarehouseService.autoSort(player, settings, cursor.containers, budget);
                cursor.containers = (cursor.containers + budget) & Integer.MAX_VALUE;
            }
        }
        if (settings.autoRefill() && tick % serviceInterval(40,level) == 0) {
            var rules = settings.rules();
            if (rules.isEmpty()) return;
            int limit = Math.min(rules.size(), budget(level, 4));
            for (int i = 0; i < limit; i++)
                WarehouseService.autoRefill(player, settings, rules.get((cursor.refills + i) % rules.size()));
            cursor.refills = (cursor.refills + limit) % rules.size();
        }
    }
}
