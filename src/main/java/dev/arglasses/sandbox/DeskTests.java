package dev.arglasses.sandbox;

import dev.arglasses.core.permission.DevicePermission;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.server.level.*;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("arglasses_table")
@PrefixGameTestTemplate(false)
public final class DeskTests {
    static final BlockPos ORIGIN=new BlockPos(1,1,1);
    static Desk.Node place(GameTestHelper h){
        h.setBlock(ORIGIN,Desk.BLOCK.get());
        return (Desk.Node)h.getLevel().getBlockEntity(h.absolutePos(ORIGIN));
    }
    static ServerPlayer user(GameTestHelper h){
        var l=h.getLevel();
        var p=net.neoforged.neoforge.common.util.FakePlayerFactory.get(l,new com.mojang.authlib.GameProfile(UUID.randomUUID(),"TableQA"));
        p.setPos(net.minecraft.world.phys.Vec3.atCenterOf(h.absolutePos(ORIGIN)).add(0,1,0));return p;
    }
    @GameTest(template="desk_empty",templateNamespace="arglasses_table")
    public static void credentials(GameTestHelper h){
        var n=place(h);var p=user(h);n.owner=UUID.randomUUID();
        h.assertTrue(!n.can(p,DevicePermission.CONTROL),"Private access");
        n.access=1;
        h.assertTrue(n.can(p,DevicePermission.VIEW)&&!n.can(p,DevicePermission.CONTROL),"Read-only escalation");
        n.access=2;
        h.assertTrue(n.can(p,DevicePermission.CONTROL)&&!n.can(p,DevicePermission.CONFIGURE),"Public configure");
        new Desk.Edit(n.getBlockPos(),UUID.randomUUID(),Desk.Action.POWER,0,ORIGIN).handle(p);
        h.assertTrue(!n.active(),"Wrong device");
        h.succeed();
    }
    @GameTest(template="desk_empty",templateNamespace="arglasses_table")
    public static void persist(GameTestHelper h){
        var n=place(h);var p=user(h);n.owner=p.getUUID();
        new Desk.Edit(n.getBlockPos(),n.id,Desk.Action.WIDTH,Integer.MAX_VALUE,ORIGIN).handle(p);
        h.assertTrue(n.span==4096,"Range limit");
        n.toggle();var r=h.getLevel().registryAccess();
        var copy=new Desk.Node(n.getBlockPos(),n.getBlockState());
        copy.loadWithComponents(n.saveWithFullMetadata(r),r);
        h.assertTrue(copy.id.equals(n.id)&&copy.owner.equals(n.owner)&&copy.active()&&copy.span==4096&&copy.center.equals(n.center),"Persistence");
        h.succeed();
    }
    @GameTest(template="desk_empty",templateNamespace="arglasses_table")
    public static void remoteArea(GameTestHelper h){
        var n=place(h);var p=user(h);n.owner=p.getUUID();
        var remote=n.getBlockPos().offset(800000,0,500000);
        new Desk.Edit(n.getBlockPos(),n.id,Desk.Action.RESCAN,0,remote).handle(p);
        h.assertTrue(n.active()&&n.center.equals(remote)&&!h.getLevel().hasChunkAt(remote),"Remote region loaded or lost");
        h.succeed();
    }
    @GameTest(template="desk_empty",templateNamespace="arglasses_table")
    public static void strips(GameTestHelper h){
        var n=place(h);var p=user(h);n.owner=p.getUUID();
        var base=n.center;float scale=n.size/n.span;
        new Desk.Edit(n.getBlockPos(),n.id,Desk.Action.WEST,Integer.MAX_VALUE,base).handle(p);
        h.assertTrue(n.rim.west()==128&&n.rim.east()==0&&n.center.equals(base)&&scale==n.size/n.span,"Anchor moved");
        h.runAfterDelay(2,()->{
            new Desk.Edit(n.getBlockPos(),n.id,Desk.Action.SOUTH,1,base).handle(p);
            var copy=new Desk.Node(n.getBlockPos(),n.getBlockState());var r=h.getLevel().registryAccess();
            copy.loadWithComponents(n.saveWithFullMetadata(r),r);
            h.assertTrue(copy.rim.equals(new Desk.Rim(128,0,0,128)),"Strips lost");
            h.assertTrue(!copy.rim.fits(4096,2,4096,16)&&!copy.rim.fits(256,16,4096,16),"Oversize");
            var old=n.saveWithFullMetadata(r);old.remove("Strips");copy.loadWithComponents(old,r);
            h.assertTrue(copy.rim.equals(Desk.Rim.ZERO),"Legacy data");h.succeed();
        });
    }
    @GameTest(template="desk_empty",templateNamespace="arglasses_table")
    public static void upgrade(GameTestHelper h){
        var n=place(h);var p=user(h);n.owner=p.getUUID();
        var stack=dev.arglasses.equipment.Equipment.stack(dev.arglasses.equipment.GlassesKind.LEFT);
        stack.set(dev.arglasses.upgrade.Upgrades.LEVELS.get(),dev.arglasses.upgrade.ModuleLevels.EMPTY.with(dev.arglasses.upgrade.UpgradeModule.SCAN_CAPACITY,5));
        p.setData(dev.arglasses.equipment.Equipment.WORN,stack);
        h.assertTrue(Desk.extent(p)==65536&&Desk.physical(p)==64,"Tier");
        var center=n.center;float scale=n.size/n.span;
        new Desk.Edit(n.getBlockPos(),n.id,Desk.Action.GROW,0,center).handle(p);
        h.assertTrue(n.span==512&&n.size/n.span==scale&&n.center.equals(center),"Expansion");
        h.succeed();
    }
}
