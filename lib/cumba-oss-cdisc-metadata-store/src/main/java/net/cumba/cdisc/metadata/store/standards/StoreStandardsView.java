package net.cumba.cdisc.metadata.store.standards;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;
import lombok.CustomLog;
import net.cumba.cdisc.metadata.store.StoredClass;
import net.cumba.cdisc.metadata.store.StoredCodelist;
import net.cumba.cdisc.metadata.store.StoredCtPackage;
import net.cumba.cdisc.metadata.store.StoredDataStructure;
import net.cumba.cdisc.metadata.store.StoredDataset;
import net.cumba.cdisc.metadata.store.StoredDomain;
import net.cumba.cdisc.metadata.store.StoredProduct;
import net.cumba.cdisc.metadata.store.StoredScenario;
import net.cumba.cdisc.metadata.store.StoredTerm;
import net.cumba.cdisc.metadata.store.StoredVariable;
import net.cumba.cdisc.metadata.store.StoredVariableSet;
import net.cumba.cdisc.metadata.store.standards.Provenance.Source;
import net.cumba.cdisc.metadata.store.standards.Provenance.Tier;
import org.jspecify.annotations.Nullable;

/**
 * The {@link StandardsView} over stored products: the SDTM / SEND IG product with its model (Fix
 * #42 / #61 — algorithms A and B, the SUPPQUAL cascade, the {@code AP--} and FINDINGS ABOUT shims),
 * the declared ADaM products (ruling 1 × ruling 2 — the governing chain pooled across every
 * declared product), a CDASH IG product (the CDASH mode, below) and the configured CT package with
 * a loader for the others.
 *
 * <p>
 * <b>CDASH mode</b> ({@code PLAN-corej-engine-cdash-metadata} CE-D3, built by {@link #cdash}): the
 * view holds a CDASH IG product in its own slot ({@link #cdashProduct()},
 * {@link #hasCdashProduct()}) and <b>no</b> SDTM IG and no SDTM model product —
 * {@link #sdtmProduct()} and {@link #sdtmModelProduct()} are {@code null}, so no SDTM walk ever
 * reads a CDASH product as an SDTM IG (the CDASHIG's {@code modelHref} {@code /mdr/cdash/1-3} names
 * the CDASH model, which a caller of {@link #sdtmModelProduct()} would serve as the SDTM model).
 * Its per-domain field tables and scenarios are built once, at construction ({@link #cdashDomain},
 * CE-D12); a scenario-only domain reports {@link CdashDomain#hasFieldTable()} {@code false}, never
 * an empty field list.
 * </p>
 *
 * <p>
 * Moved from the engine's {@code MetadataLibraryProvider}, whose {@code Stored*}-backed branches
 * these bodies were (PLAN-metadata-store-split P4, MS-Q6): the walks are unchanged, each row now
 * says which tier and product supplied it. What the engine keeps is the policy — {@code null} for a
 * failed or product-less library, the IG-absent attribute allow-list — and the reads of the wrapped
 * metadata library, which reach these walks only as the caller's functions.
 * </p>
 *
 * <p>
 * Effectively immutable and safe for concurrent use.
 * </p>
 */
@CustomLog
public final class StoreStandardsView implements StandardsView
{

    private final @Nullable String standardName;

    private final @Nullable String standardVersion;

    private final @Nullable StoredProduct sdtmProduct;

    /**
     * Optional SDTM Model product, separate from the IG product. Used by Fix #61 to resolve
     * {@code SUPPQUAL} (and {@code SQ*}) variables via the Model's {@code Relationship} class when
     * the IG's {@code SUPPQUAL} dataset has empty {@code datasetVariables}, and as the source of
     * the model-side base walk. May be {@code null}.
     */
    private final @Nullable StoredProduct sdtmModelProduct;

    /** Declared ADaM products, in the user's precedence order (first-match-wins). */
    private final List<DeclaredAdamProduct> adamProducts;

    /** The CDASH IG product of a CDASH-mode view ({@link #cdash}), else {@code null}. */
    private final @Nullable StoredProduct cdashProduct;

    /**
     * The CDASH product's domains by upper-case code, in product order (class, then domain) — built
     * once at construction (CE-D12); empty when {@link #cdashProduct} is {@code null}.
     */
    private final Map<String, CdashDomain> cdashDomains;

    /** The configured CT package id, or {@code null}; paired with {@link #configuredCtPackage}. */
    private final @Nullable String configuredCtPackageId;

    /** The pre-fetched configured CT package, or {@code null}. */
    private final @Nullable StoredCtPackage configuredCtPackage;

    /** Loader for CT packages other than the configured one, or {@code null}. */
    private final @Nullable Function<String, Optional<StoredCtPackage>> ctPackageLoader;

    /**
     * The ASSOCIATED PERSONS class variables, read like every {@code AP--} walk reads the class
     * (the Model first), in the class's ordinal order, each with its SDTMIG-AP 1.0 §2.1.1 Core
     * ({@link #withAssociatedPersonsCore}); empty when the class is unreachable. Built once, so
     * {@link #apTag} recognises these very rows by identity.
     */
    private final List<StoredVariable> associatedPersonsClass;

    /**
     * A view over the given products. {@link StandardsMetadata} builds it from a store; a caller
     * holding the products (a test, the engine's product-aware provider) builds it directly.
     *
     * @param aStandardName
     *            the configured standard, or {@code null}
     * @param aStandardVersion
     *            the configured standard version, or {@code null}
     * @param aSdtmProduct
     *            the SDTM / SEND IG product, or {@code null}
     * @param aSdtmModelProduct
     *            the SDTM model product, or {@code null}
     * @param aAdamProducts
     *            the declared ADaM products, highest precedence first; may be empty
     * @param aCtPackageId
     *            the configured CT package id, or {@code null}
     * @param aCtPackage
     *            the pre-fetched configured CT package, or {@code null}
     * @param aCtPackageLoader
     *            loader for other CT packages by id, or {@code null}
     */
    public StoreStandardsView(@Nullable String aStandardName, @Nullable String aStandardVersion,
            @Nullable StoredProduct aSdtmProduct, @Nullable StoredProduct aSdtmModelProduct,
            List<DeclaredAdamProduct> aAdamProducts, @Nullable String aCtPackageId,
            @Nullable StoredCtPackage aCtPackage,
            @Nullable Function<String, Optional<StoredCtPackage>> aCtPackageLoader)
    {
        this(aStandardName, aStandardVersion, aSdtmProduct, aSdtmModelProduct, aAdamProducts, null,
                aCtPackageId, aCtPackage, aCtPackageLoader);
    }


    private StoreStandardsView(@Nullable String aStandardName, @Nullable String aStandardVersion,
            @Nullable StoredProduct aSdtmProduct, @Nullable StoredProduct aSdtmModelProduct,
            List<DeclaredAdamProduct> aAdamProducts, @Nullable StoredProduct aCdashProduct,
            @Nullable String aCtPackageId, @Nullable StoredCtPackage aCtPackage,
            @Nullable Function<String, Optional<StoredCtPackage>> aCtPackageLoader)
    {
        standardName = aStandardName;
        standardVersion = aStandardVersion;
        sdtmProduct = aSdtmProduct;
        sdtmModelProduct = aSdtmModelProduct;
        adamProducts = List.copyOf(aAdamProducts);
        cdashProduct = aCdashProduct;
        cdashDomains = aCdashProduct == null ? Map.of() : cdashDomainsOf(aCdashProduct);
        configuredCtPackageId = aCtPackageId;
        configuredCtPackage = aCtPackage;
        ctPackageLoader = aCtPackageLoader;
        associatedPersonsClass = associatedPersonsClassOf(
                findBaseClassByName(CLASS_ASSOCIATED_PERSONS));
    }


    /**
     * A CDASH-mode view ({@code PLAN-corej-engine-cdash-metadata} CE-D3): the CDASH IG product in
     * its own slot, no SDTM IG, no SDTM model, no ADaM product. {@link StandardsMetadata} builds it
     * from a store; a test holding the product builds it directly.
     *
     * @param aStandardName
     *            the configured standard ({@code cdashig})
     * @param aStandardVersion
     *            its version ({@code 2-3})
     * @param aCdashProduct
     *            the CDASH IG product
     * @param aCtPackageId
     *            the CT precedence head's id, or {@code null}
     * @param aCtPackage
     *            the pre-fetched precedence head, or {@code null}
     * @param aCtPackageLoader
     *            loader for other CT packages by id, or {@code null}
     * @return the view
     */
    public static StoreStandardsView cdash(@Nullable String aStandardName,
            @Nullable String aStandardVersion, StoredProduct aCdashProduct,
            @Nullable String aCtPackageId, @Nullable StoredCtPackage aCtPackage,
            @Nullable Function<String, Optional<StoredCtPackage>> aCtPackageLoader)
    {
        return new StoreStandardsView(aStandardName, aStandardVersion, null, null, List.of(),
                Objects.requireNonNull(aCdashProduct, "cdashProduct"), aCtPackageId, aCtPackage,
                aCtPackageLoader);
    }


    /**
     * The domains of a CDASH IG product (CE-D12): every class's {@code domains[]} entry with its
     * fields in ordinal order and the scenarios of the same class naming it by {@code domainName}
     * (the scenario's {@code domain} key is a descriptive name, inconsistent within a version —
     * {@code Labs} / {@code Laboratory Test Results} — so the code is the only key).
     */
    private static Map<String, CdashDomain> cdashDomainsOf(StoredProduct aProduct)
    {
        Map<String, CdashDomain> out = new LinkedHashMap<>();
        for (StoredClass klass : aProduct.classes())
        {
            Map<String, List<StoredScenario>> byCode = new HashMap<>();
            for (StoredScenario sc : klass.scenarios())
            {
                String code = sc.domainName();
                if (code != null && !code.isBlank())
                {
                    byCode.computeIfAbsent(code.strip().toUpperCase(Locale.ROOT),
                            _ -> new ArrayList<>()).add(sc);
                }
            }
            for (StoredDomain d : klass.domains())
            {
                String code = d.name() == null ? "" : d.name().strip().toUpperCase(Locale.ROOT);
                CdashDomain domain = CdashDomain.of(d, klass.name(),
                        byCode.getOrDefault(code, List.of()));
                if (domain != null)
                {
                    out.putIfAbsent(domain.code(), domain);
                }
            }
        }
        return Collections.unmodifiableMap(out);
    }


    /** The bound IG product, or {@code null}. */
    public @Nullable StoredProduct sdtmProduct()
    {
        return sdtmProduct;
    }


    /** The bound SDTM model product, or {@code null}. */
    public @Nullable StoredProduct sdtmModelProduct()
    {
        return sdtmModelProduct;
    }


    /** The bound CDASH IG product of a CDASH-mode view ({@link #cdash}), or {@code null}. */
    public @Nullable StoredProduct cdashProduct()
    {
        return cdashProduct;
    }


    /**
     * Whether this is a CDASH-mode view ({@link #cdash}) — then {@link #hasSdtmProduct()} and
     * {@link #hasAdamProducts()} are {@code false}.
     *
     * @return {@code true} when a CDASH IG product is bound
     */
    public boolean hasCdashProduct()
    {
        return cdashProduct != null;
    }


    /**
     * The CDASH IG's domain {@code aDomain} (CE-D3, CE-D12): its field table in ordinal order and
     * its scenarios; empty when no CDASH product is bound or the IG defines no such domain. ⚠ A
     * present domain may have no field table ({@link CdashDomain#hasFieldTable()}).
     *
     * @param aDomain
     *            the domain code, any letter case
     * @return the domain, or empty
     */
    public Optional<CdashDomain> cdashDomain(@Nullable String aDomain)
    {
        if (aDomain == null || cdashDomains.isEmpty())
        {
            return Optional.empty();
        }
        return Optional.ofNullable(cdashDomains.get(aDomain.strip().toUpperCase(Locale.ROOT)));
    }


    /**
     * Every domain of the bound CDASH IG, in product order; empty without a CDASH product.
     *
     * @return the domains
     */
    public List<CdashDomain> cdashDomains()
    {
        return List.copyOf(cdashDomains.values());
    }


    @Override
    public @Nullable String standard()
    {
        return standardName;
    }


    @Override
    public @Nullable String version()
    {
        return standardVersion;
    }


    @Override
    public boolean hasSdtmProduct()
    {
        return sdtmProduct != null;
    }


    @Override
    public boolean hasAdamProducts()
    {
        return !adamProducts.isEmpty();
    }


    private boolean hasAdamProduct()
    {
        return !adamProducts.isEmpty();
    }


    @Override
    public List<DeclaredAdamProduct> adamProducts()
    {
        return adamProducts;
    }


    @Override
    public List<String> structureKeyedProducts()
    {
        return adamProducts.stream().map(DeclaredAdamProduct::cacheKey).toList();
    }


    @Override
    public List<StandardVariable> standardVariables(String aDomain,
            Function<String, @Nullable String> aIgAbsentClass)
    {
        return sdtmProduct == null ? List.of() : buildResolvedSdtm(aDomain, aIgAbsentClass);
    }


    @Override
    public List<String> requiredVariables(String aDomain,
            Function<String, @Nullable String> aIgAbsentClass)
    {
        return sdtmProduct == null ? List.of()
                : resolvedNamesWhereCore(aDomain, "Req"::equals, aIgAbsentClass);
    }


    @Override
    public List<String> expectedVariables(String aDomain,
            Function<String, @Nullable String> aIgAbsentClass)
    {
        return sdtmProduct == null ? List.of()
                : resolvedNamesWhereCore(aDomain, core -> "Req".equals(core) || "Exp".equals(core),
                        aIgAbsentClass);
    }


    @Override
    public List<StandardVariable> modelVariables(String aDomain,
            Function<String, @Nullable String> aIgAbsentClass)
    {
        return sdtmProduct == null ? List.of()
                : buildResolvedSdtmModel(aDomain, null, aIgAbsentClass);
    }


    @Override
    public List<StandardVariable> modelVariablesForClass(String aDomain, String aModelClass)
    {
        // the forced class never reaches the IG-absent branch, so no class function is needed
        return sdtmProduct == null ? List.of()
                : buildResolvedSdtmModel(aDomain, aModelClass, _ -> null);
    }


    @Override
    public boolean igDefinesDomain(String aDomain)
    {
        return sdtmProduct != null && sdtmProductHasDomain(aDomain);
    }


    @Override
    public boolean isDomainCustom(String aDomain)
    {
        // Python's is_custom_domain (sdtm_utilities.py): absent from BOTH the IG (standard) dataset
        // list AND the SDTM Model dataset list.
        return !igDefinesDomain(aDomain) && findModelDatasetByDomain(aDomain) == null;
    }


    @Override
    public @Nullable List<String> requiredForStructure(String aToken, List<String> aSubclassTokens)
    {
        return adamNamesWhereCore(aToken, aSubclassTokens, "Req"::equals);
    }


    @Override
    public @Nullable List<String> expectedForStructure(String aToken, List<String> aSubclassTokens)
    {
        // Req or Exp, as the interface states and as the SDTM accessor reads. ADaM has no `Exp`
        // core value today (ADaMIG: Req / Cond / Perm), so on the Library's data this answers what
        // the Required accessor answers; an `Exp` core in a later ADaM product is still honoured.
        return adamNamesWhereCore(aToken, aSubclassTokens,
                core -> "Req".equals(core) || "Exp".equals(core));
    }


    @Override
    public List<StandardVariable> adamVariables(String aDomain,
            Function<String, @Nullable String> aStudyClass,
            Function<String, List<String>> aDeclaredSubClasses)
    {
        return buildResolvedAdam(aDomain, aStudyClass, aDeclaredSubClasses);
    }

    // ------------------------------------------------------------------
    // Provenance tags
    // ------------------------------------------------------------------

