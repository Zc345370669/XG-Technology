package dev.arglasses.warehouse;

import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/** 无新增默认快捷键的仓储管理入口，供指令转盘、命令方块与管理员使用。 */
public final class WarehouseCommands {
    private WarehouseCommands() {}

    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("xgstorage")
                .then(Commands.literal("recovery").requires(source -> source.hasPermission(4))
                        .then(Commands.literal("status").executes(context -> {
                            boolean locked = WarehouseRecovery.of(context.getSource().getServer()).needsReview();
                            context.getSource().sendSuccess(() -> Component.translatable(locked
                                    ? "storage.arglasses.message.recovery_locked" : "storage.arglasses.message.recovery_clear"), false);
                            return 1;
                        }))
                        .then(Commands.literal("acknowledge").executes(context -> {
                            var source = context.getSource();
                            if (!WarehouseRecovery.of(source.getServer()).acknowledge()) return 0;
                            source.sendSuccess(() -> Component.translatable("storage.arglasses.message.recovery_clear"), true);
                            return 1;
                        })))
                .then(Commands.literal("open").executes(context -> {
                    var player = context.getSource().getPlayerOrException();
                    WarehouseService.handle(player, new WarehouseNetwork.Request(
                            WarehouseNetwork.Action.OPEN, "", 0, ItemStack.EMPTY, 0, ""));
                    return 1;
                }))
                .then(Commands.literal("scan").executes(context -> {
                    var player = context.getSource().getPlayerOrException();
                    WarehouseService.handle(player, new WarehouseNetwork.Request(
                            WarehouseNetwork.Action.SCAN, "", 0, ItemStack.EMPTY, 0, ""));
                    return 1;
                }))
                .then(Commands.literal("bind").executes(context -> {
                    var player = context.getSource().getPlayerOrException();
                    bindLooked(player);
                    return 1;
                }))
                .then(Commands.literal("create").then(Commands.argument("name", StringArgumentType.greedyString())
                        .executes(context -> {
                            var player = context.getSource().getPlayerOrException();
                            WarehouseService.handle(player, new WarehouseNetwork.Request(
                                    WarehouseNetwork.Action.CREATE, "", 0, ItemStack.EMPTY, 0,
                                    StringArgumentType.getString(context, "name")));
                            return 1;
                        })))
                .then(Commands.literal("deposit").executes(context -> {
                    var player = context.getSource().getPlayerOrException();
                    WarehouseService.handle(player, new WarehouseNetwork.Request(
                            WarehouseNetwork.Action.DEPOSIT_ALL, "", 0, ItemStack.EMPTY, 0, ""));
                    return 1;
                }))
                .then(Commands.literal("share")
                        .then(Commands.argument("player", net.minecraft.commands.arguments.EntityArgument.player())
                                .then(Commands.argument("access", StringArgumentType.word())
                                        .executes(context -> {
                                            var player = context.getSource().getPlayerOrException();
                                            var target = net.minecraft.commands.arguments.EntityArgument.getPlayer(context, "player");
                                            var access = StringArgumentType.getString(context, "access");
                                            WarehouseService.shareDefault(player, target, access);
                                            return 1;
                                        }))))
                .then(Commands.literal("auto")
                        .then(Commands.literal("deposit")
                                .then(Commands.argument("state", StringArgumentType.word())
                                        .executes(context -> {
                                            var player = context.getSource().getPlayerOrException();
                                            boolean on = "on".equalsIgnoreCase(StringArgumentType.getString(context, "state"));
                                            WarehouseSettings.of(player).autoDeposit(player.getUUID(), on);
                                            WarehouseService.notice(player, WarehouseService.msg("message.auto_setting",Component.translatable(on?"options.on":"options.off")));
                                            return 1;
                                        })))
                        .then(Commands.literal("refill")
                                .then(Commands.argument("item", StringArgumentType.word())
                                        .then(Commands.argument("minimum", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 4096))
                                                .then(Commands.argument("target", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 4096))
                                                        .executes(context -> {
                                                            var player = context.getSource().getPlayerOrException();
                                                            String item = WarehouseSettings.normalize(StringArgumentType.getString(context, "item"));
                                                            int minimum = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(context, "minimum");
                                                            int target = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(context, "target");
                                                            var id = net.minecraft.resources.ResourceLocation.tryParse(item);
                                                            if (id == null || !net.minecraft.core.registries.BuiltInRegistries.ITEM.containsKey(id)) {
                                                                WarehouseService.notice(player, WarehouseService.msg("message.unknown_item",item));
                                                                return 0;
                                                            }
                                                            WarehouseSettings settings = WarehouseSettings.of(player);
                                                            settings.rule(player.getUUID(), item, minimum, target, "");
                                                            settings.autoRefill(player.getUUID(), true);
                                                            WarehouseService.notice(player, WarehouseService.msg("message.rule_added",item,minimum,target));
                                                            return 1;
                                                        })))))
                        .then(Commands.literal("remove")
                                .then(Commands.argument("item", StringArgumentType.word())
                                        .executes(context -> {
                                            var player = context.getSource().getPlayerOrException();
                                            String item = WarehouseSettings.normalize(StringArgumentType.getString(context, "item"));
                                            boolean removed = WarehouseSettings.of(player).removeRule(player.getUUID(), item);
                                            WarehouseService.notice(player, WarehouseService.msg(removed?"message.rule_removed":"message.rule_missing"));
                                            return removed ? 1 : 0;
                                        })))
                        .then(Commands.literal("list").executes(context -> {
                            var player = context.getSource().getPlayerOrException();
                            var description = WarehouseSettings.describe(
                                    WarehouseSettings.of(player).player(player.getUUID()));
                            WarehouseService.notice(player, Component.literal(String.join(" · ", description)));
                            return 1;
                        })))
                .then(Commands.literal("transfer")
                        .then(Commands.argument("from", StringArgumentType.word())
                                .then(Commands.argument("to", StringArgumentType.word())
                                        .then(Commands.argument("item", StringArgumentType.word())
                                                .then(Commands.argument("count", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 4096))
                                                        .executes(context -> {
                                                            var player = context.getSource().getPlayerOrException();
                                                            String raw = StringArgumentType.getString(context, "item");
                                                            var id = net.minecraft.resources.ResourceLocation.tryParse(
                                                                    raw.contains(":") ? raw : "minecraft:" + raw);
                                                            var item = id == null ? net.minecraft.world.item.Items.AIR
                                                                    : net.minecraft.core.registries.BuiltInRegistries.ITEM.get(id);
                                                            if (item == net.minecraft.world.item.Items.AIR) {
                                                                WarehouseService.notice(player, WarehouseService.msg("message.unknown_item",raw));
                                                                return 0;
                                                            }
                                                            WarehouseService.transfer(player,
                                                                    StringArgumentType.getString(context, "from"),
                                                                    StringArgumentType.getString(context, "to"),
                                                                    new ItemStack(item),
                                                                    com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(context, "count"));
                                                            return 1;
                                                        }))))))
                .then(Commands.literal("preset")
                        .then(Commands.argument("name", StringArgumentType.word())
                                .executes(context -> {
                                    var player = context.getSource().getPlayerOrException();
                                    WarehouseService.preset(player, StringArgumentType.getString(context, "name"));
                                    return 1;
                                })))
                .then(Commands.literal("log").executes(context -> {
                    var player = context.getSource().getPlayerOrException();
                    WarehouseService.log(player);
                    return 1;
                }))
                .then(Commands.literal("sharelist").executes(context -> {
                    var player = context.getSource().getPlayerOrException();
                    var store = WarehouseStore.of(player);
                    var network = store.defaultNetwork(player);
                    var members = network.members().entrySet().stream()
                            .map(entry -> entry.getKey() + "=" + entry.getValue())
                            .collect(java.util.stream.Collectors.joining(" · "));
                    WarehouseService.notice(player, WarehouseText.label(network.name()).copy().append(" · "+members));
                    return 1;
                })));
    }

    public static void bindLooked(ServerPlayer player) {
        HitResult hit = player.pick(8, 0, false);
        if (!(hit instanceof BlockHitResult block) || hit.getType() != HitResult.Type.BLOCK) {
            WarehouseService.notice(player, Component.translatable("storage.arglasses.message.no_target"));
            return;
        }
        WarehouseService.handle(player, new WarehouseNetwork.Request(WarehouseNetwork.Action.BIND, "", block.getBlockPos().asLong(),
                ItemStack.EMPTY, 0, ""));
    }
}
