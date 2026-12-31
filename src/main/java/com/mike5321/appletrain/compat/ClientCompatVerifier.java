package com.mike5321.appletrain.compat;

import com.mike5321.appletrain.AppleTrainMod;
import it.unimi.dsi.fastutil.objects.Object2ObjectMaps;
import net.caffeinemc.mods.sodium.client.gl.shader.GlShader;
import net.caffeinemc.mods.sodium.client.gl.shader.ShaderConstants;
import net.caffeinemc.mods.sodium.client.gl.shader.ShaderLoader;
import net.caffeinemc.mods.sodium.client.gl.shader.ShaderType;
import net.caffeinemc.mods.sodium.client.render.chunk.DefaultChunkRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.shader.DefaultShaderInterface;
import net.irisshaders.iris.gl.blending.AlphaTest;
import net.irisshaders.iris.pipeline.programs.SodiumShader;
import net.irisshaders.iris.pipeline.transform.PatchShaderType;
import net.irisshaders.iris.pipeline.transform.TransformPatcher;
import net.irisshaders.iris.pipeline.transform.transformer.SodiumCoreTransformer;
import net.irisshaders.iris.pipeline.transform.transformer.SodiumTransformer;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.opengl.GL20C;

import java.util.Map;

/**
 * Opt-in client runtime self-verification triggered only when {@code -Dappletrain.verifyCompat=true}
 * is passed (e.g. {@code ./gradlew runClient -PwithIris=true -PverifyCompat=true}).
 * Forces Mixin transformation on all active scenery/compat target classes, verifies GLSL UBO
 * injection, compiles patched shaders on the live OpenGL context, and shuts down cleanly.
 */
public final class ClientCompatVerifier {
    public static final String VERIFY_PROPERTY = "appletrain.verifyCompat";

    private ClientCompatVerifier() {
    }

    public static void registerIfEnabled() {
        if (Boolean.getBoolean(VERIFY_PROPERTY)) {
            NeoForge.EVENT_BUS.addListener(ClientCompatVerifier::onFrameRendered);
        }
    }

    private static boolean started;

    private static void onFrameRendered(RenderFrameEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        // FMLClientSetupEvent runs while the initial reload can still mutate TextureManager.
        if (started || !minecraft.isGameLoadFinished() || minecraft.getOverlay() != null) {
            return;
        }
        started = true;
        var modList = FMLLoader.getLoadingModList();
        boolean sodiumLoaded = modList != null && modList.getModFileById("sodium") != null;
        boolean irisLoaded = modList != null && modList.getModFileById("iris") != null;
        boolean voiceChatLoaded = modList != null && modList.getModFileById("voicechat") != null;

        AppleTrainMod.LOGGER.info(
                "[CompatVerify] Starting live client compatibility verification (sodium={}, iris={}, voicechat={})",
                sodiumLoaded, irisLoaded, voiceChatLoaded
        );

        try {
            // Always force vanilla scenery/darkness Mixin target classes
            Class.forName("net.minecraft.client.renderer.LevelRenderer");
            Class.forName("net.minecraft.client.multiplayer.ClientChunkCache");
            Class.forName("net.minecraft.client.multiplayer.ClientPacketListener");
            Class.forName("net.minecraft.client.Options");
            Class.forName("net.minecraft.client.renderer.LightTexture");

            if (sodiumLoaded) {
                SodiumVerifier.verify();
            }
            if (sodiumLoaded && irisLoaded) {
                IrisVerifier.verify();
            } else if (IrisHelper.isIrisShaderPackInUse()) {
                throw new AssertionError("IrisHelper.isIrisShaderPackInUse() returned true while Iris is absent");
            }
            if (voiceChatLoaded != VoiceChatCompat.isVoiceChatLoaded()) {
                throw new AssertionError("VoiceChatCompat.isVoiceChatLoaded() mismatch");
            }

            AppleTrainMod.LOGGER.info(
                    "[CompatVerify] PASSED all client compatibility checks (sodium={}, iris={}, voicechat={})!",
                    sodiumLoaded, irisLoaded, voiceChatLoaded
            );
        } catch (Throwable t) {
            AppleTrainMod.LOGGER.error("[CompatVerify] FAILED client compatibility verification!", t);
            throw new IllegalStateException("AppleTrain client compatibility verification failed", t);
        } finally {
            minecraft.stop();
        }
    }

    private static void compileGlVertexShader(String label, String glslSource) {
        int shaderId = GL20C.glCreateShader(GL20C.GL_VERTEX_SHADER);
        try {
            GL20C.glShaderSource(shaderId, glslSource);
            GL20C.glCompileShader(shaderId);
            if (GL20C.glGetShaderi(shaderId, GL20C.GL_COMPILE_STATUS) != GL20C.GL_TRUE) {
                String log = GL20C.glGetShaderInfoLog(shaderId);
                throw new AssertionError("OpenGL failed to compile " + label + " vertex shader:\n" + log + "\n--- SOURCE ---\n" + glslSource);
            }
        } finally {
            GL20C.glDeleteShader(shaderId);
        }
    }

