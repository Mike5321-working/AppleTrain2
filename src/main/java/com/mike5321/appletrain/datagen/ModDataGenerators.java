package com.mike5321.appletrain.datagen;

import net.neoforged.neoforge.data.event.GatherDataEvent;

public final class ModDataGenerators {
    private ModDataGenerators() {
    }

    public static void gatherData(GatherDataEvent event) {
        var output = event.getGenerator().getPackOutput();
        var lookup = event.getLookupProvider();
        var files = event.getExistingFileHelper();

        if (event.includeServer()) {
            var blocks = event.addProvider(new ModBlockTagsProvider(output, lookup, files));
            event.addProvider(new ModItemTagsProvider(output, lookup, blocks.contentsGetter(), files));
            event.addProvider(new ModLootTableProvider(output, lookup));
        }

        if (event.includeClient()) {
            event.addProvider(new ModBlockStates(output, files));
            event.addProvider(new ModParticlesProvider(output, files));
            event.addProvider(new ModSoundsProvider(output, files));
        }
    }
}
