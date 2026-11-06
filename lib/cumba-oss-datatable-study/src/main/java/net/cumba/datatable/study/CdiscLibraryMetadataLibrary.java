package net.cumba.datatable.study;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import net.cumba.cdisc.metadata.store.StoredCodelist;
import net.cumba.cdisc.metadata.store.StoredCtPackage;
import net.cumba.cdisc.metadata.store.StoredDataStructure;
import net.cumba.cdisc.metadata.store.StoredDataset;
import net.cumba.cdisc.metadata.store.StoredField;
import net.cumba.cdisc.metadata.store.StoredProduct;
import net.cumba.cdisc.metadata.store.StoredScenario;
import net.cumba.cdisc.metadata.store.StoredTerm;
import net.cumba.cdisc.metadata.store.StoredVariable;
import net.cumba.cdisc.metadata.store.StoredVariableSet;
import net.cumba.cdisc.metadata.store.standards.CdashDomain;
import net.cumba.datatable.metadata.ICodeList;
import net.cumba.datatable.metadata.ICodelistEntry;
import net.cumba.datatable.metadata.IColumnMetadata;
import net.cumba.datatable.metadata.IDataTableMetadata;
import net.cumba.datatable.metadata.IMetadataLibrary;
import net.cumba.datatable.values.DataValueType;
import org.jspecify.annotations.Nullable;

/**
 * An {@link IMetadataLibrary} adapter for pre-fetched CDISC Library API objects. Populates the
 * {@link MetadataKeys} contract so that the rule engine's {@code MetadataLibraryProvider} can read
 * the result uniformly. The datatable-typed view of the store's products, and so a member of the
 * study readers (moved whole from the engine, PLAN-metadata-store-split MS-Q9 (7)).
 *
 * <p>
 * Construct instances via the static factories:
 * </p>
 * <ul>
 * <li>{@link #fromStoredSdtm(String, String, StoredProduct, List, List)} — SDTM / SDTMIG</li>
 * <li>{@link #fromStoredAdam(String, String, StoredProduct, List, List, List)} — ADaM / ADaMIG,
 * with an optional SDTM CT fallback for codelists that ADaM variables reference but that live in
 * SDTM CT (e.g. {@code SEX}, {@code RACE})</li>
 * <li>{@link #fromStoredCdash(String, String, List, List, List, List)} — a CDASH IG, one table per
 * CDASH domain ({@code PLAN-corej-engine-cdash-metadata} C-5)</li>
 * </ul>
 *
 * <p>
 * The resulting library is eagerly built and immutable. API calls are never made during metadata
 * lookups — all data is pre-fetched by the caller.
 * </p>
 */
public final class CdiscLibraryMetadataLibrary implements IMetadataLibrary
{

    private final String name;

    private final String version;

    private final List<IDataTableMetadata> tables;

    private final Map<String, IDataTableMetadata> tableIndex;

    private final List<ICodeList> codelists;

    private final Map<String, ICodeList> codelistIndex;

    private final Map<String, Object> meta;

    /**
     * {@code PLAN-corej-engine-cdash-scenarios} DS-D14 — a CDASH IG's scenario field tables, keyed
     * {@link #scenarioKey}; empty for every non-CDASH library. Never among
     * {@link #getDataTables()}: a scenario is no dataset of the IG.
     */
    private final Map<String, IDataTableMetadata> cdashScenarioTables;

    private CdiscLibraryMetadataLibrary(String aName, String aVersion,
            List<IDataTableMetadata> aTables, List<ICodeList> aCodelists, Map<String, Object> aMeta)
    {
        this(aName, aVersion, aTables, aCodelists, aMeta, Map.of());
    }


    private CdiscLibraryMetadataLibrary(String aName, String aVersion,
            List<IDataTableMetadata> aTables, List<ICodeList> aCodelists, Map<String, Object> aMeta,
            Map<String, IDataTableMetadata> aCdashScenarioTables)
    {
        cdashScenarioTables = Map.copyOf(aCdashScenarioTables);
        name = aName;
        version = aVersion;
        tables = List.copyOf(aTables);
        codelists = List.copyOf(aCodelists);
        meta = Map.copyOf(aMeta);

        Map<String, IDataTableMetadata> tix = new LinkedHashMap<>();
        for (IDataTableMetadata t : tables)
        {
            tix.put(t.getName().toUpperCase(java.util.Locale.ROOT), t);
        }
        tableIndex = Collections.unmodifiableMap(tix);

        Map<String, ICodeList> cix = new LinkedHashMap<>();
        for (ICodeList c : codelists)
        {
            cix.putIfAbsent(c.getName(), c);
        }
        codelistIndex = Collections.unmodifiableMap(cix);
    }

    // ------------------------------------------------------------------
    // Factories
    // ------------------------------------------------------------------


