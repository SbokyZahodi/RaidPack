#version 150

in vec3 Position;
in vec4 Color;
in vec2 UV0;
in vec3 Normal;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;

out vec4 vertexColor;
out vec2 texCoord0;
out vec3 localPos;
out vec3 viewPos;
out vec3 viewNormal;

void main() {
    vec4 vp = ModelViewMat * vec4(Position, 1.0);
    gl_Position = ProjMat * vp;
    localPos = Position;
    viewPos = vp.xyz;
    vec3 vn = mat3(ModelViewMat) * Normal;
    float vlen = length(vn);
    viewNormal = vlen > 1.0e-5 ? (vn / vlen) : vec3(0.0, 0.0, 1.0);
    texCoord0 = UV0;
    vertexColor = Color;
}
