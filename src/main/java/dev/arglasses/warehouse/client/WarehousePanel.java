package dev.arglasses.warehouse.client;

import dev.arglasses.warehouse.WarehouseNetwork;
import dev.arglasses.warehouse.WarehouseText;
import dev.arglasses.warehouse.WarehouseNetwork.Action;
import dev.arglasses.warehouse.WarehouseNetwork.Candidate;
import dev.arglasses.warehouse.WarehouseNetwork.ContainerInfo;
import dev.arglasses.warehouse.WarehouseNetwork.ItemInfo;
import dev.arglasses.warehouse.WarehouseNetwork.Link;
import dev.arglasses.warehouse.WarehouseNetwork.NetworkInfo;
import dev.arglasses.warehouse.WarehouseNetwork.Request;
import dev.arglasses.warehouse.WarehouseNetwork.Snapshot;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/**
 * 独立全息背包内的 XG Storage 标签页。
 *
 * <p>本类只绘制服务端快照并发送意图，不缓存可扣除库存。所有格子、网络树、
 * 搜索和数量显示均使用同一套吸附到三维平面的命中坐标。</p>
 */
public final class WarehousePanel {
    private static final int COLUMNS = 9;
    private static final int ROWS = 6;
    private static final int CELL = 18;
    public enum Page { STOCK, NETWORK, AUTOMATION }
    private Snapshot snapshot;
    private Page page=Page.STOCK;
    private String form="";
    private boolean formFocused;
    private int networkOffset, ruleOffset, memberOffset;
    private boolean showMembers;
    private boolean ready;
    private boolean open;
    private String query = "";
    private boolean searchFocused;
    private int scroll;
    private int selectedNetwork = -1;
    private int selectedItem = -1;
    private final java.util.Set<String> batchTargets = new java.util.LinkedHashSet<>();
    // 逻辑画布小于原整屏布局，外部统一做投影及鼠标反变换。
    public static final int WIDTH = 306, HEIGHT = 240;
    private static final int left = 0, top = 0, panelWidth = WIDTH, panelHeight = HEIGHT;
    private long lastRefresh;
    private Component notice = Component.empty();
    private boolean showHistory;

    public boolean open() { return open; }
    public Page page() { return page; }

    public void show() { show(Page.STOCK); }

    public void show(Page next) {
        if (page != next) showMembers = false;
        page=next;
        open=true;
        searchFocused=formFocused=false;
        if (!ready) {
            ready=true;
            request(new Request(Action.OPEN,selectedId(),0,ItemStack.EMPTY,0,""));
        }
    }

    public void hide() {
        open=false;
        searchFocused=formFocused=false;
    }

    public void close() {
        hide();
        ready=false;
        snapshot=null;
    }

    public void receive(Snapshot state) {
        if (!ready) return;
        snapshot = state;
        notice = state.message();
        selectedNetwork = -1;
        if (!state.selected().isEmpty()) {
            for (int i = 0; i < state.networks().size(); i++) {
                if (state.networks().get(i).id().equals(state.selected())) {
                    selectedNetwork = i;
                    break;
                }
            }
        }
        clampScroll();
    }

    public static void dispatch(Snapshot state) {
        if (Minecraft.getInstance().screen instanceof dev.arglasses.ui.BackpackScreen screen)
            screen.warehouse().receive(state);
        else if (Minecraft.getInstance().player!=null && !state.message().getString().isEmpty())
            Minecraft.getInstance().player.displayClientMessage(state.message(),true);
    }

    /** 指令转盘的“绑定当前容器”入口，不新增默认快捷键。 */
    public static void bindLooked(Minecraft mc) {
        if (mc.player == null) return;
        var hit = mc.player.pick(8, 0, false);
        if (hit instanceof net.minecraft.world.phys.BlockHitResult block
                && hit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK) {
            send(new Request(Action.BIND, "", block.getBlockPos().asLong(),
                    ItemStack.EMPTY, 0, ""));
        } else if (mc.player != null) {
            mc.player.displayClientMessage(Component.translatable("storage.arglasses.message.no_target"), true);
        }
    }

    public static void bindAt(net.minecraft.core.BlockPos pos) {
        send(new Request(Action.BIND,"",pos.asLong(),ItemStack.EMPTY,0,""));
    }

    public static void scan(Minecraft mc) {
        send(new Request(Action.SCAN, "", 0, ItemStack.EMPTY, 0, ""));
    }

    public static void quickDeposit(Minecraft mc) {
        send(new Request(Action.DEPOSIT_ALL, "", 0, ItemStack.EMPTY, 0, ""));
    }

