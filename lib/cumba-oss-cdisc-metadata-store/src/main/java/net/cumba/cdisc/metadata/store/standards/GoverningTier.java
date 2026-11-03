package net.cumba.cdisc.metadata.store.standards;

import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * One rung of the ADaM governing chain: every structure of a single specificity level
 * ({@code subClass}, or {@code null} for the base rung) supplied by <b>one</b> declared product.
 *
 * <p>
 * Specificity orders the chain; the user's product order is only the <b>tie-break among equal
 * specificity</b> (ruling 1 × ruling 2). So the first declared product that publishes anything at a
 * level supplies that whole level, and the union that survives inside a rung is a union among
 * <em>that product's</em> equally-specific structures.
 * </p>
 *
 * @param subClass
 *            the rung's canonical subclass token, or {@code null} for the base rung
 * @param cacheKey
 *            the declared product that supplies the rung
 * @param structures
 *            the rung's structures, in the product's own order
 */
public record GoverningTier(@Nullable String subClass, String cacheKey,
        List<SourcedStructure> structures)
{

    public GoverningTier
    {
        structures = List.copyOf(structures);
    }
}
