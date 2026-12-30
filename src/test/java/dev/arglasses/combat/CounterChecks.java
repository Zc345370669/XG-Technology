package dev.arglasses.combat;

public final class CounterChecks {
    private static void check(boolean pass){if(!pass)throw new AssertionError();}
    public static void main(String[] args){
        var meter=new CounterMotion();
        meter.update(9,9,100);
        check(meter.pulse(150)==0);
        double first=meter.shown(155);
        meter.update(10,1,155);
        check(meter.shown(155)==first&&meter.pulse(265)>.6);
        meter.update(101,91,200);
        check(meter.shown(201)>=first&&meter.pulse(305)>.9);
        check(meter.shown(400)==101&&meter.pulse(621)==0);
        meter.update(500,0,650);
        check(meter.shown(650)==500&&meter.pulse(755)==0);
        meter.update(501,1,800);
        check(meter.pulse(905)==0);
        int k=0;
        for(int n:new int[]{10,25,50,100,250,500,1000}){
            check(CounterMotion.tier(n-.001)==k);
            check(CounterMotion.tier(n)==++k);
        }
        System.out.println("CP9 counter checks passed");
    }
}
