package dev.arglasses.ui;

import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.common.ModConfigSpec;
import static dev.arglasses.core.config.FusionConfig.*;

/** 同一客户端配置即时保存。独立按键由原版控制界面保存。 */
final class RadialSettings extends ConsoleScreen {
    private record Setting(String key, ModConfigSpec.DoubleValue value,double min,double max) {}
    private static final List<Setting> SETTINGS=List.of(
            new Setting("scale",RADIAL_SCALE,.72,1.3), new Setting("background",RADIAL_BACKGROUND,.15,1),
            new Setting("text",RADIAL_TEXT,.3,1), new Setting("glow",RADIAL_GLOW,0,1),
            new Setting("speed",RADIAL_SPEED,.35,2.5),new Setting("inertia",RADIAL_INERTIA,0,2),
            new Setting("offset_x",RADIAL_X,-.16,.16),new Setting("offset_y",RADIAL_Y,-.16,.16),new Setting("icon",RADIAL_ICON,.7,1.5),
            new Setting("sensitivity",RADIAL_SENSITIVITY,.65,1.6));
    RadialSettings() { super("radial.arglasses.settings"); }

    @Override protected void init() {
        super.init();
        int half=(panelWidth-18)/2;
        addRenderableWidget(Button.builder(mode(), button -> {
            RADIAL_TOGGLE.set(!RADIAL_TOGGLE.get()); button.setMessage(mode());
        }).bounds(left+6,top+25,half,18).build());
        addRenderableWidget(Button.builder(Component.translatable("map.arglasses.settings"),
                button -> minecraft.setScreen(new dev.arglasses.reconbird.client.MapSettingsScreen(this)))
                .bounds(left+12+half,top+25,half,18).build());
        for (int i=0;i<SETTINGS.size();i++) {
            var option=SETTINGS.get(i);
            addRenderableWidget(new AbstractSliderButton(left+6+(half+6)*(i%2),top+49+22*(i/2),half,18,
                    Component.empty(),(option.value().get()-option.min())/(option.max()-option.min())) {
                { updateMessage(); }
                @Override protected void updateMessage() {
                    setMessage(Component.translatable("radial.arglasses."+option.key())
                            .append(String.format(Locale.ROOT," %.2f",option.value().get())));
                }
                @Override protected void applyValue() { option.value().set(option.min()+value*(option.max()-option.min())); }
            });
        }
        addRenderableWidget(Button.builder(Component.translatable("layout.arglasses.reset"), b -> {
            for (var option:SETTINGS) option.value().set(option.value().getDefault());
            RADIAL_TOGGLE.set(RADIAL_TOGGLE.getDefault());
            RADIAL_ORDER.set(""); RADIAL_FAVORITES.set(""); rebuildWidgets();
        }).bounds(left+6,top+panelHeight-23,half,18).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.done"),b -> onClose())
                .bounds(left+12+half,top+panelHeight-23,half,18).build());
    }

    private Component mode() { return Component.translatable(RADIAL_TOGGLE.get()?"radial.arglasses.toggle":"radial.arglasses.hold"); }
    @Override public void onClose() { CLIENT.save(); super.onClose(); }
}
