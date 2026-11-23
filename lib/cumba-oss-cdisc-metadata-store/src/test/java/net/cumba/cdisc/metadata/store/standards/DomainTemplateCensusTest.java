package net.cumba.cdisc.metadata.store.standards;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import net.cumba.cdisc.metadata.store.MetadataStore;
import net.cumba.cdisc.metadata.store.RealCorpusLocator;
import net.cumba.cdisc.metadata.store.StoredDataStructure;
import net.cumba.cdisc.metadata.store.StoredProduct;
import net.cumba.cdisc.metadata.store.StoredVariable;
import net.cumba.cdisc.metadata.store.StoredVariableSet;
import net.cumba.cdisc.metadata.store.pickle.LocalPickleSource;
import net.cumba.cdisc.metadata.store.seed.PickleStoreSeeder;
import net.cumba.cdisc.metadata.store.seed.StoreSeedOptions;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@code PLAN-engine-gap-occds-domain-templates} OT-D15 — the population the domain-template tier
 * of {@link LibraryTemplates} expands. The tier spells a published {@code --<rest>} name out to a
 * dataset's evidenced domain prefix, which is right only where ADaMIG publishes {@code --} for the
 * occurrence variables of an SDTM domain: the OCCDS structures (ADaMIG-OCCDS 1.0 / 1.1, their AE
 * subclass, the TIG's OCCDS leg). A {@code --} row a future product publishes in a BDS or ADSL
 * structure would start expanding silently on a BDS dataset that carries a copied {@code AESEQ};
 * this census goes red instead, naming the structure. It also pins that no {@code --} name carries
 * an index marker (the tier compares the rest literally) and that the population is not empty (a
 * census that finds nothing proves nothing).
 */
class DomainTemplateCensusTest
{

    /**
     * The structure classes the tier may expand in: OCCDS 1.0 spells it short, 1.1 and TIG long.
     */
    private static final Set<String> OCCURRENCE_CLASSES = Set.of("OCCDS",
            AdamDataStructureDetector.OCCDS);

    /**
     * The products that publish {@code --} names today (measured at P59 P0 against the pack store:
     * 23 / 37 + 31 / 37 names). A new one is welcome, but it is read here first.
     */
    private static final Set<String> PUBLISHERS = Set.of("standards/adam/adam-occds-1-0",
            "standards/adam/adam-occds-1-1", "standards/tig/1-0/adam");

    @TempDir
    Path temp;

    /**
     * The census over one product: one line per {@code --} name outside an occurrence structure or
     * carrying an index marker, naming product, structure and name.
     */
    static List<String> offenders(StoredProduct aProduct)
    {
        List<String> out = new ArrayList<>();
        for (StoredDataStructure ds : aProduct.dataStructures())
        {
            for (String name : domainTemplateNames(ds))
            {
                if (!OCCURRENCE_CLASSES.contains(upper(ds.className())))
                {
                    out.add(aProduct.key() + " / " + ds.name() + " (" + ds.className()
                            + ") publishes " + name
                            + ": a -- name outside an occurrence structure");
                }
                if (WildcardPattern.indexTemplate(name.substring(2)) != null)
                {
                    out.add(aProduct.key() + " / " + ds.name() + " publishes " + name
                            + ": an index marker after --");
                }
            }
        }
        return out;
    }


    private static List<String> domainTemplateNames(StoredDataStructure aStructure)
    {
        List<String> out = new ArrayList<>();
        for (StoredVariableSet set : aStructure.variableSets())
        {
            for (StoredVariable v : set.variables())
            {
                if (v.name() != null && v.name().startsWith("--"))
                {
                    out.add(v.name());
                }
            }
        }
        return out;
    }


    private static String upper(@Nullable String aValue)
    {
        return aValue == null ? "" : aValue.toUpperCase(Locale.ROOT);
    }


    @Test
    void everyPublishedDomainTemplateLivesInAnOccurrenceStructure() throws IOException
    {
        assumeTrue(RealCorpusLocator.locate().isPresent(), RealCorpusLocator.ABSENT_MESSAGE);
        Path corpus = RealCorpusLocator.locate().orElseThrow();
        Path pickles = Files.createDirectories(temp.resolve("pickles"));
        for (String file : List.of("standards_details.pkl", "standards_models.pkl"))
        {
            Files.copy(corpus.resolve(file), pickles.resolve(file));
        }
        Path file = temp.resolve("store.zip");
        new PickleStoreSeeder(new LocalPickleSource(pickles)).seed(StoreSeedOptions.of(file));
        List<String> offenders = new ArrayList<>();
        Set<String> publishers = new TreeSet<>();
        int names = 0;
        try (MetadataStore store = MetadataStore.open(file))
        {
            for (String key : store.productCatalogue())
            {
                StoredProduct product = store.product(key).orElseThrow();
                offenders.addAll(offenders(product));
                for (StoredDataStructure ds : product.dataStructures())
                {
                    int n = domainTemplateNames(ds).size();
                    names += n;
                    if (n > 0)
                    {
                        publishers.add(key);
                    }
                }
            }
        }
        assertEquals(List.of(), offenders);
        assertEquals(new TreeSet<>(PUBLISHERS), publishers,
                "the products publishing -- names (population check: an empty census is red)");
        assertTrue(names >= 100, "the -- population (128 at P59 P0): " + names);
    }


    /**
     * The planted control: a BDS {@code --SEV} row and an index-marked {@code --} name are named.
     */
    @Test
    void aDomainTemplateOutsideAnOccurrenceStructureIsNamed()
    {
        StoredVariable sev = new StoredVariable("--SEV", "Severity/Intensity", "1", "Perm", null,
                "Char", null, null, null, null, null, null, null, null, null, null, null);
        StoredVariable marked = new StoredVariable("--TESTy", "Test y", "2", "Perm", null, "Char",
                null, null, null, null, null, null, null, null, null, null, null);
        StoredProduct product = StoredProduct.builder().key("standards/adam/adamig-9-9")
                .name("planted").version("9-9")
                .dataStructures(
                        List.of(new StoredDataStructure("BDS", "Basic Data Structure", "1",
                                AdamDataStructureDetector.BDS, null,
                                List.of(new StoredVariableSet("Set", "Set", "1", List.of(sev),
                                        null)),
                                null),
                                new StoredDataStructure("OCCDS", "Occurrence Data Structure", "2",
                                        AdamDataStructureDetector.OCCDS, null,
                                        List.of(new StoredVariableSet("Set", "Set", "1",
                                                List.of(sev, marked), null)),
                                        null)))
                .build();
        assertEquals(List.of(
                "standards/adam/adamig-9-9 / BDS (" + AdamDataStructureDetector.BDS
                        + ") publishes --SEV: a -- name outside an occurrence structure",
                "standards/adam/adamig-9-9 / OCCDS publishes --TESTy: an index marker after --"),
                offenders(product));
    }
}
