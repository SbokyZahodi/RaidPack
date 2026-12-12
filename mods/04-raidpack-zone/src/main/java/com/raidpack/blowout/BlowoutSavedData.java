package com.raidpack.blowout;

import com.raidpack.blowout.BlowoutPhase;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * Durable blowout clock, stored on the overworld. A strike interrupted by a
 * restart never resumes mid-strike: the director degrades it to a short
 * warning so nobody dies on the loading screen.
 *
 * <p>Schema v2 adds the fertile window: when the strike ends, anomalies stay
 * fertile for a while and surface artefacts on a starter roll plus decaying
 * reticks. The per-field claim set itself stays in memory (a restart simply
 * stops further rolls for that cycle instead of double-farming).</p>
 * <p>Schema v3 persists the aftermath rain deadline, including worlds with
 * the vanilla weather cycle disabled.</p>
 */
public final class BlowoutSavedData extends SavedData {
    public static final String STORAGE_NAME = "project_y_blowout";

    private BlowoutPhase phase = BlowoutPhase.IDLE;
    private long phaseEndGameTime;
    private long nextBlowoutGameTime;
    /** Length of the rolled calm period before this emission, for precursor windows. */
    private long calmTicks;
    private long warningTicks;
    private long strikeTicks;
    private long fertileUntilGameTime;
    private long lastRetickGameTime;
    private int artefactsSpawned;
    private long aftermathRainUntil;
    private long blowoutCycle;
    private long lastStrikeEndGameTime;
    private boolean raidAftermathPending;

    private BlowoutSavedData() {
    }

    public static BlowoutSavedData get(ServerLevel overworld) {
        return overworld.getDataStorage().computeIfAbsent(
                BlowoutSavedData::load, BlowoutSavedData::new, STORAGE_NAME);
    }

    public static BlowoutSavedData load(CompoundTag tag) {
        BlowoutSavedData data = new BlowoutSavedData();
        data.phase = BlowoutPhase.fromId(tag.getString("phase"));
        // Schema is forward-compatible: unknown future phases degrade to IDLE.
        if (tag.getInt("schema") > BlowoutBalance.SCHEMA_VERSION) {
            data.phase = BlowoutPhase.IDLE;
        }
        data.phaseEndGameTime = tag.getLong("phaseEnd");
        data.nextBlowoutGameTime = tag.getLong("nextBlowout");
        data.calmTicks = Math.max(0L, tag.getLong("calmTicks"));
        data.warningTicks = Math.max(20L, tag.getLong("warningTicks"));
        data.strikeTicks = Math.max(20L, tag.getLong("strikeTicks"));
        if (data.phase == BlowoutPhase.STRIKE) {
            // The saved deadline belongs to the strike. Keep the warning
            // grace through that deadline, even if the old warning was longer.
            data.phase = BlowoutPhase.WARNING;
            data.warningTicks = BlowoutBalance.warningDuration(data.warningTicks);
        }
        data.fertileUntilGameTime = Math.max(0L, tag.getLong("fertileUntil"));
        data.lastRetickGameTime = Math.max(0L, tag.getLong("lastRetick"));
        data.artefactsSpawned = Math.max(0, tag.getInt("artefactsSpawned"));
        data.aftermathRainUntil = Math.max(0L, tag.getLong("aftermathRainUntil"));
        data.blowoutCycle = Math.max(0L, tag.getLong("blowoutCycle"));
        data.lastStrikeEndGameTime = Math.max(0L, tag.getLong("lastStrikeEnd"));
        data.raidAftermathPending = tag.getBoolean("raidAftermathPending");
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putInt("schema", BlowoutBalance.SCHEMA_VERSION);
        tag.putString("phase", phase.id());
        tag.putLong("phaseEnd", phaseEndGameTime);
        tag.putLong("nextBlowout", nextBlowoutGameTime);
        tag.putLong("calmTicks", calmTicks);
        tag.putLong("warningTicks", warningTicks);
        tag.putLong("strikeTicks", strikeTicks);
        tag.putLong("fertileUntil", fertileUntilGameTime);
        tag.putLong("lastRetick", lastRetickGameTime);
        tag.putInt("artefactsSpawned", artefactsSpawned);
        tag.putLong("aftermathRainUntil", aftermathRainUntil);
        tag.putLong("blowoutCycle", blowoutCycle);
        tag.putLong("lastStrikeEnd", lastStrikeEndGameTime);
        tag.putBoolean("raidAftermathPending", raidAftermathPending);
        return tag;
    }

