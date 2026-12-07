package com.example.examplemod.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.VertexSorting;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL30;

/** A nested scene can change projection, viewport and framebuffer without affecting its GUI caller. */
public final class GuiSceneRenderState implements AutoCloseable {
    private final FieldHudRingCache.State state = new FieldHudRingCache.State().capture();
    private final Matrix4f projection = new Matrix4f(RenderSystem.getProjectionMatrix());
    private final VertexSorting sorting = RenderSystem.getVertexSorting();
    private final int vao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
    private final int buffer = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
    private final int depthFunc = GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
    private final double clearDepth = GL11.glGetDouble(GL11.GL_DEPTH_CLEAR_VALUE);
    private final int[] scissor = new int[4];
    private final int overlayTexture = RenderSystem.getShaderTexture(1);
    private final int lightTexture = RenderSystem.getShaderTexture(2);

    public GuiSceneRenderState() {
        GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX, scissor);
        RenderSystem.getModelViewStack().pushPose();
    }

    @Override public void close() {
        BufferUploader.invalidate();
        GlStateManager._glBindVertexArray(vao);
        GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, buffer);
        RenderSystem.getModelViewStack().popPose();
        RenderSystem.applyModelViewMatrix();
        RenderSystem.setProjectionMatrix(projection, sorting);
        RenderSystem.setShaderTexture(1, overlayTexture);
        RenderSystem.setShaderTexture(2, lightTexture);
        state.restore();
        RenderSystem.depthFunc(depthFunc);
        RenderSystem.clearDepth(clearDepth);
        GlStateManager._scissorBox(scissor[0], scissor[1], scissor[2], scissor[3]);
    }
}
