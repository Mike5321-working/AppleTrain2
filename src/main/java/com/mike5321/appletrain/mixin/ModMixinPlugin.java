package com.mike5321.appletrain.mixin;

import net.neoforged.fml.loading.FMLLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/**
 * Conditional Mixin plugin that switches between vanilla scenery scrolling
 * and Sodium/Iris UBO scenery scrolling based on whether Sodium is loaded.
 */
public class ModMixinPlugin implements IMixinConfigPlugin {
    private static final String SODIUM_COMPAT_PACKAGE = "com.mike5321.appletrain.mixin.compat.sodium.";
    private static final String VANILLA_SCENERY_MIXIN = "com.mike5321.appletrain.mixin.client.scenery.SceneryLevelRendererMixin";

    private boolean sodiumLoaded;

    @Override
    public void onLoad(String mixinPackage) {
        var modList = FMLLoader.getLoadingModList();
        this.sodiumLoaded = modList != null && modList.getModFileById("sodium") != null;
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (!this.sodiumLoaded) {
            return !mixinClassName.startsWith(SODIUM_COMPAT_PACKAGE);
        }
        return !mixinClassName.equals(VANILLA_SCENERY_MIXIN);
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }
}
