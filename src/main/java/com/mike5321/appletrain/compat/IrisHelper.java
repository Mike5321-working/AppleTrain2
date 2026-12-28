package com.mike5321.appletrain.compat;

import net.irisshaders.iris.api.v0.IrisApi;
import net.neoforged.fml.loading.FMLLoader;

/**
 * Safe runtime bridge to Iris's shader pack query API.
 * Uses a nested holder class so {@code IrisApi} is never loaded by the JVM unless Iris is present.
 */
public final class IrisHelper {
    private static final boolean IRIS_LOADED;

    static {
        var modList = FMLLoader.getLoadingModList();
        IRIS_LOADED = modList != null && modList.getModFileById("iris") != null;
    }

    private IrisHelper() {
    }

    public static boolean isIrisLoaded() {
        return IRIS_LOADED;
    }

    public static boolean isIrisShaderPackInUse() {
        if (!IRIS_LOADED) {
            return false;
        }
        return IrisApiBridge.isShaderPackInUse();
    }

    private static final class IrisApiBridge {
        private static boolean isShaderPackInUse() {
            return IrisApi.getInstance().isShaderPackInUse();
        }
    }
}
