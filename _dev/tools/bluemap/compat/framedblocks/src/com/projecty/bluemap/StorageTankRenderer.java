package com.projecty.bluemap;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import de.bluecolored.bluemap.core.map.TextureGallery;
import de.bluecolored.bluemap.core.map.hires.RenderSettings;
import de.bluecolored.bluemap.core.map.hires.TileModel;
import de.bluecolored.bluemap.core.map.hires.TileModelView;
import de.bluecolored.bluemap.core.map.hires.block.BlockRenderer;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.ResourcePack;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.blockstate.Variant;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.texture.Texture;
import de.bluecolored.bluemap.core.util.Key;
import de.bluecolored.bluemap.core.util.math.Color;
import de.bluecolored.bluemap.core.world.LightData;
import de.bluecolored.bluemap.core.world.block.BlockNeighborhood;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;

/** Reads the exact authored mesh also used by Minecraft's block entity renderer. */
public final class StorageTankRenderer implements BlockRenderer {
    private static final Key TEXTURE=Key.parse("examplemod:block/agroprom_storage_tank");
    private static final List<float[][]> MESH=loadMesh();
    private final int material;
    public StorageTankRenderer(ResourcePack resources,TextureGallery textures,RenderSettings settings) {
        try(var stream=getClass().getResourceAsStream("/assets/examplemod/textures/block/agroprom_storage_tank.png")) {
            textures.put(TEXTURE,Texture.from(TEXTURE,ImageIO.read(stream)));
        } catch(Exception error) { throw new IllegalStateException("Missing authored tank texture",error); }
        material=textures.get(TEXTURE);
    }
    private static List<float[][]> loadMesh() {
        List<float[][]> faces=new ArrayList<>();
        try(var stream=StorageTankRenderer.class.getResourceAsStream("/projecty/agroprom_storage_tank.mesh.json");
            var reader=new InputStreamReader(stream,StandardCharsets.UTF_8)) {
            for(JsonElement element:JsonParser.parseReader(reader).getAsJsonObject().getAsJsonArray("faces")) {
                float[][] f=new float[4][8];
                for(int v=0;v<4;v++) for(int i=0;i<8;i++) f[v][i]=element.getAsJsonArray().get(v).getAsJsonArray().get(i).getAsFloat();
                faces.add(f);
            }
        } catch(Exception error) { throw new IllegalStateException("Missing authored tank mesh",error); }
        return List.copyOf(faces);
    }
    @Override public void render(BlockNeighborhood block,Variant variant,TileModelView output,Color color) {
        if(!(block.getBlockEntity() instanceof FramedBlocksAddon.TankEntity tank))
            throw new IllegalStateException("Authored tank anchor has no registered block entity");
        double angle=tank.turn*Math.PI/2,co=Math.cos(angle),si=Math.sin(angle);
        LightData light=block.getNeighborBlock(0,8,0).getLightData();
        int start=output.getStart();
        for(float[][] quad:MESH) for(int[] ids:new int[][]{{0,1,2},{0,2,3}}) {
            float[][] p=new float[3][3];
            for(int i=0;i<3;i++) {
                float[] v=quad[ids[i]];
                p[i]=new float[]{(float)(co*v[0]+si*v[2]),v[1],(float)(-si*v[0]+co*v[2])};
            }
            double ax=p[1][0]-p[0][0],ay=p[1][1]-p[0][1],az=p[1][2]-p[0][2];
            double bx=p[2][0]-p[0][0],by=p[2][1]-p[0][1],bz=p[2][2]-p[0][2];
            double nx=ay*bz-az*by,ny=az*bx-ax*bz,nz=ax*by-ay*bx;
            if(nx*nx+ny*ny+nz*nz<1e-12)continue;
            int face=output.add(1);TileModel target=output.getTileModel();
            target.setPositions(face,p[0][0],p[0][1],p[0][2],p[1][0],p[1][1],p[1][2],p[2][0],p[2][1],p[2][2]);
            target.setUvs(face,quad[ids[0]][3],quad[ids[0]][4],quad[ids[1]][3],quad[ids[1]][4],quad[ids[2]][3],quad[ids[2]][4]);
            target.setColor(face,1,1,1);target.setAOs(face,1,1,1);
            target.setSunlight(face,(byte)light.getSkyLight());target.setBlocklight(face,(byte)light.getBlockLight());
            target.setMaterialIndex(face,material);
        }
        output.initialize(start);
    }
}
