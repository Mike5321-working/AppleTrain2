#version 150

uniform sampler2D Sampler0; // Dark-field ice, brightness measures crystal density
uniform sampler2D Sampler1; // Scene before the frost and HUD
uniform vec4 Ice;           // Coverage, light direction xy, thaw
in vec2 texCoord0;
out vec4 fragColor;

void main() {
    vec2 uv = texCoord0;
    vec2 edge = min(uv, 1.0 - uv);
    if (edge.x > 0.26 && edge.y > 0.19) discard;
    vec3 crystal = texture(Sampler0, uv).rgb;
    float density = crystal.g;
    if (density < 0.022) discard;

    // Crystals advance in from the perimeter. Thin tips melt before thick ridges.
    float distanceIn = min(edge.x, edge.y * 1.48);
    float front = 0.255 * Ice.x - 0.027 + 0.036 * (density - 0.4);
    float growth = 1.0 - smoothstep(front - 0.025, front + 0.019, distanceIn);
    if (growth < 0.002) discard;
    vec2 dx = vec2(1.0 / float(textureSize(Sampler0, 0).x), 0.0);
    vec2 dy = vec2(0.0, 1.0 / float(textureSize(Sampler0, 0).y));
    vec2 slope = vec2(texture(Sampler0, uv - dx).g - texture(Sampler0, uv + dx).g,
                      texture(Sampler0, uv - dy).g - texture(Sampler0, uv + dy).g);
    vec3 normal = normalize(vec3(slope * 1.9, 1.0));
    vec3 light = normalize(vec3(Ice.yz, 1.0));
    float specular = pow(max(dot(normal, light), 0.0), 56.0);
    float fresnel = 1.0 - normal.z;

    // The framebuffer has the opposite Y orientation to a resource texture.
    vec2 sceneUV = vec2(uv.x, 1.0 - uv.y);
    vec2 bend = vec2(normal.x, -normal.y) * vec2(0.009, 0.016) * (0.65 + density);
    vec3 refracted = texture(Sampler1, sceneUV + bend).rgb;
    float opacity = smoothstep(0.022, 0.50, density);
    vec3 scattering = crystal * vec3(0.89, 1.04, 1.12);
    vec3 ice = mix(refracted * vec3(0.74, 0.88, 1.0), scattering, 0.50 + 0.38 * density);
    ice += vec3(0.74, 0.91, 1.0) * (0.18 * fresnel + 0.42 * specular) * density;
    ice += vec3(0.16, 0.08, 0.01) * Ice.w * density;
    fragColor = vec4(ice, opacity * growth * smoothstep(0.0, 0.24, Ice.x) * 0.94);
}
