package dev.arglasses.vehicle;

import static dev.arglasses.vehicle.VehicleReading.Kind.*;
import static dev.arglasses.vehicle.TakeoverSettings.Toggle.AIR;
import static dev.arglasses.vehicle.TakeoverSettings.Toggle.NUMBERS;
import static dev.arglasses.vehicle.TakeoverSettings.Toggle.OPTICS;
import static dev.arglasses.vehicle.TakeoverSettings.Toggle.FALLBACK;
import static dev.arglasses.vehicle.TakeoverSettings.Toggle.CROSSHAIR;
import java.util.Properties;
import net.minecraft.network.chat.Component;

public final class VehicleChecks {
    private static void require(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args){
        require(VehicleReading.classify("APC")==GROUND && VehicleReading.classify("TANK")==GROUND);
        require(VehicleReading.classify("AIRPLANE")==PLANE && VehicleReading.classify("HELICOPTER")==HELICOPTER);
        require(VehicleReading.classify("BOAT")==SHIP && VehicleReading.classify("SPECIAL")==UNKNOWN);
        var t=new TakeoverSettings();t.flip(OPTICS);t.flip(FALLBACK);t.flip(CROSSHAIR);
        require(t.enabled(OPTICS)&&t.enabled(FALLBACK)&&t.enabled(CROSSHAIR));
        System.out.println("PASS phase18.3 explicit vehicle kinds and safety controls");
        t.flip(AIR); t.flip(NUMBERS);
        t.style(GROUND,t.style(GROUND).changed(0,36).changed(6,20));
        t.style(PLANE,t.style(PLANE).changed(0,-40).show(TakeoverSettings.Section.WEAPON));
        var p=new Properties();t.save(p);
        p.setProperty("takeover.crosshair","false");p.setProperty("vehicle.ship","broken");
        var r=new TakeoverSettings();r.load(p);
        require(r.active(GROUND)&&!r.active(PLANE)&&!r.active(HELICOPTER)&&r.active(SHIP));
        require(!r.enabled(NUMBERS)&&r.enabled(CROSSHAIR)&&r.style(SHIP).equals(TakeoverSettings.DEFAULT));
        require(r.style(GROUND).x()==36&&r.style(GROUND).depth()==20&&r.style(PLANE).x()==-40);
        require(!r.style(PLANE).shows(TakeoverSettings.Section.WEAPON));
        System.out.println("PASS phase18.3 per-vehicle layout round trip and migration defaults");
        var title=Component.literal("test");
        require(new VehicleReading.Weapon(title,0,30,0,0,false,null,null).complete());
        require(!new VehicleReading.Weapon(title,3,30,null,0,false,null,null).complete());
        require(!new VehicleReading.Weapon(title,3,0,17,0,false,null,null).complete());
        System.out.println("PASS phase18.3 zero telemetry versus unavailable weapon counters");
    }
}
