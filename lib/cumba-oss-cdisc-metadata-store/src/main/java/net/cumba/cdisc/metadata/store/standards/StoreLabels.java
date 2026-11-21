package net.cumba.cdisc.metadata.store.standards;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.cumba.cdisc.metadata.store.BaseIgView;
import net.cumba.cdisc.metadata.store.MetadataProductKeys;
import net.cumba.cdisc.metadata.store.MetadataStore;
import net.cumba.cdisc.metadata.store.StoredClass;
import net.cumba.cdisc.metadata.store.StoredDataset;
import net.cumba.cdisc.metadata.store.StoredProduct;
import net.cumba.cdisc.metadata.store.StoredVariable;

/**
 * The store's IG and model labels as a Define-XML document names them (PLAN-define-ct-evaluation
 * §4.4): the dataset and variable labels, the codelist c-codes, core designations and CDISC Notes
 * of an IG variable, and the model label of an Event / Intervention qualifier fragment — per call,
 * for any standard the document names. Built by {@link StoreCatalogue#labels}; the rule engine's
 * {@code StoreLibraryProvider} adapts it to its library interface (PLAN-metadata-store-split P4).
 *
 * <p>
 * <b>Coverage (D-10):</b> the SDTMIG / SENDIG families and their variants only; an ADaM (or any
 * other) standard answers empty and is NOT reported as a miss. <b>Keys (D-11):</b>
 * {@link MetadataProductKeys#igStoreKey} — the document's standard name folded
 * hyphen-insensitively, a variant mapped to its real catalogue key. <b>Base-IG view</b>
 * ({@code PLAN-bugfix-engine-define} SV): a SENDIG-AR / SENDIG-DART product is read through
 * {@link BaseIgView#productOf}, so the SENDIG domains the document does not print are answered from
 * the base SENDIG it names, exactly as the data side reads them. <b>Misses (D-14):</b> a product
 * the store does not hold — the IG, its model, or the base of an AR / DART / GENETOX product —
 * answers empty and is reported once per key to the caller's listener, which keeps the run's record
 * of them.
 * </p>
 */
public final class StoreLabels
{

    private static final String STANDARDS = "standards/";

    /** The domain an Event/Intervention qualifier fragment is borrowed into (FATESTCD). */
    private static final String FA_DOMAIN = "FA";

    /** The normalised observation class the model walk passes for the FA domain. */
    private static final String FA_CLASS = SdtmObservationClasses.FINDINGS_ABOUT;

    private final MetadataStore store;

    private final Consumer<String> missed;

    private final Map<String, Optional<StoredProduct>> products = new ConcurrentHashMap<>();

    StoreLabels(MetadataStore aStore, Consumer<String> aMissed)
    {
        store = aStore;
        missed = aMissed;
    }


    /** The IG's label of {@code aDatasetName}. */
    public Optional<String> datasetLabel(String aStandardName, String aStandardVersion,
            String aDatasetName)
    {
        return igProduct(aStandardName, aStandardVersion).flatMap(p -> dataset(p, aDatasetName))
                .map(StoredDataset::label);
    }


    /** The IG's label of {@code aVariableName} in {@code aDatasetName}. */
    public Optional<String> variableLabel(String aStandardName, String aStandardVersion,
            String aDatasetName, String aVariableName)
    {
        return variable(aStandardName, aStandardVersion, aDatasetName, aVariableName)
                .map(StoredVariable::label);
    }


    /**
     * The IG variable's whole {@code codelistIds} list (D-12: a multi-codelist variable answers
     * every c-code), empty when unpublished or the variable is not in the IG.
     */
    public List<String> variableCodelistCCodes(String aStandardName, String aStandardVersion,
            String aDatasetName, String aVariableName)
    {
        List<String> ids = variable(aStandardName, aStandardVersion, aDatasetName, aVariableName)
                .map(StoredVariable::codelistIds).orElse(null);
        return ids == null ? List.of() : ids;
    }


    /** The IG variable's core designation ({@code Req} / {@code Exp} / {@code Perm}). */
    public Optional<String> variableCoreDesignation(String aStandardName, String aStandardVersion,
            String aDatasetName, String aVariableName)
    {
        return variable(aStandardName, aStandardVersion, aDatasetName, aVariableName)
                .map(StoredVariable::core);
    }


    /**
     * The IG's CDISC Notes are the store's {@code description} — populated on every SENDIG 3.1.1
     * (675) and SDTMIG 3.3 (1 723) variable record, where {@code notes} is empty on all of them
     * (measured 2026-10-08, runbook W1b DT1 phase 0).
     */
    public Optional<String> variableDescription(String aStandardName, String aStandardVersion,
            String aDatasetName, String aVariableName)
    {
        return variable(aStandardName, aStandardVersion, aDatasetName, aVariableName)
                .map(StoredVariable::description);
    }


