package dev.arglasses.arsenal;

import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** 真实专用服务端的阶段时序、网络编解码和异常弹丸恢复用例。 */
@GameTestHolder("arglasses_arsenal")
@PrefixGameTestTemplate(false)
public final class ArsenalGameTests {
    @GameTest(template="warehouse_empty",templateNamespace="arglasses_arsenal")
    public static void missingAreaDoesNotLoad(GameTestHelper helper) {
        var level=helper.getLevel();
        var here=helper.absolutePos(new BlockPos(2,2,2));
        var missing=here.offset(1000000,0,1000000);
        helper.assertTrue(ArsenalMissions.loadedArea(level,here,4),"Loaded area rejected");
        helper.assertTrue(!level.hasChunkAt(missing) && !ArsenalMissions.loadedArea(level,missing,128) && !level.hasChunkAt(missing),"Unexpected remote chunk load");
        helper.succeed();
    }
    private ArsenalGameTests() {}

    @GameTest(template="warehouse_empty",templateNamespace="arglasses_arsenal")
    public static void mixedWavesRespectMaskAndCancel(GameTestHelper helper) {
        var units=ArsenalPlan.create(RandomSource.create(27L),10,235,12,15,ArsenalPlan.Formation.MIXED, catalog());
        helper.assertTrue(units.size()<=10 && units.stream().map(ArsenalPlan.Unit::type).distinct().count()==4,
                "Mixed formation did not include all four capabilities within budget");
        helper.assertTrue(units.stream().mapToInt(ArsenalPlan.Unit::start).max().orElse(0)>50,"No separate waves");
        for (var u:units) {
            helper.assertTrue(u.phase(u.start()+1,-1)==ArsenalPlan.Phase.ENTRY
                    && u.phase(u.fireAt()-1,-1)==ArsenalPlan.Phase.STABILIZING
                    && u.phase(u.fireAt(),-1)==ArsenalPlan.Phase.EXECUTING,"Incorrect wave phase");
            helper.assertTrue(u.phase(u.fireAt()+1,u.fireAt())==ArsenalPlan.Phase.EXIT
                    && u.phase(u.fireAt()+ArsenalPlan.EXIT,u.fireAt())==ArsenalPlan.Phase.DONE,"Cancel did not stop emission");
            helper.assertTrue(u.phase(u.start()+1,u.start()-1)==(u.start()==0?ArsenalPlan.Phase.ENTRY:ArsenalPlan.Phase.DONE),
                    "Cancelled before entry but still spawned");
        }
        var onlyAir=ArsenalPlan.create(RandomSource.create(28L),4,160,10,8,ArsenalPlan.Formation.MIXED, catalog());
        helper.assertTrue(onlyAir.stream().allMatch(u->u.type()==ArsenalPlan.Type.AIR),"Disabled categories appeared");
        helper.assertTrue(ArsenalPlan.create(RandomSource.create(29L),4,160,10,8,ArsenalPlan.Formation.LIGHT,catalog()).isEmpty(),
                "Disabled selected category appeared");
        helper.succeed();
    }

    @GameTest(template="warehouse_empty",templateNamespace="arglasses_arsenal")
    public static void staleProjectileIsRejected(GameTestHelper helper) {
        var level=helper.getLevel();
        var location=Vec3.atCenterOf(helper.absolutePos(new BlockPos(2,3,2)));
        var oldShot=new Arrow(level,location.x,location.y,location.z,new ItemStack(Items.ARROW),null);
        oldShot.getPersistentData().putUUID("XGArsenalMission",UUID.randomUUID());
        helper.assertTrue(!level.addFreshEntity(oldShot),"Unowned projectile could survive reloading");
        var normal=new Arrow(level,location.x,location.y,location.z,new ItemStack(Items.ARROW),null);
        helper.assertTrue(level.addFreshEntity(normal),"Ordinary Minecraft arrow was interrupted");
        normal.discard();
        helper.succeed();
    }

    @GameTest(template="warehouse_empty",templateNamespace="arglasses_arsenal")
    public static void noSyntheticProjection(GameTestHelper helper) {
        var catalog=dev.arglasses.arsenal.game.TaczProjection.INSTANCE.catalog(java.util.List.of(
                dev.arglasses.ARGlasses.id("invalid_test_model")));
        helper.assertTrue(catalog.isEmpty(),"Invalid client model accepted as native capability");
        helper.assertTrue(ArsenalPlan.create(RandomSource.create(31),4,160,10,15,
                ArsenalPlan.Formation.MIXED,catalog).isEmpty(),"Empty external catalog produced a projection");
        helper.succeed();
    }

