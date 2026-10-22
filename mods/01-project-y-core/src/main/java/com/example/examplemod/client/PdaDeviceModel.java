package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;

/** Recessed glass and chamfered shell fitted to the active UI, without canvas gutters. */
final class PdaDeviceModel {
    private static final ResourceLocation TEXTURE = new ResourceLocation(ExampleMod.MODID, "textures/entity/pda_device.png");
    private static final int GRAPHITE = 0, RUBBER = 1, STEEL = 2, AMBER = 3, PORT = 4;

    static void render(PoseStack pose, MultiBufferSource buffers, int light) {
        pose.pushPose();
        try {
            // Keep the authored bevels, but fit the shell aperture to the
            // cropped glass. Text retains equal horizontal/vertical scale.
            pose.scale(1, PdaDeviceProjection.SHELL_HEIGHT_SCALE, 1);
            renderShell(pose, buffers, light);
        } finally { pose.popPose(); }
    }

    private static void renderShell(PoseStack pose, MultiBufferSource buffers, int light) {
        VertexConsumer out = buffers.getBuffer(RenderType.entityCutout(TEXTURE));
        PoseStack.Pose p = pose.last();
        // Layered octagons give the shell a bevel, not a stack of square
        // blocks. Glass sits INSIDE a 0.18-unit lip (about 11 design pixels).
        float[] back = ring(8.12F, 4.62F, .26F, -.58F);
        float[] shoulder = ring(8.26F, 4.76F, .32F, -.39F);
        float[] front = ring(8.18F, 4.68F, .26F, .035F);
        connect(p, out, light, back, shoulder, RUBBER);
        connect(p, out, light, shoulder, front, GRAPHITE);
        connect(p, out, light, front, ring(8.015F, 4.515F, .025F, .035F), GRAPHITE);
        connect(p, out, light, ring(8.015F, 4.515F, .025F, .035F),
                ring(8, 4.5F, 0, 0), RUBBER);
        box(p, out, light, -8.10F, -4.59F, -.59F, 8.10F, 4.59F, -.52F, GRAPHITE);
        // The glass backplate is recessed; the live display is drawn at z=.012.
        box(p, out, light, -8, -4.5F, -.05F, 8, 4.5F, 0, PORT);

        // Side pads wrap behind the shell. They don't take screen area.
        for (int side : new int[]{-1, 1}) {
            float x0 = side < 0 ? -8.32F : 8.18F;
            float x1 = side < 0 ? -8.18F : 8.32F;
            box(p, out, light, x0, -3.7F, -.43F, x1, -.8F, -.03F, RUBBER);
            for (int rib = 0; rib < 6; rib++) {
                float y = -3.5F + rib * .43F;
                box(p, out, light, x0 - .02F, y, -.40F, x1 + .02F, y + .07F, -.07F, GRAPHITE);
            }
            // Small corner fasteners, not a wide metal frame.
            for (int end : new int[]{-1, 1}) {
                float x = side * 8.07F, y = end * 4.59F;
                box(p, out, light, x - .045F, y - .045F, .036F, x + .045F, y + .045F, .05F, STEEL);
                box(p, out, light, x - .03F, y - .009F, .051F, x + .03F, y + .009F, .054F, PORT);
            }
        }
        // Power key and volume rocker on the upper edge; a recessed service
        // connector and speaker on the lower edge, all genuinely volumetric.
        box(p, out, light, 5.65F, 4.66F, -.32F, 6.65F, 4.82F, -.12F, RUBBER);
        box(p, out, light, -6.4F, 4.66F, -.32F, -4.6F, 4.79F, -.12F, RUBBER);
        box(p, out, light, -1.25F, -4.77F, -.40F, 1.25F, -4.66F, -.15F, RUBBER);
        box(p, out, light, -.6F, -4.78F, -.32F, .6F, -4.77F, -.21F, PORT);
        for (int slot = 0; slot < 4; slot++) {
            float x = -6.2F + slot * .30F;
            box(p, out, light, x, -4.69F, .036F, x + .13F, -4.57F, .045F, PORT);
        }
        box(p, out, LightTexture.FULL_BRIGHT, 6.95F, 4.57F, .036F, 7.18F, 4.63F, .048F, AMBER);
        // Battery door with two actual catches is visible during the draw.
        box(p, out, light, -5.7F, -3.7F, -.65F, 5.7F, 3.7F, -.59F, RUBBER);
        for (float x : new float[]{-4.8F, 4.8F})
            box(p, out, light, x, -3.9F, -.69F, x + .65F, -3.55F, -.64F, STEEL);
    }

