package com.example.examplemod.ai.compat.tacznpcs;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.ai.mutant.FramedSlopeBody;
import com.example.examplemod.ai.mutant.MutantMoveControl;
import com.example.examplemod.ai.mutant.MutantNavigation;
import com.example.examplemod.ai.mutant.MutantSlopeRules;
import mod.cdv.tnpc.entity.AutoGunOperator;
import net.minecraft.world.entity.Mob;
import net.minecraftforge.common.ForgeMod;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;

@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class NpcSlopeMovement {
    private static final String MOVE_CONTROL = "f_21342_";
    private static final String NAVIGATION = "f_21344_";

    private NpcSlopeMovement() { }

    public static void install(Mob mob) {
        if (!(mob instanceof AutoGunOperator) || mob.level().isClientSide()) return;
        var step = mob.getAttribute(ForgeMod.STEP_HEIGHT_ADDITION.get());
        if (step != null && step.getBaseValue() < MutantSlopeRules.STEP_BONUS) {
            step.setBaseValue(MutantSlopeRules.STEP_BONUS);
        }
        if (!(mob.getMoveControl() instanceof MutantMoveControl)) {
            ObfuscationReflectionHelper.setPrivateValue(Mob.class, mob, new MutantMoveControl(mob), MOVE_CONTROL);
        }
        if (!(mob.getNavigation() instanceof MutantNavigation)) {
            boolean canFloat = mob.getNavigation() != null && mob.getNavigation().canFloat();
            MutantNavigation navigation = new MutantNavigation(mob, mob.level());
            if (canFloat) navigation.setCanFloat(true);
            ObfuscationReflectionHelper.setPrivateValue(Mob.class, mob, navigation, NAVIGATION);
        }
    }

    @SubscribeEvent
    public static void join(EntityJoinLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity() instanceof AutoGunOperator npc) install(npc);
    }

    @SubscribeEvent
    public static void tick(LivingEvent.LivingTickEvent event) {
        if (event.getEntity() instanceof AutoGunOperator npc) FramedSlopeBody.stick(npc);
    }
}