    private static final class SodiumVerifier {
        private static void verify() throws ClassNotFoundException {
            // Force-load all 5 Sodium mixin target classes so Mixin verifies every injection/local/field target
            Class<?>[] targets = {
                    DefaultChunkRenderer.class,
                    DefaultShaderInterface.class,
                    ShaderLoader.class,
                    Class.forName("net.caffeinemc.mods.sodium.client.render.chunk.occlusion.OcclusionCuller"),
                    Class.forName("net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager")
            };
            for (Class<?> target : targets) {
                if (target == null) {
                    throw new AssertionError("Null target class");
                }
                boolean hasAppleTrainMember = false;
                for (var method : target.getDeclaredMethods()) {
                    if (method.getName().contains("appletrain$") || method.getName().contains("handler$")) {
                        hasAppleTrainMember = true;
                        break;
                    }
                }
                if (!hasAppleTrainMember) {
                    throw new AssertionError("Expected AppleTrain Mixin members on " + target.getName());
                }
            }

            if (!SodiumShaderInterface.class.isAssignableFrom(DefaultShaderInterface.class)) {
                throw new AssertionError("DefaultShaderInterface does not implement SodiumShaderInterface");
            }

            ResourceLocation vshId = ResourceLocation.fromNamespaceAndPath("sodium", "blocks/block_layer_opaque.vsh");
            String source = ShaderLoader.getShaderSource(vshId);
            if (!source.contains(SodiumSceneryHelper.UBO_BLOCK_NAME)
                    || !source.contains(SodiumSceneryHelper.GLSL_SODIUM_OFFSET_STMT.trim())) {
                throw new AssertionError("ShaderLoaderMixin failed to inject ubo_SectionOffsets into block_layer_opaque.vsh");
            }

            // Compile the real Sodium terrain vertex shader on the live OpenGL context
            ShaderConstants.Builder constantsBuilder = ShaderConstants.builder();
            constantsBuilder.add("USE_VERTEX_COMPRESSION");
            constantsBuilder.add("USE_FOG");
            ShaderConstants constants = constantsBuilder.build();
            GlShader compiled = ShaderLoader.loadShader(ShaderType.VERTEX, vshId, constants);
            compiled.delete();

            var modList = FMLLoader.getLoadingModList();
            var sodiumMod = modList != null ? modList.getModFileById("sodium") : null;
            String sodiumVer = sodiumMod != null ? sodiumMod.versionString() : "unknown";
            AppleTrainMod.LOGGER.info("[CompatVerify] Sodium {} Mixins (3/3) and GLSL UBO vertex shader compilation verified.", sodiumVer);
        }
    }

    private static final class IrisVerifier {
        private static final String SAMPLE_COMPAT_VSH = """
                #version 120
                void main() {
                    gl_Position = gl_ModelViewProjectionMatrix * gl_Vertex;
                }
                """;

        private static final String SAMPLE_CORE_VSH = """
                #version 330 core
                in vec3 vaPosition;
                uniform mat4 modelViewMatrix;
                uniform mat4 projectionMatrix;
                uniform vec3 chunkOffset;
                void main() {
                    gl_Position = projectionMatrix * modelViewMatrix * vec4(vaPosition + chunkOffset, 1.0);
                }
                """;

        private static final String SAMPLE_FSH = """
                #version 120
                void main() {
                    gl_FragData[0] = vec4(1.0);
                }
                """;

        private static final String SAMPLE_CORE_FSH = """
                #version 330 core
                out vec4 fragColor;
                void main() {
                    fragColor = vec4(1.0);
                }
                """;

        private static void verify() {
            // Force-load Iris mixin targets so Mixin verifies SodiumShaderMixin and SodiumTransformerMixin
            Class<?>[] targets = {
                    SodiumShader.class,
                    SodiumTransformer.class,
                    SodiumCoreTransformer.class
            };
            for (Class<?> target : targets) {
                if (target == null) {
                    throw new AssertionError("Null Iris target class");
                }
            }

            if (!SodiumShaderInterface.class.isAssignableFrom(SodiumShader.class)) {
                throw new AssertionError("Iris SodiumShader does not implement SodiumShaderInterface");
            }

            // 1. Verify Iris compatibility-profile shader pack transformation & live OpenGL compilation
            Map<PatchShaderType, String> compatPatched = TransformPatcher.patchSodium(
                    "appletrain_verify_compat",
                    SAMPLE_COMPAT_VSH,
                    null,
                    null,
                    null,
                    SAMPLE_FSH,
                    AlphaTest.ALWAYS,
                    Object2ObjectMaps.emptyMap()
            );
            verifyTransformedIrisVertex("Iris compat-profile", compatPatched.get(PatchShaderType.VERTEX));

            // 2. Verify Iris core-profile shader pack transformation & live OpenGL compilation
            Map<PatchShaderType, String> corePatched = TransformPatcher.patchSodium(
                    "appletrain_verify_core",
                    SAMPLE_CORE_VSH,
                    null,
                    null,
                    null,
                    SAMPLE_CORE_FSH,
                    AlphaTest.ALWAYS,
                    Object2ObjectMaps.emptyMap()
            );
            verifyTransformedIrisVertex("Iris core-profile", corePatched.get(PatchShaderType.VERTEX));

            AppleTrainMod.LOGGER.info("[CompatVerify] Iris 1.8.x Mixins (2/2) and both compat + core GLSL AST UBO compilation verified.");
        }

        private static void verifyTransformedIrisVertex(String label, String glsl) {
            if (glsl == null || !glsl.contains(SodiumSceneryHelper.UBO_BLOCK_NAME) || !glsl.contains("u_AppleTrainOffsets")) {
                throw new AssertionError(label + " vertex shader missing ubo_SectionOffsets injection:\n" + glsl);
            }
            compileGlVertexShader(label, glsl);
        }
    }
}