    /**
     * The SDTM-family factory — cache plan §4.3.1: the library is built from the unified store's
     * own records. (The api-model {@code fromSdtm} overloads that projected onto this method were
     * deleted with the pickle read path, cache 8g.)
     *
     * @param aStandardName
     *            the standard name (e.g. {@code sdtmig})
     * @param aStandardVersion
     *            the standard version (e.g. {@code 3-4})
     * @param aProduct
     *            the stored IG product
     * @param aCtPackages
     *            the requested CT packages in <b>precedence order</b> (newest first); must be
     *            non-empty. Each package's own {@link StoredCtPackage#id()} is the id it was
     *            requested under ({@code null} for the anonymous no-CT package).
     * @param aPublishedCtPackages
     *            the published CT package ids for {@code PUBLISHED_CT_PACKAGES}. ⚠ On the
     *            store-backed path this MUST be the store's whole published enumeration
     *            ({@code MetadataStore.publishedCtPackages()}), never the requested ids — deriving
     *            it from what a run loaded is the live over-fire defect the store exists to fix
     *            (plan §1.1-1).
     * @return the assembled library
     */
    public static CdiscLibraryMetadataLibrary fromStoredSdtm(String aStandardName,
            String aStandardVersion, StoredProduct aProduct, List<StoredCtPackage> aCtPackages,
            List<String> aPublishedCtPackages)
    {
        Objects.requireNonNull(aStandardName, "standardName");
        Objects.requireNonNull(aStandardVersion, "standardVersion");
        Objects.requireNonNull(aProduct, "product");
        Objects.requireNonNull(aCtPackages, "ctPackages");
        Objects.requireNonNull(aPublishedCtPackages, "publishedCtPackages");
        if (aCtPackages.isEmpty())
        {
            throw new IllegalArgumentException(
                    "ctPackages must be non-empty — the no-CT path constructs "
                            + "MetadataLibraryProvider directly");
        }

        // 1. Build codelists with concept-id → submission-value resolution map. The precedence
        // order of aCtPackages is load-bearing: buildCodelists collapses the packages into one
        // map keyed by submission value with putIfAbsent, so the FIRST package carrying a
        // codelist wins (define-ct plan §4.3 — merge within a publishing set, order across).
        List<ICodeList> codelists = buildCodelists(aCtPackages);
        Map<String, String> conceptIdToSubmissionValue = buildConceptIdIndex(codelists);

        // 2. Iterate classes → datasets, building tables.
        List<IDataTableMetadata> tables = new ArrayList<>();
        for (net.cumba.cdisc.metadata.store.StoredClass klass : aProduct.classes())
        {
            String className = klass.name();
            List<StoredVariable> classVariables = sortByOrdinal(klass.classVariables());
            List<Map<String, String>> modelVariables = sdtmModelVariables(classVariables);

            for (StoredDataset dataset : klass.datasets())
            {
                // runbook W2 NN (W2-D5): a nameless store dataset is not served as a present ""
                if (isNamed(dataset.name()))
                {
                    tables.add(buildSdtmTable(dataset, className, modelVariables,
                            conceptIdToSubmissionValue));
                }
            }
        }

        Map<String, Object> libMeta = new LinkedHashMap<>();
        libMeta.put(MetadataKeys.STANDARD_NAME, aStandardName);
        libMeta.put(MetadataKeys.STANDARD_VERSION, aStandardVersion);
        List<String> ctVersions = ctVersionPerRoot(aCtPackages);
        if (!ctVersions.isEmpty())
        {
            libMeta.put(MetadataKeys.CT_VERSION, ctVersions);
        }
        if (!aPublishedCtPackages.isEmpty())
        {
            libMeta.put(MetadataKeys.PUBLISHED_CT_PACKAGES, List.copyOf(aPublishedCtPackages));
        }

        return new CdiscLibraryMetadataLibrary(aStandardName, aStandardVersion, tables, codelists,
                libMeta);
    }


    /**
     * The ADaM-family factory — see {@link #fromStoredSdtm} for the store seam and the
     * {@code aPublishedCtPackages} contract (on the store-backed path: the store's whole published
     * enumeration, never the requested ids).
     *
     * <p>
     * ⛔ ADaM-first ordering is the whole cross-set precedence mechanism: the two package lists are
     * concatenated ADaM-then-SDTM and collapsed by {@code buildCodelists}' submission-value
     * {@code putIfAbsent} — there is no per-root slot in the resulting library, deliberately.
     * Within each list the caller's order is the precedence order (newest first).
     * </p>
     *
     * @param aStandardName
     *            the standard name (e.g. {@code adamig})
     * @param aStandardVersion
     *            the standard version (e.g. {@code 1-3})
     * @param aProduct
     *            the stored ADaM product
     * @param aAdamCtPackages
     *            the ADaM CT packages in precedence order; must be non-empty
     * @param aSdtmCtPackages
     *            SDTM CT packages exposed as a fallback for ADaM variables referencing SDTM-defined
     *            terminology (e.g. {@code SEX}, {@code RACE}); may be empty
     * @param aPublishedCtPackages
     *            the published CT package ids for {@code PUBLISHED_CT_PACKAGES}
     * @return the assembled library
     */
    public static CdiscLibraryMetadataLibrary fromStoredAdam(String aStandardName,
            String aStandardVersion, StoredProduct aProduct, List<StoredCtPackage> aAdamCtPackages,
            List<StoredCtPackage> aSdtmCtPackages, List<String> aPublishedCtPackages)
    {
        Objects.requireNonNull(aStandardName, "standardName");
        Objects.requireNonNull(aStandardVersion, "standardVersion");
        Objects.requireNonNull(aProduct, "product");
        Objects.requireNonNull(aAdamCtPackages, "adamCtPackages");
        Objects.requireNonNull(aSdtmCtPackages, "sdtmCtPackages");
        Objects.requireNonNull(aPublishedCtPackages, "publishedCtPackages");
        if (aAdamCtPackages.isEmpty())
        {
            throw new IllegalArgumentException(
                    "adamCtPackages must be non-empty — the no-CT path constructs "
                            + "MetadataLibraryProvider directly");
        }

        // 1. Merge codelists from ADaM CT (primary) and SDTM CT (fallback), each set internally
        // in precedence order.
        List<StoredCtPackage> orderedCts = new ArrayList<>(aAdamCtPackages);
        orderedCts.addAll(aSdtmCtPackages);
        List<ICodeList> codelists = buildCodelists(orderedCts);
        Map<String, String> conceptIdToSubmissionValue = buildConceptIdIndex(codelists);

        // 2. Iterate data structures → variable sets → variables.
        List<IDataTableMetadata> tables = new ArrayList<>();
        for (StoredDataStructure ds : aProduct.dataStructures())
        {
            String className = ds.className();

            List<StoredVariable> flattened = new ArrayList<>();
            for (StoredVariableSet set : ds.variableSets())
            {
                flattened.addAll(set.variables());
            }
            List<StoredVariable> ordered = sortByOrdinal(flattened);
            List<Map<String, String>> modelVariables = adamModelVariables(ordered);

            // runbook W2 NN (W2-D5): a nameless data structure is not served as a present ""
            if (isNamed(ds.name()))
            {
                tables.add(buildAdamTable(ds, className, ordered, modelVariables,
                        conceptIdToSubmissionValue));
            }
        }

        Map<String, Object> libMeta = new LinkedHashMap<>();
        libMeta.put(MetadataKeys.STANDARD_NAME, aStandardName);
        libMeta.put(MetadataKeys.STANDARD_VERSION, aStandardVersion);
        List<String> ctVersions = ctVersionPerRoot(orderedCts);
        if (!ctVersions.isEmpty())
        {
            libMeta.put(MetadataKeys.CT_VERSION, ctVersions);
        }
        if (!aPublishedCtPackages.isEmpty())
        {
            libMeta.put(MetadataKeys.PUBLISHED_CT_PACKAGES, List.copyOf(aPublishedCtPackages));
        }

        return new CdiscLibraryMetadataLibrary(aStandardName, aStandardVersion, tables, codelists,
                libMeta);
    }


