package net.cumba.cdisc.metadata.store.standards;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.function.Supplier;
import net.cumba.cdisc.metadata.store.standards.Provenance.Source;
import net.cumba.cdisc.metadata.store.standards.Provenance.Tier;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * The class ladder's one composition body ({@link DatasetClassLadder}) on the store and the
 * non-store paths, and the {@code AP--} inheritance step ({@link AssociatedPersons}).
 */
class DatasetClassLadderTest
{

    private static StoreStandardsView view()
    {
        return new StoreStandardsView("sdtmig", "3-4", StoreStandardsViewTest.ig(true),
                StoreStandardsViewTest.model(), List.of(), null, null, null);
    }


    /** The ladder over a Define-XML / study tier 1 and fixed family and columns. */
    private static Answer<Optional<String>> classOf(@Nullable String aTier1,
            @Nullable String aFamily, String aDomain, Set<String> aColumns,
            @Nullable StandardsView aView)
    {
        return DatasetClassLadder.classOf(aTier1, Source.DECLARED, () -> aFamily, aDomain,
                () -> aColumns, aView);
    }


    @Test
    void theTiersAnswerInOrder()
    {
        assertEquals(Answer.of("FROM DEFINE", Provenance.of(Tier.STUDY_LIBRARY, Source.DECLARED)),
                classOf("FROM DEFINE", "sdtm", "AE", Set.of(), view()), "tier 1 wins");
        assertEquals(Tier.PRODUCT, classOf("", "sdtm", "AE", Set.of(), view()).provenance().tier(),
                "an empty declared class is no answer");
        String mapped = DomainClassMap.getInstance().classFor("sdtm", "DM");
        assertEquals(Answer.of(mapped, Provenance.of(Tier.BUILT_IN_MAP, Source.BUILT_IN)),
                classOf(null, "sdtm", "DM", Set.of(), null), "no store: the curated map");
        assertEquals(Answer.of("EVENTS", Provenance.of(Tier.SNIFFED, Source.HEAD)),
                classOf(null, "sdtm", "XX", Set.of("DOMAIN", "XXTERM"), view()));
        assertEquals(
                Answer.of(DatasetClassLadder.CLASS_ADAM_OTHER,
                        Provenance.of(Tier.ADAM_OTHER, Source.HEAD)),
                classOf(null, "adam", "ADXYZ", Set.of("USUBJID"), null));
        assertEquals(Answer.none(), classOf(null, "adam", "ADXYZ", Set.of("PARAMCD", "AVAL"), null),
                "a BDS indicator is no structure-less dataset");
        assertEquals(Answer.none(), classOf(null, "sdtm", "XX", Set.of("XXFOO"), view()));
    }


    /**
     * Tier 1's source is the caller's: {@code STORE} when the library declaring the class is the
     * store's IG view, {@code DECLARED} on the Define-XML / study path (review R1 L1).
     */
    @Test
    void tierOneCarriesTheSourceTheCallerNames()
    {
        assertEquals(Answer.of("EVENTS", Provenance.of(Tier.STUDY_LIBRARY, Source.STORE)),
                DatasetClassLadder.classOf("EVENTS", Source.STORE, () -> "sdtm", "AE", Set::of,
                        view()));
        assertEquals(Answer.of("EVENTS", Provenance.of(Tier.STUDY_LIBRARY, Source.DECLARED)),
                DatasetClassLadder.classOf("EVENTS", Source.DECLARED, () -> "sdtm", "AE", Set::of,
                        null));
    }


    /**
     * Tier 2.5 (the curated map) answers before tier 3 (the sniffer) when both would: a mapped
     * domain whose head carries a sniffable topic variable keeps the map's class.
     */
    @Test
    void theCuratedMapAnswersBeforeTheSnifferWhenBothWould()
    {
        Set<String> columns = Set.of("DOMAIN", "DMTERM");
        String sniffed = CustomDomainClassDetector.detectClass(columns, "DM");
        String mapped = DomainClassMap.getInstance().classFor("sdtm", "DM");
        assertEquals("EVENTS", sniffed, "the sniffer alone would answer");
        assertTrue(mapped != null && !mapped.equals(sniffed), "the map answers differently");
        assertEquals(Answer.of(mapped, Provenance.of(Tier.BUILT_IN_MAP, Source.BUILT_IN)),
                classOf(null, "sdtm", "DM", columns, null));
    }


    /** The family and the columns are read only by the tiers that need them, at most once. */
    @Test
    void theFamilyAndTheColumnsAreReadOnlyWhenAnEarlierTierMisses()
    {
        AtomicInteger familyReads = new AtomicInteger();
        AtomicInteger columnReads = new AtomicInteger();
        Supplier<@Nullable String> family = () ->
        {
            familyReads.incrementAndGet();
            return "adam";
        };
        Supplier<Set<String>> columns = () ->
        {
            columnReads.incrementAndGet();
            return Set.of("USUBJID");
        };
        DatasetClassLadder.classOf("X", Source.DECLARED, family, "ADXYZ", columns, view());
        DatasetClassLadder.classOf(null, Source.DECLARED, family, "AE", columns, view());
        assertEquals(0, familyReads.get(), "tier 1 and tier 2 read neither");
        assertEquals(0, columnReads.get());
        DatasetClassLadder.classOf(null, Source.DECLARED, () ->
        {
            familyReads.incrementAndGet();
            return "sdtm";
        }, "DM", columns, null);
        assertEquals(1, familyReads.get(), "tier 2.5 reads the family");
        assertEquals(0, columnReads.get(), "and answers before the columns are built");
        assertEquals(DatasetClassLadder.CLASS_ADAM_OTHER,
                DatasetClassLadder.classOf(null, Source.DECLARED, family, "ADXYZ", columns, null)
                        .value().orElseThrow());
        assertEquals(2, familyReads.get(), "read once per call");
        assertEquals(1, columnReads.get(), "the sniffer and the ADaM OTHER gate share one read");
    }


