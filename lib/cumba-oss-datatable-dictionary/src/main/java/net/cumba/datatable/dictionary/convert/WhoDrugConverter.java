package net.cumba.datatable.dictionary.convert;

// OSS-IDENTITY datatable-dictionary: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static net.cumba.datatable.dictionary.convert.RawDictionaryFiles.putAll;
import static net.cumba.datatable.dictionary.convert.RawDictionaryFiles.reader;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import net.cumba.datatable.dictionary.house.ValueMapDictionary;

/**
 * Converts a WHODrug <b>B3</b> distribution — fixed-width, column-positional — into the house
 * format.
 *
 * <h2>Input</h2>
 *
 * <ul>
 * <li>{@code DD.txt} — drug names. Per line: {@code [0:6]} the drug record number, {@code [6:8]}
 * sequence 1, {@code [8:11]} sequence 2, {@code [30:]} the drug name. The record's <b>preferred
 * name</b> is the row with sequence 1 {@code 01} <em>and</em> sequence 2 {@code 001} — B3
 * identifies a product by DrugRecNo + Seq1 + Seq2, and trade names conventionally share sequence 1
 * {@code 01} at sequence 2 {@code 002} and up, so filtering on sequence 1 alone would let every
 * such trade name into the preferred-name level.</li>
 * <li>{@code INA.txt} — the full ATC index. Per line: {@code [0:7]} the ATC code, {@code [7]} the
 * level digit, {@code [8:]} the ATC text.</li>
 * <li>{@code version.txt} — the release, encoded in the first line's tail:
 * {@code ValueMapDictionary.fold(v[-5:-2]) + "_20" + v[-2:]}, so a line ending
 * {@code GLOBALB3Sep20} names release {@code SEP_2020}.</li>
 * </ul>
 *
 * <h2>⛔ {@code ATCCD} comes from {@code INA.txt}, never {@code DDA.txt}</h2>
 *
 * <p>
 * {@code DDA.txt} holds only the ATC codes the licensee's drug records happen to use — a subset of
 * the classification. Building {@code levels.ATCCD} from it would make {@code FDA-SD1346} fire on
 * lawful ATC values that no local drug carries, so the level is built from the full index in
 * {@code INA.txt} and {@code DDA.txt} is not read at all.
 * </p>
 *
 * <h2>{@code levels.PT} is preferred names only</h2>
 *
 * <p>
 * {@code FDA-SD1344} checks {@code --DECOD} against {@code levels.PT}. Emitting every
 * {@code DD.txt} row there would let any trade name pass as a preferred name, so only the
 * sequence-1 {@code 01} / sequence-2 {@code 001} rows are published at that level.
 * </p>
 *
 * <h2>⛔ {@code pairs.whodrug} is keyed by the reported drug name</h2>
 *
 * <p>
 * {@code CDISC-CG0096} is {@code dictionary_has_decode(CMTRT, …)}, and {@code CMTRT} is the
 * sponsor's verbatim reported term — the engine's lookup is a {@code containsKey} on that value. So
 * the registry maps <b>every</b> {@code DD.txt} name, preferred and non-preferred alike, to the
 * preferred name of its drug record. Keying it by drug record number instead would answer for no
 * reported term at all, leaving {@code CDISC-CG0096} exactly as vacuous as the empty {@code pairs}
 * it replaces. A record with no sequence-1 {@code 01} row has no preferred name to decode to and
 * contributes no pair.
 * </p>
 *
 * <h2>House format 2: {@code levels.DRUGCD}, {@code decodes.ATCCD} and {@code decodes.DRUGCD}</h2>
 *
 * <p>
 * (PLAN-dictionary-backed-formats B2, DF23, DF24.) {@code decodes.ATCCD} maps each {@code INA.txt}
 * ATC code to its text (one line per code, {@code [0:7]} &rarr; {@code [8:]}), written as
 * {@code levels.ATC} publishes it. {@code levels.DRUGCD} holds every {@code DD.txt} row's
 * 11-character drug code ({@code [0:11]} = record + sequence 1 + sequence 2), so a drug-code column
 * has membership like every other code level, and {@code decodes.DRUGCD} maps each code to <b>its
 * own row's name</b> (DF24 (a), owner ruling 2026-10-09): the name that exact code identifies — a
 * trade name for sequence 2 {@code 002} and up, the preferred name for a {@code …01001} code. A
 * drug code is never decoded to its record's preferred name: every trade name of a record would
 * then show the same generic name. ⛔ Neither map goes into {@code pairs}: {@code CDISC-CG0096} asks
 * {@code hasDecode("whodrug", CMTRT)}, which falls through every {@code pairs} registry, so an ATC
 * or drug-code registry there would let a {@code CMTRT} equal to a code pass; {@code decodes} is
 * out of reach of that scan by construction. No rule names {@code DRUGCD}, so the new level moves
 * no verdict.
 * </p>
 *
 * <h2>One preferred form per term <em>within a level</em>, enforced loudly</h2>
 *
 * <p>
 * Each published level — preferred drug names, ATC texts, ATC codes — keeps its own preferred-form
 * table, and a genuine <em>within-level</em> case conflict (two of the vendor's own spellings in
 * one level folding to the same term) aborts the conversion with an exception naming both spellings
 * rather than silently picking one. Levels are <b>not</b> checked against each other: WHO writes B3
 * drug names upper-case but level-5 ATC substance texts lower/mixed case, so a drug named
 * {@code IBUPROFEN} coexisting with an ATC text {@code Ibuprofen} is the normal case, not a defect
 * — the engine consults only the level a rule's {@code dictionary_term_type} names, so both rules
 * answer correctly (owner ruling; a global table made every real WHODrug distribution
 * uninstallable). Pair keys are sourced from the drug-name table, so a reported name that is — up
 * to case — a published preferred name is written in that name's preferred form (an identity
 * mapping on real B3 data, whose names are uniformly upper-case).
 * </p>
 *
 * <h2>Every line is checked (PLAN-whodrug-format-guard-and-c3 WD2)</h2>
 *
 * <p>
 * The B3 files are read by position, so a file of another layout would otherwise be sliced into a
 * well-formed dictionary of garbage. Every non-blank line is therefore checked, and the first line
 * that fails a check aborts the conversion with an {@link IOException} naming the file, the 1-based
 * line, the check and an excerpt of the line; a blank line is no row. {@code DD.txt}: longer than
 * 30 characters, {@code [0:6]} six digits, {@code [6:8]} two, {@code [8:11]} three, {@code [30:]} a
 * non-blank name. {@code INA.txt}: at least 9 characters, {@code [0:7]} an ATC code
 * ({@code [A-Z](\d{2}([A-Z]([A-Z](\d{2})?)?)?)?}) whose level digit {@code [7]} agrees with its
 * length (1 ↔ 1 character, 2 ↔ 3, 3 ↔ 4, 4 ↔ 5, 5 ↔ 7), {@code [8:]} a non-blank text.
 * {@code version.txt}: its first non-empty line ends in a month and two digits. The checks cover
 * the documented layout; {@code [11:30]} is not checked until a real pre-2026 release has been
 * measured (P10).
 * </p>
 *
 * <h2>C3 and the {@code .csv} packages are refused</h2>
 *
 * <p>
 * Since the March 2026 release UMC delivers WHODrug only as {@code .csv} files (B3 and C3 alike);
 * neither that format nor C3 has a public file description, so a directory without {@code DD.txt}
 * that holds {@code .csv} files is refused with a message naming the change, by {@link #versionOf}
 * and {@link #convert} alike (the installer asks {@code versionOf} first), and a {@code DD.txt} or
 * {@code version.txt} that is not B3-shaped is refused as not supported.
 * </p>
 */
