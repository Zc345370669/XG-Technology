package dev.arglasses.ui;

import dev.arglasses.core.config.FusionConfig;
import dev.arglasses.core.smart.SmartSettings;
import dev.arglasses.display.TaczPanelSource;
import dev.arglasses.display.WeaponReadout;
import dev.arglasses.vehicle.SuperbVehicleAdapter;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/** 玩家主动保存并切换已有快捷栏物品。使用原版选槽同步；不改写副手或第三方容器。 */
final class EquipmentPresets extends ConsoleScreen {
    private static final String[] TYPES={"combat","explore","build","custom"};
    EquipmentPresets() {super("preset.arglasses.title");}

    @Override protected void init() {
        super.init();
        for(int i=0;i<TYPES.length;i++) {
            int preset=i;
            int y=top+31+34*i;
            addRenderableWidget(Button.builder(key("store"),button->store(preset)).bounds(left+panelWidth-148,y,68,18).build());
            addRenderableWidget(Button.builder(key("select"),button->select(preset)).bounds(left+panelWidth-76,y,68,18).build());
        }
        addRenderableWidget(Button.builder(Component.translatable("gui.done"),button->onClose())
                .bounds(left+8,top+panelHeight-24,panelWidth-16,18).build());
    }
    private static Component key(String name,Object... params) {return Component.translatable("preset.arglasses."+name,params);}
    private String[] read() {return SmartSettings.PRESETS.get().split(";",-1);}
    private void store(int preset) {
        if(minecraft.player==null) return;
        var inventory=minecraft.player.getInventory();
        var held=inventory.getSelected();
        if(held.isEmpty()) {status=key("empty");return;}
        var registered=BuiltInRegistries.ITEM.getKey(held.getItem());
        if(registered==null) return;
        String[] saved=java.util.Arrays.copyOf(read(),4);
        saved[preset]=inventory.selected+","+registered;
        for(int i=0;i<saved.length;i++) if(saved[i]==null) saved[i]="";
        SmartSettings.PRESETS.set(String.join(";",saved));FusionConfig.CLIENT.save();
        status=key("stored");
    }
    private int savedSlot(int preset) {
        String[] values=read();
        if(preset>=values.length || values[preset].isEmpty()) return -1;
        String[] fields=values[preset].split(",",2);
        if(fields.length!=2) return -1;
        try {
            int slot=Integer.parseInt(fields[0]);
            if(slot<0 || slot>8) return -1;
            ItemStack item=minecraft.player.getInventory().getItem(slot);
            return !item.isEmpty() && BuiltInRegistries.ITEM.getKey(item.getItem()).toString().equals(fields[1])?slot:-1;
        } catch(NumberFormatException invalid) {
            return -1;
        }
    }

    private Component status=Component.empty();
    private void select(int preset) {
        var player=minecraft.player;
        if(player==null || player.isSpectator() || !player.isAlive() || player.isPassenger()
                || player.isUsingItem() || player.swinging || player.containerMenu!=player.inventoryMenu) {
            status=key("busy");return;
        }
        int slot=savedSlot(preset);
        if(slot<0) {status=key("missing");return;}
        var current=player.getMainHandItem();
        var path=BuiltInRegistries.ITEM.getKey(current.getItem());
        if(path.getNamespace().equals("tacz") || TaczPanelSource.weaponId(current)!=null) {
            var weapon=WeaponReadout.tacz().read(player,current).orElse(null);
            if(weapon==null || weapon.reloading() || weapon.cooldown()) {status=key("busy");return;}
        } else if(path.getNamespace().equals("superbwarfare")) {
            var weapon=SuperbVehicleAdapter.handheld(player,current);
            if(weapon==null || weapon.data().heat()!=null || weapon.data().reloading() || weapon.data().cooldown()>0) {
                status=key("busy");return;
            }
        } else if(!path.getNamespace().equals("minecraft")&&!path.getNamespace().equals("arglasses")) {
            status=key("busy");return;
        }
        player.getInventory().selected=slot;
        onClose();
    }

    @Override public void render(GuiGraphics g,int mx,int my,float partial) {
        console(g);super.render(g,mx,my,partial);
        for(int i=0;i<TYPES.length;i++) {
            int slot=minecraft.player==null?-1:savedSlot(i);
            var title=key(TYPES[i]).copy();
            if(slot>=0) title.append("  ·  ").append(minecraft.player.getInventory().getItem(slot).getHoverName());
            fittedText(g,title,9,36+i*34,panelWidth-162,slot>=0?TEXT:MUTED);
        }
        fittedText(g,status,9,panelHeight-43,panelWidth-18,TEXT);
    }
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float partial) {}
}
