package com.github.JumDa5he.moreanimation.sleepblanket;

import com.github.JumDa5he.moreanimation.MoreAnimation;
import com.github.JumDa5he.moreanimation.moodvfx.MoodVisualController;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = MoreAnimation.MOD_ID)
public final class SleepBlanketInteraction {
    @SubscribeEvent
    public static void rightClick(PlayerInteractEvent.RightClickBlock event) {
        if (event.getEntity().isSpectator() || BlanketCarpets.color(event.getItemStack()) == null) return;
        Level level = event.getLevel();
        BlanketBed bed = BlanketBed.resolve(level, event.getPos());
        if (bed == null) return;
        if (!SleepBlanketConfig.ENABLED.get()) return;
        // 客户端仅抑制成功候选的放置预测，消耗、提示和生成全部由服务端处理。
        if (level.isClientSide) {
            if (existing(level, bed) || !level.getEntitiesOfClass(EntityMaid.class, bed.searchBox(), bed::contains).isEmpty()) {
                event.setCanceled(true);
                event.setCancellationResult(InteractionResult.SUCCESS);
            }
            return;
        }
        InteractionResult result = use((ServerLevel) level, event.getEntity(), event.getHand(), event.getPos());
        if (result != InteractionResult.PASS) {
            event.setCanceled(true);
            event.setCancellationResult(result);
        }
    }

    static boolean existing(Level level, BlanketBed bed) {
        return !level.getEntitiesOfClass(SleepBlanketEntity.class, bed.searchBox(), e -> !e.isRemoved() && e.bed().head().equals(bed.head())).isEmpty();
    }

    public static InteractionResult use(ServerLevel level, Player player, InteractionHand hand, BlockPos clicked) {
        var stack = player.getItemInHand(hand);
        if (!SleepBlanketConfig.ENABLED.get() || player.isSpectator() || player.level() != level || BlanketCarpets.color(stack) == null)
            return InteractionResult.PASS;
        BlanketBed bed = BlanketBed.resolve(level, clicked);
        if (bed == null) return InteractionResult.PASS;
        if (existing(level, bed)) {
            player.displayClientMessage(Component.translatable("message.moreanimation.sleep_blanket.occupied"), true);
            return InteractionResult.CONSUME;
        }
        var maids = level.getEntitiesOfClass(EntityMaid.class, bed.searchBox(), bed::contains);
        if (maids.isEmpty()) {
            player.displayClientMessage(Component.translatable("message.moreanimation.sleep_blanket.empty"), true);
            return InteractionResult.PASS;
        }
        // 床只绑定一只真实睡眠女仆；并发请求在服务端线程上顺序确认。
        var before = stack.copy();
        boolean creative = player.getAbilities().instabuild;
        var marker = BlanketPlacement.stage(level, bed, maids.get(0), before);
        if (marker == null) return InteractionResult.FAIL;
        if (player.level() != level || !player.isAlive() || player.isSpectator() || player.getAbilities().instabuild != creative
                || player.getItemInHand(hand) != stack || !ItemStack.matches(before, stack)) {
            marker.discard();
            return InteractionResult.FAIL;
        }
        if (!creative) {
            stack.shrink(1);
            marker.commitManualSource();
        } else
            player.displayClientMessage(Component.translatable("message.moreanimation.sleep_blanket.creative"), true);
        AutoMaidBlanket.placed(maids.get(0), marker, true);
        MoodVisualController.blanketCreated(maids.get(0), false);
        LogUtils.getLogger().debug("[sleep-blanket] created maid={} bed={} carpet={}", marker.maidId(), bed.head(), marker.color());
        return InteractionResult.CONSUME;
    }

    private SleepBlanketInteraction() {
    }
}
