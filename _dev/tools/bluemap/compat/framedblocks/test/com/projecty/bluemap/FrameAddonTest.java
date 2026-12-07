package com.projecty.bluemap;

import de.bluecolored.bluemap.core.map.hires.ArrayTileModel;
import de.bluecolored.bluemap.core.map.hires.TileModelView;
import de.bluecolored.bluemap.core.world.BlockEntity;
import de.bluecolored.bluemap.core.world.BlockState;
import de.bluecolored.bluemap.core.world.mca.MCAUtil;
import de.bluecolored.bluenbt.BlueNBT;
import de.bluecolored.bluenbt.NBTWriter;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import de.bluecolored.bluemap.core.resources.BlockPropertiesConfig;

public final class FrameAddonTest {
    private static void close(float actual,float expected) {
        if(Math.abs(actual-expected)>1e-5) throw new AssertionError(actual+" != "+expected);
    }
    public static void main(String[] args) throws Exception {
        new FramedBlocksAddon().run();
        // Thin vertical panels must not hide the entire grass face beneath
        // their otherwise empty cell. Exercise the actual packaged mapping.
        assert args.length == 1 : "Pass the packaged blockProperties.json path";
        BlockPropertiesConfig baseline = new BlockPropertiesConfig();
        BlockPropertiesConfig configured = new BlockPropertiesConfig();
        configured.load(Path.of(args[0]));
        for (String direction : new String[]{"south", "east", "up"}) {
            var properties = configured.getBlockProperties(BlockState.fromString(
                    "framedblocks:framed_collapsible_block[face=" + direction + ",solid=true,waterlogged=false]"));
            assert !properties.isCulling() : "Thin fence must retain adjacent ground faces";
            assert !properties.isOccluding() : "Thin fence must not shade as a full cube";
        }
        for (String axis : new String[]{"x", "y", "z"}) {
            var properties = configured.getBlockProperties(BlockState.fromString(
                    "framedblocks:framed_post[axis=" + axis + ",solid=true,waterlogged=false]"));
            assert !properties.isCulling() : "Quarter-width post must retain the adjacent wall face";
            assert !properties.isOccluding() : "Quarter-width post must not shade the entire neighboring cell";
        }
        for (String unaffected : new String[]{"framedblocks:framed_collapsible_block[face=down]", "minecraft:grass_block"}) {
            BlockState block = BlockState.fromString(unaffected);
            assert configured.getBlockProperties(block).toString().equals(baseline.getBlockProperties(block).toString())
                    : "Unrelated block culling changed";
        }
        // Authored storage tank: new blocks use `raidpack`, chunks written before the
        // rename still carry `examplemod` and BlueMap reads those regions directly.
        for (String namespace : new String[]{"raidpack", "examplemod"}) {
            String resource = "/assets/" + namespace + "/blockProperties.json";
            try (var in = FrameAddonTest.class.getResourceAsStream(resource)) {
                assert in != null : "Missing tank block properties: " + resource;
                Path temp = Files.createTempFile("tank-" + namespace, ".json");
                Files.copy(in, temp, StandardCopyOption.REPLACE_EXISTING);
                BlockPropertiesConfig tank = new BlockPropertiesConfig();
                tank.load(temp);
                Files.deleteIfExists(temp);
                for (String id : new String[]{namespace + ":agroprom_storage_tank", namespace + ":agroprom_storage_tank_part"}) {
                    var properties = tank.getBlockProperties(BlockState.fromString(id));
                    assert !properties.isCulling() && !properties.isOccluding() : id + " must keep adjacent faces";
                }
            }
        }
        // Payload taken from smooth near the user's screenshot; decode through BlueMap's resolver.
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        try(NBTWriter writer=new NBTWriter(bytes)) {
            writer.beginCompound();
            writer.name("id").value("framedblocks:framed_collapsible_block");
            writer.name("x").value(-5190);writer.name("y").value(69);writer.name("z").value(2251);
            writer.name("face").value(1);writer.name("offsets").value(33826);
            writer.name("camo").beginCompound();writer.name("type").value("framedblocks:block");
            writer.name("state").beginCompound();writer.name("Name").value("minecraft:grass_block");
            writer.name("Properties").beginCompound();writer.name("snowy").value("false");
            writer.endCompound();writer.endCompound();writer.endCompound();writer.endCompound();
        }
        BlueNBT nbt=MCAUtil.addCommonNbtSettings(new BlueNBT());
        BlockEntity decoded=nbt.read(new ByteArrayInputStream(bytes.toByteArray()),BlockEntity.class);
        if(!(decoded instanceof FramedBlocksAddon.FrameEntity entity)) throw new AssertionError("Entity type not retained");
        assert entity.getX()==-5190 && entity.getY()==69 && entity.getZ()==2251;
        assert entity.camo.state.toString().equals("minecraft:grass_block[snowy=false]");
        FrameShape shape=FrameShape.from(BlockState.fromString("framedblocks:framed_collapsible_block[face=up,rot_split_line=false]"),entity);
        // 33826 packs offsets [2,1,1,1], not four 4-bit values.
        close(shape.deform(0,1,0)[1],14/16f);
        close(shape.deform(0,1,1)[1],15/16f);
        close(shape.deform(1,1,1)[1],15/16f);
        close(shape.deform(1,1,0)[1],15/16f);
        close(shape.deform(0,0,0)[1],0);
        for(int face=0;face<6;face++) {
            FrameShape flat=new FrameShape(face,new float[]{.5f,.5f,.5f,.5f},false);
            for(int x=0;x<=1;x++)for(int y=0;y<=1;y++)for(int z=0;z<=1;z++) {
                float[] pos=flat.deform(x,y,z);
                if(flat.isCollapsedFace(x,y,z)) close(pos[face<2?1:face<4?2:0],.5f);
            }
        }
        for(String facing:new String[]{"north","east","south","west"}) {
            FrameShape ramp=FrameShape.from(BlockState.fromString("framedblocks:framed_slope[facing="+facing+",type=bottom,yslope=true]"),entity);
            assert ramp!=null;
            close(ramp.depth[0]+ramp.depth[1]+ramp.depth[2]+ramp.depth[3],2);
        }
        // Regression: preserve source texture UVs and pick the non-planar surface diagonal.
        ArrayTileModel input=new ArrayTileModel(2);input.add(2);
        input.setPositions(0,0,1,1,1,1,1,1,1,0);input.setPositions(1,0,1,1,1,1,0,0,1,0);
        input.setUvs(0,0,1,1,1,1,0);input.setUvs(1,0,1,1,0,0,0);
        for(int i=0;i<2;i++){input.setColor(i,.2f,.7f,.3f);input.setAOs(i,1,1,1);input.setSunlight(i,15);input.setMaterialIndex(i,42);}
        ArrayTileModel output=new ArrayTileModel(2);
        assert FrameMesh.canDeform(input,shape);
        FrameMesh.emit(input,new TileModelView(output),shape,false);
        assert output.size()==2;
        Field positions=ArrayTileModel.class.getDeclaredField("position");positions.setAccessible(true);
        float[] p=(float[])positions.get(output);
        for(int i=1;i<18;i+=3) assert p[i]>=14/16f && p[i]<=15/16f;
        Field materials=ArrayTileModel.class.getDeclaredField("materialIndex");materials.setAccessible(true);
        assert ((int[])materials.get(output))[0]==42;
        input.setPositions(0,0,1,.5f,1,1,1,1,1,0);
        assert !FrameMesh.canDeform(input,shape) : "Non-cube camo must fall back without breaking a tile";
        entity.offsets=31;
        assert FrameShape.from(BlockState.fromString("framedblocks:framed_collapsible_block"),entity)==null;
        for (int axis=0;axis<3;axis++) {
            FrameShape post=FrameShape.from(BlockState.fromString("framedblocks:framed_post[axis="+"xyz".charAt(axis)+"]"),entity);
            assert post!=null;
            float[] low=post.deform(0,0,0),high=post.deform(1,1,1);
            for(int i=0;i<3;i++) {
                close(low[i],i==axis?0:.375f);
                close(high[i],i==axis?1:.625f);
            }
        }
        assert FrameShape.from(BlockState.fromString("framedblocks:framed_post[axis=invalid]"),entity)==null;
        System.out.println("FramedBlocks tests passed: real NBT, 5-bit offsets, six faces, ramp facings, mesh and materials.");
    }
}