    /** A structure of the ADaM walk with the provenance of the chain tier that supplied it. */
    private record TaggedStructure(StoredDataStructure structure, Provenance provenance)
    {
    }

    private static Provenance adamProvenance(String aCacheKey, @Nullable String aSubClass)
    {
        return new Provenance(aSubClass != null ? Tier.SUBCLASS : Tier.STRUCTURE, Source.DECLARED,
                aCacheKey);
    }


    private static Provenance prov(Tier aTier, @Nullable StoredProduct aProduct)
    {
        return new Provenance(aTier, Source.STORE, aProduct == null ? null : aProduct.key());
    }


    private static Function<StoredVariable, Provenance> tag(Tier aTier,
            @Nullable StoredProduct aProduct)
    {
        Provenance p = prov(aTier, aProduct);
        return _ -> p;
    }


    /** The tag of a model class walk: the product the base class lookup reads the class from. */
    private Function<StoredVariable, Provenance> modelTag(String aClassNameNorm,
            boolean aDetectable)
    {
        StoredProduct product = findSdtmModelClassByName(aClassNameNorm) != null ? sdtmModelProduct
                : sdtmProduct;
        return tag(aDetectable ? Tier.MODEL_CLASS_DETECTABLE : Tier.MODEL_CLASS, product);
    }


    /**
     * {@code aOther}, except that a variable of the ASSOCIATED PERSONS class (model or IG — the
     * walks read it from either) is tagged {@link Tier#AP_IDENTIFIERS}. By identity, so the tag
     * changes nothing about the walk's order or content.
     */
    private Function<StoredVariable, Provenance> apTag(Function<StoredVariable, Provenance> aOther)
    {
        Set<StoredVariable> ap = Collections.newSetFromMap(new IdentityHashMap<>());
        StoredClass base = findBaseClassByName(CLASS_ASSOCIATED_PERSONS);
        StoredClass ig = findStoredClassByName(CLASS_ASSOCIATED_PERSONS);
        if (base != null)
        {
            ap.addAll(base.classVariables());
        }
        if (ig != null)
        {
            ap.addAll(ig.classVariables());
        }
        ap.addAll(associatedPersonsClass);
        if (ap.isEmpty())
        {
            return aOther;
        }
        Provenance p = prov(Tier.AP_IDENTIFIERS,
                findSdtmModelClassByName(CLASS_ASSOCIATED_PERSONS) != null ? sdtmModelProduct
                        : sdtmProduct);
        return v -> ap.contains(v) ? p : aOther.apply(v);
    }


    /**
     * {@code aOther}, except that on a FINDINGS ABOUT walk a variable of the FINDINGS class spliced
     * around {@code --TEST} is tagged {@link Tier#FINDINGS_ABOUT_MERGE} (by identity).
     */
    private Function<StoredVariable, Provenance> findingsAboutTag(String aClassNameNorm,
            Function<StoredVariable, Provenance> aOther)
    {
        if (!CLASS_FINDINGS_ABOUT.equals(aClassNameNorm))
        {
            return aOther;
        }
        StoredClass findings = findBaseClassByName("FINDINGS");
        if (findings == null)
        {
            return aOther;
        }
        Set<StoredVariable> spliced = Collections.newSetFromMap(new IdentityHashMap<>());
        spliced.addAll(findings.classVariables());
        Provenance p = prov(Tier.FINDINGS_ABOUT_MERGE,
                findSdtmModelClassByName("FINDINGS") != null ? sdtmModelProduct : sdtmProduct);
        return v -> spliced.contains(v) ? p : aOther.apply(v);
    }

    // ------------------------------------------------------------------
    // The walks (moved from the engine's MetadataLibraryProvider)
    // ------------------------------------------------------------------

    private static final String ROLE_IDENTIFIER = "Identifier";

    private static final String ROLE_RECORD_QUALIFIER = "Record Qualifier";

    private static final String ATTR_ROLE = "role";

    private static final String ATTR_ORDINAL = "ordinal";

    private static final String VAR_USUBJID = "USUBJID";

    private static final String VAR_STUDYID = "STUDYID";

    private static final String VAR_DOMAIN = "DOMAIN";

    private static final String VAR_RDOMAIN = "RDOMAIN";

    private static final String VAR_APID = "APID";

    private static final String VAR_SPDEVID = "SPDEVID";

    private static final String VAR_POOLID = "POOLID";

    /**
     * The identifiers SDTMIG-AP 1.0 §2.1 names as applicable to study subjects only, which leave
     * every {@code AP--} walk ({@link #placeAssociatedPersonsIdentifiers}).
     */
    private static final Set<String> SUBJECT_ONLY_IDENTIFIERS = Set.of(VAR_USUBJID, VAR_SPDEVID);

    private static final String DOMAIN_SUPPQUAL = "SUPPQUAL";

    private static final String CORE_PERMISSIBLE = "Perm";

    private static final String CLASS_FINDINGS_ABOUT = "FINDINGS ABOUT";

    private static final String CLASS_ASSOCIATED_PERSONS = "ASSOCIATED PERSONS";

    /**
     * SDTMIG-AP 1.0 §2.1.1, "Variables Used in Associated Persons Data" (p. 6–7), the Core column
     * of the Associated Persons variables: {@code APID} Req, {@code RSUBJID} Exp, {@code RDEVID}
     * Perm, {@code SREL} Req ({@link #withAssociatedPersonsCore}).
     */
    static final Map<String, String> ASSOCIATED_PERSONS_CORES = Map.of(VAR_APID, "Req", "RSUBJID",
            "Exp", "RDEVID", "Perm", "SREL", "Req");

    /**
     * <b>Ruling 2 — the published {@code subClass} selects the governing structure.</b> The
     * published variable names for {@code aStructureToken} whose {@code core} satisfies
     * {@code aCorePredicate}, or {@code null} when no declared product has an <em>applicable</em>
     * structure for that token.
     *
     * <h4>The precedence chain, first tier wins per name</h4>
     *
     * <ol>
     * <li>the structures whose {@link StoredDataStructure#subClass()} equals a detected subclass
     * token, one tier per token in {@code aSubclassTokens} order (most specific first);</li>
     * <li>the <b>base</b> structures for the token — those publishing no {@code subClass}.</li>
     * </ol>
     *
     * <p>
     * ⭐ <b>The candidates are pooled across every declared product</b> (plan Phase 8). Specificity
     * decides the chain; the user's product order is the tie-break <em>among equal specificity
     * only</em>. So {@code -mp adam/adamig-1-3,adam/adam-nca-1-0} resolves an NCA dataset's
     * {@code BASIC DATA STRUCTURE} through {@code adam-nca-1-0}'s {@code ADNCA} even though
     * {@code adamig-1-3} — declared first — publishes a base BDS. Before Phase 8 the lookup
     * returned on the first product having <em>any</em> structure for the token and ran the chain
     * inside it, so that declaration silently resolved against the base BDS and the supplement was
     * never consulted. Ruling 2 is about <b>structures</b>, not products.
     * </p>
     *
     * <p>
     * ⚠ The chain <b>governs, it does not replace</b>. A tier claims every name it publishes —
     * whatever that name's {@code core} — and a later tier may neither re-state it nor overrule it;
     * but a name no earlier tier published still resolves from the tier behind it. So with
     * {@code adam-occds-1-1} and a detected {@code ADVERSE EVENT}: {@code --SEQ} is {@code Req}
     * because {@code AE} says so (the base {@code OCCDS} says {@code Cond} and is overruled), while
     * {@code CMTRT} — published only by {@code OCCDS} — is still Required.
     * </p>
     *
     * <p>
     * ⚠⚠ With <b>no</b> detected subclass the chain starts at step 2: <b>base structures only,
     * never the union</b>. That is the majority case, and it is what retires the silent
     * most-strict-wins merge this method used to perform — under which {@code adam-occds-1-1} made
     * {@code AEDECOD} and {@code --SEQ} Required of <em>every</em> occurrence dataset, because
     * <em>some</em> contributing structure said {@code Req}.
     * </p>
     *
     * <p>
     * The union survives <b>only inside one tier</b> — contributors of equal specificity (the same
     * {@code subClass}, or all of them base) — and is still logged there, so a product in which two
     * equally-specific structures genuinely disagree surfaces rather than averaging quietly.
     * </p>
     *
     * <p>
     * ⛔ <b>An empty chain is {@code null}, never an empty list.</b> A token can resolve to
     * structures that are <em>all</em> subclass-specific and none of them the dataset's — e.g.
     * {@code adam-nca-1-0} publishes {@code BASIC DATA STRUCTURE} only as
     * {@code NON-COMPARTMENTAL ANALYSIS}, so a plain BDS dataset has nothing applicable there.
     * Returning {@code List.of()} would say <em>"this structure requires nothing"</em> and pass the
     * rule vacuously; {@code null} says <em>"no such structure here"</em> and lets the Library
     * walks' outer token chain try the next token, then SKIP loudly.
     * </p>
     *
     * <p>
     * ⚠ Since Phase 8 that emptiness is a statement about <b>every</b> declared product, not about
     * the first one to mention the token: the chain is empty only when no declared product
     * publishes an applicable structure. A plain BDS dataset under
     * {@code -mp adam/adam-nca-1-0,adam/adamig-1-3} therefore resolves against {@code adamig-1-3}'s
     * base BDS instead of going {@code null} on {@code adam-nca-1-0}'s subclass-only structure.
     * </p>
     *
     * <p>
     * ⚠⚠ Reads {@code adamProducts} <b>directly</b>, never {@code library}. That is the whole
     * point. On an ADaM run without a CT package the pre-P4 API builder bound {@code library} to
     * the <em>study</em>, whose columns carry no {@code core} attribute — so the domain-keyed
     * {@code getRequiredVariables} returns an empty list for <em>every</em> dataset, {@code ADSL}
     * included, and the rule passes green with the defect present.
     * </p>
     *
     * <p>
     * Ordering mirrors {@code CdiscLibraryMetadataLibrary.fromStoredAdam}: variable sets flattened
     * in declaration order, then sorted by ordinal, so a reported list reads in the standard's own
     * order — now tier by tier, the governing structure's names first. Duplicates are dropped,
     * first occurrence winning.
     * </p>
     */
    private @Nullable List<String> adamNamesWhereCore(String aStructureToken,
            List<String> aSubclassTokens, Predicate<@Nullable String> aCorePredicate)
    {
        if (!hasAdamProduct() || aStructureToken == null)
        {
            return null;
        }
        List<GoverningTier> chain = governingTiers(aStructureToken, aSubclassTokens);
        if (chain.isEmpty())
        {
            return null;
        }
        Set<String> out = new LinkedHashSet<>();
        Set<String> governed = new HashSet<>();
        for (GoverningTier tier : chain)
        {
            if (tier.structures().size() > 1)
            {
                LOGGER.log(System.Logger.Level.INFO,
                        "Structure token {0} maps to {1} equally-specific data structures in {2} "
                                + "({3}, subClass {4}); their published variables are unioned",
                        aStructureToken, tier.structures().size(), tier.cacheKey(),
                        tier.structures().stream()
                                .map(s -> s.structure().name() == null ? "?" : s.structure().name())
                                .toList(),
                        tier.subClass());
            }
            Set<String> claimed = new LinkedHashSet<>();
            for (SourcedStructure sourced : tier.structures())
            {
                StoredDataStructure ds = sourced.structure();
                List<StoredVariable> flattened = new ArrayList<>();
                for (StoredVariableSet set : ds.variableSets())
                {
                    flattened.addAll(set.variables());
                }
                for (StoredVariable v : StandardVariable.byOrdinal(flattened))
                {
                    String name = v.name();
                    if (name == null || governed.contains(name))
                    {
                        // Governed by a more specific tier: its `core` there is the answer, and
                        // this tier may neither re-state nor overrule it. This is the line that
                        // retires most-strict-wins.
                        continue;
                    }
                    claimed.add(name);
                    if (aCorePredicate.test(v.core()))
                    {
                        out.add(name);
                    }
                }
            }
            governed.addAll(claimed);
        }
        return List.copyOf(out);
    }


    /**
     * ⭐⭐ <b>The single entry point to cross-product structure resolution.</b> Pools every declared
     * product's structures for {@code aStructureToken}, runs {@link #governingChain} over the
     * pooled set, appends the supertype tiers of a non-empty specialised chain
     * ({@link #withSupertypeTiers}: MDOCCDS → OCCDS, MDBDS → BDS), announces provenance, and
     * returns the resulting tiers most-specific-first. Empty when no declared product publishes the
     * token at all, and equally empty when the token exists only under subclasses this dataset does
     * not have (plan §3d — that emptiness is a statement about <em>every</em> declared product, and
     * is deliberately not distinguishable from "no product has it": both mean "treat the structure
     * as absent").
     *
     * <p>
     * ⛔⛔ <b>Phase 11 finding F1 — this method exists so there is exactly ONE of it.</b> Phase 8
     * fixed the ordering defect inside {@link #adamNamesWhereCore} only. Its neighbours
     * {@code findStoredDataStructureByClassName} and {@code adamDataStructureFor} had been widened
     * from one product to N in Phase 2 and left as plain first-match-wins walks over the raw
     * published {@code class} string — no specificity, no {@code ADAM_CLASS_ALIASES}, no
     * product-keyed overrides. Measured: {@code -mp adam/adam-nca-1-0,adam/adamig-1-3} on a plain
     * BDS dataset resolved against {@code ADNCA}, while the reverse declaration order resolved
     * against {@code BDS} — the same defect Phase 8 had just retired one method away. Both
     * neighbours now route through here, so "the answer must not depend on declaration order" holds
     * for the domain-keyed accessors too, not only for the structure-keyed ones.
     * </p>
     *
     * @param aStructureToken
     *            a canonical {@link AdamDataStructureDetector#STRUCTURE_TOKENS} token
     * @param aSubclassTokens
     *            the dataset's detected subclass tokens, most specific first; may be empty, in
     *            which case only the base tier can govern
     */
    @Override
    public List<GoverningTier> governingTiers(String aStructureToken, List<String> aSubclassTokens)
    {
        List<SourcedStructure> pooled = adamStructuresForToken(aStructureToken);
        if (pooled.isEmpty())
        {
            return List.of();
        }
        List<GoverningTier> chain = governingChain(pooled, aSubclassTokens);
        if (chain.isEmpty())
        {
            LOGGER.log(System.Logger.Level.INFO,
                    "Structure token {0} exists in the declared product(s) {1} only under "
                            + "subclasses this dataset does not have ({2} published, {3} "
                            + "detected); treating the structure as absent rather than as "
                            + "requiring nothing",
                    aStructureToken,
                    pooled.stream().map(SourcedStructure::cacheKey).distinct().toList(),
                    pooled.stream()
                            .map(s -> s.describe() + " ("
                                    + AdamStructures.subClassOf(s.cacheKey(), s.structure()) + ")")
                            .toList(),
                    aSubclassTokens);
            return List.of();
        }
        chain = withSupertypeTiers(aStructureToken, chain, aSubclassTokens);
        logPooledProvenance(aStructureToken, chain);
        return chain;
    }


