package com.projecty.bluemap;

import de.bluecolored.bluemap.core.map.hires.ArrayTileModel;
import de.bluecolored.bluemap.core.map.hires.TileModel;
import de.bluecolored.bluemap.core.map.hires.TileModelView;
import java.lang.reflect.Field;

/** Version-pinned adapter for BlueMap 5.29's triangle buffers. */
final class FrameMesh {
    private static final Field POSITION = field("position"), UV = field("uv"), AO = field("ao"),
            COLOR = field("color"), SUN = field("sunlight"), LIGHT = field("blocklight"), MATERIAL = field("materialIndex");
    private static Field field(String name) {
        try {
            Field field = ArrayTileModel.class.getDeclaredField(name);
            field.setAccessible(true);
            return field;
        } catch (ReflectiveOperationException ex) { throw new ExceptionInInitializerError(ex); }
    }

    static boolean canDeform(ArrayTileModel input, FrameShape shape) {
        try {
            float[] p=(float[])POSITION.get(input);
            int collapsedCorners=0;
            for(int face=0;face<input.size();face++) {
                boolean collapsed=true;
                for(int v=0;v<3;v++) {
                    int i=face*9+v*3;
                    for(int axis=0;axis<3;axis++)
                        if(Math.abs(p[i+axis])>.001f && Math.abs(p[i+axis]-1)>.001f) return false;
                    collapsed &= shape.isCollapsedFace(p[i],p[i+1],p[i+2]);
                }
                if(collapsed) for(int v=0;v<3;v++) {
                    int i=face*9+v*3;
                    collapsedCorners |= 1 << shape.corner(p[i],p[i+1],p[i+2]);
                }
            }
            return collapsedCorners==0 || collapsedCorners==15;
        } catch(IllegalAccessException ex) {throw new IllegalStateException(ex);}
    }

    static void emit(ArrayTileModel input, TileModelView output, FrameShape shape, boolean glowing) {
        try {
            float[] p=(float[])POSITION.get(input), uv=(float[])UV.get(input), ao=(float[])AO.get(input), c=(float[])COLOR.get(input);
            byte[] sun=(byte[])SUN.get(input), light=(byte[])LIGHT.get(input);
            int[] material=(int[])MATERIAL.get(input);
            int[] corners = {-1,-1,-1,-1};
            int collapsedMaterial = -1, collapsedFace = -1;
            int start = output.getStart();
            for (int face=0;face<input.size();face++) {
                boolean collapsed=true;
                for(int v=0;v<3;v++) {
                    int i=face*9+v*3;
                    collapsed &= shape.isCollapsedFace(p[i],p[i+1],p[i+2]);
                }
                if(collapsed) {
                    // Retriangulate only a single cube face. Layered overlays remain separate.
                    if(collapsedMaterial==-1) {collapsedMaterial=material[face];collapsedFace=face;}
                    if(material[face]==collapsedMaterial) {
                        for(int v=0;v<3;v++) {
                            int i=face*9+v*3;
                            corners[shape.corner(p[i],p[i+1],p[i+2])]=face*3+v;
                        }
                        continue;
                    }
                }
                triangle(output,shape,face,new int[]{face*3,face*3+1,face*3+2},p,uv,ao,c,sun,light,material,glowing);
            }
            if(collapsedFace>=0) {
                for(int corner:corners) if(corner<0) throw new IllegalArgumentException("Camo must have a full cube face");
                int[][] triangles=shape.split13 ? new int[][]{{0,1,3},{1,2,3}} : new int[][]{{0,1,2},{0,2,3}};
                for(int[] triangle:triangles) {
                    int[] vertices={corners[triangle[0]],corners[triangle[1]],corners[triangle[2]]};
                    triangle(output,shape,collapsedFace,vertices,p,uv,ao,c,sun,light,material,glowing);
                }
            }
            output.initialize(start);
        } catch (IllegalAccessException ex) { throw new IllegalStateException("Incompatible BlueMap triangle buffers",ex); }
    }

    private static void triangle(TileModelView output,FrameShape shape,int sourceFace,int[] vertices,
                                 float[] p,float[] uv,float[] ao,float[] c,byte[] sun,byte[] light,int[] material,boolean glowing) {
        float[][] xyz=new float[3][];
        for(int i=0;i<3;i++) {int v=vertices[i]*3;xyz[i]=shape.deform(p[v],p[v+1],p[v+2]);}
        float ax=xyz[1][0]-xyz[0][0],ay=xyz[1][1]-xyz[0][1],az=xyz[1][2]-xyz[0][2];
        float bx=xyz[2][0]-xyz[0][0],by=xyz[2][1]-xyz[0][1],bz=xyz[2][2]-xyz[0][2];
        float nx=ay*bz-az*by,ny=az*bx-ax*bz,nz=ax*by-ay*bx;
        if(nx*nx+ny*ny+nz*nz<1e-12f) return;
        int face=output.add(1);
        TileModel target=output.getTileModel();
        target.setPositions(face,xyz[0][0],xyz[0][1],xyz[0][2],xyz[1][0],xyz[1][1],xyz[1][2],xyz[2][0],xyz[2][1],xyz[2][2]);
        target.setUvs(face,uv[vertices[0]*2],uv[vertices[0]*2+1],uv[vertices[1]*2],uv[vertices[1]*2+1],uv[vertices[2]*2],uv[vertices[2]*2+1]);
        target.setAOs(face,ao[vertices[0]],ao[vertices[1]],ao[vertices[2]]);
        target.setColor(face,c[sourceFace*3],c[sourceFace*3+1],c[sourceFace*3+2]);
        target.setSunlight(face,glowing?15:sun[sourceFace]);
        target.setBlocklight(face,glowing?15:light[sourceFace]);
        target.setMaterialIndex(face,material[sourceFace]);
    }
}
