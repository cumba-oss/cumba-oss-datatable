package net.cumba.cdisc.metadata.store;

import java.util.Comparator;
import java.util.List;

/**
 * Synthetic, fully deterministic store content for the P1 format tests. Deliberately NOT read from
 * the pickle cache or any real seed source — coupling the format tests to a seeder input would make
 * the format untestable on its own (seeding is P2).
 *
 * <p>
 * The content exercises the format's load-bearing corners: shared terms across packages (term
 * dedup), an identical codelist in two packages (codelist-version dedup), a codelist differing by
 * one term (near-duplicate versions), {@code null} vs empty synonym lists, unicode, all three
 * product shapes (IG / model / ADaM), multi-valued variable codelist refs, and a published CT
 * package the store does not hold.
 * </p>
 */
public final class MetadataStoreFixtures
{

    public static final String IG_KEY = "standards/sdtmig/3-4";

    public static final String MODEL_KEY = "models/sdtm/2-0";

    public static final String ADAM_KEY = "standards/adam/adamig-1-3";

    public static final String PKG_SDTM_1 = "sdtmct-2023-06-30";

    public static final String PKG_SDTM_2 = "sdtmct-2023-09-29";

    public static final String PKG_QSFT = "qs-ftct-2020-05-08";

    /** Published upstream but NOT held by the store — publishedCtPackages() must still list it. */
    public static final String PKG_PUBLISHED_ONLY = "sendct-2024-03-29";

    private MetadataStoreFixtures()
    {
    }


    /** A writer loaded with the full fixture content. */
    public static MetadataStoreWriter populatedWriter()
    {
        return new MetadataStoreWriter().addProduct(igProduct()).addProduct(modelProduct())
                .addProduct(adamProduct()).addCtPackage(sdtmPackage1()).addCtPackage(sdtmPackage2())
                .addCtPackage(qsftPackage()).publishedCtPackages(publishedCtPackages())
                .productCatalogue(productCatalogue())
                .addProvenance(new StoreProvenance("pickle", "v0.17.1", "2026-09-08T00:00:00Z"))
                .addProvenance(new StoreProvenance("web-api", "https://library.cdisc.org", ""));
    }


    /** Shared fixture: the published ct packages. */
    public static List<String> publishedCtPackages()
    {
        return List.of(PKG_SDTM_1, PKG_SDTM_2, PKG_QSFT, PKG_PUBLISHED_ONLY);
    }


    /** Shared fixture: the product catalogue. */
    public static List<String> productCatalogue()
    {
        return List.of(IG_KEY, ADAM_KEY);
    }


    /** Shared fixture: the ig product. */
    public static StoredProduct igProduct()
    {
        StoredVariable studyid = StoredVariable.builder().name("STUDYID").label("Study Identifier")
                .ordinal("1").core("Req").role("Identifier").simpleDatatype("Char")
                .description("Unique identifier for a study.").build();
        StoredVariable sex = StoredVariable.builder().name("SEX").label("Sex").ordinal("2")
                .core("Exp").role("Record Qualifier").simpleDatatype("Char")
                .codelistSubmissionValues(List.of("SEX")).codelistIds(List.of("C66731")).build();
        StoredVariable lbtestcd = StoredVariable.builder().name("LBTESTCD")
                .label("Lab Test or Examination Short Name").ordinal("3").core("Req").role("Topic")
                .simpleDatatype("Char").valueList(List.of("GLUC", "ALB"))
                .describedValueDomain("Lab test codes").codelistIds(List.of("C65047", "C67154"))
                .build();
        StoredDataset dm = new StoredDataset("DM", "Demographics", "1", "One record per subject",
                List.of(studyid, sex), null, null);
        StoredDataset lb = new StoredDataset("LB", "Laboratory Test Results", "2",
                "One record per lab test per subject", List.of(lbtestcd), null, null);
        return StoredProduct.builder().key(IG_KEY).name("SDTMIG v3.4")
                .label("Study Data Tabulation Model Implementation Guide").version("3-4")
                .modelHref("/mdr/sdtm/2-0")
                .classes(List.of(
                        new StoredClass("SpecialPurpose", "Special-Purpose", "1", List.of(),
                                List.of(dm), null, List.of(), List.of(), List.of()),
                        new StoredClass("Findings", "Findings", "2", List.of(), List.of(lb), null,
                                List.of(), List.of(), List.of())))
                .build();
    }


