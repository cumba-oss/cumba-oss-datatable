package net.cumba.datatable;

import java.text.MessageFormat;
import java.util.Locale;

import net.cumba.datatable.help.CDT;

/**
 * A helper class that can be used to provide useful exception messages.
 */
public final class ExMsgs
{

    private ExMsgs()
    {
        throw new UnsupportedOperationException("utility class");
    }


    /**
     * Build the message for an index outside its valid range, in the form
     * {@code "Index 7 is out of range 0 <= index < 5"}: the name with its first letter upper-cased,
     * the value, and the range with the name in place of the value. The numbers are formatted with
     * {@link MessageFormat} in the default locale.
     *
     * @param aName
     *            the name of the index; a {@code null} or blank name is replaced by
     *            {@code "value"}.
     * @param aValue
     *            the offending value.
     * @param alowerLimit
     *            the inclusive lower limit.
     * @param aUpperLimit
     *            the exclusive upper limit.
     * @return the message.
     */
    public static String indexOutOfBounds(String aName, long aValue, long alowerLimit,
            long aUpperLimit)
    {
        if (CDT.isBlankOrNull(aName))
        {
            aName = "value";
        }
        String nameUc1 = aName.substring(0, 1).toUpperCase(Locale.ROOT) + aName.substring(1);
        return MessageFormat.format("{0} {2} is out of range {3} <= {1} < {4}", nameUc1, aName,
                aValue, alowerLimit, aUpperLimit);
    }


    /**
     * Build the message for an index outside its valid range, in the form
     * {@code "Index 7 is out of range 0 <= index < 5"}: the name with its first letter upper-cased,
     * the value, and the range with the name in place of the value. The numbers are formatted with
     * {@link MessageFormat} in the default locale.
     *
     * @param aName
     *            the name of the index; a {@code null} or blank name is replaced by
     *            {@code "value"}.
     * @param aValue
     *            the offending value.
     * @param alowerLimit
     *            the inclusive lower limit.
     * @param aUpperLimit
     *            the exclusive upper limit.
     * @return the message.
     */
    public static String indexOutOfBounds(String aName, int aValue, int alowerLimit,
            int aUpperLimit)
    {
        if (CDT.isBlankOrNull(aName))
        {
            aName = "value";
        }
        String nameUc1 = aName.substring(0, 1).toUpperCase(Locale.ROOT) + aName.substring(1);
        return MessageFormat.format("{0} {2} is out of range {3} <= {1} < {4}", nameUc1, aName,
                aValue, alowerLimit, aUpperLimit);
    }
}
