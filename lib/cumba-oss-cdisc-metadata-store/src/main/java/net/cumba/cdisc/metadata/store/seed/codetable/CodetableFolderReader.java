package net.cumba.cdisc.metadata.store.seed.codetable;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalInt;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import net.cumba.cdisc.metadata.store.CodetableEdition;
import net.cumba.cdisc.metadata.store.CodetableRole;
import net.cumba.cdisc.metadata.store.CodetableSheet;
import net.cumba.cdisc.metadata.store.CodetableSource;
import net.cumba.cdisc.metadata.store.StoredCodetables;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;

/**
 * Reads a folder of CDISC codetable mapping files into the store's codetables
 * (PLAN-corej-engine-sdtm-increment-gaps G-350, owner ENG-Q1 (b): the user supplies the files; the
 * store holds identifiers only).
 *
 * <ul>
 * <li><b>File:</b> {@code <ID>_Codetable_Mapping_<yyyy-MM-dd>.xlsx} or {@code .xls}; the id is
 * upper-cased ({@code Oncology} → {@code ONCOLOGY}) and the date is the edition. Any other workbook
 * ({@code .xlsx} / {@code .xls}, in any case) is reported and never opened; a file of an id outside
 * {@link CodetableIds#KNOWN} is reported and not read; two files of one (id, edition) are a seed
 * error (the reader cannot tell which to keep).</li>
 * <li><b>Not a workbook:</b> a file of any other type (a note, a document, an archive, download
 * residue) is not considered at all — it changes neither the projection, nor the sources the store
 * records, nor the report (owner CD-1 (a), 2026-11-05: a document beside the files changes
 * nothing).</li>
 * <li><b>Sheet:</b> see {@link CodetableSheetParser}.</li>
 * <li><b>Cells</b> are read as their canonical text: strings stripped; a number by its display
 * format — {@code General} as the shortest decimal ({@code 3.2}, {@code 1}), a fixed {@code 0.0…}
 * format with its decimals ({@code 1.0}) — never through a locale.</li>
 * </ul>
 *
 * <p>
 * The spreadsheet library is Apache POI (ENG-D25), never a hand-written OOXML parser; an
 * independent {@code openpyxl} extraction is the oracle the projection is tested against.
 * </p>
 */
public final class CodetableFolderReader
{

    /**
     * The reader revision: bumped on ANY change of what this reader projects (a new id in
     * {@link CodetableIds#KNOWN}, a roster change, a parsing change). A store whose part an older
     * revision wrote reads {@link net.cumba.cdisc.metadata.store.CodetableState#OUTDATED}. What the
     * reader only reports and never stores (the ignored and unknown-id file lists) is not part of
     * the projection: changing it is no revision (CD-1).
     */
    public static final int REVISION = 1;

    /** The store's optional codetables part, as its manifest declares it. */
    private static final String CODETABLES_PART = "ct/codetables.json";

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final Pattern FILE_NAME = Pattern.compile(
            "(?<id>[A-Za-z][A-Za-z-]*)_Codetable_Mapping_(?<date>\\d{4}-\\d{2}-\\d{2})\\.(?:xlsx|xls)");

    /** The file types the reader can read: only these are considered at all (CD-1 (a)). */
    private static final Pattern WORKBOOK = Pattern.compile("(?i).*\\.(?:xlsx|xls)");

    private static final Pattern FIXED_FORMAT = Pattern.compile("0(?:\\.(0+))?");

    /**
     * A sheet-level note of the read: which file and sheet, and what.
     *
     * @param id
     *            the codetable id
     * @param edition
     *            the edition date
     * @param sheet
     *            the sheet name
     * @param detail
     *            the reason, codelist or row the note is about
     */
    public record SheetNote(String id, String edition, String sheet, String detail)
    {
    }


