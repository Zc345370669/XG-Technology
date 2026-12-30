package dev.arglasses.reconbird.module.power;

import dev.arglasses.reconbird.entity.ReconBirdEntity;
import dev.arglasses.reconbird.module.BirdModule;
import dev.arglasses.reconbird.module.flight.FlightModule;
import dev.arglasses.reconbird.module.flight.FlightState;
import dev.arglasses.reconbird.module.navigation.*;
import net.minecraft.nbt.CompoundTag;

/** 服务端飞行电量；停肩与地面待机时充电，旧版缺少电量记录时初始化为一整次续航。 */
public final class EnergyModule implements BirdModule {
    private static final int CAPACITY=20*60*30, RESERVE=CAPACITY/10;
    private int charge=CAPACITY;
    private boolean requestedRecall;

    @Override public String id() { return "energy"; }
    public boolean empty(){return charge<=0;}
    public boolean low() { return charge<=RESERVE; }
    public int percent() { return Math.round(100f*charge/CAPACITY); }

    @Override public void serverTick(ReconBirdEntity bird) {
        var flight=bird.getBirdModules().require("flight",FlightModule.class);
        if (flight.state()==FlightState.PERCHED || flight.state()==FlightState.GROUNDED) {
            charge=Math.min(CAPACITY,charge+5);
            if (!low()) requestedRecall=false;
            return;
        }
        if (charge>0) charge--;
        if (!low()) return;
        if (charge>0&&(!requestedRecall || bird.tickCount%40==0)) {
            requestedRecall=true;
            var owner=BirdCommandService.loadedOwner(bird);
            if (!bird.getBirdModules().require("owner_recall",OwnerRecallModule.class).active())
                BirdCommandService.recall(owner,bird);
        }
        // 即使其他模块已经启动降落，也必须终止旧的巡逻、跟随及遥控。
        // 否则下一刻的临时目标可能将耗尽电量的机体重新拉回起飞状态。
        if (charge==0) {
            dev.arglasses.reconbird.module.control.RemoteFlightController.stop(bird);
            bird.getBirdModules().require("owner_follow",OwnerFollowModule.class).setEnabled(bird,false);
            bird.getBirdModules().require("patrol_return",PatrolReturnModule.class).stop(bird);
            BirdCommandService.autonomy(bird).returned();
            bird.getBirdModules().require("owner_recall",OwnerRecallModule.class).cancel(bird);
            BirdCommandService.cancelOrbit(bird);
            bird.getBirdModules().require("navigation",NavigationModule.class).clearTarget();
            if(flight.state()!=FlightState.LANDING)flight.requestState(FlightState.LANDING);
        }
    }

    @Override public void save(CompoundTag tag) { tag.putInt("Charge",charge); }
    @Override public void load(CompoundTag tag) {
        charge=tag.contains("Charge",99)?Math.clamp(tag.getInt("Charge"),0,CAPACITY):CAPACITY;
        requestedRecall=false;
    }
}
