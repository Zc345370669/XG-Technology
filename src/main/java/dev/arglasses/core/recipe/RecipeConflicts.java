package dev.arglasses.core.recipe;

import com.mojang.logging.LogUtils;
import dev.arglasses.ARGlasses;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;

/** 标签绑定后审计有效配方。只读比较可枚举的材料，任何第三方配方均留给原管理器。 */
public final class RecipeConflicts {
    private static final List<ResourceLocation> DEVICES = List.of("left_glasses", "dual_glasses", "recon_bird")
            .stream().map(path -> ResourceLocation.fromNamespaceAndPath(ARGlasses.ID, path)).toList();
    private static final Set<RecipeManager> AUDITED =
            java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());

    private RecipeConflicts() {}

    /** 登录前或数据包重载同步时运行一次。此时标签已更新，服务器线程拥有配方管理器。 */
    public static void sync(OnDatapackSyncEvent event) {
        var server = event.getPlayerList().getServer();
        var manager = server.getRecipeManager();
        if (event.getPlayer() != null && !AUDITED.add(manager)) return;
        AUDITED.add(manager);
        Set<String> pairs = new HashSet<>();
        for (var id : DEVICES) manager.byKey(id).ifPresent(ours -> {
            var packStack = server.getResourceManager().getResourceStack(recipePath(id));
            if (packStack.size() > 1)
                LogUtils.getLogger().info("[ARGlasses] Recipe ID {} overridden by data pack. Sources: {}", id,
                        packStack.stream().map(Resource::sourcePackId).toList());
            if (!(ours.value() instanceof ShapedRecipe shape)) return;
            for (var other : manager.getAllRecipesFor(RecipeType.CRAFTING)) {
                if (ours.id().equals(other.id()) || !other.value().canCraftInDimensions(3, 3)) continue;
                String pair = ours.id().compareTo(other.id()) < 0 ? ours.id() + "|" + other.id() : other.id() + "|" + ours.id();
                if (!pairs.add(pair)) continue;
                boolean conflict = switch (other.value()) {
                    case ShapedRecipe shaped -> overlaps(shape, shaped);
                    case ShapelessRecipe shapeless -> overlaps(shape, shapeless);
                    default -> false;
                };
                if (conflict) LogUtils.getLogger().warn("[ARGlasses] Workbench recipe overlap: {} ({}, output {}) and {} ({}, output {})",
                        ours.id(), source(server, ours.id()), output(server, ours), other.id(),
                        source(server, other.id()), output(server, other));
            }
        });
    }

    private static ResourceLocation recipePath(ResourceLocation id) {
        return id.withPath(path -> "recipe/" + path + ".json");
    }

    private static String source(MinecraftServer server, ResourceLocation id) {
        return server.getResourceManager().getResource(recipePath(id)).map(Resource::sourcePackId).orElse(id.getNamespace());
    }

    private static ResourceLocation output(MinecraftServer server, RecipeHolder<?> holder) {
        return net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(
                holder.value().getResultItem(server.registryAccess()).getItem());
    }

    private static boolean overlaps(ShapedRecipe a, ShapedRecipe b) {
        if (a.getWidth() != b.getWidth() || a.getHeight() != b.getHeight()) return false;
        int width = a.getWidth();
        var left = a.getIngredients();
        var right = b.getIngredients();
        boolean same = true, mirror = true;
        for (int i = 0; i < left.size() && (same || mirror); i++) {
            same &= common(left.get(i), right.get(i));
            mirror &= common(left.get(i), right.get(i / width * width + width - 1 - i % width));
        }
        return same || mirror;
    }

    private static boolean overlaps(ShapedRecipe shape, ShapelessRecipe loose) {
        var occupied = shape.getIngredients().stream().filter(i -> !i.isEmpty()).toList();
        var other = loose.getIngredients();
        if (occupied.size() != other.size() || occupied.size() > 9) return false;
        int[] edges = new int[occupied.size()];
        for (int i = 0; i < edges.length; i++)
            for (int j = 0; j < edges.length; j++)
                if (common(occupied.get(i), other.get(j))) edges[i] |= 1 << j;
        return perfect(edges, 0, 0);
    }

    /** 三个设备的配方至多九格。候选重叠时用一对一匹配验证是否可同时满足。 */
    static boolean perfect(int[] edges, int i, int used) {
        if (i == edges.length) return true;
        for (int available = edges[i] & ~used; available != 0; available &= available - 1)
            if (perfect(edges, i + 1, used | Integer.lowestOneBit(available))) return true;
        return false;
    }

    private static boolean common(Ingredient a, Ingredient b) {
        if (a.isEmpty() || b.isEmpty()) return a.isEmpty() && b.isEmpty();
        for (var stack : a.getItems()) if (a.test(stack) && b.test(stack)) return true;
        for (var stack : b.getItems()) if (a.test(stack) && b.test(stack)) return true;
        return false;
    }
}
