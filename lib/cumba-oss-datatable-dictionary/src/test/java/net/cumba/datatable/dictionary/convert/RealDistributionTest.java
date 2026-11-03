package net.cumba.datatable.dictionary.convert;

// OSS-IDENTITY datatable-dictionary: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Supplier;
import java.util.stream.Stream;
import net.cumba.datatable.dictionary.house.HouseFormatValidator;
import net.cumba.datatable.dictionary.house.ValueMapDictionary;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * ⭐ The external oracle of the converters' input checks (PLAN-whodrug-format-guard-and-c3 T3, P8):
 * every fixture in this module is synthetic, written to the same layout the converter assumes, so
 * only a <b>real</b> distribution can show that the per-line checks accept what the vendor ships
 * and that the conversion yields a plausible dictionary. Opt-in: a type runs only when
 * {@code -Dcumba.dictionary.raw.<type>=<directory>} names an unpacked distribution, otherwise it is
 * skipped by an assumption whose message names the property. Never commit licensed bytes — point
 * the property at a directory outside the repository.
 */
class RealDistributionTest
{

    static Stream<Arguments> types()
    {
        return Stream.of(
                Arguments.of("whodrug", (Supplier<DictionaryConverter>) WhoDrugConverter::new,
                        "/levels/PT", 1_000, "PARACETAMOL"),
                Arguments.of("meddra", (Supplier<DictionaryConverter>) MedDraConverter::new,
                        "/levels/PT", 10_000, "Headache"),
                Arguments.of("snomed", (Supplier<DictionaryConverter>) SnomedConverter::new,
                        "/levels/SNOMEDCD", 1_000, "25064002"),
                Arguments.of("loinc", (Supplier<DictionaryConverter>) LoincConverter::new,
                        "/levels/LOINC", 50_000, "2345-7"),
                Arguments.of("unii", (Supplier<DictionaryConverter>) UniiConverter::new,
                        "/levels/UNII", 100_000, "R16CO5Y76E"),
                Arguments.of("medrt", (Supplier<DictionaryConverter>) MedRtConverter::new,
                        "/levels/MEDRTCD", 1_000, "N0000000160"),
                Arguments.of("neoplasm", (Supplier<DictionaryConverter>) NeoplasmConverter::new,
                        "/attributes/neoplasm", 100, "ADENOMA, BENIGN"),
                Arguments.of("hgnc", (Supplier<DictionaryConverter>) HgncConverter::new,
                        "/levels/HGNC", 20_000, "ERBB2"));
    }


    @ParameterizedTest(name = "{0}")
    @MethodSource("types")
    void aRealDistributionConvertsAndValidates(String aType,
            Supplier<DictionaryConverter> aConverter, String aLevel, int aFloor, String aSentinel)
        throws IOException
    {
        String property = "cumba.dictionary.raw." + aType;
        String dir = System.getProperty(property);
        assumeTrue(dir != null && !dir.isBlank(),
                "no real " + aType + " distribution: set -D" + property + "=<directory>");
        Path raw = Path.of(dir);
        assertTrue(Files.isDirectory(raw), property + " is no directory: " + raw);

        DictionaryConverter converter = aConverter.get();
        assertEquals(aType, converter.type());
        String version = converter.versionOf(raw);
        ObjectNode doc = converter.convert(raw);
        doc.put("type", aType); // the installer stamps it
        assertEquals(List.of(), HouseFormatValidator.validate(aType, doc),
                "house format of " + raw);

        JsonNode level = doc.at(aLevel);
        assertTrue(level.size() > aFloor, aType + " " + version + ": " + aLevel + " holds "
                + level.size() + " terms, floor " + aFloor);
        // a level is keyed by the folded term, an attribute map by the verbatim one
        String key = aLevel.startsWith("/levels/") ? ValueMapDictionary.fold(aSentinel) : aSentinel;
        assertTrue(level.has(key), aType + " " + version + ": " + aLevel + " lacks " + aSentinel);
    }
}
