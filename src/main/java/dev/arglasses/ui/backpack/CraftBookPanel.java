package dev.arglasses.ui.backpack;

import dev.arglasses.craft.CraftInventory;
import dev.arglasses.craft.HoloCraftNetwork;
import dev.arglasses.craft.HoloCraftNetwork.Action;
import dev.arglasses.storage.BackpackMenu;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import org.lwjgl.glfw.GLFW;

/** 可折叠配方目录。搜索及筛选只走事件路径，库存统计以服务端菜单回复为准。 */
public final class CraftBookPanel {
    private enum Filter { ALL, CRAFTABLE, BLOCKS, TOOLS, FAVORITES, RECENT }
    private record Entry(RecipeHolder<CraftingRecipe> recipe, ItemStack result, String text, Filter group) {}
    private static final int TOP = 45, ROW = 19, FOOT = 89;
    private final BackpackMenu menu;
    private List<ResourceLocation> favorites = List.of(), recent = List.of();
    private List<Entry> index = List.of(), visible = List.of();
    private EditBox search;
    private Filter filter = Filter.ALL;
    private Entry selected;
    private HoloCraftNetwork.Reply reply;
    private CraftInventory.Status message;
    private int crafted, seenInventory, refreshDelay;
    private int x, y, width, height, rows, scroll, count = 1;
    private boolean open, dirty = true;
    private long feedback;
    private Minecraft client;

    public CraftBookPanel(BackpackMenu menu) { this.menu = menu; }

    public boolean available() { return (menu.flags() & 1) != 0; }

    public void setup(Minecraft mc, int screenWidth, int screenHeight) {
        client = mc;
        String previous = search == null ? "" : search.getValue();
        width = Math.max(164, Math.min(244, screenWidth / 2 + 5));
        height = Math.max(159, Math.min(266, screenHeight - 26));
        x = 7;
        y = Math.max(19, (screenHeight - height) / 2);
        rows = Math.max(1, (height - TOP - FOOT) / ROW);
        search = new EditBox(mc.font, x + 6, y + 24, width - 12, 16, text("search"));
        search.setMaxLength(64);
        search.setHint(text("search"));
        search.setValue(previous);
        search.setResponder(value -> { scroll = 0; filter(); });
    }

    public boolean open() { return open; }

    public void toggle() {
        open = !open;
        search.setFocused(open);
        if (open) updateIndex();
    }

    public void show(boolean focus) {
        show(focus, "ALL");
    }

    public void show(boolean focus, String mode) {
        if (!open) toggle();
        filter = Filter.valueOf(mode);
        filter();
        search.setFocused(focus);
    }

    public void recipesUpdated() { dirty = true; }

    private void updateIndex() {
        if (!dirty || client.level == null || client.player == null) return;
        dirty = false;
        var next = new ArrayList<Entry>();
        for (var holder : client.level.getRecipeManager().getAllRecipesFor(RecipeType.CRAFTING)) {
            var recipe = holder.value();
            if (!recipe.canCraftInDimensions(menu.getGridWidth(), menu.getGridHeight())
                    || !recipe.isSpecial() && !client.player.getRecipeBook().contains(holder)) continue;
            var result = recipe.getResultItem(client.level.registryAccess());
            if (result.isEmpty()) continue;
            var group = result.getItem() instanceof BlockItem ? Filter.BLOCKS
                    : result.isDamageableItem() || result.is(ItemTags.SWORDS) ? Filter.TOOLS : Filter.ALL;
            var label = result.getHoverName().getString() + " " + holder.id() + " " + result.getDescriptionId();
            next.add(new Entry(holder, result, label.toLowerCase(Locale.ROOT), group));
        }
        next.sort(java.util.Comparator.comparing(entry -> entry.result.getHoverName().getString(), String.CASE_INSENSITIVE_ORDER));
        index = List.copyOf(next);
        if (selected != null) {
            var id = selected.recipe.id();
            selected = index.stream().filter(row -> row.recipe.id().equals(id)).findFirst().orElse(null);
        }
        filter();
    }

    private void filter() {
        if (search == null) return;
        String query = search.getValue().strip().toLowerCase(Locale.ROOT);
        var counts = filter == Filter.CRAFTABLE ? CraftClient.supply(menu) : null;
        visible = index.stream().filter(entry -> entry.text.contains(query) && switch (filter) {
            case ALL -> true;
            case CRAFTABLE -> CraftClient.canFill(menu, entry.recipe.value(), counts);
            case BLOCKS, TOOLS -> entry.group == filter;
            case FAVORITES -> favorites.contains(entry.recipe.id());
            case RECENT -> recent.contains(entry.recipe.id());
        }).toList();
        if (filter == Filter.RECENT) visible = visible.stream()
                .sorted(java.util.Comparator.comparingInt(entry -> recent.indexOf(entry.recipe.id()))).toList();
        scroll = Math.clamp(scroll, 0, Math.max(0, visible.size() - rows));
    }

