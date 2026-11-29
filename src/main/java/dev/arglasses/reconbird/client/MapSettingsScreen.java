package dev.arglasses.reconbird.client;

import dev.arglasses.core.config.FusionConfig;
import java.util.Locale;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.common.ModConfigSpec;

public final class MapSettingsScreen extends Screen {
    private final Screen parent;
    private int page, panelX, panelWidth, rowHeight;
    private static final int[] TARGETS={30,45,60,75,90,120,144};

    public MapSettingsScreen(Screen parent) {
        super(label("settings"));
        this.parent=parent;
    }

    private static Component label(String key) { return Component.translatable("map.arglasses."+key); }

    @Override protected void init() {
        panelWidth=Math.min(630,width-20);
        panelX=(width-panelWidth)/2;
        rowHeight=Math.clamp((height-79)/7,13,22);
        int tab=(panelWidth-6)/3;
        tab("view_tab",0,tab);
        tab("performance_tab",1,tab);
        tab("exploration_tab",2,tab);
        switch(page) {
            case 0 -> {
                decimal("height_scale",0,FusionConfig.MAP_HEIGHT,.3,2.6);
                toggle("shell",1,FusionConfig.MAP_SHELL);
                toggle("water",2,FusionConfig.MAP_WATER);
                toggle("surface_color",3,FusionConfig.MAP_COLOR);
                toggle("smooth",4,FusionConfig.MAP_SMOOTH);
                decimal("grid",5,FusionConfig.MAP_GRID,0,1);
                decimal("background",6,FusionConfig.MAP_BACKGROUND,.35,1);
                decimal("glow",7,FusionConfig.MAP_GLOW,0,1);
                decimal("inertia",8,FusionConfig.MAP_INERTIA,0,1.5);
                toggle("dynamic",9,FusionConfig.MAP_DYNAMIC);
            }
            case 1 -> {
                cycle("quality",0,FusionConfig.MAP_QUALITY,FusionConfig.MapQuality.values());
                toggle("auto",1,FusionConfig.MAP_AUTO);
                integer("fps",2,FusionConfig.MAP_TARGET_FPS,20,240);
                button(Component.translatable("map.arglasses.fps_preset",FusionConfig.MAP_TARGET_FPS.get()),3,() -> {
                    int next=TARGETS[0], current=FusionConfig.MAP_TARGET_FPS.get();
                    for (int target:TARGETS) if (target>current) { next=target; break; }
                    FusionConfig.MAP_TARGET_FPS.set(next);
                    rebuildWidgets();
                });
                integer("near_lod",4,FusionConfig.MAP_NEAR,0,4);
                integer("mid_lod",5,FusionConfig.MAP_MID,0,4);
                integer("far_lod",6,FusionConfig.MAP_FAR,0,4);
                integer("distant_lod",7,FusionConfig.MAP_DISTANT,0,4);
                integer("detail_radius",8,FusionConfig.MAP_DETAIL_RANGE,12,112);
                integer("view_radius",9,FusionConfig.MAP_MAX_RANGE,32,256);
                toggle("camera_inset",10,FusionConfig.MAP_CAMERA);
                cycle("priority",11,FusionConfig.MAP_CAMERA_PRIORITY,FusionConfig.CameraPriority.values());
            }
            case 2 -> {
                toggle("bird_exploration",0,FusionConfig.MAP_BIRD_EXPLORATION);
                toggle("trace",1,FusionConfig.MAP_TRAIL);
                toggle("save_trace",2,FusionConfig.MAP_SAVE_TRAIL);
                integer("capacity",3,FusionConfig.MAP_CAPACITY,8192,1048576);
                integer("sample_interval",4,FusionConfig.MAP_SAMPLE_INTERVAL,2,20);
            }
            default -> throw new IllegalStateException("Unknown map settings page");
        }
        addRenderableWidget(Button.builder(Component.translatable("gui.done"),b -> onClose())
                .bounds(panelX+panelWidth/2+2,height-26,panelWidth/2-2,19).build());
        addRenderableWidget(Button.builder(Component.translatable("layout.arglasses.reset"),b -> reset())
                .bounds(panelX,height-26,panelWidth/2-2,19).build());
    }