    /** Shared fixture: the model product. */
    public static StoredProduct modelProduct()
    {
        StoredVariable timing = StoredVariable.builder().name("--DTC")
                .label("Date/Time of Collection").ordinal("1").role("Timing")
                .roleDescription("Timing variable").simpleDatatype("Char")
                .definition("Collection date and time.").notes("ISO 8601.")
                .examples("2003-12-15; 2003-12-15T13:14").usageRestrictions("None")
                .variableCcode("C82515").build();
        StoredVariable domain = StoredVariable.builder().name("DOMAIN").label("Domain Abbreviation")
                .ordinal("2").role("Identifier").simpleDatatype("Char").build();
        return StoredProduct.builder().key(MODEL_KEY).name("SDTM v2.0")
                .label("Study Data Tabulation Model").version("2-0")
                .classes(List.of(new StoredClass("GeneralObservations", "General Observations", "1",
                        List.of(timing, domain), List.of(), null, List.of(), List.of(), List.of())))
                .datasets(List.of(new StoredDataset("DM", "Demographics", "1", null,
                        List.of(domain), null, null)))
                .build();
    }


    /** Shared fixture: the adam product. */
    public static StoredProduct adamProduct()
    {
        StoredVariable usubjid = StoredVariable.builder().name("USUBJID")
                .label("Unique Subject Identifier").ordinal("1").core("Req").simpleDatatype("Char")
                .build();
        return StoredProduct.builder().key(ADAM_KEY).name("ADaMIG v1.3")
                .label("Analysis Data Model Implementation Guide").version("1-3")
                .dataStructures(List.of(new StoredDataStructure("ADSL",
                        "Subject-Level Analysis Dataset", "1", "SUBJECT LEVEL ANALYSIS DATASET",
                        "ADSL SUBCLASS", List.of(new StoredVariableSet("Identifier",
                                "Identifier Variables", "1", List.of(usubjid), null)),
                        null)))
                .build();
    }

    // -- CT fixture terms; NO, U and NEW_TERM are shared between packages (dedup). ---------------


    /** Shared fixture: the term yes. */
    public static StoredTerm termYes()
    {
        return new StoredTerm("Y", "C49488", "Yes", "The affirmative response.", List.of("Yes"));
    }


    /** Same concept as {@link #termYes()} but a revised definition — must dedup as DISTINCT. */
    public static StoredTerm termYesRevised()
    {
        return new StoredTerm("Y", "C49488", "Yes", "The affirmative response (revised).",
                List.of("Yes"));
    }


    /** Shared fixture: the term no. */
    public static StoredTerm termNo()
    {
        return new StoredTerm("N", "C49487", "No", null, List.of());
    }


    /** Shared fixture: the term unknown. */
    public static StoredTerm termUnknown()
    {
        return new StoredTerm("U", "C17998", "Unknown", "Not known ≥ unbestimmt µg", null);
    }


    /** Shared fixture: the term new in second package. */
    public static StoredTerm termNewInSecondPackage()
    {
        return new StoredTerm("NA", "C48660", "Not Applicable", null, null);
    }


    /** Shared fixture: the codelist ny stable. */
    public static StoredCodelist codelistNyStable()
    {
        return new StoredCodelist("NY", "C66742", "No Yes Response", "No Yes Response",
                "A codelist of yes/no responses.", List.of("Yes No"), Boolean.FALSE,
                List.of(termNo(), termUnknown()));
    }


    /** Shared fixture: the codelist yes v 1. */
    public static StoredCodelist codelistYesV1()
    {
        return new StoredCodelist("YESONLY", "C99999", "Yes Only", "Yes Only", null, null,
                Boolean.TRUE, List.of(termYes()));
    }


