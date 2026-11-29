package dev.arglasses.ui;

/** 验证三列动态状态区域，包括超长倒计时和极大原版数值。 */
public final class EffectGridChecks {
    public static void main(String[] args) {
        for (int count:new int[]{1,3,4,5,6,9,12}) {
            var grid=EffectPanel.grid(count,47,320,171,1);
            if(grid.columns()!=Math.min(3,count) || grid.slots()<count || grid.cellWidth()<55
                    || grid.rows()!=Math.ceilDiv(count,3) || grid.height()>171)
                throw new AssertionError("效果数量 "+count+" 布局异常: "+grid);
        }
        if(!EffectPanel.clock(1200).equals("1:00") || !EffectPanel.clock(72000).equals("1:00:00")
                || !EffectPanel.clock(Integer.MAX_VALUE).contains(":"))
            throw new AssertionError("长倒计时格式");
        int top=PlayerHologram.stackTop(240,4);
        if(top+4*14+3*4!=233) throw new AssertionError("统一纵向布局余量");
        System.out.println("PASS phase17.1 effect grid 1/3/4/5/6/9/12, long timers and stacked anchors");
    }
}