    @GameTest(template="warehouse_empty",templateNamespace="arglasses_arsenal")
    public static void nativeTaczLaunchKeepsOriginAndOwner(GameTestHelper helper) {
        if (!net.neoforged.fml.ModList.get().isLoaded("tacz")) {
            helper.succeed();
            return;
        }
        var level=helper.getLevel();
        var origin=Vec3.atCenterOf(helper.absolutePos(new BlockPos(2,3,2)));
        var actor=new net.minecraft.server.level.ServerPlayer(level.getServer(),level,
                new com.mojang.authlib.GameProfile(UUID.randomUUID(),"ArsenalQA"),
                net.minecraft.server.level.ClientInformation.createDefault());
        actor.setPos(origin.add(0,0,2));
        var marker=UUID.randomUUID();
        var id=net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("tacz","m249");
        var shots=dev.arglasses.arsenal.game.TaczProjection.INSTANCE.prepare(actor,id,origin,origin.add(3,0,0),marker,0);
        helper.assertTrue(!shots.isEmpty(),"TaCZ installed but native muzzle adapter did not prepare ammunition");
        helper.assertTrue(shots.stream().allMatch(shot->shot instanceof dev.arglasses.arsenal.game.TaczProjection.GuardedBullet
                && shot.position().equals(origin) && shot.getOwner()==actor && !shot.isAddedToLevel()
                && marker.equals(shot.getPersistentData().getUUID("XGArsenalMission"))),
                "Native projectile lost the virtual muzzle, real owner or task identity");
        shots.forEach(net.minecraft.world.entity.Entity::discard);
        helper.succeed();
    }

    @GameTest(template="warehouse_empty",templateNamespace="arglasses_arsenal")
    public static void nativeVehicleCannonUsesHostShell(GameTestHelper helper) {
        if (!net.neoforged.fml.ModList.get().isLoaded("superbwarfare")) {
            helper.succeed();
            return;
        }
        var level=helper.getLevel();
        var origin=Vec3.atCenterOf(helper.absolutePos(new BlockPos(2,3,2)));
        var actor=new net.minecraft.server.level.ServerPlayer(level.getServer(),level,
                new com.mojang.authlib.GameProfile(UUID.randomUUID(),"ArsenalVehicleQA"),
                net.minecraft.server.level.ClientInformation.createDefault());
        var adapter=dev.arglasses.arsenal.game.SuperbProjection.INSTANCE;
        for (var profile:ProjectionAirframe.hosts()) {
            var id=profile.id();
            var marker=UUID.randomUUID();
            var shells=adapter.prepare(actor,id,origin,origin.add(3,0,0),marker,0);
            helper.assertTrue(shells.size()==1,"Missing native shell for "+id);
            var shot=shells.getFirst();
            helper.assertTrue(shot instanceof dev.arglasses.arsenal.game.SuperbProjection.GuardedShell
                    && shot.position().equals(origin) && shot.getOwner()==actor && !shot.isAddedToLevel()
                    && marker.equals(shot.getPersistentData().getUUID("XGArsenalMission")),
                    "Vehicle cannon lost its safe original origin and owner");
            shot.discard();
        }
        helper.succeed();
    }

    @GameTest(template="warehouse_empty",templateNamespace="arglasses_arsenal")
    public static void fixedProjectionFramesAndAim(GameTestHelper helper) {
        for (var type:ArsenalPlan.Type.values()) {
            var unit=new ArsenalPlan.Unit(type,dev.arglasses.ARGlasses.id("pose_test"),.9f,9,9,0,90,0);
            var body=unit.forward(40);
            helper.assertTrue(unit.offset(40).equals(unit.offset(90)),"Static projection drift");
            for (Vec3 direction:java.util.List.of(new Vec3(1,.42,0),new Vec3(0,-.25,-1),new Vec3(-1,0,0),new Vec3(0,0,1))) {
                var aim=direction.normalize();
                helper.assertTrue(ProjectionPose.transform(ProjectionPose.FORWARD,aim).distanceTo(aim)<.00001,
                        "Host-local muzzle does not follow aim");
                var point=ProjectionPose.muzzle(unit,Vec3.ZERO,body,aim);
                helper.assertTrue(Double.isFinite(point.lengthSqr()) && point.lengthSqr()>0,"Missing calibrated muzzle");
            }
        }
        helper.succeed();
    }

