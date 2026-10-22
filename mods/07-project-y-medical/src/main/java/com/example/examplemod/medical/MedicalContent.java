package com.example.examplemod.medical;

import com.example.examplemod.ExampleMod;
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
    public static final RegistryObject<MedicalItem> BYSTRIN =
            ExampleMod.ITEMS.register("bystrin", BystrinItem::new);
    public static final RegistryObject<MedicalItem> CAFFEINE_TABLETS =
            ExampleMod.ITEMS.register("caffeine_tablets", CaffeineTabletsItem::new);

    private MedicalContent() {
    }

    /** Called from {@link ExampleMod} before the shared item register is attached to the mod bus. */
    public static void register() {
        MedicalSounds.register();
        // Registers happen as a side effect of the static initializers above.
    }
}
