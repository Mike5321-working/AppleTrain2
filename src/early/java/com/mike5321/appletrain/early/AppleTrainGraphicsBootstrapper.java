package com.mike5321.appletrain.early;

import net.neoforged.fml.loading.FMLConfig;
import net.neoforged.neoforgespi.earlywindow.GraphicsBootstrapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Set;

/**
 * Runs inside {@code ImmediateWindowHandler.load} before NeoForge selects its
 * {@code ImmediateWindowProvider}. When launching a Minecraft client with NeoForge's default
 * early window active, switches the provider to {@link AppleTrainEarlyWindow#NAME} so the
 * exclusive AppleTrain startup screen opens directly without showing NeoForge's splash first.
 */
public final class AppleTrainGraphicsBootstrapper implements GraphicsBootstrapper {
    private static final Logger LOGGER = LoggerFactory.getLogger("AppleTrainEarlyDisplay");
    private static final Set<String> CLIENT_TARGETS = Set.of(
            "forgeclient",
            "forgeclientuserdev",
            "forgeclientdev"
    );

    private static volatile String previousProvider;

    @Override
    public String name() {
        return AppleTrainEarlyWindow.NAME;
    }

    @Override
    public void bootstrap(String[] arguments) {
        if (Boolean.getBoolean("appletrain.disableEarlyWindow")) {
            return;
        }
        String target = extractLaunchTarget(arguments);
        if (target == null || !CLIENT_TARGETS.contains(target)) {
            return;
        }
        if (!FMLConfig.getBoolConfigValue(FMLConfig.ConfigValue.EARLY_WINDOW_CONTROL)) {
            return;
        }
        String current = FMLConfig.getConfigValue(FMLConfig.ConfigValue.EARLY_WINDOW_PROVIDER);
        if ("fmlearlywindow".equals(current)) {
            previousProvider = current;
            FMLConfig.updateConfig(FMLConfig.ConfigValue.EARLY_WINDOW_PROVIDER, AppleTrainEarlyWindow.NAME);
            LOGGER.debug("Switched earlyWindowProvider from {} to {}", current, AppleTrainEarlyWindow.NAME);
        }
    }

    /**
     * Restores {@code config/fml.toml} back to {@code fmlearlywindow} once our provider has been
     * selected and initialized, so removing AppleTrain later never leaves a dangling provider name.
     */
    static void restorePreviousProviderIfSwitched() {
        String prev = previousProvider;
        if (prev != null) {
            previousProvider = null;
            FMLConfig.updateConfig(FMLConfig.ConfigValue.EARLY_WINDOW_PROVIDER, prev);
        }
    }

    private static String extractLaunchTarget(String[] arguments) {
        if (arguments == null) return null;
        for (int i = 0; i < arguments.length; i++) {
            String arg = arguments[i];
            if ("--launchTarget".equals(arg) && i + 1 < arguments.length) {
                return arguments[i + 1];
            }
            if (arg != null && arg.startsWith("--launchTarget=")) {
                return arg.substring("--launchTarget=".length());
            }
        }
        return null;
    }
}
