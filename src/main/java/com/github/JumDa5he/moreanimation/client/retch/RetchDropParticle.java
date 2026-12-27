package com.github.JumDa5he.moreanimation.client.retch;

import com.github.JumDa5he.moreanimation.core.ModResources;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;

/**
 * 每批五色液滴只占一个粒子，由原来的逻辑刻统一处理寿命、逐带碰撞和世界重力。
 */
final class RetchDropParticle extends Particle {
    private static final ResourceLocation SPRITE = ModResources.vanilla("block/white_concrete");
    private final RetchClient.Drop drop;
    private final TextureAtlasSprite sprite;

    RetchDropParticle(ClientLevel level, RetchClient.Drop drop) {
        super(level, drop.x, drop.y, drop.z);
        this.drop = drop;
        TextureAtlas atlas = (TextureAtlas) Minecraft.getInstance().getTextureManager().getTexture(TextureAtlas.LOCATION_PARTICLES);
        this.sprite = atlas.getSprite(SPRITE);
        setSize(.25f, .44f);
    }

    @Override
    public ParticleRenderType getRenderType() {
        return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
    }

    @Override
    public void tick() {
        if (drop.particle != this || !drop.active) remove();
    }

    @Override
    public void render(VertexConsumer vertices, Camera camera, float partial) {
        if (drop.active && drop.particle == this)
            RetchRenderer.drawDrop(drop, vertices, sprite, camera.getPosition(), partial);
    }
}
