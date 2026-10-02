#version 150

in vec3 Position;
in vec4 Color;
in vec2 UV0;
out vec4 vertexColor;
out vec3 localPos;

void main() {
    gl_Position = vec4(Position.xy, 0.0, 1.0);
    vertexColor = Color;
    localPos = vec3(UV0 * 2.0 - 1.0, 0.0);
}
