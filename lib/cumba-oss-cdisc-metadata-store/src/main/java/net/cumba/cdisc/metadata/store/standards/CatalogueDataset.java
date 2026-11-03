package net.cumba.cdisc.metadata.store.standards;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.SequencedSet;
import net.cumba.cdisc.metadata.store.StoredClass;
import net.cumba.cdisc.metadata.store.StoredDataStructure;
import net.cumba.cdisc.metadata.store.StoredDataset;
import net.cumba.cdisc.metadata.store.StoredProduct;
import net.cumba.cdisc.metadata.store.StoredVariable;
import net.cumba.cdisc.metadata.store.StoredVariableSet;
import org.jspecify.annotations.Nullable;

/**
 * One dataset of an IG product as the standard files it — its class, its data structure and
 * subclass, and the variable names the standard declares for it — the unit a rule's scope is judged
 * on over a standard (the rule editor's scope universe), with the stored records behind it (the
 * dataset, the class filing it, its data structure, the model) for the variable details the rule
 * editor's catalogue lists. Built by {@link StoreCatalogue#datasets}; moved from the engine's
 * {@code RuleInsight} (PLAN-metadata-store-split P4b, MS-Q9 (4)), which keeps only the scope
 * judgement.
 *
 * <p>
 * An SDTM / SEND IG files its datasets under its classes (the product-level list is empty for
 * SDTMIG / SENDIG); a product that lists datasets at the top carries no class. Both are read, first
 * occurrence of a name wins. An ADaM IG names no datasets, only data structures (ADSL, BDS, OCCDS,
 * …): each structure is the unit then, its class and structure the store's structure token
 * ({@link AdamStructures#structureTokenOf}, else the published class), its subclass
 * {@link AdamStructures#subClassOf}.
 * </p>
 */
public final class CatalogueDataset
{

    private final String productKey;

    private final String name;

    private final @Nullable String className;

    private final @Nullable String structureName;

    private final List<String> subclasses;

    private final @Nullable StoredDataset dataset;

    private final @Nullable StoredClass owner;

    private final @Nullable StoredDataStructure structure;

    private final @Nullable StoredProduct model;

    private CatalogueDataset(String aProductKey, String aName, @Nullable String aClassName,
            @Nullable String aStructureName, List<String> aSubclasses,
            @Nullable StoredDataset aDataset, @Nullable StoredClass aOwner,
            @Nullable StoredDataStructure aStructure, @Nullable StoredProduct aModel)
    {
        productKey = aProductKey;
        name = aName;
        className = aClassName;
        structureName = aStructureName;
        subclasses = List.copyOf(aSubclasses);
        dataset = aDataset;
        owner = aOwner;
        structure = aStructure;
        model = aModel;
    }


    /**
     * The datasets of {@code aProduct} (see the class javadoc), in the product's order.
     *
     * @param aProduct
     *            the IG product, as the base-IG view reads it
     * @param aModel
     *            the model the IG is built on, or {@code null}
     */
    static List<CatalogueDataset> of(StoredProduct aProduct, @Nullable StoredProduct aModel)
    {
        Map<String, StoredDataset> datasets = new LinkedHashMap<>();
        Map<String, StoredClass> owners = new java.util.HashMap<>();
        for (StoredDataset ds : aProduct.datasets())
        {
            if (ds.name() != null && !ds.name().isBlank())
            {
                datasets.putIfAbsent(ds.name(), ds);
            }
        }
        for (StoredClass c : aProduct.classes())
        {
            for (StoredDataset ds : c.datasets())
            {
                if (ds.name() != null && !ds.name().isBlank())
                {
                    datasets.putIfAbsent(ds.name(), ds);
                    owners.putIfAbsent(ds.name(), c);
                }
            }
        }
        List<CatalogueDataset> out = new ArrayList<>();
        for (Map.Entry<String, StoredDataset> entry : datasets.entrySet())
        {
            StoredDataset ds = entry.getValue();
            StoredClass owner = owners.get(entry.getKey());
            StoredDataStructure structure = structureOf(aProduct, ds.datasetStructure());
            String className = owner != null ? owner.name()
                    : structure != null ? structure.className() : null;
            String structureName = ds.datasetStructure() != null ? ds.datasetStructure()
                    : structure != null ? structure.name() : null;
            out.add(new CatalogueDataset(aProduct.key(), entry.getKey(), className, structureName,
                    structure == null || structure.subClass() == null ? List.of()
                            : List.of(structure.subClass()),
                    ds, owner, structure, aModel));
        }
        if (datasets.isEmpty())
        {
            for (StoredDataStructure s : aProduct.dataStructures())
            {
                if (s.name() == null || s.name().isBlank())
                {
                    continue;
                }
                // The structure token the scope axes judge (BASIC DATA STRUCTURE, ...): ADaMIG 1.3
                // spells it in className, the older products spell a short label there (BDS,
                // OCCDS, ADAE) and adam-tte-1-0 publishes none at all — read through the store's
                // own mapping (aliases + per-product overrides), the one the rule run resolves a
                // declared product with; the name stays the label an author knows the structure
                // by.
                String token = AdamStructures.structureTokenOf(aProduct.key(), s);
                if (token == null)
                {
                    token = s.className();
                }
                String sub = AdamStructures.subClassOf(aProduct.key(), s);
                out.add(new CatalogueDataset(aProduct.key(), s.name(), token, token,
                        sub == null ? List.of() : List.of(sub), null, null, s, null));
            }
        }
        return List.copyOf(out);
    }


