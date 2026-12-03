package net.cumba.cdisc.metadata.store.standards;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;
import net.cumba.cdisc.metadata.store.standards.LibraryTemplates.Candidates;
import net.cumba.cdisc.metadata.store.standards.LibraryTemplates.DomainClass;
import net.cumba.cdisc.metadata.store.standards.LibraryTemplates.Entry;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * {@code PLAN-engine-gap-occds-domain-templates} (EG-CG-AR8-4) — the domain-template tier of the
 * one template leg: a published {@code --<rest>} name (ADaMIG-OCCDS 1.0 / 1.1, the TIG's OCCDS leg)
 * matches the dataset column that spells the {@code --} out to a two-letter domain code {@code DD}
 * ({@code AESEV}) iff {@code DD} is one of the dataset's source domains the caller derived from its
 * occurrence columns (OT-D1, ADaMIG-OCCDS 1.1 §3) and the caller's class predicate admits the
 * template for that domain (OT-D6). A hit serves the template's name, type, core and codelist
 * family — never its generic label (OT-D13).
 *
 * <p>
 * Entries are shaped as the store publishes them for OCCDS 1.1 ({@code --SEV}: {@code [AESEV,
 * SEVRS]}, label {@code Severity/Intensity}, description {@code XX.--SEV}). Every test builds its
 * own {@link Candidates}: a shared instance would answer from the memo of an earlier read.
 * </p>
 */
class LibraryTemplatesDomainTemplateTest
{

    private static final String LT = LibraryTemplates.LABEL_TEMPLATE_KEY;

    private static final String EVENTS = "EVENTS";

    private static final String INTERVENTIONS = "INTERVENTIONS";

    /**
     * The BD4 (a) rule as the engine's {@code AdamSourceDomain.topicTemplateApplies} states it:
     * {@code --TERM} is Events' topic, {@code --TRT} Interventions'; a domain with no class takes
     * both. A test copy — the store knows no observation class, the caller passes the predicate.
     */
    private static boolean topic(String aTemplate, @Nullable String aClass)
    {
        if (aClass == null)
        {
            return true;
        }
        if ("--TERM".equalsIgnoreCase(aTemplate))
        {
            return !INTERVENTIONS.equals(aClass);
        }
        return !"--TRT".equalsIgnoreCase(aTemplate) || !EVENTS.equals(aClass);
    }

    /**
     * One predicate instance for every read: the memo compares it by identity, as the engine's one
     * stable {@code TOPIC_TEMPLATE_APPLIES} is.
     */
    private static final BiPredicate<String, @Nullable String> TOPIC = LibraryTemplatesDomainTemplateTest::topic;

    private static Entry sev(String aCore, String aLabel)
    {
        Map<String, String> a = new LinkedHashMap<>();
        a.put("label", aLabel);
        a.put("ordinal", "2");
        a.put("core", aCore);
        a.put("simpleDatatype", "Char");
        a.put("description", "XX.--SEV");
        a.put("codelist", "AESEV");
        a.put("ccode", "C66769");
        a.put("codelist_coded_values", "[\"MILD\",\"MODERATE\",\"SEVERE\"]");
        a.put("codelist_extensible", "true");
        return new Entry("--SEV", a);
    }


    private static Entry plain(String aName, String aLabel, String aType)
    {
        return new Entry(aName, Map.of("label", aLabel, "simpleDatatype", aType, "core", "Perm"));
    }


    private static Set<DomainClass> ae()
    {
        return Set.of(new DomainClass("AE", EVENTS));
    }


    private static Map<String, String> read(String aColumn, Candidates aCandidates,
            Set<DomainClass> aDomains)
    {
        return LibraryTemplates.resolve(aColumn, aCandidates, aDomains, TOPIC);
    }


    private static Candidates own(List<Entry> aEntries)
    {
        return new Candidates(aEntries, List.of(), List.of());
    }


    /**
     * L1 — the gap: {@code AESEV} of a dataset whose occurrence columns name {@code AE} resolves to
     * OCCDS 1.1's {@code --SEV}, the template's name, type, core and codelist family; no label, no
     * label template, no generic description (OT-D13: the IG says to replace "--", "XX" and the
     * generic label with the SDTM's, ADaMIG-OCCDS 1.1 §3).
     */
    @Test
    void l1_aDomainTemplateResolvesTheColumnOfAnEvidencedDomainWithoutItsGenericLabel()
    {
        Candidates c = own(List.of(sev("Perm", "Severity/Intensity")));
        Map<String, String> r = read("AESEV", c, ae());
        Map<String, String> expected = new LinkedHashMap<>();
        expected.put("name", "--SEV");
        expected.put("simpleDatatype", "Char");
        expected.put("core", "Perm");
        expected.put("codelist", "AESEV");
        expected.put("ccode", "C66769");
        expected.put("codelist_coded_values", "[\"MILD\",\"MODERATE\",\"SEVERE\"]");
        expected.put("codelist_extensible", "true");
        assertEquals(expected, r, "name = the template (D2), type, core, codelist family only");
        assertFalse(r.containsKey("label"), "OT-D13: no generic label");
        assertFalse(r.containsKey(LT), "OT-D13: no label template");
        assertEquals(Map.of(), LibraryTemplates.resolve("AESEV", own(List.of(sev("Perm", "x")))),
                "the two-argument read keeps no domain, so it never expands a -- name");
        assertFalse(r.containsKey("codelist_members"), "a single-codelist template has none");
        // the column's own letter case does not matter (register CIT §1)
        assertEquals("--SEV", read("aesev", own(List.of(sev("Perm", "x"))), ae()).get("name"));
    }


    /**
     * PLAN-bugfix-ct-finding-multi-codelist-names (P59's {@code --SEV} over
     * {@code [AESEV, SEVRS]}): a domain-template hit carries {@code codelist_members}, the
     * codelists a finding names, with the rest of the codelist family.
     */
    @Test
    void aDomainTemplateHitCarriesTheCodelistMembers()
    {
        Entry multi = sev("Perm", "Severity/Intensity");
        Map<String, String> a = new LinkedHashMap<>(multi.attributes());
        a.put("codelist_members", "[\"AESEV\",\"SEVRS\"]");
        Map<String, String> r = read("AESEV", own(List.of(new Entry("--SEV", a))), ae());
        assertEquals("[\"AESEV\",\"SEVRS\"]", r.get("codelist_members"));
        assertEquals("AESEV", r.get("codelist"), "the scalar key stays the first member (MC-D7)");
    }


    /** L2 — OT-D5: no evidence domain, no domain template; the read answers as before (control). */
    @Test
    void l2_noEvidenceDomainNoMatch()
    {
        assertEquals(Map.of(), read("AESEV", own(List.of(sev("Perm", "x"))), Set.of()));
    }


    /**
     * L3 — OT-D1: the prefix must be one of the dataset's domains — a copied {@code AESEV} on a CM
     * dataset is no occurrence qualifier of it.
     */
    @Test
    void l3_aPrefixThatIsNoEvidenceDomainDoesNotMatch()
    {
        Candidates c = own(List.of(sev("Perm", "x")));
        assertEquals(Map.of(), read("AESEV", c, Set.of(new DomainClass("CM", INTERVENTIONS))));
        assertEquals(Map.of(), read("MHSEV", c, ae()), "a copied MHSEV beside AE's evidence");
    }


    /**
     * L4 — OT-D4: a multi-domain dataset matches the template for any of its domains, each column
     * by its own prefix; the length is the template's (a longer or shorter column is no match).
     */
    @Test
    void l4_everyDomainOfAMultiDomainDatasetMatches()
    {
        Candidates c = own(List.of(sev("Perm", "x")));
        Set<DomainClass> both = Set.of(new DomainClass("AE", EVENTS),
                new DomainClass("MH", EVENTS));
        assertEquals("--SEV", read("AESEV", c, both).get("name"));
        assertEquals("--SEV", read("MHSEV", c, both).get("name"));
        assertEquals(Map.of(), read("AAESEV", c, both), "two plus the rest, exactly");
        assertEquals(Map.of(), read("AESEVN", c, both), "the rest must end the column");
        assertEquals(Map.of(), read("SEV", c, both));
    }


    /**
     * L5 — OT-D3: a literal keeps winning — in the same tier and in a weaker one (literals before
     * templates, tier by tier): OCCDS 1.0's literal {@code AESEV} is unchanged.
     */
    @Test
    void l5_aLiteralWinsOverADomainTemplate()
    {
        Entry literal = plain("AESEV", "Severity/Intensity", "Char");
        assertEquals("AESEV",
                read("AESEV", own(List.of(sev("Perm", "x"), literal)), ae()).get("name"));
        Candidates chain = Candidates.ofTiers(List.of(List.of(sev("Req", "x")), List.of(literal)),
                List.of(), List.of());
        assertEquals("AESEV", read("AESEV", chain, ae()).get("name"),
                "a base literal governs a subclass template: literals first, all tiers");
    }


    /** L6 — the template tier is judged tier by tier: the subclass's {@code --SEV} governs. */
    @Test
    void l6_theSubclassTiersDomainTemplateGovernsTheBase()
    {
        Candidates chain = Candidates.ofTiers(List.of(List.of(sev("Cond", "Severity/Intensity")),
                List.of(sev("Perm", "Severity or Intensity"))), List.of(), List.of());
        assertEquals("Cond", read("AESEV", chain, ae()).get("core"));
    }


    /**
     * L7 — ambiguity is one tier's (T2 review H1's rule): two {@code --SEV} rows of different
     * labels in one tier, or an index template and a domain template matching the same column,
     * answer nothing — the read stops and does not fall through to a weaker tier.
     */
    @Test
    void l7_anAmbiguousTierAnswersNothing()
    {
        assertEquals(Map.of(), read("AESEV",
                own(List.of(sev("Perm", "Severity"), sev("Perm", "Intensity"))), ae()));
        assertEquals("--SEV",
                read("AESEV", own(List.of(sev("Perm", "Severity"), sev("Perm", " Severity "))),
                        ae()).get("name"),
                "labels that agree with whitespace collapsed are one row");
        Candidates both = own(
                List.of(plain("AExxFL", "Flag xx", "Char"), plain("--01FL", "Flag 01", "Char")));
        assertEquals(Map.of(), read("AE01FL", both, ae()),
                "an index template and a domain template matching one column");
        Candidates fallThrough = Candidates
                .ofTiers(List.of(List.of(sev("Perm", "Severity"), sev("Perm", "Intensity")),
                        List.of(sev("Req", "Severity"))), List.of(), List.of());
        assertEquals(Map.of(), read("AESEV", fallThrough, ae()), "no fall-through to the base");
    }


    /**
     * L8 / L8b — the memo is keyed by the column AND the (domain, class) pairs (OT-D8): one
     * {@link Candidates} serves every dataset of a structure set, so an answer for one dataset's
     * domains must never be served to another's.
     */
    @Test
    void l8_theMemoKeysOnTheDomainClassPairs()
    {
        Candidates c = own(List.of(sev("Perm", "x"), plain("--TERM", "Reported Term", "Char")));
        assertEquals("--SEV", read("AESEV", c, ae()).get("name"));
        assertEquals(Map.of(), read("AESEV", c, Set.of()), "L8: not served from the AE answer");
        assertEquals("--SEV", read("AESEV", c, ae()).get("name"));
        // L8b (MED-2): CMTERM of an Interventions CM (CMTRT) is not --TERM; of a CMSEQ-only CM
        // (no class) it is — same Candidates, same column, same domain code, another class
        assertEquals(Map.of(), read("CMTERM", c, Set.of(new DomainClass("CM", INTERVENTIONS))));
        assertEquals("--TERM", read("CMTERM", c, Set.of(new DomainClass("CM", null))).get("name"));
        assertEquals(Map.of(), read("CMTERM", c, Set.of(new DomainClass("CM", INTERVENTIONS))),
                "and back: each pair set answers its own");
    }


    /**
     * RV-P59T2a LOW-2 — the list form (the engine's per-table memo, sorted once): it answers as the
     * set form and shares its memo entry, so a read on the hot path neither sorts nor copies; a
     * list in another order answers the same (memoised apart), and an empty list is the no-evidence
     * read (OT-D5).
     */
    @Test
    void theSortedListFormAnswersAsTheSetFormFromOneMemoEntry()
    {
        Candidates c = own(List.of(sev("Perm", "x")));
        DomainClass ae = new DomainClass("AE", EVENTS);
        DomainClass mh = new DomainClass("MH", null);
        Map<String, String> bySet = read("MHSEV", c, Set.of(mh, ae));
        assertEquals("--SEV", bySet.get("name"));
        Map<String, String> byList = LibraryTemplates.resolve("MHSEV", c, List.of(ae, mh), TOPIC);
        assertSame(bySet, byList, "the sorted list is the set form's memo key: one entry");
        assertEquals(bySet, LibraryTemplates.resolve("MHSEV", c, List.of(mh, ae), TOPIC),
                "another order answers the same");
        assertEquals(Map.of(), LibraryTemplates.resolve("AESEV", c, List.<DomainClass> of(), TOPIC),
                "no domain: no expansion");
    }


    /** The class predicate is the caller's: {@code --TRT} is not an Events domain's (OT-D6). */
    @Test
    void theCallersClassPredicateDecidesTheTopicTemplates()
    {
        Candidates c = own(List.of(plain("--TRT", "Reported Name", "Char")));
        assertEquals(Map.of(), read("AETRT", c, ae()));
        assertEquals("--TRT",
                read("CMTRT", c, Set.of(new DomainClass("CM", INTERVENTIONS))).get("name"));
    }


    /** A domain code is compared upper-cased; a null or empty column answers nothing. */
    @Test
    void theDomainCodeIsUpperCasedAndAnEmptyColumnAnswersNothing()
    {
        Candidates c = own(List.of(sev("Perm", "x")));
        assertEquals("AE", new DomainClass("ae", EVENTS).domain());
        assertEquals("--SEV", read("AESEV", c, Set.of(new DomainClass("ae", EVENTS))).get("name"));
        assertEquals(Map.of(), read(null, c, ae()));
        assertEquals(Map.of(), read("", c, ae()));
        assertNull(read("AESEV", c, ae()).get("description"), "no generic description either");
    }


    /**
     * A {@code --} entry is no index template and no literal: the other tiers never answer for it,
     * so a domain-template hit is the only read whose {@code name} starts with {@code --} (the
     * engine's carry-over gate relies on that, OT-D14).
     */
    @Test
    void aDomainTemplateIsNeverALiteralOrIndexTemplateAnswer()
    {
        Candidates c = new Candidates(List.of(sev("Perm", "x")), List.of(sev("Perm", "x")),
                List.of());
        assertEquals(Map.of(), LibraryTemplates.resolve("--SEV", c),
                "the published spelling is no column (no literal hit for a -- name)");
        assertEquals(Map.of(), LibraryTemplates.resolve("XXSEV", c));
    }
}
