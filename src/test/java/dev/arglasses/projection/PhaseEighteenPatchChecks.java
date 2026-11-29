package dev.arglasses.projection;

/** 快速法向映射的回归用例覆盖正视、强倾斜、正交和非单位缩放。 */
public final class PhaseEighteenPatchChecks {
    private PhaseEighteenPatchChecks() {}
    public static void main(String[] args) {
        for(float yaw:new float[]{0,12,34,-45})
            for(float pitch:new float[]{0,-17,32})
                for(float strength:new float[]{0,.4f,1,1.4f}) {
                    var plane=SpatialPlane.create(230,100,40,.82f,pitch,yaw,17,375,160).perspective(strength);
                    var map=plane.depthMap();
                    for(int x=-130;x<=130;x+=13)
                        for(int y=-68;y<=68;y+=17)
                            for(float z:new float[]{-1.2f,0,1,4,7,12}) {
                                var reference=plane.project(x,y,z);
                                float factor=map.factor(z);
                                var fast=plane.project((x+z*map.shiftX())*factor,(y+z*map.shiftY())*factor);
                                if(Math.hypot(reference.x()-fast.x(),reference.y()-fast.y())>.001)
                                    throw new AssertionError("差异过大 "+reference+" "+fast);
                            }
                }
        System.out.println("PASS phase18.1 batched normal-depth remap matches forward projection across angles");
    }
}
