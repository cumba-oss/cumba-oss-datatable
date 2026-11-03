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
import java.util.function.Function;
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


    @Test
    void theTiersAnswerInOrder()
    {
        assertEquals(Answer.of("FROM DEFINE", Provenance.of(Tier.STUDY_LIBRARY, Source.DECLARED)),
                DatasetClassLadder.classOf("FROM DEFINE", "sdtm", "AE", Set.of(), view()),
                "tier 1 wins");
        assertEquals(Tier.PRODUCT,
                DatasetClassLadder.classOf("", "sdtm", "AE", Set.of(), view()).provenance().tier(),
                "an empty declared class is no answer");
        String mapped = DomainClassMap.getInstance().classFor("sdtm", "DM");
        assertEquals(Answer.of(mapped, Provenance.of(Tier.BUILT_IN_MAP, Source.BUILT_IN)),
                DatasetClassLadder.classOf(null, "sdtm", "DM", Set.of(), null),
                "no store: the curated map");
        assertEquals(Answer.of("EVENTS", Provenance.of(Tier.SNIFFED, Source.HEAD)),
                DatasetClassLadder.classOf(null, "sdtm", "XX", Set.of("DOMAIN", "XXTERM"), view()));
        assertEquals(
                Answer.of(DatasetClassLadder.CLASS_ADAM_OTHER,
                        Provenance.of(Tier.ADAM_OTHER, Source.HEAD)),
                DatasetClassLadder.classOf(null, "adam", "ADXYZ", Set.of("USUBJID"), null));
        assertEquals(Answer.none(),
                DatasetClassLadder.classOf(null, "adam", "ADXYZ", Set.of("PARAMCD", "AVAL"), null),
                "a BDS indicator is no structure-less dataset");
        assertEquals(Answer.none(),
                DatasetClassLadder.classOf(null, "sdtm", "XX", Set.of("XXFOO"), view()));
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