    /**
     * The CDASH factory ({@code PLAN-corej-engine-cdash-metadata} C-5, CE-D13): one table per
     * domain of the bound CDASH IG — the domains a CDASH-mode {@code StoreStandardsView} built once
     * ({@code StoreStandardsView.cdashDomains()}, CE-D12) — whose columns are the domain-level
     * fields in ordinal order, each with its label, {@code simpleDatatype}, its core
     * <b>verbatim</b> ({@code HR} / {@code R/C} / {@code O}: CDASHIG's own vocabulary, never mapped
     * to SDTM's, catalog {@code Q361}) and its codelist. The table carries the domain's CDASH class
     * and no model variables (a CDASH run reads no SDTM model, CE-D3).
     *
     * <p>
     * The codelist of a field is its published short name when the IG prints one (CDASHIG 2.3,
     * {@code codelistSubmissionValues}), else its first C-code ({@code codelistIds}, CDASHIG 1.1.1
     * to 2.2) resolved to the bound CT's submission value, else the raw C-code — the SDTM path's
     * resolution. A field whose row binds several codelists (a CDASH field and its CDASH subset,
     * {@code (CCCAT);(ONCRSCAT)}) serves them all, in the row's order and named the same way, as
     * {@link MetadataKeys#CODELISTS} (G-515); {@code getCodelist()} stays the first. A
     * scenario-only domain is a table with <b>no</b> column: the domain is standard, but its field
     * table is the matched scenario's, which the caller must refuse to answer from this table
     * ({@code CdashDomain.hasFieldTable()}).
     * </p>
     *
     * @param aStandardName
     *            the standard name ({@code cdashig})
     * @param aStandardVersion
     *            the standard version ({@code 2-3})
     * @param aDomains
     *            the CDASH IG's domains, in product order
     * @param aCdashCtPackages
     *            the {@code cdashct} packages in precedence order
     * @param aSdtmCtPackages
     *            the {@code sdtmct} packages in precedence order; the two lists together must be
     *            non-empty (the no-CT path passes one anonymous empty package)
     * @param aPublishedCtPackages
     *            the store's whole published CT enumeration (see {@link #fromStoredSdtm})
     * @return the assembled library
     */
    public static CdiscLibraryMetadataLibrary fromStoredCdash(String aStandardName,
            String aStandardVersion, List<CdashDomain> aDomains,
            List<StoredCtPackage> aCdashCtPackages, List<StoredCtPackage> aSdtmCtPackages,
            List<String> aPublishedCtPackages)
    {
        Objects.requireNonNull(aStandardName, "standardName");
        Objects.requireNonNull(aStandardVersion, "standardVersion");
        Objects.requireNonNull(aDomains, "domains");
        Objects.requireNonNull(aPublishedCtPackages, "publishedCtPackages");
        // CE-D4: cdashct first, then sdtmct — collapsed by buildCodelists' putIfAbsent, as fromAdam
        List<StoredCtPackage> orderedCts = new ArrayList<>(aCdashCtPackages);
        orderedCts.addAll(aSdtmCtPackages);
        if (orderedCts.isEmpty())
        {
            throw new IllegalArgumentException(
                    "the CT packages must be non-empty — the no-CT path passes one anonymous "
                            + "empty package");
        }
        List<ICodeList> codelists = buildCodelists(orderedCts);
        Map<String, String> conceptIdToSubmissionValue = buildConceptIdIndex(codelists);

        List<IDataTableMetadata> tables = new ArrayList<>(aDomains.size());
        Map<String, IDataTableMetadata> scenarioTables = new LinkedHashMap<>();
        for (CdashDomain domain : aDomains)
        {
            tables.add(buildCdashTable(domain, conceptIdToSubmissionValue));
            // DS-D14: each scenario's field table, built as the domain's is (cores, CE-D13
            // codelists), the placed scenario's reads answer from (template fields left out: they
            // name no variable)
            for (StoredScenario sc : domain.scenarios())
            {
                String scenarioName = sc.scenario();
                if (scenarioName != null && isNamed(scenarioName))
                {
                    scenarioTables.put(scenarioKey(domain.code(), scenarioName),
                            buildCdashFieldTable(domain.code(), domain.label(), domain.className(),
                                    sc.fields(), conceptIdToSubmissionValue));
                }
            }
        }

        Map<String, Object> libMeta = new LinkedHashMap<>();
        libMeta.put(MetadataKeys.STANDARD_NAME, aStandardName);
        libMeta.put(MetadataKeys.STANDARD_VERSION, aStandardVersion);
        List<String> ctVersions = ctVersionPerRoot(orderedCts);
        if (!ctVersions.isEmpty())
        {
            libMeta.put(MetadataKeys.CT_VERSION, ctVersions);
        }
        if (!aPublishedCtPackages.isEmpty())
        {
            libMeta.put(MetadataKeys.PUBLISHED_CT_PACKAGES, List.copyOf(aPublishedCtPackages));
        }
        return new CdiscLibraryMetadataLibrary(aStandardName, aStandardVersion, tables, codelists,
                libMeta, scenarioTables);
    }


