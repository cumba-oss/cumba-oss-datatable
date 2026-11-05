package net.cumba.cdisc.metadata.store.standards;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import net.cumba.cdisc.metadata.store.MetadataProductKeys;
import net.cumba.cdisc.metadata.store.MetadataStore;
import net.cumba.cdisc.metadata.store.Presence;
import net.cumba.cdisc.metadata.store.StoredProduct;
import org.jspecify.annotations.Nullable;

/**
 * What a metadata store holds, asked without binding a standard: a CT package's presence, whether a
 * product is served, the published CT packages, the products and versions of a standard, an IG's
 * model and datasets, the CT binding of a Define-XML check and the labels a Define-XML document
 * names (PLAN-metadata-store-split P4, MS-Q6).
 */
public final class StoreCatalogue
{

    private static final String STANDARDS = "standards/";

    /** A product part's entry name: {@code products/<key>.json} (the store format's own). */
    private static final String PRODUCT_PART = "products/";

    private static final String PART_SUFFIX = ".json";

    private final MetadataStore store;

    /** A catalogue of {@code aStore}. */
    public StoreCatalogue(MetadataStore aStore)
    {
        store = aStore;
    }


    /**
     * A CT package's presence in the store — {@link Presence#PRESENT}, absent with the package
     * published, or never published.
     */
    public Presence presence(String aCtPackageId)
    {
        return store.presence(aCtPackageId);
    }


    /** Whether the store holds the product of a {@code standards/...} key. */
    public boolean servesProduct(String aStandardsKey)
    {
        return store.product(aStandardsKey).isPresent();
    }


    /** The CT package ids the store records as published. */
    public List<String> publishedCtPackages()
    {
        return store.publishedCtPackages();
    }


    /**
     * The declarable product catalogue, in the store's catalogue order: the IG keys, as the seeders
     * write it — not every held product (the foundational models are held but never catalogued, and
     * a key whose product could not be acquired may stay listed); see {@link #heldProducts()}.
     */
    public List<String> productCatalogue()
    {
        return store.productCatalogue();
    }


    /**
     * Every product key the store holds — the manifest's product parts, which the open verified one
     * to one against the zip: the catalogue's held keys in catalogue order, then the held keys the
     * catalogue does not declare (the foundational models, …) sorted. A catalogue key without a
     * product is not listed (PLAN-feature-store-library-provider SP-D18).
     */
    public List<String> heldProducts()
    {
        Set<String> held = new LinkedHashSet<>();
        for (String entry : store.manifest().partHashes().keySet())
        {
            if (entry.length() > PRODUCT_PART.length() + PART_SUFFIX.length()
                    && entry.startsWith(PRODUCT_PART) && entry.endsWith(PART_SUFFIX))
            {
                held.add(entry.substring(PRODUCT_PART.length(),
                        entry.length() - PART_SUFFIX.length()));
            }
        }
        List<String> keys = new ArrayList<>(held.size());
        for (String key : store.productCatalogue())
        {
            if (held.remove(key))
            {
                keys.add(key);
            }
        }
        held.stream().sorted().forEach(keys::add);
        return List.copyOf(keys);
    }


    /**
     * The CT package ids the store holds: {@link #publishedCtPackages()} filtered to
     * {@link Presence#PRESENT}, in published order, then the held packages the store does not
     * publish, sorted ({@link MetadataStore#heldCtPackageIds()}) — the shape of
     * {@link #heldProducts()}. No seeder writes a held package it does not publish (they acquire
     * from the published list); the format allows one (T2 review L3).
     */
    public List<String> heldCtPackages()
    {
        List<String> ids = new ArrayList<>();
        Set<String> listed = new HashSet<>();
        for (String id : store.publishedCtPackages())
        {
            if (store.presence(id) == Presence.PRESENT && listed.add(id))
            {
                ids.add(id);
            }
        }
        store.heldCtPackageIds().stream().filter(listed::add).forEach(ids::add);
        return List.copyOf(ids);
    }