    public String selectedId() {
        if (snapshot != null && selectedNetwork >= 0 && selectedNetwork < snapshot.networks().size())
            return snapshot.networks().get(selectedNetwork).id();
        return "";
    }

    private static net.minecraft.client.multiplayer.ClientPacketListener connection;
    private static net.minecraft.client.multiplayer.ClientLevel dimension;
    private static int menu = -1;
    private static long sequence, lastOpen;

    private static void send(Request request) { send(request, false); }

    /** 本地实机夹具重复发送同一真实载荷，正常界面始终发送一次。 */
    public void replayWithdrawalInCapture(ItemStack stack, int amount) {
        if (Boolean.getBoolean("arglasses.capture") && Boolean.getBoolean("arglasses.warehouseQa"))
            send(new Request(Action.WITHDRAW, selectedId(), 0, stack, amount, ""), true);
    }

    private static void send(Request request, boolean replay) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.getConnection() == null) return;
        long now = net.minecraft.Util.getMillis();
        if (mc.getConnection()!=connection) { connection=mc.getConnection(); sequence=0; menu=-1; }
        int current = mc.player.containerMenu.containerId;
        if (current != menu || mc.level != dimension || now-lastOpen > 18000) {
            menu=current;
            dimension=mc.level;
            lastOpen=now;
            if (request.action()!=Action.OPEN)
                PacketDistributor.sendToServer(new Request(Action.OPEN,request.network(),0,ItemStack.EMPTY,0,"").envelope(++sequence,menu));
        }
        Request payload = request.envelope(++sequence, menu);
        PacketDistributor.sendToServer(payload);
        if (replay) PacketDistributor.sendToServer(payload);
    }

    private void request(Request request) { send(request); }

    public dev.arglasses.projection.HudStyle.Part skin() {
        return switch (page) {
            case STOCK -> dev.arglasses.projection.HudStyle.Part.STORAGE;
            case NETWORK -> dev.arglasses.projection.HudStyle.Part.NETWORK;
            case AUTOMATION -> dev.arglasses.projection.HudStyle.Part.AUTOMATION;
        };
    }

    /** 在背包面内绘制一个局部仓储页。调用方保证所有绘制与点击共用平面。 */
    public void renderLocal(GuiGraphics g, int mouseX, int mouseY, Component craftSource) {
        if (!open) return;
        var font = Minecraft.getInstance().font;
        for (var candidate : Page.values()) {
            int x = 5 + candidate.ordinal() * 40;
            g.fill(x, 1, x + 38, 14, candidate == page ? 0xa0256174 : 0x77214652);
            String name = pageText("nav_" + candidate.name().toLowerCase(Locale.ROOT)).getString();
            g.drawCenteredString(font, trim(font, name, 34), x + 19, 3, 0xffdcf8ff);
        }
        g.fill(130, 1, WIDTH - 5, 14, supplyAt(mouseX, mouseY) ? 0xb8305f73 : 0x77214652);
        g.drawString(font, trim(font, craftSource.getString(), WIDTH - 145), 134, 3, 0xffa9e5ee, false);
        if (snapshot == null) {
            g.drawCenteredString(font, Component.translatable("storage.arglasses.loading"),
                    left + panelWidth / 2, top + panelHeight / 2, 0xff9bdcea);
            return;
        }
        if (page != Page.STOCK) {
            drawManagement(g,mouseX,mouseY);
            return;
        }
        int treeX = left + 8, treeY = top + 30, treeW = 112;
        g.drawString(font, Component.translatable("storage.arglasses.networks"), treeX, treeY - 12,
                0xff7fd2e6, false);
        drawNetworkRow(g, mouseX, mouseY, treeX, treeY, treeW, -1,
                Component.translatable("storage.arglasses.all"),
                snapshot.networks().stream().mapToInt(NetworkInfo::containers).sum(),
                snapshot.networks().stream().mapToInt(NetworkInfo::online).sum());
        int row = 1;
        for (int i = 0; i < snapshot.networks().size() && row < 8; i++) {
            var network = snapshot.networks().get(i);
            drawNetworkRow(g, mouseX, mouseY, treeX, treeY + row * 19, treeW, i,
                    WarehouseText.label(network.name()), network.containers(), network.online());
            row++;
        }
        int actionY = top + panelHeight - 63;
        button(g, mouseX, mouseY, treeX, actionY + 17, 52, 14, "storage.arglasses.deposit", 2);
        button(g, mouseX, mouseY, treeX + 56, actionY + 17, 52, 14, "storage.arglasses.collapse", 3);
        button(g, mouseX, mouseY, treeX, actionY + 34, 52, 14, "storage.arglasses.history", 4);

        int gridX = left + 130, gridY = top + 44, gridW = COLUMNS * CELL, gridH = ROWS * CELL;
        var items = visibleItems();
        if (showHistory) drawHistory(g, gridX, gridY, gridW);
        int visible = COLUMNS * ROWS;
        int maxScroll = Math.max(0, items.size() - visible);
        if (scroll > maxScroll) scroll = maxScroll;
        for (int i = 0; i < visible && !showHistory; i++) {
            int index = i + scroll;
            int cx = gridX + (i % COLUMNS) * CELL, cy = gridY + (i / COLUMNS) * CELL;
            boolean hover = inside(mouseX, mouseY, cx, cy, CELL - 2, CELL - 2);
            g.fill(cx, cy, cx + CELL - 2, cy + CELL - 2, hover ? 0x663c9bb5 : 0x44112735);
            g.fill(cx, cy + CELL - 3, cx + CELL - 2, cy + CELL - 2,
                    index == selectedItem ? 0xff9df5ff : 0x663b7e92);
            if (index >= items.size()) continue;
            var info = items.get(index);
            var stack = info.stack().copyWithCount(1);
            g.renderItem(stack, cx + 1, cy + 1);
            String count = compact(info.count());
            g.drawString(font, count, cx + CELL - 2 - font.width(count), cy + 8, 0xffe5fdff, true);
        }
        g.fill(gridX - 2, gridY - 2, gridX + gridW + 2, gridY - 1, 0xb52b7990);
        g.fill(gridX - 2, gridY + gridH, gridX + gridW + 2, gridY + gridH + 1, 0xb52b7990);
        if (maxScroll > 0) {
            int track = gridH - 4, grip = Math.max(10, track * visible / Math.max(visible, items.size()));
            int pos = gridY + 2 + (track - grip) * scroll / maxScroll;
            g.fill(gridX + gridW + 5, gridY + 2, gridX + gridW + 7, gridY + 2 + track, 0x44245d70);
            g.fill(gridX + gridW + 4, pos, gridX + gridW + 8, pos + grip, 0xff65d7ea);
        }
        g.drawString(font, trim(font, (selectedId().isEmpty() ? Component.translatable("storage.arglasses.all")
                : WarehouseText.label(selectedName())).getString(), gridW), gridX, top + 31, 0xffd6fbff, false);
        String search = query.isEmpty() ? Component.translatable("storage.arglasses.search").getString() : query;
        int searchColor = searchFocused ? 0xffffef9f : 0xff7eb7c8;
        g.fill(gridX, top + 15, gridX + gridW, top + 29, 0x99122632);
        g.drawString(font, trim(font, search, gridW - 8), gridX + 4, top + 19, searchColor, false);
        var player = Minecraft.getInstance().player;
        int transferY = gridY + gridH + 7;
        if (player != null && transferY + 16 < top + panelHeight - 32) {
            for (int slot = 0; slot < 9; ++slot) {
                int x = gridX + slot * CELL;
                g.fill(x,transferY,x+16,transferY+16,0x77192d3a);
                g.renderItem(player.getInventory().getItem(slot),x,transferY);
            }
        }
        int total = items.stream().mapToInt(ItemInfo::count).sum();
        String stats = Component.translatable("storage.arglasses.stats", items.size(), total,
                snapshot.containersOnline(), snapshot.containersTotal(), snapshot.used(), snapshot.slots()).getString();
        g.drawString(font, trim(font, stats, WIDTH - gridX - 5), gridX, top + panelHeight - 34, 0xff9de8f4, false);
        String link = notice.getString().isEmpty() ? selectedDetail() : notice.getString();
        if (!showHistory && inside(mouseX, mouseY, gridX, gridY, gridW, gridH)) {
            int index = scroll + (mouseY - gridY) / CELL * COLUMNS + (mouseX - gridX) / CELL;
            if (index < items.size()) {
                var item = items.get(index);
                link = item.stack().getHoverName().getString() + " · " + item.count();
            }
        }
        g.drawString(font, trim(font, link, panelWidth - 145), left + 128, top + panelHeight - 19, 0xffffd98b, false);
    }

    private void drawHistory(GuiGraphics g, int x, int y, int width) {
        var font = Minecraft.getInstance().font;
        g.drawString(font, Component.translatable("storage.arglasses.history.title"), x, y - 12, 0xff8feaff, false);
        var history = snapshot.history();
        if (history.isEmpty()) {
            g.drawString(font, Component.translatable("storage.arglasses.history.empty"), x, y + 4, 0xff6f9dad, false);
            return;
        }
        for (int i = 0; i < history.size() && i < 9; i++) {
            int lineY = y + i * 15;
            g.fill(x, lineY, x + width, lineY + 13, (i & 1) == 0 ? 0x44112735 : 0x33101f2a);
            g.drawString(font, trim(font, history.get(i).getString(), width - 4), x + 2, lineY + 3, 0xffc5eef7, false);
        }
    }

    private void drawCandidates(GuiGraphics g, int mouseX, int mouseY, int x, int y, int width) {
        if (snapshot == null || snapshot.candidates().isEmpty()) return;
        var font = Minecraft.getInstance().font;
        g.drawString(font, Component.translatable("storage.arglasses.candidate"), x, y, 0xffffd98b, false);
        int row = y + 12;
        for (int i = 0; i < snapshot.candidates().size() && i < 3; i++, row += 14) {
            var candidate = snapshot.candidates().get(i);
            boolean hover = inside(mouseX, mouseY, x, row, width, 13);
            g.fill(x, row, x + width, row + 13, hover ? 0x773c9bb5 : 0x4420333f);
            String prefix = candidate.bound() ? "✓ " : "+ ";
            g.drawString(font, trim(font, prefix + WarehouseText.label(candidate.name()).getString() + " " + candidate.distance() + "m", width - 4),
                    x + 2, row + 3, candidate.bound() ? 0xff8ff0c0 : 0xffc9f4ff, false);
        }
    }

    private void drawNetworkRow(GuiGraphics g, int mouseX, int mouseY, int x, int y, int width, int index,
                                Component name, int containers, int online) {
        boolean hover = inside(mouseX, mouseY, x, y, width, 17);
        boolean selected = index == selectedNetwork;
        g.fill(x, y, x + width, y + 17, selected ? 0x884cc4dc : hover ? 0x55307d93 : 0x3311222d);
        g.fill(x, y + 17, x + width, y + 18, selected ? 0xff8ff3ff : 0x55357689);
        g.drawString(Minecraft.getInstance().font, trim(Minecraft.getInstance().font, name.getString(), width - 34),
                x + 3, y + 4, selected ? 0xffffffff : 0xffb7e8f3, false);
        String counts = online + "/" + containers;
        g.drawString(Minecraft.getInstance().font, counts, x + width - Minecraft.getInstance().font.width(counts) - 4, y + 4,
                online > 0 ? 0xff74f0c2 : 0xff9aa9b0, false);
    }

    private void button(GuiGraphics g, int mouseX, int mouseY, int x, int y, int w, int h, String key, int id) {
        boolean hover = inside(mouseX, mouseY, x, y, w, h);
        g.fill(x, y, x + w, y + h, hover ? 0xaa2a7d96 : 0x77204c5e);
        g.fill(x, y + h - 1, x + w, y + h, 0xff4fc8df);
        var font = Minecraft.getInstance().font;
        String label = trim(font, Component.translatable(key).getString(), w - 4);
        g.drawCenteredString(font, label, x + w / 2, y + 3, hover ? 0xffffffff : 0xffb8edf6);
    }

    private List<ItemInfo> visibleItems() {
        if (snapshot == null) return List.of();
        String needle = query.strip().toLowerCase(Locale.ROOT);
        if (needle.isEmpty()) return snapshot.items();
        var result = new ArrayList<ItemInfo>();
        for (var item : snapshot.items()) {
            if (item.stack().getHoverName().getString().toLowerCase(Locale.ROOT).contains(needle))
                result.add(item);
        }
        return result;
    }

    private int totalContainers() {
        return snapshot == null ? 0 : snapshot.containersTotal();
    }

    public String selectedName() {
        if (snapshot == null || selectedNetwork < 0 || selectedNetwork >= snapshot.networks().size()) return "";
        return snapshot.networks().get(selectedNetwork).name();
    }

    private String selectedDetail() {
        if (snapshot == null) return "";
        if (selectedItem >= 0 && selectedItem < visibleItems().size()) {
            var info = visibleItems().get(selectedItem);
            if (!info.sources().isEmpty()) {
                var source = info.sources().getFirst();
                return info.stack().getHoverName().getString() + " · " + info.count() + " · " + snapshot.networks().stream().filter(network -> network.id().equals(source.network()))
                        .map(network -> WarehouseText.label(network.name()).getString()).findFirst().orElse("")
                        + " · " + source.distance() + "m · " + WarehouseText.link(source.link()).getString();
            }
        }
        return Component.translatable("storage.arglasses.containers_online",snapshot.containersTotal(),snapshot.containersOnline()).getString();
    }

    private void clampScroll() {
        if (snapshot == null) { scroll = 0; return; }
        int max = Math.max(0, visibleItems().size() - ROWS * COLUMNS);
        scroll = Math.clamp(scroll, 0, max);
    }

    public void blur() { searchFocused = formFocused = false; }

    public boolean supplyAt(double x, double y) { return inside(x, y, 130, 1, WIDTH - 135, 13); }

    public boolean mouseClicked(double x, double y, int button) {
        if (!open) return false;
        if (button == 0 && inside(x, y, 5, 1, 120, 13)) {
            show(Page.values()[(int)(x - 5) / 40]);
            return true;
        }
        if (snapshot == null) return true;
        if (page != Page.STOCK) return clickManagement(x,y,button);
        int treeX = left + 8, treeY = top + 30, treeW = 112;
        if (inside(x, y, treeX, treeY, treeW, 17)) {
            selectedNetwork = -1;
            selectedItem = -1;
            scroll = 0;
            request(new Request(Action.OPEN, "", 0, ItemStack.EMPTY, 0, ""));
            return true;
        }
        for (int i = 0; i < snapshot.networks().size() && i < 7; i++) {
            if (inside(x, y, treeX, treeY + (i + 1) * 19, treeW, 17)) {
                selectedNetwork = i;
                selectedItem = -1;
                scroll = 0;
                request(new Request(Action.OPEN, snapshot.networks().get(i).id(), 0, ItemStack.EMPTY, 0, ""));
                return true;
            }
        }
        int actionY = top + panelHeight - 63;
        if (inside(x, y, treeX, actionY + 17, 52, 14)) {
            request(new Request(Action.DEPOSIT_ALL, selectedId(), 0, ItemStack.EMPTY, 0, ""));
            return true;
        }
        if (inside(x, y, treeX + 56, actionY + 17, 52, 14)) {
            hide();
            return true;
        }
        if (inside(x, y, treeX, actionY + 34, 52, 14)) {
            showHistory = !showHistory;
            return true;
        }
        int gridX = left + 130, gridY = top + 44;
        int transferY=gridY+ROWS*CELL+7;
        if (transferY+16<top+panelHeight-32 && inside(x,y,gridX,transferY,COLUMNS*CELL,16)) {
            var player=Minecraft.getInstance().player;
            if (player != null && (button==0 || button==1)) {
                var stack=player.getInventory().getItem((int)(x-gridX)/CELL);
                if (!stack.isEmpty()) request(new Request(Action.DEPOSIT,selectedId(),0,stack,button==1?1:stack.getCount(),""));
            }
            return true;
        }
        if (inside(x, y, gridX, top + 15, COLUMNS * CELL, 14)) {
            searchFocused = true;
            return true;
        }
        if (showHistory) return true;
        if (inside(x, y, gridX, gridY, COLUMNS * CELL, ROWS * CELL)) {
            int cx = (int)((x - gridX) / CELL), cy = (int)((y - gridY) / CELL);
            int index = cy * COLUMNS + cx + scroll;
            var items = visibleItems();
            if (index < 0 || index >= items.size()) return true;
            selectedItem = index;
            var item = items.get(index);
            if (button == 1) {
                request(new Request(Action.WITHDRAW, selectedId(), 0, item.stack(),
                        Math.max(1, item.stack().getMaxStackSize() / 2), ""));
            } else if (button == 0 && net.minecraft.client.gui.screens.Screen.hasShiftDown()) {
                request(new Request(Action.DEPOSIT, selectedId(), 0, item.stack(),
                        item.stack().getMaxStackSize(), ""));
            } else if (button == 0) {
                request(new Request(Action.WITHDRAW, selectedId(), 0, item.stack(),
                        item.stack().getMaxStackSize(), ""));
            }
            return true;
        }
        return true;
    }

    public boolean mouseScrolled(double vertical) {
        if (!open) return false;
        if (page == Page.NETWORK && showMembers)
            memberOffset = Math.clamp(memberOffset - (int)Math.signum(vertical), 0,
                    Math.max(0, snapshot == null ? 0 : snapshot.memberView().members().size() - 1));
        else if (page == Page.NETWORK) networkOffset=Math.clamp(networkOffset-(int)Math.signum(vertical),0,
                Math.max(0,Math.max(snapshot==null?0:snapshot.candidates().size(),snapshot==null?0:snapshot.containers().size())-1));
        else if (page == Page.AUTOMATION) ruleOffset=Math.clamp(ruleOffset-(int)Math.signum(vertical),0,
                Math.max(0,snapshot==null?0:snapshot.automation().rules().size()-1));
        else {
            scroll = Math.max(0, scroll - (int)Math.signum(vertical) * 2);
            clampScroll();
        }
        return true;
    }

    /** 表单聚焦时先处理文字输入，避免背包绑定键截断物品 ID。 */
    public boolean capturesTextInput() {
        return open && (page == Page.STOCK ? searchFocused : formFocused);
    }

    public boolean keyPressed(int key, int scan, int mods) {
        if (!open) return false;
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            if (formFocused) formFocused=false;
            else if (searchFocused) searchFocused=false;
            else hide();
            return true;
        }
        if (page != Page.STOCK && formFocused) {
            if (key==GLFW.GLFW_KEY_BACKSPACE && !form.isEmpty()) form=form.substring(0,form.length()-1);
            if (key==GLFW.GLFW_KEY_ENTER) formFocused=false;
            return true;
        }
        if (page == Page.STOCK && key == GLFW.GLFW_KEY_F && (mods & GLFW.GLFW_MOD_CONTROL) != 0) {
            searchFocused = true;
            return true;
        }
        if (searchFocused) {
            if (key == GLFW.GLFW_KEY_BACKSPACE && !query.isEmpty()) {
                query = query.substring(0, query.length() - 1);
                scroll = 0;
                clampScroll();
                return true;
            }
            if (key == GLFW.GLFW_KEY_ENTER) searchFocused = false;
            return true;
        }
        return false;
    }

    public boolean charTyped(char ch, int modifiers) {
        if (open && formFocused && page != Page.STOCK) {
            if (!Character.isISOControl(ch) && form.length() < (page == Page.NETWORK && !showMembers ? 512 : 120)) form+=ch;
            return true;
        }
        if (!open || !searchFocused) return false;
        if (Character.isISOControl(ch) || query.length() >= 40) return true;
        query += ch;
        scroll = 0;
        clampScroll();
        return true;
    }

    private static Component pageText(String key,Object... args) {
        return Component.translatable("storage.arglasses.pages."+key,args);
    }

    private void drawManagement(GuiGraphics g,int mx,int my) {
        var font=Minecraft.getInstance().font;
        int x=left+10, y=top+25, right=left+panelWidth-10;
        boolean network=page==Page.NETWORK;
        g.drawString(font,pageText(network?"network":"automation"),x,y,0xffa4edf9,false);
        g.fill(x,y+14,right,y+29,formFocused?0xcc295c6a:0xb0193642);
        String hint=pageText(network && showMembers ? "member_input" : network ? "batch_input" : "logistics_input").getString();
        g.drawString(font,trim(font,form.isEmpty()?hint:form,right-x-8),x+4,y+18,0xffd9faff,false);
        String[] labels=managementButtons();
        int cell=(right-x)/labels.length;
        for (int i=0;i<labels.length;i++) button(g,mx,my,x+cell*i,y+33,cell-2,16,"storage.arglasses.pages."+labels[i],i);
        if (network) {
            int pickWidth=(right-x)/(Math.min(snapshot.networks().size(),5)+1);
            for(int i=-1;i<Math.min(snapshot.networks().size(),5);i++) {
                int sx=x+(i+1)*pickWidth;
                Component name=i==-1?Component.translatable("storage.arglasses.all"):WarehouseText.label(snapshot.networks().get(i).name());
                g.fill(sx,y+54,sx+pickWidth-2,y+69,selectedNetwork==i?0xb64d8792:0x8130596b);
                g.drawCenteredString(font,trim(font,name.getString(),pickWidth-5),sx+(pickWidth-2)/2,y+57,0xffd8fcff);
            }
            if (showMembers) {
                drawMembers(g, x, y, right);
                return;
            }
            var entries=snapshot.candidates();
            int rows=Math.max(0,Math.min(9,(panelHeight-116)/15));
            g.drawString(font, pageText(batchTargets.isEmpty() ? entries.isEmpty() ? "bound_list" : "nearby" : "batch_selected",
                    batchTargets.size()), x, y+74, 0xff86bacb, false);
            for(int index=networkOffset;index<networkOffset+rows;index++) {
                int at=y+86+(index-networkOffset)*15;
                if (!entries.isEmpty() && index<entries.size()) {
                    var item=entries.get(index);
                    var pos=net.minecraft.core.BlockPos.of(item.pos());
                    var line=pageText(item.bound()?"candidate_bound":"candidate",WarehouseText.label(item.name()),pos.toShortString(),item.distance());
                    g.drawString(font,trim(font,line.getString(),right-x-8),x+3,at,
                            batchTargets.contains(Long.toString(item.pos())) ? 0xffffd98b : 0xffd2e8f1,false);
                } else if (entries.isEmpty() && index<snapshot.containers().size()) {
                    var item=snapshot.containers().get(index);
                    var pos=net.minecraft.core.BlockPos.of(item.pos());
                    var line=pageText("container",WarehouseText.label(item.name()),pos.toShortString(),WarehouseText.link(item.link()));
                    g.drawString(font,trim(font,line.getString(),right-x-8),x+3,at,
                            batchTargets.contains(item.id()) ? 0xffffd98b : 0xffd2e8f1,false);
                }
            }
        } else {
            var config=snapshot.automation();
            var toggles = pageText("logistics_state", pageText(config.deposit() ? "enabled" : "disabled"),
                    pageText(config.refill() ? "enabled" : "disabled"), pageText(config.sort() ? "enabled" : "disabled"));
            g.drawString(font, trim(font, toggles.getString(), right-x), x, y+52, 0xffb1ebf5, false);
            var status = pageText("logistics_status", config.allow(), config.deny(),
                    pageText("signal_" + config.signal().toLowerCase(Locale.ROOT)),
                    pageText(config.signalReady() ? "enabled" : "disabled"),
                    pageText(config.combatPause() ? "enabled" : "disabled"), config.budget());
            g.drawString(font, trim(font, status.getString(), right-x), x, y+63, 0xffb1ebf5, false);
            var routes = pageText("logistics_routes", profileLabel(config.source()), profileLabel(config.target()));
            g.drawString(font, trim(font, routes.getString(), right-x), x, y+74, 0xffb1ebf5, false);
            int rows=Math.max(0,Math.min(10,(panelHeight-128)/15));
            for(int i=ruleOffset;i<Math.min(config.rules().size(),ruleOffset+rows);i++) {
                var rule=config.rules().get(i);
                Component source=snapshot.networks().stream().filter(n -> n.id().equals(rule.network()))
                        .map(n->WarehouseText.label(n.name())).findFirst().orElse(Component.translatable("storage.arglasses.all"));
                g.drawString(font,pageText("rule",rule.item(),rule.minimum(),rule.target(),source),x+3,
                        y+86+(i-ruleOffset)*15,0xffd2e8f1,false);
            }
        }
        g.drawString(font,trim(font,notice.getString(),right-x),x,top+panelHeight-12,0xffffd98b,false);
    }

    private void drawMembers(GuiGraphics g, int x, int y, int right) {
        var font = Minecraft.getInstance().font;
        var view = snapshot.memberView();
        String status = view.dailyLimit() == 0 ? pageText("limit_unlimited").getString()
                : pageText("limit_status", view.dailyLimit(), view.remaining() == Integer.MAX_VALUE
                        ? pageText("limit_unlimited") : view.remaining()).getString();
        g.drawString(font, trim(font, pageText("member_count", view.totalMembers(), status).getString(), right - x),
                x, y + 73, 0xff86bacb, false);
        for (int i = memberOffset; i < Math.min(view.members().size(), memberOffset + 7); i++) {
            var member = view.members().get(i);
            int row = y + 86 + (i - memberOffset) * 15;
            var label = pageText("member_row", member.label(), WarehouseText.access(member.access()),
                    pageText(member.online() ? "member_online" : "member_offline"));
            g.drawString(font, trim(font, label.getString(), right - x - 8), x + 3, row, 0xffd2e8f1, false);
        }
        g.drawString(font, trim(font, notice.getString(), right - x), x, HEIGHT - 12, 0xffffd98b, false);
    }

    private static Component profileLabel(String name) {
        return name.isEmpty() ? pageText("personal_route") : WarehouseText.label(name);
    }

    private void toggleBatchTarget(String key) {
        if (!batchTargets.remove(key) && batchTargets.size() < 12) batchTargets.add(key);
    }

    private String[] managementButtons() {
        return page==Page.NETWORK ? new String[]{"scan","create","rename","share","batch"}
                : new String[]{"auto_deposit","auto_refill","save_rule","remove_rule","apply_policy"};
    }

    private boolean clickManagement(double mouseX,double mouseY,int button) {
        int x=left+10, y=top+25, right=left+panelWidth-10;
        formFocused=inside(mouseX,mouseY,x,y+14,right-x,15);
        if (formFocused) return true;
        if (inside(mouseX,mouseY,x,y+33,right-x,16)) {
            int cell=(right-x)/managementButtons().length;
            int index=Math.clamp((int)(mouseX-x)/cell,0,managementButtons().length-1);
            Action action=page==Page.NETWORK
                    ? new Action[]{Action.SCAN,Action.CREATE,Action.RENAME,Action.SHARE,Action.BATCH}[index]
                    : new Action[]{Action.AUTOMATION,Action.AUTOMATION,Action.SET_REFILL,Action.REMOVE_REFILL,Action.AUTOMATION}[index];
            String text=page==Page.AUTOMATION && index<2 ? index==0?"deposit":"refill" : form;
            if (button == 0 && action == Action.SHARE && (text.isBlank() || !showMembers)) {
                showMembers = !showMembers;
                memberOffset = 0;
                return true;
            }
            if (action == Action.BATCH && !batchTargets.isEmpty() && text.strip().matches("bind|unbind|move|sort"))
                text = text.strip() + " " + String.join(" ", batchTargets);
            int max = action == Action.BATCH ? 512 : 120;
            if (text.length() > max) { notice = Component.translatable("storage.arglasses.message.invalid"); return true; }
            if (button==0 && (action==Action.SCAN || !text.isBlank())) {
                if (action == Action.BATCH) batchTargets.clear();
                if (action==Action.SCAN) networkOffset=0;
                request(new Request(action,selectedId(),0,ItemStack.EMPTY,0,text));
            }
            return true;
        }
        if (page!=Page.NETWORK) return true;
        int count=Math.min(snapshot.networks().size(),5), pickWidth=(right-x)/(count+1);
        if(button==0 && inside(mouseX,mouseY,x,y+54,pickWidth*(count+1),16)) {
            selectedNetwork=(int)(mouseX-x)/pickWidth-1;
            networkOffset=0;
            memberOffset=0;
            request(new Request(Action.OPEN,selectedId(),0,ItemStack.EMPTY,0,""));
        }
        int rows=Math.max(0,Math.min(9,(panelHeight-116)/15));
        if (!inside(mouseX,mouseY,x,y+86,right-x,rows*15)) return true;
        if (showMembers) {
            int member = memberOffset + (int)(mouseY - y - 86) / 15;
            if (button == 0 && member < snapshot.memberView().members().size()) {
                form = snapshot.memberView().members().get(member).id() + " ";
                formFocused = true;
            }
            return true;
        }
        int index=networkOffset+(int)(mouseY-y-86)/15;
        if (!snapshot.candidates().isEmpty()) {
            if (button==0 && index<snapshot.candidates().size()) {
                var target=snapshot.candidates().get(index);
                if (net.minecraft.client.gui.screens.Screen.hasControlDown()) toggleBatchTarget(Long.toString(target.pos()));
                else request(new Request(Action.BIND,selectedId(),target.pos(),ItemStack.EMPTY,0,""));
            }
        } else if (index<snapshot.containers().size()) {
            var container=snapshot.containers().get(index);
            if (button==0 && net.minecraft.client.gui.screens.Screen.hasControlDown()) toggleBatchTarget(container.id());
            else if (button==1 && net.minecraft.client.gui.screens.Screen.hasShiftDown())
                request(new Request(Action.UNBIND,container.network(),0,ItemStack.EMPTY,0,container.id()));
            else if (button == 1) {
                page = Page.AUTOMATION;
                form = "signal high " + container.id();
                formFocused = true;
            } else if (button==0) {
                var pos=net.minecraft.core.BlockPos.of(container.pos());
                var mc=Minecraft.getInstance();
                if (mc.player!=null) {
                    dev.arglasses.ui.ClientEvents.selectMapWaypoint(pos);
                    notice=pageText("container",WarehouseText.label(container.name()),
                            pos.toShortString(),WarehouseText.link(container.link()));
                }
            }
        }
        return true;
    }

    private static String compact(int count) {
        if (count < 1000) return Integer.toString(count);
        if (count < 1_000_000) return String.format(Locale.ROOT, "%.1fk", count / 1000f);
        return String.format(Locale.ROOT, "%.1fm", count / 1_000_000f);
    }

    private static String trim(net.minecraft.client.gui.Font font, String value, int width) {
        if (font.width(value) <= width) return value;
        return font.plainSubstrByWidth(value, width - 6) + "…";
    }

    private static boolean inside(double x, double y, int left, int top, int width, int height) {
        return x >= left && x < left + width && y >= top && y < top + height;
    }
}