    @Test
    void theFamilyIsTheStandardsPrefix()
    {
        assertEquals("send", DatasetClassLadder.familyOf("SENDIG-DART"));
        assertEquals("sdtm", DatasetClassLadder.familyOf("sdtmig"));
        assertEquals("adam", DatasetClassLadder.familyOf("ADaMIG"));
        assertNull(DatasetClassLadder.familyOf("cdash"));
        assertNull(DatasetClassLadder.familyOf(null));
    }


    @Test
    void theApPredicateNeedsApidDomainAndAnApDomainOfFourCharacters()
    {
        assertTrue(AssociatedPersons
                .isAssociatedPersons(new HeadFacts("APLB", "APLB", List.of("apid", "Domain"))));
        assertEquals("lb", AssociatedPersons
                .parentDomainOf(new HeadFacts("aplb", null, List.of("APID", "DOMAIN"))));
        assertFalse(AssociatedPersons.isAssociatedPersons(
                new HeadFacts("APLB", "APLB", List.of("APID"))), "no DOMAIN column");
        assertFalse(AssociatedPersons
                .isAssociatedPersons(new HeadFacts("APX", "APX", List.of("APID", "DOMAIN"))));
        assertFalse(AssociatedPersons
                .isAssociatedPersons(new HeadFacts("LBAP", "LBAP", List.of("APID", "DOMAIN"))));
        assertFalse(AssociatedPersons
                .isAssociatedPersons(new HeadFacts(null, "APLB", List.of("APID", "DOMAIN"))));
        assertFalse(
                AssociatedPersons.isAssociatedPersons(
                        new HeadFacts("APLB", "APLB", List.of("apid", "DOMAIN"), true)),
                "a case-sensitive head");
        assertNull(AssociatedPersons.parentDomainOf(new HeadFacts("AE", "AE", List.of("DOMAIN"))));
    }


    @Test
    void anApDatasetInheritsItsParentsClassOneLevelDeep()
    {
        HeadFacts aplb = new HeadFacts("APLB", "APLB", List.of("STUDYID", "DOMAIN", "APID"));
        HeadFacts lb = new HeadFacts("LB", "LB", List.of("DOMAIN", "LBTESTCD"));
        HeadFacts apap = new HeadFacts("APAPXX", "APAPXX", List.of("DOMAIN", "APID"));
        HeadFacts apxx = new HeadFacts("APXX", "APXX", List.of("DOMAIN", "APID"));
        Map<String, HeadFacts> study = Map.of("LB", lb, "APXX", apxx);
        List<String> asked = new ArrayList<>();
        Function<HeadFacts, @Nullable String> ladder = h ->
        {
            asked.add(h.memberName());
            return "LB".equals(h.cdiscDomain()) ? "FINDINGS" : null;
        };
        Function<String, @Nullable HeadFacts> parent = study::get;
        // HEAD reads "inherited via the head": the parent's own tier is not carried
        assertEquals(Answer.of("FINDINGS", Provenance.of(Tier.AP_PARENT, Source.HEAD)),
                AssociatedPersons.inheritClass(aplb, ladder, parent));
        assertEquals(List.of("APLB", "LB"), asked);
        assertEquals(new Answer<>(Optional.of("FINDINGS"), null),
                AssociatedPersons.inheritClass(lb, ladder, parent),
                "the caller's own answer passes through, its tier the caller's");
        assertEquals(Answer.none(), AssociatedPersons.inheritClass(apap, ladder, parent),
                "single level: the parent APXX is classified by the ladder alone");
        assertEquals(Answer.none(),
                AssociatedPersons.inheritClass(
                        new HeadFacts("APQQ", "APQQ", List.of("DOMAIN", "APID")), ladder, parent),
                "no parent in the study");
    }


    @Test
    void theValueTypesGuardTheirContract()
    {
        assertThrows(NullPointerException.class, () -> new Provenance(null, Source.STORE, null));
        assertThrows(NullPointerException.class, () -> new Answer<>(null, null));
        HeadFacts head = new HeadFacts("AE", "AE", new ArrayList<>(List.of("AETERM")));
        assertThrows(UnsupportedOperationException.class, () -> head.columns().add("X"));
        assertTrue(head.hasColumn("aeterm"));
        assertFalse(new HeadFacts("AE", "AE", List.of("AETERM"), true).hasColumn("aeterm"));
        StandardsRequest sdtm = StandardsRequest.sdtm("sdtmig", "3-4", List.of("ct"));
        assertEquals(StandardsRequest.Family.SDTM, sdtm.family());
        assertEquals(List.of(), sdtm.declaredProducts());
        StandardsRequest adam = StandardsRequest.adam("adamig", "1-3", List.of("p"), List.of("a"),
                List.of("s"));
        assertEquals(StandardsRequest.Family.ADAM, adam.family());
        assertEquals(List.of("s"), adam.sdtmCtPackageIds());
        assertEquals(List.of(), adam.ctPackageIds());
        assertEquals(Optional.empty(), Answer.<String> none().value());
    }
}
