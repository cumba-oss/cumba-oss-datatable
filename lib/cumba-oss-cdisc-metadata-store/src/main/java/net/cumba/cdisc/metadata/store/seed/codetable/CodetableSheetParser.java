package net.cumba.cdisc.metadata.store.seed.codetable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.cumba.cdisc.metadata.store.CodetablePairing;
import net.cumba.cdisc.metadata.store.CodetableRole;
import net.cumba.cdisc.metadata.store.CodetableSheet;
import org.jspecify.annotations.Nullable;

/**
 * Projects one codetable mapping sheet, given as rows of canonical cell texts (row 0 the header),
 * onto identifiers (PLAN-corej-engine-sdtm-increment-gaps ENG-D13–D15):
 *
 * <ol>
 * <li>a sheet without any codelist column (a ReadMe, a notice) is {@linkplain Ignored
 * ignored};</li>
 * <li>the domain comes from the sheet name's prefix ({@link CodetableIds}); an unknown prefix is a
 * {@linkplain Misfit misfit};</li>
 * <li>the key blocks are the LEADING blocks whose header reads <i>"Category of …"</i>
 * ({@code <D>CAT}) or contains <i>"Test Code"</i> ({@code <D>TESTCD}), wherever they sit before the
 * first other block; the key's <i>Test Name</i> column and every column without a codelist code
 * (Notes) are not read; a sheet without a test-code key is a misfit;</li>
 * <li>every other block is a paired codelist, its role taken from {@link CodetableRoles}; the
 * <i>Additional Response Codelists</i> column names whole codelists, read as
 * {@link CodetableRole#RESULT};</li>
 * <li>a row whose key cells are not all filled pairs nothing; a pairing whose term C-code is not a
 * C-code, or whose term value is empty, is kept as {@link CodetableRole#UNCLASSIFIED} (never
 * answered, so the key tuple fails toward silence) and reported.</li>
 * </ol>
 */
public final class CodetableSheetParser
{

    /** The outcome of parsing one sheet. */
    public sealed interface Outcome permits Ignored, Misfit, Read
    {
    }


    /** A sheet without any codelist column. */
    public record Ignored() implements Outcome
    {
    }


    /**
     * A sheet that is not of the uniform shape: reported, not read.
     *
     * @param reason
     *            why
     */
    public record Misfit(String reason) implements Outcome
    {
    }


    /**
     * A read sheet.
     *
     * @param sheet
     *            the projected sheet
     * @param offRoster
     *            the paired codelists (submission value, or the C-code when the header names none)
     *            the role roster does not know, read as UNCLASSIFIED
     * @param malformedRows
     *            the 1-based row numbers holding a malformed pairing cell pair
     */
    public record Read(CodetableSheet sheet, List<String> offRoster,
            List<Integer> malformedRows) implements Outcome
    {

        /** Copies the lists. */
        public Read
        {
            offRoster = List.copyOf(offRoster);
            malformedRows = List.copyOf(malformedRows.stream().distinct().sorted().toList());
        }
    }

    private static final Pattern SHEET_PREFIX = Pattern.compile("^([A-Za-z]+)[_ ]");

    private static final Pattern DATE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");

    private static final Pattern C_CODE = Pattern.compile("C\\d+");

    /** One key or codelist block: its value column and the header's classification. */
    private record Block(int column, CodetableHeaders.Header header)
    {
    }

    private CodetableSheetParser()
    {
    }


