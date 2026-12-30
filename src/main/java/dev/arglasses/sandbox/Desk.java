package dev.arglasses.sandbox;

import java.util.*;
import dev.arglasses.ARGlasses;
import dev.arglasses.core.permission.DevicePermission;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.*;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.*;
import net.minecraft.world.phys.shapes.*;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.*;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Physical terminal. Only configuration crosses the wire, never additional chunks. */
public final class Desk extends Block implements EntityBlock {
    static final BooleanProperty ACTIVE=BooleanProperty.create("active");
    private static final DeferredRegister.Blocks BLOCKS=DeferredRegister.createBlocks(ARGlasses.ID);
    private static final DeferredRegister.Items ITEMS=DeferredRegister.createItems(ARGlasses.ID);
    private static final DeferredRegister<BlockEntityType<?>> TYPES=DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE,ARGlasses.ID);
    public static final DeferredBlock<Desk> BLOCK=BLOCKS.register("sandbox",Desk::new);
    public static final DeferredItem<BlockItem> ITEM=ITEMS.registerSimpleBlockItem(BLOCK);
    static final DeferredHolder<BlockEntityType<?>,BlockEntityType<Node>> TYPE=TYPES.register("sandbox",
        ()->BlockEntityType.Builder.of(Node::new,BLOCK.get()).build(null));
    public static void register(IEventBus bus){
        BLOCKS.register(bus);ITEMS.register(bus);TYPES.register(bus);bus.addListener(Desk::network);
    }
    private Desk(){
        super(Properties.of().strength(3,7).sound(SoundType.COPPER).noOcclusion().lightLevel(s->s.getValue(ACTIVE)?12:3));
        registerDefaultState(stateDefinition.any().setValue(ACTIVE,false));
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> b){b.add(ACTIVE);}
    @Override protected VoxelShape getShape(BlockState state,BlockGetter level,BlockPos p,CollisionContext context){
        return Shapes.or(box(1,0,1,15,3,15),box(3,3,3,13,10,13),box(0,10,0,16,14,16));
    }
    @Override public Node newBlockEntity(BlockPos p,BlockState s){return new Node(p,s);}
    @Override public void setPlacedBy(Level level,BlockPos pos,BlockState state,LivingEntity by,ItemStack stack){
        if(!level.isClientSide && by!=null && level.getBlockEntity(pos) instanceof Node n){
            n.owner=by.getUUID();n.center=pos;n.sync();
        }
    }
    @Override protected InteractionResult useWithoutItem(BlockState state,Level level,BlockPos pos,Player player,BlockHitResult hit){
        if(!level.isClientSide && level.getBlockEntity(pos) instanceof Node n){
            if(!n.can(player,DevicePermission.CONTROL))player.displayClientMessage(Component.translatable("xg.desk.denied"),true);
            else{
                n.toggle();
                player.displayClientMessage(Component.translatable(n.active()?"xg.desk.on":"xg.desk.off"),true);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
    // Immutable additional strips, in map blocks, relative to the unchanged device origin.
    record Rim(int west,int east,int north,int south) {
        static final Rim ZERO=new Rim(0,0,0,0);
        int extra(){return Math.max(west+east,north+south);}
        boolean fits(int width,float size,int blocks,int metres){
            return width+extra()<=blocks && size*(width+extra())<=metres*width+.001;
        }
        Rim extend(Action a,int step){
            return new Rim(Math.max(0,west+(a==Action.WEST?step:0)),Math.max(0,east+(a==Action.EAST?step:0)),
                Math.max(0,north+(a==Action.NORTH?step:0)),Math.max(0,south+(a==Action.SOUTH?step:0)));
        }
    }
    public static final class Node extends BlockEntity {
        UUID owner,id=UUID.randomUUID();
        BlockPos center;
        int span=256; Rim rim=Rim.ZERO;
        float size=3.6f;
        long start;
        int access; // private, public view, public control
        long last=Long.MIN_VALUE;
        public Node(BlockPos p,BlockState state){super(TYPE.get(),p,state);center=p;}
        boolean active(){return getBlockState().getValue(ACTIVE);}
        boolean can(Player p,DevicePermission op){
            if(p==null)return false;
            if(p instanceof ServerPlayer sp && dev.arglasses.core.permission.DeviceAccess.allows(sp,id,owner,op))return true;
            return p.getUUID().equals(owner)||p.hasPermissions(2)||
                (op==DevicePermission.VIEW&&access>=1)||(op==DevicePermission.CONTROL&&access==2);
        }
        void toggle(){
            start=level.getGameTime();
            level.setBlock(worldPosition,getBlockState().cycle(ACTIVE),3);
            sync();
        }
        void sync(){setChanged();level.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),3);}
        @Override protected void saveAdditional(CompoundTag tag,HolderLookup.Provider r){
            super.saveAdditional(tag,r);
            if(owner!=null)tag.putUUID("Owner",owner);
            tag.putUUID("Device",id);tag.putLong("Center",center.asLong());tag.putLong("Started",start);
            tag.putIntArray("Strips",new int[]{rim.west,rim.east,rim.north,rim.south});
            tag.putInt("Width",span);tag.putFloat("Size",size);tag.putInt("Access",access);
        }
        @Override protected void loadAdditional(CompoundTag tag,HolderLookup.Provider r){
            super.loadAdditional(tag,r);
            if(tag.hasUUID("Owner"))owner=tag.getUUID("Owner");
            if(tag.hasUUID("Device"))id=tag.getUUID("Device");
            if(tag.contains("Center"))center=BlockPos.of(tag.getLong("Center"));
            span=Math.clamp(tag.getInt("Width"),16,65536);
            size=Float.isFinite(tag.getFloat("Size"))?Math.clamp(tag.getFloat("Size"),1f,64f):3.6f;
            int[] edges=tag.getIntArray("Strips");
            rim=Rim.ZERO;
            if(edges.length==4&&Arrays.stream(edges).allMatch(i->i>=0&&i<=65536)){
                Rim candidate=new Rim(edges[0],edges[1],edges[2],edges[3]);
                if(candidate.fits(span,size,65536,64))rim=candidate;
            }
            access=Math.clamp(tag.getInt("Access"),0,2);start=tag.getLong("Started");
        }
        @Override public CompoundTag getUpdateTag(HolderLookup.Provider r){return saveWithoutMetadata(r);}
        @Override public ClientboundBlockEntityDataPacket getUpdatePacket(){return ClientboundBlockEntityDataPacket.create(this);}
    }
    static int tier(Player p){
        return Math.clamp(dev.arglasses.upgrade.Upgrades.level(p, dev.arglasses.upgrade.UpgradeModule.SCAN_CAPACITY)-1,0,4);
    }
    static int extent(Player p){return 4096<<tier(p);}
    static int physical(Player p){return 16+12*tier(p);}
    enum Action { RESCAN, WIDTH, SIZE, SHARE, POWER, GROW, WEST, EAST, NORTH, SOUTH }
    record Edit(BlockPos pos,UUID id,Action action,int value,BlockPos center) implements CustomPacketPayload {
        static final Type<Edit> TYPE=new Type<>(ARGlasses.id("table_edit"));
        static final StreamCodec<RegistryFriendlyByteBuf,Edit> STREAM=StreamCodec.of((b,e)->{
            b.writeBlockPos(e.pos);b.writeUUID(e.id);b.writeEnum(e.action);b.writeInt(e.value);b.writeBlockPos(e.center);
        },b->new Edit(b.readBlockPos(),b.readUUID(),b.readEnum(Action.class),b.readInt(),b.readBlockPos()));
        public Type<Edit> type(){return TYPE;}
        void handle(ServerPlayer p){
            var l=p.serverLevel();
            if(p.isSpectator()||!p.isAlive()||!pos.closerToCenterThan(p.position(),12)||!l.hasChunkAt(pos)
                ||!(l.getBlockEntity(pos) instanceof Node n)||!n.id.equals(id))return;
            if(!n.can(p,action==Action.SHARE?DevicePermission.CONFIGURE:DevicePermission.CONTROL)){
                p.displayClientMessage(Component.translatable("xg.desk.denied"),true);return;
            }
            if(n.last==l.getGameTime())return;
            n.last=l.getGameTime();
            switch(action){
                case POWER -> {n.toggle();return;}
                case SHARE -> n.access=(n.access+1)%3;
                case WIDTH -> {
                    int span=Math.clamp(value,16,extent(p));
                    if(!n.rim.fits(span,n.size,extent(p),physical(p)))return;
                    n.span=span;
                }
                case SIZE -> {
                    float size=Math.clamp(value,10,physical(p)*10)*.1f;
                    if(!n.rim.fits(n.span,size,extent(p),physical(p)))return;
                    n.size=size;
                }
                case WEST,EAST,NORTH,SOUTH -> {
                    Rim candidate=n.rim.extend(action,(value<0?-1:1)*Math.max(16,n.span/32*16));
                    if(!candidate.fits(n.span,n.size,extent(p),physical(p))){
                        p.displayClientMessage(Component.translatable("xg.desk.limit"),true);return;
                    }
                    n.rim=candidate;
                }
                case GROW -> {
                    if(!n.rim.fits(n.span*2,n.size*2,extent(p),physical(p)))return;
                    n.span*=2;n.size*=2;
                }
                case RESCAN -> {
                    if(l.isOutsideBuildHeight(center)||!l.getWorldBorder().isWithinBounds(center))return;
                    n.center=center;n.start=l.getGameTime();if(!n.active()){n.toggle();return;}
                }
            }
            n.sync();
        }
    }
    static void network(RegisterPayloadHandlersEvent e){
        e.registrar("table-1").playToServer(Edit.TYPE,Edit.STREAM,(packet,ctx)->{
            if(ctx.player() instanceof ServerPlayer player)packet.handle(player);
        });
    }
}
