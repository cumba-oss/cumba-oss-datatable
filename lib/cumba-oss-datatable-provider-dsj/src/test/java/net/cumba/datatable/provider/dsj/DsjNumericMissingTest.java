package net.cumba.datatable.provider.dsj;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPOutputStream;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.values.MissingValue;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * A missing value in a numeric Dataset-JSON column is the NORMAL missing value
 * ({@link MissingValue#MIS}, what a JSON {@code null} has always read as), never
 * {@link MissingValue#MIS_ERROR} (owner ruling CX-D48, 2026-11-10): <i>"a missing value (like an
 * empty string or a null) is not an error in a decimal column. A null is never an error. …
 * DataSetJson has no way to define a normal missing. An empty string or a null in a decimal (or a
 * null in any numeric) column always means normal missing."</i>
 *
 * <ul>
 * <li>{@code ""} and {@code null} in a {@code decimal} column -- with
 * {@code targetDataType=decimal} (the strict {@code DecimalMapper} path) and without one (the
 * lenient path) -- read as {@code MIS}. Up to v0.5.9 the {@code ""} read as {@code MIS_ERROR},
 * shown {@code <ERR>}: CDISC's own cdiscpilot01 ADLBH carries 4 529 of them in A1LO alone. A cell
 * holding only spaces in a decimal column is missing too (owner, CX-D48).</li>
 * <li>{@code null} in every numeric column -- {@code integer}, {@code integer}/{@code integer},
 * {@code double}, {@code float}, and a {@code date} mapped to a SAS number -- reads as
 * {@code MIS}.</li>
 * <li>A real violation stays {@code MIS_ERROR}: {@code "abc"} and a misplaced thousands separator
 * {@code "1,5"} in a decimal column (rulings of 2026-09-21 and 2026-09-25, unchanged).</li>
 * <li>An empty string in a CHARACTER column stays {@code ""}: the ruling is about numeric columns
 * only, and a character {@code ""} is a value distinct from a {@code null} there
 * ({@link DsjCharacterNullTest}).</li>
 * <li>{@code ""} in an {@code integer} / {@code double} / {@code float} column, where a JSON NUMBER
 * is expected, is a real data error and reads as {@code MIS_ERROR} (owner, CX-D48 edge case,
 * 2026-11-10). Only a decimal column carries its values as strings, so only there is {@code ""} a
 * missing. Spaces only there is a real data error too (owner, CX-D48 O2: a JSON string where a
 * number belongs).</li>
 * <li>A decimal column's string may spell a missing kind (owner ruling IF-D7, 2026-11-15: <i>"a
 * decimal column with a string of Inf, +Inf, -Inf or NaN is allowed and any other missing value as
 * well"</i>): {@code "Inf"} is {@code POS_INF}, {@code "-Inf"} {@code NEG_INF}, {@code "NaN"}
 * {@code NAN}, {@code ".A"} {@code MIS_A}, {@code "NA"} {@code NA}, ... It supersedes CX-D48 O6
 * there.</li>
 * <li>The TEXT {@code "NaN"} / {@code "Inf"} in a NUMBER-typed column ({@code integer},
 * {@code double}, {@code float}) stays {@code MIS_ERROR}: a string where a JSON number belongs
 * (owner, CX-D48 O6, kept there).</li>
 * </ul>
 *
 * <p>
 * The ruling's phrase "a decimal column" is read as {@code dataType} OR {@code targetDataType}
 * {@code decimal}: both declare string-carried decimals.
 * </p>
 *
 * <p>
 * Every case runs over each transport, because each has its own ingestion route into
 * {@code addData2Column}: plain JSON, NDJSON single-threaded, NDJSON split into parallel chunks,
 * and gzip-compressed DSJC. The fixture is synthetic and the block of rows is repeated so the
 * parallel parser has more than one chunk to split.
 * </p>
 */
class DsjNumericMissingTest
{

    /** The column declarations: name, dataType, targetDataType (or {@code null}). */
    private static final String[][] COLUMNS =
    {
            {
                    "DEC", "decimal", "decimal"
            },
            {
                    "DECL", "decimal", null
            },
            {
                    "INT", "integer", null
            },
            {
                    "INTT", "integer", "integer"
            },
            {
                    "DBL", "double", null
            },
            {
                    "FLT", "float", null
            },
            {
                    "DT", "date", "integer"
            },
            {
                    "STR", "string", null
            }
    };

    private static final int DEC = 0;

    private static final int DECL = 1;

    private static final int STR = 7;

    /** One block of rows, each a JSON array literal; the block repeats {@link #BLOCKS} times. */
    private static final String[] BLOCK =
    {
            // 0 -- present values everywhere: the control that keeps the assertions non-vacuous
            "[\"1.5\",\"2.5\",3,4,5.5,6.5,\"1960-01-02\",\"a\"]",
            // 1 -- an empty string in each decimal column, and in the character column
            "[\"\",\"\",3,4,5.5,6.5,\"1960-01-02\",\"\"]",
            // 2 -- a null in every column
            "[null,null,null,null,null,null,null,null]",
            // 3 -- a decimal string that is not a number: a real violation
            "[\"abc\",\"abc\",3,4,5.5,6.5,\"1960-01-02\",\"b\"]",
            // 4 -- a misplaced thousands separator: a real violation
            "[\"1,5\",\"1,5\",3,4,5.5,6.5,\"1960-01-02\",\"c\"]",
            // 5 -- an empty string where a JSON number is expected: a real violation
            "[\"1.5\",\"2.5\",\"\",\"\",\"\",\"\",\"1960-01-02\",\"d\"]",
            // 6 -- spaces only in each decimal column: missing, like ""
            "[\"  \",\"  \",3,4,5.5,6.5,\"1960-01-02\",\"e\"]",
            // 7 -- spaces only where a JSON number is expected: a real violation (O2)
            "[\"1.5\",\"2.5\",\"  \",\"  \",\"  \",\"  \",\"1960-01-02\",\"f\"]",
            // 8 -- the TEXT "NaN" in every numeric column: the NaN kind in a decimal column
            // (IF-D7), an error where a JSON number is expected (O6)
            "[\"NaN\",\"NaN\",\"NaN\",\"NaN\",\"NaN\",\"NaN\",\"1960-01-02\",\"g\"]",
            // 9 -- the TEXT "Inf" likewise, and in the character column, where it is text
            "[\"Inf\",\"Inf\",\"Inf\",\"Inf\",\"Inf\",\"Inf\",\"1960-01-02\",\"Inf\"]",
            // 10.. -- decimal strings spelling a missing kind (IF-D7), one pair per row
            "[\"-Inf\",\"-Inf\",3,4,5.5,6.5,\"1960-01-02\",\"h\"]",
            "[\"+Inf\",\"+Infinity\",3,4,5.5,6.5,\"1960-01-02\",\"i\"]",
            "[\"nan\",\" Infinity\",3,4,5.5,6.5,\"1960-01-02\",\"j\"]",
            "[\"inf\",\"-INFINITY\",3,4,5.5,6.5,\"1960-01-02\",\"k\"]",
            "[\".A\",\".Z\",3,4,5.5,6.5,\"1960-01-02\",\"l\"]",
            "[\".\",\"._\",3,4,5.5,6.5,\"1960-01-02\",\"m\"]",
            "[\"NA\",\"None\",3,4,5.5,6.5,\"1960-01-02\",\"n\"]",
            "[\"<ERR>\",\"<UKN>\",3,4,5.5,6.5,\"1960-01-02\",\"o\"]",
            "[\"+NaN\",\"-NaN\",3,4,5.5,6.5,\"1960-01-02\",\"p\"]",
            // 19 -- a decimal string that overflows a double: no source infinity (IF-Q3)
            "[\"1e400\",\"-1e400\",3,4,5.5,6.5,\"1960-01-02\",\"q\"]",
            // 20 -- near-tokens and a lower-case sentinel: text that is no number
            "[\"Info\",\".a\",3,4,5.5,6.5,\"1960-01-02\",\"r\"]"
    };

    /**
     * What the two decimal columns hold in the rows from {@link #ROW_NAN_TEXT} on: block row,
     * {@code DEC} ({@code targetDataType=decimal}), {@code DECL} ({@code dataType=decimal} only).
     */
    private static final Object[][] DECIMAL_KINDS =
    {
            {
                    8, MissingValue.NAN, MissingValue.NAN
            },
            {
                    9, MissingValue.POS_INF, MissingValue.POS_INF
            },
            {
                    10, MissingValue.NEG_INF, MissingValue.NEG_INF
            },
            {
                    11, MissingValue.POS_INF, MissingValue.POS_INF
            },
            {
                    12, MissingValue.NAN, MissingValue.POS_INF
            },
            {
                    13, MissingValue.POS_INF, MissingValue.NEG_INF
            },
            {
                    14, MissingValue.MIS_A, MissingValue.MIS_Z
            },
            {
                    15, MissingValue.MIS, MissingValue.MIS__
            },
            {
                    16, MissingValue.NA, MissingValue.None
            },
            {
                    17, MissingValue.MIS_ERROR, MissingValue.MIS_UNKNOWN
            },
            {
                    18, MissingValue.NAN, MissingValue.NAN
            },
            {
                    19, MissingValue.MIS_ERROR, MissingValue.MIS_ERROR
            },
            {
                    20, MissingValue.MIS_ERROR, MissingValue.MIS_ERROR
            }
    };

    private static final int ROW_PRESENT = 0;

    private static final int ROW_EMPTY = 1;

    private static final int ROW_NULL = 2;

    private static final int ROW_ABC = 3;

    private static final int ROW_COMMA = 4;

    private static final int ROW_EMPTY_NUMBER = 5;

    private static final int ROW_SPACES = 6;

    private static final int ROW_SPACES_NUMBER = 7;

    private static final int ROW_NAN_TEXT = 8;

    private static final int ROW_INF_TEXT = 9;

    private static final int INT = 2;

    private static final int FLT = 5;

    private static final int BLOCKS = 200;

    /** The transports, each its own route into {@code addData2Column}. */
    enum Transport
    {
        JSON, NDJSON_SINGLE, NDJSON_PARALLEL, DSJC
    }

    @TempDir
    Path tmp;

    private static String metadata()
    {
        StringBuilder sb = new StringBuilder();
        sb.append("\"datasetJSONCreationDateTime\":\"2026-11-10T10:00:00\",")
                .append("\"datasetJSONVersion\":\"1.1.0\",\"itemGroupOID\":\"IG.NUMMIS\",")
                .append("\"name\":\"NUMMIS\",\"label\":\"Numeric missing values\",")
                .append("\"records\":").append(BLOCK.length * BLOCKS).append(",\"columns\":[");
        for (int c = 0; c < COLUMNS.length; c++)
        {
            String[] col = COLUMNS[c];
            sb.append(c == 0 ? "" : ",").append("{\"itemOID\":\"IT.").append(col[0])
                    .append("\",\"name\":\"").append(col[0]).append("\",\"label\":\"")
                    .append(col[0]).append("\",\"dataType\":\"").append(col[1]).append('"');
            if (col[2] != null)
            {
                sb.append(",\"targetDataType\":\"").append(col[2]).append('"');
            }
            sb.append('}');
        }
        return sb.append(']').toString();
    }


    private static List<String> rows()
    {
        List<String> rows = new ArrayList<>();
        for (int b = 0; b < BLOCKS; b++)
        {
            rows.addAll(List.of(BLOCK));
        }
        return rows;
    }


    private IDataTable load(Transport aTransport) throws IOException
    {
        DsjTableProvider provider = new DsjTableProvider();
        IDataTable table = switch (aTransport)
        {
        case JSON ->
        {
            String json = "{" + metadata() + ",\"rows\":[" + String.join(",", rows()) + "]}";
            Path f = tmp.resolve("nummis.json");
            Files.writeString(f, json, StandardCharsets.UTF_8);
            yield provider.provide(f.toUri(), DsjProviderSupplier.FI_DSJ_JSON);
        }
        case NDJSON_SINGLE, NDJSON_PARALLEL ->
        {
            Path f = tmp.resolve("nummis.ndjson");
            Files.writeString(f, ndjson(), StandardCharsets.UTF_8);
            if (aTransport == Transport.NDJSON_PARALLEL)
            {
                provider.setMinBytesForParallel(0L);
                provider.setParallelism(4);
            }
            else
            {
                provider.setMinBytesForParallel(Long.MAX_VALUE);
            }
            yield provider.provide(f.toUri(), DsjProviderSupplier.FI_DSJ_NDJSON);
        }
        case DSJC ->
        {
            Path f = tmp.resolve("nummis.dsjc");
            try (OutputStream out = new GZIPOutputStream(Files.newOutputStream(f)))
            {
                out.write(ndjson().getBytes(StandardCharsets.UTF_8));
            }
            yield provider.provide(f.toUri(), DsjProviderSupplier.FI_DSJ_DSJC);
        }
        };
        assertEquals((long) BLOCK.length * BLOCKS, table.getRowCount());
        // The control: a present decimal reads as its number on every transport.
        assertEquals(1.5, table.getDataValue(ROW_PRESENT, DEC).getValueAsDouble());
        assertEquals(2.5, table.getDataValue(ROW_PRESENT, DECL).getValueAsDouble());
        return table;
    }


    private static String ndjson()
    {
        return "{" + metadata() + "}\n" + String.join("\n", rows()) + "\n";
    }


    /** Every row index in the table that holds block row {@code aBlockRow}. */
    private static long[] rowsOf(int aBlockRow)
    {
        long[] out = new long[BLOCKS];
        for (int b = 0; b < BLOCKS; b++)
        {
            out[b] = (long) b * BLOCK.length + aBlockRow;
        }
        return out;
    }


    @ParameterizedTest
    @EnumSource(Transport.class)
    void emptyStringInADecimalColumnIsTheNormalMissing(Transport aTransport) throws IOException
    {
        IDataTable table = load(aTransport);
        for (long row : rowsOf(ROW_EMPTY))
        {
            assertEquals(MissingValue.MIS, table.getValue(row, DEC),
                    "targetDataType=decimal, row " + row);
            assertEquals(MissingValue.MIS, table.getValue(row, DECL),
                    "decimal without targetDataType, row " + row);
        }
    }


    @ParameterizedTest
    @EnumSource(Transport.class)
    void spacesOnlyInADecimalColumnIsTheNormalMissing(Transport aTransport) throws IOException
    {
        IDataTable table = load(aTransport);
        for (long row : rowsOf(ROW_SPACES))
        {
            assertEquals(MissingValue.MIS, table.getValue(row, DEC),
                    "targetDataType=decimal, row " + row);
            assertEquals(MissingValue.MIS, table.getValue(row, DECL),
                    "decimal without targetDataType, row " + row);
        }
    }


    @ParameterizedTest
    @EnumSource(Transport.class)
    void nullInADecimalColumnIsTheNormalMissing(Transport aTransport) throws IOException
    {
        IDataTable table = load(aTransport);
        for (long row : rowsOf(ROW_NULL))
        {
            assertEquals(MissingValue.MIS, table.getValue(row, DEC),
                    "targetDataType=decimal, row " + row);
            assertEquals(MissingValue.MIS, table.getValue(row, DECL),
                    "decimal without targetDataType, row " + row);
        }
    }


    @ParameterizedTest
    @EnumSource(Transport.class)
    void nullInEveryNumericColumnIsTheNormalMissing(Transport aTransport) throws IOException
    {
        IDataTable table = load(aTransport);
        for (long row : rowsOf(ROW_NULL))
        {
            for (int c = 0; c < STR; c++)
            {
                assertEquals(MissingValue.MIS, table.getValue(row, c),
                        COLUMNS[c][0] + ", row " + row);
            }
        }
    }


    @ParameterizedTest
    @EnumSource(Transport.class)
    void anInvalidDecimalStringStaysAnError(Transport aTransport) throws IOException
    {
        IDataTable table = load(aTransport);
        for (int blockRow : new int[]
        {
                ROW_ABC, ROW_COMMA
        })
        {
            for (long row : rowsOf(blockRow))
            {
                assertEquals(MissingValue.MIS_ERROR, table.getValue(row, DEC),
                        "targetDataType=decimal, row " + row);
                assertEquals(MissingValue.MIS_ERROR, table.getValue(row, DECL),
                        "decimal without targetDataType, row " + row);
            }
        }
    }


    @ParameterizedTest
    @EnumSource(Transport.class)
    void emptyStringInANumberColumnIsAnError(Transport aTransport) throws IOException
    {
        IDataTable table = load(aTransport);
        for (long row : rowsOf(ROW_EMPTY_NUMBER))
        {
            for (int c = INT; c <= FLT; c++)
            {
                assertEquals(MissingValue.MIS_ERROR, table.getValue(row, c),
                        COLUMNS[c][0] + ", row " + row);
            }
        }
    }


    @ParameterizedTest
    @EnumSource(Transport.class)
    void spacesOnlyInANumberColumnIsAnError(Transport aTransport) throws IOException
    {
        IDataTable table = load(aTransport);
        for (long row : rowsOf(ROW_SPACES_NUMBER))
        {
            for (int c = INT; c <= FLT; c++)
            {
                assertEquals(MissingValue.MIS_ERROR, table.getValue(row, c),
                        COLUMNS[c][0] + ", row " + row);
            }
        }
    }


    /**
     * <i>Pin</i> (CX-D48 O6, kept for a number-typed column): the text {@code "NaN"} or
     * {@code "Inf"} where a JSON number is expected is a string in a number's place.
     */
    @ParameterizedTest
    @EnumSource(Transport.class)
    void theTextNanOrInfInANumberTypedColumnIsAnError(Transport aTransport) throws IOException
    {
        IDataTable table = load(aTransport);
        for (int blockRow : new int[]
        {
                ROW_NAN_TEXT, ROW_INF_TEXT
        })
        {
            for (long row : rowsOf(blockRow))
            {
                for (int c = INT; c <= FLT; c++)
                {
                    assertEquals(MissingValue.MIS_ERROR, table.getValue(row, c),
                            COLUMNS[c][0] + ", row " + row);
                }
            }
        }
        for (long row : rowsOf(ROW_INF_TEXT))
        {
            assertEquals("Inf", table.getValue(row, STR), "in a character column Inf is text");
        }
    }


    /**
     * IF-R10 (owner ruling IF-D7): a decimal column's string that spells a missing kind reads as
     * that kind, in both shapes of a decimal column; a string that overflows a double, a near-token
     * and a lower-case sentinel stay {@code MIS_ERROR}.
     */
    @ParameterizedTest
    @EnumSource(Transport.class)
    void aDecimalStringSpellingAMissingKindReadsAsThatKind(Transport aTransport) throws IOException
    {
        IDataTable table = load(aTransport);
        assertEquals(BLOCK.length - ROW_NAN_TEXT, DECIMAL_KINDS.length,
                "every row from the NaN text on is expected");
        for (Object[] expected : DECIMAL_KINDS)
        {
            int blockRow = (Integer) expected[0];
            for (long row : rowsOf(blockRow))
            {
                assertSame(expected[1], table.getValue(row, DEC),
                        "targetDataType=decimal, block row " + blockRow + ", row " + row);
                assertSame(expected[2], table.getValue(row, DECL),
                        "decimal without targetDataType, block row " + blockRow + ", row " + row);
            }
        }
    }


    @ParameterizedTest
    @EnumSource(Transport.class)
    void emptyStringInACharacterColumnStaysAnEmptyString(Transport aTransport) throws IOException
    {
        IDataTable table = load(aTransport);
        for (long row : rowsOf(ROW_EMPTY))
        {
            assertEquals("", table.getValue(row, STR), "row " + row);
        }
        for (long row : rowsOf(ROW_NULL))
        {
            assertEquals(MissingValue.MIS, table.getValue(row, STR), "row " + row);
        }
    }

}
