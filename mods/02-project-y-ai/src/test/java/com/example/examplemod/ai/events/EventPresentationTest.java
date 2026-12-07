package com.example.examplemod.ai.events;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import java.util.UUID;

/** Timing boundaries and the actual distant-source wire contract; no client or game is started. */
public final class EventPresentationTest {
    private static void check(boolean result,String message) { if(!result) throw new AssertionError(message); }
    public static void main(String[] args) {
        check(EventPresentation.canopy(-100)==1,"canopy is taut before ground contact");
        check(EventPresentation.canopy(0)==1,"contact cannot teleport the canopy");
        check(EventPresentation.canopy(EventPresentation.CANOPY_COLLAPSE_TICKS)==0,"fabric fully depressurizes");
        float previous=1;
        for(int i=0;i<2000;i++) {
            float age=i*.1F, value=EventPresentation.canopy(age);
            check(value>=0 && value<=previous,"canopy loses pressure monotonically without undershoot"); previous=value;
            check(Math.abs(EventPresentation.settle(age))<=.045F,"cargo impact cannot sink the model into terrain");
        }
        check(Math.abs(EventPresentation.canopy(.001F)-1)<.000001F,"no initial velocity discontinuity at contact");
        check(EventPresentation.rotorEnvelope(0)==0 && EventPresentation.rotorEnvelope(280)==0,
                "moving source fades in and expires, including late tracking");
        check(EventPresentation.rotorOffset(65)==0 && EventPresentation.rotorOffset(66)>0,
                "the source crosses the release point and continues beyond it");
        UUID id=UUID.randomUUID();
        for(boolean stop:new boolean[]{false,true}) {
            var sent=new EventFlyoverPacket(id,"examplemod:raid_agroprom",-164.25,102.5,231.75,456789,stop);
            FriendlyByteBuf buffer=new FriendlyByteBuf(Unpooled.buffer());
            try {
                EventFlyoverPacket.encode(sent,buffer);
                check(EventFlyoverPacket.decode(buffer).equals(sent),"flight identity, world clock, position and cancellation survive transport");
                check(buffer.readableBytes()==0,"packet leaves no trailing data");
            } finally { buffer.release(); }
        }
        System.out.println("Event presentation: continuous phases, finite shutdown, impact bounds and flyover/cancel packet round-trip passed.");
    }
}
