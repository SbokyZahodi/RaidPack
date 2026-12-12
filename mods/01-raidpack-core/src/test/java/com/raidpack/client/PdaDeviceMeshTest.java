package com.raidpack.client;

import org.joml.Vector3f;
import org.joml.Vector4f;

import javax.imageio.ImageIO;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Real exported mesh: resource paths, open glass, normals and held-camera framing. */
public final class PdaDeviceMeshTest {
    public static void main(String[] args) throws Exception {
        PdaDeviceMesh mesh = PdaDeviceMesh.bundled();
        require(Math.abs(mesh.glassHalfWidth-PdaDeviceProjection.HALF_WIDTH) < .0001F, "Glass width disagrees with projection");
        require(Math.abs(mesh.glassHalfHeight-PdaDeviceProjection.HALF_HEIGHT) < .0001F, "Glass height disagrees with projection");
        require(Math.abs(mesh.glassZ-PdaDeviceProjection.GLASS_Z) < .0001F, "Glass depth disagrees with projection");
        require(mesh.faces.size() < 1500, "The case must stay within its first-person mesh budget");
        require(mesh.materials.stream().map(PdaDeviceMesh.Material::texture).distinct().count() == 3,
                "Paint, rubber and metal need separate material textures");
        for (var material : mesh.materials) {
            String[] path = material.texture().split(":",2);
            try (var stream = PdaDeviceMeshTest.class.getResourceAsStream("/assets/"+path[0]+"/"+path[1])) {
                require(stream != null, "Missing material: "+material.texture());
                var image = ImageIO.read(stream);
                require(image != null, "Invalid texture: "+material.texture());
                require(image.getWidth() >= 1024 && image.getHeight() >= 512,
                        "The refined case must not fall back to the coarse legacy atlas: "+material.texture());
            }
        }
        for (var face : mesh.faces) {
            require(Math.abs(face.nx()*face.nx()+face.ny()*face.ny()+face.nz()*face.nz()-1) < .001F, "Invalid normal");
            if (face.part().equals("front_bezel")) require(face.nz() > .99F, "Front paint faces point inward");
            if (face.part().equals("case_back")) require(face.nz() < -.99F, "Backplate faces point inward");
            List<Vector3f> clipped = face.vertices().stream().map(v -> new Vector3f(v.x(),v.y(),v.z())).toList();
            clipped = clip(clipped,2,mesh.glassZ+.001F,true);
            // The narrow gasket may cover the rounded six-design-pixel rim,
            // but all meaningful live display area must remain an open hole.
            clipped = clip(clipped,0,-mesh.glassHalfWidth+.12F,true);
            clipped = clip(clipped,0,mesh.glassHalfWidth-.12F,false);
            clipped = clip(clipped,1,-mesh.glassHalfHeight+.12F,true);
            clipped = clip(clipped,1,mesh.glassHalfHeight-.12F,false);
            require(area(clipped) < .00001F, "Case covers live display: "+face.part());
        }
        int frames = 0;
        for (float[] size : new float[][]{{1920,1080},{960,540},{5120,1440},{1024,768},{800,1200}}) {
            for (boolean right : new boolean[]{false,true}) {
                PdaDeviceMotion motion = new PdaDeviceMotion();
                motion.show();
                for (int tick=0;tick<40;tick++) motion.tick();
                for (int step=0;step<30;step++) {
                    var frame = new PdaDeviceProjection(size[0],size[1],motion.sample(.35F),right);
                    for (var face : mesh.faces) for (var v : face.vertices()) {
                        var p = new Vector4f(v.x(),v.y(),v.z(),1).mul(frame.model).mul(frame.projection);
                        require(p.w > 0, "Case crosses the camera");
                        p.div(p.w);
                        float x=(p.x+1)*size[0]/2, y=(1-p.y)*size[1]/2;
                        require(x>=4 && x<=size[0]-4 && y>=4 && y<=size[1]-4,
                                "Held case/cap clipped at "+size[0]+"x"+size[1]+" part="+face.part()+" pixel="+x+","+y);
                    }
                    motion.tick(step>15?.20F:0,true,false);
                    frames++;
                }
            }
        }
        require(mesh.faces.stream().anyMatch(f -> f.part().startsWith("corner_") && f.part().endsWith("_bevel")),
                "Corner protection needs actual bevel faces");
        require(mesh.faces.stream().anyMatch(f -> f.part().equals("screw_slot_wall")),
                "Screw slots must be recessed geometry");
        verifyWatertightHousing(mesh);
        System.out.println("PDA mesh: "+mesh.faces.size()+" authored faces, three detailed textures, bevels/recessed slots, normals/UV, watertight display recess, open live display and "+frames+" held framings passed; no game/GL started.");
    }

    private static void verifyWatertightHousing(PdaDeviceMesh mesh) {
        Set<String> shellParts = Set.of("case_back_bevel", "case_shoulder", "front_bezel",
                "display_gasket", "display_gasket_well", "display_backplate", "case_back");
        Map<String, Integer> edgeCounts = new HashMap<>();
        int shellFaces = 0;
        for (var face : mesh.faces) {
            if (!shellParts.contains(face.part())) continue;
            shellFaces++;
            var verts = face.vertices();
            for (int i = 0; i < verts.size(); i++) {
                var a = verts.get(i);
                var b = verts.get((i + 1) % verts.size());
                String ka = quantize(a), kb = quantize(b);
                String edge = ka.compareTo(kb) < 0 ? ka + "|" + kb : kb + "|" + ka;
                edgeCounts.merge(edge, 1, Integer::sum);
            }
            if (face.part().equals("display_gasket_well")) {
                for (var v : verts) {
                    require(Math.abs(v.x()) < mesh.glassHalfWidth && Math.abs(v.y()) < mesh.glassHalfHeight,
                            "Gasket well must tuck inside live glass bounds so perspective rays cannot slip past glass");
                }
            }
        }
        require(shellFaces > 0, "Missing main PDA housing faces");
        long openEdges = edgeCounts.values().stream().filter(count -> count < 2).count();
        require(openEdges == 0, "Main PDA housing has " + openEdges + " open boundary edges around the display or case");
    }

    private static String quantize(PdaDeviceMesh.Vertex v) {
        return Math.round(v.x() * 10000) + "," + Math.round(v.y() * 10000) + "," + Math.round(v.z() * 10000);
    }

    private static List<Vector3f> clip(List<Vector3f> polygon, int axis, float value, boolean above) {
        List<Vector3f> out = new ArrayList<>();
        for (int i=0;i<polygon.size();i++) {
            Vector3f a=polygon.get(i), b=polygon.get((i+1)%polygon.size());
            float da=a.get(axis)-value, db=b.get(axis)-value;
            boolean ai=above?da>=0:da<=0, bi=above?db>=0:db<=0;
            if(ai) out.add(new Vector3f(a));
            if(ai!=bi) out.add(new Vector3f(a).lerp(b,da/(da-db)));
        }
        return out;
    }

    private static float area(List<Vector3f> points) {
        float area=0;
        for(int i=0;i<points.size();i++) {
            Vector3f a=points.get(i), b=points.get((i+1)%points.size());
            area+=a.x*b.y-b.x*a.y;
        }
        return Math.abs(area)*.5F;
    }

    private static void require(boolean condition,String message) {
        if(!condition) throw new AssertionError(message);
    }
}
