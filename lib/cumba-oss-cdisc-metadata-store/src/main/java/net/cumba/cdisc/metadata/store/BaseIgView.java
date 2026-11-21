package net.cumba.cdisc.metadata.store;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * {@code PLAN-send-base-ig-view} ({@code LVC-F1} (b)) — the base-IG view: a SENDIG-AR or
 * SENDIG-DART product plus the datasets of the base SENDIG that the product does not print.
 *
 * <p>
 * SENDIG-AR 1.0 and SENDIG-DART 1.1 / 1.2 print only the domains they introduce or change; each
 * document says the SENDIG domains it does not print are used unchanged, under their own rules
 * (SENDIG-AR §1.4, SENDIG-DART §1.3). Without the view the engine judged those datasets against the
 * SDTM model of their class (name, type and role only). With it, an AR / DART run reads them from
 * the base SENDIG the document names ({@code B-BASE}, owner 2026-10-15): label, controlled
 * terminology, core, variable order and dataset label.
 * </p>
 *
 * <ul>
 * <li><b>Whole datasets, domain-level precedence</b> ({@code B-GRAIN}). A domain the run's IG
 * defines is answered only by the run's IG (a DART-revised {@code BW} keeps DART's specification);
 * a domain it lacks is answered only by the base. Never a per-variable merge. {@code SUPPQUAL}
 * comes in like any other dataset ({@code B-SUPP}: SENDIG-AR prints none).</li>
 * <li><b>Ordinals.</b> The products' ordinals collide (AR's datasets are 1–8, the base's 1–30;
 * class 7 is Trial Design in AR and Relationship in the base). The composed product keeps the IG's
 * own ordinals and renumbers every added dataset, and every added class, to follow the IG's highest
 * — base order kept among them. A dataset joins the IG class of the same name; a base class the IG
 * lacks (AR has no Relationship class) is added after the IG's own classes.</li>
 * <li><b>Identity.</b> The composed product keeps the IG's key, name, version and
 * {@code modelHref}: the run is still an AR / DART run, and the carried datasets are walked against
 * the run's own model (SENDIG-AR §1.4 ties the document to the standard versions it names).</li>
 * <li><b>Scope</b> ({@code B-SCOPE}): the four products of {@link #BASE_IG}. SENDIG-GENETOX 1.0 is
 * the fourth with zero behaviour on today's store ({@code PLAN-engine-gap-genetox-base-ig-view}
 * CGX-D1): the document is used in conjunction with SENDIG v3.1.1 and its unprinted domains keep
 * their rules (SENDIG-Genetox §1.3), and its CDISC Library product carries every SENDIG 3.1.1
 * dataset itself, so {@link #compose} adds nothing and returns the IG. The entry protects a store
 * re-seeded with a thinner GENETOX product, which would otherwise judge the missing domains against
 * the SDTM model only; the real-data seed test pins that the product is not thinner today. The
 * store is not changed ({@code B-WHERE}): the view is composed at run time, once per provider.</li>
 * <li><b>Associated Persons</b> ({@code STORE-AP3}): an SDTMIG 3.2 / 3.3 / 3.4 run reads, the same
 * way, the datasets SDTMIG-AP 1.0 defines and the run's IG does not print — {@code APDM} and
 * {@code APRELSUB} ({@link #ASSOCIATED_PERSONS_IG}). SDTMIG-AP 1.0 is the guide for Associated
 * Persons data in SDTM ("corresponding to version 1.4 of the CDISC Study Data Tabulation Model",
 * Notes to Readers, p. 2); no SDTMIG prints those two datasets, so without the composition an
 * {@code APDM} was judged against the {@code DM} walk (required {@code SUBJID}, {@code SITEID},
 * {@code COUNTRY} on every conforming {@code APDM}). Each joins the IG class the guide puts it in
 * ({@link #ASSOCIATED_PERSONS_CLASS}), not the library product's one {@code Associated Persons}
 * class: {@code APDM} is an "Associated Persons Special Purpose Domain" (§3.3.1), {@code APRELSUB}
 * a relationship dataset (§4.1.1; SDTM Model 2.0 lists it in the Relationship class). The other
 * {@code AP--} datasets keep their parent's walk and class.</li>
 * <li><b>One seam, three readers</b> ({@code PLAN-bugfix-engine-define} SV, T1). Every reader of a
 * stored IG product composes through this class: the data side
 * ({@code StoreMetadataProviderFactory.withBaseIgView}, which calls {@link #compose} itself because
 * it logs the {@link Composition}'s added datasets), the Define-XML side
 * ({@code StoreLibraryProvider}, through {@link #productOf}) and the rule editor's scope universe
 * ({@code RuleInsight.scopeUniverse}, through {@link #productOf}). Before 2026-10-16 only the data
 * side composed, so a define binding {@code LB} to SENDIG-AR 1.0 asked the library for a dataset
 * the raw product does not print and got empty answers.</li>
 * </ul>
 */
public final class BaseIgView
{

    /**
     * Run IG key → base IG key ({@code B-SCOPE}; values per {@code B-BASE}, ruled 2026-10-15: the
     * base each document names — SENDIG-AR 1.0 and SENDIG-DART 1.1 name SENDIG v3.1, SENDIG-DART
     * 1.2 and SENDIG-GENETOX 1.0 name SENDIG v3.1.1). The GENETOX entry composes nothing on today's
     * store (its product carries the base's datasets); it is there for a thinner re-seed (CGX-D1).
     */
    static final Map<String, String> BASE_IG = Map.of("standards/sendig/ar-1-0",
            "standards/sendig/3-1", "standards/sendig/dart-1-1", "standards/sendig/3-1",
            "standards/sendig/dart-1-2", "standards/sendig/3-1-1", "standards/sendig/genetox-1-0",
            "standards/sendig/3-1-1");

    /** The SDTMIG-AP 1.0 product key. */
    static final String ASSOCIATED_PERSONS_KEY = "standards/sdtmig/ap-1-0";

    /**
     * Run IG key → the Associated Persons IG it reads {@code APDM} / {@code APRELSUB} from
     * ({@code STORE-AP3}): the SDTMIG versions built on SDTM Model 1.4 or later, whose model has
     * the Associated Persons class.
     */
    static final Map<String, String> ASSOCIATED_PERSONS_IG = Map.of("standards/sdtmig/3-2",
            ASSOCIATED_PERSONS_KEY, "standards/sdtmig/3-3", ASSOCIATED_PERSONS_KEY,
            "standards/sdtmig/3-4", ASSOCIATED_PERSONS_KEY);

    /**
     * The IG class each SDTMIG-AP 1.0 dataset joins in the composed product: {@code APDM} the
     * Special-Purpose class (§3.3.1, "Associated Persons Special Purpose Domains"; §2.1: AP domains
     * parallel the Demographics domain), {@code APRELSUB} the Relationship class (§4, "Representing
     * Relationships"). The library product files both under one {@code Associated Persons} class;
     * joined there, {@code APDM} left every rule scoped to the Special-Purpose class.
     */
    static final Map<String, String> ASSOCIATED_PERSONS_CLASS = Map.of("APDM", "Special-Purpose",
            "APRELSUB", "Relationship");

    private BaseIgView()
    {
    }

    /**
     * The composed product and what it took from the base.
     *
     * @param product
     *            the IG with the base's missing datasets added (the IG itself when none is missing)
     * @param baseKey
     *            the base product's store key
     * @param addedDatasets
     *            the names of the datasets taken from the base, in their composed order
     */
    public record Composition(StoredProduct product, String baseKey, List<String> addedDatasets)
    {

        /** Defensive copy. */
        public Composition
        {
            addedDatasets = List.copyOf(addedDatasets);
        }
    }

    /**
     * The base IG key the run's IG reads its missing datasets from, or {@code null} when the run is
     * outside {@code B-SCOPE}.
     */
    public static @Nullable String baseKeyFor(@Nullable String aIgKey)
    {
        return aIgKey == null ? null : BASE_IG.get(aIgKey);
    }


    /**
     * The Associated Persons IG key the run's IG reads {@code APDM} / {@code APRELSUB} from, or
     * {@code null} when the run is no SDTMIG 3.2 – 3.4 run ({@link #ASSOCIATED_PERSONS_IG}).
     */
    public static @Nullable String associatedPersonsKeyFor(@Nullable String aIgKey)
    {
        return aIgKey == null ? null : ASSOCIATED_PERSONS_IG.get(aIgKey);
    }


    /**
     * The stored product under {@code aKey}, composed with its base when {@code aKey} is a
     * {@link #BASE_IG} run IG and the store holds the base, and with the Associated Persons IG when
     * {@code aKey} is an {@link #ASSOCIATED_PERSONS_IG} run IG and the store holds it; the stored
     * product as is when the key is outside both scopes or the product to compose is missing (the
     * data side logs that case; a reader that needs to record it asks {@link #baseKeyFor} /
     * {@link #associatedPersonsKeyFor} itself); empty when the store lacks {@code aKey}. The one
     * seam for readers that need only the product ({@code PLAN-bugfix-engine-define} SV).
     *
     * @param aStore
     *            the metadata store
     * @param aKey
     *            a product key ({@code standards/sendig/ar-1-0})
     * @return the composed or stored product, or empty
     */
    public static Optional<StoredProduct> productOf(MetadataStore aStore, String aKey)
    {
        Optional<StoredProduct> stored = aStore.product(aKey);
        if (stored.isEmpty())
        {
            return stored;
        }
        StoredProduct product = stored.get();
        String baseKey = baseKeyFor(aKey);
        if (baseKey != null)
        {
            StoredProduct ig = product;
            product = aStore.product(baseKey).map(base -> compose(ig, base).product()).orElse(ig);
        }
        String apKey = associatedPersonsKeyFor(aKey);
        if (apKey != null)
        {
            StoredProduct ig = product;
            product = aStore.product(apKey).map(ap -> composeAssociatedPersons(ig, ap).product())
                    .orElse(ig);
        }
        return Optional.of(product);
    }


    /**
     * Composes an SDTMIG run's view with the Associated Persons IG: {@code aIg} plus every dataset
     * of {@code aAp} it does not define, each in the IG class {@link #ASSOCIATED_PERSONS_CLASS}
     * names (a dataset it does not name keeps its own class), re-ordinalled as {@link #compose}
     * does.
     *
     * @param aIg
     *            the run's SDTMIG product
     * @param aAp
     *            the SDTMIG-AP product
     * @return the composition; its product is {@code aIg} itself when the guide adds nothing
     */
    public static Composition composeAssociatedPersons(StoredProduct aIg, StoredProduct aAp)
    {
        // target class name -> its datasets, in the guide's order; the class ordinal of the first
        // dataset's library class (compose places a class the IG lacks by it)
        Map<String, List<StoredDataset>> byClass = new LinkedHashMap<>();
        Map<String, String> ordinalOf = new HashMap<>();
        for (StoredClass klass : aAp.classes())
        {
            for (StoredDataset ds : klass.datasets())
            {
                String target = ASSOCIATED_PERSONS_CLASS.getOrDefault(upper(ds.name()),
                        klass.name() == null ? "" : klass.name());
                byClass.computeIfAbsent(target, _ -> new ArrayList<>()).add(ds);
                if (klass.ordinal() != null)
                {
                    ordinalOf.putIfAbsent(target, klass.ordinal());
                }
            }
        }
        List<StoredClass> classes = new ArrayList<>();
        for (Map.Entry<String, List<StoredDataset>> e : byClass.entrySet())
        {
            classes.add(new StoredClass(e.getKey(), e.getKey(), ordinalOf.get(e.getKey()),
                    List.of(), e.getValue(), null, List.of(), List.of(), List.of()));
        }
        StoredProduct reclassed = new StoredProduct(aAp.key(), aAp.name(), aAp.label(),
                aAp.version(), aAp.modelHref(), aAp.description(), aAp.effectiveDate(),
                aAp.registrationStatus(), aAp.source(), classes, aAp.datasets(),
                aAp.dataStructures(), aAp.domains());
        return compose(aIg, reclassed);
    }


    /**
     * Composes the view: {@code aIg} plus every dataset of {@code aBase} whose name {@code aIg}
     * does not define, re-ordinalled after {@code aIg}'s own.
     *
     * @param aIg
     *            the run's IG product
     * @param aBase
     *            the base SENDIG product, or the Associated Persons IG
     * @return the composition; its product is {@code aIg} itself when the base adds nothing
     */
    public static Composition compose(StoredProduct aIg, StoredProduct aBase)
    {
        Set<String> igNames = new HashSet<>();
        int maxDatasetOrdinal = 0;
        int maxClassOrdinal = 0;
        for (StoredClass klass : aIg.classes())
        {
            maxClassOrdinal = Math.max(maxClassOrdinal, ordinal(klass.ordinal()));
            for (StoredDataset ds : klass.datasets())
            {
                igNames.add(upper(ds.name()));
                maxDatasetOrdinal = Math.max(maxDatasetOrdinal, ordinal(ds.ordinal()));
            }
        }

        // The base's missing datasets, grouped by their base class, both in base ordinal order;
        // each renumbered after the IG's highest dataset ordinal.
        List<StoredClass> baseClasses = new ArrayList<>(aBase.classes());
        baseClasses.sort(Comparator.comparingInt(c -> ordinal(c.ordinal())));
        // Index-keyed, not record-keyed: a StoredClass hashes its whole dataset tree.
        List<StoredClass> addedClasses = new ArrayList<>();
        List<List<StoredDataset>> addedByClass = new ArrayList<>();
        List<String> added = new ArrayList<>();
        int nextDataset = maxDatasetOrdinal;
        for (StoredClass klass : baseClasses)
        {
            List<StoredDataset> datasets = new ArrayList<>(klass.datasets());
            datasets.sort(Comparator.comparingInt(d -> ordinal(d.ordinal())));
            List<StoredDataset> fromThisClass = new ArrayList<>();
            for (StoredDataset ds : datasets)
            {
                if (ds.name() == null || igNames.contains(upper(ds.name())))
                {
                    continue;
                }
                nextDataset++;
                fromThisClass.add(new StoredDataset(ds.name(), ds.label(),
                        Integer.toString(nextDataset), ds.datasetStructure(), ds.variables(),
                        ds.description(), ds.status()));
                added.add(ds.name());
            }
            if (!fromThisClass.isEmpty())
            {
                addedClasses.add(klass);
                addedByClass.add(fromThisClass);
            }
        }
        if (added.isEmpty())
        {
            return new Composition(aIg, aBase.key(), List.of());
        }

        List<StoredClass> classes = new ArrayList<>();
        boolean[] placed = new boolean[addedClasses.size()];
        for (StoredClass klass : aIg.classes())
        {
            List<StoredDataset> datasets = new ArrayList<>(klass.datasets());
            for (int i = 0; i < addedClasses.size(); i++)
            {
                if (sameClass(klass, addedClasses.get(i)))
                {
                    datasets.addAll(addedByClass.get(i));
                    placed[i] = true;
                }
            }
            classes.add(datasets.size() == klass.datasets().size() ? klass
                    : withDatasets(klass, klass.ordinal(), datasets));
        }
        int nextClass = maxClassOrdinal;
        for (int i = 0; i < addedClasses.size(); i++)
        {
            if (!placed[i])
            {
                nextClass++;
                classes.add(withDatasets(addedClasses.get(i), Integer.toString(nextClass),
                        addedByClass.get(i)));
            }
        }
        StoredProduct product = new StoredProduct(aIg.key(), aIg.name(), aIg.label(), aIg.version(),
                aIg.modelHref(), aIg.description(), aIg.effectiveDate(), aIg.registrationStatus(),
                aIg.source(), classes, aIg.datasets(), aIg.dataStructures(), aIg.domains());
        return new Composition(product, aBase.key(), added);
    }


    private static StoredClass withDatasets(StoredClass aClass, @Nullable String aOrdinal,
            List<StoredDataset> aDatasets)
    {
        return new StoredClass(aClass.name(), aClass.label(), aOrdinal, aClass.classVariables(),
                aDatasets, aClass.description(), aClass.domains(), aClass.scenarios(),
                aClass.cdashModelFields());
    }


    /** Class identity by name, ignoring case and punctuation ({@code Special-Purpose}). */
    private static boolean sameClass(StoredClass aLeft, StoredClass aRight)
    {
        return letters(aLeft.name()).equals(letters(aRight.name()));
    }


    private static String letters(@Nullable String aName)
    {
        return aName == null ? "" : upper(aName).replaceAll("[^A-Z]", "");
    }


    private static String upper(@Nullable String aName)
    {
        return aName == null ? "" : aName.toUpperCase(Locale.ROOT);
    }


    /** A stored ordinal as a number; absent or non-numeric ordinals count as 0. */
    private static int ordinal(@Nullable String aOrdinal)
    {
        if (aOrdinal == null)
        {
            return 0;
        }
        try
        {
            return Integer.parseInt(aOrdinal.trim());
        }
        catch (NumberFormatException e)
        {
            return 0;
        }
    }
}
