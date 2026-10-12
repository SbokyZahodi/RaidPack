package com.example.examplemod.client.vegetation;

import java.util.ArrayList;
import java.util.List;

/** Geometric safety/face winding checks without a client or graphics context. */
public final class FoliageGeometryTest {
    private record Point(float x, float y, float z, float u, float v, float nx, float ny, float nz) { }
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
    private static List<Point> face(int side, int variant, boolean conifer) {
        List<Point> points = new ArrayList<>();
        FoliageGeometry.face((x,y,z,u,v,nx,ny,nz,shade) -> points.add(new Point(x,y,z,u,v,nx,ny,nz)), side, variant, conifer);
        return points;
    }

    public static void main(String[] args) {
        for (boolean conifer : new boolean[]{false, true}) for (int variant = 0; variant < FoliageGeometry.VARIANTS; variant++) {
            for (int side = 0; side < 6; side++) {
                List<Point> points = face(side, variant, conifer);
                require(points.equals(face(side, variant, conifer)), "Non-deterministic canopy geometry");
                require(points.size() == FoliageGeometry.QUADS_PER_FACE * 4, "Canopy exceeded geometry budget");
                for (Point p : points) {
                    require(Float.isFinite(p.x+p.y+p.z+p.nx+p.ny+p.nz), "Non-finite canopy vertex");
                    require(p.x >= -0.4 && p.x <= 1.4 && p.y >= -0.4 && p.y <= 1.4 && p.z >= -0.4 && p.z <= 1.4,
                            "Spray escaped block shell bounds");
                    require(p.u >= 0 && p.u <= 1 && p.v >= 0 && p.v <= 1, "UV escaped atlas sprite");
                    require(Math.abs(p.nx*p.nx+p.ny*p.ny+p.nz*p.nz-1) < 0.00001, "Invalid leaf normal");
                }
                for (int quad = 0; quad < points.size(); quad += 4) {
                    Point a = points.get(quad), b = points.get(quad+1), c = points.get(quad+2);
                    float ux=b.x-a.x, uy=b.y-a.y, uz=b.z-a.z, vx=c.x-a.x, vy=c.y-a.y, vz=c.z-a.z;
                    float facing=(uy*vz-uz*vy)*a.nx+(uz*vx-ux*vz)*a.ny+(ux*vy-uy*vx)*a.nz;
                    require(facing > 0.01, "Leaf winding disagrees with normal or quad collapsed");
                }
                // Opposite faces of a card must occupy identical space with reversed normals.
                for (int pair = 0; pair < points.size(); pair += 8) for (int vertex=0; vertex<4; vertex++) {
                    Point a=points.get(pair+vertex), b=points.get(pair+7-vertex);
                    require(a.x==b.x && a.y==b.y && a.z==b.z && a.nx==-b.nx && a.ny==-b.ny && a.nz==-b.nz,
                            "Back faces drift or keep front normals");
                }
            }
        }
        require(!face(3,0,true).equals(face(3,1,true)), "Canopies all share a single arrangement");
        System.out.println("Foliage geometry passed: bounded shells, 36 quads/block budget, finite unit normals, atlas UVs, winding, double-sided cards and deterministic variants (no game started).");
    }
}
