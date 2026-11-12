package net.cumba.datatable.provider.cdt;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import net.cumba.datatable.DataTableColumnMeta;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.help.URIHelper;
import net.cumba.datatable.metadata.IColumnMetadata;
import net.cumba.datatable.metadata.IDataTableMetadata;
import net.cumba.datatable.metadata.IMetadataLibrary;
import net.cumba.datatable.testkit.TestMetadataFixtures;
import net.cumba.datatable.values.DataValueType;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * PLAN-bugfix-cdt-define-attached-metadata: a {@code .cdt} member read with attached metadata (a
 * define opened as a library, a {@code .dblib}) takes the library's label, display format, length
 * and keys where the CDT leaves them blank, exactly as the XPT / SAS providers do through
 * {@code DataTableMetaSupport} — and keeps everything the CDT states (data set &gt; define, R12).
 * "Blank" is blank after the CDT format's own defaults (C2): an omitted {@code label=} is the name
 * and is never filled; {@code label=""}, an omitted {@code format=} and an empty data set label are
 * blank. Without a library, or for a data set whose column names collide ignoring case, the load is
 * today's, byte for byte.
 *
 * <p>
 * The OSS twin of the internal test: the providers' {@code CdtTableBuilder} and
 * {@code CdtTableProvider} are byte-identical, but this {@code DataTableMetaSupport} fills values
 * only, without the internal {@code .define.*} flags, so the cases assert values (as the OSS XPT
 * provider does).
 */
class CdtAttachedMetadataTest
{

    /** DM: every column shape of cases 1 to 6. */
    private static final String DM = """
            dataset DM label="" Structure="One record per subject (data)"
            col USUBJID type=Char
            col DTHFL type=Char
            col SEX type=Char label=""
            col AGE type=Num
            col RACE type=Char label="Own Race" format=$RACEF.
            col ARM type=Char length=20
            col ARMCD type=Char
            col ETHNIC type=Char Origin=CRF
            ---
            S1 | Y | F | 40 | WHITE | Placebo | PBO | NOT HISPANIC
            ---
            """;

    @TempDir
    Path dir;

    // ---------------------------------------------------------------- the library

    /** A library column with a label, a display format, a code list, a length and keys. */
    private record Col(String name, @Nullable String label, @Nullable String format,
            @Nullable String codelist, int length,
            Map<String, Object> meta) implements IColumnMetadata
    {

        Col(String aName, @Nullable String aLabel, @Nullable String aFormat,
                @Nullable String aCodelist, int aLength)
        {
            this(aName, aLabel, aFormat, aCodelist, aLength, Map.of());
        }


        @Override
        public String getName()
        {
            return name;
        }


        @Override
        public @Nullable String getLabel()
        {
            return label;
        }


        @Override
        public @Nullable String getDisplayFormat()
        {
            return format;
        }


        @Override
        public @Nullable String getCodelist()
        {
            return codelist;
        }


        @Override
        public int getIndex()
        {
            return 0;
        }


        @Override
        public DataValueType getType()
        {
            return DataValueType.STRING;
        }


        @Override
        public int getLength()
        {
            return length;
        }


        @Override
        public @Nullable String getNativeType()
        {
            return null;
        }


        @Override
        public int getKeySequence()
        {
            return 0;
        }


        @Override
        public boolean isByGroup()
        {
            return false;
        }


        @Override
        public Set<String> getMetaKeys()
        {
            return meta.keySet();
        }


        @Override
        public Optional<Object> getMetaValue(String aKey)
        {
            return Optional.ofNullable(meta.get(aKey));
        }
    }


