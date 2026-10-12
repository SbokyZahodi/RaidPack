package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.network.ModNetworking;
import com.example.examplemod.network.PdaOfferBoardPacket;
import com.example.examplemod.network.StartPdaTaskPacket;
import com.example.examplemod.network.SyncPdaReputationPacket;
import com.example.examplemod.pda.ProjectYPdaCatalog;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

import java.util.concurrent.CopyOnWriteArrayList;
import java.util.List;
import java.util.Set;

/** Client entry point for the field PDA shortcut. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class PdaClient {
    private static final KeyMapping OPEN_PDA = new KeyMapping(
            "key.examplemod.open_pda",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_P,
            "key.categories.examplemod");
    private static int[] reputation = new int[ProjectYPdaCatalog.TRADERS.size()];
    private static Set<String> completedTasks = Set.of();
    private static List<SyncPdaReputationPacket.TaskSnapshot> activeTasks = List.of();
    private static List<SyncPdaReputationPacket.OfferSnapshot> offers = List.of();
    private static long nextRotationAt;
    private static long boardRevision;
    private static int refreshPrice = 10_000;
    private static int roubles;
    private static boolean refreshAllowed;
    private static boolean refreshPending;
    private static final CopyOnWriteArrayList<Runnable> TASK_MAP_LISTENERS =
            new CopyOnWriteArrayList<>();

    private PdaClient() {
    }

    @SubscribeEvent
    public static void registerKeyMappings(RegisterKeyMappingsEvent event) {
        event.register(OPEN_PDA);
    }

    /** Opens the PDA from the shared input path used by the other Project Y screens. */
    public static void open() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player != null && minecraft.screen == null) {
            minecraft.setScreen(new ProjectYPdaScreen());
        }
    }

    public static int reputationFor(int traderIndex) {
        return traderIndex >= 0 && traderIndex < reputation.length ? reputation[traderIndex] : 0;
    }

    public static boolean isTaskCompleted(String taskId) {
        return completedTasks.contains(taskId);
    }

    public static boolean isTaskActive(String taskId) {
        return findTask(taskId) != null;
    }

    public static int taskProgress(String taskId) {
        SyncPdaReputationPacket.TaskSnapshot task = findTask(taskId);
        return task == null ? 0 : task.progress();
    }

    public static int taskRequired(String taskId) {
        SyncPdaReputationPacket.TaskSnapshot task = findTask(taskId);
        return task == null ? 0 : task.required();
    }

    public static String taskTarget(String taskId) {
        SyncPdaReputationPacket.TaskSnapshot task = findTask(taskId);
        return task == null ? "" : task.target();
    }

    public static List<SyncPdaReputationPacket.TaskSnapshot> activeTasks() {
        return activeTasks;
    }

    public static List<SyncPdaReputationPacket.OfferSnapshot> offers() {
        return offers;
    }

    public static List<SyncPdaReputationPacket.OfferSnapshot> offersFor(int traderIndex) {
        List<SyncPdaReputationPacket.OfferSnapshot> result = new java.util.ArrayList<>();
        for (SyncPdaReputationPacket.OfferSnapshot offer : offers) {
            if (offer.traderIndex() == traderIndex) {
                result.add(offer);
            }
        }
        return List.copyOf(result);
    }

    /** Absolute wall-clock time of the next board rotation, or 0 when unknown. */
    public static long nextRotationAt() {
        return nextRotationAt;
    }

    public static int refreshPrice() {
        return refreshPrice;
    }

    public static int roubles() {
        return roubles;
    }

    public static boolean refreshAllowed() {
        return refreshAllowed && !RaidHudClient.snapshot().active();
    }

    public static boolean canRefreshOffers() {
        return refreshAllowed() && !refreshPending && roubles >= refreshPrice;
    }

    public static void requestBoardSync() {
        ModNetworking.sendToServer(new PdaOfferBoardPacket(false, 0L, 0));
    }

    public static void requestRefreshOffers() {
        if (canRefreshOffers()) {
            refreshPending = true;
            ModNetworking.sendToServer(new PdaOfferBoardPacket(true, boardRevision, refreshPrice));
        }
    }

    /** Reputation-scaled money preview for one offer at the current reputation. */
    public static int predictedMoney(SyncPdaReputationPacket.OfferSnapshot offer) {
        if (offer == null) {
            return 0;
        }
        return com.example.examplemod.pda.OfferEconomy.moneyFor(
                offer.baseMoney(), reputationFor(offer.traderIndex()));
    }

    /** Reputation-scaled money preview for one active quest. */
    public static int predictedMoney(SyncPdaReputationPacket.TaskSnapshot task) {
        if (task == null) {
            return 0;
        }
        return com.example.examplemod.pda.OfferEconomy.moneyFor(
                task.baseMoney(), reputationFor(task.traderIndex()));
    }

    /** Registers a client callback for changes that affect the JourneyMap task area. */
    public static void addTaskMapListener(Runnable listener) {
        TASK_MAP_LISTENERS.addIfAbsent(listener);
    }

    public static void requestStartTask(String taskId) {
        ModNetworking.sendToServer(new StartPdaTaskPacket(taskId));
    }

    public static void acceptSync(int[] values, List<String> completed,
                                  List<SyncPdaReputationPacket.TaskSnapshot> nextActiveTasks,
                                  List<SyncPdaReputationPacket.OfferSnapshot> nextOffers,
                                  long nextRotation, long nextBoardRevision,
                                  int nextRefreshPrice, int nextRoubles, boolean nextRefreshAllowed) {
        List<SyncPdaReputationPacket.TaskSnapshot> nextTaskStates = nextActiveTasks == null
                ? List.of() : List.copyOf(nextActiveTasks);
        boolean taskMapChanged = !sameTaskMap(nextTaskStates, activeTasks);
        int[] nextReputation = new int[ProjectYPdaCatalog.TRADERS.size()];
        System.arraycopy(values, 0, nextReputation, 0, Math.min(values.length, nextReputation.length));
        reputation = nextReputation;
        completedTasks = Set.copyOf(completed);
        activeTasks = nextTaskStates;
        offers = nextOffers == null ? List.of() : List.copyOf(nextOffers);
        nextRotationAt = nextRotation;
        boardRevision = nextBoardRevision;
        refreshPrice = nextRefreshPrice;
        roubles = nextRoubles;
        refreshAllowed = nextRefreshAllowed;
        refreshPending = false;
        if (taskMapChanged) {
            for (Runnable listener : TASK_MAP_LISTENERS) {
                listener.run();
            }
        }
    }

    private static SyncPdaReputationPacket.TaskSnapshot findTask(String taskId) {
        if (taskId == null) {
            return null;
        }
        for (SyncPdaReputationPacket.TaskSnapshot task : activeTasks) {
            if (taskId.equals(task.taskId())) {
                return task;
            }
        }
        return null;
    }

    private static boolean sameTaskMap(List<SyncPdaReputationPacket.TaskSnapshot> first,
                                       List<SyncPdaReputationPacket.TaskSnapshot> second) {
        if (first.size() != second.size()) {
            return false;
        }
        for (int index = 0; index < first.size(); index++) {
            SyncPdaReputationPacket.TaskSnapshot left = first.get(index);
            SyncPdaReputationPacket.TaskSnapshot right = second.get(index);
            if (!left.taskId().equals(right.taskId())
                    || left.targetX() != right.targetX()
                    || left.targetY() != right.targetY()
                    || left.targetZ() != right.targetZ()
                    || left.targetRadius() != right.targetRadius()
                    || !left.points().equals(right.points())) {
                return false;
            }
        }
        return true;
    }

    @Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
    public static final class ForgeEvents {
        private ForgeEvents() {
        }

        @SubscribeEvent
        public static void onClientTick(TickEvent.ClientTickEvent event) {
            if (event.phase != TickEvent.Phase.END || !OPEN_PDA.consumeClick()) {
                return;
            }

            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.player != null && minecraft.screen == null) {
                open();
            }
        }
    }
}