public final class WhoDrugConverter implements DictionaryConverter
{

    private static final String DRUG_FILE = "DD.txt";

    private static final String ATC_FILE = "INA.txt";

    private static final String VERSION_FILE = "version.txt";

    private static final String PREFERRED_SEQUENCE_1 = "01";

    private static final String PREFERRED_SEQUENCE_2 = "001";

    private static final int RECORD_END = 6;

    private static final int SEQUENCE_1_END = 8;

    private static final int SEQUENCE_2_END = 11;

    private static final int NAME_AT = 30;

    private static final int ATC_CODE_END = 7;

    private static final int ATC_TEXT_AT = 8;

    private static final int ATC_LEVEL_AT = 7;

    private static final String NOT_B3 = "not a WHODrug B3 fixed-width line; C3 and .csv"
            + " distributions are not supported yet";

    private static final Pattern DRUG_RECORD = Pattern.compile("\\d{6}");

    private static final Pattern SEQUENCE_1 = Pattern.compile("\\d{2}");

    private static final Pattern SEQUENCE_2 = Pattern.compile("\\d{3}");

    /** An ATC code of any of the five levels (P1: level 1 is one letter). */
    private static final Pattern ATC_CODE = Pattern
            .compile("[A-Z](\\d{2}([A-Z]([A-Z](\\d{2})?)?)?)?");

