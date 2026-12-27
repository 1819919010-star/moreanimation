package com.github.JumDa5he.moreanimation.mixin;

import net.minecraft.client.Options;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Options.class)
abstract class ForceKeyOptionsMixin {
    @Inject(method = "dataFix", at = @At("RETURN"))
    private void moreanimation$migrateKeys(CompoundTag input, CallbackInfoReturnable<CompoundTag> ci) {
        CompoundTag options = ci.getReturnValue();
        if (options.contains("moreanimationPushPullLayout")) return;
        // 旧版只保存最终键值；仅迁移与出厂组合完全相同的绑定。
        String push = "key_key.moreanimation.active_push";
        String pull = "key_key.moreanimation.active_pull";
        if ("key.keyboard.p:CONTROL".equalsIgnoreCase(options.getString(push)))
            options.putString(push, "key.keyboard.r:CONTROL");
        if ("key.keyboard.l:CONTROL".equalsIgnoreCase(options.getString(pull)))
            options.putString(pull, "key.keyboard.f:CONTROL");
    }

    @Inject(method = "processOptions", at = @At("TAIL"))
    private void moreanimation$persistKeyLayout(Options.FieldAccess fields, CallbackInfo ci) {
        fields.process("moreanimationPushPullLayout", 1);
    }
}