    /**
     * The outcome of reading a folder.
     *
     * @param codetables
     *            the projected codetables (zero editions when nothing was readable)
     * @param ignoredFiles
     *            workbooks in the folder that are not codetable mapping files (a file of any other
     *            type is not considered, so never listed)
     * @param unknownIdFiles
     *            codetable mapping files of an id this build does not read
     * @param ignoredSheets
     *            read files' sheets without a codelist column
     * @param misfits
     *            read files' sheets not of the uniform shape (detail = the reason)
     * @param offRoster
     *            codelist columns off the role roster (detail = the codelist), read as UNCLASSIFIED
     * @param malformed
     *            malformed pairing cells, kept as UNCLASSIFIED (detail = the 1-based row)
     */
    public record Result(StoredCodetables.Seeded codetables, List<String> ignoredFiles,
            List<String> unknownIdFiles, List<SheetNote> ignoredSheets, List<SheetNote> misfits,
            List<SheetNote> offRoster, List<SheetNote> malformed)
    {

        /** Copies the lists. */
        public Result
        {
            ignoredFiles = List.copyOf(ignoredFiles);
            unknownIdFiles = List.copyOf(unknownIdFiles);
            ignoredSheets = List.copyOf(ignoredSheets);
            misfits = List.copyOf(misfits);
            offRoster = List.copyOf(offRoster);
            malformed = List.copyOf(malformed);
        }


        /**
         * The seed report's codetable lines for this read: the editions, the counts per role, and
         * one line per ignored file, unknown id, misfit sheet, off-roster codelist and malformed
         * cell.
         *
         * @param aFolder
         *            the folder read
         * @return the lines
         */
        public List<String> lines(Path aFolder)
        {
            List<String> lines = new ArrayList<>();
            List<CodetableEdition> editions = codetables.editions();
            if (editions.isEmpty())
            {
                lines.add("codetables: the folder " + aFolder
                        + " holds no readable codetable mapping file - zero editions seeded");
            }
            else
            {
                lines.add("codetables: read " + editions.size() + " editions from " + aFolder + ": "
                        + String.join(", ",
                                editions.stream().map(e -> e.id() + "@" + e.edition()).toList()));
            }
            Map<CodetableRole, Integer> perRole = new TreeMap<>();
            int sheets = 0;
            for (CodetableEdition edition : editions)
            {
                for (CodetableSheet sheet : edition.sheets())
                {
                    sheets++;
                    sheet.pairings().forEach(p -> perRole.merge(p.role(), 1, Integer::sum));
                }
            }
            lines.add("codetables: " + sheets + " sheets, "
                    + perRole.values().stream().mapToInt(Integer::intValue).sum() + " pairings ("
                    + perRole.getOrDefault(CodetableRole.RESULT, 0) + " result, "
                    + perRole.getOrDefault(CodetableRole.UNIT, 0) + " unit, "
                    + perRole.getOrDefault(CodetableRole.UNCLASSIFIED, 0) + " unclassified),"
                    + " reader revision " + codetables.readerRevision());
            ignoredFiles.forEach(
                    f -> lines.add("codetables: not a codetable mapping file, ignored: " + f));
            unknownIdFiles.forEach(
                    f -> lines.add("codetables: not a codetable this build reads, ignored: " + f));
            misfits.forEach(n -> lines
                    .add("codetables: misfit sheet, not read: " + where(n) + ": " + n.detail()));
            offRoster.forEach(n -> lines.add("codetables: codelist " + n.detail()
                    + " is not on the role roster, read as UNCLASSIFIED: " + where(n)));
            malformed.forEach(n -> lines.add("codetables: malformed pairing cell in row "
                    + n.detail() + ", kept as UNCLASSIFIED: " + where(n)));
            return List.copyOf(lines);
        }


        private static String where(SheetNote aNote)
        {
            return aNote.id() + "@" + aNote.edition() + " \"" + aNote.sheet() + "\"";
        }
    }

    private CodetableFolderReader()
    {
    }


