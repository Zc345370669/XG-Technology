package dev.arglasses.display;

import dev.arglasses.projection.ProjectionSettings;
import dev.arglasses.projection.SpatialPlane;
import java.nio.file.Files;
import org.joml.Vector2f;

/** 验证配置迁移、分层动画和厚面板的边界及反投影。 */
public final class SpatialUpgradeChecks {
    public static void main(String[] args) throws Exception {
        var file = Files.createTempFile("arglasses-projection", ".properties");
        try {
            Files.writeString(file, "space.adaptiveLight=false\nmaterial.background=0.22\nenabled.lead=false\n");
            var saved = ProjectionSettings.load(file);
            require(new ProjectionSettings().enabled.contains(ProjectionSettings.Feature.LEAD));
            require(!saved.enabled.contains(ProjectionSettings.Feature.LEAD));
            require(!saved.adaptiveLight && saved.panelBackground == .22f && saved.startupAnimation);
            saved.startupSpeed = 1.6f;
            saved.lightResponse = 7;
            saved.save(file);
            var roundTrip = ProjectionSettings.load(file);
            require(roundTrip.startupSpeed == 1.6f && roundTrip.lightResponse == 7 && !roundTrip.adaptiveLight);
        } finally {
            Files.deleteIfExists(file);
        }
        var boot = new ProjectionStartup();
        var world = new Object();
        boot.update(world, true, 1000);
        require(boot.visibility(1170, 1, .8f, 100) == 1);
        require(boot.visibility(1170, 1, .8f, 80) > boot.visibility(1170, 1, .8f, 20));
        require(boot.visibility(1900, 1, .8f, 20) == 1);
        boot.update(world, false, 1950);
        require(boot.visibility(1950, 1, .8f, 20) == 1 && boot.offset(2020, 1, 1) == 0);
        boot.update(world, true, false, 2090);
        boot.update(world, true, true, 3500);
        require(boot.visibility(3550, 1, .8f, 20) < .3f);
        require(EnvironmentLight.sample(0, 0, 0, false, 1, true, 0).border() == 1);
        require(EnvironmentLight.sample(0, 0, 0, false, 1, true, 1).border() < 1);
        var plane = SpatialPlane.create(20, 15, -25, 2, 20, -36, 13, 375, 160)
                .fit(98, 50, 22, 120, 92, 3, new Vector2f());
        for (int x : new int[]{-98, 98}) for (int y : new int[]{-50, 50}) for (int z : new int[]{0, 22}) {
            var point = plane.project(x, y, z);
            require(point.x() >= 2.99f && point.x() <= 117.01f && point.y() >= 2.99f && point.y() <= 89.01f);
        }
        var point = plane.project(16, 23);
        var hit = plane.intersect(point.x(), point.y());
        require(Math.abs(hit.x()-16) < .001 && Math.abs(hit.y()-23) < .001);
        dev.arglasses.physics.PlatformMotionChecks.run();
        System.out.println("PASS phase19 profile migration, lighting, startup priority, viewport and inverse projection");
    }

    private static void require(boolean condition) {
        if (!condition) throw new AssertionError("阶段十九回归检查失败");
    }
}
