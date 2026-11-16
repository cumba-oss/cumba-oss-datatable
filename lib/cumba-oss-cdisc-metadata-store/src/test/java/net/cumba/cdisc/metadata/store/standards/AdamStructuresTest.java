package net.cumba.cdisc.metadata.store.standards;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import net.cumba.cdisc.metadata.store.StoredDataStructure;
import org.junit.jupiter.api.Test;

/**
 * {@link AdamStructures}' two override tables, read by product key and structure name (case and
 * surrounding blanks ignored), and {@link AdamStructures#canonicalStructureToken(String)} for a
 * class it cannot map.
 */
class AdamStructuresTest
{

    private static StoredDataStructure structure(String aName, String aClassName, String aSubClass)
    {
        return new StoredDataStructure(aName, null, null, aClassName, aSubClass, List.of(), null);
    }


    /**
     * ADAE publishes no subClass, yet it is the ADVERSE EVENT specialisation; a structure the table
     * does not list keeps its published subClass.
     */
    @Test
    void theSubclassOverrideNamesAStructureThatPublishesNone()
    {
        assertEquals(AdamSubclassDetector.ADVERSE_EVENT, AdamStructures
                .subClassOf(" Standards/ADaM/adam-adae-1-0 ", structure(" adae ", null, null)));
        assertNull(AdamStructures.subClassOf("standards/adam/adamig-1-3",
                structure("ADSL", "SUBJECT LEVEL ANALYSIS DATASET", null)));
    }


    /** BDS for TTE publishes no class, yet it is a Basic Data Structure. */
    @Test
    void theStructureOverrideNamesAStructureThatPublishesNoClass()
    {
        assertEquals(AdamDataStructureDetector.BDS, AdamStructures.structureTokenOf(
                "standards/adam/adam-tte-1-0", structure("BDS for TTE", null, null)));
    }


    @Test
    void aMissingBlankOrUnknownClassMapsToNoToken()
    {
        assertNull(AdamStructures.canonicalStructureToken(null));
        assertNull(AdamStructures.canonicalStructureToken("  "));
        assertNull(AdamStructures.canonicalStructureToken("NOT AN ADAM CLASS"));
    }


    /**
     * Unknown columns carry no device identifier: an ADDL named dataset is the device-level
     * analysis dataset only with {@code SPDEVID} among its columns.
     */
    @Test
    void unknownColumnsNeverMakeTheDeviceLevelDataset()
    {
        assertNotEquals(AdamDataStructureDetector.DEVICE_LEVEL_ANALYSIS_DATASET,
                AdamDataStructureDetector.detectSpecific("ADDL", null));
        assertEquals(AdamDataStructureDetector.DEVICE_LEVEL_ANALYSIS_DATASET,
                AdamDataStructureDetector.detectSpecific("ADDL", List.of("STUDYID", "SPDEVID")));
    }
}