    /**
     * The reader revision of a store file's codetables part when a NEWER reader than this one wrote
     * it ({@code readerRevision > }{@link #REVISION}) — a part this build cannot bind, which
     * {@code MetadataStore.open} therefore answers as not seeded (review REV-C L-1, L-2). Empty
     * when the part's revision is this build's or older, when the file has no codetables part, and
     * when the file cannot be read as a zip or the part as JSON: the answer is only ever a positive
     * finding, never a guess. The file is read as it is, not hash-verified; a caller that needs a
     * verified part opens the store first.
     *
     * @param aStoreFile
     *            the store file
     * @return the newer revision, or empty
     */
    public static OptionalInt newerReaderRevision(Path aStoreFile)
    {
        if (!Files.isRegularFile(aStoreFile))
        {
            return OptionalInt.empty();
        }
        try (ZipFile zip = new ZipFile(aStoreFile.toFile()))
        {
            ZipEntry entry = zip.getEntry(CODETABLES_PART);
            if (entry == null)
            {
                return OptionalInt.empty();
            }
            JsonNode revision;
            try (InputStream in = zip.getInputStream(entry))
            {
                revision = MAPPER.readTree(in).path("readerRevision");
            }
            return revision.isInt() && revision.intValue() > REVISION
                    ? OptionalInt.of(revision.intValue())
                    : OptionalInt.empty();
        }
        catch (IOException e)
        {
            return OptionalInt.empty();
        }
    }


    /**
     * Reads a codetables folder (not recursively).
     *
     * @param aFolder
     *            the folder
     * @return the projection and its notes
     * @throws IOException
     *             when the folder is not a directory, a recognised file cannot be read as a
     *             workbook, or two files carry one (id, edition)
     */
    public static Result read(Path aFolder) throws IOException
    {
        if (!Files.isDirectory(aFolder))
        {
            throw new IOException("the codetables folder " + aFolder + " is not a directory");
        }
        List<Path> files;
        try (Stream<Path> listing = Files.list(aFolder))
        {
            files = listing.filter(Files::isRegularFile)
                    .filter(f -> WORKBOOK.matcher(f.getFileName().toString()).matches())
                    .sorted(Comparator.comparing(f -> f.getFileName().toString())).toList();
        }
        List<String> ignoredFiles = new ArrayList<>();
        List<String> unknownIdFiles = new ArrayList<>();
        Map<String, Path> byEdition = new TreeMap<>();
        for (Path file : files)
        {
            String name = file.getFileName().toString();
            Matcher m = FILE_NAME.matcher(name);
            if (!m.matches())
            {
                ignoredFiles.add(name);
                continue;
            }
            String id = m.group("id").toUpperCase(Locale.ROOT);
            if (!CodetableIds.KNOWN.contains(id))
            {
                unknownIdFiles.add(name);
                continue;
            }
            Path other = byEdition.put(id + "@" + m.group("date"), file);
            if (other != null)
            {
                throw new IOException("the codetables folder " + aFolder + " holds two files of "
                        + id + "@" + m.group("date") + ": " + other.getFileName() + " and " + name
                        + " - keep one");
            }
        }
        List<CodetableEdition> editions = new ArrayList<>();
        List<CodetableSource> sources = new ArrayList<>();
        List<SheetNote> ignoredSheets = new ArrayList<>();
        List<SheetNote> misfits = new ArrayList<>();
        List<SheetNote> offRoster = new ArrayList<>();
        List<SheetNote> malformed = new ArrayList<>();
        for (Map.Entry<String, Path> entry : byEdition.entrySet())
        {
            String id = entry.getKey().substring(0, entry.getKey().indexOf('@'));
            String edition = entry.getKey().substring(entry.getKey().indexOf('@') + 1);
            byte[] bytes = Files.readAllBytes(entry.getValue());
            sources.add(
                    new CodetableSource(entry.getValue().getFileName().toString(), sha256(bytes)));
            List<CodetableSheet> sheets = new ArrayList<>();
            for (Map.Entry<String, List<List<String>>> sheet : readWorkbook(entry.getValue(), bytes)
                    .entrySet())
            {
                String sheetName = sheet.getKey();
                switch (CodetableSheetParser.parse(sheetName, sheet.getValue()))
                {
                case CodetableSheetParser.Ignored _ -> ignoredSheets
                        .add(new SheetNote(id, edition, sheetName, ""));
                case CodetableSheetParser.Misfit misfit -> misfits
                        .add(new SheetNote(id, edition, sheetName, misfit.reason()));
                case CodetableSheetParser.Read read ->
                {
                    sheets.add(read.sheet());
                    read.offRoster()
                            .forEach(c -> offRoster.add(new SheetNote(id, edition, sheetName, c)));
                    read.malformedRows().forEach(r -> malformed
                            .add(new SheetNote(id, edition, sheetName, String.valueOf(r))));
                }
                }
            }
            editions.add(new CodetableEdition(id, edition, sheets));
        }
        return new Result(new StoredCodetables.Seeded(REVISION, editions, sources), ignoredFiles,
                unknownIdFiles, ignoredSheets, misfits, offRoster, malformed);
    }


