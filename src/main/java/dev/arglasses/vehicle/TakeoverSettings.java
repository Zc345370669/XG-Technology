package dev.arglasses.vehicle;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Properties;

/** 新键独立于旧武器设定，三类载具尺寸与位置分别保存。 */
public final class TakeoverSettings {
    public enum Toggle { TACZ, SBW, GROUND, AIR, SHIP, VANILLA, NUMBERS, CROSSHAIR, OPTICS, FALLBACK }
    public enum Section { HULL, MOTION, WEAPON }
    public static boolean locked(Toggle t) {
        return t == Toggle.CROSSHAIR || t == Toggle.OPTICS || t == Toggle.FALLBACK;
    }
    public record Style(float x,float y,float scale,float alpha,int color,float glow,float depth,float spacing,
                        float walls,float speed,int sections) {
        public boolean shows(Section section) { return (sections & (1 << section.ordinal())) != 0; }
        public float[] values() { return new float[]{x,y,scale,alpha,color,glow,depth,spacing,walls,speed}; }
        public Style changed(int i, float value) {
            var a=values(); a[i]=value;
            return new Style(a[0],a[1],a[2],a[3],(int)a[4],a[5],a[6],a[7],a[8],a[9],sections).bounded();
        }
        public Style show(Section section) {
            return new Style(x,y,scale,alpha,color,glow,depth,spacing,walls,speed,sections ^ (1 << section.ordinal()));
        }
        private Style bounded() {
            return new Style(bound(x,-180,180,0),bound(y,-120,120,0),bound(scale,.65f,1.35f,1),
                    bound(alpha,.35f,1,1),color&0xffffff,bound(glow,0,1,.6f),bound(depth,3,23,12),
                    bound(spacing,.6f,1.7f,1),bound(walls,.15f,1,.64f),bound(speed,.4f,2.5f,1), sections & 7);
        }
    }
    public static final Style DEFAULT = new Style(0,0,1,1,0x59d6ed,.6f,12,1,.64f,1,7);
    private final EnumSet<Toggle> enabled=EnumSet.allOf(Toggle.class);
    private final EnumMap<VehicleReading.Kind,Style> styles=new EnumMap<>(VehicleReading.Kind.class);
    public boolean enabled(Toggle toggle) { return locked(toggle) || enabled.contains(toggle); }
    public void flip(Toggle toggle) { if (!locked(toggle) && !enabled.remove(toggle)) enabled.add(toggle); }
    public Style style(VehicleReading.Kind kind) { return styles.getOrDefault(kind,DEFAULT); }
    public void style(VehicleReading.Kind kind,Style style) { styles.put(kind,style.bounded()); }
    public boolean active(VehicleReading.Kind kind) {
        return switch(kind) {
            case GROUND -> enabled(Toggle.GROUND);
            case PLANE, HELICOPTER -> enabled(Toggle.AIR);
            case SHIP -> enabled(Toggle.SHIP);
            case UNKNOWN -> false;
        };
    }
    public void load(Properties p) {
        for(var key:Toggle.values())
            if (!locked(key) && "false".equalsIgnoreCase(p.getProperty("takeover."+id(key)))) enabled.remove(key);
        for(var kind:VehicleReading.Kind.values()){
            String raw=p.getProperty("vehicle."+id(kind));
            if(raw==null) continue;
            String[] v=raw.split(",",-1);
            if(v.length!=11) continue;
            try {
                styles.put(kind,new Style(Float.parseFloat(v[0]),Float.parseFloat(v[1]),Float.parseFloat(v[2]),
                        Float.parseFloat(v[3]),Integer.parseInt(v[4]),Float.parseFloat(v[5]),Float.parseFloat(v[6]),
                        Float.parseFloat(v[7]),Float.parseFloat(v[8]),Float.parseFloat(v[9]),Integer.parseInt(v[10])).bounded());
            }catch(NumberFormatException ignored){ /* 损坏条目回到该车型默认布局。 */ }
        }
    }
    public void save(Properties p) {
        for(var key:Toggle.values()) p.setProperty("takeover."+id(key),Boolean.toString(enabled(key)));
        styles.forEach((kind,s)->p.setProperty("vehicle."+id(kind),s.x+","+s.y+","+s.scale+","+s.alpha+","+
                s.color+","+s.glow+","+s.depth+","+s.spacing+","+s.walls+","+s.speed+","+s.sections));
    }
    private static float bound(float n,float lo,float hi,float def){return Float.isFinite(n)?Math.clamp(n,lo,hi):def;}
    public static String id(Enum<?> key){ return key.name().toLowerCase(Locale.ROOT); }
}
