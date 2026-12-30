package dev.arglasses.storage;

import dev.arglasses.ARGlasses;
import dev.arglasses.equipment.Equipment;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** 原版拾取继续完成掉落权限、统计及成就。此模块只处理仍留在同一地面物品里的数量。 */
public final class SmartInventory {
    private static final Map<ServerPlayer,LastHeld> SELECTED=new WeakHashMap<>();
    private record LastHeld(int slot,ItemStack stack) {}
    private static final String POLICY="arglasses_smart_inventory";
    private SmartInventory() {}

    public record Request(int operation,int argument) implements CustomPacketPayload {
        public static final Type<Request> TYPE=new Type<>(ARGlasses.id("smart_inventory"));
        static final StreamCodec<RegistryFriendlyByteBuf,Request> CODEC=StreamCodec.of(
                (buffer,packet) -> {buffer.writeVarInt(packet.operation);buffer.writeVarInt(packet.argument);},
                buffer -> new Request(buffer.readVarInt(),buffer.readVarInt()));
        @Override public Type<Request> type() {return TYPE;}
    }

    public static void register(PayloadRegistrar registrar) {
        registrar.playToServer(Request.TYPE,Request.CODEC,(packet,context) -> {
            if(!(context.player() instanceof ServerPlayer player)) return;
            if(packet.operation==0) player.getPersistentData().putInt(POLICY,packet.argument&3);
            else if(packet.operation>=1 && packet.operation<=3) arrange(player,packet.operation,packet.argument);
        });
    }

    private static boolean enabled(ServerPlayer player,int bit) {
        var data=player.getPersistentData();
        return ((data.contains(POLICY)?data.getInt(POLICY):1)&bit)!=0;
    }

    public static boolean offerPickup(Player player,ItemStack live,boolean accepted) {
        if(live.isEmpty() || !(player instanceof ServerPlayer server) || !Storage.canOpen(server) || !enabled(server,1)) return accepted;
        int capacity=Storage.accessible(server);
        if(capacity==0 || Favorites.contains(Favorites.items(server),live)) return accepted;
        var inventory=Storage.contents(server);
        int count=live.getCount();
        ItemStack result=live.copy();
        // 先补现有堆，再使用空位。处理后的余量继续保留在原版实体上。
        for(int pass=0;pass<2 && !result.isEmpty();pass++) {
            for(int i=0;i<capacity && !result.isEmpty();i++) {
                if(inventory.getStackInSlot(i).isEmpty() != (pass==1)) continue;
                result=inventory.insertItem(i,result,false);
            }
        }
        int inserted=count-result.getCount();
        live.shrink(inserted);
        return accepted||inserted>0;
    }

    public static void tick(PlayerTickEvent.Post event) {
        if(!(event.getEntity() instanceof ServerPlayer player)) return;
        if(!Storage.canOpen(player) || !enabled(player,2) || player.isUsingItem() || player.containerMenu!=player.inventoryMenu) {
            SELECTED.remove(player);
            return;
        }
        var inventory=player.getInventory();
        int slot=inventory.selected;
        var held=inventory.getItem(slot);
        var previous=SELECTED.get(player);
        // 默认只允许消耗后变空的普通建筑材料，枪械及带独特组件的装备不参与。
        if(previous!=null && previous.slot==slot && held.isEmpty() && previous.stack.getItem() instanceof BlockItem
                && !Favorites.contains(Favorites.items(player),previous.stack)) {
            int max=Storage.accessible(player);
            for(int i=0;i<max;i++) {
                var item=Storage.contents(player).getStackInSlot(i);
                if(!item.isEmpty() && ItemStack.isSameItemSameComponents(previous.stack,item)) {
                    inventory.setItem(slot,Storage.extract(player,i,item.getCount(),false));
                    held=inventory.getItem(slot);
                    break;
                }
            }
        }
        if(previous==null || slot!=previous.slot || !ItemStack.isSameItemSameComponents(held,previous.stack))
            SELECTED.put(player,new LastHeld(slot,held.isEmpty()?ItemStack.EMPTY:held.copyWithCount(1)));
    }