    /** A library data set, optionally with a table URI (a {@code def:leaf}). */
    private record Tab(String name, @Nullable String label, @Nullable URI uri, List<Col> cols,
            Map<String, Object> meta) implements IDataTableMetadata
    {

        @Override
        public String getName()
        {
            return name;
        }


        @Override
        public @Nullable String getLabel()
        {
            return label;
        }


        @Override
        public @Nullable URI getTableURI()
        {
            return uri;
        }


        @Override
        public List<IColumnMetadata> getColumns()
        {
            return List.copyOf(cols);
        }


        @Override
        public Optional<IColumnMetadata> getColumn(String aColumnName)
        {
            return cols.stream().filter(c -> c.name().equalsIgnoreCase(aColumnName))
                    .<IColumnMetadata> map(c -> c).findFirst();
        }


        @Override
        public Set<String> getMetaKeys()
        {
            return meta.keySet();
        }


        @Override
        public Optional<Object> getMetaValue(String aKey)
        {
            return Optional.ofNullable(meta.get(aKey));
        }
    }

    /** The DM / AE / VS library of cases 1 to 6, as a Define-XML (it names its version). */
    private static IMetadataLibrary library()
    {
        Tab dm = new Tab("DM", "Demographics (define)", null, List.of(//
                new Col("DTHFL", "Subject Death Flag", "$NY.", "NY", 0),
                new Col("SEX", "Sex", "$SEX.", "SEX", 0), new Col("AGE", "Age", null, null, 0),
                new Col("RACE", "Race (define)", "$RACE.", "RACE", 0),
                new Col("ARM", null, null, null, 40, ordered("Origin", "Assigned")),
                new Col("ARMCD", null, null, null, 8),
                new Col("ETHNIC", null, null, null, 0,
                        ordered("Origin", "Derived", "Role", "Record Qualifier"))),
                ordered("Structure", "One record per subject (define)", "Comment",
                        "Define comment"));
        Tab ae = new Tab("AE", "Adverse Events (define)", null, List.of(), Map.of());
        Tab vs = new Tab("VS", "Vital Signs (define)", null, List.of(), Map.of());
        return defineOf(dm, ae, vs);
    }


    private static IMetadataLibrary defineOf(IDataTableMetadata... aTables)
    {
        TestMetadataFixtures.LibBuilder lib = TestMetadataFixtures.lib("define")
                .meta(IMetadataLibrary.META_KEY_DEFINE_VERSION, "2.1");
        for (IDataTableMetadata t : aTables)
        {
            lib.table(t);
        }
        return lib.build();
    }


