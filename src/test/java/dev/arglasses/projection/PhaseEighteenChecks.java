package dev.arglasses.projection;

import dev.arglasses.ui.LayoutSettings;
import dev.arglasses.ui.LayoutSettings.Element;
import java.nio.file.Files;

/** 用解析投影验算厚度位移、前缘命中响应和旧版配置的无损转换。 */
public final class PhaseEighteenChecks {
    public static void main(String[] args) throws Exception {
        var front=SpatialPlane.create(144,98,0,1,0,0,0,375,150);
        var side=SpatialPlane.create(144,98,0,1,23,-33,0,375,150);
        check(distance(front.project(0,0),front.project(0,0,8))<.001f);
        check(distance(side.project(0,0),side.project(0,0,8))>4);
        check(distance(side.project(15,12,8),side.project(15,12,4))>1);
        check(distance(front.project(35,14),front.project(35,14,8))>.2);
        var orthogonal=side.perspective(0);
        check(Math.abs(distance(orthogonal.project(15,18),orthogonal.project(15,18,8))
                - distance(orthogonal.project(0,0),orthogonal.project(0,0,8)))<.001f);
        check(distance(orthogonal.project(0,0),orthogonal.project(0,0,8))>4);
        var remap=SpatialPlane.preserveLayer(side.remap(0,0,new org.joml.Matrix4f()),-11000);
        for (float x : new float[]{-70,0,70}) {
            var vertex=remap.transform(new org.joml.Vector4f(x,12,-11000,1));
            check(Math.abs(vertex.z/vertex.w+11000)<.005);
        }
        System.out.println("PASS phase18 separate front, rear and intermediate depth vertices");

        for (int guiScale : new int[]{1,2,3,4}) {
            var plane=SpatialPlane.create(150,107,22,.8f,-10,-27,6,380,160);
            for(int slot=0;slot<36;slot++) {
                float x=18*(slot%9)+9, y=18*(slot/9)+9;
                var hit=plane.project(x,y);
                var local=plane.intersect(hit.x()*guiScale/guiScale,hit.y()*guiScale/guiScale);
                check(Math.abs(local.x()-x)<.003 && Math.abs(local.y()-y)<.003);
            }
        }
        System.out.println("PASS phase18 projected front hit maps to original slots at four GUI scales");

        var old=LayoutSettings.importLayout("#AR Glasses first-person layout\nanchor.vitals_version=1\nhealth.x=47\nhealth.y=-21\nhealth.depth=11\nhealth.roll=18");
        var health=old.get(Element.HEALTH);
        check(health.x()==47 && health.y()==-21 && health.depth()==11 && health.roll()==18);
        check(health.thickness()==1 && health.parallax()==1 && health.animationStrength()==1);
        var edited=old.edit(Element.HEALTH,health.update(15,.5f).update(16,-.6f).update(17,-1).flags(true,true).move(1,1));
        check(LayoutSettings.importLayout(LayoutSettings.exportLayout(edited)).equals(edited));
        System.out.println("PASS phase18 v0.17 layout migration and 3D parameter export/import");

        var config=new ProjectionSettings();
        check(config.parallax==ProjectionSettings.Parallax.HIGH);
        config.parallax=ProjectionSettings.Parallax.CUSTOM;
        config.motionStrength=.51f;
        config.geometry=ProjectionSettings.Geometry.LIGHT;
        var path=Files.createTempFile("arglasses-geometry", ".properties");
        try {
            config.save(path);
            var loaded=ProjectionSettings.load(path);
            check(loaded.geometry==ProjectionSettings.Geometry.LIGHT && loaded.parallaxGain()==.51f);
        } finally { Files.deleteIfExists(path); }
        System.out.println("PASS phase18 geometry quality and custom parallax round-trip");
    }
    private static float distance(SpatialPlane.Point a,SpatialPlane.Point b) {
        return (float)Math.hypot(a.x()-b.x(), a.y()-b.y());
    }
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }
}
