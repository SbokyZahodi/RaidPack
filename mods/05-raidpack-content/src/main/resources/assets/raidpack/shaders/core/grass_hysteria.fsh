#version 150
#extension GL_ARB_explicit_attrib_location : require

in vec4 leafColor;
in vec2 nativeLight;
in vec3 nativePos;
layout(location = 0) out vec4 material0;
layout(location = 1) out vec4 material1;

float packPair(vec2 value) {
    return dot(floor(clamp(value, 0.0, 1.0) * 255.0 + 0.5), vec2(1.0, 256.0)) / 65535.0;
}

vec2 encodeNormal(vec3 normal) {
    vec2 oct = normal.xy / (abs(normal.x) + abs(normal.y) + abs(normal.z));
    if (normal.z <= 0.0) oct = (1.0 - abs(oct.yx)) * mix(vec2(-1.0), vec2(1.0), step(0.0, oct));
    return oct * 0.5 + 0.5;
}

void main() {
    // Rasterize the actual leaf silhouette, with the pack's jitter/TAA. No
    // screen-space dither, alpha threshold or blending of packed material IDs.
    vec3 normal = cross(dFdx(nativePos), dFdy(nativePos));
    // Upright leaf normals do not inherit the ground slope. In Hysteria the
    // upward component is also the rain-puddle mask: blades cannot become puddles.
    normal.y = 0.0;
    normal = dot(normal, normal) > 1e-12 ? normalize(normal) : vec3(0.0, 0.0, 1.0);
    vec2 encoded = encodeNormal(normal);
    // RGBA16 stores two 8-bit normal components. Rounding 0.5 up to 128/255
    // creates a small positive Y and re-enables puddles even on a vertical leaf.
    if (normal.z > 0.0) encoded.y = 127.0 / 255.0;
    material0 = vec4(packPair(leafColor.rg), packPair(vec2(leafColor.b, 2.0 / 255.0)),
                     packPair(encoded), packPair(nativeLight));
    // Detailed normal and a matte, non-emissive specular map (LabPBR/old PBR).
    material1 = vec4(encoded, 0.0, 0.0);
}