    private static Map<String, Object> ordered(String... aKeyValues)
    {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < aKeyValues.length; i += 2)
        {
            m.put(aKeyValues[i], aKeyValues[i + 1]);
        }
        return m;
    }

    // ---------------------------------------------------------------- loading


    private Path write(String aName, String aText) throws IOException
    {
        Path file = dir.resolve(aName);
        Files.writeString(file, aText, StandardCharsets.UTF_8);
        return file;
    }


    private static CdtTableProvider provider(@Nullable IMetadataLibrary aLibrary)
    {
        CdtTableProvider p = new CdtTableProvider();
        p.setMetadata(aLibrary);
        return p;
    }


    private static IDataTable load(URI aUri, @Nullable IMetadataLibrary aLibrary) throws IOException
    {
        return provider(aLibrary).provide(aUri, null);
    }


    private static DataTableMeta loadMeta(URI aUri, @Nullable IMetadataLibrary aLibrary)
        throws IOException
    {
        return provider(aLibrary).provideMetaData(aUri, null);
    }


    private DataTableMeta dm() throws IOException
    {
        return load(write("dm.cdt", DM).toUri(), library()).getMetaData();
    }


    private static long count(Object @Nullable [] aMetaTable, String aKey)
    {
        if (aMetaTable == null)
        {
            return 0;
        }
        long n = 0;
        for (int i = 0; i < aMetaTable.length - 1; i += 2)
        {
            if (aKey.equals(aMetaTable[i]))
            {
                n++;
            }
        }
        return n;
    }

    // ---------------------------------------------------------------- cases 1 to 6


    /** Case 1: a column without a format takes the define's. */
    @Test
    void aMissingFormat_isFilledFromTheDefine() throws IOException
    {
        DataTableColumnMeta dthfl = dm().getColumn("DTHFL");
        assertEquals("$NY.", dthfl.getDisplayFormat());
        // DTHFL states no label: the name is the CDT's own label (C2), never filled
        assertEquals("DTHFL", dthfl.getLabel());
    }


    /**
     * Case 2: {@code label=""} is blank and takes the define's label; an omitted label is the name,
     * the CDT's own (C2 pin).
     */
    @Test
    void anEmptyLabel_isFilled_anOmittedOneIsTheName() throws IOException
    {
        DataTableMeta meta = dm();
        DataTableColumnMeta sex = meta.getColumn("SEX");
        assertEquals("Sex", sex.getLabel());

        DataTableColumnMeta age = meta.getColumn("AGE");
        assertEquals("AGE", age.getLabel(), "an omitted label is the name, not the define's");
    }


    /** Case 3: what the CDT states wins. */
    @Test
    void anOwnLabelAndFormat_areKept() throws IOException
    {
        DataTableColumnMeta race = dm().getColumn("RACE");
        assertEquals("Own Race", race.getLabel());
        assertEquals("$RACEF.", race.getDisplayFormat());
    }


    /**
     * Case 4: a stated length wins over the define's; an omitted one takes the define's, which is
     * greater than the observed width (else the observed width would raise both alike).
     */
    @Test
    void aStatedLengthWins_anOmittedOneTakesTheDefines() throws IOException
    {
        DataTableMeta meta = dm();
        assertEquals(20, meta.getColumn("ARM").getLength(), "stated 20, define 40");
        assertEquals(8, meta.getColumn("ARMCD").getLength(), "omitted, define 8, observed 3");
    }


    /**
     * Case 5: a key the CDT states wins over the define's and is listed once; a define key the CDT
     * lacks is kept — on the column and on the data set.
     */
    @Test
    void aKeyTheCdtStates_beatsTheDefines_otherDefineKeysStay() throws IOException
    {
        DataTableMeta meta = dm();
        DataTableColumnMeta ethnic = meta.getColumn("ETHNIC");
        assertEquals("CRF", ethnic.getMetaData("Origin"));
        assertEquals(1, count(ethnic.getMetaTable(), "Origin"),
                Arrays.toString(ethnic.getMetaTable()));
        assertEquals("Record Qualifier", ethnic.getMetaData("Role"));
        // a column that states no key keeps every key of the define
        assertEquals("Assigned", meta.getColumn("ARM").getMetaData("Origin"));

        assertEquals("One record per subject (data)", meta.getMetaData("Structure"));
        assertEquals(1, count(meta.getMetaTable(), "Structure"),
                Arrays.toString(meta.getMetaTable()));
        assertEquals("Define comment", meta.getMetaData("Comment"));
    }


    /** Case 6: the data set label: {@code label=""} is filled, omitted is the name, own stays. */
    @Test
    void theDataSetLabel_emptyIsFilled_omittedIsTheName_ownStays() throws IOException
    {
        DataTableMeta dm = dm();
        assertEquals("Demographics (define)", dm.getLabel());

        DataTableMeta ae = load(write("ae.cdt", """
                dataset AE
                col AETERM type=Char
                ---
                HEADACHE
                ---
                """).toUri(), library()).getMetaData();
        assertEquals("AE", ae.getLabel());

        DataTableMeta vs = load(write("vs.cdt", """
                dataset VS label="Own Vitals"
                col VSTESTCD type=Char
                ---
                SYSBP
                ---
                """).toUri(), library()).getMetaData();
        assertEquals("Own Vitals", vs.getLabel());
    }


    /**
     * C2 pin (R-N8-N9 L1): an omitted {@code format=} on a {@code Date} / {@code Time} /
     * {@code DateTime} column is the type's default ({@code DATE9.} / {@code TIME5.} /
     * {@code DATETIME20.}), the CDT's own, and is never filled from the define; an omitted one on a
     * {@code Num} column is blank and is.
     */
    @Test
    void anOmittedTemporalFormat_isTheTypesDefault_neverFilled() throws IOException
    {
        Tab adsl = new Tab("ADSL", "Subject-Level (define)", null,
                List.of(new Col("TRTSDT", null, "E8601DA.", null, 0),
                        new Col("TRTSTM", null, "E8601TM.", null, 0),
                        new Col("TRTSDTM", null, "E8601DT.", null, 0),
                        new Col("AGE", null, "3.", null, 0)),
                Map.of());
        DataTableMeta meta = load(write("adsl.cdt", """
                dataset ADSL
                col TRTSDT type=Date
                col TRTSTM type=Time
                col TRTSDTM type=DateTime
                col AGE type=Num
                ---
                2024-01-02 | 08:30:00 | 2024-01-02T08:30:00 | 40
                ---
                """).toUri(), defineOf(adsl)).getMetaData();
        for (String[] own : List.of(new String[]
        {
                "TRTSDT", "DATE9."
        }, new String[]
        {
                "TRTSTM", "TIME5."
        }, new String[]
        {
                "TRTSDTM", "DATETIME20."
        }))
        {
            String name = own[0];
            DataTableColumnMeta c = meta.getColumn(name);
            assertEquals(own[1], c.getDisplayFormat(), name);
        }
        DataTableColumnMeta age = meta.getColumn("AGE");
        assertEquals("3.", age.getDisplayFormat(), "a Num column's omitted format is filled");
    }

    // ---------------------------------------------------------------- cases 7 and 9: no-ops

    /**
     * Case 7's rich fixture: data set attributes, {@code codelist}, generic attributes,
     * {@code label=""} on the data set and a column, lengths, formats, a native type, a date column
     * — in the form {@link CdtWriter} writes, so a round trip is byte for byte.
     */
    private static final String RICH = """
            dataset LB label="" class=FINDINGS StudyOID=S-1
            col STUDYID type=Char length=8
            col LBTESTCD type=Char label="" length=4 codelist=LBTESTCD Origin=CRF
            col LBORRES type=Char label=Result length=3 format=$CHAR20.
            col LBSTRESN type=Num label="Numeric Result" format=BEST12. nativeType=num8
            col LBDT type=Date label=Date format=DATE9.
            ---
            STUDY1 | ALB | 4.1 | 4.1 | 2024-01-02
            STUDY1 | GLUC |  | . | 2024-01-03
            ---
            """;

    /**
     * The header shapes {@link CdtWriter} does not write back (a declared {@code Encoding}, a
     * presentation key, {@code format=""}, a generic {@code displayFormat}, an omitted length, a
     * derived date format): compared as a header only.
     */
    private static final String RICH_HEADER = """
            dataset LB label="" class=FINDINGS Encoding=windows-1252 Structure="One per test" X=1
            col STUDYID type=Char length=8
            col LBTESTCD type=Char label="" codelist=LBTESTCD Origin=CRF
            col LBORRES type=Char label="Result" format=$CHAR20.
            col LBNAM type=Char format=""
            col LBSTRESN type=Num label="" nativeType=num8 displayFormat=8.2
            col LBDT type=Date label="Date"
            ---
            STUDY1 | ALB | 4.1 | LAB | 4.1 | 2024-01-02
            ---
            """;

    /**
     * Every field of a header the providers set, column by column, keys in table order — the
     * equality the no-op cases compare (this twin's header has no order / condition fields).
     */
    private static String snapshot(DataTableMeta aMeta)
    {
        StringBuilder sb = new StringBuilder(512);
        sb.append("table name=").append(aMeta.getName()).append(" label=")
                .append(quoted(aMeta.getLabel())).append(" rows=").append(aMeta.getRowCount())
                .append('/').append(aMeta.getTotalRowCount()).append(" uri=")
                .append(aMeta.getTableURI()).append(" caseSensitive=")
                .append(aMeta.isColumnNameCaseSensitive()).append(" keys=")
                .append(Arrays.toString(aMeta.getMetaTable())).append('\n');
        for (DataTableColumnMeta c : aMeta.getColumns())
        {
            sb.append("  col ").append(c.getIndex()).append(' ').append(c.getName())
                    .append(" type=").append(c.getType()).append(" native=")
                    .append(c.getNativeType()).append(" label=").append(quoted(c.getLabel()))
                    .append(" format=").append(quoted(c.getDisplayFormat())).append(" length=")
                    .append(c.getLength()).append(" keys=")
                    .append(Arrays.toString(c.getMetaTable())).append('\n');
        }
        return sb.toString();
    }


    private static String quoted(@Nullable String aValue)
    {
        return aValue == null ? "null" : '"' + aValue + '"';
    }


    /**
     * Case 7 (pin, written against the code before the fix): without metadata the rich fixture
     * reads as it always did — {@code label=""} kept, the encoding first, the meta-table order —
     * and {@link CdtWriter} writes it back byte for byte; so does a data set whose column names
     * repeat.
     */
    @Test
    void withoutMetadata_theLoadIsTodays_andRoundTripsByteForByte() throws IOException
    {
        URI uri = write("lb.cdt", RICH).toUri();
        String expected = """
                table name=LB label="" rows=2/2 uri=%s caseSensitive=false keys=[Encoding, \
                UTF-8, EncodingSource, FORMAT, class, FINDINGS, StudyOID, S-1]
                  col 0 STUDYID type=STRING native=Char label="STUDYID" format=null length=8 \
                keys=null
                  col 1 LBTESTCD type=STRING native=Char label="" format=null length=4 \
                keys=[codelist, LBTESTCD, Origin, CRF]
                  col 2 LBORRES type=STRING native=Char label="Result" format="$CHAR20." \
                length=3 keys=null
                  col 3 LBSTRESN type=DOUBLE native=num8 label="Numeric Result" \
                format="BEST12." length=0 keys=null
                  col 4 LBDT type=DOUBLE native=Date label="Date" format="DATE9." length=0 \
                keys=null
                """.formatted(URIHelper.replaceFragment(uri, "LB"));
        IDataTable table = load(uri, null);
        assertEquals(expected, snapshot(table.getMetaData()));
        // the builder's two-argument forms are the same no-metadata path
        CdtDataset lb = CdtParser.parseNamed(RICH, "doc", "LB");
        assertEquals(expected, snapshot(CdtTableBuilder.buildMeta(Objects.requireNonNull(lb),
                URIHelper.replaceFragment(uri, "LB"))));
        assertEquals(RICH, CdtWriter.toString(table));

        String dup = duplicateNames();
        assertEquals(dup, CdtWriter.toString(load(write("dup.cdt", dup).toUri(), null)));
    }


    /**
     * Case 9: the new path's no-op equals the old path. Under a library that describes nothing of
     * the data set, and under one that knows the data set (no label, no keys) but none of its
     * columns, both rich fixtures' headers are the direct path's in every field, through both entry
     * points, and the {@link CdtWriter} round trip is byte for byte.
     */
    @Test
    void aLibraryThatDescribesNothing_changesNothing() throws IOException
    {
        IMetadataLibrary nothing = defineOf(new Tab("ZZ", "Other", null,
                List.of(new Col("STUDYID", "X", "$X.", "X", 99)), ordered("Structure", "other")));
        IMetadataLibrary tableOnly = defineOf(new Tab("LB", null, null,
                List.of(new Col("OTHER", "Other", "$O.", "O", 99)), Map.of()));
        URI rich = write("lb.cdt", RICH).toUri();
        URI header = write("lbh.cdt", RICH_HEADER).toUri();
        for (URI uri : List.of(rich, header))
        {
            String direct = snapshot(load(uri, null).getMetaData());
            String directMeta = snapshot(loadMeta(uri, null));
            for (IMetadataLibrary lib : List.of(nothing, tableOnly))
            {
                IDataTable table = load(uri, lib);
                assertEquals(direct, snapshot(table.getMetaData()));
                assertEquals(directMeta, snapshot(loadMeta(uri, lib)));
                if (uri.equals(rich))
                {
                    assertEquals(RICH, CdtWriter.toString(table));
                }
            }
        }
    }

    // ---------------------------------------------------------------- case 8: entry points, URIs


    /**
     * Case 8: both entry points fill; a member chosen by its URI fragment is matched by name. The
     * lengths differ as they always did: {@code provideMetaData} reports the define's length for an
     * omitted one, {@code provide} raises it to the observed width (only the load reconciles).
     */
    @Test
    void bothEntryPoints_fill_aFragmentMemberMatchesByName() throws IOException
    {
        String two = """
                dataset AE
                col AETERM type=Char
                ---
                HEADACHE
                ---

                dataset DM
                col USUBJID type=Char
                col DTHFL type=Char
                ---
                SUBJECT-0001 | Y
                ---
                """;
        IMetadataLibrary lib = defineOf(new Tab("DM", "Demographics (define)", null,
                List.of(new Col("USUBJID", "Subject", null, null, 2),
                        new Col("DTHFL", "Death Flag", "$NY.", "NY", 0)),
                Map.of()));
        URI dm = URI.create(write("two.cdt", two).toUri() + "#DM");

        DataTableMeta meta = loadMeta(dm, lib);
        DataTableMeta loaded = load(dm, lib).getMetaData();
        for (DataTableMeta m : List.of(meta, loaded))
        {
            assertEquals("DM", m.getName());
            assertEquals(dm, m.getTableURI(), "the table URI keeps its fragment");
            assertEquals("$NY.", m.getColumn("DTHFL").getDisplayFormat());
        }
        assertEquals(2, meta.getColumn("USUBJID").getLength(), "provideMetaData: the define's");
        assertEquals(12, loaded.getColumn("USUBJID").getLength(), "provide: observed width");
    }


    /**
     * Case 8 (L2): a library data set whose URI is the file (a {@code def:leaf}) matches by URI
     * before name — under another data set name, and for every data set of a multi-data-set file
     * (XPT parity).
     */
    @Test
    void aLeafUri_matchesTheFile_beforeTheName() throws IOException
    {
        Path file = write("leaf.cdt", """
                dataset DM
                col DTHFL type=Char
                ---
                Y
                ---

                dataset AE
                col DTHFL type=Char
                ---
                N
                ---
                """);
        IMetadataLibrary lib = defineOf(new Tab("XX", "Leaf (define)", file.toUri(),
                List.of(new Col("DTHFL", "Death Flag", "$NY.", "NY", 0)), Map.of()));
        for (String member : List.of("DM", "AE"))
        {
            DataTableMeta m = load(URI.create(file.toUri() + "#" + member), lib).getMetaData();
            assertEquals(member, m.getName());
            assertEquals("$NY.", m.getColumn("DTHFL").getDisplayFormat(), member);
        }
        // no fragment: the first data set, matched by the same URI
        assertEquals("$NY.",
                load(file.toUri(), lib).getMetaData().getColumn("DTHFL").getDisplayFormat());
    }

    // ---------------------------------------------------------------- case 11: colliding names


    private static String duplicateNames()
    {
        return """
                dataset AE
                col AEDECOD type=Char length=8
                col AEDECOD type=Char length=8
                ---
                HEADACHE | HEADACHE
                ---
                """;
    }


    /**
     * Case 11 (pin, review M1): a data set whose column names repeat ignoring case — as a corpus
     * scenario does — loads with and without metadata as it always did and fills nothing.
     */
    @Test
    void repeatedColumnNames_loadAsToday_andFillNothing() throws IOException
    {
        String text = duplicateNames().replace("col AEDECOD type=Char length=8\n---",
                "col aedecod type=Char length=8\n---");
        URI uri = write("dup.cdt", text).toUri();
        IMetadataLibrary lib = defineOf(new Tab("AE", "Adverse Events", null,
                List.of(new Col("AEDECOD", "Dictionary-Derived Term", "$AEDECOD.", null, 200)),
                Map.of()));
        String direct = snapshot(load(uri, null).getMetaData());
        IDataTable table = assertDoesNotThrow(() -> load(uri, lib));
        assertEquals(direct, snapshot(table.getMetaData()));
        assertEquals(snapshot(loadMeta(uri, null)), snapshot(loadMeta(uri, lib)));
        List<String> names = new ArrayList<>();
        for (DataTableColumnMeta c : table.getMetaData().getColumns())
        {
            names.add(c.getName());
        }
        assertEquals(List.of("AEDECOD", "aedecod"), names, "the names collide ignoring case");
    }
}