    /** The release tail of {@code version.txt}: a month abbreviation and two digits. */
    private static final Pattern RELEASE_TAIL = Pattern
            .compile("(?i).*(JAN|FEB|MAR|APR|MAY|JUN|JUL|AUG|SEP|OCT|NOV|DEC)\\d{2}");

    /**
     * One {@code DD.txt} row: its 11-character drug code, the drug record it belongs to, its
     * sequences 1 and 2, its name.
     */
    private record DrugName(String code, String record, String sequence1, String sequence2,
            String name)
    {
    }

    @Override
    public String type()
    {
        return "whodrug";
    }


    @Override
    public ObjectNode convert(Path aRawDir) throws IOException
    {
        checkB3Package(aRawDir);
        List<DrugName> drugNames = readDrugNames(requiredFile(aRawDir, DRUG_FILE));
        Map<String, String> preferredNameByRecord = new LinkedHashMap<>();
        for (DrugName row : drugNames)
        {
            if (PREFERRED_SEQUENCE_1.equals(row.sequence1())
                    && PREFERRED_SEQUENCE_2.equals(row.sequence2()))
            {
                preferredNameByRecord.putIfAbsent(row.record(), row.name());
            }
        }

        // One preferred-form table PER LEVEL — the engine never compares across levels, and WHO's
        // own casing conventions differ between them (see the class comment).
        Map<String, String> namesPreferred = new LinkedHashMap<>();
        Map<String, String> namesLevel = new LinkedHashMap<>();
        for (String name : preferredNameByRecord.values())
        {
            register(namesPreferred, name, DRUG_FILE + " drug names");
            namesLevel.putIfAbsent(ValueMapDictionary.fold(name), name);
        }

        Map<String, String> atcCodesLevel = new LinkedHashMap<>();
        Map<String, String> atcTextsLevel = new LinkedHashMap<>();
        Map<String, String> atcDecodes = new LinkedHashMap<>();
        readAtcIndex(requiredFile(aRawDir, ATC_FILE), atcCodesLevel, atcTextsLevel, atcDecodes);

        // DF24 (a): every drug code, decoded to its own row's name. Drug codes are digits only
        // (checked per line), so no two can disagree on case: no preferred-form table (P4).
        Map<String, String> drugCodesLevel = new LinkedHashMap<>();
        Map<String, String> drugCodeDecodes = new LinkedHashMap<>();
        for (DrugName row : drugNames)
        {
            if (drugCodeDecodes.containsKey(row.code()))
            {
                continue; // a repeated code keeps its first row, like every other level
            }
            drugCodesLevel.putIfAbsent(ValueMapDictionary.fold(row.code()), row.code());
            drugCodeDecodes.put(row.code(), row.name());
        }

        Map<String, String> pairs = new LinkedHashMap<>();
        for (DrugName row : drugNames)
        {
            String decode = preferredNameByRecord.get(row.record());
            if (decode != null)
            {
                pairs.putIfAbsent(namesPreferred.getOrDefault(ValueMapDictionary.fold(row.name()),
                        row.name()), decode);
            }
        }

        ObjectNode root = JsonNodeFactory.instance.objectNode();
        ObjectNode levels = root.putObject("levels");
        putAll(levels.putObject("PT"), namesLevel);
        putAll(levels.putObject("ATC"), atcTextsLevel);
        putAll(levels.putObject("ATCCD"), atcCodesLevel);
        putAll(levels.putObject("DRUGCD"), drugCodesLevel);
        putAll(root.putObject("pairs").putObject("whodrug"), pairs);
        ObjectNode decodes = root.putObject(ValueMapDictionary.DECODES);
        putAll(decodes.putObject("ATCCD"), atcDecodes);
        putAll(decodes.putObject("DRUGCD"), drugCodeDecodes);
        return root;
    }


