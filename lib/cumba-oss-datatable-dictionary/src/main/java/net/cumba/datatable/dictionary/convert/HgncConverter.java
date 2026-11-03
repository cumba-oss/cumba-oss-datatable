package net.cumba.datatable.dictionary.convert;

// OSS-IDENTITY datatable-dictionary: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static net.cumba.datatable.dictionary.convert.RawDictionaryFiles.cells;
import static net.cumba.datatable.dictionary.convert.RawDictionaryFiles.putAll;
import static net.cumba.datatable.dictionary.convert.RawDictionaryFiles.reader;
import static net.cumba.datatable.dictionary.convert.RawDictionaryFiles.soleMatching;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import net.cumba.datatable.dictionary.house.ValueMapDictionary;

/**
 * Converts the HGNC complete set (the HUGO Gene Nomenclature Committee's human gene symbols) into
 * the house format.
 *
 * <h2>Input</h2>
 *
 * <p>
 * {@code hgnc_complete_set.txt} (or a dated quarterly archive {@code hgnc_complete_set_<date>.txt};
 * exactly one per raw directory): a tab-separated file with a header row, published by
 * genenames.org under CC0. This converter reads four columns by their header names —
 * {@code hgnc_id}, {@code symbol}, {@code status} and {@code date_modified}; every other column
 * (names, aliases, previous symbols, the cross-references) is dropped. A header lacking one of the
 * first three is refused: there is no positional fallback, because a misread column would publish
 * names or aliases as symbols.
 * </p>
 *
 * <h2>What is published</h2>
 *
 * <ul>
 * <li>{@code levels.HGNC} — the <b>approved</b> symbols (a row whose {@code status} is
 * {@code Approved}); the level a rule names as {@code dictionary_term_type="HGNC"}. It is written
 * first, so a level-less lookup reads it.</li>
 * <li>{@code levels.HGNCID} — the HGNC IDs ({@code HGNC:5}) of those rows: the code.</li>
 * <li>{@code pairs.hgnc} — HGNC ID &rarr; approved symbol.</li>
 * </ul>
 *
 * <p>
 * ⛔ {@code alias_symbol} and {@code prev_symbol} are <b>not</b> valid values (ENG-D29): a submitted
 * alias ({@code HER2} for {@code ERBB2}) is exactly what a gene-symbol rule must report. A row of
 * any other status (a withdrawn entry) publishes nothing. Symbols are copied verbatim — HGNC writes
 * {@code C1orf21} in mixed case, and a case-sensitive rule compares those bytes; a later symbol
 * whose case-fold collides with an earlier one is dropped and tallied, never rewritten (the UNII
 * rule).
 * </p>
 *
 * <h2>Version</h2>
 *
 * <p>
 * The newest {@code date_modified} in the file, as {@code yyyy-MM-dd} — derived from the content,
 * so the same file always installs as the same version; nothing outside the file (no HTTP header,
 * no file time) is read. A file with no {@code date_modified} column or no dated row has no version
 * ({@code ""}).
 * </p>
 */
public final class HgncConverter implements DictionaryConverter
{

    private static final String FILE_GLOB = "hgnc_complete_set*.txt";

    private static final String ID_COLUMN = "hgnc_id";

    private static final String SYMBOL_COLUMN = "symbol";

    private static final String STATUS_COLUMN = "status";

    private static final String DATE_MODIFIED_COLUMN = "date_modified";

    /** The one status whose symbol is published. */
    private static final String APPROVED = "Approved";

    /** The level of the approved symbols. */
    static final String SYMBOL_LEVEL = "HGNC";

    /** The level of the HGNC IDs. */
    static final String ID_LEVEL = "HGNCID";

    /** An HGNC ID: {@code HGNC:} and digits. */
    private static final Pattern ID_SHAPE = Pattern.compile("HGNC:\\d{1,9}");

    /** A {@code date_modified} cell: an ISO calendar date. */
    private static final Pattern DATE_SHAPE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");

    @Override
    public String type()
    {
        return "hgnc";
    }


