package dev.arglasses.hologram;

import dev.arglasses.projection.ProjectionSettings;
import dev.arglasses.projection.SpatialPlane;
import java.nio.file.Files;
import org.joml.Vector2f;

public final class FeedbackChecks {
    public static void main(String[] args) throws Exception {
        var response = new PhysicalResponse();
        for (int i = 0; i < 40; i++) response.advance(.016f,.3f,0,.35f,0,0,.8f,.95f,.65f);
        require(response.x() < -2 && response.depth() < -2 && response.roll() < -.5);
        for (int i = 0; i < 80; i++) response.impulse(8,4,2,true);
        response.advance(.08f,0,0,0,0,0,.8f,.95f,.65f);
        require(Math.abs(response.x()) <= 14 && Math.abs(response.y()) <= 12);
        for (int i = 0; i < 160; i++) response.advance(.016f,0,0,0,0,0,.8f,.95f,.65f);
        require(Math.abs(response.x()) < .05 && Math.abs(response.depth()) < .05);
        require(PhysicalResponse.layerWeight(5) > PhysicalResponse.layerWeight(125));
        var fast = new PhysicalResponse();
        var slow = new PhysicalResponse();
        for (int i=0;i<90;i++) fast.advance(1/90f,.4f,0,.4f,4,1,.8f,.95f,.65f);
        for (int i=0;i<30;i++) slow.advance(1/30f,.4f,0,.4f,4,1,.8f,.95f,.65f);
        require(Math.abs(fast.x()-slow.x()) < .15);

        var hover = new HologramInteraction();
        hover.update(4,1000,1,true);
        require(hover.depth(4,5,4)<0 && hover.depth(5,5,4)==0);
        hover.press(4,1000);
        hover.update(4,1030,1,true);
        require(hover.pulse(4,1030)>0 && HologramInteraction.clickPressure(30,1)>0);
        hover.update(5,1050,1,true);
        require(hover.hover(4)>0 && hover.hover(5)>0);
        hover.update(-1,1100,1,false);
        require(hover.depth(4,5,4)==0 && hover.depth(5,5,4)==0);
        var plane = SpatialPlane.create(21,45,-10,1.4f,24,-30,10,330,240);
        for (float depth : new float[]{-8,-3,0,4}) {
            var pixel = plane.project(122,33,depth);
            var point = plane.intersect(pixel.x(),pixel.y(),depth,new Vector2f());
            require(Math.abs(point.x-122)<.005 && Math.abs(point.y-33)<.005);
        }
        var path = Files.createTempFile("arglasses-feedback", ".properties");
        try {
            Files.writeString(path,"space.parallax_preset=LOW\n");
            var settings = ProjectionSettings.load(path);
            require(settings.physicsFeedback && settings.hoverFeedback && settings.parallax==ProjectionSettings.Parallax.LOW);
            settings.hoverFeedback=false;
            settings.recoverySpeed=.38f;
            settings.save(path);
            settings=ProjectionSettings.load(path);
            require(!settings.hoverFeedback && settings.recoverySpeed==.38f);
        } finally { Files.deleteIfExists(path); }
        System.out.println("PASS v0.19 motion bounds, frame variance, layered gain, hover, raised-face ray inversion and configuration");
    }

    private static void require(boolean condition) {
        if (!condition) throw new AssertionError("物理反馈或三维交互回归失败");
    }
}
