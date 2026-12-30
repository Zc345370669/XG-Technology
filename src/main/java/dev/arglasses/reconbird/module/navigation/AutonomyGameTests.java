package dev.arglasses.reconbird.module.navigation;

import dev.arglasses.reconbird.registry.BirdEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** 第39阶段定向用例，以真实服务端世界校验避障和任务存档。 */
@GameTestHolder("arglasses_autonomy")
@PrefixGameTestTemplate(false)
public final class AutonomyGameTests {
    private AutonomyGameTests() {}

    @GameTest(template = "warehouse_empty", templateNamespace = "arglasses_autonomy")
    public static void persistentQueueAndSettings(GameTestHelper helper) {
        var bird = BirdEntities.RECON_BIRD.get().create(helper.getLevel());
        var start = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 3, 1)));
        bird.setPos(start);
        var expected = new AutonomyModule.Settings(AutonomyModule.Behavior.PATROL, AutonomyModule.Behavior.RETURN,
                true, 12, 18, 10, false);
        BirdCommandService.autonomy(bird).configure(bird, expected);
        var patrol = bird.getBirdModules().require("patrol_return", PatrolReturnModule.class);
        var route = java.util.List.of(start.add(2,2,0), start.add(5,2,0));
        helper.assertTrue(patrol.startPatrol(bird, route, false), "Finite route rejected");
        var progress = new CompoundTag();
        patrol.save(progress);
        progress.putInt("Index", 1);
        progress.putInt("Waiting", 20);
        patrol.load(progress);
        var track = new CompoundTag();
        var target = java.util.UUID.randomUUID();
        track.putUUID("Target", target);
        track.putString("Dimension", helper.getLevel().dimension().location().toString());
        track.putDouble("X", start.x);
        track.putDouble("Y", start.y);
        track.putDouble("Z", start.z);
        track.putInt("Lost", 11);
        bird.targetTracker().load(track);
        var saved = new CompoundTag();
        bird.addAdditionalSaveData(saved);

        var restored = BirdEntities.RECON_BIRD.get().create(helper.getLevel());
        restored.setPos(start);
        restored.readAdditionalSaveData(saved);
        var resumed = restored.getBirdModules().require("patrol_return", PatrolReturnModule.class);
        var again = new CompoundTag();
        resumed.save(again);
        helper.assertTrue(resumed.waypointIndex() == 1 && resumed.waypoints().equals(route)
                && !again.getBoolean("Repeat") && again.getInt("Waiting") == 20, "Route progress changed after reload");
        helper.assertTrue(BirdCommandService.autonomy(restored).settings().equals(expected),
                "Device lost its settings on reload");
        helper.assertTrue(!restored.targetTracker().targetVisible()
                && restored.targetTracker().save().getUUID("Target").equals(target),
                "Saved tracking data must survive but stay hidden until checked");
        restored.suspendOwnerControl();
        helper.assertTrue(restored.waitingForOwner() && resumed.waypointIndex() == 1 && resumed.waypoints().equals(route),
                "Owner loss discarded mission");
        helper.succeed();
    }

    @GameTest(template = "warehouse_empty", templateNamespace = "arglasses_autonomy")
    public static void blockedRouteChoosesDetour(GameTestHelper helper) {
        var bird = BirdEntities.RECON_BIRD.get().create(helper.getLevel());
        var origin = helper.absolutePos(BlockPos.ZERO);
        var chunk = new net.minecraft.world.level.ChunkPos(origin);
        var startBlock = new BlockPos(chunk.getMinBlockX()+3, origin.getY()+14, chunk.getMinBlockZ()+8);
        var start = Vec3.atBottomCenterOf(startBlock);
        var target = start.add(9,0,0);
        bird.setPos(start);
        helper.getLevel().setBlockAndUpdate(startBlock.offset(4,0,0), Blocks.STONE.defaultBlockState());
        helper.getLevel().setBlockAndUpdate(startBlock.offset(4,1,0), Blocks.STONE.defaultBlockState());
        helper.assertTrue(PatrolDetourPlanner.corridor(bird, start, target) == PatrolDetourPlanner.Status.BLOCKED,
                "Direct corridor did not detect the wall");
        var detour = PatrolDetourPlanner.plan(bird, start, target);
        helper.assertTrue(detour.status() == PatrolDetourPlanner.Status.DETOUR
                && PatrolDetourPlanner.corridor(bird, start, detour.waypoint()) == PatrolDetourPlanner.Status.CLEAR
                && PatrolDetourPlanner.corridor(bird, detour.waypoint(), target) == PatrolDetourPlanner.Status.CLEAR,
                "No clear two-leg detour around a real wall: " + detour);
        helper.succeed();
    }
}
