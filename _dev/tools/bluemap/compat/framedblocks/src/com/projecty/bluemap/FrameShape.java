package com.projecty.bluemap;

import de.bluecolored.bluemap.core.world.BlockState;
import java.util.Arrays;

/** FramedBlocks 9.4.3 corner order: NW, SW, SE, NE for an upward face. */
public final class FrameShape {
    final float[] depth = {1, 1, 1, 1};
    final int face;
    final boolean split13;
    private int postAxis = -1;

    FrameShape(int face, float[] depth, boolean rotateSplit) {
        this.face = face;
        System.arraycopy(depth, 0, this.depth, 0, 4);
        this.split13 = (Math.abs(depth[1] - depth[3]) > Math.abs(depth[0] - depth[2])) != rotateSplit;
    }

    static FrameShape from(BlockState state, FramedBlocksAddon.FrameEntity entity) {
        String name = state.getId().getValue();
        boolean rotate = "true".equals(state.getProperties().get("rot_split_line"));
        float[] d = {1, 1, 1, 1};
        if (name.equals("framed_post")) {
            FrameShape post = new FrameShape(-1, d, false);
            post.postAxis = switch (state.getProperties().getOrDefault("axis", "y")) {
                case "x" -> 0; case "y" -> 1; case "z" -> 2; default -> -1;
            };
            return post.postAxis < 0 ? null : post;
        }
        if (name.equals("framed_collapsible_block")) {
            for (int i = 0; i < 4; i++) {
                int offset = (entity.offsets >>> (i * 5)) & 31;
                if (offset > 16) return null;
                d[i] = 1 - offset / 16f;
            }
            if (d[0] == d[1] && d[1] == d[2] && d[2] == d[3])
                for (int i = 0; i < 4; i++) d[i] = Math.max(d[i], .001f);
            if (entity.face < -1 || entity.face > 5) return null;
            return new FrameShape(entity.face, d, rotate);
        }
        String type = state.getProperties().getOrDefault("type", "bottom");
        if (!type.equals("bottom") && !type.equals("top")) return null;
        int facing = switch (state.getProperties().getOrDefault("facing", "north")) {
            case "north" -> 0; case "east" -> 1; case "south" -> 2; case "west" -> 3;
            default -> -1;
        };
        if (facing < 0) return null;
        // Terrain slopes in this world use the y-oriented material face.
        if (!"true".equals(state.getProperties().get("yslope"))) return null;
        if (name.equals("framed_slope")) {
            Arrays.fill(d, 0);
            int[][] high = {{0, 3}, {3, 2}, {2, 1}, {1, 0}};
            for (int i : high[facing]) d[i] = 1;
        } else if (name.equals("framed_corner_slope")) {
            Arrays.fill(d, 0);
            d[new int[]{0, 3, 2, 1}[facing]] = 1;
        } else if (name.equals("framed_inner_corner_slope")) {
            d[new int[]{2, 1, 0, 3}[facing]] = 0;
        } else return null;
        if(type.equals("top")) d = new float[]{d[1],d[0],d[3],d[2]};
        return new FrameShape(type.equals("top") ? 0 : 1, d, false);
    }

    int corner(float x, float y, float z) {
        return switch (face) {
            case 0 -> x < .5f ? (z > .5f ? 0 : 1) : (z > .5f ? 3 : 2);
            case 1 -> x < .5f ? (z < .5f ? 0 : 1) : (z < .5f ? 3 : 2);
            case 2 -> y > .5f ? (x > .5f ? 0 : 3) : (x > .5f ? 1 : 2);
            case 3 -> y > .5f ? (x < .5f ? 0 : 3) : (x < .5f ? 1 : 2);
            case 4 -> y > .5f ? (z < .5f ? 0 : 3) : (z < .5f ? 1 : 2);
            case 5 -> y > .5f ? (z > .5f ? 0 : 3) : (z > .5f ? 1 : 2);
            default -> 0;
        };
    }

    boolean isCollapsedFace(float x, float y, float z) {
        return switch (face) {
            case 0 -> y < .001f; case 1 -> y > .999f;
            case 2 -> z < .001f; case 3 -> z > .999f;
            case 4 -> x < .001f; case 5 -> x > .999f;
            default -> false;
        };
    }

    float[] deform(float x, float y, float z) {
        if (postAxis >= 0) {
            // Installed FramedBlocks 9.4.3 PillarShapes.POST is 4/16 wide,
            // centered at 8/16, with its full length along the selected axis.
            float[] p = {x, y, z};
            for (int i = 0; i < 3; i++) if (i != postAxis) p[i] = .375f + p[i] * .25f;
            return p;
        }
        if (face < 0 || !isCollapsedFace(x, y, z)) return new float[]{x, y, z};
        float d = depth[corner(x, y, z)];
        return switch (face) {
            case 0 -> new float[]{x, 1-d, z}; case 1 -> new float[]{x, d, z};
            case 2 -> new float[]{x, y, 1-d}; case 3 -> new float[]{x, y, d};
            case 4 -> new float[]{1-d, y, z}; case 5 -> new float[]{d, y, z};
            default -> new float[]{x, y, z};
        };
    }
}
