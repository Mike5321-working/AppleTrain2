#version 150

uniform sampler2D Sampler0;
in vec4 vertexColor;
in vec2 texCoord0;
out vec4 fragColor;

void main() {
    // Keep low alpha in the headlight, wisps and fog instead of clipping at 10%.
    fragColor = vertexColor * texture(Sampler0, texCoord0);
}
