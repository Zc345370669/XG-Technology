package dev.arglasses.ui;

import dev.arglasses.equipment.Equipment;
import dev.arglasses.network.Requests;
import dev.arglasses.projection.HologramRenderer;
import dev.arglasses.projection.SpatialPlane;
import dev.arglasses.upgrade.ScanTiers;
import dev.arglasses.upgrade.UpgradeModule;
import dev.arglasses.upgrade.Upgrades;
import java.util.Arrays;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/** 从同步装备渲染等级，只在服务端确认后播放格子的填充动画。 */
public final class UpgradeConsole extends ConsoleScreen {
    private static final UpgradeModule[] ROWS = {
        UpgradeModule.SCAN_DISTANCE, UpgradeModule.SCAN_CAPACITY,
        UpgradeModule.TARGET_SCANNER, UpgradeModule.TACTICAL_ANALYSIS,
        UpgradeModule.BALLISTIC_PREDICTION, UpgradeModule.NAVIGATION,
        UpgradeModule.PROJECTION_ENHANCEMENT, UpgradeModule.STORAGE_EXPANSION
    };
    private final int[] last = new int[ROWS.length];
    private final float[] from = new float[ROWS.length];
    private final long[] changed = new long[ROWS.length];
    private long pendingUntil, pressedAt;
    private int pressedButton = -1;
    private SpatialPlane deck;
    private Component feedback = Component.empty();
    private int feedbackColor = TEXT;

    public UpgradeConsole() {
        super("screen.arglasses.upgrades");
        Arrays.fill(last, -1);
    }

    @Override
    protected void init() {
        // 小视口等比缩放整台控制台，避免每行文字随 GUI 缩放向相邻行挤压。
        panelWidth = Math.clamp(width - 14, 360, 444);
        panelHeight = 234;
        left = (width - panelWidth) / 2;
        top = (height - panelHeight) / 2;
        float fit=Math.min(1,Math.min((width-10f)/panelWidth,(height-10f)/panelHeight));
        deck=SpatialPlane.create(width*.5f,height*.5f,0,.98f*fit,8,-12,0,570,Math.max(panelWidth,panelHeight));
    }

    public static void receive(Requests.UpgradeReport report) {
        if (net.minecraft.client.Minecraft.getInstance().screen instanceof UpgradeConsole console) {
            console.feedback = Component.translatable("module.arglasses.result." + report.status(), report.value(), report.xp());
            console.feedbackColor = switch (report.status()) {
                case 0, 6, 9, 10 -> TEXT;
                default -> 0xffffac76;
            };
            console.pendingUntil = 0;
        }
    }

