#version 150

uniform sampler2D Sampler0;
uniform vec4 Page;
in vec2 paper;
in float incidence;
out vec4 fragColor;

void main() {
    float t = Page.z;
    float light = smoothstep(.015, .28, t);
    float edge = 1.0 - paper.x;
    if (edge < 0.0) {
        float shade = .78 * exp(23.0 * edge) * smoothstep(-.19, -.08, edge);
        fragColor = vec4(.003, .006, .01, shade * light * (1.0 - smoothstep(.64, .92, t)));
        return;
    }

    // The logo is ink on the front, with the exact layout of StartupScene at rest.
    vec2 logo = (paper - .5) * Page.xy * (717.0 / Page.w) + vec2(358.5, 82.0);
    // Integrate over the pixel footprint so the thin rails stay smooth as they tilt.
    vec2 uv = logo / vec2(717, 264);
    vec2 dx = dFdx(uv), dy = dFdy(uv);
    float ink = 0.0;
    if (logo.x > 0.0 && logo.x < 717.0 && logo.y > 0.0 && logo.y < 164.0) {
        for (int i = 0; i < 4; ++i) {
            for (int j = 0; j < 4; ++j) {
                vec2 offset = ((float(i) - 1.5) * dx + (float(j) - 1.5) * dy) * .27;
                ink += textureLod(Sampler0, uv + offset, 0.0).a / 16.0;
            }
        }
    }

    // A broad grazing reflection and a fine, brighter bevel travel with the cover.
    float glint = (incidence - .64 - .046 * (paper.y - .5)) / .135;
    float sheen = exp(-glint * glint);
    float grain = fract(52.982 * fract(dot(gl_FragCoord.xy, vec2(.06711, .00584)))) - .5;
    float stock = .012 + .022 * paper.x + (.12 - .068 * paper.y) * sheen + .009 * grain;
    float rim = edge / max(.0001, fwidth(paper.x));
    stock += .065 * exp(-edge * 70.0) + .29 * (1.0 - smoothstep(.25, 2.15, rim));
    vec3 graphite = vec3(.89, .95, 1.0) * stock * light;
    float white = 1.0 - .56 * smoothstep(.12, 1.25, incidence);
    fragColor = vec4(mix(graphite, vec3(white), ink), 1.0);
}