    @Override
    public String versionOf(Path aRawDir) throws IOException
    {
        checkB3Package(aRawDir);
        Path file = aRawDir.resolve(VERSION_FILE);
        if (!Files.isRegularFile(file))
        {
            return "";
        }
        String v = "";
        try (BufferedReader in = reader(file))
        {
            // The first non-empty line names the release.
            for (String line = in.readLine(); line != null && v.isEmpty(); line = in.readLine())
            {
                v = line.trim();
            }
        }
        if (v.isEmpty())
        {
            return "";
        }
        if (!RELEASE_TAIL.matcher(v).matches())
        {
            // P6: a C3- or otherwise-shaped release line is never decoded into a B3 release name
            throw new IOException(VERSION_FILE + ": '" + v
                    + "' is not a WHODrug B3 release line (it must end in a month and two digits);"
                    + " C3 and .csv distributions are not supported yet");
        }
        return ValueMapDictionary.fold(v.substring(v.length() - 5, v.length() - 2)) + "_20"
                + v.substring(v.length() - 2);
    }


    private static List<DrugName> readDrugNames(Path aFile) throws IOException
    {
        List<DrugName> out = new ArrayList<>();
        try (BufferedReader in = reader(aFile))
        {
            int n = 0;
            for (String line = in.readLine(); line != null; line = in.readLine())
            {
                n++;
                if (line.isBlank())
                {
                    continue; // P2: a blank line is no row
                }
                if (line.length() <= NAME_AT)
                {
                    throw refused(DRUG_FILE, n, line, "shorter than " + (NAME_AT + 1)
                            + " characters (the name starts at " + (NAME_AT + 1) + ")");
                }
                String record = line.substring(0, RECORD_END);
                String sequence1 = line.substring(RECORD_END, SEQUENCE_1_END);
                String sequence2 = line.substring(SEQUENCE_1_END, SEQUENCE_2_END);
                String name = line.substring(NAME_AT).trim();
                if (!DRUG_RECORD.matcher(record).matches())
                {
                    throw refused(DRUG_FILE, n, line,
                            "the drug record number [0:6] is not 6 digits");
                }
                if (!SEQUENCE_1.matcher(sequence1).matches())
                {
                    throw refused(DRUG_FILE, n, line, "sequence 1 [6:8] is not 2 digits");
                }
                if (!SEQUENCE_2.matcher(sequence2).matches())
                {
                    throw refused(DRUG_FILE, n, line, "sequence 2 [8:11] is not 3 digits");
                }
                if (name.isEmpty())
                {
                    throw refused(DRUG_FILE, n, line, "the drug name [30:] is blank");
                }
                out.add(new DrugName(record + sequence1 + sequence2, record, sequence1, sequence2,
                        name));
            }
        }
        return out;
    }


