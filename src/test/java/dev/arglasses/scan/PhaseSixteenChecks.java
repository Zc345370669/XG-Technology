package dev.arglasses.scan;

import dev.arglasses.projection.ProjectionSettings;
import dev.arglasses.ui.LayoutSettings;
import dev.arglasses.ui.LayoutSettings.Element;
import java.nio.file.Files;

/** 覆盖旧布局迁移、新组件独立存取，以及渲染目标预算。实际 GL 通道由客户端验证。 */
public final class PhaseSixteenChecks {
    public static void main(String[] args) throws Exception {
        check(OutlineBudget.limit(12,3)==3 && OutlineBudget.limit(4,12)==4,"画质和设置共同限制提交数");
        check(OutlineBudget.compare(true,40,4,false,2,5)<0,"瞄准对象优先");
        check(OutlineBudget.compare(false,5,4,false,7,2)<0,"附近对象次优先");
        check(OutlineBudget.compare(false,5,4,false,5,2)>0,"同距离次序稳定");
        check(OutlineBudget.samplePixels(853,2)==427 && OutlineBudget.samplePixels(1,2)==1,"奇数像素目标向上取整");
        System.out.println("PASS phase16 outline budget, target priority and reduced viewport");

        var path=Files.createTempFile("arglasses16-layout",".properties");
        try {
            Files.writeString(path,"preset=EXPLORATION\nlead.x=5\nlead.y=9\nartillery.x=-3\nartillery.y=13\n");
            var previous=LayoutSettings.load(path);
            check(previous.get(Element.FLIGHT_TIME).x()==5 && previous.get(Element.FLIGHT_TIME).y()==-22,"继承旧水平尺偏移");
            check(previous.get(Element.DROP_DISTANCE).x()==-51 && previous.get(Element.DROP_DISTANCE).y()==9,"继承旧垂直尺偏移");
            var edited=previous.edit(Element.FLIGHT_TIME,previous.get(Element.FLIGHT_TIME).move(30,12).update(2,.3f));
            check(edited.get(Element.LEAD).equals(previous.get(Element.LEAD)),"编辑不会移动刻度");
            check(edited.get(Element.DROP_DISTANCE).equals(previous.get(Element.DROP_DISTANCE)),"编辑不会移动另一标签");
            LayoutSettings.save(path,edited);
            check(LayoutSettings.load(path).get(Element.FLIGHT_TIME).equals(edited.get(Element.FLIGHT_TIME)),"标签布局持久化");
            check(edited.reset(Element.FLIGHT_TIME).get(Element.FLIGHT_TIME).x()==0,"单组件复位");
            var settings=ProjectionSettings.load(path);
            check(settings.pipOutline && !settings.outlineMetrics,"旧配置保留默认设置");
            settings.pipOutline=false; settings.outlineLimit=5; settings.outlineMetrics=true;
            settings.save(path);
            var loaded=ProjectionSettings.load(path);
            check(!loaded.pipOutline && loaded.outlineLimit==5 && loaded.outlineMetrics,"镜内开关和预算同步保存");
        } finally { Files.deleteIfExists(path); }
        System.out.println("PASS phase16 layout migration, independent edits, reset and compatibility options");
    }

    private static void check(boolean condition,String message) { if(!condition) throw new AssertionError(message); }
}
