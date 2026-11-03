package net.cumba.cdisc.metadata.store.standards;

import java.util.Objects;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/**
 * One answer of the standards API with its provenance.
 *
 * @param <T>
 *            the answer's type
 * @param value
 *            the answer
 * @param provenance
 *            where it came from; {@code null} when nothing answered, or when the answer is a
 *            caller-supplied function's whose tier this API cannot know
 *            ({@link AssociatedPersons#inheritClass})
 */
public record Answer<T>(T value, @Nullable Provenance provenance)
{

    public Answer
    {
        Objects.requireNonNull(value, "value");
    }


    /** The empty optional answer: no tier answered. */
    public static <V> Answer<Optional<V>> none()
    {
        return new Answer<>(Optional.empty(), null);
    }


    /** An optional answer holding {@code aValue}, given by {@code aProvenance}. */
    public static <V> Answer<Optional<V>> of(V aValue, Provenance aProvenance)
    {
        return new Answer<>(Optional.of(aValue), aProvenance);
    }
}
