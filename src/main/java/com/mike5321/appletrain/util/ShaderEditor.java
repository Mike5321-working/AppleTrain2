package com.mike5321.appletrain.util;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Lightweight line-based GLSL shader source editor used to inject the
 * {@code ubo_SectionOffsets} uniform block into Sodium's terrain vertex shader.
 */
public class ShaderEditor {
    private final List<String> lines;

    public ShaderEditor(String shaderSource) {
        this.lines = new ArrayList<>(Arrays.asList(shaderSource.split("\\R", -1)));
    }

    public ShaderEditor addAfter(String searchString, String newLine) {
        for (int i = 0; i < this.lines.size(); i++) {
            if (this.lines.get(i).contains(searchString)) {
                this.lines.add(i + 1, newLine);
                break;
            }
        }
        return this;
    }

    public ShaderEditor addBefore(String searchString, String newLine) {
        for (int i = 0; i < this.lines.size(); i++) {
            if (this.lines.get(i).contains(searchString)) {
                this.lines.add(i, newLine);
                break;
            }
        }
        return this;
    }

    public ShaderEditor addUniform(String uniformDeclaration) {
        for (int i = 0; i < this.lines.size(); i++) {
            if (this.lines.get(i).trim().startsWith("uniform ")) {
                this.lines.add(i, uniformDeclaration);
                break;
            }
        }
        return this;
    }

    public String build() {
        return String.join("\n", this.lines);
    }
}
