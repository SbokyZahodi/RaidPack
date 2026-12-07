package com.example.examplemod.content.structures;

import java.util.ArrayList;
import java.util.List;

/** Metre dimensions shared with the authored mesh export. Collision is a
 * conservative 1/16 m strip approximation; the visible shell is a 96-sided mesh. */
public final class StorageTankGeometry {
    public static final double RADIUS = 6.8;
    public static final double BODY_HEIGHT = 6.75;
    public static final double ROOF_RISE = .5;
    public static final int WIDTH = 14;
    public static final int LAYERS = 8;
    private StorageTankGeometry() {}

    public static double roofHeight(double x, double z) {
        return BODY_HEIGHT + ROOF_RISE * (1 - Math.min(1, Math.hypot(x,z) / RADIUS));
    }

    public static List<double[]> boxes(int x, int y, int z) {
        if (x<0 || x>=WIDTH || y<0 || y>=LAYERS || z<0 || z>=WIDTH)
            throw new IllegalArgumentException("Tank part outside authored bounds");
        List<double[]> result = new ArrayList<>();
        for (int strip=0; strip<16; strip++) {
            double z0=strip/16.0, z1=(strip+1)/16.0;
            double dz=z+((z0+z1)/2)-7;
            addStrip(result,x,y,z,z0,z1,dz,RADIUS,0,8);
            if (y==0) addStrip(result,x,y,z,z0,z1,dz,6.9,0,.18);
        }
        return result;
    }

    private static void addStrip(List<double[]> out,int x,int y,int z,double z0,double z1,
                                 double dz,double radius,double bottom,double top) {
        if (Math.abs(dz)>=radius) return;
        double reach=Math.sqrt(radius*radius-dz*dz);
        double xa=Math.max(0,7-x-reach), xb=Math.min(1,7-x+reach);
        if (xb-xa<1e-7) return;
        double dx=x+(xa+xb)/2-7;
        double surface=radius>RADIUS ? .18 : roofHeight(dx,dz);
        double ya=Math.max(0,bottom-y), yb=Math.min(1,Math.min(top,surface)-y);
        if (yb>ya+1e-7) out.add(new double[]{xa,ya,z0,xb,yb,z1});
    }
}
