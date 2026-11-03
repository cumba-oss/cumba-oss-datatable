package net.cumba.cdisc.metadata.store.standards;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * The value facts of one data set's head that the standards API reads: its CDISC domain code, its
 * member name and its column names. Built from a table by {@code cumba-datatable-study}'s
 * {@code HeadFactsOf}; the record lives here so the store's API stays value-keyed (MS-Q1).
 *
 * @param cdiscDomain
 *            the CDISC domain code ({@code LB} for a split {@code LBHE}), or {@code null} when the
 *            head names none
 * @param memberName
 *            the data set's member / file name, or {@code null} when it has no usable name
 * @param columns
 *            the column names in the head's order
 * @param caseSensitiveColumns
 *            whether the head matches its column names case-sensitively (a table's own setting; the
 *            default, {@code false}, matches ignoring letter case)
 */
public record HeadFacts(@Nullable String cdiscDomain, @Nullable String memberName,
        List<String> columns, boolean caseSensitiveColumns)
{

    public HeadFacts
    {
        // an unmodifiable copy (not List.copyOf: a raw table could carry a null name, which must
        // not throw)
        columns = Collections.unmodifiableList(new ArrayList<>(columns));
    }


    /** A head that matches its column names ignoring letter case (every table's default). */
    public HeadFacts(@Nullable String aCdiscDomain, @Nullable String aMemberName,
            List<String> aColumns)
    {
        this(aCdiscDomain, aMemberName, aColumns, false);
    }


    /**
     * Whether the head has a column named {@code aName}, matched as the head matches its names
     * ({@link #caseSensitiveColumns()}).
     */
    public boolean hasColumn(String aName)
    {
        for (String column : columns)
        {
            if (caseSensitiveColumns ? aName.equals(column) : aName.equalsIgnoreCase(column))
            {
                return true;
            }
        }
        return false;
    }
}
