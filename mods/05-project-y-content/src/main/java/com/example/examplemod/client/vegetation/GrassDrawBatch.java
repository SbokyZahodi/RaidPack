package com.example.examplemod.client.vegetation;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.shaders.Uniform;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexBuffer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL13;
import com.example.examplemod.compat.oculus.HysteriaGrassPipeline;

/** Bind invariant shader state once per coverage pass; upload only tile-dependent uniforms. */
final class GrassDrawBatch {
    final ShaderInstance shader;
    private final Uniform origin, playerLocal, fade, lightSize, lightOrigin;
    private int boundTexture;
    private float uploadedFade;
    private int uploadedLightSize, uploadedLightX, uploadedLightY;

    GrassDrawBatch(ShaderInstance shader) {
        this.shader = shader;
        origin = shader.getUniform("TileOrigin");
        playerLocal = shader.getUniform("PlayerLocal");
        fade = shader.getUniform("TileFade");
        lightSize = shader.getUniform("LightAtlasSize");
        lightOrigin = shader.getUniform("LightAtlasOrigin");
    }

    void begin(int pass, Matrix4f projection, int lightmap) {
        uploadedFade = Float.NaN;
        uploadedLightSize = uploadedLightX = uploadedLightY = Integer.MIN_VALUE;
        shader.PROJECTION_MATRIX.set(projection);
        shader.getUniform("EdgePass").set((float) pass);
        shader.setSampler("RootLight", lightmap);
        shader.apply();
        // Other renderers may bind textures outside GlStateManager. Synchronize
        // both the cached and physical lightmap binding before either grass pass.
        GrassShaders.bindTexture(1, lightmap);
        // apply() also applies the JSON BlendMode. Set the pass state afterwards.
        RenderSystem.depthMask(pass == 0);
        if (pass == 0) RenderSystem.disableBlend();
        else { RenderSystem.enableBlend(); RenderSystem.defaultBlendFunc(); }
        boundTexture = lightmap;
    }

    void beginNative(Matrix4f projection) {
        uploadedFade = Float.NaN;
        shader.PROJECTION_MATRIX.set(projection);
        shader.apply();
        HysteriaGrassPipeline.begin();
    }

    void draw(VertexBuffer buffer, Matrix4f view, int x, int y, int z, Vec3 player,
              GrassLightCache lighting, boolean shaderPack, float arrival) {
        shader.MODEL_VIEW_MATRIX.set(view); shader.MODEL_VIEW_MATRIX.upload();
        origin.set((float) x, (float) z); origin.upload();
        playerLocal.set((float) (player.x - x), (float) (player.y - y), (float) (player.z - z)); playerLocal.upload();
        if (arrival != uploadedFade) {
            fade.set(arrival); fade.upload();
            uploadedFade = arrival;
        }
        if (shaderPack) {
            if (uploadedLightSize != lighting.size()) {
                lightSize.set((float) lighting.size()); lightSize.upload();
                uploadedLightSize = lighting.size();
            }
            if (uploadedLightX != lighting.x() || uploadedLightY != lighting.y()) {
                lightOrigin.set((float) lighting.x(), (float) lighting.y()); lightOrigin.upload();
                uploadedLightX = lighting.x(); uploadedLightY = lighting.y();
            }
            int texture = lighting.texture();
            if (texture != boundTexture) {
                // RootLight is sampler 0 in grass_wind.json; Sampler2 stays bound on 1.
                GlStateManager._activeTexture(GL13.GL_TEXTURE0);
                GlStateManager._bindTexture(texture);
                boundTexture = texture;
            }
        }
        buffer.bind();
        buffer.draw();
    }
}
