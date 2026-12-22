package com.raidpack.ai.client;

import com.raidpack.ExampleMod;
import com.raidpack.ai.LootBackpackEntity;
import com.raidpack.ai.events.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Source-attached mono loops. Stops on removal, raid cleanup, world changes and logout. */
@Mod.EventBusSubscriber(modid=ExampleMod.MODID,value=Dist.CLIENT)
public final class EventSceneAudio {
    private record Key(UUID entity,int channel) { }
    private static final Map<Key,Bed> BEDS=new HashMap<>();
    private static final Map<UUID,EventFlyoverPacket> FLIGHTS=new HashMap<>();
    private static ClientLevel world;
    private EventSceneAudio() { }
    public static void flyover(EventFlyoverPacket packet) {
        Minecraft mc=Minecraft.getInstance(); syncWorld(mc);
        if(world==null || !world.dimension().location().toString().equals(packet.dimension())) return;
        if(packet.stop()) {
            FLIGHTS.remove(packet.id());
            Bed bed=BEDS.remove(new Key(packet.id(),3));
            if(bed!=null) mc.getSoundManager().stop(bed);
        } else if(Double.isFinite(packet.x()) && Double.isFinite(packet.y()) && Double.isFinite(packet.z())) {
            FLIGHTS.put(packet.id(),packet);
        }
    }
    private static void syncWorld(Minecraft mc) {
        if(mc.level==world) return;
        reset(mc); world=mc.level;
    }
    private static void reset(Minecraft mc) {
        BEDS.values().forEach(mc.getSoundManager()::stop); BEDS.clear(); FLIGHTS.clear();
    }
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        reset(Minecraft.getInstance()); world=null;
    }
    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event) {
        if(event.phase!=TickEvent.Phase.END) return;
        Minecraft mc=Minecraft.getInstance(); syncWorld(mc);
        if(world==null || mc.player==null || mc.isPaused()) return;
        BEDS.entrySet().removeIf(entry -> {
            Bed b=entry.getValue();
            if(b.done || world.getGameTime()-b.created>20 && !mc.getSoundManager().isActive(b)) {
                mc.getSoundManager().stop(b); return true;
            }
            return false;
        });
        FLIGHTS.values().removeIf(p -> world.getGameTime()-p.releasedAt()>=280);
        for(var flight:FLIGHTS.values()) ensure(mc,new Key(flight.id(),3),null,flight);
        for(Entity entity:world.entitiesForRendering()) {
            if(entity instanceof LootBackpackEntity crate && crate.isAirdrop() && crate.airdropLandedAge(0)<0
                    && mc.player.distanceToSqr(crate)<48*48) ensure(mc,new Key(crate.getUUID(),0),crate,null);
            if(entity instanceof AnomalousDeviceEntity device && device.mode()==AnomalousDeviceEntity.INSTALLATION
                    && !device.destroyed() && device.progress()<100 && mc.player.distanceToSqr(device)<80*80) {
                ensure(mc,new Key(device.getUUID(),device.running()?2:1),device,null);
            }
        }
    }
    private static void ensure(Minecraft mc,Key key,Entity entity,EventFlyoverPacket flight) {
        if(BEDS.containsKey(key)) return;
        Bed bed=new Bed(key.channel(),entity,flight); BEDS.put(key,bed); mc.getSoundManager().play(bed);
    }
    private static final class Bed extends AbstractTickableSoundInstance {
        private final Entity entity;
        private final EventFlyoverPacket flight;
        private final ClientLevel level=world;
        private final int channel;
        private final long created=world.getGameTime();
        private boolean done;
        private static SoundEvent sound(int channel) {
            return switch(channel) {
                case 0 -> RaidEventSounds.AIRDROP_CANOPY.get();
                case 1 -> RaidEventSounds.RIFT_IDLE.get();
                case 2 -> RaidEventSounds.RIFT_RUNNING.get();
                default -> RaidEventSounds.AIRDROP_ROTOR.get();
            };
        }
        Bed(int channel,Entity entity,EventFlyoverPacket flight) {
            super(sound(channel),SoundSource.AMBIENT,SoundInstance.createUnseededRandom());
            this.channel=channel; this.entity=entity; this.flight=flight;
            looping=true; delay=0; relative=false; attenuation=Attenuation.LINEAR; volume=0;
            positionSource();
        }
        private void positionSource() {
            if(flight!=null) {
                float age=level.getGameTime()-flight.releasedAt();
                x=flight.x()+EventPresentation.rotorOffset(age); y=flight.y()+14; z=flight.z()+22;
            } else { x=entity.getX(); y=entity.getY()+(channel==0?3.4:1); z=entity.getZ(); }
        }
        @Override public void tick() {
            Minecraft mc=Minecraft.getInstance();
            if(mc.level!=level || mc.player==null || entity!=null && entity.isRemoved()) { done=true; stop(); return; }
            if(mc.isPaused()) return;
            positionSource();
            float target=0;
            if(flight!=null) {
                float age=level.getGameTime()-flight.releasedAt();
                if(age>=280 || !FLIGHTS.containsKey(flight.id())) { done=true; stop(); return; }
                target=2.1F*EventPresentation.rotorEnvelope(age);
                pitch=1.04F-.10F*EventPresentation.smooth((age-55)/85);
            } else if(entity instanceof LootBackpackEntity crate) {
                target=crate.airdropLandedAge(0)<0?.18F:0;
            } else if(entity instanceof AnomalousDeviceEntity device && !device.destroyed() && device.progress()<100) {
                if(channel==1 && !device.running()) target=.18F;
                if(channel==2 && device.running()) {
                    target=.20F+.04F*device.progress()/100;
                    pitch=1;
                }
            }
            volume += (target-volume)*.12F;
            if(target==0 && volume<.002F && level.getGameTime()-created>10) { done=true; stop(); }
        }
        @Override public boolean canStartSilent() { return true; }
    }
}
