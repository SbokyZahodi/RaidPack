package com.raidpack.medical;

import com.raidpack.ExampleMod;
import net.minecraftforge.registries.RegistryObject;

/** Registration catalog for field, army and scientific medicine items, stimulants and injectors. */
public final class MedicalContent {
    public static final RegistryObject<MedicalItem> MEDKIT =
            ExampleMod.ITEMS.register("medkit", MedicalItem::medkit);
    public static final RegistryObject<MedicalItem> ARMY_MEDKIT =
            ExampleMod.ITEMS.register("army_medkit", MedicalItem::armyMedkit);
    public static final RegistryObject<MedicalItem> SCI_MEDKIT =
            ExampleMod.ITEMS.register("sci_medkit", MedicalItem::sciMedkit);
    public static final RegistryObject<MedicalItem> MED_COCKTAIL =
            ExampleMod.ITEMS.register("med_cocktail", MedicalItem::medCocktail);
    public static final RegistryObject<MedicalItem> ADRENALINE =
            ExampleMod.ITEMS.register("adrenaline", AdrenalineItem::new);
    public static final RegistryObject<MedicalItem> MORPHINE =
            ExampleMod.ITEMS.register("morphine", MorphineItem::new);
    public static final RegistryObject<MedicalItem> CAFFEINE_TABLETS =
            ExampleMod.ITEMS.register("caffeine_tablets", CaffeineTabletsItem::new);
    public static final RegistryObject<InfectionTabletItem> ANTIRAD_TABLETS =
            ExampleMod.ITEMS.register("antirad_tablets", InfectionTabletItem::antirad);
    public static final RegistryObject<InfectionTabletItem> BIO_SORBENT_TABLETS =
            ExampleMod.ITEMS.register("bio_sorbent_tablets", InfectionTabletItem::bioSorbent);
    public static final RegistryObject<InfectionTabletItem> PSI_BLOCKER_TABLETS =
            ExampleMod.ITEMS.register("psi_blocker_tablets", InfectionTabletItem::psiBlocker);
    public static final RegistryObject<EnterosorbentTabletsItem> ENTEROSORBENT_TABLETS =
            ExampleMod.ITEMS.register("enterosorbent_tablets", EnterosorbentTabletsItem::new);
    public static final RegistryObject<CustomMedkitItem> CUSTOM_MEDKIT =
            ExampleMod.ITEMS.register("custom_medkit", CustomMedkitItem::new);

    private MedicalContent() {
    }

    /** Called from {@link ExampleMod} before the shared item register is attached to the mod bus. */
    public static void register() {
        MedicalSounds.register();
        // Registers happen as a side effect of the static initializers above.
    }
}