    @Override
    public ObjectNode convert(Path aRawDir) throws IOException
    {
        Path file = completeSet(aRawDir);
        String fileName = RawDictionaryFiles.fileNameOf(file);

        Map<String, String> preferred = new LinkedHashMap<>();
        Map<String, String> symbolsLevel = new LinkedHashMap<>();
        Map<String, String> idsLevel = new LinkedHashMap<>();
        Map<String, String> pairs = new LinkedHashMap<>();

        try (BufferedReader in = reader(file))
        {
            String header = in.readLine();
            if (header == null)
            {
                throw new IOException(fileName + " is empty; the HGNC complete set starts with a "
                        + "header row naming " + ID_COLUMN + ", " + SYMBOL_COLUMN + " and "
                        + STATUS_COLUMN);
            }
            String[] names = cells(header);
            int idAt = requiredColumn(fileName, names, ID_COLUMN);
            int symbolAt = requiredColumn(fileName, names, SYMBOL_COLUMN);
            int statusAt = requiredColumn(fileName, names, STATUS_COLUMN);
            int width = Math.max(idAt, Math.max(symbolAt, statusAt)) + 1;
            long n = 1;
            for (String line = in.readLine(); line != null; line = in.readLine())
            {
                n++;
                if (line.isBlank())
                {
                    continue; // a blank line is no record
                }
                // WD6 (a): a short record, or an id that is no HGNC ID, aborts naming the line
                String[] parts = cells(line);
                if (parts.length < width)
                {
                    throw RawDictionaryFiles.malformed(fileName, n, line,
                            "fewer than " + width + " tab-separated cells");
                }
                String id = parts[idAt].trim();
                if (!ID_SHAPE.matcher(id).matches())
                {
                    throw RawDictionaryFiles.malformed(fileName, n, line, "'" + id + "' (column "
                            + (idAt + 1) + ") is not an HGNC ID (HGNC:<digits>)");
                }
                String symbol = parts[symbolAt].trim();
                if (!APPROVED.equals(parts[statusAt].trim()) || symbol.isEmpty())
                {
                    // a withdrawn entry, or a row without a symbol, publishes nothing
                    continue;
                }
                idsLevel.put(ValueMapDictionary.fold(id), id);
                if (!accept(preferred, symbol))
                {
                    continue;
                }
                symbolsLevel.put(ValueMapDictionary.fold(symbol), symbol);
                pairs.putIfAbsent(id, symbol);
            }
        }

        ObjectNode root = JsonNodeFactory.instance.objectNode();
        ObjectNode levels = root.putObject("levels");
        putAll(levels.putObject(SYMBOL_LEVEL), symbolsLevel);
        putAll(levels.putObject(ID_LEVEL), idsLevel);
        putAll(root.putObject("pairs").putObject("hgnc"), pairs);
        return root;
    }


    @Override
    public String versionOf(Path aRawDir) throws IOException
    {
        Path file = soleMatching(aRawDir, FILE_GLOB);
        if (file == null)
        {
            return "";
        }
        String fileName = RawDictionaryFiles.fileNameOf(file);
        try (BufferedReader in = reader(file))
        {
            String header = in.readLine();
            int dateAt = header == null ? -1 : columnOf(cells(header), DATE_MODIFIED_COLUMN);
            if (dateAt < 0)
            {
                return "";
            }
            String newest = "";
            long n = 1;
            for (String line = in.readLine(); line != null; line = in.readLine())
            {
                n++;
                String[] parts = cells(line);
                String date = parts.length > dateAt ? parts[dateAt].trim() : "";
                if (date.isEmpty())
                {
                    continue; // an undated row (blank lines included) does not move the version
                }
                if (!DATE_SHAPE.matcher(date).matches())
                {
                    throw RawDictionaryFiles.malformed(fileName, n, line, "'" + date + "' (column "
                            + (dateAt + 1) + ") is not a yyyy-MM-dd " + DATE_MODIFIED_COLUMN);
                }
                // ISO dates order as text
                if (date.compareTo(newest) > 0)
                {
                    newest = date;
                }
            }
            return newest;
        }
    }


    private static Path completeSet(Path aRawDir) throws IOException
    {
        Path file = soleMatching(aRawDir, FILE_GLOB);
        if (file == null)
        {
            throw new NoSuchFileException(aRawDir.toString(), null,
                    "the HGNC distribution must contain a " + FILE_GLOB + " file");
        }
        return file;
    }


    /** The index of a named column in the header cells, or {@code -1} when it is absent. */
    private static int columnOf(String[] aNames, String aName)
    {
        for (int i = 0; i < aNames.length; i++)
        {
            if (aNames[i].trim().toLowerCase(Locale.ROOT).equals(aName))
            {
                return i;
            }
        }
        return -1;
    }


    private static int requiredColumn(String aFileName, String[] aNames, String aName)
        throws IOException
    {
        int at = columnOf(aNames, aName);
        if (at < 0)
        {
            throw new IOException(aFileName + ": the header row names no '" + aName
                    + "' column; the HGNC complete set names " + ID_COLUMN + ", " + SYMBOL_COLUMN
                    + " and " + STATUS_COLUMN);
        }
        return at;
    }


    /**
     * Registers a symbol's preferred form, reporting whether this spelling may be published: the
     * first spelling of a case-fold wins, a later differently-cased one is refused and tallied via
     * {@link RawDictionaryFiles#countDroppedTerm()} (the UNII rule).
     */
    private static boolean accept(Map<String, String> aPreferred, String aTerm)
    {
        String prior = aPreferred.putIfAbsent(ValueMapDictionary.fold(aTerm), aTerm);
        if (prior == null || prior.equals(aTerm))
        {
            return true;
        }
        RawDictionaryFiles.countDroppedTerm();
        return false;
    }

}
