package com.mike5321.appletrain.mixin.compat.sodium;

import com.mike5321.appletrain.compat.SodiumSceneryHelper;
import io.github.douira.glsl_transformer.ast.node.TranslationUnit;
import io.github.douira.glsl_transformer.ast.node.statement.CompoundStatement;
import io.github.douira.glsl_transformer.ast.query.Root;
import io.github.douira.glsl_transformer.ast.transform.ASTInjectionPoint;
import io.github.douira.glsl_transformer.ast.transform.ASTParser;
import net.irisshaders.iris.gl.shader.ShaderType;
import net.irisshaders.iris.pipeline.transform.parameter.SodiumParameters;
import net.irisshaders.iris.pipeline.transform.transformer.SodiumTransformer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * Injects {@code ubo_SectionOffsets} into Iris-transformed Sodium terrain vertex shaders via
 * {@code glsl-transformer}. Hooked on {@code injectVertInit} so both compatibility-profile
 * ({@code SodiumTransformer}) and core-profile ({@code SodiumCoreTransformer}) shader packs work.
 */
@Mixin(value = SodiumTransformer.class, remap = false)
public class SodiumTransformerMixin {
    @Inject(method = "injectVertInit", at = @At("TAIL"))
    private static void appletrain$addVertexOffset(
            ASTParser t,
            TranslationUnit tree,
            Root root,
            SodiumParameters parameters,
            boolean useNormal,
            CallbackInfo ci
    ) {
        if (parameters.type.glShaderType == ShaderType.VERTEX
                && !root.identifierIndex.has(SodiumSceneryHelper.UBO_BLOCK_NAME)) {
            List<String> declarations = List.of(
                    SodiumSceneryHelper.GLSL_STRUCT_DECL,
                    SodiumSceneryHelper.GLSL_UBO_DECL
            );
            tree.parseAndInjectNodes(t, ASTInjectionPoint.BEFORE_FUNCTIONS, declarations.stream());

            CompoundStatement vertInit = tree.getOneFunctionDefinitionBody("_vert_init");
            if (vertInit != null) {
                vertInit.getStatements().add(
                        t.parseStatement(root, SodiumSceneryHelper.GLSL_IRIS_OFFSET_STMT)
                );
            }
        }
    }
}
