package dev.arglasses.ui;

/** 用非对称及过宽的字形边界验证居中公式和行间安全区。 */
public final class EffectBadgeChecks {
    private EffectBadgeChecks() {}

    public static void main(String[] args) {
        var shapes=new EffectGlyphs.Ink[]{
                new EffectGlyphs.Ink(1,2,3,9),
                new EffectGlyphs.Ink(.5f,1,6.2f,10),
                new EffectGlyphs.Ink(-.8f,-2,16,8),
                new EffectGlyphs.Ink(2,3,11,8)};
        String[] numerals={"I","II","III","IV"};
        float edge=EffectPanel.FRAME_TOP+.45f;
        for(int i=0;i<shapes.length;i++){
            var ink=shapes[i];
            check(EffectGlyphs.level(i).equals(numerals[i]));
            float scale=EffectPanel.badgeScale(ink);
            float x=ink.x(30,scale),y=ink.y(edge,scale);
            check(Math.abs(30-(x+(ink.left()+ink.right())*.5f*scale))<.001f);
            float above=edge-(y+ink.top()*scale), below=(y+ink.bottom()*scale)-edge;
            check(Math.abs(above-below)<.001f && above>0);
            check(y+ink.bottom()*scale<=EffectPanel.ICON_TOP+.2f);
        }
        System.out.println("PASS phase18.1 real ink centre, border notch inputs and Roman I–IV");
        for(int count:new int[]{1,3,5,9,12}){
            for(float scale:new float[]{.67f,1,1.5f}){
                var grid=EffectPanel.grid(count,43,380,240,scale);
                check(grid.columns()<=3 && grid.slots()>=count);
                if(count==12)check(grid.rows()==4);
            }
        }
        check(EffectPanel.FRAME_TOP+EffectPanel.FRAME_HEIGHT<EffectPanel.CLOCK_TOP);
        check(EffectPanel.ICON_TOP+EffectPanel.ICON_SIZE<EffectPanel.FRAME_TOP+EffectPanel.FRAME_HEIGHT);
        System.out.println("PASS phase18.1 effect grid 1/3/5/9/12 with distinct icon and duration regions");
    }

    private static void check(boolean ok) {
        if(!ok)throw new AssertionError();
    }
}