    /** The product key ({@code standards/sdtmig/3-4}). */
    public String productKey()
    {
        return productKey;
    }


    /** The dataset name (an ADaM structure's name). */
    public String name()
    {
        return name;
    }


    /**
     * The observation class the standard files the dataset under (SDTM / SEND), else its data
     * structure's class name, or an ADaM structure's token; {@code null} when none.
     */
    public @Nullable String className()
    {
        return className;
    }


    /** The dataset's data structure (an ADaM structure's token), or {@code null}. */
    public @Nullable String structureName()
    {
        return structureName;
    }


    /** The data structure's subclass, at most one; empty when none. */
    public List<String> subclasses()
    {
        return subclasses;
    }


    /**
     * The stored dataset as the product files it, or {@code null} for an ADaM data structure (an
     * ADaM IG names no datasets).
     */
    public @Nullable StoredDataset dataset()
    {
        return dataset;
    }


    /** The class the product files the dataset under, or {@code null} (a top-level dataset). */
    public @Nullable StoredClass owner()
    {
        return owner;
    }


    /**
     * The data structure the dataset names (found by name, ignoring case), an ADaM IG's structure
     * itself, or {@code null}.
     */
    public @Nullable StoredDataStructure structure()
    {
        return structure;
    }


    /**
     * The model the IG is built on (the store's one IG &rarr; model link), or {@code null}: none
     * linked, or an ADaM data structure.
     */
    public @Nullable StoredProduct model()
    {
        return model;
    }


    /** The dataset's own variables, the standard's order; empty for an ADaM data structure. */
    public List<StoredVariable> variables()
    {
        return dataset == null ? List.of() : dataset.variables();
    }


    /** The class variables of the class the product files the dataset under; empty when none. */
    public List<StoredVariable> classVariables()
    {
        return owner == null ? List.of() : owner.classVariables();
    }


    /**
     * The model's class-level variables ({@code --} forms) of the class the product files the
     * dataset under: every model class of that name, ignoring case, in the model's order. Only the
     * class itself: the shared General Observations variables are not added here, only their names
     * in {@link #variableNames}. Empty without an owner, an owner name or a model.
     */
    public List<StoredVariable> modelClassVariables()
    {
        if (owner == null || owner.name() == null || model == null)
        {
            return List.of();
        }
        List<StoredVariable> out = new ArrayList<>();
        for (StoredClass c : model.classes())
        {
            if (owner.name().equalsIgnoreCase(c.name()))
            {
                out.addAll(c.classVariables());
            }
        }
        return List.copyOf(out);
    }


    /** The variables of the data structure's variable sets, set by set; empty without one. */
    public List<StoredVariable> structureVariables()
    {
        if (structure == null)
        {
            return List.of();
        }
        List<StoredVariable> out = new ArrayList<>();
        for (StoredVariableSet set : structure.variableSets())
        {
            out.addAll(set.variables());
        }
        return List.copyOf(out);
    }


    /**
     * The distinct variable names the standard declares for the dataset, first occurrence first:
     * its own variables, its class's class variables and its structure's variable sets, then the
     * model's class-level variables of its class ({@code --} forms kept) — for a
     * general-observation class with the shared General Observations variables
     * ({@link SdtmObservationClasses}); an ADaM structure's variable sets.
     */
    public SequencedSet<String> variableNames()
    {
        SequencedSet<String> out = new LinkedHashSet<>();
        for (StoredVariable v : variables())
        {
            addName(v, out);
        }
        for (StoredVariable v : classVariables())
        {
            addName(v, out);
        }
        for (StoredVariable v : structureVariables())
        {
            addName(v, out);
        }
        if (owner != null && model != null && owner.name() != null)
        {
            String wanted = owner.name().toUpperCase(Locale.ROOT);
            boolean general = SdtmObservationClasses.isDetectable(wanted);
            for (StoredClass c : model.classes())
            {
                String n = c.name() == null ? "" : c.name().toUpperCase(Locale.ROOT);
                if (n.equals(wanted)
                        || (general && SdtmObservationClasses.GENERAL_OBSERVATIONS.equals(n)))
                {
                    for (StoredVariable v : c.classVariables())
                    {
                        addName(v, out);
                    }
                }
            }
        }
        return out;
    }


    private static @Nullable StoredDataStructure structureOf(StoredProduct aProduct,
            @Nullable String aStructureName)
    {
        if (aStructureName == null)
        {
            return null;
        }
        for (StoredDataStructure s : aProduct.dataStructures())
        {
            if (aStructureName.equalsIgnoreCase(s.name()))
            {
                return s;
            }
        }
        return null;
    }


    private static void addName(StoredVariable aVariable, SequencedSet<String> aOut)
    {
        if (aVariable.name() != null && !aVariable.name().isBlank())
        {
            aOut.add(aVariable.name());
        }
    }
}
