package com.mike5321.appletrain.mixin.client;

import com.google.common.collect.ImmutableMap;
import com.llamalad7.mixinextras.sugar.Local;
import com.mike5321.appletrain.client.render.entity.PlayerBodyEntityRenderer;
import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.entity.PlayerBodyEntity;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;

/**
 * Dispatches PlayerBodyEntity rendering between WIDE and SLIM arm models based on cached player skin metadata.
 */
@SuppressWarnings("unchecked")
@Mixin(EntityRenderDispatcher.class)
public class EntityRenderDispatcherBodyMixin {
    @Unique
    private static final Map<PlayerSkin.Model, EntityRendererProvider<PlayerBodyEntity>> PLAYER_BODY_PROVIDERS = Map.of(
            PlayerSkin.Model.WIDE, context -> new PlayerBodyEntityRenderer(context, false),
            PlayerSkin.Model.SLIM, context -> new PlayerBodyEntityRenderer(context, true)
    );

    @Unique
    private Map<PlayerSkin.Model, EntityRenderer<? extends PlayerBodyEntity>> appletrain$bodyModelRenderers = Map.of();

    @Inject(method = "onResourceManagerReload", at = @At("TAIL"))
    private void appletrain$reloadPlayerBodyRenderers(ResourceManager manager, CallbackInfo ci, @Local EntityRendererProvider.Context context) {
        this.appletrain$bodyModelRenderers = appletrain$createBodyRenderers(context);
    }

    @Inject(method = "getRenderer", at = @At("HEAD"), cancellable = true)
    private <T extends Entity> void appletrain$dispatchPlayerBodyRenderer(T entity, CallbackInfoReturnable<EntityRenderer<? super T>> cir) {
        if (entity instanceof PlayerBodyEntity body && !this.appletrain$bodyModelRenderers.isEmpty()) {
            PlayerInfo info = ClientStateCache.PLAYER_ENTRIES_CACHE.get(body.getPlayerUuid());
            PlayerSkin.Model model = info != null ? info.getSkin().model() : PlayerSkin.Model.WIDE;
            EntityRenderer<? extends PlayerBodyEntity> renderer = this.appletrain$bodyModelRenderers.get(model);
            if (renderer == null) {
                renderer = this.appletrain$bodyModelRenderers.get(PlayerSkin.Model.WIDE);
            }
            if (renderer != null) {
                cir.setReturnValue((EntityRenderer<? super T>) renderer);
            }
        }
    }

    @Unique
    private static Map<PlayerSkin.Model, EntityRenderer<? extends PlayerBodyEntity>> appletrain$createBodyRenderers(EntityRendererProvider.Context ctx) {
        ImmutableMap.Builder<PlayerSkin.Model, EntityRenderer<? extends PlayerBodyEntity>> builder = ImmutableMap.builder();
        PLAYER_BODY_PROVIDERS.forEach((model, provider) -> {
            try {
                builder.put(model, provider.create(ctx));
            } catch (Exception ex) {
                throw new IllegalArgumentException("Failed to create player body renderer for " + model, ex);
            }
        });
        return builder.build();
    }
}