    public void tick() {
        if (!open) return;
        updateIndex();
        if (menu.getStateId() != seenInventory) {
            seenInventory = menu.getStateId();
            refreshDelay = 2;
            if (filter == Filter.CRAFTABLE) filter();
        }
        if (refreshDelay > 0 && --refreshDelay == 0 && selected != null) send(Action.INSPECT, selected.recipe.id(), 1);
    }

    public void receive(HoloCraftNetwork.Reply newState) {
        if (newState.menu() != menu.containerId || newState.session() != menu.session()) return;
        boolean locksChanged = !menu.craftLocks().equals(newState.locks());
        menu.craftLocks(newState.locks());
        if (locksChanged) {
            refreshDelay = 2;
            if (filter == Filter.CRAFTABLE) filter();
        }
        if (!favorites.equals(newState.favorites()) || !recent.equals(newState.recent())) {
            favorites = newState.favorites();
            recent = newState.recent();
            filter();
        }
        if (newState.action() == Action.CLEAR) {
            message = newState.availability().status();
            feedback = net.minecraft.Util.getMillis();
        }
        if (selected == null || !selected.recipe.id().equals(newState.recipe()) || newState.action() == Action.FAVORITE) return;
        reply = newState;
        if (newState.action() == Action.BATCH || newState.action() == Action.FILL) {
            message = newState.availability().status();
            feedback = net.minecraft.Util.getMillis();
            crafted = newState.crafted();
        }
    }

    public boolean flash() { return net.minecraft.Util.getMillis() - feedback < 580; }

    public void acknowledge() { send(Action.ACK, HoloCraftNetwork.NONE, 1); }

    public void clear() { send(Action.CLEAR, HoloCraftNetwork.NONE, 1); }

    public boolean accepts(double px, double py) { return open && px >= x && px < x + width && py >= y && py < y + height; }

    public boolean click(double px, double py, int button, boolean shift) {
        if (!accepts(px, py)) return false;
        if (search.isMouseOver(px, py)) {
            search.setFocused(true);
            return search.mouseClicked(px, py, button);
        }
        search.setFocused(false);
        int lx = (int)px - x, ly = (int)py - y;
        if (ly < 22) {
            if (lx > width - 23) toggle();
            else if (lx > width - 100) {
                var filters = Filter.values();
                filter = filters[(filter.ordinal() + 1) % filters.length];
                scroll = 0;
                filter();
            }
            return true;
        }
        if (ly >= TOP && ly < TOP + rows * ROW) {
            int row = scroll + (ly - TOP) / ROW;
            if (row < visible.size()) {
                selected = visible.get(row);
                reply = null;
                message = null;
                crafted = 0;
                send(button == 0 && (menu.flags() & 2) != 0 ? Action.FILL : Action.INSPECT, selected.recipe.id(), shift ? 64 : 1);
            }
            return true;
        }
        int bottom = height - 22;
        if (ly >= bottom && button == 0) {
            if (lx < 19) count = Math.max(1, count - 1);
            else if (lx < 45) count = Math.min(menu.batchLimit(), count + 1);
            else if (lx < 82) count = reply == null ? menu.batchLimit() : Math.clamp(reply.availability().possible(), 1, menu.batchLimit());
            else if (lx >= width - 32) clear();
            else if (selected != null && (menu.flags() & 4) != 0) send(Action.BATCH, selected.recipe.id(), count);
        } else if (selected != null && button == 0 && ly >= height - FOOT && ly < height - FOOT + 15
                && lx > width - 25 && (menu.flags() & 8) != 0) {
            var id = selected.recipe.id();
            send(Action.FAVORITE, id, favorites.contains(id) ? 0 : 1);
        }
        return true;
    }

    public boolean scroll(double px, double py, double direction) {
        if (!accepts(px, py)) return false;
        scroll = Math.clamp(scroll - (int)Math.signum(direction), 0, Math.max(0, visible.size() - rows));
        return true;
    }

    public boolean key(int key, int scan, int mods) {
        if (!open) return false;
        if (key == GLFW.GLFW_KEY_ESCAPE) { toggle(); return true; }
        if (search.isFocused()) { search.keyPressed(key, scan, mods); return true; }
        return false;
    }