    /**
     * {@code PLAN-corej-engine-cdash-scenarios} DS-D14 — the field table of a CDASH IG scenario
     * (its fields in source order with their cores and codelists, as {@link #getDataTable} serves a
     * domain's), the read a dataset placed in that scenario answers from.
     *
     * @param aDomain
     *            the domain code, any case
     * @param aScenario
     *            the exact scenario name
     * @return the table, or empty when this is no CDASH library or the IG has no such scenario
     */
    public Optional<IDataTableMetadata> getCdashScenarioTable(String aDomain, String aScenario)
    {
        return Optional.ofNullable(cdashScenarioTables
                .get(scenarioKey(aDomain.strip().toUpperCase(java.util.Locale.ROOT), aScenario)));
    }


    private static String scenarioKey(String aDomain, String aScenario)
    {
        return aDomain + '\u0000' + aScenario;
    }


    private static IDataTableMetadata buildCdashTable(CdashDomain aDomain,
            Map<String, String> aConceptIdToSubmissionValue)
    {
        return buildCdashFieldTable(aDomain.code(), aDomain.label(), aDomain.className(),
                aDomain.fields(), aConceptIdToSubmissionValue);
    }


    private static IDataTableMetadata buildCdashFieldTable(String aCode, @Nullable String aLabel,
            @Nullable String aClassName, List<StoredField> aFields,
            Map<String, String> aConceptIdToSubmissionValue)
    {
        List<IColumnMetadata> columns = new ArrayList<>(aFields.size());
        int idx = 0;
        for (StoredField f : aFields)
        {
            if (f.name() == null || f.name().isBlank() || f.name().indexOf('[') >= 0)
            {
                continue;
            }
            columns.add(CdiscColumnMetadata.of(Objects.requireNonNull(f.name(), "named"), f.label(),
                    idx++, mapSimpleDatatype(f.simpleDatatype()), f.core(), null,
                    cdashCodelistRef(f, aConceptIdToSubmissionValue),
                    cdashCodelistRefs(f, aConceptIdToSubmissionValue)));
        }
        Map<String, Object> tableMeta = new LinkedHashMap<>();
        tableMeta.put(MetadataKeys.IS_CUSTOM_DOMAIN, false);
        if (aClassName != null)
        {
            tableMeta.put(MetadataKeys.CLASS_NAME, aClassName);
        }
        return new CdiscTableMetadata(aCode, aLabel, aClassName, /* structure */ null, columns,
                tableMeta);
    }


    /**
     * CE-D13 — a CDASH field's codelist: the published short name (2.3), else the first C-code
     * resolved to the bound CT's submission value (1.1.1 to 2.2), else the raw C-code, else none.
     */
    private static @Nullable String cdashCodelistRef(StoredField aField,
            Map<String, String> aConceptIdToSubmissionValue)
    {
        List<String> shortNames = aField.codelistSubmissionValues();
        if (shortNames != null && !shortNames.isEmpty() && isNamed(shortNames.get(0)))
        {
            return shortNames.get(0);
        }
        List<String> ids = aField.codelistIds();
        if (ids != null && !ids.isEmpty() && isNamed(ids.get(0)))
        {
            return aConceptIdToSubmissionValue.getOrDefault(ids.get(0), ids.get(0));
        }
        return null;
    }


    /**
     * G-515 ({@code PLAN-corej-engine-cdash-multi-codelist-fields} D2) — every codelist a CDASH
     * field's row binds, in the row's order: the published short names when the IG prints them,
     * else each C-code resolved to the bound CT's submission value, else raw; nameless entries
     * dropped, a repeated reference kept as published. {@link #cdashCodelistRef} stays the head
     * rule ({@code getCodelist()}); a list whose head differs from it is not served (review L4).
     */
    private static List<String> cdashCodelistRefs(StoredField aField,
            Map<String, String> aConceptIdToSubmissionValue)
    {
        List<String> shortNames = named(aField.codelistSubmissionValues());
        if (!shortNames.isEmpty())
        {
            return shortNames;
        }
        return resolved(named(aField.codelistIds()), aConceptIdToSubmissionValue);
    }


