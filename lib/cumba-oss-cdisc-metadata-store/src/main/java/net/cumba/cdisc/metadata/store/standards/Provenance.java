package net.cumba.cdisc.metadata.store.standards;

import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * Where one answer of the standards API came from: the tier of the ladder that answered, the kind
 * of source behind it and, when a stored product answered, that product's key. Every answer the
 * store gives carries one (PLAN-metadata-store-split MS-Q6), so a consumer's policy — which tier a
 * given rule function may use — is applied to the answer instead of re-implementing the lookup.
 *
 * @param tier
 *            the ladder tier that answered
 * @param source
 *            the kind of source behind the tier
 * @param productKey
 *            the key of the stored product that answered ({@code standards/...} or
 *            {@code models/...}), or {@code null} when no product did (a built-in table, the head's
 *            own columns)
 */
public record Provenance(Tier tier, Source source, @Nullable String productKey)
{

    /** The kind of source behind an answer. */
    public enum Source
    {
        /** A product or CT package read from the metadata store. */
        STORE,
        /**
         * A declaration: a product the run declared (the ADaM products, first match wins) or the
         * class the dataset's own metadata library declares (tier 1 of the class ladder).
         */
        DECLARED,
        /**
         * A curated table shipped with the store code (the domain-class map, the SUPPQUAL list).
         */
        BUILT_IN,
        /**
         * The data set's head: its column names (the class sniffer, the ADaM OTHER gate), and the
         * {@code AP--} class inheritance ({@link Tier#AP_PARENT}), which the head decides — its
         * {@code APID} / {@code DOMAIN} columns and its {@code AP} suffix name the parent. An
         * inherited class is tagged {@code HEAD} as "inherited via the head": the parent's own tier
         * and source are not carried — nor whether the parent was a dataset of the study or, the
         * dataset absent, a head the caller keyed by the parent's code (G-610).
         */
        HEAD
    }


    /** The ladder tiers, as the code numbers and names them. */
    public enum Tier
    {
        /** Variables: the IG dataset's own variables (algorithm B's IG merge). */
        IG_DATASET,
        /** Variables: a detectable class walked over the model (GENERAL OBSERVATIONS merged). */
        MODEL_CLASS_DETECTABLE,
        /** Variables: a non-detectable class's own class variables. */
        MODEL_CLASS,
        /** Variables: the model's own definition of the dataset (algorithm A tier 2). */
        MODEL_DATASET,
        /** Variables: the IG dataset read as the last model tier (algorithm A tier 3). */
        IG_DATASET_AS_MODEL,
        /** Variables: the SUPPQUAL cascade's IG dataset or model RELATIONSHIP class. */
        SUPPQUAL,
        /** Variables: the SUPPQUAL cascade's built-in last resort. */
        RELATIONSHIP_FALLBACK,
        /** Variables: the ASSOCIATED PERSONS identifiers an {@code AP--} dataset gains. */
        AP_IDENTIFIERS,
        /**
         * Variables: the FINDINGS class variables spliced around {@code --TEST} for FINDINGS ABOUT.
         */
        FINDINGS_ABOUT_MERGE,
        /** ADaM: a base structure of the governing chain. */
        STRUCTURE,
        /** ADaM: a subclass-specific structure of the governing chain. */
        SUBCLASS,
        /** Class: the dataset's own metadata library declares it (tier 1). */
        STUDY_LIBRARY,
        /** Class: the product reverse walk (tier 2, the only store-bound class tier). */
        PRODUCT,
        /** Class: the curated domain-class map (tier 2.5). */
        BUILT_IN_MAP,
        /** Class: the custom-domain sniffer over the head's columns (tier 3). */
        SNIFFED,
        /** Class: the ADaM OTHER sentinel of a structure-less ADaM dataset. */
        ADAM_OTHER,
        /**
         * Class: inherited by an {@code AP--} dataset from its parent domain; always
         * {@link Source#HEAD} (inherited via the head), whichever tier classified the parent.
         */
        AP_PARENT
    }

    public Provenance
    {
        Objects.requireNonNull(tier, "tier");
        Objects.requireNonNull(source, "source");
    }


    /** A provenance with no product key. */
    public static Provenance of(Tier aTier, Source aSource)
    {
        return new Provenance(aTier, aSource, null);
    }
}
