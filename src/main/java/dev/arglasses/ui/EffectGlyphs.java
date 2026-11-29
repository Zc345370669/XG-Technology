package dev.arglasses.ui;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.locale.Language;
import org.joml.Matrix4f;

/** 从原版字体提交的字形顶点求墨迹中心，直接支持资源包及语言重载后的字体。 */
final class EffectGlyphs {
    private static final String[] ROMAN={"I","II","III","IV","V","VI","VII","VIII","IX","X"};
    private static final java.util.Map<String,Ink> CACHE=new java.util.HashMap<>();
    private static final Probe PROBE=new Probe();
    private static final Matrix4f IDENTITY=new Matrix4f();
    private static Font font;
    private static Language language;

    record Ink(float left,float top,float right,float bottom) {
        float width() { return right-left; }
        float height() { return bottom-top; }
        float x(float center,float scale) { return center-(left+right)*scale*.5f; }
        float y(float center,float scale) { return center-(top+bottom)*scale*.5f; }
    }

    private EffectGlyphs() {}

    static String level(int amplifier) {
        return amplifier>=0 && amplifier<ROMAN.length ? ROMAN[amplifier] : Long.toString((long)amplifier+1);
    }

    static Ink ink(Font current,String label) {
        var nextLanguage=Language.getInstance();
        if (font!=current || language!=nextLanguage) {
            CACHE.clear();
            font=current;
            language=nextLanguage;
        }
        Ink saved=CACHE.get(label);
        if (saved!=null) return saved;
        PROBE.clear();
        // 空采集器只遍历字符四边形，不提交 GPU 批次或修改渲染状态。
        current.drawInBatch(label,0,0,0xffffffff,false,IDENTITY,ignored -> PROBE,
                Font.DisplayMode.NORMAL,0,LightTexture.FULL_BRIGHT);
        Ink result=PROBE.result(current.width(label),current.lineHeight);
        if (CACHE.size()<64) CACHE.put(label,result);
        return result;
    }

    private static final class Probe implements VertexConsumer {
        float x0,y0,x1,y1;

        void clear() {
            x0=y0=Float.POSITIVE_INFINITY;
            x1=y1=Float.NEGATIVE_INFINITY;
        }

        Ink result(int width,int height) {
            return Float.isFinite(x0) && x1>x0 && y1>y0 ? new Ink(x0,y0,x1,y1)
                    : new Ink(0,0,width,height);
        }

        @Override public VertexConsumer addVertex(float x,float y,float z) {
            x0=Math.min(x0,x); y0=Math.min(y0,y);
            x1=Math.max(x1,x); y1=Math.max(y1,y);
            return this;
        }
        @Override public VertexConsumer setColor(int r,int g,int b,int a) { return this; }
        @Override public VertexConsumer setUv(float x,float y) { return this; }
        @Override public VertexConsumer setUv1(int x,int y) { return this; }
        @Override public VertexConsumer setUv2(int x,int y) { return this; }
        @Override public VertexConsumer setNormal(float x,float y,float z) { return this; }
    }
}