    /**
     * {@code PLAN-engine-gap-adam-products-codelists-domain-wildcard} EGA-D8 (EG-CG-AR8-3): a
     * specialised structure's chain followed by the chain of every supertype it specialises
     * ({@link AdamDataStructureDetector#structureSet}) — a medical-device structure is its parent
     * structure plus what the medical-device guide adds. ADaMIG-MD 1.0 §3.1.2 p. 9:31–35
     * (<i>"MDOCCDS supports these analyses by adding SPDEVID as a required identifier and allowing
     * USUBJID to be a conditionally required variable. The rest of MDOCCDS … can be used as
     * documented in ADaM OCCDS"</i>) and §3.1.3 p. 9:73–76 (MDBDS, the same of BDS).
     *
     * <p>
     * The specialised tiers stay first, so they <b>govern</b> the names they publish
     * ({@code SPDEVID}, {@code USUBJID} {@code Cond}, {@code ASEQ}) exactly as a subclass tier
     * governs its base; a name only the parent publishes resolves from the parent's tiers behind
     * them. Before, the device token's own chain was the whole answer once a declared product
     * published it, so an MDOCCDS / MDBDS dataset had no Library type, label, codelist or required
     * variable of its OCCDS / BDS part. A structure already in the chain is not repeated (no
     * structure of today's store reaches two tokens, so the drop is the contract only).
     * </p>
     *
     * <p>
     * ⚠ Only a <b>non-empty</b> chain is layered (EGA-D10): a device token no declared product
     * publishes keeps its empty chain, and the callers' token loop then reads the parent token as
     * before, byte for byte.
     * </p>
     */
    private List<GoverningTier> withSupertypeTiers(String aStructureToken,
            List<GoverningTier> aChain, List<String> aSubclassTokens)
    {
        List<String> set = AdamDataStructureDetector
                .structureSet(aStructureToken.trim().toUpperCase(Locale.ROOT));
        if (set.size() < 2)
        {
            return aChain;
        }
        List<GoverningTier> layered = new ArrayList<>(aChain);
        Set<String> seen = new HashSet<>();
        for (GoverningTier tier : aChain)
        {
            for (SourcedStructure sourced : tier.structures())
            {
                seen.add(sourced.describe());
            }
        }
        for (String supertype : set.subList(1, set.size()))
        {
            for (GoverningTier tier : governingChain(adamStructuresForToken(supertype),
                    aSubclassTokens))
            {
                List<SourcedStructure> fresh = new ArrayList<>();
                for (SourcedStructure sourced : tier.structures())
                {
                    if (seen.add(sourced.describe()))
                    {
                        fresh.add(sourced);
                    }
                }
                if (!fresh.isEmpty())
                {
                    layered.add(new GoverningTier(tier.subClass(), tier.cacheKey(), fresh));
                }
            }
        }
        return List.copyOf(layered);
    }


    @Override
    public List<SourcedStructure> governingStructures(List<String> aStructures,
            List<String> aSubclassTokens)
    {
        for (String token : aStructures)
        {
            if (token == null || token.isBlank())
            {
                continue;
            }
            List<SourcedStructure> out = new ArrayList<>();
            for (GoverningTier tier : governingTiers(token, aSubclassTokens))
            {
                out.addAll(tier.structures());
            }
            if (!out.isEmpty())
            {
                return List.copyOf(out);
            }
        }
        return List.of();
    }


    @Override
    public LibraryTemplates.Candidates templateCandidates(List<String> aStructures,
            List<String> aSubclassTokens,
            Function<SourcedStructure, List<LibraryTemplates.Entry>> aEntries)
    {
        // T2 review H1: the chain stays TIERED (subclass, then base) so ambiguity is judged within
        // one tier and the most specific tier governs — see LibraryTemplates.Candidates#ofTiers.
        List<List<LibraryTemplates.Entry>> own = governingEntryTiers(aStructures, aSubclassTokens,
                aEntries);
        List<List<LibraryTemplates.Entry>> adsl = new ArrayList<>();
        if (!aStructures.contains(AdamDataStructureDetector.ADSL))
        {
            for (GoverningTier tier : governingTiers(AdamDataStructureDetector.ADSL, List.of()))
            {
                adsl.add(entriesOfTier(tier, aEntries));
            }
        }
        // The stems are a naming convention of the IG, published under BDS alone; a column of any
        // structure — a sponsor RANDSDT in ADSL — is governed by them, so they are pooled across
        // every structure of every declared product, declaration order first.
        List<LibraryTemplates.Entry> stems = new ArrayList<>();
        for (DeclaredAdamProduct declared : adamProducts())
        {
            for (StoredDataStructure ds : declared.product().dataStructures())
            {
                stems.addAll(LibraryTemplates
                        .stemsOf(aEntries.apply(new SourcedStructure(declared.cacheKey(), ds))));
            }
        }
        return LibraryTemplates.Candidates.ofTiers(own, adsl, LibraryTemplates.stemsOf(stems));
    }


    /**
     * {@link #governingStructures}, tier by tier: the entries of each tier of the first structure
     * token with a governing chain, most specific tier first; empty when no token has one.
     */
    private List<List<LibraryTemplates.Entry>> governingEntryTiers(List<String> aStructures,
            List<String> aSubclassTokens,
            Function<SourcedStructure, List<LibraryTemplates.Entry>> aEntries)
    {
        for (String token : aStructures)
        {
            if (token == null || token.isBlank())
            {
                continue;
            }
            List<List<LibraryTemplates.Entry>> out = new ArrayList<>();
            boolean anyStructure = false;
            for (GoverningTier tier : governingTiers(token, aSubclassTokens))
            {
                anyStructure |= !tier.structures().isEmpty();
                out.add(entriesOfTier(tier, aEntries));
            }
            if (anyStructure)
            {
                return List.copyOf(out);
            }
        }
        return List.of();
    }


    private static List<LibraryTemplates.Entry> entriesOfTier(GoverningTier aTier,
            Function<SourcedStructure, List<LibraryTemplates.Entry>> aEntries)
    {
        List<LibraryTemplates.Entry> out = new ArrayList<>();
        for (SourcedStructure sourced : aTier.structures())
        {
            out.addAll(aEntries.apply(sourced));
        }
        return out;
    }


    /**
     * The governing chain for {@code aPooled} — the candidate structures for one token, pooled
     * across <b>every</b> declared product in the user's precedence order. One tier per detected
     * subclass token that some structure publishes (in {@code aSubclassTokens} order, most specific
     * first), then a final tier of the base structures (those publishing no {@code subClass}).
     * Empty tiers are omitted, and a structure whose {@code subClass} is <b>not</b> among the
     * detected tokens is excluded altogether — it describes a dataset this is not.
     *
     * <p>
     * ⭐ <b>Specificity is the primary key; the user's product order is only the tie-break among
     * equal specificity</b> (plan Phase 8). Each tier is therefore supplied by exactly one product
     * — {@link #tierAt} picks the first declared product publishing a variable at that level — but
     * <em>different</em> tiers may come from different products, which is the whole point: a
     * supplement's specialisation governs even when the base product is declared first.
     * </p>
     *
     * <p>
     * ⚠ {@code subClass == null} is read as <em>base</em> here, which is right for every product
     * that pairs a base with its specialisations. It is <b>not</b> universally true —
     * {@code adam-adae-1-0}'s {@code ADAE} publishes no {@code subClass} and is emphatically not a
     * base. {@code SUBCLASS_OVERRIDES} supplies the missing value for the two known cases, which is
     * why this method reads its subclass through {@code subClassOf} rather than off the structure
     * directly; that indirection is what keeps {@code ADAE → OCCURRENCE DATA STRUCTURE} from
     * turning every occurrence dataset into an adverse-event one. Since the pool spans products,
     * the subclass is resolved against <b>each structure's own</b> supplying product, so a
     * product-keyed override can never fire on another product's like-named structure.
     * </p>
     */
    private static List<GoverningTier> governingChain(List<SourcedStructure> aPooled,
            List<String> aSubclassTokens)
    {
        List<GoverningTier> chain = new ArrayList<>();
        Set<String> seenTokens = new LinkedHashSet<>();
        for (String raw : aSubclassTokens != null ? aSubclassTokens : List.<String> of())
        {
            if (raw == null || raw.isBlank())
            {
                continue;
            }
            String token = raw.trim().toUpperCase(Locale.ROOT);
            if (!seenTokens.add(token))
            {
                continue;
            }
            GoverningTier tier = tierAt(aPooled, token);
            if (tier != null)
            {
                chain.add(tier);
            }
        }
        GoverningTier base = tierAt(aPooled, null);
        if (base != null)
        {
            chain.add(base);
        }
        return List.copyOf(chain);
    }


    /**
     * The tier for one specificity level: the structures at that level published by the <b>first
     * declared product</b> that publishes any with a variable (else by the first declared product
     * that publishes any), or {@code null} when no pooled structure sits at the level.
     *
     * <p>
     * ⚠ An empty structure is no description: ADaMIG 1.3 publishes a {@code TIME-TO-EVENT}
     * structure with no variable set, and as the first declared product it used to supply the whole
     * TTE tier, so {@code -mp adam/adamig-1-3,adam/adam-tte-1-0} never consulted ADaM-TTE 1.0's
     * variables (BACKLOG, LOW batch B16). It loses the tie-break to a product that publishes one.
     * </p>
     *
     * <p>
     * ⚠⚠ <b>This is where ruling 1 lives after Phase 8.</b> Product order no longer decides which
     * product answers a <em>token</em> — that would hide a supplement's specialisation behind a
     * base product declared first. It decides which product answers a <em>specificity level</em>,
     * i.e. it is a tie-break between descriptions that are equally entitled to speak. When a later
     * product loses that tie-break it is logged, so the suppression is traceable rather than
     * silent.
     * </p>
     *
     * @param aPooled
     *            candidate structures for one token, in declared-product order
     * @param aSubClass
     *            the canonicalised subclass token, or {@code null} for the base level
     */
    private static @Nullable GoverningTier tierAt(List<SourcedStructure> aPooled,
            @Nullable String aSubClass)
    {
        Map<String, List<SourcedStructure>> byProduct = new LinkedHashMap<>();
        for (SourcedStructure sourced : aPooled)
        {
            if (Objects.equals(aSubClass,
                    AdamStructures.subClassOf(sourced.cacheKey(), sourced.structure())))
            {
                byProduct.computeIfAbsent(sourced.cacheKey(), _ -> new ArrayList<>()).add(sourced);
            }
        }
        if (byProduct.isEmpty())
        {
            return null;
        }
        // A product whose structures at this level publish no variable describes nothing there
        // (ADaMIG 1.3 publishes an empty TTE, so declared before ADaM-TTE 1.0 it hid that
        // product's whole TTE tier): the first declared product that publishes a variable at the
        // level governs it, the first declared one only when none does.
        Map.Entry<String, List<SourcedStructure>> winner = byProduct.entrySet().stream()
                .filter(e -> e.getValue().stream().anyMatch(StoreStandardsView::publishesVariables))
                .findFirst().orElse(byProduct.entrySet().iterator().next());
        if (byProduct.size() > 1)
        {
            LOGGER.log(System.Logger.Level.INFO,
                    "{0} declared products publish an equally-specific data structure (subClass "
                            + "{1}); {2} governs it by declaration order (the first that publishes "
                            + "a variable there) and {3} is not consulted at that specificity",
                    byProduct.size(), aSubClass != null ? aSubClass : "<base>", winner.getKey(),
                    byProduct.keySet().stream().filter(k -> !k.equals(winner.getKey())).toList());
        }
        return new GoverningTier(aSubClass, winner.getKey(), List.copyOf(winner.getValue()));
    }


    /** Whether {@code aSourced}'s structure publishes at least one variable. */
    private static boolean publishesVariables(SourcedStructure aSourced)
    {
        return aSourced.structure().variableSets().stream().anyMatch(s -> !s.variables().isEmpty());
    }


    /**
     * Announces a resolved chain whose tiers were supplied by <b>more than one</b> declared
     * product, naming the product behind every contributing structure.
     *
     * <p>
     * ⚠⚠ <b>Provenance must survive pooling.</b> Before Phase 8 one answer came from one product
     * and the cache key on the match was the whole story. A pooled answer can mix products — the
     * governing tier from a supplement, the base behind it from the IG — and a finding that names
     * no product is not traceable back to the metadata that produced it. Single-product chains are
     * left unlogged: they are the overwhelming majority and their provenance is already the run's
     * single declared product.
     * </p>
     */
    private static void logPooledProvenance(String aStructureToken, List<GoverningTier> aChain)
    {
        if (aChain.stream().map(GoverningTier::cacheKey).distinct().count() < 2)
        {
            return;
        }
        List<String> contributors = new ArrayList<>();
        for (GoverningTier tier : aChain)
        {
            for (SourcedStructure sourced : tier.structures())
            {
                contributors.add(sourced.describe() + " ("
                        + (tier.subClass() != null ? tier.subClass() : "base") + ")");
            }
        }
        LOGGER.log(System.Logger.Level.INFO,
                "Structure token {0} resolves across {1} declared products; contributing "
                        + "structures, most specific first: {2}",
                aStructureToken, aChain.stream().map(GoverningTier::cacheKey).distinct().count(),
                contributors);
    }


    /**
     * Every {@link StoredDataStructure} any declared product publishes for {@code aStructureToken},
     * <b>pooled across all of them</b> and carrying each one's supplying product. Structures appear
     * in declared-product order, and within a product in the product's own order. Empty when no
     * declared product defines a structure for the token.
     *
     * <p>
     * ⛔ <b>Phase 8 — this method used to stop at the first product that yielded anything</b>, and
     * the subclass chain then ran inside that one product. With
     * {@code -mp adam/adamig-1-3,adam/adam-nca-1-0} and the token {@code BASIC DATA STRUCTURE},
     * {@code adamig-1-3}'s base BDS matched, the method returned, and {@code adam-nca-1-0}'s
     * {@code ADNCA} was <em>never seen</em> — an NCA dataset silently resolved against the base
     * structure. It only looked correct for {@code OCCDS} because {@code adamig-1-3} publishes no
     * occurrence structure at all. Pooling is what makes ruling 2 a statement about structures
     * rather than about products; ruling 1 survives as {@link #tierAt}'s tie-break among equal
     * specificity.
     * </p>
     *
     * <p>
     * ⚠⚠ <b>The alias map is mandatory, not a convenience.</b> The {@code class} strings were
     * renamed at {@code adamig-1-3}: {@code 1-0}/{@code 1-1}/{@code 1-2} spell them {@code ADSL}
     * and {@code BDS}, {@code 1-3} spells them {@code SUBJECT LEVEL ANALYSIS DATASET} and
     * {@code BASIC DATA STRUCTURE} (and {@code adam-occds-1-0} spells its {@code OCCDS} where
     * {@code adam-occds-1-1} spells {@code OCCURRENCE DATA STRUCTURE}). A resolver keyed on the raw
     * string alone answers {@code 1-3} and returns silently nothing for the three older versions —
     * the same silent-empty failure the {@code lint-rules.py} version-key bug produced, which went
     * unnoticed from the day it was written.
     * </p>
     */
    private List<SourcedStructure> adamStructuresForToken(String aStructureToken)
    {
        String token = aStructureToken.trim().toUpperCase(Locale.ROOT);
        List<SourcedStructure> pooled = new ArrayList<>();
        for (DeclaredAdamProduct declared : adamProducts)
        {
            for (StoredDataStructure ds : declared.product().dataStructures())
            {
                if (token.equals(AdamStructures.structureTokenOf(declared.cacheKey(), ds)))
                {
                    pooled.add(new SourcedStructure(declared.cacheKey(), ds));
                }
            }
        }
        return List.copyOf(pooled);
    }


    /**
     * Algorithm-B name filter by {@code core} attribute. Builds the IG-base + Model-merge resolved
     * list ({@link #buildResolvedSdtm}) and keeps the substituted names whose {@code core}
     * attribute satisfies {@code aCorePredicate}, preserving merge order.
     */
    private List<String> resolvedNamesWhereCore(String aDomain,
            Predicate<@Nullable String> aCorePredicate,
            Function<String, @Nullable String> aIgAbsentClass)
    {
        List<String> out = new ArrayList<>();
        for (StandardVariable v : buildResolvedSdtm(aDomain, aIgAbsentClass))
        {
            if (aCorePredicate.test(v.attributes().get("core")))
            {
                out.add(v.name());
            }
        }
        return Collections.unmodifiableList(out);
    }


