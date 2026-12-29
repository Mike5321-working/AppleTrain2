package com.mike5321.appletrain.datagen;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.CachedOutput;
import net.minecraft.data.DataProvider;
import net.minecraft.data.PackOutput;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.ValidationContext;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;

import java.util.HashMap;
import java.util.concurrent.CompletableFuture;

// Vanilla LootTableProvider forces a per-table random_sequence. Keep the original world RNG for block drops.
record ModLootTableProvider(PackOutput output, CompletableFuture<HolderLookup.Provider> lookup) implements DataProvider {
    @Override
    public CompletableFuture<?> run(CachedOutput cache) {
        return lookup.thenCompose(registries -> {
            var paths = output.createRegistryElementsPathProvider(Registries.LOOT_TABLE);
            var tables = new HashMap<ResourceLocation, LootTable>();
            var problems = new ProblemReporter.Collector();
            var context = new ValidationContext(problems, LootContextParamSets.BLOCK, registries.asGetterLookup());
            new ModBlockLoot(registries).generate((key, builder) -> {
                var table = builder.setParamSet(LootContextParamSets.BLOCK).build();
                table.validate(context.enterElement(key.location().toString(), key));
                tables.put(key.location(), table);
            });
            problems.getReport().ifPresent(report -> {
                throw new IllegalStateException("Invalid block loot tables: " + report);
            });
            return CompletableFuture.allOf(tables.entrySet().stream()
                    .map(e -> DataProvider.saveStable(cache, registries, LootTable.DIRECT_CODEC,
                            e.getValue(), paths.json(e.getKey())))
                    .toArray(CompletableFuture[]::new));
        });
    }

    @Override
    public String getName() {
        return "AppleTrain Block Loot Tables";
    }
}