    private static void arrange(ServerPlayer player,int operation,int sort) {
        if(!Storage.canOpen(player)||player.containerMenu!=player.inventoryMenu||player.isUsingItem()
                || !player.inventoryMenu.getCarried().isEmpty() || player.getPersistentData().getLong("arglasses_arrange_at")>player.level().getGameTime()) return;
        player.getPersistentData().putLong("arglasses_arrange_at",player.level().getGameTime()+8);
        int capacity=Storage.accessible(player);
        var extension=Storage.contents(player);
        var inventory=player.getInventory();
        var main=new ArrayList<ItemStack>(27);
        var extra=new ArrayList<ItemStack>(capacity);
        for(int i=9;i<36;i++) main.add(inventory.getItem(i).copy());
        for(int i=0;i<capacity;i++) extra.add(extension.getStackInSlot(i).copy());
        var favored=Favorites.items(player);
        // 收藏槽从自动任务的可操作列表剔除，整理结束后只写回对应的原始槽位。
        var mainSlots=unprotected(main,favored);
        var extraSlots=unprotected(extra,favored);
        var movableMain=selection(main,mainSlots);
        var movableExtra=selection(extra,extraSlots);
        if(operation==3) {
            for(var stack:movableMain) {
                if(stack.isEmpty()||!stack.isStackable()) continue;
                merge(stack,movableExtra);
            }
        } else {
            compact(movableMain,operation==1,sort);
            compact(movableExtra,operation==1,sort);
        }
        for(int i=0;i<mainSlots.size();i++) {
            int index=mainSlots.get(i);
            if(!ItemStack.matches(inventory.getItem(index+9),movableMain.get(i))) inventory.setItem(index+9,movableMain.get(i));
        }
        for(int i=0;i<extraSlots.size();i++) {
            int index=extraSlots.get(i);
            if(!ItemStack.matches(extension.getStackInSlot(index),movableExtra.get(i))) extension.setStackInSlot(index,movableExtra.get(i));
        }
        player.inventoryMenu.broadcastChanges();
        player.displayClientMessage(Component.translatable("smart.arglasses.sorted"),true);
    }

    private static List<Integer> unprotected(List<ItemStack> items,java.util.Set<net.minecraft.resources.ResourceLocation> favorites) {
        var indexes=new ArrayList<Integer>(items.size());
        for(int i=0;i<items.size();i++) if(!Favorites.contains(favorites,items.get(i))) indexes.add(i);
        return indexes;
    }

    private static List<ItemStack> selection(List<ItemStack> items,List<Integer> indexes) {
        var selected=new ArrayList<ItemStack>(indexes.size());
        for(int index:indexes) selected.add(items.get(index));
        return selected;
    }

    private static void compact(List<ItemStack> slots,boolean sort,int order) {
        for(int i=0;i<slots.size();i++) {
            var stack=slots.get(i);
            if(!stack.isEmpty() && stack.isStackable()) merge(stack,slots.subList(i+1,slots.size()));
        }
        if(!sort) return;
        var list=slots.stream().filter(stack -> !stack.isEmpty()).sorted(switch(order) {
            case 1 -> Comparator.comparing(stack -> stack.getItem().getDescriptionId());
            case 2 -> Comparator.<ItemStack>comparingInt(ItemStack::getCount).reversed();
            default -> Comparator.comparing(stack -> BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
        }).toList();
        for(int i=0;i<slots.size();i++) slots.set(i,i<list.size()?list.get(i):ItemStack.EMPTY);
    }

    private static void merge(ItemStack target,List<ItemStack> inputs) {
        for(var incoming:inputs) {
            if(target.getCount()>=target.getMaxStackSize()) return;
            if(incoming.isEmpty()||!ItemStack.isSameItemSameComponents(target,incoming)) continue;
            int amount=Math.min(target.getMaxStackSize()-target.getCount(),incoming.getCount());
            target.grow(amount);incoming.shrink(amount);
        }
    }
}