    /**
     * EC-13 — the union of variable NAMES across every dataset the loaded SDTM IG product defines.
     * Walks {@code sdtmProduct.classes() → StoredClass.datasets() → StoredDataset.variables() →
     * name()} into an order-preserving {@code LinkedHashSet}, mirroring the Python reference
     * engine's {@code variable_names} (union of names over {@code variables_metadata}).
     *
     * @return the order-preserving union, or {@code null} when the library failed to load or no
     *         SDTM IG product is configured (⇒ the {@code variable_names} operation SKIPs the rule)
     */
    @Override
    public @Nullable List<String> standardVariableNames()
    {
        if (cdashProduct != null)
        {
            return cdashFieldNames();
        }
        if (sdtmProduct == null)
        {
            return null;
        }
        Set<String> names = new LinkedHashSet<>();
        for (StoredClass klass : sdtmProduct.classes())
        {
            for (StoredDataset ds : klass.datasets())
            {
                for (StoredVariable v : ds.variables())
                {
                    if (v.name() != null)
                    {
                        names.add(v.name());
                    }
                }
            }
        }
        return List.copyOf(names);
    }


    /**
     * EC-14 layer (i) — the canonical union of standard dataset (domain) NAMES: the IG product's
     * datasets ({@code sdtmProduct.classes() → StoredClass.datasets() → name()}) unioned with the
     * SDTM Model product's top-level datasets ({@code sdtmModelProduct.datasets() → name()}),
     * preserving order via a {@code LinkedHashSet}. Mirrors the Python reference engine's
     * {@code standard_domains} ({@code standard ∪ model dataset_names}).
     *
     * @return the order-preserving union, or {@code null} when the library failed to load or no
     *         SDTM IG product is configured (⇒ the {@code standard_domains} operation SKIPs the
     *         rule; e.g. an ADaM run, which carries no SDTM product, until P5b)
     */
    @Override
    public @Nullable List<String> standardDatasetNames()
    {
        if (cdashProduct != null)
        {
            // CE-D3: the CDASH IG's domain codes, a scenario-only domain included (the IG defines
            // it); no model product is bound in CDASH mode, so nothing is unioned
            return List.copyOf(cdashDomains.keySet());
        }
        if (sdtmProduct == null)
        {
            return null;
        }
        Set<String> names = new LinkedHashSet<>();
        for (StoredClass klass : sdtmProduct.classes())
        {
            for (StoredDataset ds : klass.datasets())
            {
                if (ds.name() != null)
                {
                    names.add(ds.name());
                }
            }
        }
        if (sdtmModelProduct != null)
        {
            for (StoredDataset ds : sdtmModelProduct.datasets())
            {
                if (ds.name() != null)
                {
                    names.add(ds.name());
                }
            }
        }
        return List.copyOf(names);
    }


    /**
     * {@link #standardVariableNames()} of a CDASH-mode view: the union of every domain-level field
     * name and every scenario field name of the bound CDASH IG, in product order. A template field
     * ({@code [VSTESTCD]_VSORRES}, a scenario's horizontal shape) names no variable and is left
     * out.
     */
    private List<String> cdashFieldNames()
    {
        Set<String> names = new LinkedHashSet<>();
        for (CdashDomain domain : cdashDomains.values())
        {
            domain.fields().forEach(f -> addFieldName(names, f.name()));
            for (StoredScenario sc : domain.scenarios())
            {
                sc.fields().forEach(f -> addFieldName(names, f.name()));
            }
        }
        return List.copyOf(names);
    }


    private static void addFieldName(Set<String> aNames, @Nullable String aName)
    {
        if (aName != null && !aName.isBlank() && aName.indexOf('[') < 0)
        {
            aNames.add(aName);
        }
    }


    /**
     * Resolves the SDTM/SDTMIG model-side allowed variables for the given dataset, mirroring
     * Python's {@code get_variables_metadata_from_standard_model}. Returns the rich
     * {@code StandardVariable} list (substituted name + full attribute map) so callers can project
     * to either name-only or Python-{@code variables_metadata}-shaped output.
     */
    private List<StandardVariable> buildResolvedSdtm(String aOriginalDomain,
            Function<String, @Nullable String> aIgAbsentClass)
    {
        // Step 1 — Effective domain: SUPP/SQ → SUPPQUAL, AP* → strip prefix — the one shared
        // ladder (F-corej-L2-06); `canonicalSdtmDomain` is its name-only projection. An AP--
        // dataset the IG defines under its own name (SDTMIG-AP's APDM / APRELSUB, composed into an
        // SDTMIG 3.2-3.4 run by BaseIgView) is its own domain: the IG's definition answers it.
        SdtmDomainCanonicalisation canon = SdtmDomainCanonicalisation.of(aOriginalDomain,
                this::sdtmProductHasDomain);
        boolean addAP = canon.addAP();
        String effectiveDomain = canon.effectiveDomain();
        String wildcardDomain = canon.wildcardDomain();

        // Step 2 — Class resolution.
        // Special case: SUPP-prefixed and SQ-prefixed domains route to the SUPPQUAL variable set
        // via Fix #61's three-tier cascade — IG SUPPQUAL dataset → SDTM Model RELATIONSHIP class
        // → canonical hard-coded list. The cascade short-circuits the rest of the resolver
        // (steps 3–6) because SUPPQUAL is non-detectable, has no `--`-substituting variable
        // names, and produces a closed allowed-variable list directly.
        // Non-custom: product reverse-walk by domain.
        // Custom (a domain the run's IG does not define): the scope ladder over the dataset's own
        // columns when the caller has the dataset (customDomainClass, PLAN-custom-domain-model-walk
        // S1); the library-view sniff otherwise.
        String className;
        if (DOMAIN_SUPPQUAL.equals(effectiveDomain))
        {
            return resolveSuppQualVariables(wildcardDomain, addAP);
        }
        else
        {
            boolean isCustom = !sdtmProductHasDomain(effectiveDomain);
            if (!isCustom)
            {
                className = sdtmClassForDomain(effectiveDomain);
            }
            else
            {
                className = aIgAbsentClass.apply(aOriginalDomain);
            }
        }
        if (className == null || className.isEmpty())
        {
            return List.<StandardVariable> of();
        }

        // Step 3 — Walk the product class for variables (with detectable-class GenObs merging).
        // className is non-null here (guarded above), so ctClassName (poly-null) returns non-null.
        String classNameNorm = Objects.requireNonNull(ctClassName(className));
        StoredClass klass = findBaseClassByName(classNameNorm);
        if (klass == null)
        {
            return List.<StandardVariable> of();
        }
        boolean detectable = isDetectableClass(classNameNorm);
        List<StoredVariable> identifiers = new ArrayList<>();
        List<StoredVariable> classVars = StandardVariable.byOrdinal(klass.classVariables());
        List<StoredVariable> timing = new ArrayList<>();

        if (detectable)
        {
            // For detectable classes, identifiers + timing come from GENERAL OBSERVATIONS when
            // present in the loaded product. The IG class's own classVariables list typically
            // already includes the General-Observations vars for self-contained IG products
            // (the dedupe pass below keeps the result correct).
            StoredClass genObs = findBaseClassByName("GENERAL OBSERVATIONS");
            if (genObs != null)
            {
                for (StoredVariable v : genObs.classVariables())
                {
                    String role = v.role();
                    if (ROLE_IDENTIFIER.equalsIgnoreCase(role))
                    {
                        identifiers.add(v);
                    }
                    else if ("Timing".equalsIgnoreCase(role))
                    {
                        timing.add(v);
                    }
                }
            }
            // For FINDINGS ABOUT, merge FINDINGS class variables around --TEST. This produces a
            // mixed-ordinal sequence (FA --OBJ between FINDINGS --TEST and --ORRES) — must NOT be
            // re-sorted afterwards.
            if (CLASS_FINDINGS_ABOUT.equals(classNameNorm))
            {
                StoredClass findings = findBaseClassByName("FINDINGS");
                if (findings != null)
                {
                    classVars = mergeFindingsAboutClassVariables(findings.classVariables(),
                            classVars);
                }
            }
        }

        // Step 4 — AP shimming: the ASSOCIATED PERSONS identifiers (excluding USUBJID) are NOT
        // merged into the identifiers by ordinal — that class's ordinals count within the class
        // (SAP-F11) — but placed on the finished walk (placeAssociatedPersonsIdentifiers).
        List<StoredVariable> apVars = addAP ? associatedPersonsVariables()
                : List.<StoredVariable> of();

        // Sort identifiers and timing by ordinal. classVars is intentionally not re-sorted —
        // either it was already sorted at construction (non-detectable / non-FA paths) or the
        // FA merge has produced an order that should be preserved.
        identifiers = StandardVariable.byOrdinal(identifiers);
        timing = StandardVariable.byOrdinal(timing);

        // Step 5 — Substitute `--` in model-derived names so the merge can match by substituted
        // name. Mirrors Python's `replace_variable_wildcards(var_list, original_domain, ...)`
        // call before the IG-override merge.
        Function<StoredVariable, Provenance> modelTag = modelTag(classNameNorm, detectable);
        List<StandardVariable> idList = substituteAndResolve(identifiers, wildcardDomain,
                classNameNorm, modelTag);
        List<StandardVariable> apList = substituteAndResolve(apVars, wildcardDomain, classNameNorm,
                apTag(modelTag));
        List<StandardVariable> classList = substituteAndResolve(classVars, wildcardDomain,
                classNameNorm, findingsAboutTag(classNameNorm, modelTag));
        List<StandardVariable> timingList = substituteAndResolve(timing, wildcardDomain,
                classNameNorm, modelTag);

        // Step 6 — IG-override merge (Fix #42 Phase 2 step 3). Custom domains skip this step
        // (Python: `if is_custom: variables_metadata = model_variables`); their model-derived
        // list is the final answer.
        // ⚠ This used to read `!DOMAIN_SUPPQUAL.equals(effectiveDomain) && …`. That term predates
        // Fix #61's SUPPQUAL short-circuit in step 2 above, which RETURNS for a SUPPQUAL effective
        // domain (and `effectiveDomain` is never reassigned in between), so it was provably dead
        // — Error Prone [AlreadyChecked]. Dropping it does not change the value of `isCustom`, and
        // SUPPQUAL does NOT lose the IG-override merge: it never reaches step 6 at all, because
        // resolveSuppQualVariables IS its answer. Restore the term only together with removing
        // that early return.
        boolean isCustom = !sdtmProductHasDomain(effectiveDomain);
        if (!isCustom)
        {
            StoredDataset igDataset = findStoredDatasetByDomain(effectiveDomain);
            if (igDataset != null)
            {
                List<StandardVariable> igList = substituteAndResolve(
                        StandardVariable.byOrdinal(igDataset.variables()), wildcardDomain,
                        tag(Tier.IG_DATASET, sdtmProduct));
                if (detectable)
                {
                    // DETECTABLE_CLASSES: merge IG into model-derived list. Override-by-name;
                    // insert-by-role for IG-only variables. Mirrors Python
                    // sdtm_utilities.py:178-212.
                    return placeAssociatedPersonsIdentifiers(
                            mergeIgOverride(idList, classList, timingList, igList), apList);
                }
                else
                {
                    // Non-detectable, non-custom: just IG variables (with the AP identifiers for
                    // an AP-- dataset, e.g. APDM where the run reads no SDTMIG-AP definition of
                    // it). Mirrors Python sdtm_utilities.py:213-230, except for the AP order
                    // (SAP-F11).
                    return placeAssociatedPersonsIdentifiers(dedupeByNameKeepFirst(igList),
                            substituteAndResolve(apVars, wildcardDomain,
                                    apTag(tag(Tier.IG_DATASET, sdtmProduct))));
                }
            }
            // No IG dataset found — fall through to model-derived output. (SUPPQUAL routes here
            // since SUPPQUAL is a class without a single owning dataset.)
        }

        // Custom domain (or non-custom with no IG dataset entry): emit the model-derived list.
        return placeAssociatedPersonsIdentifiers(flattenUniqueByName(idList, classList, timingList),
                apList);
    }


