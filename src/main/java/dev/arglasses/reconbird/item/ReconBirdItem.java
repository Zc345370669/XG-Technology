package dev.arglasses.reconbird.item;

import dev.arglasses.reconbird.entity.ReconBirdEntity;
import dev.arglasses.reconbird.registry.BirdEntities;
import net.minecraft.core.component.DataComponents;
import dev.arglasses.core.device.DeviceIdentity;
import dev.arglasses.equipment.GlassesNames;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.InteractionResultHolder;
import dev.arglasses.reconbird.module.flight.FlightModule;
import dev.arglasses.reconbird.module.core.OwnerIdentity;
import dev.arglasses.reconbird.module.navigation.NavigationModule;
import dev.arglasses.reconbird.module.navigation.PatrolReturnModule;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.network.chat.Component;

/** 机械鸟物品：空气或方块右键均可部署；使用自定义组件保存模块 NBT。 */
public final class ReconBirdItem extends Item {
    private static final int DEPLOY_COOLDOWN = 12;
    public static final String DATA_KEY = "ReconBirdData";
    public ReconBirdItem(Properties properties) { super(properties.stacksTo(1)); }

    @Override public Component getName(ItemStack stack) {
        Long seed = stack.get(GlassesNames.SEED.get());
        return seed == null ? super.getName(stack) : GlassesNames.colored(seed, getDescriptionId());
    }

    @Override public void inventoryTick(ItemStack stack, Level level, net.minecraft.world.entity.Entity entity,
                                       int slot, boolean selected) {
        if (!level.isClientSide()) GlassesNames.assign(stack, level.getRandom());
    }

    /** 右键空气或方块均执行同一套投掷部署逻辑，避免两条路径产生复制漏洞。 */
    @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide()) return InteractionResultHolder.sidedSuccess(stack, true);
        if (!(level instanceof ServerLevel server) || stack.isEmpty()
                || !player.isAlive() || player.isSpectator()
                || player.getCooldowns().isOnCooldown(this)) return InteractionResultHolder.fail(stack);
        CustomData custom = stack.get(DataComponents.CUSTOM_DATA);
        CompoundTag payload = custom == null ? new CompoundTag() : custom.copyTag();
        CompoundTag saved = payload.contains(DATA_KEY, 10) ? payload.getCompound(DATA_KEY) : null;
        if (saved != null && saved.hasUUID("Owner") && !OwnerIdentity.matches(saved.getUUID("Owner"), player.getUUID())) {
            player.displayClientMessage(Component.translatable("message.arreconbird.not_owner"), true);
            return InteractionResultHolder.fail(stack);
        }
        ReconBirdEntity bird = BirdEntities.RECON_BIRD.get().create(server);
        if (bird == null) return InteractionResultHolder.fail(stack);
        // 在玩家视线前方生成实体，沿视线给予初速度；不是瞬移到落点。
        Vec3 look = player.getLookAngle().normalize();
        Vec3 origin = player.getEyePosition().add(look.scale(0.9));
        bird.moveTo(origin.x, origin.y - 0.25, origin.z, player.getYRot(), 0);
        if (saved != null) bird.loadFromItem(saved);
        else bird.setOwnerId(player.getUUID());
        if (bird.getOwnerId() == null) bird.setOwnerId(player.getUUID());
        if (!OwnerIdentity.matches(bird.getOwnerId(), player.getUUID())) return InteractionResultHolder.fail(stack);
        GlassesNames.assign(stack, server.getRandom());
        // 机械鸟的实体 UUID 也是设备 UUID；物品和实体始终只保留一份部署身份。
        var deviceId = DeviceIdentity.ensure(stack);
        if (dev.arglasses.core.persistence.DeviceDirectory.of(server.getServer()).isDeployed(deviceId))
            return InteractionResultHolder.fail(stack);
        bird.setUUID(deviceId);
        bird.setNameSeed(stack.get(GlassesNames.SEED.get()));
        if (stack.has(DataComponents.CUSTOM_NAME)) bird.setCustomName(stack.get(DataComponents.CUSTOM_NAME));
        // 背包搬运会改变世界坐标，保留路线数据并让旧任务等候新指令。
        bird.getBirdModules().require("navigation", NavigationModule.class).clearTarget();
        PatrolReturnModule patrol = bird.getBirdModules().require("patrol_return", PatrolReturnModule.class);
        patrol.pause(bird);
        patrol.setHome(bird);
        bird.getBirdModules().require("flight", FlightModule.class)
                .beginDeployment(bird, look.scale(0.85).add(0, 0.28, 0));
        var orbit = bird.getBirdModules().require("orbit", dev.arglasses.reconbird.module.navigation.OrbitModule.class);
        var autonomy = dev.arglasses.reconbird.module.navigation.BirdCommandService.autonomy(bird);
        autonomy.clearHold();
        if (autonomy.settings().idle() == dev.arglasses.reconbird.module.navigation.AutonomyModule.Behavior.FOLLOW)
            orbit.startSmart(bird, player.position());
        bird.unfolding();
        var swept = bird.getBoundingBox().expandTowards(look.scale(.55));
        if (!dev.arglasses.reconbird.module.navigation.NavigationModule.isBodySweepAvailable(bird, swept)
                || !server.noBlockCollision(bird, swept) || !server.getWorldBorder().isWithinBounds(bird.getBoundingBox())
                || !server.noCollision(bird) || !server.addFreshEntity(bird)) {
            return InteractionResultHolder.fail(stack);
        }
        // 创造模式可重复使用空白物品，已回收的实例只部署一次。
        if (saved != null || !player.getAbilities().instabuild) stack.shrink(1);
        else stack.remove(DeviceIdentity.UUID_COMPONENT.get());
        player.getCooldowns().addCooldown(this, DEPLOY_COOLDOWN);
        player.displayClientMessage(Component.translatable("message.arreconbird.deployed"), true);
        return InteractionResultHolder.success(stack);
    }

    @Override public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null) return InteractionResult.PASS;
        return use(context.getLevel(), player, context.getHand()).getResult();
    }

    /** 服务端实体回收后的完整数据，使用不可堆叠物品防止身份混淆。 */
    public static ItemStack pack(ReconBirdEntity bird) {
        ItemStack stack = new ItemStack(dev.arglasses.reconbird.registry.BirdItems.RECON_BIRD.get());
        CompoundTag payload = new CompoundTag();
        payload.put(DATA_KEY, bird.saveToItem());
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(payload));
        stack.set(DeviceIdentity.UUID_COMPONENT.get(), bird.getUUID());
        if (bird.nameSeed() != null) stack.set(GlassesNames.SEED.get(), bird.nameSeed());
        if (bird.hasCustomName()) stack.set(DataComponents.CUSTOM_NAME, bird.getCustomName());
        return stack;
    }
}
