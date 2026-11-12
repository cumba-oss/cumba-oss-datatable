package net.cumba.datatable.library;

// OSS-IDENTITY datatable-library-groups: byte-identical in cumba-datatable and
// cumba-oss-datatable. Edit in cumba-datatable, then copy; check_oss_identity.py fails on any
// divergence.

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * The one spelling of a path of names — a library, its groups, a member — as a user reads and types
 * it (PLAN-library-member-groups LG-D12): the segments joined by {@code .}; a segment that is not a
 * plain identifier ({@code [A-Za-z_][A-Za-z0-9_]*}) in double quotes, a {@code "} inside doubled
 * ({@code LIB.SDTM.AE}, {@code LIB."data.v2".AE}). It is the SQL identifier rule, so one parser
 * serves titles, pickers and SQL.
 * <p>
 * The spelling is applied only where groups are (LG-C4): a member at a library's root keeps its
 * bare name ({@link #of}), so a library without groups reads byte for byte as before.
 * </p>
 */
public final class MemberNames
{

    private static final Pattern PLAIN = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");

    private MemberNames()
    {
    }


    /**
     * Whether a segment is written without quotes.
     *
     * @param aSegment
     *            the segment.
     * @return {@code true} for a plain identifier.
     */
    public static boolean isPlain(String aSegment)
    {
        return PLAIN.matcher(aSegment).matches();
    }


    /**
     * One segment as {@link #format} writes it.
     *
     * @param aSegment
     *            the segment.
     * @return the segment itself when it is a plain identifier, else quoted.
     */
    public static String quote(String aSegment)
    {
        return isPlain(aSegment) ? aSegment : '"' + aSegment.replace("\"", "\"\"") + '"';
    }


    /**
     * Joins names by {@code .}, each written per LG-D12.
     *
     * @param aSegments
     *            the names, outermost first.
     * @return the text; empty for no segment.
     */
    public static String format(List<String> aSegments)
    {
        StringBuilder b = new StringBuilder(32);
        for (String segment : aSegments)
        {
            if (!b.isEmpty())
            {
                b.append('.');
            }
            b.append(quote(segment));
        }
        return b.toString();
    }


    /**
     * A member's name inside its library (LG-D8): the bare name for a member at the library's root
     * — whatever characters it holds, as before groups —, else the group path and the name in the
     * spelling of {@link #format} ({@code SDTM.AE}).
     *
     * @param aGroupPath
     *            the member's group path, empty for the root.
     * @param aName
     *            the member's name.
     * @return the name a user reads.
     */
    public static String of(List<String> aGroupPath, String aName)
    {
        if (aGroupPath.isEmpty())
        {
            return aName;
        }
        List<String> all = new ArrayList<>(aGroupPath.size() + 1);
        all.addAll(aGroupPath);
        all.add(aName);
        return format(all);
    }


    /**
     * The inverse of {@link #format}: the segments of a dotted text. A quoted segment may hold any
     * character, a {@code "} doubled; an unquoted segment is taken as written, up to the next
     * {@code .} (so a text {@link #format} never wrote, such as {@code 1A.B}, still reads as two
     * segments).
     *
     * @param aText
     *            the text.
     * @return the segments, outermost first; empty for an empty text.
     * @throws IllegalArgumentException
     *             for malformed quoting (an unclosed quote, text after a closing quote), an empty
     *             segment or a quote inside an unquoted segment.
     */
    public static List<String> parse(String aText)
    {
        List<String> out = new ArrayList<>();
        int n = aText.length();
        if (n == 0)
        {
            return out;
        }
        int i = 0;
        while (true)
        {
            StringBuilder segment = new StringBuilder();
            if (i < n && aText.charAt(i) == '"')
            {
                i = readQuoted(aText, i + 1, segment);
            }
            else
            {
                while (i < n && aText.charAt(i) != '.')
                {
                    char c = aText.charAt(i++);
                    if (c == '"')
                    {
                        throw malformed(aText, "a quote inside an unquoted name");
                    }
                    segment.append(c);
                }
            }
            if (segment.isEmpty())
            {
                throw malformed(aText, "an empty name");
            }
            out.add(segment.toString());
            if (i >= n)
            {
                return out;
            }
            if (aText.charAt(i) != '.')
            {
                throw malformed(aText, "text after a closing quote");
            }
            i++;
        }
    }


    /** Reads a quoted segment from after its opening quote; answers the index after its close. */
    private static int readQuoted(String aText, int aFrom, StringBuilder aOut)
    {
        int n = aText.length();
        int i = aFrom;
        while (i < n)
        {
            char c = aText.charAt(i++);
            if (c != '"')
            {
                aOut.append(c);
            }
            else if (i < n && aText.charAt(i) == '"')
            {
                aOut.append('"');
                i++;
            }
            else
            {
                return i;
            }
        }
        throw malformed(aText, "an unclosed quote");
    }


    private static IllegalArgumentException malformed(String aText, String aWhy)
    {
        return new IllegalArgumentException("Not a path of names (" + aWhy + "): " + aText);
    }
}
