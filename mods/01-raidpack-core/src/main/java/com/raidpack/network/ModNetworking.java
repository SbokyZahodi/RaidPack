package com.raidpack.network;

import com.raidpack.ExampleMod;
import com.raidpack.extraction.RaidFadeCompletePacket;
import com.raidpack.extraction.StartRaidPacket;
import com.raidpack.extraction.StartRaidTierPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;
import java.util.Optional;

/** Network contract between the zone editor screen and the authoritative server. */
public final class ModNetworking {
    // The full Project Y backpack uses sparse server-to-client updates.
    private static final String PROTOCOL_VERSION = "85";
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(ExampleMod.MODID, "main"),
            () -> PROTOCOL_VERSION,
            PROTOCOL_VERSION::equals,
            PROTOCOL_VERSION::equals);

    private static int nextPacketId;

    private ModNetworking() {
    }

    public static void register() {
        CHANNEL.registerMessage(nextPacketId++, PdaTaskResultPacket.class,
                PdaTaskResultPacket::encode, PdaTaskResultPacket::decode, PdaTaskResultPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(nextPacketId++, HubNpcStatePacket.class,
                HubNpcStatePacket::encode, HubNpcStatePacket::decode, HubNpcStatePacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(nextPacketId++, HubNpcActionPacket.class,
                HubNpcActionPacket::encode, HubNpcActionPacket::decode, HubNpcActionPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(nextPacketId++, HubTravelPacket.class,
                HubTravelPacket::encode, HubTravelPacket::decode, HubTravelPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(nextPacketId++, HubStatePacket.class,
                HubStatePacket::encode, HubStatePacket::decode, HubStatePacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(nextPacketId++, OpenFieldTradePacket.class,
                OpenFieldTradePacket::encode, OpenFieldTradePacket::decode, OpenFieldTradePacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(nextPacketId++, OpenFieldDialoguePacket.class,
                OpenFieldDialoguePacket::encode, OpenFieldDialoguePacket::decode, OpenFieldDialoguePacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(nextPacketId++, OpenVectorPdaPacket.class,
                OpenVectorPdaPacket::encode, OpenVectorPdaPacket::decode, OpenVectorPdaPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(nextPacketId++, FieldDialogueActionPacket.class,
                FieldDialogueActionPacket::encode, FieldDialogueActionPacket::decode, FieldDialogueActionPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(nextPacketId++, CompleteLootSearchPacket.class,
                CompleteLootSearchPacket::encode, CompleteLootSearchPacket::decode,
                CompleteLootSearchPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(nextPacketId++, com.raidpack.ai.corpse.SkinningSyncPacket.class,
                com.raidpack.ai.corpse.SkinningSyncPacket::encode,
                com.raidpack.ai.corpse.SkinningSyncPacket::decode,
                com.raidpack.ai.corpse.SkinningSyncPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(nextPacketId++, com.raidpack.ai.corpse.SkinningCancelPacket.class,
                com.raidpack.ai.corpse.SkinningCancelPacket::encode,
                com.raidpack.ai.corpse.SkinningCancelPacket::decode,
                com.raidpack.ai.corpse.SkinningCancelPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(nextPacketId++, SyncInfectionHealthPacket.class,
                SyncInfectionHealthPacket::encode, SyncInfectionHealthPacket::decode,
                SyncInfectionHealthPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(nextPacketId++, com.raidpack.hideout.HideoutReservationsPacket.class,
                com.raidpack.hideout.HideoutReservationsPacket::encode, com.raidpack.hideout.HideoutReservationsPacket::decode,
                com.raidpack.hideout.HideoutReservationsPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(nextPacketId++, com.raidpack.hideout.HideoutActionPacket.class,
                com.raidpack.hideout.HideoutActionPacket::encode, com.raidpack.hideout.HideoutActionPacket::decode,
                com.raidpack.hideout.HideoutActionPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(nextPacketId++, com.raidpack.hideout.HideoutSnapshotPacket.class,
                com.raidpack.hideout.HideoutSnapshotPacket::encode, com.raidpack.hideout.HideoutSnapshotPacket::decode,
                com.raidpack.hideout.HideoutSnapshotPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(nextPacketId++, com.raidpack.hideout.HideoutNeededSyncPacket.class,
                com.raidpack.hideout.HideoutNeededSyncPacket::encode, com.raidpack.hideout.HideoutNeededSyncPacket::decode,
                com.raidpack.hideout.HideoutNeededSyncPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(nextPacketId++, com.raidpack.hideout.DeliveryMapPacket.class,
                com.raidpack.hideout.DeliveryMapPacket::encode, com.raidpack.hideout.DeliveryMapPacket::decode,
                com.raidpack.hideout.DeliveryMapPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(nextPacketId++, com.raidpack.detector.DetectorContactPacket.class,
                com.raidpack.detector.DetectorContactPacket::encode,
                com.raidpack.detector.DetectorContactPacket::decode,
                com.raidpack.detector.DetectorContactPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(nextPacketId++, com.raidpack.extraction.ExitFlareLightPacket.class,
                com.raidpack.extraction.ExitFlareLightPacket::encode,
                com.raidpack.extraction.ExitFlareLightPacket::decode,
                com.raidpack.extraction.ExitFlareLightPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(nextPacketId++, com.raidpack.ai.ambient.NpcActivityPacket.class,
                com.raidpack.ai.ambient.NpcActivityPacket::encode,
                com.raidpack.ai.ambient.NpcActivityPacket::decode,
                com.raidpack.ai.ambient.NpcActivityPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(nextPacketId++, OfflineGunfirePacket.class,
                OfflineGunfirePacket::encode, OfflineGunfirePacket::decode, OfflineGunfirePacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(nextPacketId++, NpcFactionPacket.class,
                NpcFactionPacket::encode, NpcFactionPacket::decode, NpcFactionPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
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
        CHANNEL.registerMessage(nextPacketId++, SyncNvgPacket.class,
                SyncNvgPacket::encode, SyncNvgPacket::decode,
                SyncNvgPacket::handle);
        CHANNEL.registerMessage(nextPacketId++, ToggleNvgPacket.class,
                ToggleNvgPacket::encode, ToggleNvgPacket::decode,
                ToggleNvgPacket::handle);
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
        CHANNEL.registerMessage(nextPacketId++, SyncPdaRatingPacket.class,
                SyncPdaRatingPacket::encode, SyncPdaRatingPacket::decode,
                SyncPdaRatingPacket::handle);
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
        CHANNEL.registerMessage(nextPacketId++, TakeAllLootPacket.class,
                TakeAllLootPacket::encode, TakeAllLootPacket::decode,
                TakeAllLootPacket::handle);
        CHANNEL.registerMessage(nextPacketId++, DropInventoryItemPacket.class,
                DropInventoryItemPacket::encode, DropInventoryItemPacket::decode,
                DropInventoryItemPacket::handle);
        CHANNEL.registerMessage(nextPacketId++, UseInventoryConsumablePacket.class,
                UseInventoryConsumablePacket::encode, UseInventoryConsumablePacket::decode,
                UseInventoryConsumablePacket::handle);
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
        CHANNEL.registerMessage(nextPacketId++, BlackHoleCapturePacket.class,
                BlackHoleCapturePacket::encode, BlackHoleCapturePacket::decode,
                BlackHoleCapturePacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(nextPacketId++, AnomalyTriggerPacket.class,
                AnomalyTriggerPacket::encode, AnomalyTriggerPacket::decode,
                AnomalyTriggerPacket::handle);
        CHANNEL.registerMessage(nextPacketId++, AnomalyFieldSyncPacket.class,
                AnomalyFieldSyncPacket::encode, AnomalyFieldSyncPacket::decode,
                AnomalyFieldSyncPacket::handle);
        CHANNEL.registerMessage(nextPacketId++, DynamicExposureSyncPacket.class,
                DynamicExposureSyncPacket::encode, DynamicExposureSyncPacket::decode,
                DynamicExposureSyncPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(nextPacketId++, RaidTransitionPacket.class,
                RaidTransitionPacket::encode, RaidTransitionPacket::decode,
                RaidTransitionPacket::handle);
        CHANNEL.registerMessage(nextPacketId++, SyncBlowoutPacket.class,
                SyncBlowoutPacket::encode, SyncBlowoutPacket::decode,
                SyncBlowoutPacket::handle);
        CHANNEL.registerMessage(nextPacketId++, StartRaidPacket.class,
                StartRaidPacket::encode, StartRaidPacket::decode, StartRaidPacket::handle);
        CHANNEL.registerMessage(nextPacketId++, StartRaidTierPacket.class,
                StartRaidTierPacket::encode, StartRaidTierPacket::decode, StartRaidTierPacket::handle);
        CHANNEL.registerMessage(nextPacketId++, RaidFadeCompletePacket.class,
                RaidFadeCompletePacket::encode, RaidFadeCompletePacket::decode,
                RaidFadeCompletePacket::handle);
        CHANNEL.registerMessage(nextPacketId++, CombatImpactPacket.class,
                CombatImpactPacket::encode, CombatImpactPacket::decode, CombatImpactPacket::handle);
        CHANNEL.registerMessage(nextPacketId++, ReadRaidIntelPacket.class,
                ReadRaidIntelPacket::encode, ReadRaidIntelPacket::decode, ReadRaidIntelPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(nextPacketId++, SyncRaidIntelPacket.class,
                SyncRaidIntelPacket::encode, SyncRaidIntelPacket::decode, SyncRaidIntelPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(nextPacketId++, ShowCashConvertedPacket.class,
                ShowCashConvertedPacket::encode, ShowCashConvertedPacket::decode,
                ShowCashConvertedPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(nextPacketId++, ShowRaidSummaryPacket.class,
                ShowRaidSummaryPacket::encode, ShowRaidSummaryPacket::decode,
                ShowRaidSummaryPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(nextPacketId++, PdaOfferBoardPacket.class,
                PdaOfferBoardPacket::encode, PdaOfferBoardPacket::decode,
                PdaOfferBoardPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(nextPacketId++, RequestRaidHistoryPacket.class,
                RequestRaidHistoryPacket::encode, RequestRaidHistoryPacket::decode,
                RequestRaidHistoryPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(nextPacketId++, SyncRaidHistoryPacket.class,
                SyncRaidHistoryPacket::encode, SyncRaidHistoryPacket::decode,
                SyncRaidHistoryPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(nextPacketId++, SyncZoneWeatherPacket.class,
                SyncZoneWeatherPacket::encode, SyncZoneWeatherPacket::decode,
                SyncZoneWeatherPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(nextPacketId++, ShowReceivedItemPacket.class,
                ShowReceivedItemPacket::encode, ShowReceivedItemPacket::decode,
                ShowReceivedItemPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(nextPacketId++, ShowRankChangedPacket.class,
                ShowRankChangedPacket::encode, ShowRankChangedPacket::decode,
                ShowRankChangedPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(nextPacketId++, ShowSaleCompletedPacket.class,
                ShowSaleCompletedPacket::encode, ShowSaleCompletedPacket::decode,
                ShowSaleCompletedPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(nextPacketId++, com.raidpack.detector.DetectorFlashPacket.class,
                com.raidpack.detector.DetectorFlashPacket::encode,
                com.raidpack.detector.DetectorFlashPacket::decode,
                com.raidpack.detector.DetectorFlashPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(nextPacketId++, com.raidpack.detector.RadarContactsPacket.class,
                com.raidpack.detector.RadarContactsPacket::encode,
                com.raidpack.detector.RadarContactsPacket::decode,
                com.raidpack.detector.RadarContactsPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(nextPacketId++, com.raidpack.content.watch.WatchInspectPacket.class,
                com.raidpack.content.watch.WatchInspectPacket::encode,
                com.raidpack.content.watch.WatchInspectPacket::decode,
                com.raidpack.content.watch.WatchInspectPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(nextPacketId++, com.raidpack.content.watch.WatchInspectSyncPacket.class,
                com.raidpack.content.watch.WatchInspectSyncPacket::encode,
                com.raidpack.content.watch.WatchInspectSyncPacket::decode,
                com.raidpack.content.watch.WatchInspectSyncPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(nextPacketId++, SplitInventoryStackPacket.class,
                SplitInventoryStackPacket::encode, SplitInventoryStackPacket::decode,
                SplitInventoryStackPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(nextPacketId++, SyncBackpackExtraPacket.class,
                SyncBackpackExtraPacket::encode, SyncBackpackExtraPacket::decode,
                SyncBackpackExtraPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(nextPacketId++, SyncMapMarkersPacket.class,
                SyncMapMarkersPacket::encode, SyncMapMarkersPacket::decode,
                SyncMapMarkersPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(nextPacketId++, com.raidpack.ai.events.EventFlyoverPacket.class,
                com.raidpack.ai.events.EventFlyoverPacket::encode,
                com.raidpack.ai.events.EventFlyoverPacket::decode,
                com.raidpack.ai.events.EventFlyoverPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(nextPacketId++, MoveArtefactEquipmentPacket.class,
                MoveArtefactEquipmentPacket::encode, MoveArtefactEquipmentPacket::decode,
                MoveArtefactEquipmentPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        // Authoritative shelter radio station state for the autonomous client receiver.
        CHANNEL.registerMessage(nextPacketId++, com.raidpack.hideout.HideoutRadioPacket.class,
                com.raidpack.hideout.HideoutRadioPacket::encode, com.raidpack.hideout.HideoutRadioPacket::decode,
                com.raidpack.hideout.HideoutRadioPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(nextPacketId++, StartDeathSequencePacket.class,
                StartDeathSequencePacket::encode, StartDeathSequencePacket::decode,
                StartDeathSequencePacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(nextPacketId++, RequestAchievementsPacket.class,
                RequestAchievementsPacket::encode, RequestAchievementsPacket::decode,
                RequestAchievementsPacket::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(nextPacketId++, SyncAchievementsPacket.class,
                SyncAchievementsPacket::encode, SyncAchievementsPacket::decode,
                SyncAchievementsPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(nextPacketId++, ShowAchievementUnlockedPacket.class,
                ShowAchievementUnlockedPacket::encode, ShowAchievementUnlockedPacket::decode,
                ShowAchievementUnlockedPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(nextPacketId++, AnomalyReactionPacket.class,
                AnomalyReactionPacket::encode, AnomalyReactionPacket::decode,
                AnomalyReactionPacket::handle, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(nextPacketId++, com.raidpack.hideout.StartHideoutIntroPacket.class,
                com.raidpack.hideout.StartHideoutIntroPacket::encode,
                com.raidpack.hideout.StartHideoutIntroPacket::decode,
                com.raidpack.hideout.StartHideoutIntroPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(nextPacketId++, RoamingAnomalySyncPacket.class,
                RoamingAnomalySyncPacket::encode,
                RoamingAnomalySyncPacket::decode,
                RoamingAnomalySyncPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(nextPacketId++, RoamingAnomalyEventPacket.class,
                RoamingAnomalyEventPacket::encode,
                RoamingAnomalyEventPacket::decode,
                RoamingAnomalyEventPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(nextPacketId++, com.raidpack.ai.mutant.PseudogiantFeedbackPacket.class,
                com.raidpack.ai.mutant.PseudogiantFeedbackPacket::encode,
                com.raidpack.ai.mutant.PseudogiantFeedbackPacket::decode,
                com.raidpack.ai.mutant.PseudogiantFeedbackPacket::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
    }

    public static void sendToServer(Object packet) {
        CHANNEL.sendToServer(packet);
    }

    public static void sendToPlayer(ServerPlayer player, Object packet) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), packet);
    }
}