    /** The named entries of a stored reference list, in order ({@code null} reads as none). */
    private static List<String> named(@Nullable List<String> aRefs)
    {
        if (aRefs == null || aRefs.isEmpty())
        {
            return List.of();
        }
        List<String> out = new ArrayList<>(aRefs.size());
        for (String ref : aRefs)
        {
            if (isNamed(ref))
            {
                out.add(ref);
            }
        }
        return out;
    }


    /** Each C-code resolved to the bound CT's submission value, an unresolved one kept raw. */
    private static List<String> resolved(List<String> aConceptIds,
            Map<String, String> aConceptIdToSubmissionValue)
    {
        List<String> out = new ArrayList<>(aConceptIds.size());
        for (String id : aConceptIds)
        {
            out.add(aConceptIdToSubmissionValue.getOrDefault(id, id));
        }
        return out;
    }

    // ------------------------------------------------------------------
    // IMetadataLibrary implementation
    // ------------------------------------------------------------------


    @Override
    public String getName()
    {
        return name;
    }


    @Override
    public String getVersion()
    {
        return version;
    }


    @Override
    public boolean isColumnNameCaseSensitive()
    {
        return false;
    }


    @Override
    public List<IDataTableMetadata> getDataTables()
    {
        return tables;
    }


    @Override
    public Optional<IDataTableMetadata> getDataTable(String aName)
    {
        if (aName == null)
        {
            return Optional.empty();
        }
        return Optional.ofNullable(tableIndex.get(aName.toUpperCase(java.util.Locale.ROOT)));
    }


    @Override
    public List<ICodeList> getCodelists()
    {
        return codelists;
    }


    @Override
    public Optional<ICodeList> getCodelist(String aName)
    {
        if (aName == null)
        {
            return Optional.empty();
        }
        return Optional.ofNullable(codelistIndex.get(aName));
    }


    @Override
    public Set<String> getMetaKeys()
    {
        return Collections.unmodifiableSet(meta.keySet());
    }


    @Override
    public Optional<Object> getMetaValue(String aKey)
    {
        return Optional.ofNullable(meta.get(aKey));
    }

    // ------------------------------------------------------------------
    // SDTM builders
    // ------------------------------------------------------------------


    private static IDataTableMetadata buildSdtmTable(StoredDataset aDataset,
            @Nullable String aClassName, List<Map<String, String>> aModelVariables,
            Map<String, String> aConceptIdToSubmissionValue)
    {
        String name = Objects.requireNonNull(aDataset.name(), "named by the caller");
        String label = aDataset.label();
        String structure = aDataset.datasetStructure();

        List<StoredVariable> ordered = sortByOrdinal(aDataset.variables());
        List<IColumnMetadata> columns = new ArrayList<>(ordered.size());
        int idx = 0;
        for (StoredVariable v : ordered)
        {
            // runbook W2 NN (W2-D5; NNL §1 skip precedent): a nameless variable is skipped, not
            // served as a present "", and consumes no ordinal — the served columns stay 0..n-1
            String variableName = v.name();
            if (variableName != null && isNamed(variableName))
            {
                columns.add(buildColumn(new ColumnSpec(variableName, v.label(), v.simpleDatatype(),
                        v.core(), v.role(), codelistIdsOf(v), idx++), aConceptIdToSubmissionValue));
            }
        }

        Map<String, Object> tableMeta = new LinkedHashMap<>();
        tableMeta.put(MetadataKeys.IS_CUSTOM_DOMAIN, false);
        if (aClassName != null)
        {
            tableMeta.put(MetadataKeys.CLASS_NAME, aClassName);
        }
        if (structure != null)
        {
            tableMeta.put(MetadataKeys.DATASET_STRUCTURE, structure);
        }
        if (!aModelVariables.isEmpty())
        {
            tableMeta.put(MetadataKeys.MODEL_VARIABLES, aModelVariables);
        }

        return new CdiscTableMetadata(name, label, aClassName, structure, columns, tableMeta);
    }


    /**
     * Builds the per-class Model variable maps (name, label, role, core, ordinal, simpleDatatype)
     * used by {@code get_model_filtered_variables} (Fix #3). Mirrors the column-map shape produced
     * by {@code MetadataLibraryProvider.columnToMap}.
     */
    private static List<Map<String, String>> sdtmModelVariables(
            List<StoredVariable> aClassVariables)
    {
        List<Map<String, String>> out = new ArrayList<>(aClassVariables.size());
        int idx = 0;
        for (StoredVariable v : aClassVariables)
        {
            Map<String, String> m = new LinkedHashMap<>();
            putIfPresent(m, "name", v.name());
            putIfPresent(m, "label", v.label());
            putIfPresent(m, "simpleDatatype", v.simpleDatatype());
            putIfPresent(m, "core", v.core());
            putIfPresent(m, "role", v.role());
            m.put("ordinal", Integer.toString(idx++));
            out.add(Collections.unmodifiableMap(m));
        }
        return Collections.unmodifiableList(out);
    }


    /**
     * Whether a store entry carries a name to serve it under — runbook W2 NN
     * ({@code FINDINGS-unowned-residuals} I2, W2-D5): a {@code null} or blank name is no name, and
     * the entry is skipped rather than served as a present {@code ""} (the NNL §1 skip precedent).
     */
    private static boolean isNamed(@Nullable String aName)
    {
        return aName != null && !aName.isBlank();
    }


    private static List<StoredVariable> sortByOrdinal(List<StoredVariable> aVariables)
    {
        List<StoredVariable> copy = new ArrayList<>(aVariables);
        copy.sort(Comparator.comparingInt(v -> parseOrdinal(v.ordinal())));
        return copy;
    }


