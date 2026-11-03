package net.cumba.cdisc.metadata.store.standards;

import java.util.Objects;
import net.cumba.cdisc.metadata.store.StoredProduct;

/**
 * One declared ADaM product with its provenance: the {@code standards/...} cache key it was
 * declared under (e.g. {@code standards/adam/adamig-1-3}) and the fetched product.
 */
public record DeclaredAdamProduct(String cacheKey, StoredProduct product)
{

    public DeclaredAdamProduct
    {
        Objects.requireNonNull(cacheKey, "cacheKey");
        Objects.requireNonNull(product, "product");
    }

}
