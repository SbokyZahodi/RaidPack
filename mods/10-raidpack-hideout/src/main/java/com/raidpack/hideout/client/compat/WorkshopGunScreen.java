package com.raidpack.hideout.client.compat;

import com.raidpack.client.FieldInventoryTheme;
import com.raidpack.client.GlassHoverCard;
import com.raidpack.client.GlassItemIcons;
import com.raidpack.client.ProjectYUiSounds;
import com.raidpack.client.SmoothGuiTextures;
import com.raidpack.compat.tacz.GunHoverStats;
import com.raidpack.hideout.HideoutActionPacket;
import com.raidpack.hideout.HideoutSnapshotPacket;
import com.raidpack.hideout.client.HideoutClient;
import com.raidpack.hideout.client.WorkshopCanvas;
import com.raidpack.hideout.client.WorkshopLayout.Rect;
import com.raidpack.hideout.compat.TaczWorkshop;
import com.raidpack.network.ModNetworking;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.api.modifier.IAttachmentModifier;
import com.tacz.guns.client.gui.GunRefitScreen;
import com.tacz.guns.client.gui.components.refit.HSVSliderGroup;
import com.tacz.guns.client.resource.index.ClientAttachmentIndex;
import com.tacz.guns.resource.modifier.AttachmentCacheProperty;
import com.tacz.guns.resource.modifier.AttachmentPropertyManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static com.raidpack.hideout.client.compat.WorkshopGunLayout.*;

/** TaCZ attachment choices and model views presented inside the workshop session. */
@Mod.EventBusSubscriber(modid = "raidpack", value = Dist.CLIENT)
public final class WorkshopGunScreen extends Screen {
    private static final List<AttachmentType> SLOT_ORDER = List.of(AttachmentType.EXTENDED_MAG,
            AttachmentType.LASER, AttachmentType.GRIP, AttachmentType.STOCK, AttachmentType.MUZZLE, AttachmentType.SCOPE);
    private final WorkshopCanvas c = new WorkshopCanvas();
    private final WorkshopGunPreview gunView = new WorkshopGunPreview();
    private HideoutSnapshotPacket state;
    private List<HideoutSnapshotPacket.Offer> catalog = List.of(), visible = List.of();
    private List<AttachmentType> slots = List.of();
    private List<IAttachmentModifier.DiagramsData> properties = List.of();
    private Inventory displayInventory;
    private ItemStack gunStack = ItemStack.EMPTY, preview = ItemStack.EMPTY, hover = ItemStack.EMPTY;
    private String selection = "", feedback = "";
    private String magazineBefore = "", magazineAfter = "";
    private boolean waiting, transition;
    private boolean pickerOpen, statsOpen;
    private int page, weaponPage, propertyPage;
    private AttachmentType shown = AttachmentType.NONE;
    private record PendingSound(boolean install, AttachmentType type, String attachmentId, ItemStack stack) { }

    private HSVSliderGroup laserSliders;
    private AbstractWidget draggedSlider;
    private AttachmentType colorType;
    private boolean laserEditing;
    private PendingSound pendingSound;

    public WorkshopGunScreen(HideoutSnapshotPacket state) {
        super(Component.translatable("g2.workshop.title"));
        accept(state);
    }
    public UUID session() { return state.session(); }
    public void transition() { transition = true; }
    public void accept(HideoutSnapshotPacket packet) {
        boolean changed = state == null || state.revision() != packet.revision();
        boolean differentGun = state != null && state.details().getInt("WeaponSlot") != packet.details().getInt("WeaponSlot");
        state = packet;
        if (packet.includeCatalog()) catalog = packet.catalog();
        if (differentGun) {
            shown = AttachmentType.NONE;
            propertyPage = 0;
            pickerOpen = false;
            gunView.reset();
        }
        if (changed) {
            waiting = false;
            selection = "";
            feedback = WorkshopCanvas.trMessage(packet.message());
            stopEditingLaser();
        }
        if (!packet.message().isBlank()) {
            feedback = WorkshopCanvas.trMessage(packet.message());
            waiting = false;
            if (pendingSound != null) {
                pendingSound = null;
                ProjectYUiSounds.itemDeny();
            }
        } else if (changed && pendingSound != null) {
            PendingSound pending = pendingSound;
            pendingSound = null;
            if (!differentGun && matchesPendingChange(packet, pending)) {
                WorkshopAttachmentSounds.play(pending.stack(), pending.type(), pending.install());
            }
        }
        if (changed && minecraft != null) init();
    }