    private static void putIfPresent(Map<String, String> aMap, String aKey, @Nullable String aValue)
    {
        if (aValue != null)
        {
            aMap.put(aKey, aValue);
        }
    }


    /**
     * The variable's codelist refs, as stored ({@code null} reads as none). The head is
     * {@code getCodelist()}'s ref — identical to the api-model path's
     * {@code codelistLink().flatMap(Link::id)}, whose {@code getLink} contract returns the first
     * entry of a link array. Every ref is served as {@link MetadataKeys#CODELISTS} when there are
     * two or more: 25 base-product variables carry two to five (DS.DSDECOD, RS.RSCAT, MI.MISTRESC,
     * ADaM {@code --SEV} …; G-515, {@code PLAN-corej-engine-cdash-multi-codelist-fields} MC-D6).
     */
    private static List<String> codelistIdsOf(StoredVariable aVariable)
    {
        List<String> ids = aVariable.codelistIds();
        return ids == null ? List.of() : ids;
    }

    // ------------------------------------------------------------------
    // ADaM builders
    // ------------------------------------------------------------------


    private static IDataTableMetadata buildAdamTable(StoredDataStructure aDs,
            @Nullable String aClassName, List<StoredVariable> aOrderedVariables,
            List<Map<String, String>> aModelVariables,
            Map<String, String> aConceptIdToSubmissionValue)
    {
        String name = Objects.requireNonNull(aDs.name(), "named by the caller");
        String label = aDs.label();

        List<IColumnMetadata> columns = new ArrayList<>(aOrderedVariables.size());
        int idx = 0;
        for (StoredVariable v : aOrderedVariables)
        {
            // runbook W2 NN (W2-D5): skipped without consuming an ordinal, as on the SDTM path
            String variableName = v.name();
            if (variableName != null && isNamed(variableName))
            {
                columns.add(buildColumn(
                        new ColumnSpec(variableName, v.label(), v.simpleDatatype(), v.core(),
                                /* role */ null, codelistIdsOf(v), idx++),
                        aConceptIdToSubmissionValue));
            }
        }

        Map<String, Object> tableMeta = new LinkedHashMap<>();
        tableMeta.put(MetadataKeys.IS_CUSTOM_DOMAIN, false);
        if (aClassName != null)
        {
            tableMeta.put(MetadataKeys.CLASS_NAME, aClassName);
        }
        if (!aModelVariables.isEmpty())
        {
            tableMeta.put(MetadataKeys.MODEL_VARIABLES, aModelVariables);
        }

        // ADaM datasets don't carry a datasetStructure field like SDTM.
        return new CdiscTableMetadata(name, label, aClassName, /* structure */ null, columns,
                tableMeta);
    }


    private static List<Map<String, String>> adamModelVariables(List<StoredVariable> aVariables)
    {
        List<Map<String, String>> out = new ArrayList<>(aVariables.size());
        int idx = 0;
        for (StoredVariable v : aVariables)
        {
            Map<String, String> m = new LinkedHashMap<>();
            putIfPresent(m, "name", v.name());
            putIfPresent(m, "label", v.label());
            putIfPresent(m, "simpleDatatype", v.simpleDatatype());
            putIfPresent(m, "core", v.core());
            // No "role": the ADaM sources publish none. Even if a stored ADaM variable carried
            // one, emitting it here would silently widen what the deleted api-model path
            // answered — keep the shape stable.
            m.put("ordinal", Integer.toString(idx++));
            out.add(Collections.unmodifiableMap(m));
        }
        return Collections.unmodifiableList(out);
    }

    // ------------------------------------------------------------------
    // Column / codelist shared helpers
    // ------------------------------------------------------------------

    /**
     * Snapshot of the seven column properties from upstream ({@link StoredVariable}) needed to
     * build a {@link CdiscColumnMetadata}. Bundled to keep the {@link #buildColumn} signature
     * manageable. {@code codelistConceptIds} is the variable's whole stored list (G-515).
     */
    private record ColumnSpec(String name, @Nullable String label, @Nullable String simpleDatatype,
            @Nullable String core, @Nullable String role, List<String> codelistConceptIds,
            int index)
    {
    }

    private static IColumnMetadata buildColumn(ColumnSpec spec,
            Map<String, String> aConceptIdToSubmissionValue)
    {
        List<String> ids = spec.codelistConceptIds();
        String codelistRef = null;
        String head = ids.isEmpty() ? null : ids.get(0);
        if (head != null && !head.isEmpty())
        {
            // Resolve concept id → submission value when possible, otherwise keep raw id.
            codelistRef = aConceptIdToSubmissionValue.getOrDefault(head, head);
        }
        return CdiscColumnMetadata.of(spec.name(), spec.label(), spec.index(),
                mapSimpleDatatype(spec.simpleDatatype()), spec.core(), spec.role(), codelistRef,
                resolved(named(ids), aConceptIdToSubmissionValue));
    }


    /**
     * {@code CT_VERSION}'s value (define-ct plan §4.3): the precedence-winning package id per CT
     * <b>root</b> ({@code sdtmct} / {@code adamct} / {@code sendct} …), in first-seen order —
     * ADaM-first on {@code fromAdam} by construction. The winner is the first id of its root in
     * {@code aRefs}, because the same order decided the codelist merge. Anonymous packages
     * ({@code id == null}) contribute nothing, matching the pre-merge behaviour of leaving
     * {@code CtVersion} unset rather than inventing a value.
     */
    private static List<String> ctVersionPerRoot(List<StoredCtPackage> aPackages)
    {
        Map<String, String> winnerPerRoot = new LinkedHashMap<>();
        for (StoredCtPackage pkg : aPackages)
        {
            String id = pkg.id();
            if (id == null)
            {
                continue;
            }
            int i = id.indexOf("ct-");
            String root = i >= 0 ? id.substring(0, i + 2) : id;
            winnerPerRoot.putIfAbsent(root, id);
        }
        return List.copyOf(winnerPerRoot.values());
    }