    /** Shared fixture: the codelist yes v 2. */
    public static StoredCodelist codelistYesV2()
    {
        return new StoredCodelist("YESONLY", "C99999", "Yes Only", "Yes Only", null, null,
                Boolean.TRUE, List.of(termYesRevised(), termNewInSecondPackage()));
    }


    /** Shared fixture: the codelist qs. */
    public static StoredCodelist codelistQs()
    {
        return new StoredCodelist("QSCAT", "C74559", "Category of Question", "Category of Question",
                null, List.of(), null, List.of(termUnknown(), termNewInSecondPackage()));
    }


    /** Shared fixture: the sdtm package 1. */
    public static StoredCtPackage sdtmPackage1()
    {
        return new StoredCtPackage(PKG_SDTM_1, List.of(codelistNyStable(), codelistYesV1()));
    }


    /**
     * Cumulative snapshot: {@code NY} identical to package 1 (version dedup), {@code YESONLY}
     * revised.
     */
    public static StoredCtPackage sdtmPackage2()
    {
        return new StoredCtPackage(PKG_SDTM_2, List.of(codelistNyStable(), codelistYesV2()));
    }


    /** Shared fixture: the qsft package. */
    public static StoredCtPackage qsftPackage()
    {
        return new StoredCtPackage(PKG_QSFT, List.of(codelistQs()));
    }

    // -- CDASH (PLAN-corej-engine-cdash-metadata P2) ---------------------------------------------

    /** The synthetic CDASHIG 2.3 product's key. */
    public static final String CDASH_KEY = "standards/cdashig/2-3";

    /**
     * The synthetic CDASHIG 2.1 product's key: codelists by C-code only, as 1.1.1 to 2.2 publish.
     */
    public static final String CDASH_21_KEY = "standards/cdashig/2-1";

    /**
     * A {@code cdashct} package dated LATER than both SDTM packages — what proves the codetable
     * edition follows the {@code sdtmct} head, never the {@code cdashct} one (CE-D5).
     */
    public static final String PKG_CDASH = "cdashct-2026-12-19";

    /**
     * A writer with {@link #populatedWriter()}'s content plus the two CDASH IG products and the
     * {@code cdashct} package — a separate writer, so the format tests' expectations over the
     * populated store stay as they are.
     */
    public static MetadataStoreWriter populatedWriterWithCdash()
    {
        return populatedWriter().addProduct(cdashigProduct()).addProduct(cdashig21Product())
                .addCtPackage(cdashctPackage());
    }


    /**
     * A CDASHIG 2.3 product in the stored shape of the real {@code standards/cdashig/2-3} (classes
     * carrying {@code domains} and {@code scenarios}, no {@code datasets}): AE with six fields
     * listed OUT of ordinal order, cores verbatim ({@code HR} / {@code R/C} / {@code O}), codelists
     * by short name (and C-code, as 2.3 publishes both); DM with NO domain-level field and its two
     * birth-date scenarios (one carrying a template field), as in 2.3. The model link names the
     * CDASH model, which a CDASH-mode view must never serve as the SDTM model.
     */
    public static StoredProduct cdashigProduct()
    {
        StoredField aeterm = cdashField("AETERM", "Reported Term for the Adverse Event", "5", "HR");
        StoredField aeyn = StoredField.builder().name("AEYN").label("Any Adverse Event")
                .ordinal("4").core("O").simpleDatatype("Char")
                .codelistSubmissionValues(List.of("NY")).codelistIds(List.of("C66742")).build();
        StoredField aesev = StoredField.builder().name("AESEV").label("Severity/Intensity")
                .ordinal("6").core("R/C").simpleDatatype("Char")
                .codelistSubmissionValues(List.of("AESEV")).codelistIds(List.of("C66769")).build();
        StoredDomain ae = new StoredDomain("AE", "Adverse Events", "1", null,
                List.of(aeterm, aesev,
                        cdashField("SUBJID", "Subject Identifier for the Study", "3", "HR"), aeyn,
                        cdashField("STUDYID", "Study Identifier", "1", "HR"),
                        cdashField("SITEID", "Study Site Identifier", "2", "HR")));
        StoredDomain dm = new StoredDomain("DM", "Demographics", "2", null, List.of());
        StoredScenario threeFields = new StoredScenario(
                "Birth date collection using three date fields", "Demographics", "DM", "1",
                List.of(cdashField("STUDYID", "Study Identifier", "1", "HR"),
                        cdashField("BRTHYY", "Birth Year", "2", "R/C"),
                        cdashField("BRTHMO", "Birth Month", "3", "R/C"),
                        cdashField("BRTHDD", "Birth Day", "4", "R/C")));
        StoredScenario singleField = new StoredScenario(
                "Birth date collection using a single date field", "Demographic", "DM", "2",
                List.of(cdashField("STUDYID", "Study Identifier", "1", "HR"),
                        cdashField("BRTHDAT", "Birth Date", "2", "R/C"),
                        cdashField("[DMTESTCD]_DMORRES", "Template", "3", "O")));
        return StoredProduct.builder().key(CDASH_KEY).name("CDASHIG v2.3")
                .label("Clinical Data Acquisition Standards Harmonization Implementation Guide")
                .version("2-3").modelHref("/mdr/cdash/1-3")
                .classes(List.of(
                        new StoredClass("Events", "Events", "2", List.of(), List.of(), null,
                                List.of(ae), List.of(), List.of()),
                        new StoredClass("Special-Purpose", "Special-Purpose", "5", List.of(),
                                List.of(), null, List.of(dm), List.of(threeFields, singleField),
                                List.of())))
                .build();
    }