    private static void readAtcIndex(Path aFile, Map<String, String> aCodesLevel,
            Map<String, String> aTextsLevel, Map<String, String> aDecodes)
        throws IOException
    {
        // ATC codes are upper-case letters and digits only (checked per line), so no two can
        // disagree on case: only the texts keep a preferred-form table (P4)
        Map<String, String> textsPreferred = new LinkedHashMap<>();
        try (BufferedReader in = reader(aFile))
        {
            int n = 0;
            for (String line = in.readLine(); line != null; line = in.readLine())
            {
                n++;
                if (line.isBlank())
                {
                    continue; // P2: a blank line is no row
                }
                if (line.length() <= ATC_TEXT_AT)
                {
                    throw refused(ATC_FILE, n, line, "shorter than " + (ATC_TEXT_AT + 1)
                            + " characters (code [0:7], level [7], text from 9)");
                }
                String code = line.substring(0, ATC_CODE_END).trim();
                if (!ATC_CODE.matcher(code).matches())
                {
                    throw refused(ATC_FILE, n, line, "[0:7] is not an ATC code");
                }
                char level = line.charAt(ATC_LEVEL_AT);
                if (level != levelOf(code))
                {
                    throw refused(ATC_FILE, n, line, "the level digit [7] '" + level
                            + "' disagrees with the " + code.length() + "-character code " + code);
                }
                String text = line.substring(ATC_TEXT_AT).trim();
                if (text.isEmpty())
                {
                    throw refused(ATC_FILE, n, line, "the ATC text [8:] is blank"); // P3
                }
                aCodesLevel.putIfAbsent(ValueMapDictionary.fold(code), code);
                register(textsPreferred, text, ATC_FILE + " ATC texts");
                aTextsLevel.putIfAbsent(ValueMapDictionary.fold(text), text);
                // one line per code: the first text of a repeated code wins, as in the levels
                aDecodes.putIfAbsent(code, text);
            }
        }
    }


    /**
     * Registers a term's preferred form in one level's table. A genuine <em>within-level</em> case
     * conflict — two of the vendor's own spellings in the same level folding to the same term —
     * aborts the conversion rather than silently picking one, because whichever spelling lost would
     * have its case-sensitive rules fire on conformant data. Cross-level divergence is deliberately
     * not checked here (see the class comment).
     */
    private static void register(Map<String, String> aPreferred, String aTerm, String aWhere)
        throws IOException
    {
        String prior = aPreferred.putIfAbsent(ValueMapDictionary.fold(aTerm), aTerm);
        if (prior != null && !prior.equals(aTerm))
        {
            throw new IOException("case conflict in the WHODrug distribution: '" + prior + "' and '"
                    + aTerm + "' (" + aWhere + ") fold to the same term but "
                    + "disagree on case; the house format admits one preferred form per term "
                    + "within a level");
        }
    }


    /** The level digit of an ATC code of the given length: 1, 3, 4, 5, 7 characters. */
    private static char levelOf(String aCode)
    {
        return switch (aCode.length())
        {
        case 1 -> '1';
        case 3 -> '2';
        case 4 -> '3';
        case 5 -> '4';
        default -> '5'; // 7, the only other length the ATC pattern admits
        };
    }


    /**
     * P5 (WD3): refuse a directory that is no B3 package before anything reads it — the installer
     * asks {@link #versionOf} first, so the check sits at the top of both entry points. Without a
     * regular {@code DD.txt}, a directory holding {@code .csv} files is named as the March 2026
     * {@code .csv} delivery; any other is refused for the missing file.
     */
    private static void checkB3Package(Path aRawDir) throws IOException
    {
        Path drugs = aRawDir.resolve(DRUG_FILE);
        if (Files.isRegularFile(drugs))
        {
            return;
        }
        boolean csv = false;
        if (Files.isDirectory(aRawDir))
        {
            try (Stream<Path> files = Files.list(aRawDir))
            {
                csv = files.anyMatch(f -> Files.isRegularFile(f)
                        && f.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".csv"));
            }
        }
        if (csv)
        {
            throw new IOException(aRawDir + " holds .csv files but no " + DRUG_FILE
                    + ": since the March 2026 release UMC delivers WHODrug only as .csv files (B3"
                    + " and C3 alike), and .csv packages are not supported yet; install a B3"
                    + " fixed-width .txt release (" + DRUG_FILE + ", " + ATC_FILE + ")");
        }
        requiredFile(aRawDir, DRUG_FILE);
    }


    private static IOException refused(String aFile, int aLine, String aText, String aCheck)
    {
        return new IOException(
                RawDictionaryFiles.malformed(aFile, aLine, aText, aCheck).getMessage() + "; "
                        + NOT_B3);
    }


    private static Path requiredFile(Path aRawDir, String aFileName) throws IOException
    {
        Path file = aRawDir.resolve(aFileName);
        if (!Files.isRegularFile(file))
        {
            throw new NoSuchFileException(file.toString(), null,
                    "a WHODrug B3 distribution must contain " + aFileName);
        }
        return file;
    }

}