    private static List<ICodeList> buildCodelists(List<StoredCtPackage> aPackages)
    {
        // Primary-wins merge: the first package's codelist for a given submission
        // value takes precedence over later packages.
        Map<String, ICodeList> seen = new LinkedHashMap<>();
        for (StoredCtPackage pkg : aPackages)
        {
            for (StoredCodelist cl : pkg.codelists())
            {
                String submissionValue = cl.submissionValue();
                if (submissionValue == null || submissionValue.isEmpty())
                {
                    continue;
                }
                seen.putIfAbsent(submissionValue, buildCodelist(cl));
            }
        }
        return List.copyOf(seen.values());
    }


    /**
     * Builds the engine-facing {@link ICodeList} from one stored codelist version — the P3 seam of
     * PLAN-codelist-terms-returntype.md §4.1.1: same target type as before, different source. The
     * stored {@code synonyms} are projected as meta values since runbook W1b DI3
     * ({@code PLAN-engine-gap-dict-unsupported} §4.2, coordinator D16) —
     * {@link MetadataKeys#TERM_SYNONYMS} on each term entry, {@link MetadataKeys#CODELIST_SYNONYMS}
     * on the codelist — so {@code codelist_terms(returntype="synonym")} reads them with no change
     * to the {@code cumba-datatable} entry interface; an unpublished ({@code null}) list is no meta
     * value, a published empty one an empty list. The stored {@code definition} (term and codelist
     * level) is still NOT projected — no accessor and no meta-key exists for it (cache plan
     * §4.3.1).
     */
    private static ICodeList buildCodelist(StoredCodelist aCodelist)
    {
        String submissionValue = aCodelist.submissionValue();
        String conceptId = aCodelist.conceptId();
        Boolean extensible = aCodelist.extensible();

        List<ICodelistEntry> entries = new ArrayList<>();
        for (StoredTerm term : aCodelist.terms())
        {
            String code = term.submissionValue();
            if (code == null)
            {
                continue;
            }
            String decode = term.preferredTerm() == null ? "" : term.preferredTerm();
            entries.add(new CdiscCodelistEntry(code, decode, term.conceptId(), term.synonyms()));
        }

        Map<String, Object> meta = new LinkedHashMap<>();
        if (conceptId != null)
        {
            meta.put(MetadataKeys.CODELIST_CONCEPT_ID, conceptId);
        }
        if (submissionValue != null)
        {
            meta.put(MetadataKeys.CODELIST_SUBMISSION_VALUE, submissionValue);
        }
        String preferredTerm = aCodelist.preferredTerm();
        if (preferredTerm != null)
        {
            meta.put(MetadataKeys.CODELIST_PREFERRED_TERM, preferredTerm);
        }
        List<String> synonyms = aCodelist.synonyms();
        if (synonyms != null)
        {
            meta.put(MetadataKeys.CODELIST_SYNONYMS, synonyms);
        }

        // Codelist name is the submission value, which the buildCodelists loop guarantees is
        // non-null/non-empty before this codelist is materialised.
        return new CdiscCodelist(
                Objects.requireNonNull(submissionValue, "codelist submission value"), extensible,
                entries, meta);
    }


    private static Map<String, String> buildConceptIdIndex(List<ICodeList> aCodelists)
    {
        Map<String, String> map = new HashMap<>();
        for (ICodeList cl : aCodelists)
        {
            Object conceptId = cl.getMetaValue(MetadataKeys.CODELIST_CONCEPT_ID).orElse(null);
            if (conceptId != null)
            {
                map.putIfAbsent(conceptId.toString(), cl.getName());
            }
        }
        return map;
    }


    private static DataValueType mapSimpleDatatype(@Nullable String aSimpleDatatype)
    {
        if (aSimpleDatatype == null)
        {
            return DataValueType.OTHER;
        }
        return switch (aSimpleDatatype)
        {
        case "Char", "text", "String" -> DataValueType.STRING;
        case "Num", "integer", "Integer" -> DataValueType.DOUBLE;
        case "float", "Float", "double", "Double" -> DataValueType.DOUBLE;
        case "boolean", "Boolean" -> DataValueType.BOOLEAN;
        default -> DataValueType.OTHER;
        };
    }


    private static int parseOrdinal(@Nullable String aOrdinal)
    {
        if (aOrdinal == null || aOrdinal.isEmpty())
        {
            return Integer.MAX_VALUE;
        }
        try
        {
            return Integer.parseInt(aOrdinal);
        }
        catch (NumberFormatException _)
        {
            return Integer.MAX_VALUE;
        }
    }

    // ------------------------------------------------------------------
    // Immutable backing records
    // ------------------------------------------------------------------

