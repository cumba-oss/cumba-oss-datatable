package net.cumba.cdisc.metadata.store.standards;

import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;

/**
 * The metadata store bound to one standard and the run's declarations (CT package ids, the declared
 * ADaM products in first-match-wins order): every answer the store gives about the standards — the
 * FDA-SD0058 model / IG ladder, the ADaM governing chain, the product reverse walk, the CT
 * attributes — value-keyed and carrying its provenance (PLAN-metadata-store-split MS-Q6). Built by
 * {@link StandardsMetadata}.
 *
 * <p>
 * The consumer keeps the policy: which answer a rule function may use, and what an absent store
 * means. This view answers only what the store can tell.
 * </p>
 *
 * <p>
 * ⚠ The walks of a domain the run's IG does not define classify the domain through a
 * <b>caller-supplied class function</b> ({@code aIgAbsentClass}): the class a rule is scoped by and
 * the class its walk walks must be the same class, and only the caller holds the dataset (its
 * columns, its {@code AP--} parent) or the library view that class is read from.
 * </p>
 */
public interface StandardsView
{

    /** The standard the view was bound to (the request's), or {@code null}. */
    @Nullable
    String standard();


    /** The standard version the view was bound to (the request's), or {@code null}. */
    @Nullable
    String version();


    /** Whether an SDTM / SEND IG product is bound. */
    boolean hasSdtmProduct();


    /** Whether at least one ADaM product is declared. */
    boolean hasAdamProducts();


    /** The declared ADaM products, in precedence order (first match wins). */
    List<DeclaredAdamProduct> adamProducts();


    /** The declared ADaM products' cache keys, in precedence order. */
    List<String> structureKeyedProducts();


    /**
     * Algorithm B — the IG-base + model-merge walk of {@code aDomain} (SUPP-- / SQ-- / AP--
     * canonicalised), each row tagged with its tier. Empty when no SDTM product is bound or the
     * class is unknown.
     */
    List<StandardVariable> standardVariables(String aDomain,
            Function<String, @Nullable String> aIgAbsentClass);


    /** The algorithm-B names whose {@code core} is {@code Req}, in merge order. */
    List<String> requiredVariables(String aDomain,
            Function<String, @Nullable String> aIgAbsentClass);


    /** The algorithm-B names whose {@code core} is {@code Req} or {@code Exp}, in merge order. */
    List<String> expectedVariables(String aDomain,
            Function<String, @Nullable String> aIgAbsentClass);


    /**
     * Algorithm A — the pure model walk of {@code aDomain}, each row tagged with its tier. Empty
     * when no SDTM product is bound or the class is unknown.
     */
    List<StandardVariable> modelVariables(String aDomain,
            Function<String, @Nullable String> aIgAbsentClass);


    /**
     * EC-85 — the algorithm-A walk for an explicitly named observation class; the domain drives
     * only the SUPP/AP shimming and the {@code --} substitution. Empty when the bound model does
     * not carry the class or carries it empty.
     */
    List<StandardVariable> modelVariablesForClass(String aDomain, String aModelClass);


    /**
     * The model row of {@code aVariable} for a dataset whose domain the run's IG does not define:
     * the class walk under the caller's class, else the model's own definition of the dataset;
     * every attribute (the consumer restricts them). Empty for an IG-defined or SUPP-- domain, a
     * sponsor variable, or when no SDTM product is bound.
     */
    Optional<StandardVariable> igAbsentVariable(String aDomain, String aVariable,
            Function<String, @Nullable String> aIgAbsentClass);


    /** Whether the bound IG product defines a dataset named {@code aDomain}, ignoring case. */
    boolean igDefinesDomain(String aDomain);


    /**
     * Python's {@code is_custom_domain}: the domain is absent from both the IG and the model
     * dataset lists. Meaningful only with an SDTM product bound.
     */
    boolean isDomainCustom(String aDomain);


    /** EC-13 — the union of variable names over the IG's datasets; {@code null} without an IG. */
    @Nullable
    List<String> standardVariableNames();


    /** EC-14 (i) — the union of IG and model dataset names; {@code null} without an IG. */
    @Nullable
    List<String> standardDatasetNames();


    /** Tier 2 of the class ladder — the product reverse walk; the only store-bound class tier. */
    Answer<Optional<String>> productClass(String aCdiscDomain);


    /**
     * Ruling 2 — the ADaM names of the governing chain for {@code aToken} whose {@code core} is
     * {@code Req}; {@code null} when no declared product has an applicable structure.
     */
    @Nullable
    List<String> requiredForStructure(String aToken, List<String> aSubclassTokens);


    /**
     * As {@link #requiredForStructure} with {@code Req} or {@code Exp} (ADaM has no {@code Exp}).
     */
    @Nullable
    List<String> expectedForStructure(String aToken, List<String> aSubclassTokens);


    /**
     * The governing chain for {@code aToken} pooled across every declared product, most specific
     * tier first; empty when no declared product publishes an applicable structure. A non-empty
     * chain of a specialised structure (MDOCCDS, MDBDS) is followed by its supertypes' chains
     * (OCCDS, BDS; {@code StoreStandardsView.withSupertypeTiers}, EGA-D8).
     */
    List<GoverningTier> governingTiers(String aToken, List<String> aSubclassTokens);


    /**
     * The governing chain's structures for the first of {@code aStructures} that has one (a blank
     * token is skipped), every tier flattened, most specific first; empty when none does — the
     * structures whose published names a dataset of those structures is ordered by.
     */
    List<SourcedStructure> governingStructures(List<String> aStructures,
            List<String> aSubclassTokens);


    /**
     * The template candidates ({@link LibraryTemplates.Candidates}) a column of a dataset with
     * these structure and subclass tokens resolves against: the governing chain of the first token
     * that has one, tier by tier; the ADSL chain unless the dataset is ADSL itself (D9: an ADSL
     * variable copied into a BDS or OCCDS dataset keeps its ADSL definition); and the stems pooled
     * across every structure of every declared product. Not memoised — the caller builds a set once
     * per (structures, subclasses) and shares it.
     *
     * @param aEntries
     *            the entries of one sourced structure: {@link LibraryTemplates#storedEntries} of
     *            its structure, or the caller's own reader where it holds a richer view of the same
     *            product (the rule engine reads the first declared product's library view)
     */
    LibraryTemplates.Candidates templateCandidates(List<String> aStructures,
            List<String> aSubclassTokens,
            Function<SourcedStructure, List<LibraryTemplates.Entry>> aEntries);


    /**
     * The ADaM walk of a dataset: the structure named {@code aDomain}, else the structures its
     * declared class (or the conventional BDS prefix) resolves to through the governing chain.
     *
     * @param aStudyClass
     *            the dataset's class as its metadata library declares it
     * @param aDeclaredSubClasses
     *            the dataset's declared {@code def:SubClass} names
     */
    List<StandardVariable> adamVariables(String aDomain,
            Function<String, @Nullable String> aStudyClass,
            Function<String, List<String>> aDeclaredSubClasses);


    /**
     * The distinct values of one CT attribute ({@code Codelist CCODE}, {@code Term Value}, …) of
     * the requested CT package — the configured one or one the store loads; empty when neither is
     * the requested package or the attribute is unknown.
     */
    List<String> codelistAttribute(String aCtPackageId, String aCtAttribute);
}
