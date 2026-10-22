#version 150

uniform sampler2D Sampler0;
uniform vec3 CameraPosition;
uniform float SceneTime;
uniform float ScenePass;

in vec3 worldPosition;
in vec3 surfaceNormal;
in vec2 texCoord;
in vec4 vertexColor;
in float viewDistance;

out vec4 fragColor;

void main() {
    vec3 fogColor = vec3(0.37, 0.405, 0.40);
    vec3 normal = normalize(surfaceNormal);
    vec3 view = normalize(CameraPosition - worldPosition);
    vec3 color;
    float alpha;
    if (ScenePass < 0.5) {
        vec4 sampleColor = texture(Sampler0, texCoord);
        if (sampleColor.a < 0.45) discard;
        color = sampleColor.rgb * vertexColor.rgb;
        float diffuse = max(0.0, dot(normal, normalize(vec3(-0.4, 0.85, 0.3))));
        color *= 0.66 + diffuse * 0.44;
        // A restrained wet sheen on upward-facing yard surfaces; no simulated world reflections.
        if (normal.y > 0.9 && worldPosition.y < 0.05) {
            float fresnel = pow(1.0 - max(dot(view, normal), 0.0), 4.0);
            color = mix(color, fogColor * 0.75, fresnel * 0.25);
            if (worldPosition.x > -9.0 && worldPosition.x < 10.0 && worldPosition.z > 3.0)
                color *= 0.72;
        }
        alpha = 1.0;
    } else if (ScenePass < 1.5) {
        color = vertexColor.rgb;
        alpha = vertexColor.a;
    } else {
        float ripple = sin(worldPosition.x * 32.0 + SceneTime * 4.0)
                     * sin(worldPosition.z * 27.0 - SceneTime * 3.0);
        float fresnel = pow(1.0 - max(dot(view, normal), 0.0), 3.0);
        color = fogColor * (0.7 + fresnel * 0.3 + ripple * 0.025);
        alpha = vertexColor.a * (0.30 + fresnel * 0.40);
    }
    float fog = 1.0 - exp(-pow(viewDistance * 0.021, 1.6));
    color = mix(color, fogColor, clamp(fog, 0.0, 1.0));
    if (ScenePass > 0.5 && ScenePass < 1.5) alpha *= 1.0 - fog * 0.85;
    fragColor = vec4(color, alpha);
}
