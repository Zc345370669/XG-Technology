package dev.arglasses.ui;

/** 回归检查可用宽度变化、尾页对齐及非物品点击区。 */
public final class IngredientGridChecks {
    public static void main(String[] args) throws java.io.IOException {
        var narrow = IngredientGrid.fit(57,180,18);
        var wide = IngredientGrid.fit(180,238,18);
        require(narrow.columns()==2 && wide.capacity()>narrow.capacity() && narrow.capacity()==12);
        require(wide.itemAt(IngredientGrid.INSET,IngredientGrid.HEADER)==0);
        require(wide.itemAt(IngredientGrid.INSET+wide.columns()*wide.cell()-1,
                IngredientGrid.HEADER+wide.rows()*wide.cell()-1)==wide.capacity()-1);
        require(wide.itemAt(0,IngredientGrid.HEADER)==-1 && wide.itemAt(6,wide.height()-1)==-1);
        require(wide.capacity()==81 && wide.maxFirst(81)==0 && wide.maxFirst(82)==9);
        require(IngredientGrid.fit(8,60,18).maxFirst(1024)==0);
        for (int width:new int[]{320,460,640,854,1280})
            for (int cell:new int[]{12,18,27}) {
                var grid=IngredientGrid.fit(IngredientGrid.preferredWidth(width),210,cell);
                require(grid.columns()>=3 && grid.width()<=IngredientGrid.preferredWidth(width));
                for(int i=0;i<grid.capacity();i++)
                    require(grid.itemAt(2+i%grid.columns()*cell+cell/2,IngredientGrid.HEADER+i/grid.columns()*cell+cell/2)==i);
                require(grid.itemAt(12,6)==-1 && grid.itemAt(12,IngredientGrid.HEADER-1)==-1);
                require(grid.maxFirst(1690)%grid.columns()==0 && grid.maxFirst(1690)+grid.capacity()>=1690);
            }
        for (int width:new int[]{320,427,640,854}) {
            int height=width*5/8;
            var basic=IngredientGrid.fit(IngredientGrid.widthFor(width,false),IngredientGrid.heightFor(height,false),18);
            var expanded=IngredientGrid.fit(IngredientGrid.widthFor(width,true),IngredientGrid.heightFor(height,true),18);
            require(expanded.capacity()>basic.capacity() && expanded.capacity()<=320);
        }
        String prefix="#AR Glasses first-person layout\npreset=EXPLORATION\njei.scale=0.85\n";
        var automatic=LayoutSettings.importLayout(prefix);
        var custom=LayoutSettings.importLayout(prefix+"jei.width=56\njei.height=108\njei.x=15\n");
        var restored=LayoutSettings.importLayout(LayoutSettings.exportLayout(custom));
        var element=LayoutSettings.Element.JEI;
        require(!automatic.sizes().containsKey(element) && automatic.get(element).scale()==.85f);
        require(restored.sizes().get(element).width()==56 && restored.sizes().get(element).height()==108
                && restored.get(element).scale()==.85f && restored.get(element).x()==15);
        System.out.println("PASS creative capacity and legacy default/custom layout migration");
        System.out.println("PASS adaptive ingredient cells, input boundaries and row-aligned paging");
    }

    private static void require(boolean condition) {
        if (!condition) throw new AssertionError("IngredientGrid");
    }
}
