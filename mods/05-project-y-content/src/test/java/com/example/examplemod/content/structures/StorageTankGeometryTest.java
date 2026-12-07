package com.example.examplemod.content.structures;

import java.util.List;
import java.util.Random;

/** Invariants for collision coverage, bounds and its tolerance to the visible cylinder. */
public final class StorageTankGeometryTest {
    public static void main(String[] args) {
        @SuppressWarnings("unchecked") List<double[]>[] cache=new List[14*14*8];
        int nonempty=0;
        for(int x=0;x<14;x++) for(int y=0;y<8;y++) for(int z=0;z<14;z++) {
            List<double[]> boxes=StorageTankGeometry.boxes(x,y,z);
            cache[(y*14+z)*14+x]=boxes;
            if(!boxes.isEmpty())nonempty++;
            for(double[] b:boxes) for(int i=0;i<3;i++)
                require(b[i]>=0 && b[i+3]<=1 && b[i]<b[i+3],"Collision outside its part cell");
        }
        require(nonempty>1000 && nonempty<1300,"Unexpected collision footprint");
        Random random=new Random(812011);
        int interior=0,exterior=0;
        for(int i=0;i<40000;i++) {
            double x=random.nextDouble()*14-7,z=random.nextDouble()*14-7,y=random.nextDouble()*8;
            double radius=y<.18?6.9:StorageTankGeometry.RADIUS;
            double distance=Math.hypot(x,z),height=StorageTankGeometry.roofHeight(x,z);
            boolean hit=contains(cache,x,y,z);
            if(distance<radius-.07 && y<height-.07) { require(hit,"Hole inside the tank collision");interior++; }
            if(distance>radius+.07 || y>height+.07) { require(!hit,"Collision extends beyond the tank");exterior++; }
        }
        require(interior>20000 && exterior>6000,"Collision sample failed to cover both sides");
        System.out.println("STORAGE_TANK_GEOMETRY_OK parts="+nonempty+" interior="+interior+" exterior="+exterior);
    }
    private static boolean contains(List<double[]>[] cache,double x,double y,double z) {
        int a=(int)Math.floor(x+7),b=(int)Math.floor(y),c=(int)Math.floor(z+7);
        if(a<0||a>=14||b<0||b>=8||c<0||c>=14)return false;
        double px=x+7-a,py=y-b,pz=z+7-c;
        for(double[] box:cache[(b*14+c)*14+a])
            if(px>=box[0]&&px<=box[3]&&py>=box[1]&&py<=box[4]&&pz>=box[2]&&pz<=box[5])return true;
        return false;
    }
    private static void require(boolean ok,String message) { if(!ok)throw new AssertionError(message); }
}