    /**
     * Pure-Model resolver mirroring Python's {@code get_variables_metadata_from_standard_model}
     * (algorithm A). Differs from {@link #buildResolvedSdtm} (algorithm B) in two ways:
     * <ul>
     * <li>The model-side base walk is <em>not</em> overwritten by the IG dataset variables
     * ({@code mergeIgOverride} is never called).</li>
     * <li>Non-detectable, non-custom domains resolve via a three-tier Model-first fallback — Model
     * class {@code classVariables} → Model domain {@code datasetVariables} → IG domain
     * {@code datasetVariables} — instead of returning the pure IG dataset variables.</li>
     * </ul>
     *
     * <p>
     * The class <em>name</em> is still resolved from the IG ({@link #sdtmClassForDomain}); only the
     * variables are sourced from the Model. A domain the IG does not define is classified from the
     * dataset's own columns via the scope ladder ({@code customDomainClass}) and emits the Model
     * walk of that class. SUPP/SQ domains short-circuit to the bound Model's own {@code SUPPQUAL}
     * dataset ({@link #resolveSuppQualModelVariables},
     * {@code PLAN-engine-gap-model-column-order-supp-relrec} MCO-D1: SDTM 1.4+ lists {@code APID}
     * and {@code POOLID}, 2.0+ {@code SPDEVID}, which the IGs' SUPPQUAL tables do not), as every
     * other non-detectable dataset reads its Model table; only a Model without one falls back to
     * algorithm B's {@link #resolveSuppQualVariables} cascade. An {@code AP--} dataset the Model
     * defines under its own name ({@code APRELSUB}, SDTM 1.4–2.1) walks that Model dataset
     * (MCO-D16); every other {@code AP--} dataset walks its parent.
     * </p>
     *
     * <p>
     * Feeds {@code getStandardModelVariables} (names) and {@code getStandardModelVariablesDetailed}
     * (attribute maps).
     * </p>
     *
     * <p>
     * EC-85 — the walk takes an optional <b>forced</b> observation class.
     * </p>
     *
     * @param aForcedClass
     *            when non-null, replaces the domain-derived class (step 2) with this normalised
     *            class name. Step 1 (SUPP/SQ → SUPPQUAL, AP* → strip prefix, {@code addAP}) and the
     *            {@code --} substitution stay driven by the dataset's <em>own</em> domain — that is
     *            what makes an EVENTS walk asked from {@code BW} answer {@code BWTERM}. A SUPPQUAL
     *            table short-circuits before the class is consulted (D-3). A forced class never
     *            falls to the domain-keyed non-detectable tiers 2/3 (D-2): those are keyed on the
     *            <em>domain</em> and would hand back this dataset's own variables.
     * @param aIgAbsentClass
     *            the caller's class of a domain the IG does not define; applied only when the IG
     *            does not define the domain and no class is forced
     */
    private List<StandardVariable> buildResolvedSdtmModel(String aOriginalDomain,
            @Nullable String aForcedClass, Function<String, @Nullable String> aIgAbsentClass)
    {
        // Step 1 — Effective domain: SUPP/SQ → SUPPQUAL, AP* → strip prefix — the one shared
        // ladder (F-corej-L2-06). ⚑ The plain ladder, unlike buildResolvedSdtm's: an AP-- dataset
        // the IG defines under its own name (SDTMIG-AP's APDM) has no Model class or dataset of
        // its own to walk, and SDTMIG-AP 1.0 §2.1 parallels it with its subject domain, so its
        // model side stays the parent's walk with the Associated Persons variables placed.
        SdtmDomainCanonicalisation canon = SdtmDomainCanonicalisation.of(aOriginalDomain);
        boolean addAP = canon.addAP();
        String effectiveDomain = canon.effectiveDomain();
        String wildcardDomain = canon.wildcardDomain();
        if (addAP && aForcedClass == null && !DOMAIN_SUPPQUAL.equals(effectiveDomain))
        {
            // MCO-D16: the Model's own dataset of an AP-- name it defines (APRELSUB, SDTM 1.4-2.1:
            // STUDYID APID RSUBJID RDEVID SREL) is that dataset's walk; RELSUB's with the AP
            // variables placed would carry RELSUB's POOLID, which no APRELSUB table lists.
            StoredDataset own = findModelDatasetByDomain(aOriginalDomain);
            if (own != null && !own.variables().isEmpty())
            {
                return assembleNonDetectable(own.variables(), aOriginalDomain, false,
                        tag(Tier.MODEL_DATASET, sdtmModelProduct));
            }
        }

        // Step 2 — Class resolution (SUPPQUAL short-circuit, IG class name, custom-domain ladder).
        // Identical to buildResolvedSdtm except the SUPPQUAL branch (MCO-D1).
        String className;
        boolean isCustom;
        if (DOMAIN_SUPPQUAL.equals(effectiveDomain))
        {
            // D-3: a SUPP-- table has no general observation class; the forced class is ignored.
            // MCO-D1: the pure Model walk is the bound Model's SUPPQUAL dataset.
            return resolveSuppQualModelVariables(wildcardDomain, addAP);
        }
        if (aForcedClass != null)
        {
            // D-1: the class is the caller's, everything derived from the domain stays.
            className = aForcedClass;
        }
        else
        {
            isCustom = !sdtmProductHasDomain(effectiveDomain);
            if (!isCustom)
            {
                className = sdtmClassForDomain(effectiveDomain);
            }
            else
            {
                className = aIgAbsentClass.apply(aOriginalDomain);
            }
        }
        if (className == null || className.isEmpty())
        {
            return List.<StandardVariable> of();
        }
        String classNameNorm = Objects.requireNonNull(ctClassName(className));

        if (isDetectableClass(classNameNorm))
        {
            // Detectable (or custom resolving to a detectable class): pure Model walk.
            return modelDetectableWalk(classNameNorm, wildcardDomain, addAP);
        }
        if (aForcedClass != null)
        {
            // D-2: tiers 2 and 3 below are DOMAIN-keyed and would return this dataset's own
            // variables under another class's name. A forced non-detectable class answers with
            // its own classVariables or nothing.
            StoredClass forced = findBaseClassByName(classNameNorm);
            List<StoredVariable> forcedVars = forced == null ? List.<StoredVariable> of()
                    : forced.classVariables();
            return forcedVars.isEmpty() ? List.<StandardVariable> of()
                    : assembleNonDetectable(forcedVars, wildcardDomain, addAP,
                            modelTag(classNameNorm, false));
        }

        // Non-detectable. Custom domains resolving to a non-detectable class emit the Model
        // class's classVariables directly (Python: custom → model walk). For both custom and
        // standard non-detectable domains the three-tier fallback below applies; the only
        // difference is that a custom domain has no IG dataset (tier 3 yields nothing), which is
        // the correct Python behaviour (custom → model only).
        StoredClass klass = findBaseClassByName(classNameNorm);
        List<StoredVariable> classVars = klass == null ? List.<StoredVariable> of()
                : klass.classVariables();
        if (!classVars.isEmpty())
        {
            return assembleNonDetectable(classVars, wildcardDomain, addAP,
                    modelTag(classNameNorm, false));
        }
        // Tier 2 — Model domain datasetVariables.
        StoredDataset modelDataset = findModelDatasetByDomain(effectiveDomain);
        if (modelDataset != null && !modelDataset.variables().isEmpty())
        {
            return assembleNonDetectable(modelDataset.variables(), wildcardDomain, addAP,
                    tag(Tier.MODEL_DATASET, sdtmModelProduct));
        }
        // Tier 3 — IG domain datasetVariables.
        StoredDataset igDataset = findStoredDatasetByDomain(effectiveDomain);
        if (igDataset != null && !igDataset.variables().isEmpty())
        {
            return assembleNonDetectable(igDataset.variables(), wildcardDomain, addAP,
                    tag(Tier.IG_DATASET_AS_MODEL, sdtmProduct));
        }
        return List.<StandardVariable> of();
    }


    /**
     * Pure-Model detectable-class walk (algorithm A): build the identifier / class / timing buckets
     * from the Model base ({@link #findBaseClassByName}), merge GENERAL OBSERVATIONS identifiers
     * and timing, splice FINDINGS around {@code --TEST} for FINDINGS ABOUT, substitute {@code --},
     * flatten with dedupe, and optionally place the ASSOCIATED PERSONS identifiers
     * ({@link #placeAssociatedPersonsIdentifiers}). Never consults the IG dataset variables.
     */
    private List<StandardVariable> modelDetectableWalk(String aClassNameNorm,
            String aWildcardDomain, boolean aAddAP)
    {
        StoredClass klass = findBaseClassByName(aClassNameNorm);
        if (klass == null)
        {
            return List.<StandardVariable> of();
        }
        List<StoredVariable> identifiers = new ArrayList<>();
        List<StoredVariable> classVars = StandardVariable.byOrdinal(klass.classVariables());
        List<StoredVariable> timing = new ArrayList<>();

        StoredClass genObs = findBaseClassByName("GENERAL OBSERVATIONS");
        if (genObs != null)
        {
            for (StoredVariable v : genObs.classVariables())
            {
                String role = v.role();
                if (ROLE_IDENTIFIER.equalsIgnoreCase(role))
                {
                    identifiers.add(v);
                }
                else if ("Timing".equalsIgnoreCase(role))
                {
                    timing.add(v);
                }
            }
        }
        if (CLASS_FINDINGS_ABOUT.equals(aClassNameNorm))
        {
            StoredClass findings = findBaseClassByName("FINDINGS");
            if (findings != null)
            {
                classVars = mergeFindingsAboutClassVariables(findings.classVariables(), classVars);
            }
        }
        identifiers = StandardVariable.byOrdinal(identifiers);
        timing = StandardVariable.byOrdinal(timing);

        Function<StoredVariable, Provenance> modelTag = modelTag(aClassNameNorm, true);
        List<StandardVariable> idList = substituteAndResolve(identifiers, aWildcardDomain,
                aClassNameNorm, modelTag);
        List<StandardVariable> classList = substituteAndResolve(classVars, aWildcardDomain,
                aClassNameNorm, findingsAboutTag(aClassNameNorm, modelTag));
        List<StandardVariable> timingList = substituteAndResolve(timing, aWildcardDomain,
                aClassNameNorm, modelTag);
        List<StandardVariable> apList = aAddAP
                ? substituteAndResolve(associatedPersonsVariables(), aWildcardDomain,
                        aClassNameNorm, apTag(modelTag))
                : List.<StandardVariable> of();
        return placeAssociatedPersonsIdentifiers(flattenUniqueByName(idList, classList, timingList),
                apList);
    }


    /**
     * Non-detectable assembly tail shared by the three Model-first fallback tiers of
     * {@link #buildResolvedSdtmModel}: sort by ordinal, substitute {@code --}, dedupe, and
     * optionally place the ASSOCIATED PERSONS identifiers (minus USUBJID;
     * {@link #placeAssociatedPersonsIdentifiers}). Mirrors Python's non-detectable branches in
     * {@code get_variables_metadata_from_standard_model}, except for the AP order (SAP-F11).
     */
    private List<StandardVariable> assembleNonDetectable(List<StoredVariable> aVars,
            String aWildcardDomain, boolean aAddAP, Function<StoredVariable, Provenance> aTag)
    {
        List<StandardVariable> walk = dedupeByNameKeepFirst(
                substituteAndResolve(StandardVariable.byOrdinal(aVars), aWildcardDomain, aTag));
        if (!aAddAP)
        {
            return walk;
        }
        return placeAssociatedPersonsIdentifiers(walk,
                substituteAndResolve(associatedPersonsVariables(), aWildcardDomain, apTag(aTag)));
    }


    /**
     * The ASSOCIATED PERSONS class variables an {@code AP--} walk gains — every one but
     * {@code USUBJID} — in the class's own ordinal order, from the base class (the Model first),
     * with their SDTMIG-AP 1.0 §2.1.1 Cores; empty when the class is unreachable. Placed by
     * {@link #placeAssociatedPersonsIdentifiers}.
     */
    private List<StoredVariable> associatedPersonsVariables()
    {
        List<StoredVariable> out = new ArrayList<>();
        for (StoredVariable v : associatedPersonsClass)
        {
            if (!VAR_USUBJID.equalsIgnoreCase(v.name()))
            {
                out.add(v);
            }
        }
        return out;
    }


    /**
     * The ASSOCIATED PERSONS class's variables in ordinal order, each given its SDTMIG-AP 1.0
     * §2.1.1 Core ({@link #withAssociatedPersonsCore}); empty for {@code null}.
     */
    private static List<StoredVariable> associatedPersonsClassOf(@Nullable StoredClass aClass)
    {
        if (aClass == null)
        {
            return List.of();
        }
        List<StoredVariable> out = new ArrayList<>();
        for (StoredVariable v : StandardVariable.byOrdinal(aClass.classVariables()))
        {
            out.add(withAssociatedPersonsCore(v));
        }
        return List.copyOf(out);
    }


    /**
     * {@code aVariable} with the Core SDTMIG-AP 1.0 §2.1.1 ("Variables Used in Associated Persons
     * Data") gives it ({@link #ASSOCIATED_PERSONS_CORES}); {@code aVariable} itself when the table
     * names no Core for it or the store publishes one (the published Core stands).
     *
     * <p>
     * The SDTM Model's ASSOCIATED PERSONS class publishes no Core — no Model variable does — and
     * the real IGs carry no such class. Without the guide's Cores every {@code AP--} walk held
     * {@code APID}, {@code RSUBJID} and {@code SREL} as variables of no Core, so the rules that
     * read the IG's Req / Exp / Perm lists took them for model variables added to a standard domain
     * (FDA / PMDA-SD1076 on every conforming {@code AP--} dataset).
     * </p>
     */
    static StoredVariable withAssociatedPersonsCore(StoredVariable aVariable)
    {
        String core = aVariable.name() == null ? null
                : ASSOCIATED_PERSONS_CORES.get(aVariable.name().toUpperCase(Locale.ROOT));
        if (core == null || aVariable.core() != null)
        {
            return aVariable;
        }
        return new StoredVariable(aVariable.name(), aVariable.label(), aVariable.ordinal(), core,
                aVariable.role(), aVariable.simpleDatatype(), aVariable.description(),
                aVariable.valueList(), aVariable.describedValueDomain(),
                aVariable.codelistSubmissionValues(), aVariable.roleDescription(),
                aVariable.definition(), aVariable.notes(), aVariable.examples(),
                aVariable.usageRestrictions(), aVariable.variableCcode(), aVariable.codelistIds());
    }


    /**
     * Places the ASSOCIATED PERSONS identifiers on an {@code AP--} dataset's finished walk in the
     * order SDTMIG-AP 1.0 §2.1.1 gives them (SAP-F11): {@code APID} right after {@code DOMAIN}
     * (after {@code STUDYID} when the walk has no {@code DOMAIN}, first when it has neither), and
     * the others ({@code RSUBJID, RDEVID, SREL}, in the class's order) right after the walk's last
     * {@code Identifier}-role variable — so {@code --SEQ} and the other general identifiers precede
     * them, as in the table ({@code STUDYID, DOMAIN, APID, --SEQ, RSUBJID, RDEVID, SREL}) and in
     * every example of the guide (APSC: {@code SCSEQ, SCGRPID, RSUBJID}; APDM:
     * {@code APID, RSUBJID, SREL, AGE}).
     *
     * <p>
     * ⚠ The ASSOCIATED PERSONS ordinals count within that class ({@code APID} 1, {@code RSUBJID} 2,
     * …), never among the general identifiers: sorting the two classes together by ordinal answered
     * {@code STUDYID, APID, DOMAIN, RSUBJID, USUBJID, RDEVID, …}, and appending them answered an
     * APDM with {@code APID} after {@code AGE}.
     * </p>
     *
     * <p>
     * A name the walk already holds keeps the walk's entry and position, except {@code APID}: the
     * class's {@code APID} replaces a general-identifier one (SDTM Model 1.5–1.8 list {@code APID}
     * among GENERAL OBSERVATIONS), which is the entry the ordinal merge kept too.
     * </p>
     *
     * <p>
     * {@code USUBJID} and {@code SPDEVID} leave the walk: SDTMIG-AP 1.0 §2.1, "The structure of AP
     * domains is therefore the same as those for study subject domains, with the exception of
     * variables that are only applicable to study subjects (such as the identifiers USUBJID and
     * SPDEVID)." With them the walk made {@code USUBJID} (Req in every parent IG dataset) a
     * required variable of every conforming {@code AP--} dataset. Only the two the guide names
     * leave ({@code POOLID}, {@code NHOID}, {@code FETUSID}, {@code FOCID} stay — the reading of
     * {@code COREJ-SDTM-5608}, Q140). An {@code SQAP--} supplement is no {@code AP--} walk and
     * keeps {@code USUBJID} as a permissible column
     * ({@link #withSubjectOnlyIdentifiersPermissible}: the guide's {@code sqapae} example prints it
     * null, its {@code sqapmh} example omits it).
     * </p>
     *
     * @param aWalk
     *            the finished walk, without the ASSOCIATED PERSONS variables
     * @param aAp
     *            the ASSOCIATED PERSONS variables, resolved and tagged; empty for a dataset that is
     *            no {@code AP--} dataset (the walk is returned as it is)
     * @return the walk with the Associated Persons variables placed and without the subject-only
     *         identifiers, deduplicated by name
     */
    static List<StandardVariable> placeAssociatedPersonsIdentifiers(List<StandardVariable> aWalk,
            List<StandardVariable> aAp)
    {
        if (aAp.isEmpty())
        {
            return aWalk;
        }
        Set<String> held = new HashSet<>();
        for (StandardVariable v : aWalk)
        {
            held.add(v.name());
        }
        StandardVariable apid = null;
        List<StandardVariable> tail = new ArrayList<>();
        for (StandardVariable v : aAp)
        {
            if (VAR_APID.equals(v.name()))
            {
                apid = apid == null ? v : apid;
            }
            else if (held.add(v.name()))
            {
                tail.add(v);
            }
        }
        List<StandardVariable> out = new ArrayList<>(aWalk.size() + aAp.size());
        for (StandardVariable v : aWalk)
        {
            if (SUBJECT_ONLY_IDENTIFIERS.contains(v.name()))
            {
                continue;
            }
            if (apid == null || !VAR_APID.equals(v.name()))
            {
                out.add(v);
            }
        }
        int tailAt = 0;
        if (apid != null)
        {
            int at = indexOfName(out, VAR_DOMAIN) + 1;
            if (at == 0)
            {
                at = indexOfName(out, VAR_STUDYID) + 1;
            }
            out.add(at, apid);
            tailAt = at + 1;
        }
        for (int i = 0; i < out.size(); i++)
        {
            if (ROLE_IDENTIFIER.equalsIgnoreCase(out.get(i).role()))
            {
                tailAt = Math.max(tailAt, i + 1);
            }
        }
        out.addAll(tailAt, tail);
        return dedupeByNameKeepFirst(out);
    }