    /**
     * A CDASHIG 2.1 product: AE whose {@code AEYN} names its codelist by C-code ONLY
     * ({@code codelistIds}), as 1.1.1 to 2.2 publish (no {@code codelistSubmissionValues}).
     */
    public static StoredProduct cdashig21Product()
    {
        StoredField aeyn = StoredField.builder().name("AEYN").label("Any Adverse Event")
                .ordinal("2").core("O").simpleDatatype("Char").codelistIds(List.of("C66742"))
                .build();
        StoredDomain ae = new StoredDomain("AE", "Adverse Events", "1", null,
                List.of(cdashField("STUDYID", "Study Identifier", "1", "HR"), aeyn));
        return StoredProduct.builder().key(CDASH_21_KEY).name("CDASHIG v2.1")
                .label("Clinical Data Acquisition Standards Harmonization Implementation Guide")
                .version("2-1").modelHref("/mdr/cdash/1-1")
                .classes(List.of(new StoredClass("Events", "Events", "2", List.of(), List.of(),
                        null, List.of(ae), List.of(), List.of())))
                .build();
    }


    /** The {@code cdashct} package: one CDASH-only codelist. */
    public static StoredCtPackage cdashctPackage()
    {
        return new StoredCtPackage(PKG_CDASH,
                List.of(new StoredCodelist("CDASHONLY", "C900100", "CDASH Only", "CDASH Only", null,
                        null, Boolean.FALSE,
                        List.of(new StoredTerm("ALPHA", "C900101", "Alpha", null, null)))));
    }


    private static StoredField cdashField(String aName, String aLabel, String aOrdinal,
            String aCore)
    {
        return StoredField.builder().name(aName).label(aLabel).ordinal(aOrdinal).core(aCore)
                .simpleDatatype("Char").build();
    }

    // -- Canonical comparison helper -------------------------------------------------------------


    /**
     * The store keeps a codelist's terms as a sorted content-ordered set, so source term order is
     * not preserved. For equality assertions both sides are canonicalised with a comparator that is
     * deliberately test-local ({@code toString} order) — independent of the production content
     * order, so a production ordering bug cannot leak into the expectation.
     */
    public static StoredCtPackage canonical(StoredCtPackage aPackage)
    {
        List<StoredCodelist> codelists = aPackage.codelists().stream()
                .map(c -> new StoredCodelist(
                        c.submissionValue(), c.conceptId(), c.name(), c.preferredTerm(),
                        c.definition(), c.synonyms(), c.extensible(), c.terms().stream()
                                .sorted(Comparator.comparing(StoredTerm::toString)).toList()))
                .toList();
        return new StoredCtPackage(aPackage.id(), codelists);
    }
}