    /**
     * Parses one sheet.
     *
     * @param aSheetName
     *            the sheet name
     * @param aRows
     *            the rows as canonical cell texts ({@code ""} for an empty cell), row 0 the header
     * @return the outcome
     */
    public static Outcome parse(String aSheetName, List<List<String>> aRows)
    {
        List<String> header = aRows.isEmpty() ? List.of() : aRows.get(0);
        List<CodetableHeaders.Header> headers = header.stream().map(CodetableHeaders::classify)
                .toList();
        if (headers.stream().noneMatch(h -> h.codelistConceptId() != null))
        {
            return new Ignored();
        }
        Matcher prefix = SHEET_PREFIX.matcher(aSheetName);
        Optional<String> domain = prefix.find()
                ? CodetableIds.domainOfSheetPrefix(prefix.group(1).toUpperCase(Locale.ROOT))
                : Optional.empty();
        if (domain.isEmpty())
        {
            return new Misfit("unknown sheet prefix");
        }
        List<Block> blocks = new ArrayList<>();
        int additional = -1;
        for (int j = 0; j < headers.size(); j++)
        {
            CodetableHeaders.Header h = headers.get(j);
            switch (h.kind())
            {
            case ADDITIONAL -> additional = j;
            case CATEGORY_KEY, TEST_CODE_KEY, CODELIST ->
            {
                if (j == 0 || headers.get(j - 1).kind() != CodetableHeaders.Kind.C_CODE)
                {
                    return new Misfit("codelist column without a C-code column");
                }
                blocks.add(new Block(j, h));
            }
            default ->
            {
                // TEST_NAME, C_CODE, OTHER: not read
            }
            }
        }
        List<Block> keys = new ArrayList<>();
        int i = 0;
        while (i < blocks.size() && blocks.get(i).header().kind() != CodetableHeaders.Kind.CODELIST)
        {
            keys.add(blocks.get(i));
            i++;
        }
        List<Block> payload = blocks.subList(i, blocks.size());
        if (keys.stream().noneMatch(k -> k.header().kind() == CodetableHeaders.Kind.TEST_CODE_KEY))
        {
            return new Misfit("no test-code key block");
        }
        String d = domain.get();
        List<String> keyVariables = keys.stream()
                .map(k -> k.header().kind() == CodetableHeaders.Kind.CATEGORY_KEY
                        ? CodetableIds.categoryVariable(d)
                        : CodetableIds.testCodeVariable(d))
                .toList();
        Set<String> offRoster = new LinkedHashSet<>();
        for (Block b : payload)
        {
            String sv = b.header().submissionValue();
            if (!CodetableRoles.onRoster(sv))
            {
                offRoster.add(sv != null ? sv : String.valueOf(b.header().codelistConceptId()));
            }
        }
        List<CodetablePairing> pairings = new ArrayList<>();
        List<Integer> malformed = new ArrayList<>();
        for (int r = 1; r < aRows.size(); r++)
        {
            List<String> row = aRows.get(r);
            List<String> keyValues = keys.stream().map(k -> cell(row, k.column())).toList();
            if (keyValues.stream().anyMatch(String::isEmpty))
            {
                continue;
            }
            for (Block b : payload)
            {
                pairRow(row, r + 1, b, keyValues, pairings, malformed);
            }
            if (additional >= 0)
            {
                for (CodetableHeaders.WholeCodelist whole : CodetableHeaders
                        .additionalCodelists(cell(row, additional)))
                {
                    pairings.add(new CodetablePairing(keyValues, whole.conceptId(),
                            whole.submissionValue(), null, null, CodetableRole.RESULT));
                }
            }
        }
        Matcher dates = DATE.matcher(aSheetName);
        String sheetDate = null;
        while (dates.find())
        {
            sheetDate = dates.group();
        }
        return new Read(new CodetableSheet(aSheetName, d, keyVariables, sheetDate, pairings),
                List.copyOf(offRoster), malformed);
    }


    private static void pairRow(List<String> aRow, int aRowNumber, Block aBlock,
            List<String> aKeyValues, List<CodetablePairing> aPairings, List<Integer> aMalformed)
    {
        String termCode = cell(aRow, aBlock.column() - 1);
        String termValue = cell(aRow, aBlock.column());
        if (termCode.isEmpty() && termValue.isEmpty())
        {
            return;
        }
        String codelist = String.valueOf(aBlock.header().codelistConceptId());
        String sv = aBlock.header().submissionValue();
        boolean codeValid = C_CODE.matcher(termCode).matches();
        if (codeValid && !termValue.isEmpty())
        {
            aPairings.add(new CodetablePairing(aKeyValues, codelist, sv, termCode, termValue,
                    CodetableRoles.roleOf(sv)));
            return;
        }
        aMalformed.add(aRowNumber);
        if (codeValid || !termValue.isEmpty())
        {
            aPairings
                    .add(new CodetablePairing(aKeyValues, codelist, sv, codeValid ? termCode : null,
                            termValue.isEmpty() ? null : termValue, CodetableRole.UNCLASSIFIED));
        }
    }


    private static String cell(List<String> aRow, int aColumn)
    {
        @Nullable
        String value = aColumn < aRow.size() ? aRow.get(aColumn) : null;
        return value == null ? "" : value;
    }
}