    /**
     * The IG product keys the store <b>holds</b> for one SDTM / SEND-family standard, in
     * {@link #heldProducts()} order (catalogue order, then the held keys the catalogue lacks,
     * sorted): {@code SDTMIG} → {@code standards/sdtmig/3-2}, {@code standards/sdtmig/3-4}, … (a
     * variant's own products excluded); {@code SENDIG-AR} → {@code standards/sendig/ar-1-0}. A key
     * the catalogue declares but the store does not hold (a product the seed could not acquire) is
     * not listed (PLAN-bugfix-store-open-held-products, SP-F3 (a)). The name folds as
     * {@link MetadataProductKeys.IgFamily#of} folds it; empty for a standard outside the two
     * families (D-10). As of the seed (D-13).
     */
    public List<String> products(String aStandardName)
    {
        MetadataProductKeys.IgFamily family = MetadataProductKeys.IgFamily.of(aStandardName);
        if (family == null)
        {
            return List.of();
        }
        String prefix = STANDARDS + family.family() + "/";
        List<String> keys = new ArrayList<>();
        for (String key : heldProducts())
        {
            if (versionOf(key, prefix, family) != null)
            {
                keys.add(key);
            }
        }
        return List.copyOf(keys);
    }


    /**
     * The versions the store's <b>declarable catalogue</b> lists for one SDTM / SEND-family
     * standard, dotted ({@code 3.4}, {@code 1.0}), in catalogue order — the published versions a
     * Define-XML document's standard can be checked against (D-13). Read from the catalogue, not
     * the held set: a version whose product the seed could not acquire is still published, so this
     * may list a version {@link #products} does not (PLAN-bugfix-store-open-held-products HO-D3).
     * The name folds as {@link #products} folds it; empty outside the two families (D-10).
     */
    public List<String> publishedStandardVersions(String aStandardName)
    {
        MetadataProductKeys.IgFamily family = MetadataProductKeys.IgFamily.of(aStandardName);
        if (family == null)
        {
            return List.of();
        }
        String prefix = STANDARDS + family.family() + "/";
        List<String> versions = new ArrayList<>();
        for (String key : store.productCatalogue())
        {
            String version = versionOf(key, prefix, family);
            if (version != null)
            {
                versions.add(version);
            }
        }
        return List.copyOf(versions);
    }


    /**
     * The dotted version a catalogue key names for the family, or {@code null} when the key is not
     * one of the family's (variant) products: a plain family takes a digit-led single segment, a
     * variant its {@code <variant>-} prefixed segment.
     */
    private static @Nullable String versionOf(String aKey, String aPrefix,
            MetadataProductKeys.IgFamily aFamily)
    {
        if (!aKey.startsWith(aPrefix))
        {
            return null;
        }
        String tail = aKey.substring(aPrefix.length());
        if (aFamily.variant().isEmpty())
        {
            return !tail.isEmpty() && Character.isDigit(tail.charAt(0)) && !tail.contains("/")
                    ? tail.replace('-', '.')
                    : null;
        }
        return tail.startsWith(aFamily.variant() + "-")
                ? tail.substring(aFamily.variant().length() + 1).replace('-', '.')
                : null;
    }


    /**
     * The model an IG product is built on ({@link MetadataProductKeys#modelKeyOf} of its
     * {@code modelHref}), as stored — models are never composed; empty when the IG names no model
     * or the store lacks it.
     */
    public Optional<StoredProduct> modelOf(StoredProduct aIgProduct)
    {
        return MetadataProductKeys.modelKeyOf(aIgProduct.modelHref()).flatMap(store::product);
    }


    /**
     * The datasets an IG product files — each with its class, data structure, subclass and the
     * variable names the standard (and its model, {@link #modelOf}) declares for it
     * ({@link CatalogueDataset}); an ADaM IG's data structures. The product as given: a caller that
     * wants the base-IG view passes {@code BaseIgView.productOf}'s product.
     */
    public List<CatalogueDataset> datasets(StoredProduct aIgProduct)
    {
        return CatalogueDataset.of(aIgProduct, modelOf(aIgProduct).orElse(null));
    }


    /**
     * The CT packages {@code aPackageIds} bound for a Define-XML check, in precedence order
     * ({@link CtBinding}).
     *
     * @throws IllegalStateException
     *             if a package is not held — the caller checks presence first (D3)
     */
    public CtBinding ctBinding(List<String> aPackageIds)
    {
        return CtBinding.of(store, aPackageIds);
    }


    /**
     * The IG and model labels a Define-XML document names ({@link StoreLabels}); every product key
     * asked for and not held is reported once to {@code aMissed} (D-14).
     */
    public StoreLabels labels(Consumer<String> aMissed)
    {
        return new StoreLabels(store, aMissed);
    }
}
