package net.cumba.cdisc.define;

import org.jspecify.annotations.Nullable;

/**
 * A Define-XML element that carries a {@code Name} attribute. {@link DefineSupport} uses it to look
 * elements up by name.
 */
public interface INamedElement
{

    /**
     * Returns the value of the element's {@code Name} attribute.
     *
     * @return the name, or {@code null} when the attribute is absent from the source.
     */
    @Nullable
    String getName();
}