    private static float[] ring(float x, float y, float cut, float z) {
        return new float[]{-x + cut, -y, z, x - cut, -y, z, x, -y + cut, z,
                x, y - cut, z, x - cut, y, z, -x + cut, y, z, -x, y - cut, z, -x, -y + cut, z};
    }

    private static void connect(PoseStack.Pose p, VertexConsumer out, int light, float[] a, float[] b, int tile) {
        for (int i = 0; i < 8; i++) {
            int j = (i + 1) % 8;
            face(p, out, light, a[i * 3], a[i * 3 + 1], a[i * 3 + 2],
                    a[j * 3], a[j * 3 + 1], a[j * 3 + 2], b[j * 3], b[j * 3 + 1], b[j * 3 + 2],
                    b[i * 3], b[i * 3 + 1], b[i * 3 + 2], tile);
        }
    }

    private static void box(PoseStack.Pose p, VertexConsumer out, int light,
                            float x0, float y0, float z0, float x1, float y1, float z1, int tile) {
        face(p,out,light,x0,y0,z1,x1,y0,z1,x1,y1,z1,x0,y1,z1,tile);
        face(p,out,light,x1,y0,z0,x0,y0,z0,x0,y1,z0,x1,y1,z0,tile);
        face(p,out,light,x1,y0,z1,x1,y0,z0,x1,y1,z0,x1,y1,z1,tile);
        face(p,out,light,x0,y0,z0,x0,y0,z1,x0,y1,z1,x0,y1,z0,tile);
        face(p,out,light,x0,y1,z1,x1,y1,z1,x1,y1,z0,x0,y1,z0,tile);
        face(p,out,light,x0,y0,z0,x1,y0,z0,x1,y0,z1,x0,y0,z1,tile);
    }

    private static void face(PoseStack.Pose p, VertexConsumer out, int light,
                             float ax,float ay,float az,float bx,float by,float bz,
                             float cx,float cy,float cz,float dx,float dy,float dz,int tile) {
        float ux = bx - ax, uy = by - ay, uz = bz - az;
        float vx = dx - ax, vy = dy - ay, vz = dz - az;
        float nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx;
        float length = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (length < 1e-6F) return;
        nx /= length; ny /= length; nz /= length;
        float u0 = (tile % 4) / 4F + .5F / 256, u1 = (tile % 4 + 1) / 4F - .5F / 256;
        float v0 = (tile / 4) / 4F + .5F / 256, v1 = (tile / 4 + 1) / 4F - .5F / 256;
        vertex(p,out,light,ax,ay,az,u0,v1,nx,ny,nz); vertex(p,out,light,bx,by,bz,u1,v1,nx,ny,nz);
        vertex(p,out,light,cx,cy,cz,u1,v0,nx,ny,nz); vertex(p,out,light,dx,dy,dz,u0,v0,nx,ny,nz);
    }

    private static void vertex(PoseStack.Pose p, VertexConsumer out, int light,
                               float x,float y,float z,float u,float v,float nx,float ny,float nz) {
        out.vertex(p.pose(),x,y,z).color(255,255,255,255).uv(u,v)
                .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(p.normal(),nx,ny,nz).endVertex();
    }
}
