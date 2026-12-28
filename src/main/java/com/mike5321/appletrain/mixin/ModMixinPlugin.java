package com.mike5321.appletrain.mixin;

import net.neoforged.fml.loading.FMLLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/**
 * Conditional Mixin plugin that switches between vanilla scenery scrolling
 * and Sodium/Iris UBO scenery scrolling based on whether Sodium and Iris are loaded.
 */
public class ModMixinPlugin implements IMixinConfigPlugin {
    public static final String SODIUM_COMPAT_PACKAGE = "com.mike5321.appletrain.mixin.compat.sodium.";
    public static final String VANILLA_SCENERY_MIXIN = "com.mike5321.appletrain.mixin.client.scenery.SceneryLevelRendererMixin";
    private static final Set<String> IRIS_SODIUM_MIXINS = Set.of(
            SODIUM_COMPAT_PACKAGE + "SodiumShaderMixin",
            SODIUM_COMPAT_PACKAGE + "SodiumTransformerMixin"
    );

    private boolean sodiumLoaded;
    private boolean irisLoaded;

    @Override
    public void onLoad(String mixinPackage) {
        var modList = FMLLoader.getLoadingModList();
        this.sodiumLoaded = modList != null && modList.getModFileById("sodium") != null;
        this.irisLoaded = modList != null && modList.getModFileById("iris") != null;
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        return shouldApplyMixinForMods(mixinClassName, this.sodiumLoaded, this.irisLoaded);
    }

    /**
     * Pure decision helper for conditional scenery Mixin gating across all mod combinations:
     * <ul>
     *   <li>Vanilla (no Sodium): enables {@code SceneryLevelRendererMixin}, disables all {@code compat.sodium.*}.</li>
     *   <li>Sodium only: disables {@code SceneryLevelRendererMixin} and Iris-specific mixins, enables the 5 Sodium mixins.</li>
     *   <li>Sodium + Iris: disables {@code SceneryLevelRendererMixin}, enables all 7 Sodium + Iris mixins.</li>
     * </ul>
     */
    public static boolean shouldApplyMixinForMods(String mixinClassName, boolean sodiumLoaded, boolean irisLoaded) {
        if (IRIS_SODIUM_MIXINS.contains(mixinClassName)) {
            return sodiumLoaded && irisLoaded;
        }
        if (mixinClassName.startsWith(SODIUM_COMPAT_PACKAGE)) {
            return sodiumLoaded;
        }
        if (mixinClassName.equals(VANILLA_SCENERY_MIXIN)) {
            return !sodiumLoaded;
        }
        return true;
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
