package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.raidpack.network.ModNetworking;
import com.raidpack.network.PdaOfferBoardPacket;
import com.raidpack.network.StartPdaTaskPacket;
import com.raidpack.network.SyncPdaRatingPacket;
import com.raidpack.pda.RatingProgression;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.eventbus.api.EventPriority;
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
            "key.raidpack.open_pda",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_P,
            "key.categories.raidpack");
    private static final KeyMapping OPEN_MAP = new KeyMapping(
            "key.raidpack.open_pda_map",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_M,
            "key.categories.raidpack");
    private static boolean mapShortcutDown;
    private static int rating;
    private static List<Integer> factionReputations = List.of();
    private static Set<String> completedTasks = Set.of();
    private static List<SyncPdaRatingPacket.TaskSnapshot> activeTasks = List.of();
    private static List<SyncPdaRatingPacket.OfferSnapshot> offers = List.of();
    private static long nextRotationAt;
    private static long boardRevision;
    private static int refreshPrice = com.raidpack.pda.OfferEconomy.REFRESH_PRICE;
    private static int roubles;
    private static boolean refreshAllowed;
    private static boolean refreshPending;
    private static String refreshedOfferId = "";
    private static Component taskMessage = Component.empty();
    private static final CopyOnWriteArrayList<Runnable> TASK_MAP_LISTENERS =
            new CopyOnWriteArrayList<>();

    private PdaClient() {
    }

    @SubscribeEvent
    public static void registerKeyMappings(RegisterKeyMappingsEvent event) {
        event.register(OPEN_PDA);
        event.register(OPEN_MAP);
    }

    /** Use the registered mapping, including rebinding, scan codes and Forge modifiers. */
    public static boolean matchesOpenKey(int keyCode, int scanCode) {
        return OPEN_PDA.isActiveAndMatches(InputConstants.getKey(keyCode, scanCode))
                || matchesMapKey(keyCode, scanCode);
    }

    public static boolean matchesOpenMouse(int button) {
        return OPEN_PDA.isActiveAndMatches(InputConstants.Type.MOUSE.getOrCreate(button))
                || matchesMapMouse(button);
    }

    public static boolean matchesMapKey(int keyCode, int scanCode) {
        return OPEN_MAP.isActiveAndMatches(InputConstants.getKey(keyCode, scanCode));
    }

    static boolean matchesMapMouse(int button) {
        return OPEN_MAP.isActiveAndMatches(InputConstants.Type.MOUSE.getOrCreate(button));
    }

    static boolean mapShortcutDown() {
        return mapShortcutDown;
    }

    static String closeKeyHint(boolean map) {
        KeyMapping binding = map ? OPEN_MAP : OPEN_PDA;
        if (binding.isUnbound()) return "Esc";
        InputConstants.Key key = binding.getKey();
        String base = key.getType() == InputConstants.Type.KEYSYM
                ? formatKeySym(key.getValue()) : null;
        if (base == null || base.isBlank()) {
            base = key.getDisplayName().getString();
            if (base.length() == 1) base = base.toUpperCase(java.util.Locale.ROOT);
        }
        String prefix = switch (binding.getKeyModifier()) {
            case CONTROL -> "Ctrl+";
            case ALT -> "Alt+";
            case SHIFT -> "Shift+";
            default -> "";
        };
        return "Esc / " + prefix + base;
    }

    /**
     * Layout-independent key label for standard keyboard keys so Russian/non-Latin OS layouts
     * never turn bound hotkeys like M or P into localized glyphs like "Ь" or "З".
     */
    static String formatKeySym(int keyCode) {
        if (keyCode >= GLFW.GLFW_KEY_A && keyCode <= GLFW.GLFW_KEY_Z) {
            return String.valueOf((char) ('A' + (keyCode - GLFW.GLFW_KEY_A)));
        }
        if (keyCode >= GLFW.GLFW_KEY_0 && keyCode <= GLFW.GLFW_KEY_9) {
            return String.valueOf((char) ('0' + (keyCode - GLFW.GLFW_KEY_0)));
        }
        if (keyCode >= GLFW.GLFW_KEY_F1 && keyCode <= GLFW.GLFW_KEY_F25) {
            return "F" + (1 + keyCode - GLFW.GLFW_KEY_F1);
        }
        return switch (keyCode) {
            case GLFW.GLFW_KEY_TAB -> "Tab";
            case GLFW.GLFW_KEY_SPACE -> "Space";
            case GLFW.GLFW_KEY_GRAVE_ACCENT -> "`";
            case GLFW.GLFW_KEY_MINUS -> "-";
            case GLFW.GLFW_KEY_EQUAL -> "=";
            case GLFW.GLFW_KEY_LEFT_BRACKET -> "[";
            case GLFW.GLFW_KEY_RIGHT_BRACKET -> "]";
            case GLFW.GLFW_KEY_SEMICOLON -> ";";
            case GLFW.GLFW_KEY_APOSTROPHE -> "'";
            case GLFW.GLFW_KEY_COMMA -> ",";
            case GLFW.GLFW_KEY_PERIOD -> ".";
            case GLFW.GLFW_KEY_SLASH -> "/";
            case GLFW.GLFW_KEY_BACKSLASH -> "\\";
            default -> null;
        };
    }

    /**
     * Opens the PDA from its registered key mapping.
     * {@link PdaDeviceScene#requestOpen()} puts a held item away
     * first and raises the device once the hands are free.
     */
    public static void open() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player != null && minecraft.screen == null) {
            PdaDeviceScene.requestOpen();
        }
    }

    public static void openMap() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player != null && minecraft.screen == null) {
            PdaDeviceScene.requestOpenMap();
        }
    }

    public static int rating() {
        return rating;
    }

    /** Reputation with one grouping contact; unknown factions read as zero. */
    public static int factionReputation(int factionIndex) {
        return factionIndex >= 0 && factionIndex < factionReputations.size()
                ? Math.max(0, factionReputations.get(factionIndex)) : 0;
    }

    public static int factionReputation(String factionId) {
        return factionReputation(
                com.raidpack.pda.ProjectYPdaCatalog.factionIndex(factionId));
    }

    public static RatingProgression.Rank rank() {
        return RatingProgression.rankFor(rating);
    }

    public static boolean isTaskCompleted(String taskId) {
        return completedTasks.contains(taskId);
    }

    public static boolean isTaskActive(String taskId) {
        return findTask(taskId) != null;
    }

    public static int taskProgress(String taskId) {
        SyncPdaRatingPacket.TaskSnapshot task = findTask(taskId);
        return task == null ? 0 : task.progress();
    }

    public static int taskRequired(String taskId) {
        SyncPdaRatingPacket.TaskSnapshot task = findTask(taskId);
        return task == null ? 0 : task.required();
    }

    public static String taskTarget(String taskId) {
        SyncPdaRatingPacket.TaskSnapshot task = findTask(taskId);
        return task == null ? "" : task.target();
    }

    public static List<SyncPdaRatingPacket.TaskSnapshot> activeTasks() {
        return activeTasks;
    }

    public static List<SyncPdaRatingPacket.OfferSnapshot> offers() {
        return offers;
    }

    public static List<SyncPdaRatingPacket.OfferSnapshot> offersFor(int factionIndex) {
        List<SyncPdaRatingPacket.OfferSnapshot> result = new java.util.ArrayList<>();
        for (SyncPdaRatingPacket.OfferSnapshot offer : offers) {
            if (offer.factionIndex() == factionIndex) {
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

    public static boolean canRefreshOffer(String offerId) {
        return refreshAllowed() && !refreshPending && offers.stream()
                .anyMatch(offer -> offer.offerId().equals(offerId) && roubles >= offer.refreshPrice()
                        && hasReplacement(offer));
    }

    private static boolean hasReplacement(SyncPdaRatingPacket.OfferSnapshot offer) {
        var excluded = new java.util.HashSet<String>();
        for (var other : offers) {
            excluded.add(com.raidpack.pda.ContractRules.key(
                    com.raidpack.pda.ProjectYPdaCatalog.typeOf(other.type()),
                    new com.raidpack.pda.ContractRules.Objective(other.contractTarget(), other.required())));
        }
        for (var active : activeTasks) if (com.raidpack.pda.ContractRules.isContract(active.type())) {
            excluded.add(com.raidpack.pda.ContractRules.key(
                    com.raidpack.pda.ProjectYPdaCatalog.typeOf(active.type()),
                    new com.raidpack.pda.ContractRules.Objective(active.contractTarget(), active.required())));
        }
        return com.raidpack.pda.ContractRules.available(offer.factionIndex(), excluded, offer.tier());
    }

    public static void requestBoardSync() {
        ModNetworking.sendToServer(new PdaOfferBoardPacket(false, 0L, 0));
    }

    public static void requestRefreshOffer(String offerId) {
        if (canRefreshOffer(offerId)) {
            var offer = offers.stream().filter(row -> row.offerId().equals(offerId)).findFirst().orElseThrow();
            refreshPending = true;
            refreshedOfferId = offerId;
            taskMessage = Component.empty();
            ModNetworking.sendToServer(new PdaOfferBoardPacket(true, boardRevision, offer.refreshPrice(), offerId));
        }
    }

    public static Component taskMessage() { return taskMessage; }
    public static void acceptTaskResult(String message) {
        taskMessage = message == null ? Component.empty() : Component.literal(message);
    }
    public static void acceptTaskResult(Component message) {
        taskMessage = message == null ? Component.empty() : message;
    }

    /** Money preview for one offer; the character's rank does not change it. */
    public static int predictedMoney(SyncPdaRatingPacket.OfferSnapshot offer) {
        if (offer == null) {
            return 0;
        }
        return com.raidpack.pda.OfferEconomy.moneyFor(offer.baseMoney());
    }

    /** Money preview for one active quest; the character's rank does not change it. */
    public static int predictedMoney(SyncPdaRatingPacket.TaskSnapshot task) {
        if (task == null) {
            return 0;
        }
        return com.raidpack.pda.OfferEconomy.moneyFor(task.baseMoney());
    }

    /** Registers a client callback for changes that affect the JourneyMap task area. */
    public static void addTaskMapListener(Runnable listener) {
        TASK_MAP_LISTENERS.addIfAbsent(listener);
    }

    public static void requestStartTask(String taskId) {
        taskMessage = Component.empty();
        ModNetworking.sendToServer(new StartPdaTaskPacket(taskId));
    }

    public static void acceptSync(int value, List<Integer> nextFactionReputations,
                                  List<String> completed,
                                  List<SyncPdaRatingPacket.TaskSnapshot> nextActiveTasks,
                                  List<SyncPdaRatingPacket.OfferSnapshot> nextOffers,
                                  long nextRotation, long nextBoardRevision,
                                  int nextRefreshPrice, int nextRoubles, boolean nextRefreshAllowed) {
        List<SyncPdaRatingPacket.TaskSnapshot> nextTaskStates = nextActiveTasks == null
                ? List.of() : List.copyOf(nextActiveTasks);
        // A single-card reroll gets a fresh security id but keeps its visual slot.
        if (refreshPending && nextOffers != null && nextBoardRevision == boardRevision + 1
                && nextOffers.size() == offers.size()
                && nextOffers.stream().noneMatch(offer -> offer.offerId().equals(refreshedOfferId))) {
            var added = nextOffers.stream().filter(offer -> offers.stream()
                    .noneMatch(old -> old.offerId().equals(offer.offerId()))).toList();
            if (added.size() == 1) ProjectYPdaScreen.replaceContractId(refreshedOfferId, added.get(0).offerId());
        }
        boolean taskMapChanged = !sameTaskMap(nextTaskStates, activeTasks);
        rating = RatingProgression.clamp(value);
        factionReputations = nextFactionReputations == null
                ? List.of() : List.copyOf(nextFactionReputations);
        completedTasks = Set.copyOf(completed);
        activeTasks = nextTaskStates;
        offers = nextOffers == null ? List.of() : List.copyOf(nextOffers);
        nextRotationAt = nextRotation;
        boardRevision = nextBoardRevision;
        refreshPrice = nextRefreshPrice;
        roubles = nextRoubles;
        TraderClient.acceptSync(TraderClient.traderId(), rating, roubles);
        refreshAllowed = nextRefreshAllowed;
        refreshPending = false;
        refreshedOfferId = "";
        if (taskMapChanged) {
            for (Runnable listener : TASK_MAP_LISTENERS) {
                listener.run();
            }
        }
    }

    private static SyncPdaRatingPacket.TaskSnapshot findTask(String taskId) {
        if (taskId == null) {
            return null;
        }
        for (SyncPdaRatingPacket.TaskSnapshot task : activeTasks) {
            if (taskId.equals(task.taskId())) {
                return task;
            }
        }
        return null;
    }

    private static boolean sameTaskMap(List<SyncPdaRatingPacket.TaskSnapshot> first,
                                       List<SyncPdaRatingPacket.TaskSnapshot> second) {
        if (first.size() != second.size()) {
            return false;
        }
        for (int index = 0; index < first.size(); index++) {
            SyncPdaRatingPacket.TaskSnapshot left = first.get(index);
            SyncPdaRatingPacket.TaskSnapshot right = second.get(index);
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
    public static final class PdaInputEvents {
        private PdaInputEvents() {
        }

        @SubscribeEvent(priority = EventPriority.HIGHEST)
        public static void onKeyInput(InputEvent.Key event) {
            // A modifier may be released before the map key itself.
            if (event.getAction() == GLFW.GLFW_RELEASE && OPEN_MAP.matches(event.getKey(), event.getScanCode())) {
                mapShortcutDown = false;
            }
            if (matchesMapKey(event.getKey(), event.getScanCode())) {
                mapShortcutDown = event.getAction() != GLFW.GLFW_RELEASE;
                if (event.getAction() == GLFW.GLFW_PRESS) openMap();
            } else if (event.getAction() == GLFW.GLFW_PRESS
                    && matchesOpenKey(event.getKey(), event.getScanCode())) {
                open();
            }
        }

        @SubscribeEvent(priority = EventPriority.HIGHEST)
        public static void onMouseInput(InputEvent.MouseButton.Post event) {
            if (event.getAction() == GLFW.GLFW_PRESS && matchesMapMouse(event.getButton())) {
                openMap();
            } else if (event.getAction() == GLFW.GLFW_PRESS && matchesOpenMouse(event.getButton())) {
                open();
            }
        }
    }
}
