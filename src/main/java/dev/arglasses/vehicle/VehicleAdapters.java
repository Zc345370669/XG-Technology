package dev.arglasses.vehicle;

import dev.arglasses.client.TickReadouts;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.BuiltInRegistries;

/** 每个适配器明确声明适用对象，数据异常时原 HUD 继续工作。只读取本地玩家当前座位。 */
public final class VehicleAdapters {
    /** 新的载具只提供可信的当前座位数据。读取失败时返回空值，宿主继续处理输入与画面。 */
    public interface Adapter {
        boolean matches(ResourceLocation type, Entity mount);
        VehicleReading read(LocalPlayer player, Entity mount);
    }
    private static final List<Adapter> BUILTIN=List.of(new DnvVehicleAdapter(),new SuperbVehicleAdapter(), new VanillaMountAdapter());
    private static final CopyOnWriteArrayList<Adapter> EXTENSIONS=new CopyOnWriteArrayList<>();
    private static final TickReadouts<VehicleReading> READINGS = new TickReadouts<>();
    private VehicleAdapters() {}
    public static AutoCloseable register(Adapter adapter) {
        EXTENSIONS.add(java.util.Objects.requireNonNull(adapter));
        return () -> EXTENSIONS.remove(adapter);
    }
    /** 载具仪表和弹道共享当前座位样本，不从旧载具继续取数。 */
    public static VehicleReading read(LocalPlayer player, Entity mount) {
        if (player == null || mount == null || player.getVehicle() != mount || mount.level() != player.level()
                || mount.isRemoved() || !mount.isAlive()) return null;
        return READINGS.read(player.level(), player, player.tickCount, mount, () -> sample(player, mount));
    }

    public static void clearClient() {
        READINGS.clear();
        SuperbVehicleAdapter.clearClient();
    }

    private static VehicleReading sample(LocalPlayer player, Entity mount) {
        var id=BuiltInRegistries.ENTITY_TYPE.getKey(mount.getType());
        try {
            for(var adapter:EXTENSIONS) if(adapter.matches(id,mount)) return adapter.read(player,mount);
            for(var adapter:BUILTIN) if(adapter.matches(id,mount)) return adapter.read(player,mount);
        }catch(RuntimeException|LinkageError failure){ /* 未知第三方能力不能授权取消宿主 HUD。 */ }
        return null;
    }
}