    private record CdiscTableMetadata(String name, @Nullable String label,
            @Nullable String className, @Nullable String structure, List<IColumnMetadata> columns,
            Map<String, Object> meta) implements IDataTableMetadata
    {

        @Override
        public String getName()
        {
            return name;
        }


        @Override
        public @Nullable String getLabel()
        {
            return label;
        }


        @Override
        public @Nullable URI getTableURI()
        {
            return null;
        }


        @Override
        public List<IColumnMetadata> getColumns()
        {
            // Unmodifiable: same reason as getEntries below (SpotBugs EI_EXPOSE_REP).
            return Collections.unmodifiableList(columns);
        }


        @Override
        public Optional<IColumnMetadata> getColumn(String aName)
        {
            if (aName == null)
            {
                return Optional.empty();
            }
            for (IColumnMetadata c : columns)
            {
                if (c.getName().equalsIgnoreCase(aName))
                {
                    return Optional.of(c);
                }
            }
            return Optional.empty();
        }


        @Override
        public @Nullable String getClassName()
        {
            return className;
        }


        @Override
        public @Nullable String getStructure()
        {
            return structure;
        }


        @Override
        public Set<String> getMetaKeys()
        {
            return Collections.unmodifiableSet(meta.keySet());
        }


        @Override
        public Optional<Object> getMetaValue(String aKey)
        {
            return Optional.ofNullable(meta.get(aKey));
        }
    }


    /**
     * A library column. {@code codelists} is the row's whole codelist list when it binds two or
     * more and its head is {@code codelist}, else empty (G-515, D2): it is served as
     * {@link MetadataKeys#CODELISTS} only when non-empty.
     */
    private record CdiscColumnMetadata(String name, @Nullable String label, int index,
            DataValueType type, @Nullable String core, @Nullable String role,
            @Nullable String codelist, List<String> codelists) implements IColumnMetadata
    {

        /**
         * Builds the column; the row's codelist list is kept only when it holds two or more and its
         * head is {@code aCodelist}, which keeps today's head rule (review L4: a blank first entry
         * shifts the list's head, and such a column stays first-only, as before).
         */
        static CdiscColumnMetadata of(String aName, @Nullable String aLabel, int aIndex,
                DataValueType aType, @Nullable String aCore, @Nullable String aRole,
                @Nullable String aCodelist, List<String> aCodelists)
        {
            List<String> served = aCodelists.size() >= 2 && aCodelists.get(0).equals(aCodelist)
                    ? List.copyOf(aCodelists)
                    : List.of();
            return new CdiscColumnMetadata(aName, aLabel, aIndex, aType, aCore, aRole, aCodelist,
                    served);
        }


        @Override
        public String getName()
        {
            return name;
        }


        @Override
        public @Nullable String getLabel()
        {
            return label;
        }


        @Override
        public @Nullable String getDisplayFormat()
        {
            return null;
        }


        @Override
        public int getIndex()
        {
            return index;
        }


        @Override
        public DataValueType getType()
        {
            return type;
        }


        @Override
        public int getLength()
        {
            return 0;
        }


        @Override
        public @Nullable String getNativeType()
        {
            // IColumnMetadata#getNativeType is @Nullable in this module's datatable, so the
            // pre-existing null return ("no source-native type") is preserved (no behavioural
            // change).
            return null;
        }


        @Override
        public int getKeySequence()
        {
            return 0;
        }


        @Override
        public boolean isByGroup()
        {
            return false;
        }


        @Override
        public @Nullable String getCore()
        {
            return core;
        }


        @Override
        public @Nullable String getRole()
        {
            return role;
        }


        @Override
        public @Nullable String getCodelist()
        {
            return codelist;
        }


        @Override
        public Set<String> getMetaKeys()
        {
            return codelists.isEmpty() ? Set.of() : Set.of(MetadataKeys.CODELISTS);
        }


        @Override
        public Optional<Object> getMetaValue(String aKey)
        {
            return MetadataKeys.CODELISTS.equals(aKey) && !codelists.isEmpty()
                    ? Optional.of(codelists)
                    : Optional.empty();
        }
    }


    private record CdiscCodelist(String name, @Nullable Boolean extensible,
            List<ICodelistEntry> entries, Map<String, Object> meta) implements ICodeList
    {

        @Override
        public String getName()
        {
            return name;
        }


        @Override
        public DataValueType getValueType()
        {
            return DataValueType.STRING;
        }


        @Override
        public List<ICodelistEntry> getEntries()
        {
            // Unmodifiable: the record is handed a plain ArrayList, so returning it directly let
            // a caller mutate the library's codelist (SpotBugs EI_EXPOSE_REP).
            return Collections.unmodifiableList(entries);
        }


        @Override
        public @Nullable Boolean isExtensible()
        {
            return extensible;
        }


        @Override
        public Set<String> getMetaKeys()
        {
            return Collections.unmodifiableSet(meta.keySet());
        }


        @Override
        public Optional<Object> getMetaValue(String aKey)
        {
            return Optional.ofNullable(meta.get(aKey));
        }
    }


    /**
     * One term of a store-built codelist. {@code synonyms} is the stored list itself (already an
     * immutable copy — {@code StoredTerm}'s compact constructor), served as the
     * {@link MetadataKeys#TERM_SYNONYMS} meta value; {@code null} (unpublished) is no meta value.
     */
    private record CdiscCodelistEntry(String code, String decode, @Nullable String conceptId,
            @Nullable List<String> synonyms) implements ICodelistEntry
    {

        @Override
        public String getCodeValue()
        {
            return code;
        }


        @Override
        public String getDecodeValue()
        {
            return decode;
        }


        @Override
        public @Nullable String getConceptId()
        {
            return conceptId;
        }


        @Override
        public Set<String> getMetaKeys()
        {
            return synonyms == null ? Set.of() : Set.of(MetadataKeys.TERM_SYNONYMS);
        }


        @Override
        public Optional<Object> getMetaValue(String aKey)
        {
            return MetadataKeys.TERM_SYNONYMS.equals(aKey) ? Optional.ofNullable(synonyms)
                    : Optional.empty();
        }
    }

}
