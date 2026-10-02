package com.example.examplemod.network;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.extraction.RaidFadeCompletePacket;
import com.example.examplemod.extraction.StartRaidPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

/** Network contract between the zone editor screen and the authoritative server. */
public final class ModNetworking {
    private static final String PROTOCOL_VERSION = "19";
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(ExampleMod.MODID, "main"),
            () -> PROTOCOL_VERSION,
            PROTOCOL_VERSION::equals,
            PROTOCOL_VERSION::equals);

    private static int nextPacketId;

    private ModNetworking() {
    }

    public static void register() {
        CHANNEL.registerMessage(nextPacketId++, OpenZoneEditorPacket.class,
                OpenZoneEditorPacket::encode, OpenZoneEditorPacket::decode, OpenZoneEditorPacket::handle);
        CHANNEL.registerMessage(nextPacketId++, OpenInventoryPacket.class,
                OpenInventoryPacket::encode, OpenInventoryPacket::decode, OpenInventoryPacket::handle);
        CHANNEL.registerMessage(nextPacketId++, DrawWeaponPacket.class,
                DrawWeaponPacket::encode, DrawWeaponPacket::decode, DrawWeaponPacket::handle);
        CHANNEL.registerMessage(nextPacketId++, SyncWeaponLoadoutPacket.class,
                SyncWeaponLoadoutPacket::encode, SyncWeaponLoadoutPacket::decode,
                SyncWeaponLoadoutPacket::handle);
        CHANNEL.registerMessage(nextPacketId++, SyncArmorPacket.class,
                SyncArmorPacket::encode, SyncArmorPacket::decode,
                SyncArmorPacket::handle);
        CHANNEL.registerMessage(nextPacketId++, SyncRemoteArmorPacket.class,
                SyncRemoteArmorPacket::encode, SyncRemoteArmorPacket::decode,
                SyncRemoteArmorPacket::handle);
        CHANNEL.registerMessage(nextPacketId++, SetInventoryGridPositionPacket.class,
                SetInventoryGridPositionPacket::encode, SetInventoryGridPositionPacket::decode,
                SetInventoryGridPositionPacket::handle);
        CHANNEL.registerMessage(nextPacketId++, SyncInventoryGridLayoutPacket.class,
                SyncInventoryGridLayoutPacket::encode, SyncInventoryGridLayoutPacket::decode,
                SyncInventoryGridLayoutPacket::handle);
        CHANNEL.registerMessage(nextPacketId++, EquipInventoryItemPacket.class,
                EquipInventoryItemPacket::encode, EquipInventoryItemPacket::decode,
                EquipInventoryItemPacket::handle);
        CHANNEL.registerMessage(nextPacketId++, RequestZoneEditorDataPacket.class,
                RequestZoneEditorDataPacket::encode, RequestZoneEditorDataPacket::decode, RequestZoneEditorDataPacket::handle);
        CHANNEL.registerMessage(nextPacketId++, ZoneEditorDataPacket.class,
                ZoneEditorDataPacket::encode, ZoneEditorDataPacket::decode, ZoneEditorDataPacket::handle);
        CHANNEL.registerMessage(nextPacketId++, SaveZonePacket.class,
                SaveZonePacket::encode, SaveZonePacket::decode, SaveZonePacket::handle);
        CHANNEL.registerMessage(nextPacketId++, SaveZoneObjectPacket.class,
                SaveZoneObjectPacket::encode, SaveZoneObjectPacket::decode, SaveZoneObjectPacket::handle);
        CHANNEL.registerMessage(nextPacketId++, DeleteZoneObjectPacket.class,
                DeleteZoneObjectPacket::encode, DeleteZoneObjectPacket::decode, DeleteZoneObjectPacket::handle);
        CHANNEL.registerMessage(nextPacketId++, SyncRaidHudPacket.class,
                SyncRaidHudPacket::encode, SyncRaidHudPacket::decode, SyncRaidHudPacket::handle);
        CHANNEL.registerMessage(nextPacketId++, SyncInfectionPacket.class,
                SyncInfectionPacket::encode, SyncInfectionPacket::decode, SyncInfectionPacket::handle);
        CHANNEL.registerMessage(nextPacketId++, SyncPdaReputationPacket.class,
                SyncPdaReputationPacket::encode, SyncPdaReputationPacket::decode,
                SyncPdaReputationPacket::handle);
        CHANNEL.registerMessage(nextPacketId++, StartPdaTaskPacket.class,
                StartPdaTaskPacket::encode, StartPdaTaskPacket::decode,
                StartPdaTaskPacket::handle);
        CHANNEL.registerMessage(nextPacketId++, SyncTaskNotificationPacket.class,
                SyncTaskNotificationPacket::encode, SyncTaskNotificationPacket::decode,
                SyncTaskNotificationPacket::handle);
        CHANNEL.registerMessage(nextPacketId++, ShowNotificationPacket.class,
                ShowNotificationPacket::encode, ShowNotificationPacket::decode,
                ShowNotificationPacket::handle);
        CHANNEL.registerMessage(nextPacketId++, TransferInventoryItemPacket.class,
                TransferInventoryItemPacket::encode, TransferInventoryItemPacket::decode,
                TransferInventoryItemPacket::handle);
        CHANNEL.registerMessage(nextPacketId++, DropInventoryItemPacket.class,
                DropInventoryItemPacket::encode, DropInventoryItemPacket::decode,
                DropInventoryItemPacket::handle);
        CHANNEL.registerMessage(nextPacketId++, OpenTraderPacket.class,
                OpenTraderPacket::encode, OpenTraderPacket::decode, OpenTraderPacket::handle);
        CHANNEL.registerMessage(nextPacketId++, SyncTraderPacket.class,
                SyncTraderPacket::encode, SyncTraderPacket::decode, SyncTraderPacket::handle);
        CHANNEL.registerMessage(nextPacketId++, BuyTraderOfferPacket.class,
                BuyTraderOfferPacket::encode, BuyTraderOfferPacket::decode,
                BuyTraderOfferPacket::handle);
        CHANNEL.registerMessage(nextPacketId++, SyncSimulationSquadsPacket.class,
                SyncSimulationSquadsPacket::encode, SyncSimulationSquadsPacket::decode,
                SyncSimulationSquadsPacket::handle);
        CHANNEL.registerMessage(nextPacketId++, SellFenceItemsPacket.class,
                SellFenceItemsPacket::encode, SellFenceItemsPacket::decode,
                SellFenceItemsPacket::handle);
        CHANNEL.registerMessage(nextPacketId++, SortInventoryPacket.class,
                SortInventoryPacket::encode, SortInventoryPacket::decode,
                SortInventoryPacket::handle);
        CHANNEL.registerMessage(nextPacketId++, AnomalyTriggerPacket.class,
                AnomalyTriggerPacket::encode, AnomalyTriggerPacket::decode,
                AnomalyTriggerPacket::handle);
        CHANNEL.registerMessage(nextPacketId++, AnomalyFieldSyncPacket.class,
                AnomalyFieldSyncPacket::encode, AnomalyFieldSyncPacket::decode,
                AnomalyFieldSyncPacket::handle);
        CHANNEL.registerMessage(nextPacketId++, RaidTransitionPacket.class,
                RaidTransitionPacket::encode, RaidTransitionPacket::decode,
                RaidTransitionPacket::handle);
        CHANNEL.registerMessage(nextPacketId++, SyncBlowoutPacket.class,
                SyncBlowoutPacket::encode, SyncBlowoutPacket::decode,
                SyncBlowoutPacket::handle);
        CHANNEL.registerMessage(nextPacketId++, StartRaidPacket.class,
                StartRaidPacket::encode, StartRaidPacket::decode, StartRaidPacket::handle);
        CHANNEL.registerMessage(nextPacketId++, RaidFadeCompletePacket.class,
                RaidFadeCompletePacket::encode, RaidFadeCompletePacket::decode,
                RaidFadeCompletePacket::handle);
        CHANNEL.registerMessage(nextPacketId++, CombatImpactPacket.class,
                CombatImpactPacket::encode, CombatImpactPacket::decode, CombatImpactPacket::handle);
    }

    public static void sendToServer(Object packet) {
        CHANNEL.sendToServer(packet);
    }

    public static void sendToPlayer(ServerPlayer player, Object packet) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), packet);
    }
}
