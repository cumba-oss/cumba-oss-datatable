package net.cumba.cdisc.metadata.store.standards;

import java.util.List;
import net.cumba.cdisc.metadata.store.MetadataStore;
import net.cumba.cdisc.metadata.store.Presence;

/**
 * What a metadata store holds, asked without binding a standard: a CT package's presence, whether a
 * product is served, the published CT packages.
 */
public final class StoreCatalogue
{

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
}
