package dev.arglasses.arsenal;

import dev.arglasses.arsenal.game.*;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.ModList;
import java.util.*;
import com.mojang.logging.LogUtils;

/** 仅合并观察端已解析的模型标识与服务器原生能力的交集。按请求构建，不在渲染循环中探测。 */
final class ProjectionPool {
    private static final Set<String> warned=new HashSet<>();
    private ProjectionPool() {}

    static List<ArsenalPlan.Content> available(Set<ResourceLocation> visible,int mask) {
        var result=new LinkedHashMap<ResourceLocation,ArsenalPlan.Content>();
        var mods=ModList.get();
        for(String mod:List.of("tacz","superbwarfare")) {
            if(!mods.isLoaded(mod)) continue;
            try {
                ProjectionAdapter adapter=mod.equals("tacz")?TaczProjection.INSTANCE:SuperbProjection.INSTANCE;
                var entries=adapter.catalog(visible);
                String version=mods.getModContainerById(mod).orElseThrow().getModInfo().getVersion().toString();
                for(var item:entries) {
                    if(!visible.contains(item.id()) || (mask & item.type().bit)==0) continue;
                    if(item.type()==ArsenalPlan.Type.AIR && ArsenalPlan.motion(item.id(),item.type())==ArsenalPlan.Motion.STATIONARY) continue;
                    if(result.putIfAbsent(item.id(),item)==null && Boolean.getBoolean("arglasses.arsenalFieldQa"))
                        LogUtils.getLogger().info("CP3 pool mod={} version={} id={} group={} motion={} adapter={} model=client-reported native=accepted",
                            mod,version,item.id(),item.group(),ArsenalPlan.motion(item.id(),item.type()),adapter.getClass().getSimpleName());
                }
            } catch(RuntimeException|LinkageError e) {
                if(warned.add(mod)) LogUtils.getLogger().warn("Projection provider unavailable: {}",mod,e);
            }
        }
        return List.copyOf(result.values());
    }
}