    @GameTest(template="warehouse_empty",templateNamespace="arglasses_arsenal")
    public static void fixedAnchorsAndCollisionBounds(GameTestHelper helper) {
        var aircraft = ProjectionAirframe.hosts().stream().filter(p -> p.type() == ArsenalPlan.Type.AIR).toList();
        for (var profile : aircraft) {
            var route = new ArsenalPlan.Route(new Vec3(-31,19,7), java.util.List.of(), .2f);
            var unit = new ArsenalPlan.Unit(profile.type(), profile.id(), 0, profile.rotorcraft() ? 21 : 41,
                    profile.rotorcraft() ? 16 : 23, 12, 166, 0, route);
            for(int t=unit.start();t<=unit.doneFiring()+ArsenalPlan.EXIT;t++){
                if(profile.rotorcraft()) helper.assertTrue(unit.position(t,-1).equals(route.anchor()),"Hover drift");
                else {
                    if(t>42 && t<42+ArsenalPlan.EXIT) helper.assertTrue(unit.position(t,42).equals(unit.position(t,-1)) && unit.position(t,42).distanceToSqr(unit.position(t-1,42))>0 && unit.forward(t,42).equals(unit.forward(t,-1)),"Dissolve interrupted flight");
                    if(t<unit.doneFiring()+ArsenalPlan.EXIT) helper.assertTrue(unit.position(t+1,-1).subtract(unit.position(t,-1)).normalize().dot(unit.forward(t+.5))>.9999,"Heading mismatch");
                }
                helper.assertTrue(Math.abs(unit.forward(t).length()-1)<1e-5,"Invalid orientation");
            }
            helper.assertTrue(!ProjectionLayout.viewClear(new Vec3(profile.radius()*2, 1, 0),Vec3.ZERO,
                    new Vec3(1,0,0), profile.radius()), "Aircraft entered spectator safety envelope");
            helper.assertTrue(ProjectionLayout.viewClear(new Vec3(10,30,0),Vec3.ZERO,
                    new Vec3(1,0,0), 2), "Open side lane wrongly rejected");
        }
        helper.succeed();
    }

    @GameTest(template="warehouse_empty",templateNamespace="arglasses_arsenal")
    public static void blockedChassisDoesNotFire(GameTestHelper helper) {
        var profile = ProjectionAirframe.hosts().stream().filter(p -> p.type() == ArsenalPlan.Type.GROUND).findFirst().orElseThrow();
        var unit = new ArsenalPlan.Unit(profile.type(), profile.id(), 0, 6, 0, 2, 86, 1,
                new ArsenalPlan.Route(Vec3.ZERO, java.util.List.of(0f), 0));
        var block = helper.absolutePos(new BlockPos(3,3,3));
        var level = helper.getLevel();
        level.setBlockAndUpdate(block, net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
        var point = Vec3.atBottomCenterOf(block).subtract(0,.6,0);
        helper.assertTrue(!ProjectionLayout.clearToOperate(level, point, unit, unit.fireAt()),
                "Chassis intersecting an obstacle could fire");
        helper.succeed();
    }

    private static java.util.List<ArsenalPlan.Content> catalog() {
        return java.util.Arrays.stream(ArsenalPlan.Type.values())
                .map(type->new ArsenalPlan.Content(dev.arglasses.ARGlasses.id("test_"+type.ordinal()),type)).toList();
    }

    @GameTest(template="warehouse_empty",templateNamespace="arglasses_arsenal")
    public static void serverSnapshotCodec(GameTestHelper helper) {
        var point=helper.absolutePos(new BlockPos(3,1,2));
        var units=ArsenalPlan.create(RandomSource.create(25),6,235,14,15,ArsenalPlan.Formation.MIXED, catalog()).stream()
                .map(u -> u.place(u.angle(), u.orbit(), u.altitude(), u.start(), u.duration(),
                        new ArsenalPlan.Route(new Vec3(2.75, 4.5, -.125), u.type() == ArsenalPlan.Type.GROUND
                                ? java.util.List.of(1.25f) : java.util.List.of(), .15f))).toList();
        var state=new ArsenalNetwork.State(ArsenalNetwork.Reply.SNAPSHOT,UUID.randomUUID(),UUID.randomUUID(),
                helper.getLevel().dimension().location(),point,512,40,39,units);
        var buf=new net.minecraft.network.RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(),helper.getLevel().registryAccess());
        try {
            var request=new ArsenalNetwork.Request(ArsenalNetwork.Action.START,ArsenalNetwork.Source.MAP,point,512,ArsenalPlan.Formation.MIXED,-1,java.util.List.of());
            ArsenalNetwork.Request.CODEC.encode(buf,request);
            helper.assertTrue(request.equals(ArsenalNetwork.Request.CODEC.decode(buf)),"Radius truncated");
            ArsenalNetwork.State.CODEC.encode(buf,state);
            var after=ArsenalNetwork.State.CODEC.decode(buf);
            // 快照往返后逐个检查真实分配格式，避免空路线测试掩盖时间偏移。
            for(var unit:after.units()) {
                Vec3 anchor=unit.route().anchor();
                for(double t=unit.start();t<=unit.doneFiring()+ArsenalPlan.EXIT;t+=.5) {
                    helper.assertTrue(unit.position(t,-1).equals(anchor) && unit.position(t,39).equals(anchor),
                            "Snapshot projection moved during playback or cancellation");
                }
            }
            helper.assertTrue(after.equals(state) && !buf.isReadable(),"Snapshot did not round-trip exactly");
        } finally { buf.release(); }
        helper.succeed();
    }
}