    private static boolean matchesPendingChange(HideoutSnapshotPacket packet, PendingSound pending) {
        ItemStack nextGun = ItemStack.of(packet.details().getCompound("Weapon"));
        IGun api = IGun.getIGunOrNull(nextGun);
        if (api == null) return false;
        if (pending.install()) return pending.attachmentId().equals(String.valueOf(api.getAttachmentId(nextGun, pending.type())));
        return api.getAttachment(nextGun, pending.type()).isEmpty();
    }

    @Override protected void init() {
        if (minecraft == null || minecraft.player == null || state == null) return;
        stopEditingLaser();
        gunStack = ItemStack.of(state.details().getCompound("Weapon"));
        // The TaCZ laser sliders edit the same preview copy as the model.
        displayInventory = new Inventory(minecraft.player);
        var api = IGun.getIGunOrNull(gunStack);
        slots = api == null ? List.of() : SLOT_ORDER.stream()
                .filter(type -> api.allowAttachmentType(gunStack, type)).toList();
        if (shown != AttachmentType.NONE && !slots.contains(shown)) shown = AttachmentType.NONE;
        colorType = api == null ? null : editableLaser(api);
        refreshCatalog();
        rebuildPreview();
    }

    private void focus(AttachmentType type) {
        shown = type;
        page = 0;
        selection = "";
        feedback = "";
        pickerOpen = false;
        stopEditingLaser();
        colorType = editableLaser(IGun.getIGunOrNull(gunStack));
        refreshCatalog();
        rebuildPreview();
    }

    private void refreshCatalog() {
        visible = catalog.stream().filter(offer -> offer.category().equals(shown.name())).toList();
        page = Math.max(0, Math.min(page, pages(visible.size(), PARTS_PER_PAGE) - 1));
    }

    private void selectPart(HideoutSnapshotPacket.Offer offer) {
        selection = offer.id().equals(selection) ? "" : offer.id();
        feedback = "";
        rebuildPreview();
    }

