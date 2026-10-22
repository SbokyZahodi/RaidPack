#version 150

in vec3 Position;
in vec2 UV0;
in vec4 Color;
in vec3 Normal;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;

out vec3 worldPosition;
out vec3 surfaceNormal;
out vec2 texCoord;
out vec4 vertexColor;
out float viewDistance;

void main() {
    vec4 view = ModelViewMat * vec4(Position, 1.0);
    gl_Position = ProjMat * view;
    worldPosition = Position;
    surfaceNormal = Normal;
    texCoord = UV0;
    vertexColor = Color;
    viewDistance = length(view.xyz);
}
