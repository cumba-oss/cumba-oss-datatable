package net.cumba.datatable.values;

// OSS-IDENTITY datatable-numeric-text: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import com.fasterxml.jackson.annotation.JsonIgnore;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.extern.jackson.Jacksonized;

/**
 * A data value that is a long value.
 */
@Getter
@Builder
@AllArgsConstructor
@EqualsAndHashCode
@Jacksonized
public class DataValueLong implements IDataValueNumber
{

    /**
     * The long that is the value of this condition variable.
     */
    private final long value;

    @Override
    public Long getValue()
    {
        return value;
    }


    /**
     * Returns the value as long without wrapping into an object.
     *
     * @return the value as long without wrapping into an object.
     */
    @JsonIgnore
    public long getLong()
    {
        return value;
    }


    @Override
    @JsonIgnore
    public Number getValueAsNumber()
    {
        return value;
    }


    @Override
    @JsonIgnore
    public long getValueAsLong()
    {
        return value;
    }


    @Override
    @JsonIgnore
    public double getValueAsDouble()
    {
        return value;
    }


    /**
     * {@code false}: a long cell always holds a present number — {@link #getValue()} is a boxed
     * {@link Long}, never a {@link MissingValue}, so the interface's default answers {@code false}
     * for every instance too. The override changes no answer; it asks without boxing the value
     * ({@code PLAN-bugfix-datavalues-missing-contract} DM-D8: the default's {@code getValue()}
     * allocated a {@code Long} outside the {@code -128..127} cache on every call, the engine's
     * {@code missingIdentityOf} asks this of every present cell).
     *
     * @return {@code false}
     */
    @Override
    @JsonIgnore
    public boolean isMissingOrInvalid()
    {
        return false;
    }


    @Override
    @JsonIgnore
    public DataValueType getType()
    {
        return DataValueType.LONG;
    }


    @Override
    public String toString()
    {
        return Long.toString(value);
    }
}
