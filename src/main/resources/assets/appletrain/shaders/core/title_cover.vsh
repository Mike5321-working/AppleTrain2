#version 150

in vec3 Position;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec4 Page; // GUI dimensions, time, printed width
out vec2 paper;
out float incidence;

void main() {
    paper = Position.xy;
    float aspect = Page.y / Page.x;
    float turn = smoothstep(0.0, .95, Page.z);
    float lift = sin(3.141593 * turn);

    // Express the sheet in widths, relative to a slightly inclined spine.
    vec2 flatPoint = vec2(min(1.0, paper.x), (paper.y - .5) * aspect);
    vec2 across = normalize(vec2(1.0, -min(.095, .064 / aspect)));
    float u = dot(flatPoint, across);
    float yaw = 1.32 * turn;
    // The upper corner lifts a little ahead of the lower one.
    float corner = 1.0 - paper.y;
    float bend = (.38 + .21 * corner * corner) * lift;
    float angle = yaw + bend * u;

    // Integrate the rotating tangent along an arc of constant length.
    float halfArc = .5 * bend * u;
    float chord = abs(halfArc) < .0001 ? u : u * sin(halfArc) / halfArc;
    float depth = chord * sin(yaw + halfArc);
    vec2 plane = flatPoint + across * (chord * cos(yaw + halfArc) - u);
    plane.x -= .21 * turn + .06 * lift;
    incidence = angle;

    // Preserve perspective-correct interpolation of the printed lettering.
    float distanceRatio = 1.0 - depth / 2.65;
    vec2 view = (plane - vec2(.5, 0.0)) / distanceRatio;
    view.x += max(0.0, paper.x - 1.0);
    vec2 screen = view * Page.x + Page.xy * .5;
    gl_Position = (ProjMat * ModelViewMat * vec4(screen, 0.0, 1.0)) * distanceRatio;
}
