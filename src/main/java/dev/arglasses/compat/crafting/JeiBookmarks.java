package dev.arglasses.compat.crafting;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import mezz.jei.api.ingredients.ITypedIngredient;
import dev.arglasses.ui.ProjectedIngredients.Bookmark;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.world.item.ItemStack;

/**
 * JEI 的公开覆盖层只暴露鼠标下的物品。仅在宿主完整提供列表、工厂和变更通知时桥接。
 * 收藏的增删、去重、顺序和落盘仍由宿主负责，不维护另一份玩家档案。
 */
final class JeiBookmarks {
    private final IJeiRuntime runtime;
    private final Object list, factory;
    private final Method elements, typed, create, toggle;
    private final Class<?> elementType, recipeType;
    private final Method elementBookmark, recipe, category, remove;
    private boolean available = true;
    private volatile int revision;

    static JeiBookmarks bind(IJeiRuntime runtime) {
        try { return new JeiBookmarks(runtime); }
        catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            warn(error);
            return null;
        }
    }

    private static Object field(Object instance, String name) throws ReflectiveOperationException {
        var field = instance.getClass().getDeclaredField(name);
        if (!field.trySetAccessible()) throw new IllegalAccessException(name);
        return field.get(instance);
    }

    private JeiBookmarks(IJeiRuntime runtime) throws ReflectiveOperationException {
        this.runtime=runtime;
        list=field(runtime.getBookmarkOverlay(),"bookmarkList");
        factory=field(list,"bookmarkFactory");
        var loader=list.getClass().getClassLoader();
        elementType=loader.loadClass("mezz.jei.gui.overlay.elements.IElement");
        typed=elementType.getMethod("getTypedIngredient");
        elementBookmark=elementType.getMethod("getBookmark");
        recipeType=loader.loadClass("mezz.jei.gui.bookmarks.RecipeBookmark");
        recipe=recipeType.getMethod("getRecipe");
        category=recipeType.getMethod("getRecipeCategory");
        elements=list.getClass().getMethod("getElements");
        create=factory.getClass().getMethod("create",ITypedIngredient.class);
        var bookmark=loader.loadClass("mezz.jei.gui.bookmarks.IBookmark");
        toggle=list.getClass().getMethod("toggleBookmark",bookmark);
        remove=list.getClass().getMethod("remove",bookmark);
        var listener=loader.loadClass("mezz.jei.gui.overlay.IIngredientGridSource$SourceListChangedListener");
        if (!bookmark.isAssignableFrom(create.getReturnType()) || toggle.getReturnType()!=void.class
                || !List.class.isAssignableFrom(elements.getReturnType())
                || listener.getMethod("onSourceListChanged").getReturnType()!=void.class)
            throw new NoSuchMethodException("JEI bookmark signature");
        var callback=Proxy.newProxyInstance(loader,new Class<?>[]{listener},(proxy,method,args)-> switch(method.getName()) {
            case "onSourceListChanged" -> { revision++; yield null; }
            case "hashCode" -> System.identityHashCode(proxy);
            case "equals" -> proxy==args[0];
            case "toString" -> "XG bookmark invalidation";
            default -> null;
        });
        list.getClass().getMethod("addSourceListChangedListener",listener).invoke(list,callback);
    }

    boolean available() { return available; }
    int revision() { return revision; }

    List<Bookmark> items() {
        if (!available) return List.of();
        try {
            var result = new ArrayList<Bookmark>();
            for (var element : (List<?>) elements.invoke(list)) {
                if (!elementType.isInstance(element)) continue;
                var icon=((ITypedIngredient<?>)typed.invoke(element)).getItemStack();
                var entry=((java.util.Optional<?>)elementBookmark.invoke(element)).orElse(null);
                if (entry==null || icon.isEmpty()) continue;
                boolean isRecipe=recipeType.isInstance(entry);
                result.add(new Bookmark(icon.get(),isRecipe ? ()->open(entry) : null,()->remove(entry)));
            }
            return result;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            disable(error);
            return List.of();
        }
    }

    /** 使用原生收藏的精确配方对象及分类，即使两个配方产物相同也能区分。 */
    @SuppressWarnings("unchecked")
    private void open(Object entry) {
        try {
            var group=(IRecipeCategory<Object>)category.invoke(entry);
            runtime.getRecipesGui().showRecipes(group,List.of(recipe.invoke(entry)),List.of());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) { disable(error); }
    }

    private void remove(Object entry) {
        try {
            remove.invoke(list,entry);
            revision++;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) { disable(error); }
    }

    void toggle(ItemStack item) {
        if (!available) return;
        try {
            var manager=runtime.getIngredientManager();
            var ingredient=manager.createTypedIngredient(mezz.jei.api.constants.VanillaTypes.ITEM_STACK,item.copy(),true);
            if (ingredient.isEmpty()) return;
            Object entry=create.invoke(factory,manager.normalizeTypedIngredient(ingredient.get()));
            if (entry!=null) toggle.invoke(list,entry);
            revision++;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) { disable(error); }
    }

    private void disable(Throwable error) { available=false; revision++; warn(error); }
    private static void warn(Throwable error) {
        com.mojang.logging.LogUtils.getLogger().warn("JEI bookmark projection unavailable, use native bookmarks",error);
    }
}
