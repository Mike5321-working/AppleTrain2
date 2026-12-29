package com.mike5321.appletrain.train;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.neoforged.fml.ModList;

import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.List;

/** Load on demand after registries freeze. No client or optional-mod class in a linked signature. */
final class ExternalMods {
    private ExternalMods() {}

    interface Probe<T> { T open() throws ReflectiveOperationException; }

    record Feature<T>(T api, String status) {
        T require() {
            if (api == null) throw new IllegalStateException(status);
            return api;
        }
    }

    static <T> Feature<T> probe(String name, Probe<T> probe, String... versions) {
        List<String> installed = new ArrayList<>(), errors = new ArrayList<>();
        for (int i = 0; i < versions.length; i += 2) {
            String id = versions[i], expected = versions[i + 1];
            String actual = ModList.get().getModContainerById(id)
                    .map(m -> m.getModInfo().getVersion().toString()).orElse("缺失");
            if (!expected.equals(actual)) errors.add(id + " " + actual + "（需要 " + expected + "）");
            else installed.add(id + " " + actual);
        }
        if (!errors.isEmpty()) return new Feature<>(null, name + " 已禁用 · " + String.join(", ", errors));
        try {
            return new Feature<>(probe.open(), name + " 可用 · " + String.join(", ", installed));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            return new Feature<>(null, name + " API 不兼容 · " + reason(failure));
        }
    }

    static String reason(Throwable error) {
        if (error instanceof InvocationTargetException e && e.getCause() != null) error = e.getCause();
        return error.getClass().getSimpleName() + " " + String.valueOf(error.getMessage());
    }

    static Block block(String id) {
        return BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse(id))
                .orElseThrow(() -> new IllegalStateException("缺少方块 " + id));
    }
}
