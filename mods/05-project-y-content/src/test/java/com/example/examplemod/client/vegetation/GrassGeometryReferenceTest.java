package com.example.examplemod.client.vegetation;

import java.util.ArrayList;
import java.util.List;

/** Compare optimized edges with the previous per-vertex math, including clipping and winding. */
final class GrassGeometryReferenceTest {
    static void run() {
        for (int sample = 0; sample < 500; sample++) for (int segments = 1; segments <= 3; segments++) {
            long seed = GrassGeometry.seed(sample - 250, 71, sample * 3);
            float height = GrassGeometry.height(seed, sample % 3);
            float min = sample % 2 == 0 ? -10 : .2F, max = sample % 3 == 0 ? .8F : 10;
            List<Integer> expected = new ArrayList<>(), actual = new ArrayList<>();
            reference(expected, seed, .3F, 0, .7F, height, segments, min, max);
            // Public bladeDetailed is the unclipped case; bladeClipped separately exercises clipping.
            List<Integer> complete = new ArrayList<>(), full = new ArrayList<>();
            reference(complete, seed, .3F, 0, .7F, height, segments, -Float.MAX_VALUE, Float.MAX_VALUE);
            GrassGeometry.bladeDetailed((x,y,z,t,h,nx,ny,nz,shade,dry,width,side) ->
                    capture(full,x,y,z,t,h,nx,ny,nz,shade,dry,width,side), seed,.3F,0,.7F,height,segments);
            if (!complete.equals(full)) throw new AssertionError("Grass geometry/winding changed");
            List<Integer> clipped = new ArrayList<>();
            GrassGeometry.bladeClipped((x,y,z,t,h,nx,ny,nz,shade,dry) ->
                    capture(clipped,x,y,z,t,h,nx,ny,nz,shade,dry), seed,.3F,0,.7F,height,segments,min,max);
            // Drop the width/side values, which the legacy Sink does not expose.
            for (int i = 0; i < expected.size(); i += 12) actual.addAll(expected.subList(i,i+10));
            if (!actual.equals(clipped)) throw new AssertionError("Clipped grass geometry changed");
        }
        System.out.println("Grass reference passed: 1500 exact original/optimized leaf and clipping comparisons.");
    }
    private static void reference(List<Integer> out, long seed, float x,float y,float z,float h,int segments,float min,float max) {
        float angle = GrassGeometry.random(seed,1)*(float)(Math.PI*2);
        float sx=(float)Math.cos(angle), sz=(float)Math.sin(angle);
        float bend=GrassGeometry.random(seed,2)*(float)(Math.PI*2);
        float lean=h*(.10F+GrassGeometry.random(seed,3)*.36F);
        float bx=(float)Math.cos(bend)*lean, bz=(float)Math.sin(bend)*lean;
        float width=.012F+GrassGeometry.random(seed,4)*.017F;
        float dry=GrassGeometry.random(seed,5)>.87F?.7F:GrassGeometry.random(seed,6)*.16F;
        for (int segment=0;segment<segments;segment++) {
            float t0=Math.max((float)segment/segments,(min-y)/h), t1=Math.min((float)(segment+1)/segments,(max-y)/h);
            if(t1<=t0) continue;
            point(out,x,y,z,h,width,bx,bz,sx,sz,t0,-1,dry); point(out,x,y,z,h,width,bx,bz,sx,sz,t0,1,dry);
            point(out,x,y,z,h,width,bx,bz,sx,sz,t1,1,dry); point(out,x,y,z,h,width,bx,bz,sx,sz,t1,-1,dry);
        }
    }
    private static void point(List<Integer> out,float x,float y,float z,float h,float width,float bx,float bz,float sx,float sz,float t,int side,float dry) {
        float half=width*(float)Math.pow(1-t,.7)*.5F;
        float ny=-(sz*bx-sx*bz)*2*t/h, inv=1/(float)Math.sqrt(1+ny*ny);
        capture(out,x+bx*t*t+sx*half*side,y+h*t,z+bz*t*t+sz*half*side,t,h,sz*inv,ny*inv,-sx*inv,.92F+t*.14F,dry,half,side);
    }
    private static void capture(List<Integer> out,float... values) { for(float f:values) out.add(Float.floatToRawIntBits(f)); }
}