    public BlowoutPhase phase() {
        return phase;
    }

    public long phaseEndGameTime() {
        return phaseEndGameTime;
    }

    public long nextBlowoutGameTime() {
        return nextBlowoutGameTime;
    }

    public long calmTicks() {
        return calmTicks;
    }

    public long warningTicks() {
        return warningTicks;
    }

    public long strikeTicks() {
        return strikeTicks;
    }

    public long fertileUntilGameTime() {
        return fertileUntilGameTime;
    }

    public long lastRetickGameTime() {
        return lastRetickGameTime;
    }

    public int artefactsSpawned() {
        return artefactsSpawned;
    }

    public long aftermathRainUntil() {
        return aftermathRainUntil;
    }

    public long blowoutCycle() {
        return blowoutCycle;
    }

    public long lastStrikeEndGameTime() {
        return lastStrikeEndGameTime;
    }

    public boolean isRaidAftermathPending() {
        return raidAftermathPending;
    }

    public long advanceBlowoutCycle() {
        this.blowoutCycle++;
        setDirty();
        return this.blowoutCycle;
    }

    public void setAftermathRainUntil(long deadline) {
        aftermathRainUntil = Math.max(0L, deadline);
        setDirty();
    }

    public void enter(BlowoutPhase next, long phaseEndGameTime, long warningTicks, long strikeTicks) {
        this.phase = next;
        this.phaseEndGameTime = phaseEndGameTime;
        if (warningTicks > 0L) {
            this.warningTicks = warningTicks;
        }
        if (strikeTicks > 0L) {
            this.strikeTicks = strikeTicks;
        }
        setDirty();
    }

    public void scheduleNext(long nextBlowoutGameTime, long calmTicks) {
        this.nextBlowoutGameTime = nextBlowoutGameTime;
        this.calmTicks = Math.max(0L, calmTicks);
        setDirty();
    }

    /** Opens a new fertile window right as the strike ends. */
    public void beginFertile(long nowGameTime, long fertileTicks) {
        this.blowoutCycle++;
        this.lastStrikeEndGameTime = Math.max(0L, nowGameTime);
        this.fertileUntilGameTime = nowGameTime + Math.max(20L, fertileTicks);
        this.lastRetickGameTime = nowGameTime;
        this.artefactsSpawned = 0;
        this.raidAftermathPending = true;
        setDirty();
    }

    /** Marks the initial blowout aftermath roll as consumed for a raid. */
    public void consumeRaidAftermath() {
        if (this.raidAftermathPending) {
            this.raidAftermathPending = false;
            setDirty();
        }
    }

    /** Restarts the retick window when a sheltered blowout is claimed on raid deploy. */
    public void refreshFertileWindow(long nowGameTime, long fertileTicks) {
        this.fertileUntilGameTime = nowGameTime + Math.max(20L, fertileTicks);
        this.lastRetickGameTime = nowGameTime;
        setDirty();
    }

    public void recordArtefact() {
        this.artefactsSpawned++;
        setDirty();
    }

    public void setLastRetick(long nowGameTime) {
        this.lastRetickGameTime = nowGameTime;
        setDirty();
    }

    /** Closes the window early (manual stop or a fresh blowout sweep). */
    public void clearFertile() {
        this.fertileUntilGameTime = 0L;
        this.lastRetickGameTime = 0L;
        this.lastStrikeEndGameTime = 0L;
        this.raidAftermathPending = false;
        setDirty();
    }
}
