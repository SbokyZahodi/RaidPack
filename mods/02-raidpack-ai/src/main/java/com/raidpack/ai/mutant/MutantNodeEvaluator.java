package com.raidpack.ai.mutant;

import com.raidpack.anomalies.AnomalyHazardIndex;
import com.raidpack.anomalies.AnomalyManager;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.pathfinder.BlockPathTypes;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.minecraft.world.phys.AABB;

public final class MutantNodeEvaluator extends WalkNodeEvaluator {
    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    private AnomalyHazardIndex hazards;
    private boolean startedInsideZone;
    private boolean inCombat;
    private boolean ignoreAnomalyZones;

    @Override
    public void prepare(PathNavigationRegion region, Mob mob) {
        super.prepare(region, mob);
        if (mob.level() instanceof ServerLevel serverLevel) {
            this.hazards = AnomalyManager.hazardIndex(serverLevel);
            this.ignoreAnomalyZones = mob instanceof MutantEntity mutant
                    && UndergroundMutantDirector.isUnderground(mutant);
            this.inCombat = mob.getTarget() != null
                    || (mob instanceof MutantEntity mutant && mutant.isFleeing());
            if (!this.ignoreAnomalyZones && this.hazards.hasZones()) {
                AABB box = mob.getBoundingBox();
                int mobY = mob.getBlockY();
                this.startedInsideZone = this.hazards.containsZone(mob.getBlockX(), mobY, mob.getBlockZ(), 0)
                        || this.hazards.containsZone((int) Math.floor(box.minX), mobY, (int) Math.floor(box.minZ), 0)
                        || this.hazards.containsZone((int) Math.floor(box.maxX), mobY, (int) Math.floor(box.minZ), 0)
                        || this.hazards.containsZone((int) Math.floor(box.minX), mobY, (int) Math.floor(box.maxZ), 0)
                        || this.hazards.containsZone((int) Math.floor(box.maxX), mobY, (int) Math.floor(box.maxZ), 0);
            } else {
                this.startedInsideZone = false;
            }
        } else {
            this.hazards = null;
            this.startedInsideZone = false;
            this.inCombat = false;
            this.ignoreAnomalyZones = false;
        }
    }

    @Override
    public void done() {
        this.hazards = null;
        this.startedInsideZone = false;
        this.inCombat = false;
        this.ignoreAnomalyZones = false;
        super.done();
    }

    @Override
    public BlockPathTypes getBlockPathType(BlockGetter level, int x, int y, int z) {
        BlockPathTypes type = super.getBlockPathType(level, x, y, z);
        if (type == BlockPathTypes.BLOCKED && FramedGround.standable(level, this.cursor.set(x, y, z))) {
            type = BlockPathTypes.WALKABLE;
        }
        if (this.hazards != null && !this.hazards.isEmpty()) {
            // Large authored anomaly zones: keep surface packs from marching en masse into arch-anomalies,
            // while still allowing an entity trapped inside to find the shortest exit out.
            // Underground facility mutants are adapted to lab ambient radiation zones.
            if (!this.ignoreAnomalyZones && this.hazards.containsZone(x, y, z, 0)) {
                if (!this.startedInsideZone) {
                    if (isPassableIntoHazard(type)) {
                        return BlockPathTypes.DAMAGE_OTHER;
                    }
                } else if (isWalkableEscapeFloor(type)) {
                    return BlockPathTypes.DANGER_OTHER;
                }
            } else if (!this.inCombat && isWalkableEscapeFloor(type) && this.hazards.containsField(x, y, z, 0)) {
                // Single scattered anomalies: only a mild soft cost when calm, and no radar at all
                // in combat/panic, so mutants and NPCs still periodically stumble into traps and die.
                return BlockPathTypes.DANGER_OTHER;
            }
        }
        return type;
    }

    private static boolean isPassableIntoHazard(BlockPathTypes type) {
        return switch (type) {
            case WALKABLE, OPEN, WALKABLE_DOOR, TRAPDOOR, WATER, WATER_BORDER,
                    DANGER_OTHER, DANGER_FIRE, RAIL, DAMAGE_CAUTIOUS -> true;
            default -> false;
        };
    }

    private static boolean isWalkableEscapeFloor(BlockPathTypes type) {
        return switch (type) {
            case WALKABLE, WALKABLE_DOOR, TRAPDOOR, WATER, WATER_BORDER, RAIL -> true;
            default -> false;
        };
    }

    @Override
    protected double getFloorLevel(BlockPos pos) {
        if (FramedGround.partial(this.level, pos)) {
            return FramedGround.surface(this.level, pos, pos.getX() + 0.5D, pos.getZ() + 0.5D);
        }
        return super.getFloorLevel(pos);
    }

    @Override
    public Node getStart() {
        Node start = super.getStart();
        BlockPos feet = this.mob.blockPosition();
        if (start != null && start.y > feet.getY() && FramedGround.partial(this.level, feet)) {
            Node lower = getStartNode(feet);
            if (lower != null && this.mob.getPathfindingMalus(lower.type) >= 0) return lower;
        }
        return start;
    }
}
