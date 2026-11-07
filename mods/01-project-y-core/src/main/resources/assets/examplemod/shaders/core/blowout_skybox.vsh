#version 150

in vec3 Position;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;

out vec2 screenUv;

void main() {
    screenUv = Position.xy;
    // Clip-space z=1 passes Minecraft's depth-equal sky mask exactly.
    gl_Position = ProjMat * ModelViewMat * vec4(Position.xy, 1.0, 1.0);
}