    /**
     * The label of the model's {@code --<fragment>} variable of the Events or Interventions class,
     * for an FA test code borrowed from it — only a root the model walk would let the FA domain use
     * ({@link #usableInFindingsAbout}); empty when the IG names no model the store holds.
     */
    public Optional<String> qualifierVariableLabel(String aStandardName, String aStandardVersion,
            String aFragment)
    {
        Optional<StoredProduct> model = igProduct(aStandardName, aStandardVersion)
                .map(StoredProduct::modelHref).flatMap(MetadataProductKeys::modelKeyOf)
                .flatMap(this::product);
        if (model.isEmpty())
        {
            return Optional.empty();
        }
        String wanted = "--" + aFragment;
        for (StoredClass clazz : model.get().classes())
        {
            String name = clazz.name();
            if (name == null
                    || !(name.equalsIgnoreCase("Events") || name.equalsIgnoreCase("Interventions")))
            {
                continue;
            }
            for (StoredVariable variable : clazz.classVariables())
            {
                if (wanted.equals(variable.name()) && variable.label() != null
                        && usableInFindingsAbout(variable))
                {
                    return Optional.of(variable.label());
                }
            }
        }
        return Optional.empty();
    }


    /**
     * Whether a qualifier root answers for an FA test code (review F8): the fragment is a FATESTCD
     * value, so the variable is judged as the model walk judges it for the FA domain, class
     * {@code FINDINGS ABOUT} ({@link UsageRestrictions#allowsDomain}). A root restricted to another
     * domain ({@code --METHOD} "EX domain only" in the SDTM 1.5–1.8 models after the errata,
     * {@code --EVDTYP} "MH domain only") is not a qualifier FA can borrow; a root without a
     * restriction, or with a study-type one, still is.
     */
    private static boolean usableInFindingsAbout(StoredVariable aVariable)
    {
        return aVariable.usageRestrictions() == null || UsageRestrictions
                .parse(aVariable.usageRestrictions()).allowsDomain(FA_DOMAIN, FA_CLASS);
    }


    private Optional<StoredProduct> igProduct(String aStandardName, String aStandardVersion)
    {
        return MetadataProductKeys.igStoreKey(aStandardName, aStandardVersion)
                .flatMap(this::product);
    }


    /**
     * The product under {@code aKey}, cached per key: an IG product composed with its base
     * ({@link BaseIgView#productOf} — {@code PLAN-bugfix-engine-define} SV, T1), a model as stored.
     * A product the store lacks is a miss (D-14); so is the base of an AR / DART / GENETOX product
     * the store lacks — the product then answers as stored, and the miss names the base.
     */
    private Optional<StoredProduct> product(String aKey)
    {
        return products.computeIfAbsent(aKey, key ->
        {
            Optional<StoredProduct> held = aKey.startsWith(STANDARDS)
                    ? BaseIgView.productOf(store, key)
                    : store.product(key);
            if (held.isEmpty())
            {
                missed.accept(key);
                return held;
            }
            String baseKey = BaseIgView.baseKeyFor(key);
            if (baseKey != null && store.product(baseKey).isEmpty())
            {
                missed.accept(baseKey);
            }
            return held;
        });
    }


    private Optional<StoredVariable> variable(String aStandardName, String aStandardVersion,
            String aDatasetName, String aVariableName)
    {
        Optional<StoredDataset> dataset = igProduct(aStandardName, aStandardVersion)
                .flatMap(p -> dataset(p, aDatasetName));
        if (dataset.isEmpty())
        {
            return Optional.empty();
        }
        for (StoredVariable variable : dataset.get().variables())
        {
            if (aVariableName.equals(variable.name()))
            {
                return Optional.of(variable);
            }
        }
        return Optional.empty();
    }


    /** The IG's dataset by name: under a class first, then the product's top-level list. */
    private static Optional<StoredDataset> dataset(StoredProduct aProduct, String aDatasetName)
    {
        for (StoredClass clazz : aProduct.classes())
        {
            for (StoredDataset dataset : clazz.datasets())
            {
                if (aDatasetName.equals(dataset.name()))
                {
                    return Optional.of(dataset);
                }
            }
        }
        for (StoredDataset dataset : aProduct.datasets())
        {
            if (aDatasetName.equals(dataset.name()))
            {
                return Optional.of(dataset);
            }
        }
        return Optional.empty();
    }
}