    private void reset() {
        for (var option:java.util.List.of(FusionConfig.MAP_AUTO,FusionConfig.MAP_SHELL,FusionConfig.MAP_WATER,
                FusionConfig.MAP_COLOR,FusionConfig.MAP_SMOOTH,FusionConfig.MAP_DYNAMIC,FusionConfig.MAP_BIRD_EXPLORATION,
                FusionConfig.MAP_TRAIL,FusionConfig.MAP_SAVE_TRAIL,FusionConfig.MAP_CAMERA)) option.set(option.getDefault());
        for (var option:java.util.List.of(FusionConfig.MAP_TARGET_FPS,FusionConfig.MAP_NEAR,FusionConfig.MAP_MID,
                FusionConfig.MAP_FAR,FusionConfig.MAP_DISTANT,FusionConfig.MAP_DETAIL_RANGE,FusionConfig.MAP_MAX_RANGE,
                FusionConfig.MAP_CAPACITY,FusionConfig.MAP_SAMPLE_INTERVAL)) option.set(option.getDefault());
        for (var option:java.util.List.of(FusionConfig.MAP_HEIGHT,FusionConfig.MAP_GRID,FusionConfig.MAP_BACKGROUND,
                FusionConfig.MAP_GLOW,FusionConfig.MAP_INERTIA)) option.set(option.getDefault());
        FusionConfig.MAP_QUALITY.set(FusionConfig.MAP_QUALITY.getDefault());
        FusionConfig.MAP_CAMERA_PRIORITY.set(FusionConfig.MAP_CAMERA_PRIORITY.getDefault());
        rebuildWidgets();
    }

    private void tab(String key,int index,int width) {
        var widget=Button.builder(label(key),b -> { page=index; rebuildWidgets(); })
                .bounds(panelX+index*(width+3),24,width,17).build();
        widget.active=page!=index;
        addRenderableWidget(widget);
    }

    private int x(int index) { return panelX+(index%2)*(panelWidth/2+3); }
    private int y(int index) { return 48+(index/2)*rowHeight; }
    private int widgetWidth() { return panelWidth/2-3; }

    private void button(Component label,int i,Runnable action) {
        addRenderableWidget(Button.builder(label,b -> action.run()).bounds(x(i),y(i),widgetWidth(),rowHeight-2).build());
    }

    private void toggle(String key,int i,ModConfigSpec.BooleanValue value) {
        addRenderableWidget(Button.builder(valueLabel(key,onOff(value.get())),button -> {
            value.set(!value.get());
            button.setMessage(valueLabel(key,onOff(value.get())));
        }).bounds(x(i),y(i),widgetWidth(),rowHeight-2).build());
    }

    private static Component onOff(boolean enabled) { return Component.translatable(enabled?"options.on":"options.off"); }

    private static Component valueLabel(String key,Object value) {
        return label(key).copy().append("  ").append(value instanceof Component c?c:Component.literal(String.valueOf(value)));
    }

    private <T extends Enum<T>> void cycle(String key,int i,ModConfigSpec.EnumValue<T> current,T[] choices) {
        addRenderableWidget(Button.builder(enumLabel(key,current.get()),button -> {
            current.set(choices[(current.get().ordinal()+1)%choices.length]);
            button.setMessage(enumLabel(key,current.get()));
        }).bounds(x(i),y(i),widgetWidth(),rowHeight-2).build());
    }

    private static Component enumLabel(String key,Enum<?> value) {
        return valueLabel(key,label("mode_"+value.name().toLowerCase(Locale.ROOT)));
    }

    private void integer(String key,int i,ModConfigSpec.IntValue value,int low,int high) {
        slider(key,i,value::get,n -> value.set((int)Math.round(n)),low,high,true);
    }

    private void decimal(String key,int i,ModConfigSpec.DoubleValue value,double low,double high) {
        slider(key,i,value::get,n -> value.set(Math.clamp(Math.round(n*100)/100d,low,high)),low,high,false);
    }

    private void slider(String key,int i,DoubleSupplier current,DoubleConsumer setter,double low,double high,boolean integer) {
        addRenderableWidget(new AbstractSliderButton(x(i),y(i),widgetWidth(),rowHeight-2,
                valueLabel(key,formatted(current.getAsDouble(),integer)),(current.getAsDouble()-low)/(high-low)) {
            @Override protected void updateMessage() { setMessage(valueLabel(key,formatted(current.getAsDouble(),integer))); }
            @Override protected void applyValue() { setter.accept(low+value*(high-low)); }
        });
    }

    private static String formatted(double n,boolean integer) {
        return integer?Long.toString(Math.round(n)):String.format(Locale.ROOT,"%.2f",n);
    }

    @Override public void renderBackground(GuiGraphics g,int mx,int my,float delta) { g.fill(0,0,width,height,0xf60c1d29); }
    @Override public void render(GuiGraphics g,int mx,int my,float delta) {
        super.render(g,mx,my,delta);
        g.drawCenteredString(font,title,width/2,9,0xffa4f3fc);
    }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { FusionConfig.CLIENT.save(); minecraft.setScreen(parent); }
}