    public boolean type(char ch, int mods) { return open && search.isFocused() && search.charTyped(ch, mods); }

    private void send(Action action, ResourceLocation recipe, int amount) {
        CraftClient.request(menu, action, recipe, amount);
    }

    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        if (!open) return;
        var f = client.font;
        g.fill(x, y, x + width, y + height, 0xed071d2a);
        g.renderOutline(x, y, width, height, 0xc65ceafc);
        g.fill(x + 1, y + 1, x + width - 1, y + 19, 0x88446c79);
        g.drawString(f, "XG HoloCraft · " + menu.getGridWidth() + "×" + menu.getGridHeight(), x + 6, y + 6, 0xffbdfaee);
        button(g, text("filter." + filter.name().toLowerCase(Locale.ROOT)), width - 96, 3, 72);
        button(g, Component.literal("×"), width - 20, 3, 15);
        search.render(g, mouseX, mouseY, partial);
        for (int r = 0; r < rows && scroll + r < visible.size(); r++) {
            var entry = visible.get(scroll + r);
            int yy = y + TOP + r * ROW;
            boolean hovered = mouseX >= x + 4 && mouseX < x + width - 4 && mouseY >= yy && mouseY < yy + ROW;
            if (entry == selected || hovered) g.fill(x + 4, yy, x + width - 4, yy + ROW - 1, 0x6e4799a5);
            g.renderItem(entry.result, x + 6, yy + 1);
            g.drawString(f, f.plainSubstrByWidth(entry.result.getHoverName().getString(), width - 51), x + 27, yy + 5, 0xffd1f6ff);
            if (favorites.contains(entry.recipe.id())) g.drawString(f, "*", x + width - 16, yy + 5, 0xffffd884, false);
        }
        if (visible.isEmpty()) g.drawString(f, text("empty"), x + 7, y + TOP + 2, 0xff91b8c5);
        if (selected != null) details(g);
        int bottom = height - 19;
        button(g, Component.literal("−"), 4, bottom, 14);
        button(g, Component.literal(count + "+"), 20, bottom, 24);
        button(g, text("max"), 46, bottom, 33);
        button(g, text("batch"), 81, bottom, width - 116);
        button(g, text("clear"), width - 33, bottom, 29);
    }

    private void details(GuiGraphics g) {
        var f = client.font;
        int top = y + height - FOOT;
        g.fill(x + 4, top - 3, x + width - 4, top - 2, 0x8854a6b8);
        g.drawString(f, f.plainSubstrByWidth(selected.result.getHoverName().getString(), width - 30),
                x + 7, top, 0xffffffff);
        button(g, Component.literal(favorites.contains(selected.recipe.id()) ? "*" : "+"), width - 21, height - FOOT - 2, 15);
        var ingredients = CraftInventory.pattern(selected.recipe.value(), menu.getGridWidth());
        int first = 0;
        for (var position : ingredients) {
            var alternatives = position.ingredient().getItems();
            if (alternatives.length == 0) continue;
            int item = (int)((net.minecraft.Util.getMillis() / 1100) % alternatives.length);
            g.renderItem(alternatives[item], x + 7 + first++ * 17, top + 12);
        }
        if (reply == null) return;
        var a = reply.availability();
        int color = a.status() == CraftInventory.Status.READY ? 0xff9ee5db : 0xffff9294;
        var status = message == null ? a.status() : message;
        g.drawString(f, status == CraftInventory.Status.READY
                ? text("amount", a.possible(), selected.result.getCount()) : text(status.name().toLowerCase(Locale.ROOT), a.missing()),
                x + 7, top + 33, color);
        g.drawString(f, text("sources4", a.main(), a.extra(), a.grid(), a.warehouse()), x + 7, top + 45, 0xffa3d6e2);
        if (crafted > 0) g.drawString(f, text("made", crafted), x + 7, top + 57, 0xff7affd3);
    }

    private void button(GuiGraphics g, Component value, int lx, int ly, int size) {
        int xx = x + lx, yy = y + ly;
        g.fill(xx, yy, xx + size, yy + 14, 0x4e548ea0);
        String fit = client.font.plainSubstrByWidth(value.getString(), size - 2);
        g.drawCenteredString(client.font, fit, xx + size / 2, yy + 3, 0xffd4f7ff);
    }

    public static Component text(String key, Object... values) { return Component.translatable("holocraft.arglasses." + key, values); }
}
