package com.github.JumDa5he.moreanimation.sack;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.UuidArgument;
import net.minecraft.network.chat.Component;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.UUID;

/**
 * 管理员核对丢失的在途物品，补发必须再次给出查询到的当前票据。
 */
@Mod.EventBusSubscriber(modid = "moreanimation")
public final class SackRecoveryCommand {
    private static final String KEY = "commands.moreanimation.sack.";
    private static final int PAGE_SIZE = 8;

    private SackRecoveryCommand() {
    }

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("moreanimation").then(
                Commands.literal("sack").requires(source -> source.hasPermission(2))
                        .then(Commands.literal("list")
                                .executes(ctx -> list(ctx.getSource(), 1))
                                .then(Commands.argument("page", IntegerArgumentType.integer(1))
                                        .executes(ctx -> list(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "page")))))
                        .then(Commands.literal("reissue").then(Commands.argument("maid", UuidArgument.uuid())
                                .then(Commands.argument("ticket", UuidArgument.uuid()).executes(ctx -> {
                                    var source = ctx.getSource();
                                    String result = FilledMaidSackItem.reissue(source.getPlayerOrException(),
                                            UuidArgument.getUuid(ctx, "maid"), UuidArgument.getUuid(ctx, "ticket"));
                                    if (!result.equals("success")) {
                                        source.sendFailure(Component.translatable(KEY + result));
                                        return 0;
                                    }
                                    source.sendSuccess(() -> Component.translatable(KEY + result), true);
                                    return 1;
                                }))))));
    }

    private static int list(CommandSourceStack source, int page) {
        var data = SackTransitData.get(source.getLevel());
        var ids = data.ids();
        source.sendSuccess(() -> Component.translatable(KEY + "list", ids.size(), page), false);
        for (UUID id : ids.stream().skip((long) (page - 1) * PAGE_SIZE).limit(PAGE_SIZE).toList()) {
            String key = data.snapshot(id).isEmpty() ? "legacy" : "entry";
            source.sendSuccess(() -> Component.translatable(KEY + key, id.toString(), data.ticket(id).toString()), false);
        }
        return ids.size();
    }
}