    /**
     * Places {@code APID} on an {@code SQAP--} supplement's SUPPQUAL structure where SDTMIG-AP 1.0
     * prints it: right after {@code USUBJID} ({@code sqapae.xpt}: {@code STUDYID RDOMAIN USUBJID
     * APID IDVAR …}), after {@code RDOMAIN} when the structure has no {@code USUBJID}
     * ({@code sqapmh.xpt}: {@code STUDYID RDOMAIN APID IDVAR …}), after {@code STUDYID} when it has
     * neither, first when it has none of the three. The SUPPQUAL structure of SDTM Model 1.4–2.1
     * lists it in the same place ({@code STUDYID, RDOMAIN, USUBJID, APID, POOLID, …}).
     *
     * @param aBase
     *            the SUPPQUAL structure
     * @param aApid
     *            the ASSOCIATED PERSONS class's {@code APID}, resolved and tagged; {@code null}
     *            when the binding has no such class (the base is returned as it is)
     * @return the structure with {@code APID}; {@code aBase} itself when it already lists one
     */
    static List<StandardVariable> placeSupplementApid(List<StandardVariable> aBase,
            @Nullable StandardVariable aApid)
    {
        if (aApid == null || indexOfName(aBase, VAR_APID) >= 0)
        {
            return aBase;
        }
        int at = indexOfName(aBase, VAR_USUBJID);
        if (at < 0)
        {
            at = indexOfName(aBase, VAR_RDOMAIN);
        }
        if (at < 0)
        {
            at = indexOfName(aBase, VAR_STUDYID);
        }
        List<StandardVariable> out = new ArrayList<>(aBase);
        out.add(at + 1, aApid);
        return out;
    }


    /** The index of the first variable named {@code aName}, or -1. */
    private static int indexOfName(List<StandardVariable> aWalk, String aName)
    {
        for (int i = 0; i < aWalk.size(); i++)
        {
            if (aName.equals(aWalk.get(i).name()))
            {
                return i;
            }
        }
        return -1;
    }


    /**
     * Substitutes {@code --} → {@code aDomain} on each variable's name and packs the variable's
     * attributes ({@code scalarAttributes}) into a map for downstream filter operations. Skips
     * entries with null/empty names, and — PLAN-store-library-content-errata D2 — every model
     * variable whose {@link UsageRestrictions} exclude the walked domain: a class-table root such
     * as {@code --EVDTYP} ("MH domain only") is part of the MH walk and of no other, so
     * {@code AEEVDTYP} is no longer model-allowed in an AE dataset; a "Not in AE domain" variable
     * leaves the AE walk. IG dataset variables carry no restriction and pass unchanged. The output
     * preserves input order.
     *
     * @param aDomain
     *            the {@code --} substitution prefix, which is also the domain the restriction is
     *            judged against (for {@code APxx} the stripped parent)
     * @param aClassNameNorm
     *            the normalised observation class being walked, for the class-keyed restriction
     *            ("Not in Findings class domains"); {@code null} when the walk has no class (the
     *            SUPPQUAL and non-detectable tiers), which disables only that clause
     * @param aTag
     *            the provenance of each variable's row
     */
    private static List<StandardVariable> substituteAndResolve(List<StoredVariable> aVars,
            String aDomain, @Nullable String aClassNameNorm,
            Function<StoredVariable, Provenance> aTag)
    {
        List<StandardVariable> out = new ArrayList<>(aVars.size());
        for (StoredVariable v : aVars)
        {
            String name = v.name();
            if (name == null || name.isEmpty())
            {
                continue;
            }
            if (v.usageRestrictions() != null && !UsageRestrictions.parse(v.usageRestrictions())
                    .allowsDomain(aDomain, aClassNameNorm))
            {
                continue;
            }
            String resolved = name.contains("--") ? name.replace("--", aDomain) : name;
            out.add(new StandardVariable(resolved, StandardVariable.scalarAttributes(v),
                    aTag.apply(v)));
        }
        return out;
    }


    /** {@link #substituteAndResolve(List, String, String, Function)} for a walk without a class. */
    private static List<StandardVariable> substituteAndResolve(List<StoredVariable> aVars,
            String aDomain, Function<StoredVariable, Provenance> aTag)
    {
        return substituteAndResolve(aVars, aDomain, null, aTag);
    }

    /**
     * Fix #61: canonical SUPPQUAL variable list used as the last-resort fallback (tier C) when
     * neither the IG's {@code SUPPQUAL} dataset nor the SDTM Model's {@code RELATIONSHIP} class
     * supplies usable variables. Mirrors the SDTM Model 2.0 Relationship Datasets class. The list
     * is intentionally permissive (includes {@code POOLID} and {@code SPDEVID} from SDTM 2.0) so
     * {@code is_not_contained_by} checks don't flag legitimate Model 2.0 columns as unexpected when
     * running against a runtime where the IG/Model fetch failed.
     */
    private static final List<StandardVariable> RELATIONSHIP_FALLBACK_VARIABLES = List.of(
            relationshipFallbackVar("STUDYID", ROLE_IDENTIFIER, "Req", 1),
            relationshipFallbackVar("RDOMAIN", ROLE_IDENTIFIER, "Req", 2),
            relationshipFallbackVar(VAR_USUBJID, ROLE_IDENTIFIER, "Exp", 3),
            relationshipFallbackVar("POOLID", ROLE_IDENTIFIER, "Perm", 4),
            relationshipFallbackVar("SPDEVID", ROLE_IDENTIFIER, "Perm", 5),
            relationshipFallbackVar("IDVAR", ROLE_RECORD_QUALIFIER, "Exp", 6),
            relationshipFallbackVar("IDVARVAL", ROLE_RECORD_QUALIFIER, "Exp", 7),
            relationshipFallbackVar("QNAM", "Topic", "Req", 8),
            relationshipFallbackVar("QLABEL", "Synonym Qualifier", "Req", 9),
            relationshipFallbackVar("QVAL", "Result Qualifier", "Req", 10),
            relationshipFallbackVar("QORIG", ROLE_RECORD_QUALIFIER, "Req", 11),
            relationshipFallbackVar("QEVAL", ROLE_RECORD_QUALIFIER, "Perm", 12));

    private static StandardVariable relationshipFallbackVar(String aName, String aRole,
            String aCore, int aOrdinal)
    {
        Map<String, String> attrs = new LinkedHashMap<>();
        attrs.put(ATTR_ROLE, aRole);
        attrs.put("core", aCore);
        attrs.put(ATTR_ORDINAL, Integer.toString(aOrdinal));
        return new StandardVariable(aName, Collections.unmodifiableMap(attrs),
                Provenance.of(Tier.RELATIONSHIP_FALLBACK, Source.BUILT_IN));
    }


    /**
     * Algorithm A's SUPP/SQ walk ({@code PLAN-engine-gap-model-column-order-supp-relrec} MCO-D1):
     * the bound SDTM Model's own {@code SUPPQUAL} dataset in ordinal order, tagged
     * {@link Tier#SUPPQUAL} from the Model product — SDTM 1.4–1.8 list {@code APID} and
     * {@code POOLID} after {@code USUBJID}, 2.0 / 2.1 also {@code SPDEVID}, variables SDTMIG §2.7
     * admits ("Other variables defined in the SDTM are allowed") and the IGs' SUPPQUAL tables do
     * not print. A Model without a {@code SUPPQUAL} dataset answers algorithm B's
     * {@link #resolveSuppQualVariables} cascade, unchanged.
     *
     * <p>
     * An {@code SQAP--} walk (MCO-D13) drops {@code SPDEVID} and {@code POOLID} — variables only
     * applicable to study subjects, absent from AP structures (SDTMIG-AP 1.0 §2.1; {@code POOLID}
     * identifies a pool of subjects, a pool of associated persons is an {@code APID}, and the
     * guide's {@code sqapae} / {@code sqapmh} examples print neither) — and takes its {@code APID}
     * from the ASSOCIATED PERSONS class as every {@code SQAP--} walk does
     * ({@link #mergeAssociatedPersonsIdentifiers}: the class's attributes, placed after
     * {@code USUBJID}, which is the Model SUPPQUAL's place too); the Model's own {@code APID} row
     * stays only when that class is unreachable.
     * </p>
     */
    private List<StandardVariable> resolveSuppQualModelVariables(String aWildcardDomain,
            boolean aAddAP)
    {
        StoredDataset model = findModelDatasetByDomain(DOMAIN_SUPPQUAL);
        if (model == null || model.variables().isEmpty())
        {
            return resolveSuppQualVariables(aWildcardDomain, aAddAP);
        }
        List<StandardVariable> base = substituteAndResolve(
                StandardVariable.byOrdinal(model.variables()), aWildcardDomain,
                tag(Tier.SUPPQUAL, sdtmModelProduct));
        if (!aAddAP)
        {
            return base;
        }
        List<StandardVariable> subjectFree = withoutName(withoutName(base, VAR_SPDEVID),
                VAR_POOLID);
        List<StandardVariable> merged = mergeAssociatedPersonsIdentifiers(
                withoutName(subjectFree, VAR_APID), aWildcardDomain);
        return indexOfName(merged, VAR_APID) >= 0 ? merged : subjectFree;
    }


    /** {@code aWalk} without its variables named {@code aName}; {@code aWalk} itself when none. */
    private static List<StandardVariable> withoutName(List<StandardVariable> aWalk, String aName)
    {
        if (indexOfName(aWalk, aName) < 0)
        {
            return aWalk;
        }
        List<StandardVariable> out = new ArrayList<>(aWalk.size());
        for (StandardVariable v : aWalk)
        {
            if (!aName.equals(v.name()))
            {
                out.add(v);
            }
        }
        return out;
    }


    /**
     * Fix #61: A→B→C cascade for SUPP/SQ-prefixed datasets that have already been pivoted to the
     * effective {@code SUPPQUAL} domain — algorithm B's walk (the IG view), and algorithm A's only
     * when the bound Model has no {@code SUPPQUAL} dataset
     * ({@link #resolveSuppQualModelVariables}). The canonical SUPPQUAL variables don't contain
     * {@code --} so {@code aWildcardDomain} is unused for substitution, but we keep the parameter
     * for the AP merge path that may add {@code --}-bearing identifiers from the
     * {@code ASSOCIATED PERSONS} class.
     *
     * <ul>
     * <li><b>Tier A:</b> IG product's {@code SUPPQUAL} dataset {@code datasetVariables}. The happy
     * path — modern SDTMIG payloads embed the full SUPPQUAL variable set inline.</li>
     * <li><b>Tier B:</b> SDTM Model product's {@code RELATIONSHIP} class {@code classVariables}.
     * Fires when the IG response leaves SUPPQUAL with empty {@code datasetVariables} (some pre-3-4
     * IG versions did this, deferring to the Model).</li>
     * <li><b>Tier C:</b> {@link #RELATIONSHIP_FALLBACK_VARIABLES} — invariant SUPPQUAL list.</li>
     * </ul>
     *
     * <p>
     * For SQ-AP shapes ({@code addAP == true}, e.g. {@code SQAPAE}), the supplement also gains the
     * {@code ASSOCIATED PERSONS} class's {@code APID}, after {@code USUBJID}
     * ({@link #mergeAssociatedPersonsIdentifiers}). Python's non-detectable AP-merge branch
     * (<code>sdtm_utilities.py:418-427</code>) appended every class variable but {@code USUBJID}
     * and read the class from the IG only; SDTMIG-AP 1.0 and the SUPPQUAL structure of SDTM Model
     * 1.4–2.1 give {@code APID} alone, in that place.
     * </p>
     */
    private List<StandardVariable> resolveSuppQualVariables(String aWildcardDomain, boolean aAddAP)
    {
        // Tier A — IG product's SUPPQUAL dataset.
        StoredDataset igSuppQual = findStoredDatasetByDomain(DOMAIN_SUPPQUAL);
        List<StandardVariable> base = null;
        if (igSuppQual != null && !igSuppQual.variables().isEmpty())
        {
            base = substituteAndResolve(StandardVariable.byOrdinal(igSuppQual.variables()),
                    aWildcardDomain, tag(Tier.SUPPQUAL, sdtmProduct));
        }
        // Tier B — SDTM Model RELATIONSHIP class. Tried for both null base and empty base.
        if (base == null || base.isEmpty())
        {
            base = resolveRelationshipModelClassVars(aWildcardDomain);
        }
        // Tier C — invariant canonical list.
        if (base == null || base.isEmpty())
        {
            base = RELATIONSHIP_FALLBACK_VARIABLES;
        }
        // SQ-AP: the supplement gains APID after USUBJID (SDTMIG-AP 1.0's sqapae / sqapmh
        // examples, SDTM Model 1.4-2.1's SUPPQUAL); nothing when the binding has no ASSOCIATED
        // PERSONS class. Its USUBJID turns permissible (SDTMIG-AP 1.0 §2.1, the same examples).
        if (aAddAP)
        {
            base = mergeAssociatedPersonsIdentifiers(base, aWildcardDomain);
        }
        return base;
    }


    /**
     * Tier B of {@link #resolveSuppQualVariables}: probe the SDTM Model for the
     * {@code RELATIONSHIP} class under any of its known names and return its resolved class
     * variables, or {@code null} when nothing is available.
     */
    private @Nullable List<StandardVariable> resolveRelationshipModelClassVars(
            String aWildcardDomain)
    {
        StoredClass modelRel = findSdtmModelClassByName("RELATIONSHIP");
        if (modelRel == null)
        {
            modelRel = findSdtmModelClassByName("RELATIONSHIPS");
        }
        if (modelRel == null)
        {
            modelRel = findSdtmModelClassByName("RELATIONSHIP DATASETS");
        }
        if (modelRel != null && !modelRel.classVariables().isEmpty())
        {
            return substituteAndResolve(StandardVariable.byOrdinal(modelRel.classVariables()),
                    aWildcardDomain, tag(Tier.SUPPQUAL, sdtmModelProduct));
        }
        return null;
    }


    /**
     * SQ-AP tail of {@link #resolveSuppQualVariables} and {@link #resolveSuppQualModelVariables}:
     * the supplement gains the ASSOCIATED PERSONS class's {@code APID} — and only it — placed by
     * {@link #placeSupplementApid}. The class's other variables ({@code RSUBJID, RDEVID, SREL}) are
     * no SUPPQUAL variables: SDTM Model 1.4–2.1's SUPPQUAL lists {@code APID} alone, and so do
     * SDTMIG-AP 1.0's {@code sqapae} / {@code sqapmh} examples. The class is read like every other
     * {@code AP--} walk reads it ({@link #associatedPersonsVariables}, the Model first): the real
     * IGs carry no ASSOCIATED PERSONS class, so the former IG-only lookup gave every SQAP-- walk no
     * {@code APID} at all. {@code USUBJID} keeps its place with Core {@code Perm}
     * ({@link #withSubjectOnlyIdentifiersPermissible}). Returns {@code aBase} unchanged when the
     * class is unreachable (SDTM Model 1.2 / 1.3).
     */
    private List<StandardVariable> mergeAssociatedPersonsIdentifiers(List<StandardVariable> aBase,
            String aWildcardDomain)
    {
        StandardVariable apid = null;
        for (StandardVariable v : substituteAndResolve(associatedPersonsVariables(),
                aWildcardDomain, apTag(tag(Tier.SUPPQUAL, sdtmProduct))))
        {
            if (VAR_APID.equals(v.name()))
            {
                apid = v;
                break;
            }
        }
        return apid == null ? aBase
                : withSubjectOnlyIdentifiersPermissible(placeSupplementApid(aBase, apid));
    }


