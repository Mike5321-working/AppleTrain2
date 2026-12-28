package com.mike5321.appletrain.state.saved;

import com.mike5321.appletrain.AppleTrainMod;
import com.mike5321.appletrain.config.ServerConfig;
import com.mike5321.appletrain.state.ModAttachments;
import com.mike5321.appletrain.state.world.AutoStartState;
import com.mike5321.appletrain.state.world.GameState;
import com.mike5321.appletrain.state.world.MapVariablesState;
import com.mike5321.appletrain.state.world.TrainState;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.FileNotFoundException;
import java.nio.file.NoSuchFileException;
import java.util.List;

/**
 * Optional one-time read-only importer for legacy Fabric Wathe / TrainMurderMystery saves
 * (e.g. {@code The Harpy Express.zip}).
 *
 * <p>Reads {@code data/cardinal_world_components.dat} (and CCA 6.2+ {@code data/cardinal-components/world.dat})
 * without modifying the legacy file, migrating MapVariables coordinates and static map presets into
 * NeoForge Data Attachments on first load when {@link ServerConfig#isEnableLegacyWatheMapCompat()} is enabled.</p>
 */
public final class LegacyCcaImporter {
    private static final String CCA_ROOT_KEY = "cardinal_components";
    private static final List<String> WORLD_STORAGE_NAMES = List.of(
            "cardinal_world_components",
            "cardinal-components/world"
    );
    private static final List<String> LEGACY_NAMESPACES = List.of("wathe", "trainmurdermystery");

    private LegacyCcaImporter() {
    }

    public static void tryImportOnLevelLoad(@NotNull ServerLevel level) {
        if (!ServerConfig.isEnableLegacyWatheMapCompat()) {
            return;
        }

        MapVariablesState mapVars = level.getData(ModAttachments.MAP_VARIABLES);
        if (mapVars.isLegacyCcaImported()) {
            return;
        }

        CompoundTag rawFile = readLegacyFile(level, WORLD_STORAGE_NAMES);
        if (rawFile == null) {
            return;
        }

        CompoundTag dataTag = rawFile.contains("data", Tag.TAG_COMPOUND) ? rawFile.getCompound("data") : rawFile;
        boolean importedAny = false;

        CompoundTag legacyMapVars = findComponentTag(dataTag, "mapvariables");
        if (legacyMapVars != null) {
            mapVars.readCoordinatesFromNbt(legacyMapVars);
            importedAny = true;
            AppleTrainMod.LOGGER.info(
                    "Imported legacy Wathe MapVariables for dimension {} (spawn={}, readyArea={}, playArea={}).",
                    level.dimension().location(),
                    mapVars.getSpawnPos(),
                    mapVars.getReadyArea(),
                    mapVars.getPlayArea()
            );
        }

        CompoundTag legacyGame = findComponentTag(dataTag, "game");
        if (legacyGame != null) {
            GameState gameState = level.getData(ModAttachments.GAME_STATE);
            gameState.importLegacySettings(legacyGame);
            importedAny = true;
            AppleTrainMod.LOGGER.info(
                    "Imported legacy Wathe Game settings for dimension {} (mode={}, mapEffect={}).",
                    level.dimension().location(),
                    gameState.getGameMode().identifier,
                    gameState.getMapEffect().identifier
            );
        }

        CompoundTag legacyTrain = findComponentTag(dataTag, "train");
        if (legacyTrain != null) {
            TrainState trainState = level.getData(ModAttachments.TRAIN_STATE);
            trainState.deserializeNBT(level.registryAccess(), legacyTrain);
            importedAny = true;
        }

        CompoundTag legacyAutoStart = findComponentTag(dataTag, "autostart");
        if (legacyAutoStart != null) {
            AutoStartState autoStart = level.getData(ModAttachments.AUTO_START);
            autoStart.deserializeNBT(level.registryAccess(), legacyAutoStart);
            importedAny = true;
        }

        if (level.dimension() == ServerLevel.OVERWORLD) {
            CompoundTag scoreboardFile = readLegacyFile(level, List.of("cardinal_scoreboard_components", "cardinal-components/scoreboard"));
            if (scoreboardFile != null) {
                CompoundTag sbData = scoreboardFile.contains("data", Tag.TAG_COMPOUND) ? scoreboardFile.getCompound("data") : scoreboardFile;
                CompoundTag legacyWeights = findComponentTag(sbData, "rolecounter");
                if (legacyWeights != null) {
                    RoleWeightSavedData.get(level).importLegacyWeights(legacyWeights);
                    importedAny = true;
                    AppleTrainMod.LOGGER.info("Imported legacy Wathe role weights into RoleWeightSavedData.");
                }
            }
        }

        if (importedAny) {
            mapVars.setLegacyCcaImported(true);
            mapVars.sync();
            level.getData(ModAttachments.GAME_STATE).sync();
            level.getData(ModAttachments.TRAIN_STATE).sync();
            level.getData(ModAttachments.AUTO_START).sync();
        }
    }

    private static @Nullable CompoundTag readLegacyFile(@NotNull ServerLevel level, @NotNull List<String> names) {
        int currentVersion = SharedConstants.getCurrentVersion().getDataVersion().getVersion();
        for (String name : names) {
            try {
                return level.getDataStorage().readTagFromDisk(name, null, currentVersion);
            } catch (FileNotFoundException | NoSuchFileException ignored) {
                // Expected on fresh non-legacy worlds.
            } catch (Exception e) {
                AppleTrainMod.LOGGER.warn("Failed to read legacy CCA file '{}' for dimension {}: {}",
                        name, level.dimension().location(), e.getMessage());
            }
        }
        return null;
    }

    /**
     * Extracts a component CompoundTag from either CCA's modern CompoundTag map format
     * or older CCA's ListTag-of-compounds format, checking both {@code wathe} and {@code trainmurdermystery}.
     */
    public static @Nullable CompoundTag findComponentTag(@NotNull CompoundTag dataTag, @NotNull String componentPath) {
        if (dataTag.contains(CCA_ROOT_KEY, Tag.TAG_COMPOUND)) {
            CompoundTag map = dataTag.getCompound(CCA_ROOT_KEY);
            for (String namespace : LEGACY_NAMESPACES) {
                String fullId = namespace + ":" + componentPath;
                if (map.contains(fullId, Tag.TAG_COMPOUND)) {
                    return map.getCompound(fullId);
                }
            }
        } else if (dataTag.contains(CCA_ROOT_KEY, Tag.TAG_LIST)) {
            ListTag list = dataTag.getList(CCA_ROOT_KEY, Tag.TAG_COMPOUND);
            for (Tag element : list) {
                if (element instanceof CompoundTag entry) {
                    String id = entry.getString("componentId");
                    for (String namespace : LEGACY_NAMESPACES) {
                        if ((namespace + ":" + componentPath).equals(id)) {
                            return entry;
                        }
                    }
                }
            }
        }
        return null;
    }
}