    private void rebuildPreview() {
        preview = gunStack.copy();
        var offer = selected(); var api = IGun.getIGunOrNull(preview);
        if (offer != null && api != null) { api.unloadAttachment(preview, shown); api.installAttachment(preview, offer.stack().copy()); }
        displayInventory.setItem(0, preview);
        var diagrams = new ArrayList<IAttachmentModifier.DiagramsData>();
        if (api != null) TimelessAPI.getCommonGunIndex(api.getGunId(preview)).ifPresent(index -> {
            var cache = new AttachmentCacheProperty(); cache.eval(preview, index.getGunData());
            AttachmentPropertyManager.getModifiers().forEach((id, modifier) ->
                    diagrams.addAll(modifier.getPropertyDiagramsData(preview, index.getGunData(), cache)));
        });
        properties = List.copyOf(diagrams);
        magazineBefore = magazine(gunStack); magazineAfter = magazine(preview);
        propertyPage = Math.min(propertyPage, pages(properties.size(), 7) - 1);
    }
    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        c.beginWeapon(g, width, height, mouseX, mouseY);
        hover = ItemStack.EMPTY;
        try {
            int workshopLevel = Math.max(1, state.details().getInt("WorkshopLevel"));
            c.weaponFrame(state.roubles(), workshopLevel, () -> request("armor", ""), () -> request("storage", ""), this::onClose);
            if (displayInventory == null) init();
            var api = IGun.getIGunOrNull(gunStack);
            if (api == null) {
                c.center(WorkshopCanvas.tr("g2.weapon.no_weapon"), 640, 342, 1.3F, WorkshopCanvas.MUTED);
                c.footer(true, "", null, null, false, true, WorkshopCanvas.tr("g2.common.install"), () -> {}, feedback); return;
            }

            boolean tray = shown != AttachmentType.NONE || laserEditing;
            boolean stats = statsOpen && !pickerOpen;
            AttachmentType viewSlot = laserEditing && shown == AttachmentType.NONE ? AttachmentType.LASER : shown;
            gunView.draw(c, viewport(stats, tray), preview, viewSlot);
            attachmentSlots(api);
            if (laserEditing) laserControls(partialTick);
            else if (tray) attachmentCatalog(api);
            if (stats) propertyDiagrams();
            weaponPicker();
            if (!pickerOpen) {
                boolean hovered = c.over(STATS_TOGGLE);
                c.box(STATS_TOGGLE, hovered ? 0xEC1F1B16 : 0xEA0F1012,
                        hovered ? WorkshopCanvas.ACCENT : WorkshopCanvas.PANEL_EDGE, 5);
                c.text(statsOpen ? WorkshopCanvas.tr("g2.weapon.hide_stats") : WorkshopCanvas.tr("g2.weapon.show_stats"),
                        STATS_TOGGLE.x() + 16, STATS_TOGGLE.y() + 13, 1.12F, WorkshopCanvas.TEXT);
                c.chevron(STATS_TOGGLE.x() + STATS_TOGGLE.width() - 24, STATS_TOGGLE.y() + 18, statsOpen,
                        hovered ? WorkshopCanvas.ACCENT : WorkshopCanvas.MUTED);
                c.hit(STATS_TOGGLE, () -> statsOpen = !statsOpen);
            }
            footer(api);
            if (!hover.isEmpty()) GlassHoverCard.drawField(g, c.ui, font, GlassHoverCard.ofItem(hover),
                    (int) c.mx, (int) c.my, 30, 88, 1250, 620, WorkshopCanvas.ACCENT, WorkshopCanvas.ACCENT_SOFT);
            else GlassHoverCard.drawIdle(g, c.ui, font, c.mx, c.my);
        } finally { c.end(); }
    }

    private void attachmentSlots(IGun api) {
        Rect rail = rail(slots.size());
        int actionWidth = 122;
        int actionX = rail.x() - actionWidth - 14;
        if (shown != AttachmentType.NONE || laserEditing) {
            c.button(new Rect(actionX, 115, actionWidth, 30), WorkshopCanvas.tr("g2.weapon.overview"), !waiting, () -> focus(AttachmentType.NONE));
        } else if (colorType != null) {
            c.button(new Rect(actionX, 115, actionWidth, 30), WorkshopCanvas.tr("g2.weapon.laser_color"), !waiting, this::editLaser);
        }
        if (slots.isEmpty()) return;

        c.surfacePanel(rail);
        for (int i = 0; i < slots.size(); i++) {
            AttachmentType type = slots.get(i);
            Rect area = slot(i, slots.size());
            boolean active = type == shown;
            boolean hovered = c.over(area);
            c.box(area, selectedBody(active, hovered), active ? WorkshopCanvas.ACCENT : hovered ? 0x804C5058 : 0, 4);
            ItemStack part = api.getAttachment(preview, type);
            if (part.isEmpty()) part = api.getBuiltinAttachment(preview, type);
            int centerX = area.x() + area.width() / 2;
            int centerY = area.y() + area.height() / 2;
            if (part.isEmpty()) {
                emptySlotIcon(type, centerX, centerY, active || hovered);
            } else {
                attachmentIcon(part, centerX, centerY, 39);
            }
            if (hovered) {
                hover = part;
                if (hover.isEmpty()) c.tooltip(typeName(type));
            }
            if (!waiting) c.hit(area, () -> focus(active ? AttachmentType.NONE : type));
        }
    }

    private void emptySlotIcon(AttachmentType type, int centerX, int centerY, boolean highlighted) {
        int sourceX = GunRefitScreen.getSlotTextureXOffset(preview, type);
        int width = GunRefitScreen.getSlotsTextureWidth();
        int tile = GunRefitScreen.ICON_UV_SIZE;
        var texture = GunRefitScreen.ICONS_TEXTURE;
        SmoothGuiTextures.draw(c.g, texture, highlighted ? 1 : .7F, () -> c.g.blit(texture,
                centerX - 11, centerY - 11, 22, 22, sourceX, 0, tile, tile, width, tile));
    }

    private void attachmentIcon(ItemStack stack, int centerX, int centerY, int size) {
        var item = IAttachment.getIAttachmentOrNull(stack);
        var texture = item == null ? null : TimelessAPI.getClientAttachmentIndex(item.getAttachmentId(stack))
                .map(ClientAttachmentIndex::getSlotTexture).orElse(null);
        // Paint the original attachment artwork directly in the larger workshop cell.
        if (texture != null) {
            GlassItemIcons.blitSmooth(c.g, texture, centerX - size / 2, centerY - size / 2, size);
        } else {
            GlassItemIcons.renderModel(c.g, font, stack, centerX, centerY, size, size, .9F);
        }
    }

    private Rect weaponDropdown(int count) {
        int shownCount = Math.max(1, Math.min(count, WEAPONS_PER_PAGE));
        int pages = pages(count, WEAPONS_PER_PAGE);
        int height = 13 + shownCount * 55 + (pages > 1 ? 34 : 0);
        return new Rect(WEAPONS.x(), WEAPONS.y(), WEAPONS.width(), height);
    }

    private void weaponPicker() {
        var weapons = state.details().getList("Weapons", Tag.TAG_COMPOUND);
        int current = state.details().getInt("WeaponSlot");
        boolean canChoose = weapons.size() > 1;
        boolean highlighted = pickerOpen || canChoose && c.over(SELECTOR);
        c.box(SELECTOR, highlighted ? 0xEC1E1B16 : 0xEA0F1012,
                highlighted ? WorkshopCanvas.ACCENT : WorkshopCanvas.PANEL_EDGE, 5);
        GlassItemIcons.renderModel(c.g, font, gunStack, 64, 122, 45, 27);
        c.textFit(gunStack.getHoverName().getString(), 99, 114, 1.46F, 217, WorkshopCanvas.TEXT);
        if (canChoose) {
            c.chevron(333, 122, pickerOpen, highlighted ? WorkshopCanvas.ACCENT : WorkshopCanvas.MUTED);
            if (!waiting) c.hit(SELECTOR, () -> pickerOpen = !pickerOpen);
        }
        if (!pickerOpen) return;

        Rect dropdown = weaponDropdown(weapons.size());
        c.box(dropdown, 0xF40C0D0F, WorkshopCanvas.PANEL_EDGE, 5);
        int pages = pages(weapons.size(), WEAPONS_PER_PAGE);
        weaponPage = Math.min(weaponPage, pages - 1);
        int visibleCount = 0;
        for (int i = 0; i < WEAPONS_PER_PAGE && weaponPage * WEAPONS_PER_PAGE + i < weapons.size(); i++) {
            var weapon = weapons.getCompound(weaponPage * WEAPONS_PER_PAGE + i);
            int selector = weapon.getInt("Slot");
            ItemStack stack = ItemStack.of(weapon.getCompound("Stack"));
            Rect area = weapon(i);
            c.box(area, selectedBody(selector == current, c.over(area)),
                    selector == current ? WorkshopCanvas.ACCENT : WorkshopCanvas.LINE, 4);
            GlassItemIcons.renderModel(c.g, font, stack, area.x() + 25, area.y() + 25, 39, 27);
            c.textFit(stack.getHoverName().getString(), area.x() + 52, area.y() + 9, 1.08F, 247, WorkshopCanvas.TEXT);
            String source = selector == -100 ? WorkshopCanvas.tr("g2.weapon.source_mainhand") : selector == -101 ? WorkshopCanvas.tr("g2.weapon.source_offhand") : WorkshopCanvas.tr("g2.common.backpack");
            c.text(source, area.x() + 52, area.y() + 29, .92F, WorkshopCanvas.MUTED);
            if (!waiting) c.hit(area, () -> {
                pickerOpen = false;
                if (selector != current) request("weapon_select", Integer.toString(selector));
            });
            visibleCount++;
        }
        pager(193, 160 + Math.max(1, visibleCount) * 55 + 4, weaponPage, pages, () -> weaponPage--, () -> weaponPage++);
    }

    private void attachmentCatalog(IGun api) {
        c.surfacePanel(TRAY);
        c.text(typeName(shown).toUpperCase(java.util.Locale.ROOT), 47, 545, 1.12F, WorkshopCanvas.MUTED);
        ItemStack installed = api.getAttachment(gunStack, shown);
        int actionX = 47;
        if (!installed.isEmpty() && api.getBuiltinAttachment(gunStack, shown).isEmpty() && !api.hasAttachmentLock(gunStack)) {
            ItemStack toDetach = installed.copy();
            c.button(new Rect(actionX, 572, 72, 27), WorkshopCanvas.tr("g2.weapon.detach"), !waiting, false,
                    () -> requestDetach(shown, toDetach));
            actionX += 80;
        }
        if (colorType != null) c.button(new Rect(actionX, 572, 72, 27), WorkshopCanvas.tr("g2.weapon.color"), !waiting, this::editLaser);
        int workshopLevel = Math.max(1, state.details().getInt("WorkshopLevel"));
        for (int i = 0; i < PARTS_PER_PAGE && page * PARTS_PER_PAGE + i < visible.size(); i++) {
            var offer = visible.get(page * PARTS_PER_PAGE + i);
            Rect area = part(i);
            boolean selected = offer.id().equals(selection);
            boolean current = offer.id().equals(String.valueOf(api.getAttachmentId(gunStack, shown)));
            int reqLevel = TaczWorkshop.requiredWorkshopLevel(offer.stack());
            boolean locked = !current && workshopLevel < reqLevel;
            boolean hovered = c.over(area);
            int bodyColor = locked
                    ? (selected ? 0xD4261E14 : hovered ? 0xC81C1B1E : 0xB4111215)
                    : selectedBody(selected, hovered);
            int borderColor = locked
                    ? (selected ? WorkshopCanvas.ERROR : hovered ? WorkshopCanvas.MUTED : WorkshopCanvas.LINE)
                    : (selected || hovered ? WorkshopCanvas.ACCENT : WorkshopCanvas.LINE);
            c.box(area, bodyColor, borderColor, 4);
            int center = area.x() + area.width() / 2;
            attachmentIcon(offer.stack(), center, area.y() + 25, 42);
            int cost = due(offer);
            String label = current
                    ? WorkshopCanvas.tr("g2.weapon.installed_short")
                    : locked
                    ? WorkshopCanvas.tr("g2.weapon.locked_level_short", com.raidpack.hideout.HideoutProgression.roman(reqLevel))
                    : cost == 0
                    ? WorkshopCanvas.tr("g2.weapon.in_backpack")
                    : WorkshopCanvas.money(cost);
            float fit = Math.min(1.0F, (area.width() - 10F) / Math.max(1F, c.measure(label, 1)));
            c.center(label, center, area.y() + 51, fit,
                    locked ? WorkshopCanvas.ERROR
                            : (selected || hovered || current || cost == 0 ? WorkshopCanvas.ACCENT : WorkshopCanvas.TEXT));
            if (hovered) hover = offer.stack();
            if (!waiting) c.hit(area, () -> selectPart(offer));
        }
        if (visible.isEmpty()) c.text(api.hasAttachmentLock(gunStack) ? WorkshopCanvas.tr("g2.weapon.mod_unavailable") : WorkshopCanvas.tr("g2.weapon.no_compatible_attachments"),
                230, 566, 1.08F, WorkshopCanvas.MUTED);
        pager(1202, 560, page, pages(visible.size(), PARTS_PER_PAGE), () -> changePage(-1), () -> changePage(1));
    }

    private void footer(IGun api) {
        var offer = selected();
        boolean current = offer != null && offer.id().equals(String.valueOf(api.getAttachmentId(gunStack, shown)));
        int workshopLevel = Math.max(1, state.details().getInt("WorkshopLevel"));
        int reqLevel = offer == null ? 1 : TaczWorkshop.requiredWorkshopLevel(offer.stack());
        boolean locked = offer != null && !current && workshopLevel < reqLevel;
        boolean canInstall = offer != null && !current && !locked;
        int cost = canInstall ? due(offer) : 0;
        Integer payment = canInstall && cost > 0 ? cost : null;
        String description = offer == null ? "" : net.minecraft.util.StringUtil.stripColor(offer.stack().getHoverName().getString());
        if (laserEditing) description = WorkshopCanvas.tr("g2.weapon.laser_color");
        String statusText = feedback;
        if (locked && statusText.isBlank()) {
            statusText = WorkshopCanvas.tr("g2.weapon.requires_workshop_level",
                    com.raidpack.hideout.HideoutProgression.roman(reqLevel));
        }
        boolean ready = laserEditing || (canInstall && cost <= state.roubles());
        String actionLabel = WorkshopCanvas.tr(laserEditing ? "g2.common.apply" : "g2.common.install");
        c.footer(true, description, TaczWorkshop.value(preview), payment, !waiting && ready, laserEditing, actionLabel, () -> {
            if (laserEditing) request("laser", colorType.name() + ":" + Integer.toUnsignedString(laserColor(api)));
            else if (!locked) requestInstall(offer);
        }, statusText);
    }

    private static int selectedBody(boolean selected, boolean hovered) {
        return selected ? WorkshopCanvas.ACCENT_FILL : hovered ? FieldInventoryTheme.CELL_HOVER : FieldInventoryTheme.CELL;
    }

    private void propertyDiagrams() {
        c.surfacePanel(STATS);
        int left = STATS.x() + 15, right = STATS.x() + STATS.width() - 15;
        if (!magazineAfter.isBlank()) {
            c.text(WorkshopCanvas.tr("g2.weapon.magazine_label"), left, 222, 1.02F, WorkshopCanvas.MUTED);
            c.comparison(magazineBefore, magazineAfter, right, 222, 1.02F);
        }
        int pages = pages(properties.size(), 7);
        int width = right - left;
        for (int i = 0; i < 7 && propertyPage * 7 + i < properties.size(); i++) {
            var data = properties.get(propertyPage * 7 + i);
            int y = 242 + i * 33;
            String title = Component.translatable(data.titleKey()).getString();
            double change = data.modifier().doubleValue();
            String value = change > 0 ? data.positivelyString() : change < 0 ? data.negativeString() : data.defaultString();
            c.textFit(title, left, y, 1.0F, 161, WorkshopCanvas.MUTED);
            c.right(net.minecraft.util.StringUtil.stripColor(value), right, y, 1.0F, WorkshopCanvas.TEXT);
            c.g.fill(left, y + 17, right, y + 19, 0x463C4047);
            int base = (int) (Math.max(0, Math.min(1, data.defaultPercent())) * width);
            int modified = (int) (Math.max(0, Math.min(1, data.defaultPercent() + data.modifierPercent())) * width);
            c.g.fill(left, y + 17, left + modified, y + 19, 0xFFB8BABE);
            if (modified != base) c.g.fill(left + Math.min(base, modified), y + 17,
                    left + Math.max(base, modified), y + 19, WorkshopCanvas.ACCENT);
        }
        pager(185, 483, propertyPage, pages, () -> propertyPage--, () -> propertyPage++);
    }
    private static String magazine(ItemStack stack) {
        var rows=new ArrayList<GlassHoverCard.Row>(); GunHoverStats.addRows(stack,rows);
        String title=Component.translatable("ui.raidpack.hover.magazine").getString();
        return rows.stream().filter(row->row.label().equals(title)).findFirst().map(row->row.value()).orElse("");
    }
    private AttachmentType editableLaser(IGun api) {
        if (api == null || api.hasAttachmentLock(gunStack)) return null;
        ItemStack part = shown == AttachmentType.NONE ? ItemStack.EMPTY : api.getAttachment(gunStack, shown);
        var attachment = IAttachment.getIAttachmentOrNull(part);
        var config = attachment == null ? null : TimelessAPI.getClientAttachmentIndex(attachment.getAttachmentId(part))
                .map(index -> index.getLaserConfig()).orElse(null);
        if (config != null && config.canEdit()) return shown;
        if (shown != AttachmentType.NONE && shown != AttachmentType.LASER) return null;
        var builtIn = TimelessAPI.getGunDisplay(gunStack).map(display -> display.getLaserConfig()).orElse(null);
        return builtIn != null && builtIn.canEdit() ? AttachmentType.NONE : null;
    }

    private void editLaser() {
        if (colorType == null) return;
        selection = "";
        rebuildPreview();
        laserEditing = true;
        laserSliders = new HSVSliderGroup(228, 572, 476, 18, displayInventory, 0, colorType);
        laserSliders.getSaturationSlider().setX(735);
        laserSliders.getSaturationSlider().setY(572);
    }

    private void stopEditingLaser() {
        laserEditing = false;
        laserSliders = null;
        draggedSlider = null;
    }

    private void laserControls(float delta) {
        c.surfacePanel(TRAY);
        c.text(WorkshopCanvas.tr("g2.weapon.laser_color_upper"), 47, 545, 1.12F, WorkshopCanvas.MUTED);
        c.button(new Rect(47, 572, 86, 27), WorkshopCanvas.tr("g2.common.cancel"), !waiting, () -> {
            stopEditingLaser();
            rebuildPreview();
        });
        c.text(WorkshopCanvas.tr("g2.weapon.hue"), 228, 549, 1.06F, WorkshopCanvas.MUTED);
        c.text(WorkshopCanvas.tr("g2.weapon.saturation"), 735, 549, 1.06F, WorkshopCanvas.MUTED);
        laserSliders.getHueSlider().render(c.g, (int) c.mx, (int) c.my, delta);
        laserSliders.getSaturationSlider().render(c.g, (int) c.mx, (int) c.my, delta);
    }
    private int laserColor(IGun api) {
        laserSliders.apply();
        if (colorType == AttachmentType.NONE) return api.getLaserColor(preview);
        var part = api.getAttachment(preview, colorType);
        return IAttachment.getIAttachmentOrNull(part).getLaserColor(part);
    }
    private void pager(int center, int y, int page, int count, Runnable previous, Runnable next) {
        if (count < 2) return;
        c.button(new Rect(center - 43, y, 21, 24), "‹", page > 0 && !waiting, previous);
        c.center((page + 1) + "/" + count, center, y + 7, .94F, WorkshopCanvas.MUTED);
        c.button(new Rect(center + 22, y, 21, 24), "›", page + 1 < count && !waiting, next);
    }

    private void changePage(int step) {
        page = Math.max(0, Math.min(page + step, pages(visible.size(), PARTS_PER_PAGE) - 1));
    }
    private static int pages(int count, int perPage) { return Math.max(1, (count + perPage - 1) / perPage); }
    private static String typeName(AttachmentType type) {
        return switch (type) {
            case SCOPE -> WorkshopCanvas.tr("g2.weapon.type_scope"); case MUZZLE -> WorkshopCanvas.tr("g2.weapon.type_muzzle"); case STOCK -> WorkshopCanvas.tr("g2.weapon.type_stock");
            case GRIP -> WorkshopCanvas.tr("g2.weapon.type_grip"); case LASER -> WorkshopCanvas.tr("g2.weapon.type_laser"); case EXTENDED_MAG -> WorkshopCanvas.tr("g2.weapon.type_magazine"); default -> WorkshopCanvas.tr("g2.weapon.type_other");
        };
    }
    private HideoutSnapshotPacket.Offer selected() {
        return visible.stream().filter(o -> o.id().equals(selection)).findFirst().orElse(null);
    }
    private int due(HideoutSnapshotPacket.Offer offer) {
        return TaczWorkshop.ownedSlot(minecraft.player, offer.id()) >= 0 ? 0 : offer.price();
    }
    private void requestInstall(HideoutSnapshotPacket.Offer offer) {
        if (waiting || offer == null) return;
        pendingSound = new PendingSound(true, shown, offer.id(), offer.stack().copy());
        request("attachment", offer.id());
    }
    private void requestDetach(AttachmentType type, ItemStack installed) {
        if (waiting || type == null || type == AttachmentType.NONE || installed == null || installed.isEmpty()) return;
        pendingSound = new PendingSound(false, type, "", installed.copy());
        request("detach", type.name());
    }
    private void request(String action, String id) {
        if (waiting) return;
        waiting = true; feedback = "";
        ModNetworking.sendToServer(new HideoutActionPacket(state.session(), state.revision(), action, id, List.of()));
    }
    @Override public boolean mouseClicked(double x, double y, int button) {
        c.point(x, y);
        Rect dropdown = weaponDropdown(state.details().getList("Weapons", Tag.TAG_COMPOUND).size());
        if (button == 0 && pickerOpen && !c.over(SELECTOR) && !c.over(dropdown)) pickerOpen = false;
        if (laserEditing && !waiting) {
            for (AbstractWidget slider : List.of(laserSliders.getHueSlider(), laserSliders.getSaturationSlider())) {
                if (!slider.mouseClicked(c.mx, c.my, button)) continue;
                draggedSlider = slider;
                return true;
            }
        }
        return c.click(x, y, button);
    }
    @Override public boolean mouseDragged(double x,double y,int button,double dx,double dy) {
        c.point(x, y);
        return draggedSlider != null && draggedSlider.mouseDragged(c.mx, c.my, button, dx, dy);
    }
    @Override public boolean mouseReleased(double x,double y,int button) {
        if (draggedSlider == null) return false;
        c.point(x, y);
        draggedSlider.mouseReleased(c.mx, c.my, button);
        draggedSlider = null;
        return true;
    }
    @Override public boolean mouseScrolled(double x, double y, double amount) {
        c.point(x, y);
        if (waiting || amount == 0) return false;
        int step = amount > 0 ? -1 : 1;
        int weaponCount = state.details().getList("Weapons", Tag.TAG_COMPOUND).size();
        if (pickerOpen && c.over(weaponDropdown(weaponCount))) {
            weaponPage = Math.max(0, Math.min(weaponPage + step, pages(weaponCount, WEAPONS_PER_PAGE) - 1));
            return true;
        }
        if (!laserEditing && shown != AttachmentType.NONE && c.over(TRAY)) {
            changePage(step);
            return true;
        }
        if (statsOpen && !pickerOpen && c.over(STATS)) {
            propertyPage = Math.max(0, Math.min(propertyPage + step, pages(properties.size(), 7) - 1));
            return true;
        }
        return false;
    }
    @Override public void tick() {
        if (minecraft.player == null || !minecraft.player.isAlive() || minecraft.player.distanceToSqr(state.pos().getCenter()) > 36) onClose();
    }
    @Override public void onClose() { minecraft.setScreen(null); }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void removed() {
        pendingSound = null;
        if (!transition) {
            HideoutClient.closed(state.session());
            if (minecraft != null && minecraft.getConnection() != null)
                ModNetworking.sendToServer(new HideoutActionPacket(state.session(), state.revision(), "close", "", List.of()));
        }
        super.removed();
    }
    @SubscribeEvent(priority = EventPriority.HIGHEST) public static void heldModel(RenderHandEvent event) {
        if (Minecraft.getInstance().screen instanceof WorkshopGunScreen) event.setCanceled(true);
    }
}