    /**
     * An {@code SQAP--} supplement's structure with the subject-only identifiers SDTMIG-AP 1.0 §2.1
     * names ({@code USUBJID}; {@code SPDEVID} is no SUPPQUAL variable) given Core {@code Perm},
     * whatever SUPPQUAL publishes (Req): §2.1, "with the exception of variables that are only
     * applicable to study subjects (such as the identifiers USUBJID and SPDEVID)", and the guide's
     * two supplement examples (p. 16) — {@code sqapae.xpt} prints {@code USUBJID} null on its one
     * row (the record is identified by {@code APID}), {@code sqapmh.xpt} has no {@code USUBJID}
     * column. As Req the conforming examples drew the missing / null required variable rules
     * ({@code CG0014}, {@code CG0014-B}, {@code SD0002}, {@code SD0056}, …). The column stays (a
     * supplement about a study subject's associated person may still name the subject); only its
     * Core moves. Every other variable, and the order, is kept.
     *
     * @param aSupplement
     *            the supplement's structure, {@code APID} placed
     * @return the structure with the subject-only identifiers permissible; {@code aSupplement}
     *         itself when it holds none
     */
    static List<StandardVariable> withSubjectOnlyIdentifiersPermissible(
            List<StandardVariable> aSupplement)
    {
        List<StandardVariable> out = null;
        for (int i = 0; i < aSupplement.size(); i++)
        {
            StandardVariable v = aSupplement.get(i);
            if (SUBJECT_ONLY_IDENTIFIERS.contains(v.name())
                    && !CORE_PERMISSIBLE.equals(v.attributes().get("core")))
            {
                if (out == null)
                {
                    out = new ArrayList<>(aSupplement);
                }
                Map<String, String> attributes = new LinkedHashMap<>(v.attributes());
                attributes.put("core", CORE_PERMISSIBLE);
                out.set(i, new StandardVariable(v.name(), attributes, v.provenance()));
            }
        }
        return out == null ? aSupplement : out;
    }


    /**
     * Look up the base class used to source the model-side variable walk (identifiers, class
     * variables, timing). Prefers the SDTM <em>Model</em> product ({@link #sdtmModelProduct}) when
     * one is configured and carries the class, falling back to the IG product
     * ({@link #findStoredClassByName}) when the Model is absent or doesn't define the class.
     *
     * <p>
     * This is the fix for the parity bug where the base walk read class variables from the IG
     * product. IG responses frequently leave {@code StoredClass.classVariables()} empty and rely on
     * the linked Model for the shared identifier/class/timing variable definitions — so the walk
     * must source from the Model (mirroring Python's {@code model_metadata} usage in both
     * {@code get_variables_metadata_from_standard} and
     * {@code get_variables_metadata_from_standard_model}). When no Model is configured (e.g. legacy
     * single-product constructors) this falls back to the IG so today's behaviour is preserved.
     * </p>
     */
    private @Nullable StoredClass findBaseClassByName(@Nullable String aNormalisedName)
    {
        StoredClass model = findSdtmModelClassByName(aNormalisedName);
        if (model != null)
        {
            return model;
        }
        return findStoredClassByName(aNormalisedName);
    }


    /** Look up a class in the SDTM <em>Model</em> product (separate from the IG). */
    private @Nullable StoredClass findSdtmModelClassByName(@Nullable String aNormalisedName)
    {
        if (sdtmModelProduct == null || aNormalisedName == null)
        {
            return null;
        }
        for (StoredClass klass : sdtmModelProduct.classes())
        {
            if (aNormalisedName.equals(ctClassName(klass.name())))
            {
                return klass;
            }
        }
        return null;
    }


    /**
     * Merges IG-level dataset variables into the model-derived (identifiers + classVars + timing)
     * list. Mirrors Python's IG-override branch in {@code sdtm_utilities.py:178-212}: each IG
     * variable either replaces a model entry with the same substituted name (preserving position),
     * or — for IG-only variables — is inserted by role (Identifier → after the identifiers section,
     * Timing → at the end, anything else → before the timing section). The final output is a
     * deduplicated list of resolved variables (with full attribute maps preserved) in merged order.
     */
    private static List<StandardVariable> mergeIgOverride(List<StandardVariable> aIdentifiers,
            List<StandardVariable> aClassVars, List<StandardVariable> aTiming,
            List<StandardVariable> aIgVars)
    {
        List<StandardVariable> merged = new ArrayList<>(
                aIdentifiers.size() + aClassVars.size() + aTiming.size() + aIgVars.size());
        merged.addAll(aIdentifiers);
        merged.addAll(aClassVars);
        merged.addAll(aTiming);

        // ⚠ First occurrence wins (putIfAbsent), matching dedupeByNameKeepFirst below: the model
        // buckets genuinely contain duplicate names (a self-contained IG class's classVariables
        // repeat the General-Observations identifiers/timing vars), and the IG override must land
        // on the occurrence that SURVIVES the keep-first dedupe. A last-wins index would place the
        // IG attributes on the duplicate the dedupe then discards, silently answering with the
        // Model's metadata instead of the IG's.
        Map<String, Integer> nameIndex = new HashMap<>();
        for (int i = 0; i < merged.size(); i++)
        {
            nameIndex.putIfAbsent(merged.get(i).name(), i);
        }
        int identifiersLen = aIdentifiers.size();
        int timingLen = aTiming.size();

        for (StandardVariable ig : aIgVars)
        {
            Integer idx = nameIndex.get(ig.name());
            if (idx != null)
            {
                // Override in place: model var with the same name is replaced by the IG var.
                // Order is preserved; nameIndex stays valid because we don't change positions.
                merged.set(idx, ig);
                continue;
            }
            int insertionPoint;
            String role = ig.role();
            if (ROLE_IDENTIFIER.equalsIgnoreCase(role))
            {
                insertionPoint = identifiersLen;
                identifiersLen++;
            }
            else if ("Timing".equalsIgnoreCase(role))
            {
                insertionPoint = merged.size();
                timingLen++;
            }
            else
            {
                insertionPoint = merged.size() - timingLen;
            }
            merged.add(insertionPoint, ig);
            // Rebuild the index — insertion shifted positions for entries after
            // insertionPoint. O(n) per IG-only insert; tolerable given typical IG sizes.
            // putIfAbsent for the same keep-first reason as the initial build above.
            nameIndex.clear();
            for (int i = 0; i < merged.size(); i++)
            {
                nameIndex.putIfAbsent(merged.get(i).name(), i);
            }
        }
        return dedupeByNameKeepFirst(merged);
    }


    /**
     * Flattens the given lists of resolved variables into a single list deduplicated by name,
     * preserving the first occurrence's full attribute map. Used by both the IG-override path
     * (single merged list) and the no-IG-merge path (three buckets — identifiers, classVars,
     * timing).
     */
    @SafeVarargs
    private static List<StandardVariable> flattenUniqueByName(List<StandardVariable>... aBuckets)
    {
        Map<String, StandardVariable> seen = new LinkedHashMap<>();
        for (List<StandardVariable> bucket : aBuckets)
        {
            for (StandardVariable v : bucket)
            {
                seen.putIfAbsent(v.name(), v);
            }
        }
        return Collections.unmodifiableList(new ArrayList<>(seen.values()));
    }


    /** Deduplicates a flat list by name, preserving the first occurrence. */
    private static List<StandardVariable> dedupeByNameKeepFirst(List<StandardVariable> aMerged)
    {
        Map<String, StandardVariable> seen = new LinkedHashMap<>();
        for (StandardVariable v : aMerged)
        {
            seen.putIfAbsent(v.name(), v);
        }
        return Collections.unmodifiableList(new ArrayList<>(seen.values()));
    }


    /**
     * Rich-form ADaM resolver — same dispatch as {@code resolveAdamStandardModelVariables} but
     * returns {@code StandardVariable} entries with full attribute maps so detailed accessors (e.g.
     * {@code MetadataProvider.getStandardModelVariablesDetailed}) can project to
     * {@code List<Map<String,String>>} without re-walking.
     */
    private List<StandardVariable> buildResolvedAdam(String aDomain,
            Function<String, @Nullable String> aStudyClass,
            Function<String, List<String>> aDeclaredSubClasses)
    {
        // First try direct dataset/data-structure name match. ADSL → ADSL data structure;
        // ADAE → BDS-class data structure (ADaM data-structure model).
        List<TaggedStructure> structures;
        SourcedStructure named = adamDataStructureFor(aDomain);
        if (named != null)
        {
            structures = List
                    .of(new TaggedStructure(named.structure(), adamProvenance(named.cacheKey(),
                            AdamStructures.subClassOf(named.cacheKey(), named.structure()))));
        }
        else
        {
            // The dataset isn't a directly-named ADaM data structure (e.g. ADAE for BDS). Fall
            // back to class match: the dataset's own className metadata (read from the
            // IMetadataLibrary view) or the conventional BDS prefix, resolved through the SAME
            // pooled specificity chain the structure-keyed accessors use (Phase 11 finding F1).
            String studyClassName = aStudyClass.apply(aDomain);
            structures = adamStructuresForClassName(studyClassName, aDomain, aDeclaredSubClasses);
            if (structures.isEmpty() && aDomain.toUpperCase(Locale.ROOT).startsWith("AD")
                    && !"ADSL".equalsIgnoreCase(aDomain))
            {
                // Conventional fallback: AD-prefixed datasets that aren't ADSL belong to BDS.
                structures = adamStructuresForClassName(AdamDataStructureDetector.BDS, aDomain,
                        aDeclaredSubClasses);
            }
        }
        if (structures.isEmpty())
        {
            return List.of();
        }
        Map<String, StandardVariable> seen = new LinkedHashMap<>();
        // Structure by structure, governing tier first: within a structure the standard's own
        // ordinal order, across structures first-occurrence-wins, so the governing structure's
        // attributes (notably `core`) are the ones reported. Mirrors adamNamesWhereCore.
        for (TaggedStructure tagged : structures)
        {
            StoredDataStructure ds = tagged.structure();
            List<StoredVariable> all = new ArrayList<>();
            for (StoredVariableSet set : ds.variableSets())
            {
                all.addAll(set.variables());
            }
            for (StoredVariable v : StandardVariable.byOrdinal(all))
            {
                String name = v.name();
                if (name == null || name.isEmpty())
                {
                    continue;
                }
                Map<String, String> attrs = StandardVariable.scalarAttributes(v);
                // ADaM variables don't carry a "role" attribute the way SDTM does; leave absent.
                // ⚠ Removed rather than never-added: an ADaM payload that started publishing one
                // would otherwise silently turn `natural_key_variables` (a role-set filter over
                // this very row, which SKIPs the rule when a row naming a dataset column carries
                // no role) from a SKIP into a live answer on ADaM datasets.
                attrs.remove(ATTR_ROLE);
                seen.putIfAbsent(name, new StandardVariable(name, attrs, tagged.provenance()));
            }
        }
        return Collections.unmodifiableList(new ArrayList<>(seen.values()));
    }


    /**
     * Mirrors Python's FINDINGS_ABOUT class-variable merge. FINDINGS class vars are split around
     * the {@code --TEST} variable: pre-{@code --TEST} (inclusive) prepended, post-{@code --TEST}
     * appended after the FINDINGS ABOUT class vars.
     */
    private static List<StoredVariable> mergeFindingsAboutClassVariables(
            List<StoredVariable> aFindingsVars, List<StoredVariable> aFindingsAboutVars)
    {
        List<StoredVariable> sortedFindings = StandardVariable.byOrdinal(aFindingsVars);
        int testIndex = -1;
        for (int i = 0; i < sortedFindings.size(); i++)
        {
            if ("--TEST".equals(sortedFindings.get(i).name()))
            {
                testIndex = i;
                break;
            }
        }
        if (testIndex < 0)
        {
            // No --TEST variable; fall through to a simple concatenation.
            List<StoredVariable> out = new ArrayList<>(sortedFindings);
            out.addAll(aFindingsAboutVars);
            return out;
        }
        List<StoredVariable> out = new ArrayList<>();
        out.addAll(sortedFindings.subList(0, testIndex + 1));
        out.addAll(aFindingsAboutVars);
        out.addAll(sortedFindings.subList(testIndex + 1, sortedFindings.size()));
        return out;
    }


    /** True when the given normalised class name is a detectable observation class. */
    private static boolean isDetectableClass(String aNormalisedClassName)
    {
        // EC-85: one vocabulary, shared with the `model_class` load-time validation.
        return SdtmObservationClasses.isDetectable(aNormalisedClassName);
    }


    /**
     * Mirrors Python's {@code convert_library_class_name_to_ct_class}: lowercases for the
     * special-purpose alias, otherwise uppercases. Ensures case-insensitive comparisons against
     * normalised constants like {@code "EVENTS"}, {@code CLASS_FINDINGS_ABOUT}.
     */
    private static @Nullable String ctClassName(@Nullable String aClassName)
    {
        // EC-85: one vocabulary, shared with the `model_class` load-time validation.
        return SdtmObservationClasses.normalise(aClassName);
    }


    /** True when the loaded SDTM product owns a dataset with the given name. */
    private boolean sdtmProductHasDomain(String aDomain)
    {
        // every caller has already checked sdtmProduct != null (CJ-2 C47)
        for (StoredClass klass : Objects
                .requireNonNull(sdtmProduct, "callers check the SDTM product first").classes())
        {
            for (StoredDataset ds : klass.datasets())
            {
                if (aDomain.equalsIgnoreCase(ds.name()))
                {
                    return true;
                }
            }
        }
        return false;
    }


    /** Look up a class by name (compared after {@link #ctClassName} normalisation). */
    private @Nullable StoredClass findStoredClassByName(@Nullable String aNormalisedName)
    {
        if (sdtmProduct == null || aNormalisedName == null)
        {
            return null;
        }
        for (StoredClass klass : sdtmProduct.classes())
        {
            if (aNormalisedName.equals(ctClassName(klass.name())))
            {
                return klass;
            }
        }
        return null;
    }


    /**
     * Look up the IG-level {@code StoredDataset} owning the given domain, scanning every loaded
     * class. Returns {@code null} if the domain isn't in the product (custom domain). The returned
     * dataset's {@code StoredDataset.variables} is the source of IG-level variables for Fix #42
     * Phase 2's IG-override merge step (Python's {@code IG_domain_details["datasetVariables"]}).
     */
    private @Nullable StoredDataset findStoredDatasetByDomain(String aDomain)
    {
        if (sdtmProduct == null || aDomain == null)
        {
            return null;
        }
        for (StoredClass klass : sdtmProduct.classes())
        {
            for (StoredDataset ds : klass.datasets())
            {
                if (aDomain.equalsIgnoreCase(ds.name()))
                {
                    return ds;
                }
            }
        }
        return null;
    }


    /**
     * Look up a dataset at the SDTM <em>Model</em> product's top level by domain name. Mirrors
     * Python's {@code get_model_domain_metadata}, which searches {@code model_details["datasets"]}
     * (the class-less Model datasets such as {@code DM}, {@code CO}, {@code SE}, and the
     * trial-design / relationship datasets). Returns {@code null} when no Model is configured or
     * the domain is absent.
     */
    private @Nullable StoredDataset findModelDatasetByDomain(String aDomain)
    {
        if (sdtmModelProduct == null || aDomain == null)
        {
            return null;
        }
        for (StoredDataset ds : sdtmModelProduct.datasets())
        {
            if (aDomain.equalsIgnoreCase(ds.name()))
            {
                return ds;
            }
        }
        return null;
    }


