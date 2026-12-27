package com.github.JumDa5he.moreanimation.core;

import com.github.JumDa5he.moreanimation.compat.event.CryingEvent;
import com.github.JumDa5he.moreanimation.compat.event.PettingSession;
import com.github.JumDa5he.moreanimation.compat.event.ThunderSleepEvent;
import com.github.JumDa5he.moreanimation.moodvfx.MoodVisualController;
import com.github.JumDa5he.moreanimation.hand.HandPoses;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;

import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

public class HandItem extends Item {
    private static final Map<Player, HandUse> LAST_USE = new WeakHashMap<>();

    private record HandUse(UUID maid, long tick, InteractionResult result) {
    }

    public HandItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult interactLivingEntity(ItemStack stack, Player player, LivingEntity target, InteractionHand hand) {
        if (!(target instanceof EntityMaid maid) || !maid.isOwnedBy(player)
                || !stack.is(this) || !player.getItemInHand(hand).is(this)) return InteractionResult.PASS;
        if (!maid.isAlive() || maid.isRemoved() || !player.isAlive() || player.isRemoved() || player.isSpectator()
                || player.level() != maid.level() || player.distanceToSqr(maid) > 4.5 * 4.5
                || !player.hasLineOfSight(maid)) return InteractionResult.FAIL;
        // 输入去重表只由服务端维护，单机的渲染线程也不读取。
        if (player.level().isClientSide()) return InteractionResult.SUCCESS;
        long now = player.level().getGameTime();
        HandUse previous = LAST_USE.get(player);
        if (previous != null && previous.tick() == now && previous.maid().equals(maid.getUUID()))
            return previous.result();
        if (player instanceof ServerPlayer owner) HandPoses.interruptCircle(owner);
        InteractionResult result;
        if (ThunderSleepEvent.isActive(maid)) {
            if (ThunderSleepEvent.soothe(maid, player, hand)) {
                CryingEvent.comfort(maid);
                result = InteractionResult.SUCCESS;
            } else result = InteractionResult.FAIL;
        } else if (CryingEvent.canComfort(maid)) {
            result = CryingEvent.comfort(maid) ? InteractionResult.SUCCESS : InteractionResult.FAIL;
        } else if (player instanceof ServerPlayer owner && PettingSession.alreadyHolding(owner, maid, stack)) {
            result = InteractionResult.SUCCESS;
        } else if (player instanceof ServerPlayer owner && PettingSession.begin(owner, maid, hand, stack)) {
            showBubble(maid, "bubble.moreanimation.pet_reaction.");
            MoodVisualController.headPatted(maid);
            result = InteractionResult.SUCCESS;
        } else result = InteractionResult.FAIL;
        if (result == InteractionResult.SUCCESS && player instanceof ServerPlayer owner)
            HandPoses.pat(owner, hand);
        LAST_USE.put(player, new HandUse(maid.getUUID(), now, result));
        return result;
    }

    /**
     * 去重记录只属于当前实体会话，不跨卸载或玩家退出保留。
     */
    public static void clearInteraction(Entity entity) {
        if (entity instanceof Player player) LAST_USE.remove(player);
        else if (entity instanceof EntityMaid maid)
            LAST_USE.values().removeIf(use -> use.maid().equals(maid.getUUID()));
    }

    public static void clearInteractions() {
        LAST_USE.clear();
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return 72000;
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.NONE;
    }

    @Override
    public void onUseTick(Level level, LivingEntity living, ItemStack stack, int remainingUseDuration) {
        if (living instanceof ServerPlayer player) PettingSession.use(player, stack);
    }

    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity living, int timeLeft) {
        if (living instanceof ServerPlayer player) PettingSession.release(player, stack);
    }

    @Override
    public void onStopUsing(ItemStack stack, LivingEntity living, int count) {
        // 换手和被动中断也会到达这里。正常松手已由 releaseUsing 结算，不能再结束下一轮。
        if (living instanceof ServerPlayer player) PettingSession.interrupt(player, stack);
    }

    public static void showBubble(EntityMaid maid, String prefix) {
        int index = maid.getRandom().nextInt(5) + 1;
        maid.getChatBubbleManager().addTextChatBubble(prefix + index);
    }
}
