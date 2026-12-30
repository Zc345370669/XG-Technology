package dev.arglasses.reconbird.client;

import dev.arglasses.ui.window.HologramGesture;
import java.util.UUID;

/** 当前帧的透视反算、可用视口与连续点击边界。 */
public final class WindowInteractionChecks {
    public static void main(String[] args) {
        for (int w:new int[]{320,427,640,854,1280}) {
            int h=w*5/8;
            var big=MapWindowBounds.fit(w,h,true,1,1,0,0);
            var regular=MapWindowBounds.fit(w,h,false,1,1,0,0);
            require(big.width()>regular.width() && big.height()>regular.height(),"Map modes");
            require(big.right()<w && big.bottom()<h && big.content(big.cx(),big.cy()),"Viewport");
            var fitted=MapWindowBounds.fit(w,h,false,.5,.5,.8,.8);
            require(fitted.x()>0 && fitted.y()>0 && fitted.right()<w && fitted.bottom()<h,"Saved offsets");
        }
        var source=new HologramProjection(220,128,620,150,.66,.78,1);
        var next=new HologramProjection(220,128,620,122,.66,.78,1);
        var a=source.ray(260,143).atHeight(3);
        var b=next.ray(260,143).atHeight(3);
        var fixed=next.project(a.sub(new HologramProjection.Point(a.x()-b.x(),0,a.z()-b.z())));
        require(Math.abs(fixed.x()-260)<1e-7 && Math.abs(fixed.y()-143)<1e-7,"Cursor anchor");
        var clicks=new HologramGesture();
        var one=UUID.randomUUID();
        var two=UUID.randomUUID();
        require(!clicks.click(one,0,0,100) && !clicks.click(two,0,0,160),"Two devices");
        require(clicks.click(two,3,4,200),"Double click");
        require(!clicks.click(two,3,4,201) && !clicks.click(two,30,40,202),"Moved cursor");
        require(!clicks.click(two,30,40,700),"Expired click");
        clicks.reset();
        require(!clicks.click(two,30,40,701),"Reset cancels stale click");
        System.out.println("PASS responsive map bounds, projected cursor anchor, scoped double click");
    }

    private static void require(boolean condition,String message) {
        if (!condition) throw new AssertionError(message);
    }
}