    /** Every sheet of a workbook as dense rows of canonical cell texts, in sheet order. */
    static Map<String, List<List<String>>> readWorkbook(Path aFile, byte[] aBytes)
        throws IOException
    {
        Map<String, List<List<String>>> sheets = new java.util.LinkedHashMap<>();
        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(aBytes)))
        {
            for (Sheet sheet : workbook)
            {
                List<List<String>> rows = new ArrayList<>();
                for (int r = 0; r <= sheet.getLastRowNum(); r++)
                {
                    Row row = sheet.getRow(r);
                    List<String> cells = new ArrayList<>();
                    if (row != null)
                    {
                        for (int c = 0; c < Math.max(0, row.getLastCellNum()); c++)
                        {
                            cells.add(text(row.getCell(c)));
                        }
                    }
                    rows.add(cells);
                }
                sheets.put(sheet.getSheetName(), rows);
            }
        }
        catch (IOException | RuntimeException e)
        {
            throw new IOException("the codetable mapping file " + aFile
                    + " cannot be read as a workbook: " + e.getMessage(), e);
        }
        return sheets;
    }


    /** One cell's canonical text; see the class note. */
    static String text(@org.jspecify.annotations.Nullable Cell aCell)
    {
        if (aCell == null)
        {
            return "";
        }
        CellType type = aCell.getCellType() == CellType.FORMULA ? aCell.getCachedFormulaResultType()
                : aCell.getCellType();
        return switch (type)
        {
        case STRING -> strip(aCell.getStringCellValue());
        case NUMERIC -> number(aCell.getNumericCellValue(),
                aCell.getCellStyle().getDataFormatString());
        case BOOLEAN -> aCell.getBooleanCellValue() ? "TRUE" : "FALSE";
        default -> "";
        };
    }


    /** A number by its display format: fixed {@code 0.0…} keeps its decimals, else shortest. */
    static String number(double aValue, @org.jspecify.annotations.Nullable String aFormat)
    {
        BigDecimal value = BigDecimal.valueOf(aValue);
        Matcher fixed = FIXED_FORMAT.matcher(aFormat == null ? "" : aFormat);
        if (fixed.matches())
        {
            int scale = fixed.group(1) == null ? 0 : fixed.group(1).length();
            return value.setScale(scale, RoundingMode.HALF_EVEN).toPlainString();
        }
        return value.stripTrailingZeros().toPlainString();
    }


    /** Strips leading and trailing whitespace and space separators (NBSP included). */
    static String strip(String aText)
    {
        int start = 0;
        int end = aText.length();
        while (start < end && blank(aText.charAt(start)))
        {
            start++;
        }
        while (end > start && blank(aText.charAt(end - 1)))
        {
            end--;
        }
        return aText.substring(start, end);
    }


    private static boolean blank(char aChar)
    {
        return Character.isWhitespace(aChar) || Character.isSpaceChar(aChar);
    }


    private static String sha256(byte[] aBytes)
    {
        try
        {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(aBytes));
        }
        catch (NoSuchAlgorithmException e)
        {
            throw new IllegalStateException("JVM without SHA-256", e);
        }
    }
}