    private int columnWidth() { return (panelWidth - 24) / 2; }
    private int column(int index) { return 8 + index % 2 * (columnWidth() + 8); }
    private int rowHeight() { return (panelHeight - 42) / 4; }
    private int row(int index) { return 24 + index / 2 * rowHeight(); }
    private int buttonX(int index, boolean plus) { return column(index) + columnWidth() - (plus ? 19 : 41); }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        var pointer=deck.intersect(mouseX,mouseY);
        int x=Math.round(pointer.x()+width*.5f), y=Math.round(pointer.y()+height*.5f);
        HologramRenderer.panel(g,HologramRenderer.Space.SAFE_SCREEN,deck,width*.5f,height*.5f,1,null,
                () -> drawDeck(g,x,y));
    }

    private void drawDeck(GuiGraphics g,int mouseX,int mouseY) {
        console(g);
        if (minecraft.player == null) return;
        var worn = Equipment.worn(minecraft.player);
        var levels = Upgrades.levels(worn);
        boolean equipped = Equipment.canEquip(worn);
        long now = Util.getMillis();
        int xp = minecraft.player.experienceLevel;
        var balance = Component.translatable("module.arglasses.balance", xp);
        int balanceWidth = Math.min(panelWidth / 2 - 8, font.width(balance));
        fittedText(g, balance, panelWidth - 8 - balanceWidth, 5, balanceWidth, 0xffb5fb82);
        for (int index = 0; index < ROWS.length; index++) {
            var module = ROWS[index];
            int x = column(index), y = row(index), w = columnWidth();
            int level = module.effectiveLevel(levels.level(module));
            if (last[index] < 0) {
                last[index] = level;
                from[index] = level;
            } else if (level != last[index]) {
                from[index] = progress(index, now);
                last[index] = level;
                changed[index] = now;
            }

            var name = Component.translatable("module.arglasses.row",
                    Component.translatable("module.arglasses." + module.id()), level);
            fittedText(g, name, x, y, w - 45, TEXT);
            boolean canImprove = equipped && module != UpgradeModule.STORAGE_EXPANSION && level < module.maxLevel();
            boolean enough = xp >= module.costForNextLevel(level);
            button(g, index, false, equipped && level > module.minimumLevel() && now >= pendingUntil, mouseX, mouseY);
            button(g, index, true, canImprove && enough && now >= pendingUntil, mouseX, mouseY);
            drawProgress(g, x, y + 13, w, progress(index, now), module);
            var status = module == UpgradeModule.STORAGE_EXPANSION
                    ? Component.translatable("module.arglasses.fixed_storage", level)
                    : Component.translatable("module.arglasses.current_effect", effect(module, level));
            fittedText(g, status, x, y + 25, w, TEXT);
            if (canImprove) {
                int cost = module.costForNextLevel(level);
                var next = Component.translatable(enough ? "module.arglasses.next_cost" : "module.arglasses.next_short",
                        effect(module, level + 1), cost);
                fittedText(g, next, x, y + 35, w, enough ? MUTED : 0xffffac76);
            } else if (module == UpgradeModule.STORAGE_EXPANSION) {
                fittedText(g, Component.translatable("module.arglasses.legacy_no_refund"), x, y + 35, w, MUTED);
            } else {
                fittedText(g, Component.translatable("module.arglasses.max", level), x, y + 35, w, MUTED);
            }
        }
        fittedText(g, equipped ? feedback : Component.translatable("module.arglasses.result.1"),
                8, panelHeight - 15, panelWidth - 16, feedbackColor);
    }

    private float progress(int index, long now) {
        float t = Math.clamp((now - changed[index]) / 200f, 0, 1);
        t = t * t * (3 - 2 * t);
        return from[index] + (last[index] - from[index]) * t;
    }

    private void drawProgress(GuiGraphics g, int x, int y, int available, float progress, UpgradeModule module) {
        int step = Math.max(5, Math.min(28, (available - 15) / 6));
        int height = Math.min(10, step / 2);
        y += (10 - height) / 2;
        for (int i = 0; i < 6; i++) {
            int l = left + x + i * (step + 3), t = top + y;
            int color = i < module.maxLevel() ? 0xff42758e : 0xff263b46;
            HologramRenderer.cavity(g,l,t,step,height,0,5.8f,1.35f,0xb4132535,
                    0xa22d718b,color,.26f,0);
            int fill = Math.round((step - 2) * Math.clamp(progress - i, 0, 1));
            if (fill > 0) {
                HologramRenderer.energy(g,l+1,t+1,fill,height-2,0xff16c1ce);
            }
        }
    }

    private void button(GuiGraphics g, int index, boolean plus, boolean enabled, int mouseX, int mouseY) {
        int x = left + buttonX(index, plus), y = top + row(index) - 2;
        boolean over = enabled && hit(mouseX, mouseY, x, y, 19, 12);
        float press=pressedButton==index*2+(plus?1:0)
                ? Math.max(0,1-(Util.getMillis()-pressedAt)/180f) : 0;
        HologramRenderer.cavity(g,x,y,19,12,press*2,3.5f,1.25f,over ? 0xd0266277 : 0xd0152a39,
                enabled ? 0xdd327e98 : 0xb3304351,enabled ? 0xff5cc6df : 0xff304351,over?.5f:0,0);
        int color = enabled ? TEXT : MUTED;
        g.fill(x + 6, y + 5, x + 13, y + 6, color);
        if (plus) g.fill(x + 9, y + 2, x + 10, y + 9, color);
    }

    private static Component effect(UpgradeModule module, int level) {
        if (level == 0) return Component.translatable("module.arglasses.inactive");
        return switch (module) {
            case SCAN_DISTANCE -> Component.translatable("module.arglasses.effect.scan_distance", ScanTiers.distance(level));
            case SCAN_CAPACITY -> Component.translatable("module.arglasses.effect.scan_capacity", ScanTiers.capacity(level));
            case TARGET_SCANNER -> Component.translatable("module.arglasses.detail_scan", 8 + level * 5);
            case TACTICAL_ANALYSIS -> Component.translatable("module.arglasses.detail_tactical", 1100 + level * 250);
            case BALLISTIC_PREDICTION -> Component.translatable("module.arglasses.next_ballistic." + level);
            case NAVIGATION -> Component.translatable("module.arglasses.detail_navigation." + level);
            case PROJECTION_ENHANCEMENT -> Component.translatable("module.arglasses.detail_enhancement", level * 15);
            case STORAGE_EXPANSION -> Component.translatable("module.arglasses.fixed_storage", level);
        };
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (button != 0 || minecraft.player == null || Util.getMillis() < pendingUntil) return false;
        var mapped=deck.intersect(x,y);
        x=mapped.x()+width*.5f;
        y=mapped.y()+height*.5f;
        var worn = Equipment.worn(minecraft.player);
        if (!Equipment.canEquip(worn)) return false;
        for (int i = 0; i < ROWS.length; i++) {
            var module = ROWS[i];
            int stored = Upgrades.levels(worn).level(module);
            int level = module.effectiveLevel(stored);
            int y0 = top + row(i) - 2;
            if (hit(x, y, left + buttonX(i, true), y0, 19, 12)
                    && module != UpgradeModule.STORAGE_EXPANSION && level < module.maxLevel()
                    && minecraft.player.experienceLevel >= module.costForNextLevel(level)) {
                rememberPress(i,true);
                PacketDistributor.sendToServer(Requests.Action.upgrade(module.ordinal(), stored));
                return true;
            }
            if (hit(x, y, left + buttonX(i, false), y0, 19, 12) && level > module.minimumLevel()) {
                rememberPress(i,false);
                PacketDistributor.sendToServer(Requests.Action.downgrade(module.ordinal(), stored));
                return true;
            }
        }
        return false;
    }
    private void rememberPress(int index, boolean plus) {
        pressedButton=index*2+(plus?1:0);
        pressedAt=Util.getMillis();
        pendingUntil=pressedAt+2000;
    }
}