    /**
     * The data structures a dataset's <em>class</em> resolves to, governing tier first — the
     * domain-keyed counterpart of {@link #adamNamesWhereCore}'s structure-keyed walk, and routed
     * through the very same {@link #governingTiers} so the two cannot disagree.
     *
     * <p>
     * ⛔⛔ <b>Phase 11 finding F1 — what this replaces.</b> The predecessor,
     * {@code findStoredDataStructureByClassName}, compared the requested class against each
     * product's raw published {@code class} string and returned the <b>first</b> hit in declaration
     * order. Two defects fell out of that, both invisible while only one product could be declared:
     * </p>
     * <ol>
     * <li><b>The answer depended on declaration order.</b> {@code -mp
     * adam/adam-nca-1-0,adam/adamig-1-3} on a plain BDS dataset returned {@code adam-nca-1-0}'s
     * subclass-only {@code ADNCA}; the reverse order returned {@code adamig-1-3}'s base
     * {@code BDS}. Phase 8's own assertion — <i>the answer must not depend on declaration order</i>
     * — was true one method away and false here.</li>
     * <li><b>No alias and no override handling.</b> A raw-string comparison against
     * {@code BASIC DATA STRUCTURE} matches {@code adamig-1-3} and silently nothing in
     * {@code adamig-1-0}/{@code 1-1}/{@code 1-2}, which spell the same class {@code BDS}; and
     * {@code adam-tte-1-0}'s class-less {@code BDS for TTE}, which
     * {@code STRUCTURE_CLASS_OVERRIDES} exists to reach, was unreachable.</li>
     * </ol>
     *
     * <p>
     * ⚠ The dataset's own columns are not available on this path, so the specificity chain is fed
     * the <b>study-declared</b> subclasses (the caller's {@code def:SubClass} reader) — the same
     * {@code def:SubClass} tier {@code AdamStructureContext.declaredSubClassesOf} reads. With no
     * declaration that leaves only the base tier, which is the correct conservative answer: a
     * supplement's specialisation must not be imposed on a dataset nothing says is one.
     * </p>
     *
     * @param aClassName
     *            a published or study-declared ADaM class string; {@code null}/blank yields empty
     * @param aDomain
     *            the dataset, used only to look up its declared subclasses
     * @param aDeclaredSubClasses
     *            the caller's reader of a dataset's declared {@code def:SubClass} names
     * @return the contributing structures, governing tier first; empty when the class maps to no
     *         token, or when no declared product publishes an applicable structure for it
     */
    private List<TaggedStructure> adamStructuresForClassName(@Nullable String aClassName,
            String aDomain, Function<String, List<String>> aDeclaredSubClasses)
    {
        String token = AdamStructures.canonicalStructureToken(aClassName);
        if (token == null)
        {
            return List.of();
        }
        List<TaggedStructure> out = new ArrayList<>();
        for (GoverningTier tier : governingTiers(token, aDeclaredSubClasses.apply(aDomain)))
        {
            for (SourcedStructure sourced : tier.structures())
            {
                out.add(new TaggedStructure(sourced.structure(),
                        adamProvenance(sourced.cacheKey(), tier.subClass())));
            }
        }
        return List.copyOf(out);
    }


    @Override
    public Answer<Optional<String>> productClass(String aCdiscDomain)
    {
        if (cdashProduct != null)
        {
            // CE-D3: the CDASH class that lists the domain (Interventions, Events, Findings,
            // Findings About, Special-Purpose)
            String c = cdashDomain(aCdiscDomain).map(CdashDomain::className).orElse(null);
            return c == null ? Answer.none() : Answer.of(c, prov(Tier.PRODUCT, cdashProduct));
        }
        if (sdtmProduct != null)
        {
            String c = sdtmClassForDomain(aCdiscDomain);
            if (c != null)
            {
                return Answer.of(c, prov(Tier.PRODUCT, sdtmProduct));
            }
        }
        if (!adamProducts.isEmpty())
        {
            // one walk of the declared structures: the class is the found structure's token
            SourcedStructure sourced = adamDataStructureFor(aCdiscDomain);
            String c = adamClassOf(sourced);
            if (c != null && sourced != null)
            {
                return Answer.of(c,
                        new Provenance(Tier.PRODUCT, Source.DECLARED, sourced.cacheKey()));
            }
        }
        return Answer.none();
    }


    /**
     * {@code PLAN-library-var-custom-domains} — the LIBRARY read's last tier, for a dataset whose
     * domain the run's IG does not define: the model row of the class the scope matcher gives the
     * dataset (algorithm B's column-aware walk, {@link #buildResolvedSdtm} with the dataset in hand
     * — for such a domain the model walk, the IG merge skipped), restricted to
     * {@code IG_ABSENT_SERVED_KEYS}. The class is keyed by the dataset's own CDISC domain code, as
     * scope keys it ({@code customDomainClass}); {@code aDomain} — the read's domain-tier key —
     * decides only the {@code --} substitution and the {@code AP--} shim.
     *
     * <p>
     * When the class walk returns no row — no class places the dataset, or its class
     * (special-purpose, trial design, relationship, study reference) has no class variables to walk
     * — the dataset is answered from the model's own definition of it, when the model defines one
     * ({@code PLAN-send-base-ig-view} {@code B-MD}, {@code B-MD-WALK} (b): {@code DI}, {@code DR},
     * {@code OI}, {@code SJ}, {@code TX}, {@code TV}, {@code SV}, {@code APRELSUB}, … — see
     * {@code modelDatasetAttributes}).
     * </p>
     *
     * <p>
     * Answers {@code {}} — today's answer — when: no SDTM product is loaded (ADaM, Define-only and
     * degraded providers; S3.1); the domain is a {@code SUPP--} name or one the IG defines (the
     * domain-keyed tiers own those, and a sponsor variable of an IG-defined domain stays unserved);
     * the walk has rows but none for the variable (a sponsor variable); or the walk is empty and
     * the model defines no such dataset or no such variable in it ({@code LVC-D3} (a): a sniffer
     * miss on a sponsor domain, an {@code AP--} dataset whose class neither its parent's head nor —
     * the parent absent — its parent's code decides).
     * </p>
     *
     * <p>
     * ⚑ Uncached: each call walks the class (roughly 90–165 rows) once. It is reached only after
     * every domain-keyed tier missed, once per (rule, dataset, variable, read) — never per row.
     * </p>
     *
     * <p>
     * ⚑ The IG-defined early return changes no answer the read gives — the read's domain tier has
     * already walked the same merged list for that domain and missed — it spends no walk on a
     * sponsor variable of an IG-defined domain, and keeps this method's own contract ("only a
     * domain the IG does not define") true for a direct caller.
     * </p>
     */
    @Override
    public Optional<StandardVariable> igAbsentVariable(String aDomain, String aVariable,
            Function<String, @Nullable String> aIgAbsentClass)
    {
        if (!hasSdtmProduct())
        {
            return Optional.empty();
        }
        String effectiveDomain = SdtmDomainCanonicalisation.of(aDomain, this::sdtmProductHasDomain)
                .effectiveDomain();
        if (DOMAIN_SUPPQUAL.equals(effectiveDomain))
        {
            return Optional.empty();
        }
        if (!sdtmProductHasDomain(effectiveDomain))
        {
            List<StandardVariable> walk = buildResolvedSdtm(aDomain, aIgAbsentClass);
            if (!walk.isEmpty())
            {
                for (StandardVariable v : walk)
                {
                    // A column name in the dataset's own spelling, matched ignoring letter case
                    // like every other tier (register CIT §1): a lowercase xxterm reads XXTERM's
                    // model row.
                    if (aVariable.equalsIgnoreCase(v.name()))
                    {
                        return Optional.of(v);
                    }
                }
                // The walk answers alone: a sponsor variable of a placed dataset stays unserved.
                return Optional.empty();
            }
        }
        return modelDatasetVariable(aDomain, effectiveDomain, aVariable);
    }


    /**
     * {@code PLAN-send-base-ig-view} {@code B-MD} — the model-dataset arm of
     * {@code getIgAbsentVariableMetadata}: a dataset the run's IG lacks, whose class walk returned
     * no row ({@code B-MD-WALK} (b): no class places it, or its class — special-purpose, trial
     * design, relationship, study reference — has no class variables to walk), is answered from the
     * run's <em>model</em> definition of that dataset ({@code LVC-F2} (c), {@code B-MD-REACH} (b):
     * every such dataset the model defines, no name list). Restricted to
     * {@code IG_ABSENT_SERVED_KEYS} ({@code LVC-D1} (a): no label, CT or core).
     *
     * <p>
     * The model dataset is looked up by the dataset's <b>own</b> name first, then by its canonical
     * domain: {@code APRELSUB} is a model dataset in its own right, while the {@code AP--} ladder
     * strips it to {@code RELSUB}. The own-name lookup is what answers it where the run's IG lacks
     * {@code RELSUB} — SEND packages and SDTMIG 3.2: keyed on the canonical domain alone the arm
     * would read the model's {@code RELSUB}, never {@code APRELSUB}'s own variables. At SDTMIG 3.3
     * / 3.4, which define {@code RELSUB}, tier 1's AP shim answers {@code APRELSUB} before this arm
     * is asked. A name the IG defines is never answered here (a sponsor variable of an IG-defined
     * dataset stays unserved).
     * </p>
     */
    private Optional<StandardVariable> modelDatasetVariable(String aDomain, String aEffectiveDomain,
            String aVariable)
    {
        StoredDataset modelDataset = null;
        if (!sdtmProductHasDomain(aDomain))
        {
            modelDataset = findModelDatasetByDomain(aDomain);
        }
        if (modelDataset == null && !aEffectiveDomain.equalsIgnoreCase(aDomain)
                && !sdtmProductHasDomain(aEffectiveDomain))
        {
            modelDataset = findModelDatasetByDomain(aEffectiveDomain);
        }
        if (modelDataset == null)
        {
            return Optional.empty();
        }
        for (StoredVariable v : modelDataset.variables())
        {
            String name = v.name();
            if (name != null && aVariable.equalsIgnoreCase(name))
            {
                // The model's own row, every attribute: the consumer restricts it (the walk-row
                // rule
                // "absent or empty omitted" is the consumer's too); the name is the model's own.
                return Optional.of(new StandardVariable(name, StandardVariable.scalarAttributes(v),
                        prov(Tier.MODEL_DATASET, sdtmModelProduct)));
            }
        }
        return Optional.empty();
    }


    @Override
    public List<String> codelistAttribute(String aCtPackageId, String aCtAttribute)
    {
        StoredCtPackage pkg = resolveCtPackage(aCtPackageId);
        if (pkg == null)
        {
            return List.of();
        }
        // LinkedHashSet: order-preserving with O(1) membership (the attribute lists run to tens of
        // thousands of term codes, so an ArrayList-contains dedup would be O(n^2)).
        Set<String> out = new LinkedHashSet<>();
        switch (aCtAttribute)
        {
        case "Codelist CCODE" -> collectDistinct(out,
                pkg.codelists().stream().map(StoredCodelist::conceptId));
        case "Codelist Value" -> collectDistinct(out,
                pkg.codelists().stream().map(StoredCodelist::submissionValue));
        case "Term CCODE" -> collectDistinct(out, pkg.codelists().stream()
                .flatMap(c -> c.terms().stream()).map(StoredTerm::conceptId));
        case "Term Value", "Term Submission Value" -> collectDistinct(out, pkg.codelists().stream()
                .flatMap(c -> c.terms().stream()).map(StoredTerm::submissionValue));
        case "Term Preferred Term" -> collectDistinct(out, pkg.codelists().stream()
                .flatMap(c -> c.terms().stream()).map(StoredTerm::preferredTerm));
        default ->
        {
            // Unknown attribute — Python raises ValueError; we degrade to empty so a bad rule
            // SKIPs rather than aborting the suite.
        }
        }
        return List.copyOf(out);
    }


    /**
     * Resolves the requested CT package: the configured one when the id matches, otherwise via the
     * loader. Returns {@code null} when neither yields the <em>requested</em> package — never a
     * different package than the one asked for.
     */
    private @Nullable StoredCtPackage resolveCtPackage(String aCtPackageId)
    {
        // Exact match to the configured package id wins (avoids a redundant cache load).
        if (configuredCtPackage != null && aCtPackageId.equals(configuredCtPackageId))
        {
            return configuredCtPackage;
        }
        // Otherwise load the requested package by id from the metadata store. (A null
        // configuredCtPackageId must NOT shadow the loader — a row may reference a package other
        // than, or in the absence of, the configured one.)
        if (ctPackageLoader != null)
        {
            StoredCtPackage loaded = ctPackageLoader.apply(aCtPackageId).orElse(null);
            if (loaded != null)
            {
                return loaded;
            }
        }
        // The requested package is neither the configured one nor loadable: answer null so
        // getCodelistAttribute degrades to empty and the rule SKIPs. Never fall back to the
        // configured package here — answering a request for package X out of package Y would
        // run a controlled-terminology check against the wrong CT version and report it clean.
        // (When no CT was configured at all, configuredCtPackage is null or the empty package;
        // both read as "no terms" through getCodelistAttribute, so nothing is lost.)
        return null;
    }


    private static void collectDistinct(Set<String> aOut, Stream<@Nullable String> aValues)
    {
        aValues.filter(Objects::nonNull).filter(v -> !v.isEmpty()).forEach(aOut::add);
    }

    // ------------------------------------------------------------------
    // Product walks (Fix #55)
    // ------------------------------------------------------------------


    private @Nullable String sdtmClassForDomain(String aDomain)
    {
        StoredClass klass = sdtmClassFor(aDomain);
        return klass != null ? klass.name() : null;
    }


    private @Nullable StoredClass sdtmClassFor(String aDomain)
    {
        if (sdtmProduct == null || aDomain == null)
        {
            return null;
        }
        for (StoredClass klass : sdtmProduct.classes())
        {
            for (StoredDataset ds : klass.datasets())
            {
                if (aDomain.equalsIgnoreCase(ds.name()))
                {
                    return klass;
                }
            }
        }
        return null;
    }


    /**
     * Tier 2 of {@code getDatasetClass} on the ADaM side: the canonical structure token of the
     * declared structure {@link #adamDataStructureFor} found for the domain, or {@code null} when
     * it found none.
     *
     * <p>
     * ⛔⛔ <b>Phase 11 finding F1 — this returned {@code ds.className()} verbatim.</b> Declaring
     * {@code -mp adam/adam-adae-1-0} therefore made {@code getDatasetClass("ADAE")} answer the raw
     * {@code "ADAE"}, which is in none of {@link AdamDataStructureDetector#STRUCTURE_TOKENS} — so
     * every consumer of the class token (the Library walks' class-keyed grouping,
     * {@code LibraryValidator}'s AP-inherit walk, {@code ScopeMatcher.describeClassMismatch}) saw a
     * token it has no vocabulary for. Before the product could be declared at all the same dataset
     * fell through to the FU-4 {@code ADAM OTHER} sentinel, i.e. declaring the product made the
     * answer <em>worse</em>. Running the class through {@code structureTokenOf} — alias table and
     * product-keyed override included — answers {@code OCCURRENCE DATA STRUCTURE}, and a class that
     * maps to no token yields {@code null} so the remaining tiers (curated map, sniffer,
     * {@code ADAM OTHER}) still get their turn.
     * </p>
     */
    private static @Nullable String adamClassOf(@Nullable SourcedStructure aSourced)
    {
        return aSourced != null
                ? AdamStructures.structureTokenOf(aSourced.cacheKey(), aSourced.structure())
                : null;
    }


    /**
     * The declared structure <b>named</b> {@code aDomain}, with the product that published it.
     *
     * <p>
     * ⚠ Unlike the class-keyed {@link #adamStructuresForClassName}, first-match-wins on the user's
     * declaration order is <b>correct</b> here and is ruling 1 of
     * {@code plans/done/PLAN-metadata-product-selection.md}, not the Phase 8 defect: two products
     * publishing a structure of the same name are two equally specific descriptions of the same
     * thing, so there is no specificity with which to choose and the user's order decides. The
     * defect Phase 11's F1 fixed was order deciding between structures of <em>different</em>
     * specificity, which cannot arise from an exact name match.
     * </p>
     *
     * <p>
     * ⛔ The cache key is returned with the structure because {@link #adamClassOf} must run it
     * through the product-keyed {@code STRUCTURE_CLASS_OVERRIDES}; reading {@code ds.className()}
     * directly is what made {@code getDatasetClass("ADAE")} answer the raw {@code "ADAE"} under
     * {@code -mp adam/adam-adae-1-0}.
     * </p>
     */
    private @Nullable SourcedStructure adamDataStructureFor(String aDomain)
    {
        if (aDomain == null)
        {
            return null;
        }
        for (DeclaredAdamProduct declared : adamProducts)
        {
            for (StoredDataStructure ds : declared.product().dataStructures())
            {
                if (aDomain.equalsIgnoreCase(ds.name()))
                {
                    return new SourcedStructure(declared.cacheKey(), ds);
                }
            }
        }
        return null;
    }
}
