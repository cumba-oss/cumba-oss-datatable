package net.cumba.cdisc.metadata.store.seed.codetable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Reads a codetable mapping sheet's header cells (PLAN-corej-engine-sdtm-increment-gaps ENG-D14,
 * review M3). A codelist column's header ends in {@code (codelist code = Cnnnnn)} and names the
 * codelist's submission value in the last parenthesis before it, e.g. <i>"Age Unit (AGEU) (codelist
 * code = C66781)"</i>. Key blocks are told by their wording: <i>"Category of …"</i> is a category
 * key, a header containing <i>"Test Code"</i> a test-code key; a <i>"… Test Name"</i> column is the
 * key's decode and is not read. Every value column is preceded by its <i>"C-code"</i> column.
 */
public final class CodetableHeaders
{

    /** What a header cell announces. */
    public enum Kind
    {
        /** A category key block's value column ({@code <D>CAT}). */
        CATEGORY_KEY,
        /** A test-code key block's value column ({@code <D>TESTCD}). */
        TEST_CODE_KEY,
        /** The key's test-name decode column: not read. */
        TEST_NAME,
        /** A paired codelist's value column. */
        CODELIST,
        /** The "Additional Response Codelists" column: whole codelists, {@code SV (Cnnnnn)}. */
        ADDITIONAL,
        /** A C-code column. */
        C_CODE,
        /** Anything else (Notes, blank): not read. */
        OTHER
    }


    /**
     * One classified header cell.
     *
     * @param kind
     *            what the header announces
     * @param codelistConceptId
     *            the codelist C-code for a key, test-name or codelist column; else {@code null}
     * @param submissionValue
     *            the codelist submission value the header names, or {@code null}
     */
    public record Header(Kind kind, @Nullable String codelistConceptId,
            @Nullable String submissionValue)
    {
    }


    /**
     * One whole codelist an "Additional Response Codelists" cell names.
     *
     * @param submissionValue
     *            the codelist's submission value
     * @param conceptId
     *            the codelist's C-code
     */
    public record WholeCodelist(String submissionValue, String conceptId)
    {
    }

    private static final Pattern CODELIST_CODE = Pattern
            .compile("\\(\\s*codelist code\\s*=\\s*(C\\d+)\\s*\\)", Pattern.CASE_INSENSITIVE);

    private static final Pattern SHORT_NAME = Pattern.compile("\\(\\s*([A-Z][A-Z0-9]*)\\s*\\)");

    private static final Pattern ADDITIONAL_ENTRY = Pattern
            .compile("([A-Z][A-Z0-9]*)\\s*\\(\\s*(C\\d+)\\s*\\)");

    private static final Pattern WHITESPACE = Pattern.compile("[\\s\\p{Z}]+");

    private CodetableHeaders()
    {
    }


    /**
     * Classifies one header cell.
     *
     * @param aHeader
     *            the header cell's text
     * @return its classification
     */
    public static Header classify(String aHeader)
    {
        String flat = flatten(aHeader);
        if (flat.toLowerCase(Locale.ROOT).startsWith("additional response codelists"))
        {
            return new Header(Kind.ADDITIONAL, null, null);
        }
        Matcher code = CODELIST_CODE.matcher(flat);
        if (code.find())
        {
            String label = flat.substring(0, code.start());
            String shortName = null;
            Matcher shorts = SHORT_NAME.matcher(label);
            while (shorts.find())
            {
                shortName = shorts.group(1);
            }
            Kind kind;
            if (label.contains("Test Name"))
            {
                kind = Kind.TEST_NAME;
            }
            else if (label.startsWith("Category of "))
            {
                kind = Kind.CATEGORY_KEY;
            }
            else if (label.contains("Test Code"))
            {
                kind = Kind.TEST_CODE_KEY;
            }
            else
            {
                kind = Kind.CODELIST;
            }
            return new Header(kind, code.group(1), shortName);
        }
        if (flat.toLowerCase(Locale.ROOT).startsWith("c-code"))
        {
            return new Header(Kind.C_CODE, null, null);
        }
        return new Header(Kind.OTHER, null, null);
    }


    /**
     * The whole codelists an "Additional Response Codelists" cell names, in cell order.
     *
     * @param aCell
     *            the cell text, e.g. {@code SETTING (C127262)}
     * @return the named codelists
     */
    public static List<WholeCodelist> additionalCodelists(String aCell)
    {
        List<WholeCodelist> out = new ArrayList<>();
        Matcher entry = ADDITIONAL_ENTRY.matcher(aCell);
        while (entry.find())
        {
            out.add(new WholeCodelist(entry.group(1), entry.group(2)));
        }
        return out;
    }


    /** Collapses every whitespace run to one space and strips the ends. */
    static String flatten(String aText)
    {
        return WHITESPACE.matcher(aText).replaceAll(" ").strip();
    }
}
