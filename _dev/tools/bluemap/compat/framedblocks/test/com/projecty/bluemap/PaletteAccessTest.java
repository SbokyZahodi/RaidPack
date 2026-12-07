package com.projecty.bluemap;

import com.google.gson.JsonParser;
import de.bluecolored.bluemap.core.world.mca.PackedIntArrayAccess;
import java.nio.file.Files;
import java.nio.file.Path;

/** Decode actual serialized map sections with the pinned external renderer. */
public final class PaletteAccessTest {
    public static void main(String[] args)throws Exception {
        if(args.length!=1)throw new IllegalArgumentException("Pass a section fixture JSON");
        int checked=0;
        var fixtures=JsonParser.parseString(Files.readString(Path.of(args[0]))).getAsJsonArray();
        for(var fixture:fixtures) {
            var json=fixture.getAsJsonObject();var data=json.getAsJsonArray("data");
            long[] words=new long[data.size()];for(int i=0;i<words.length;i++)words[i]=data.get(i).getAsLong();
            var actual=new PackedIntArrayAccess(words,4096);var expected=json.getAsJsonArray("indices");
            if(expected.size()!=4096)throw new AssertionError("Incomplete section fixture");
            for(int i=0;i<4096;i++) {
                if(actual.get(i)!=expected.get(i).getAsInt())throw new AssertionError("BlueMap differs at "+json.get("chunk")+" index="+i);
                checked++;
            }
        }
        System.out.println("BLUEMAP_PALETTE_OK actual reader matched "+checked+" block indices across "+fixtures.size()+" sections; no game started");
    }
}
