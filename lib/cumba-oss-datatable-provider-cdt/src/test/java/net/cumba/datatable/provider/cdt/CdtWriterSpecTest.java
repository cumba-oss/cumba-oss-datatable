package net.cumba.datatable.provider.cdt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import net.cumba.datatable.DataTableColumnMeta;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.impl.CachedDataTableColumn;
import net.cumba.datatable.impl.ColumnCachedDataTable;
import net.cumba.datatable.values.DataValueType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Byte-level tests of {@link CdtWriter} against the format spec in this module's README. Per the
 * campaign's oracle rule, none of these compare the writer's output to what {@link CdtParser} would
 * read back - CDT is this product's own format, so "our reader agrees with our writer" would only
 * prove the two halves agree with each other, not that either is right. Every assertion here checks
 * literal output text against the grammar and quoting rules the README documents.
 */
class CdtWriterSpecTest
{

    // ---- helpers --------------------------------------------------------------------------

    private static IDataTable oneColumnTable(String aTableName, DataTableColumnMeta aColumn,
            Object aValue)
    {
        DataTableMeta md = DataTableMeta.builder().name(aTableName).rowCount(1).totalRowCount(1)
                .setColumns(aColumn).build();
        CachedDataTableColumn col = new CachedDataTableColumn(0,
                aColumn.getType() != null ? aColumn.getType() : DataValueType.STRING);
        col.addElement(aValue);
        col.complete();
        return new ColumnCachedDataTable(md, col);
    }


    private static DataTableColumnMeta charColumn(String aColName)
    {
        return DataTableColumnMeta.builder().index(0).name(aColName).type(DataValueType.STRING)
                .build();
    }


    private static IDataTable oneCharColumnTable(String aTableName, String aColName, String aValue)
    {
        return oneColumnTable(aTableName, charColumn(aColName), aValue);
    }


    /**
     * The single data row line (no trailing newline) of a one-row, one-column {@code .cdt} block.
     */
    private static String dataLineOf(String aCdtText)
    {
        String[] lines = aCdtText.split("\n", -1);
        // dataset line, col line, opening fence, DATA ROW, closing fence, ...
        return lines[3];
    }


    /** The single {@code col ...} declaration line for the column at the given index. */
    private static String colLineOf(String aCdtText, int aColIndex)
    {
        String[] lines = aCdtText.split("\n", -1);
        return lines[1 + aColIndex];
    }

    // ---- quoteFieldIfNeeded (data field quoting) -------------------------------------------


    @Test
    void plainDataValueIsNotQuoted()
    {
        String text = CdtWriter.toString(oneCharColumnTable("T", "X", "plain"));
        assertEquals("plain", dataLineOf(text));
    }


    @Test
    void dataValueStartingWithHashIsQuoted()
    {
        String text = CdtWriter.toString(oneCharColumnTable("T", "X", "#001"));
        assertEquals("\"#001\"", dataLineOf(text));
    }


    @Test
    void dataValueStartingWithPipeIsQuoted()
    {
        String text = CdtWriter.toString(oneCharColumnTable("T", "X", "|pipe-prefix"));
        assertEquals("\"|pipe-prefix\"", dataLineOf(text));
    }


    @Test
    void dataValueStartingWithWhitespaceIsQuoted()
    {
        String text = CdtWriter.toString(oneCharColumnTable("T", "X", " leading"));
        assertEquals("\" leading\"", dataLineOf(text));
    }


    @Test
    void dataValueContainingEmbeddedPipeIsQuoted()
    {
        String text = CdtWriter.toString(oneCharColumnTable("T", "X", "mid|pipe"));
        assertEquals("\"mid|pipe\"", dataLineOf(text));
    }


    @Test
    void dataValueContainingQuoteIsQuotedAndEscaped()
    {
        String text = CdtWriter.toString(oneCharColumnTable("T", "X", "has\"quote"));
        assertEquals("\"has\\\"quote\"", dataLineOf(text));
    }


    @Test
    void dataValueContainingBackslashIsQuotedAndEscaped()
    {
        String text = CdtWriter.toString(oneCharColumnTable("T", "X", "back\\slash"));
        assertEquals("\"back\\\\slash\"", dataLineOf(text));
    }


    /** A literal single-dot value must be quoted so it is not mistaken for the missing sentinel. */
    @Test
    void literalDotCharValueIsQuoted()
    {
        String text = CdtWriter.toString(oneCharColumnTable("T", "X", "."));
        assertEquals("\".\"", dataLineOf(text));
    }


    /**
     * F-prov-cdt-03: a single-column value that is itself a fence line (three or more dashes and
     * nothing else) must be quoted - unquoted, it is byte-identical to the line that closes the
     * data block, and {@link CdtFence#matches} would treat it as the closer on read.
     */
    @Test
    void singleColumnFenceLookalikeValueIsQuoted()
    {
        assertEquals("\"---\"",
                dataLineOf(CdtWriter.toString(oneCharColumnTable("T", "X", "---"))));
        assertEquals("\"-----\"",
                dataLineOf(CdtWriter.toString(oneCharColumnTable("T", "X", "-----"))));
        // Two dashes is not a fence (README: minimum length three) - no reason to quote it.
        assertEquals("--", dataLineOf(CdtWriter.toString(oneCharColumnTable("T", "X", "--"))));
    }


    /**
     * F-prov-cdt-02: a single-column table's row whose one field renders empty must not be written
     * as a bare blank line - {@link CdtParser} skips blank lines everywhere, so it would silently
     * disappear on read. (Not exercised by reading it back here - per the oracle rule, this asserts
     * the writer's own literal output line, which is what the marker's whole purpose is about: not
     * being an empty line.)
     *
     * <p>
     * ⚠ Changed 2026-09-17: the marker used to be the {@code .} row sentinel, and can no longer be.
     * {@code .} now means {@link net.cumba.datatable.values.MissingValue#MIS} in every column type,
     * so writing it for an EMPTY STRING char cell would turn {@code ""} into missing on read. The
     * quoted empty field says "one field, empty" and claims nothing about missingness.
     * </p>
     */
    @Test
    void singleColumnEmptyCharRowIsWrittenAsQuotedEmptyNotBlankLine()
    {
        String text = CdtWriter.toString(oneCharColumnTable("T", "X", ""));
        assertEquals("\"\"", dataLineOf(text));
    }


    /**
     * The other half of the pair: a single-column row holding a genuine missing value is written as
     * its bare sentinel - which is already a non-blank line, so it needs no marker of its own, and
     * must NOT be quoted (quoting is exactly how it would read back as a literal dot).
     */
    @Test
    void singleColumnMissingCharRowIsWrittenAsTheBareSentinel()
    {
        assertEquals(".", dataLineOf(CdtWriter.toString(oneColumnTable("T", charColumn("X"),
                net.cumba.datatable.values.MissingValue.MIS))));
        assertEquals(".A", dataLineOf(CdtWriter.toString(oneColumnTable("T", charColumn("X"),
                net.cumba.datatable.values.MissingValue.MIS_A))));
    }


    /**
     * A literal value shaped like a SPECIAL missing must be quoted too, for the same reason a
     * literal {@code .} is - {@link #literalDotCharValueIsQuoted}.
     */
    @Test
    void literalSpecialMissingShapedCharValueIsQuoted()
    {
        assertEquals("\"._\"", dataLineOf(CdtWriter.toString(oneCharColumnTable("T", "X", "._"))));
        assertEquals("\".A\"", dataLineOf(CdtWriter.toString(oneCharColumnTable("T", "X", ".A"))));
        // .a is not a SAS form, so it is ordinary data and needs no quoting.
        assertEquals(".a", dataLineOf(CdtWriter.toString(oneCharColumnTable("T", "X", ".a"))));
    }


    /**
     * LOW-A (PLAN-corej-landing-engine-gaps fold 3): a CHAR cell holding ANY line break the parser
     * splits on ({@code \R}: CR, LF, VT, FF, NEL, LS, PS) is refused, not only CR / LF — written
     * raw, a single-column cell {@code "A\u2028B"} read back as TWO rows (silently) and a
     * multi-column one as a parse error. The refusal names the code point. Red-first: no refusal
     * for LS / NEL before the fold.
     */
    @Test
    void aCellHoldingAnyLineBreakIsRefused()
    {
        for (String cell : new String[]
        {
                "A\u2028B", "A\u0085B", "A\u000BB", "A\fB", "A\nB", "A\r\nB"
        })
        {
            IllegalStateException ex = assertThrows(IllegalStateException.class,
                    () -> CdtWriter.toString(oneColumnTable("T", charColumn("X"), cell)),
                    "[" + cell + "]");
            String message = String
                    .valueOf(ex.getCause() == null ? null : ex.getCause().getMessage());
            assertTrue(message.contains("line break (U+")
                    && message.contains(
                            String.format(java.util.Locale.ROOT, "%04X", (int) cell.charAt(1)))
                    && message.contains("column X"), message);
        }
        assertEquals("A B",
                dataLineOf(CdtWriter.toString(oneColumnTable("T", charColumn("X"), "A B"))),
                "a plain space is an ordinary cell");
    }

    // ---- quoteIfNeeded (header attribute quoting) ------------------------------------------


    @Test
    void headerAttributeValueWithSpaceIsQuoted(@TempDir Path tmp) throws IOException
    {
        CdtDataset ds = CdtParser.parseFirst("""
                dataset ADSL class=ADSL standard="SDTMIG 3.4"
                col USUBJID type=Char
                ---
                S1
                ---
                """, "t");
        IDataTable t = CdtTableBuilder.build(ds, java.net.URI.create("test:t"));
        String text = CdtWriter.toString(t);
        assertTrue(text.contains("standard=\"SDTMIG 3.4\""), text);
    }


    @Test
    void emptyHeaderAttributeValueIsQuotedAsEmptyQuotes()
    {
        CdtDataset ds = CdtParser.parseFirst("""
                dataset DM emptyattr=""
                col X type=Char
                ---
                v
                ---
                """, "t");
        IDataTable t = CdtTableBuilder.build(ds, java.net.URI.create("test:t"));
        String text = CdtWriter.toString(t);
        assertTrue(text.contains(" emptyattr=\"\""), text);
    }

    // ---- writeDatasetHeader: label fallback, class, generic-attr filtering ----------------


    @Test
    void datasetLabelIsOmittedWhenMetaHasNoLabelAtAll()
    {
        // Built directly (not through CdtTableBuilder, which would already fall back the label
        // to the name) so meta.getLabel() is genuinely null - exercises the aLabel == null arm.
        DataTableColumnMeta cm = DataTableColumnMeta.builder().index(0).name("X")
                .type(DataValueType.STRING).build();
        IDataTable t = oneColumnTable("NOLABEL", cm, "v");
        assertEquals(null, t.getMetaData().getLabel());
        String text = CdtWriter.toString(t);
        assertFalse(text.contains(" label="), text);
    }


    @Test
    void datasetLabelIsOmittedWhenItEqualsTheName()
    {
        // No explicit label declared: CdtTableBuilder.buildMeta falls the label back to the name,
        // so the writer must not re-emit a redundant "label=DM" that equals the dataset name.
        CdtDataset ds = CdtParser.parseFirst("""
                dataset DM
                col X type=Char
                ---
                v
                ---
                """, "t");
        IDataTable t = CdtTableBuilder.build(ds, java.net.URI.create("test:t"));
        assertEquals("DM", t.getMetaData().getLabel());
        String text = CdtWriter.toString(t);
        assertFalse(text.contains(" label="), text);
    }


    /**
     * G-208: a dataset whose metadata label is blank is written {@code label=""}. Left out, the
     * loader would default the label to the dataset name (it defaults only an ABSENT label), so the
     * export would change the table's label. A whitespace-only label has no spelling of its own
     * (the parser strips trailing whitespace from a token), so it is written as the empty label it
     * reads back as.
     */
    @Test
    void aBlankDatasetLabelIsWrittenAsEmptyQuotes()
    {
        for (String blank : new String[]
        {
                "", "  "
        })
        {
            String text = CdtWriter.toString(labelledTable(blank));
            assertEquals("dataset LB label=\"\"", text.split("\n", -1)[0],
                    "blank [" + blank + "]:\n" + text);
            // the fidelity claim the spelling exists for: the re-import keeps the empty label
            // instead of defaulting it to the name
            IDataTable back = CdtTableBuilder.build(CdtParser.parseFirst(text, "t"),
                    java.net.URI.create("test:t"));
            assertEquals("", back.getMetaData().getLabel(), text);
        }
    }


    /**
     * G-208: {@code writeDataset}'s {@code aDatasetLabel} override keeps "blank = no override" —
     * only the metadata label's blankness is preserved. A blank override over a real label writes
     * the real label; a blank override over a blank metadata label writes {@code label=""}.
     */
    @Test
    void aBlankDatasetLabelOverrideIsNoOverride() throws IOException
    {
        for (String metaLabel : new String[]
        {
                "Laboratory", ""
        })
        {
            IDataTable t = labelledTable(metaLabel);
            String expected = metaLabel.isEmpty() ? "dataset LB label=\"\""
                    : "dataset LB label=" + metaLabel;
            for (String override : new String[]
            {
                    "", " "
            })
            {
                StringBuilder sb = new StringBuilder();
                CdtWriter.writeDataset(t, null, override, null, sb);
                assertEquals(expected, sb.toString().split("\n", -1)[0],
                        "override [" + override + "] over [" + metaLabel + "]:\n" + sb);
            }
            StringBuilder sb = new StringBuilder();
            CdtWriter.writeDataset(t, null, "Override", null, sb);
            assertEquals("dataset LB label=Override", sb.toString().split("\n", -1)[0],
                    "a non-blank override still wins:\n" + sb);
        }
    }


    /**
     * Terminal review R-DT L1 (PLAN-corej-landing-engine-gaps fold 1) and LOW-2 (fold 2): a label
     * made only of line breaks is {@code isBlank()}, but it is not the empty label — it is text the
     * parser cannot read back (it splits the file on {@code \R}: CR, LF, VT, FF, NEL, LS, PS), so
     * it meets {@code quoteIfNeeded}'s refusal instead of being written {@code label=""}; a label
     * of plain spaces still writes {@code label=""}. Red-first: before fold 1 {@code "\n"} was
     * written {@code label=""}; before fold 2 {@code "\u2028"} / {@code "\f"} (blank to Java) still
     * were, and {@code "\u0085"} (NEL — not blank to Java, not CR / LF) was written raw and
     * unquoted after {@code label=}.
     */
    @Test
    void aLineBreakOnlyLabelIsRefusedNotWrittenEmpty()
    {
        for (String breaks : new String[]
        {
                "\n", "\r\n", "\u0085", "\u2028", "\f"
        })
        {
            IllegalStateException ex = assertThrows(IllegalStateException.class,
                    () -> CdtWriter.toString(labelledTable(breaks)), "[" + breaks + "]");
            assertTrue(
                    ex.getCause() instanceof IOException
                            && ex.getCause().getMessage().contains("line break"),
                    String.valueOf(ex.getCause()));
        }
        assertEquals("dataset LB label=\"\"",
                CdtWriter.toString(labelledTable(" ")).split("\n", -1)[0],
                "a space-only label is the empty label");
    }


    /**
     * LOW-2 (fold 2): {@code quoteIfNeeded} refuses EVERY line break the parser splits on, not CR /
     * LF only — {@code "A\u0085B"} used to be written raw and unquoted (NEL is no whitespace to
     * Java), {@code "A\u2028B"} quoted; either way a header the parser reads as two lines.
     * Red-first: no refusal for NEL before the fold.
     */
    @Test
    void aHeaderAttributeHoldingAnyLineBreakIsRefused()
    {
        for (String label : new String[]
        {
                "A\nB", "A\u0085B", "A\u2028B", "A\u000BB"
        })
        {
            IllegalStateException ex = assertThrows(IllegalStateException.class,
                    () -> CdtWriter.toString(labelledTable(label)), "[" + label + "]");
            assertTrue(
                    ex.getCause() instanceof IOException
                            && ex.getCause().getMessage().contains("line break"),
                    String.valueOf(ex.getCause()));
        }
        assertTrue(CdtWriter.toString(labelledTable("A B")).startsWith("dataset LB label=\"A B\""),
                "a plain space only needs quotes");
    }


    /** A one-column, one-row table {@code LB} whose metadata carries the given label. */
    private static IDataTable labelledTable(String aLabel)
    {
        DataTableMeta md = DataTableMeta.builder().name("LB").label(aLabel).rowCount(1)
                .totalRowCount(1).setColumns(charColumn("X")).build();
        CachedDataTableColumn col = new CachedDataTableColumn(0, DataValueType.STRING);
        col.addElement("v");
        col.complete();
        return new ColumnCachedDataTable(md, col);
    }


    /**
     * G-208: a column whose label is blank is written {@code label=""} and re-imports as
     * {@code ""}, not as the column name; the absent-label and label-equals-name arms keep writing
     * nothing (the loader's default reproduces both).
     */
    @Test
    void aBlankColumnLabelIsWrittenAsEmptyQuotesAndReimportsEmpty()
    {
        for (String blank : new String[]
        {
                "", "   "
        })
        {
            DataTableColumnMeta cm = DataTableColumnMeta.builder().index(0).name("LBORRES")
                    .label(blank).type(DataValueType.STRING).build();
            String text = CdtWriter.toString(oneColumnTable("LB", cm, "v"));
            assertEquals("col LBORRES type=Char label=\"\"", colLineOf(text, 0),
                    "blank [" + blank + "]:\n" + text);
            IDataTable back = CdtTableBuilder.build(CdtParser.parseFirst(text, "t"),
                    java.net.URI.create("test:t"));
            assertEquals("", back.getMetaData().getColumn(0).getLabel(), text);
        }

        // the controls: no label and a label equal to the name write no label token; a real
        // label is written
        String unset = CdtWriter.toString(oneColumnTable("LB", charColumn("LBORRES"), "v"));
        assertEquals("col LBORRES type=Char", colLineOf(unset, 0), unset);
        DataTableColumnMeta named = DataTableColumnMeta.builder().index(0).name("LBORRES")
                .label("LBORRES").type(DataValueType.STRING).build();
        String same = CdtWriter.toString(oneColumnTable("LB", named, "v"));
        assertEquals("col LBORRES type=Char", colLineOf(same, 0), same);
        DataTableColumnMeta real = DataTableColumnMeta.builder().index(0).name("LBORRES")
                .label("Result").type(DataValueType.STRING).build();
        String labelled = CdtWriter.toString(oneColumnTable("LB", real, "v"));
        assertEquals("col LBORRES type=Char label=Result", colLineOf(labelled, 0), labelled);
    }


    /**
     * Exercises the whole generic dataset-attribute filter in one pass: {@code class} is emitted
     * once via its own dedicated path (not doubled through the generic loop), a plain lowercase key
     * is emitted, and {@code dataset_class} / a dotted (column-qualified) key / an uppercase
     * (presentation) key are all suppressed.
     */
    @Test
    void datasetHeaderEmitsClassOnceAndFiltersReservedDottedAndUppercaseKeys()
    {
        CdtDataset ds = CdtParser.parseFirst(
                """
                        dataset ADSL class=ADSL standard="SDTMIG 3.4" dataset_class=ADSL col.attr=x SITEID=01 .leading=y
                        col A type=Char
                        ---
                        x
                        ---
                        """,
                "t");
        IDataTable t = CdtTableBuilder.build(ds, java.net.URI.create("test:t"));
        String text = CdtWriter.toString(t);
        String headerLine = text.split("\n", -1)[0];

        assertEquals(1, headerLine.split("class=ADSL", -1).length - 1,
                "class=ADSL must appear exactly once: " + headerLine);
        assertTrue(headerLine.contains("standard=\"SDTMIG 3.4\""), headerLine);
        assertFalse(headerLine.contains("dataset_class="), headerLine);
        assertFalse(headerLine.contains("col.attr="), headerLine);
        assertFalse(headerLine.contains("SITEID="), headerLine);
        // The dot can be the very first character of the key (index 0) - boundary case for the
        // "key.indexOf('.') >= 0" check.
        assertFalse(headerLine.contains(".leading="), headerLine);
    }


    /**
     * ⭐⭐ Q31: a hand-authored camelCase attribute must survive write-back. Before the fix
     * {@code hasUpperCase} dropped any key containing a capital anywhere, so
     * {@code dataset DM studyOID=CDISC01} lost {@code studyOID} silently — against the README's
     * "any other key=value pair is stored on the dataset for round-trip".
     *
     * <p>
     * The Dataset-JSON document identifiers are the same shape and were lost the same way, which is
     * why they are pinned here together rather than as one example: they are real data a loader
     * puts on the table, not decoration.
     * </p>
     */
    @Test
    void camelCaseAttributesRoundTripThroughTheWriter()
    {
        CdtDataset ds = CdtParser.parseFirst("""
                dataset DM studyOID=CDISC01 fileOID=F1 itemGroupOID=IG.DM datasetJSONVersion=1.1
                col A type=Char
                ---
                x
                ---
                """, "t");
        IDataTable t = CdtTableBuilder.build(ds, java.net.URI.create("test:t"));
        String headerLine = CdtWriter.toString(t).split("\n", -1)[0];

        assertTrue(headerLine.contains("studyOID=CDISC01"), headerLine);
        assertTrue(headerLine.contains("fileOID=F1"), headerLine);
        assertTrue(headerLine.contains("itemGroupOID=IG.DM"), headerLine);
        assertTrue(headerLine.contains("datasetJSONVersion=1.1"), headerLine);
    }


    /**
     * The other half of Q31's rule, and the reason it is a FIRST-character test rather than no test
     * at all: the presentation keys the SAS and Dataset-JSON loaders put on a dataset are still
     * suppressed, so the fix did not trade a silent data loss for a 10x file.
     *
     * <p>
     * {@code StudyOID} was the residual hole of the capitalisation rule: a hand-authored PascalCase
     * key is indistinguishable from {@code Comment}. Owner ruling Q31 ⓑ (2026-10-12) closed it with
     * an identifier allowlist, so it now survives while the presentation keys beside it stay
     * dropped (see {@code CdtWriterIdentifierAllowlistTest}).
     * </p>
     */
    @Test
    void presentationKeysAreStillSuppressedAndAListedIdentifierIsNot()
    {
        CdtDataset ds = CdtParser.parseFirst("""
                dataset DM Comment=c Standard=SDTM Purpose=Tabulation SASDatasetName=DM StudyOID=S1
                col A type=Char
                ---
                x
                ---
                """, "t");
        IDataTable t = CdtTableBuilder.build(ds, java.net.URI.create("test:t"));
        String headerLine = CdtWriter.toString(t).split("\n", -1)[0];

        assertFalse(headerLine.contains("Comment="), headerLine);
        assertFalse(headerLine.contains("Standard="), headerLine);
        assertFalse(headerLine.contains("Purpose="), headerLine);
        assertFalse(headerLine.contains("SASDatasetName="), headerLine);
        assertTrue(headerLine.contains("StudyOID=S1"),
                headerLine + " -- Q31 ⓑ: a listed identifier survives in any capitalisation");
    }


    /**
     * The positive case the other {@code label} tests don't cover: a label that is both non-blank
     * AND distinct from the name must actually be emitted. Together with the absent, equals-name
     * and blank (G-208) arms above they pin every arm of the header's label guard.
     */
    @Test
    void datasetLabelIsEmittedWhenPresentAndDistinctFromName()
    {
        CdtDataset ds = CdtParser.parseFirst("""
                dataset DM label=Demographics
                col X type=Char
                ---
                v
                ---
                """, "t");
        IDataTable t = CdtTableBuilder.build(ds, java.net.URI.create("test:t"));
        String text = CdtWriter.toString(t);
        assertTrue(text.split("\n", -1)[0].contains(" label=Demographics"), text);
    }

    // ---- safeIdent -------------------------------------------------------------------------


    @Test
    void safeIdentMapsEmptyOrNullNameToUnderscore()
    {
        DataTableColumnMeta cm = DataTableColumnMeta.builder().index(0).name("")
                .type(DataValueType.STRING).build();
        IDataTable t = oneColumnTable("T", cm, "v");
        assertTrue(colLineOf(CdtWriter.toString(t), 0).startsWith("col _"),
                colLineOf(CdtWriter.toString(t), 0));
    }

    // ---- renderNumber: non-Double Number -----------------------------------------------


    /**
     * A {@code Long} value populated into a Num (DOUBLE) column still renders as a plain integer,
     * not a fraction.
     *
     * <p>
     * This does NOT reach {@code renderNumber}'s "{@code instanceof Number} but not {@code Double}"
     * arm, or any of the generic {@code aValue.toString()} fallbacks in {@code renderNumber}/{@code
     * renderDate}/{@code renderTime}/{@code renderDateTime} - verified by inspection and by this
     * very test: {@code CachedDataTableColumn}'s {@code DataBufferDouble} normalises every stored
     * element to a primitive {@code double}, so {@code getValue()} always hands the writer back a
     * boxed {@code Double}, never the original {@code Long} (or a {@code String}, which
     * {@code DataBufferDouble} rejects outright at {@code addElement} time). Those fallback
     * branches are reachable only through a caller-supplied {@link IDataTable} implemented from
     * scratch, bypassing this module's storage layer entirely - the same shape of cost as the
     * {@code extractRaw}/{@code IDataValue} gap below. DEFERRED for that reason.
     * </p>
     */
    @Test
    void renderNumberOfALongValueRendersAsPlainInteger()
    {
        DataTableColumnMeta numCol = DataTableColumnMeta.builder().index(0).name("N")
                .type(DataValueType.DOUBLE).build();
        IDataTable t = oneColumnTable("T", numCol, 42L);
        assertEquals("42", dataLineOf(CdtWriter.toString(t)));
    }

    // ---- renderNumber: NaN -----------------------------------------------------------------


    /** A DOUBLE column {@code A} beside a STRING column {@code B}, one row. */
    private static DataTableMeta numberAndCharMeta()
    {
        return DataTableMeta.builder().name("N").label("N").rowCount(1).totalRowCount(1).setColumns(
                DataTableColumnMeta.builder().index(0).name("A").type(DataValueType.DOUBLE).build(),
                charColumnAt(1, "B")).build();
    }


    /** The single data row line of a one-row, two-column {@code .cdt} block. */
    private static String twoColumnDataLineOf(String aCdtText)
    {
        String[] lines = aCdtText.split("\n", -1);
        // dataset line, two col lines, opening fence, DATA ROW, closing fence, ...
        return lines[4];
    }


    private static DataTableColumnMeta charColumnAt(int aIndex, String aColName)
    {
        return DataTableColumnMeta.builder().index(aIndex).name(aColName).type(DataValueType.STRING)
                .build();
    }


    /**
     * ⭐ A bare NaN stored into a DOUBLE column IS {@code MIS} (owner ruling E5, <i>"NaN should get
     * mis"</i>, normalised at store time by ruling N2 (b) of PLAN-bare-nan-is-mis), so the writer
     * renders {@code MIS}'s {@code "."}. Until that ruling the column held the raw NaN and the
     * field was written empty; both spellings read back as {@code MIS} in a numeric column.
     */
    @Test
    void aBareNaNCellRendersAsMis()
    {
        CachedDataTableColumn a = new CachedDataTableColumn(0, DataValueType.DOUBLE);
        a.addElement(Double.NaN);
        a.complete();
        CachedDataTableColumn b = new CachedDataTableColumn(1, DataValueType.STRING);
        b.addElement("ok");
        b.complete();
        IDataTable t = new ColumnCachedDataTable(numberAndCharMeta(), a, b);
        assertEquals(". | ok", twoColumnDataLineOf(CdtWriter.toString(t)));
    }


    /**
     * The writer's own NaN arm, reached only by a table that is not buffer-backed and hands a raw
     * NaN out of {@code getValue}: the field is written empty, which reads back as {@code MIS} in a
     * numeric column (the same value as the buffer-backed {@code "."} above).
     */
    @Test
    void aRawNaNFromANonBufferTableRendersEmpty()
    {
        DataTableMeta meta = numberAndCharMeta();
        IDataTable t = new IDataTable()
        {

            @Override
            public DataTableMeta getMetaData()
            {
                return meta;
            }


            @Override
            public long getRowCount()
            {
                return 1;
            }


            @Override
            public Object getValue(long aRow, int aColumn)
            {
                if (aColumn == 0)
                {
                    return Double.NaN;
                }
                return "ok";
            }
        };
        // First field empty, then " | ok".
        assertEquals(" | ok", twoColumnDataLineOf(CdtWriter.toString(t)));
    }

    // ---- writeColumns: type / length / format / nativeType / generic metadata -------------


    @Test
    void columnTypeAttrOmittedWhenColumnTypeIsNull()
    {
        DataTableColumnMeta cm = DataTableColumnMeta.builder().index(0).name("X").build();
        IDataTable t = oneColumnTable("T", cm, "v");
        String text = CdtWriter.toString(t);
        assertFalse(colLineOf(text, 0).contains("type="), colLineOf(text, 0));
        // renderValue's aType == null arm renders via plain toString(), not one of the typed
        // kind-specific renderers.
        assertEquals("v", dataLineOf(text));
    }


    @Test
    void columnLengthOmittedWhenZeroEmittedWhenPositive()
    {
        // Column A's value is empty (missing) so reconcileLengths has nothing to widen: a
        // non-empty value would force its own length in, defeating the point of this test.
        CdtDataset ds = CdtParser.parseFirst("""
                dataset T
                col A type=Char
                col B type=Char length=5
                ---
                | y
                ---
                """, "t");
        IDataTable t = CdtTableBuilder.build(ds, java.net.URI.create("test:t"));
        String text = CdtWriter.toString(t);
        assertFalse(colLineOf(text, 0).contains("length="), colLineOf(text, 0));
        assertTrue(colLineOf(text, 1).contains("length=5"), colLineOf(text, 1));
    }


    @Test
    void columnFormatOmittedWhenAbsentEmittedWhenPresent()
    {
        CdtDataset ds = CdtParser.parseFirst("""
                dataset T
                col A type=Char
                col B type=Num format=BEST12.
                ---
                x | 5
                ---
                """, "t");
        IDataTable t = CdtTableBuilder.build(ds, java.net.URI.create("test:t"));
        String text = CdtWriter.toString(t);
        assertFalse(colLineOf(text, 0).contains("format="), colLineOf(text, 0));
        assertTrue(colLineOf(text, 1).contains("format=BEST12."), colLineOf(text, 1));
    }


    @Test
    void columnNativeTypeOmittedWhenAbsentOrRedundantEmittedWhenDistinct()
    {
        CdtDataset ds = CdtParser.parseFirst("""
                dataset T
                col A type=Char
                col B type=Char nativeType=Char
                col C type=Num nativeType=BEST
                ---
                x | y | 5
                ---
                """, "t");
        IDataTable t = CdtTableBuilder.build(ds, java.net.URI.create("test:t"));
        String text = CdtWriter.toString(t);
        assertFalse(colLineOf(text, 0).contains("nativeType="), colLineOf(text, 0));
        assertFalse(colLineOf(text, 1).contains("nativeType="),
                "nativeType equal to the kind token is redundant and must be suppressed: "
                        + colLineOf(text, 1));
        assertTrue(colLineOf(text, 2).contains("nativeType=BEST"), colLineOf(text, 2));
    }


    @Test
    void columnGenericMetadataIsEmittedAsKeyValueAttributes()
    {
        CdtDataset ds = CdtParser.parseFirst("""
                dataset T
                col A type=Char codelist=C66731 role=Covariate
                ---
                x
                ---
                """, "t");
        IDataTable t = CdtTableBuilder.build(ds, java.net.URI.create("test:t"));
        String text = CdtWriter.toString(t);
        assertTrue(colLineOf(text, 0).contains("codelist=C66731"), colLineOf(text, 0));
        assertTrue(colLineOf(text, 0).contains("role=Covariate"), colLineOf(text, 0));
    }

    // ---- classifyKind ------------------------------------------------------------------


    @Test
    void classifyKindTokensCoverEveryColumnType()
    {
        CdtDataset ds = CdtParser.parseFirst("""
                dataset T
                col A type=Char
                col B type=Num
                col C type=Date
                col D type=Time
                col E type=DateTime
                ---
                x | 1 | 2020-01-01 | 12:00:00 | 2020-01-01T12:00:00
                ---
                """, "t");
        IDataTable t = CdtTableBuilder.build(ds, java.net.URI.create("test:t"));
        String text = CdtWriter.toString(t);
        assertTrue(colLineOf(text, 0).contains("type=Char"), colLineOf(text, 0));
        assertTrue(colLineOf(text, 1).contains("type=Num"), colLineOf(text, 1));
        assertTrue(colLineOf(text, 2).contains("type=Date"), colLineOf(text, 2));
        assertTrue(colLineOf(text, 3).contains("type=Time"), colLineOf(text, 3));
        assertTrue(colLineOf(text, 4).contains("type=DateTime"), colLineOf(text, 4));
    }


    /**
     * A column type outside the CHAR/LONG/DOUBLE family (e.g. BOOLEAN, from a provider CdtWriter
     * did not originate) must still classify as CHAR, not fall through to the numeric branch. Not
     * reachable through this module's own parser (which only ever produces STRING or DOUBLE column
     * types) - CdtWriter is a general {@code IDataTable} serialiser reused outside this module (see
     * README: "the rule-test corpus uses it directly"), so an arbitrary caller's BOOLEAN column is
     * a real input, built directly here.
     */
    @Test
    void nonNumericNonStringColumnTypeClassifiesAsChar()
    {
        // ⛔ ADAPTED for this repository: the internal twin uses DataValueType.BOOLEAN here.
        // It cannot be used downstream, and the reason is the buffer design rather than this
        // writer -- DefaultDataBufferFactory maps BOOLEAN to DataBufferInt (int[], MIN_VALUE
        // missing), which rejects a non-numeric cell outright ("Invalid value: Y"), whereas the
        // internal factor-backed buffer accepts it. OTHER is equally non-numeric and
        // non-STRING, maps to DataBufferObject, and exercises exactly the classification arm
        // this test is about, so the claim under test is unchanged.
        DataTableColumnMeta cm = DataTableColumnMeta.builder().index(0).name("FLAG")
                .type(DataValueType.OTHER).build();
        IDataTable t = oneColumnTable("T", cm, "Y");
        String text = CdtWriter.toString(t);
        assertTrue(colLineOf(text, 0).contains("type=Char"), colLineOf(text, 0));
    }


    /**
     * The DATE-arm prefix chain is nine {@code startsWith} disjuncts long; the parser only ever
     * auto-derives the plain {@code DATE9.} default, so every other SAS date-format alias
     * (DDMMYY/MMDDYY/YYMMDD/E8601DA/IS8601DA/B8601DA/MONYY/WEEKDATE) went completely unexecuted.
     * These two pick the first and last alias in the chain, which between them execute (not
     * necessarily kill - see the module's pom notes) every disjunct at least once.
     */
    @Test
    void dateFormatAliasDdmmyyClassifiesAsDate()
    {
        CdtDataset ds = CdtParser.parseFirst("""
                dataset T
                col D type=Date format=DDMMYY10.
                ---
                2020-01-15
                ---
                """, "t");
        IDataTable t = CdtTableBuilder.build(ds, java.net.URI.create("test:t"));
        String text = CdtWriter.toString(t);
        assertTrue(colLineOf(text, 0).contains("type=Date"), colLineOf(text, 0));
    }


    @Test
    void dateFormatAliasWeekdateClassifiesAsDate()
    {
        CdtDataset ds = CdtParser.parseFirst("""
                dataset T
                col D type=Date format=WEEKDATE9.
                ---
                2020-01-15
                ---
                """, "t");
        IDataTable t = CdtTableBuilder.build(ds, java.net.URI.create("test:t"));
        String text = CdtWriter.toString(t);
        assertTrue(colLineOf(text, 0).contains("type=Date"), colLineOf(text, 0));
    }

    // ---- renderNumber / renderTime boundary completions ------------------------------------


    @Test
    void integralDoubleAtNegativeTwoPow63IsNotSaturated()
    {
        // -2^63 IS exactly representable as a long (Long.MIN_VALUE) - must take the long path.
        // 0x1p63 is the hex spelling of 2^63; the decimal one is the same double but trips
        // [FloatingPointLiteralPrecision], which reads the shortest round-trip form.
        String text = CdtWriter.toString(oneColumnTable("T",
                DataTableColumnMeta.builder().index(0).name("N").type(DataValueType.DOUBLE).build(),
                -0x1p63));
        assertEquals("-9223372036854775808", dataLineOf(text));
    }


    @Test
    void integralDoubleJustBelowNegativeTwoPow63IsNotSaturated()
    {
        double justBelow = -9.223372036854778E18; // < -2^63, not representable as a long
        String text = CdtWriter.toString(oneColumnTable("T",
                DataTableColumnMeta.builder().index(0).name("N").type(DataValueType.DOUBLE).build(),
                justBelow));
        assertFalse(dataLineOf(text).contains("9223372036854775808"), dataLineOf(text));
        assertEquals(Double.toString(justBelow), dataLineOf(text));
    }


    /**
     * F-prov-cdt-05: a DATE value so far outside the representable range that
     * {@code LocalDate.plusDays} itself cannot compute it must fail with a descriptive
     * {@link IOException} - the deliberate export-validation failure this class already uses for
     * TIME (F-prov-04) and control characters - not an unchecked
     * {@link java.time.DateTimeException}.
     */
    @Test
    void extremeDateValueThrowsIOExceptionNotDateTimeException(@TempDir Path tmp) throws IOException
    {
        // Built directly, not through CdtParser: the text format's ISO date syntax cannot even
        // express a value this far out of range, so the only way to reach renderDate's overflow
        // path at all is a table constructed outside this module's own reader.
        DataTableColumnMeta cm = DataTableColumnMeta.builder().index(0).name("D")
                .type(DataValueType.DOUBLE).displayFormat("DATE9.").build();
        IDataTable t = oneColumnTable("T", cm, 1.0e18);
        Path out = tmp.resolve("d.cdt");
        IOException ex = assertThrows(IOException.class, () -> CdtWriter.write(t, out));
        assertTrue(ex.getMessage().contains("D"), ex.getMessage());
    }


    @Test
    void extremeDateTimeValueThrowsIOExceptionNotDateTimeException(@TempDir Path tmp)
        throws IOException
    {
        DataTableColumnMeta cm = DataTableColumnMeta.builder().index(0).name("DT")
                .type(DataValueType.DOUBLE).displayFormat("DATETIME20.").build();
        IDataTable t = oneColumnTable("T", cm, 1.0e18);
        Path out = tmp.resolve("dt.cdt");
        IOException ex = assertThrows(IOException.class, () -> CdtWriter.write(t, out));
        assertTrue(ex.getMessage().contains("DT"), ex.getMessage());
    }

    // ---- F-prov-cdt-06: CdtLibraryProvider.mapColumns must apply generic attrs too --------


    /**
     * A generic {@code col}-line attribute must be visible the same way regardless of whether the
     * file is opened as a single dataset ({@link CdtTableBuilder}) or as a library
     * ({@link net.cumba.datatable.provider.cdt.library.CdtLibraryProvider}) - both map the same
     * parsed {@link CdtDataset} and must agree. {@code displayFormat} is a typed-field route;
     * {@code role} has no typed field and must land in custom metadata.
     */
    @Test
    void libraryProviderColumnsCarryGenericAttrsLikeTheTableBuilderDoes(@TempDir Path tmp)
        throws IOException
    {
        Path file = write(tmp, "lib.cdt", """
                dataset T
                col AGE type=Num displayFormat=BEST8. role=Covariate
                ---
                5
                ---
                """);
        net.cumba.datatable.provider.cdt.library.CdtLibraryProvider p = new net.cumba.datatable.provider.cdt.library.CdtLibraryProvider();
        try (net.cumba.datatable.library.IDataTableLibrary lib = p.provide(file.toUri(),
                CdtProviderSupplier.FI_CDT,
                java.util.Map.<net.cumba.datatable.io.Property, String> of()))
        {
            net.cumba.datatable.library.ILibraryMember m = p.provideLibraryMembers(lib).findFirst()
                    .orElseThrow();
            DataTableColumnMeta col = p.provideLibraryMemberColumns(m).findFirst().orElseThrow();
            assertEquals("BEST8.", col.getDisplayFormat(), "displayFormat is a typed field");
            assertEquals("Covariate", col.getMetaData("role"),
                    "unrecognised keys land in metadata");
        }
    }


    /**
     * ⭐⭐ Q35/G4 — ONE test that kills the whole date-alias OR-chain, instead of nine fixtures.
     *
     * <p>
     * {@code classifyKind}'s DATE arm is {@code if (DATE || DDMMYY || MMDDYY || YYMMDD || E8601DA
     * || IS8601DA || B8601DA || MONYY || WEEKDATE)}. An input matching one alias SHORT-CIRCUITS, so
     * every later arm goes unevaluated — which is why one fixture per alias leaves the rest of the
     * chain untested and why six of these mutants survived. An <b>all-false</b> input is the only
     * input that evaluates EVERY arm, and negating any single arm then flips the whole disjunction
     * to true and returns {@code Date} instead of {@code Num}. So one test covers the entire chain,
     * and it gets stronger as arms are added rather than weaker.
     * </p>
     *
     * <p>
     * ⚠ <b>This is pitest-required and must not be "simplified" into a matching fixture.</b> Its
     * value is precisely that no alias matches. The same shape guards the DATETIME and TIME arms
     * above it — reaching the DATE arm at all requires failing both of those, so this input
     * exercises all three chains in one pass.
     * </p>
     */
    @Test
    void anOrdinaryNumericFormatMatchesNoDateAliasAndStaysNum()
    {
        for (String plainNumeric : java.util.List.of("BEST12.", "F8.2", "COMMA10.2", "PERCENT8.1",
                "Z5.", "DOLLAR9.2"))
        {
            DataTableColumnMeta cm = DataTableColumnMeta.builder().index(0).name("AVAL")
                    .type(DataValueType.DOUBLE).displayFormat(plainNumeric).build();
            String text = CdtWriter.toString(oneColumnTable("T", cm, 1.0));
            String colLine = text.split("\n", -1)[1];
            assertTrue(colLine.contains("type=Num"),
                    plainNumeric + " must classify as Num: " + colLine);
            assertFalse(colLine.contains("type=Date"),
                    plainNumeric + " must not be claimed by a date alias: " + colLine);
        }
    }


    /**
     * The counterpart to the all-false test above, and it pins a DIFFERENT property. The all-false
     * input kills the chain's mutants; it cannot notice an alias being <b>deleted</b> from the
     * chain, because no mutator removes a disjunct. This loop asserts each alias still classifies
     * as {@code Date} — one test over nine aliases, not nine near-identical fixtures.
     *
     * <p>
     * ⚠ {@code DATEAMPM} is deliberately absent: it starts with {@code DATE} but is a SAS
     * <em>datetime</em> format and is claimed by the arm above (F-prov-05). It is asserted here as
     * DateTime precisely because the prefix overlap is the trap.
     * </p>
     */
    @Test
    void everyDateAliasStillClassifiesAsDate()
    {
        for (String alias : java.util.List.of("DATE9.", "DDMMYY10.", "MMDDYY10.", "YYMMDD10.",
                "E8601DA10.", "IS8601DA10.", "B8601DA10.", "MONYY7.", "WEEKDATE29."))
        {
            DataTableColumnMeta cm = DataTableColumnMeta.builder().index(0).name("D")
                    .type(DataValueType.DOUBLE).displayFormat(alias).build();
            String colLine = CdtWriter.toString(oneColumnTable("T", cm, 0.0)).split("\n", -1)[1];
            assertTrue(colLine.contains("type=Date"), alias + " must stay a date: " + colLine);
        }
        DataTableColumnMeta ampm = DataTableColumnMeta.builder().index(0).name("D")
                .type(DataValueType.DOUBLE).displayFormat("DATEAMPM13.").build();
        String ampmLine = CdtWriter.toString(oneColumnTable("T", ampm, 0.0)).split("\n", -1)[1];
        assertTrue(ampmLine.contains("type=DateTime"),
                "DATEAMPM starts with DATE but is a datetime format: " + ampmLine);
    }


    private static Path write(Path aDir, String aName, String aContent) throws IOException
    {
        Path p = aDir.resolve(aName);
        Files.writeString(p, aContent, StandardCharsets.UTF_8);
        return p;
    }


    /**
     * SC11 at the upper boundary: a {@code TIME8.} column holding exactly one day (86400 seconds)
     * is one CDT's {@code Time} field cannot write, so the column is written {@code Num} and the
     * value survives whole. Until 2026-10-15 the export was refused with an {@link IOException}.
     */
    @Test
    void timeOfExactlyOneDayFallsBackToNumAtTheUpperBoundary(@TempDir Path tmp) throws IOException
    {
        DataTableColumnMeta cm = DataTableColumnMeta.builder().index(0).name("ELAPSED")
                .type(DataValueType.DOUBLE).displayFormat("TIME8.").build();
        IDataTable t = oneColumnTable("T", cm, 86400.0);
        Path out = tmp.resolve("t.cdt");
        CdtWriter.write(t, out);
        String text = Files.readString(out, StandardCharsets.UTF_8);
        assertTrue(colLineOf(text, 0).contains("type=Num"), colLineOf(text, 0));
        assertTrue(colLineOf(text, 0).contains("format=TIME8."), colLineOf(text, 0));
        assertEquals("86400", dataLineOf(text));
    }

    // ---- the shared classifier (PLAN-date-format-classifier-agreement C7) -------------------


    private static DataTableColumnMeta numericColumn(String aName, String aFormat)
    {
        return DataTableColumnMeta.builder().index(0).name(aName).type(DataValueType.DOUBLE)
                .displayFormat(aFormat).build();
    }


    /** The {@code type=} token of a one-column table holding {@code aValue}. */
    private static String kindTokenOf(DataTableColumnMeta aColumn, Object aValue)
    {
        String colLine = colLineOf(CdtWriter.toString(oneColumnTable("T", aColumn, aValue)), 0);
        return colLine.replaceAll(".* type=(\\S+).*", "$1");
    }


    /**
     * Must stay green: the common ADaM formats with in-range whole values keep their kind and their
     * rendered value text.
     */
    @Test
    void commonAdamFormatsKeepTheirKindAndText()
    {
        assertEquals("2017-03-14", dataLineOf(
                CdtWriter.toString(oneColumnTable("T", numericColumn("ADT", "DATE9."), 20892.0))));
        assertEquals("2017-03-14", dataLineOf(CdtWriter
                .toString(oneColumnTable("T", numericColumn("ADT", "E8601DA10."), 20892.0))));
        assertEquals("2017-03-14", dataLineOf(CdtWriter
                .toString(oneColumnTable("T", numericColumn("ADT", "YYMMDD10."), 20892.0))));
        assertEquals("2017-03-14T15:36:56", dataLineOf(CdtWriter.toString(
                oneColumnTable("T", numericColumn("ADTM", "DATETIME20."), 1805125016.0))));
        assertEquals("2017-03-14T15:36:56", dataLineOf(CdtWriter
                .toString(oneColumnTable("T", numericColumn("ADTM", "E8601DT19."), 1805125016.0))));
        assertEquals("10:10:10", dataLineOf(
                CdtWriter.toString(oneColumnTable("T", numericColumn("ATM", "TIME8."), 36610.0))));
        assertEquals("10:10:10", dataLineOf(CdtWriter
                .toString(oneColumnTable("T", numericColumn("ATM", "E8601TM8."), 36610.0))));
        assertEquals("Date", kindTokenOf(numericColumn("ADT", "DATE9."), 20892.0));
        assertEquals("DateTime", kindTokenOf(numericColumn("ADTM", "DATETIME20."), 1805125016.0));
        assertEquals("Time", kindTokenOf(numericColumn("ATM", "TIME8."), 36610.0));
    }


    /**
     * The kind follows the SAS 9.4 roster through the shared classifier (SC1–SC3, SC8, SC9, SC4):
     * {@code YEAR4.} and {@code MONNAME9.} write date values, {@code E8601TZ.} and {@code TOD8.}
     * time values; a user format named {@code DATEFMT.} declares nothing and stays {@code Num}.
     */
    @Test
    void rosterNamesClassifyByTheValueKindSasDocuments()
    {
        assertEquals("Date", kindTokenOf(numericColumn("YR", "YEAR4."), 20892.0));
        assertEquals("2017-03-14", dataLineOf(
                CdtWriter.toString(oneColumnTable("T", numericColumn("YR", "YEAR4."), 20892.0))));
        assertEquals("Date", kindTokenOf(numericColumn("MN", "MONNAME9."), 20892.0));
        assertEquals("DateTime", kindTokenOf(numericColumn("DTD", "DTDATE9."), 1805125016.0));
        assertEquals("Time", kindTokenOf(numericColumn("TZ", "E8601TZ."), 36610.0));
        assertEquals("Time", kindTokenOf(numericColumn("TD", "TOD8."), 36610.0));
        assertEquals("10:10:10", dataLineOf(
                CdtWriter.toString(oneColumnTable("T", numericColumn("TD", "TOD8."), 36610.0))));
        assertEquals("Num", kindTokenOf(numericColumn("UD", "DATEFMT."), 20892.0));
        assertEquals("Num", kindTokenOf(numericColumn("UD", "MYDATE8."), 20892.0));
        assertEquals("20892", dataLineOf(
                CdtWriter.toString(oneColumnTable("T", numericColumn("UD", "DATEFMT."), 20892.0))));
    }


    /**
     * SC10: a numeric column whose preserved Dataset-JSON {@code dataType} says {@code date} is a
     * date without any display format; the preserved type is read from the {@code dataType}
     * metadata only, never from a JDBC {@code nativeType}.
     */
    @Test
    void preservedDatasetJsonTypeClassifiesANumericColumnWithoutFormat()
    {
        DataTableColumnMeta preserved = DataTableColumnMeta.builder().index(0).name("ADT")
                .type(DataValueType.DOUBLE).addMetaData("dataType", "date").build();
        assertEquals("Date", kindTokenOf(preserved, 20892.0));
        assertEquals("2017-03-14",
                dataLineOf(CdtWriter.toString(oneColumnTable("T", preserved, 20892.0))));
        DataTableColumnMeta nativeOnly = DataTableColumnMeta.builder().index(0).name("ADT")
                .type(DataValueType.DOUBLE).nativeType("DATE").build();
        assertEquals("Num", kindTokenOf(nativeOnly, 20892.0));
    }


    /**
     * SC12 (pre-go fold #3): an R {@code Date} / {@code POSIXct} column counts from 1970, and CDT's
     * rendering is SAS-epoch, so both are written {@code Num} — rendering them as a date would
     * shift every value by 3653 days.
     */
    @Test
    void rDateAndTimestampColumnsStayNum()
    {
        assertEquals("Num", kindTokenOf(numericColumn("RD", "Rdate."), 17239.0));
        assertEquals("17239", dataLineOf(
                CdtWriter.toString(oneColumnTable("T", numericColumn("RD", "Rdate."), 17239.0))));
        assertEquals("Num",
                kindTokenOf(numericColumn("RT", "Rtimestamp[Europe/Berlin]"), 1489506216.0));
        assertEquals("Num", kindTokenOf(numericColumn("RT", "Rtimestamp"), 1489506216.0));
    }


    /**
     * SC11: a date, time or datetime column holding any value CDT cannot write exactly — a
     * fraction, or a time outside [0, 86400) — is written {@code Num} for the whole column, and
     * every value survives as its exact number. Until 2026-10-15 a fraction was silently truncated
     * ({@code longValue()}) and an out-of-day time refused the export.
     */
    @Test
    void temporalColumnHoldingAnUnrenderableValueFallsBackToNum() throws IOException
    {
        Object[][] cases =
        {
                {
                        "TIME8.", 36610.5
                },
                {
                        "TIME8.", 90000.0
                },
                {
                        "TIME8.", -5.0
                },
                {
                        "DATETIME20.", 1805125016.546
                },
                {
                        "TOD8.", 1805125016.546
                },
                {
                        "DATE9.", 20892.5
                },
                {
                        "DTDATE9.", 1805125016.546
                }
        };
        for (Object[] c : cases)
        {
            String format = (String) c[0];
            double value = (Double) c[1];
            DataTableColumnMeta cm = numericColumn("V", format);
            String text = CdtWriter.toString(oneColumnTable("T", cm, value));
            assertTrue(colLineOf(text, 0).contains("type=Num"),
                    format + " " + value + ": " + colLineOf(text, 0));
            assertTrue(colLineOf(text, 0).contains("format=" + format),
                    "the format is kept: " + colLineOf(text, 0));
            String expected = value == Math.floor(value) ? Long.toString((long) value)
                    : Double.toString(value);
            assertEquals(expected, dataLineOf(text), format + " " + value);
            IDataTable back = CdtTableBuilder.build(CdtParser.parseFirst(text, "t"),
                    java.net.URI.create("test:t"));
            assertEquals(value, ((Number) back.getValue(0, 0)).doubleValue(), 0.0,
                    format + " " + value + " survives the round trip exactly");
        }
    }


    /**
     * The fallback is decided per column over all its rows: one unrenderable value makes the whole
     * column {@code Num}, so the header and every row agree.
     */
    @Test
    void oneUnrenderableValueMakesTheWholeColumnNum()
    {
        DataTableColumnMeta cm = numericColumn("ATM", "TIME8.");
        DataTableMeta md = DataTableMeta.builder().name("T").rowCount(3).totalRowCount(3)
                .setColumns(cm).build();
        CachedDataTableColumn col = new CachedDataTableColumn(0, DataValueType.DOUBLE);
        col.addElement(36610.0);
        col.addElement(90000.0);
        col.addElement(1.0);
        col.complete();
        String text = CdtWriter.toString(new ColumnCachedDataTable(md, col));
        String[] lines = text.split("\n", -1);
        assertTrue(lines[1].contains("type=Num"), lines[1]);
        assertEquals("36610", lines[3]);
        assertEquals("90000", lines[4]);
        assertEquals("1", lines[5]);
    }


    /**
     * P0 premise of C7: a round trip keeps a non-default format token, so a {@code YEAR4.} column
     * written as a date comes back as {@code YEAR4.}, not as the parser's {@code DATE9.} default.
     */
    @Test
    void roundTripKeepsTheYearFormat()
    {
        String text = CdtWriter
                .toString(oneColumnTable("T", numericColumn("YR", "YEAR4."), 20892.0));
        assertTrue(colLineOf(text, 0).contains("type=Date"), colLineOf(text, 0));
        assertTrue(colLineOf(text, 0).contains("format=YEAR4."), colLineOf(text, 0));
        IDataTable back = CdtTableBuilder.build(CdtParser.parseFirst(text, "t"),
                java.net.URI.create("test:t"));
        assertEquals("YEAR4.", back.getMetaData().getColumn(0).getDisplayFormat());
    }

    // ---- write(...): append mode ----------------------------------------------------------


    @Test
    void appendToExistingFileInsertsBlankLineSeparatorAndKeepsBothBlocks(@TempDir Path tmp)
        throws IOException
    {
        Path out = tmp.resolve("multi.cdt");
        CdtWriter.write(oneCharColumnTable("A", "X", "a"), out);
        CdtWriter.write(oneCharColumnTable("B", "Y", "b"), null, null, null, out, true);

        String content = Files.readString(out, StandardCharsets.UTF_8);
        String expected = "dataset A\ncol X type=Char\n---\na\n---\n" + "\n"
                + "dataset B\ncol Y type=Char\n---\nb\n---\n";
        assertEquals(expected, content);
    }


    @Test
    void appendFlagWithNoExistingFileBehavesLikeAFreshWrite(@TempDir Path tmp) throws IOException
    {
        Path out = tmp.resolve("fresh.cdt");
        CdtWriter.write(oneCharColumnTable("A", "X", "a"), null, null, null, out, true);
        String content = Files.readString(out, StandardCharsets.UTF_8);
        assertEquals("dataset A\ncol X type=Char\n---\na\n---\n", content);
    }


    @Test
    void appendFalseOverwritesAnExistingFileInsteadOfAppending(@TempDir Path tmp) throws IOException
    {
        Path out = tmp.resolve("overwrite.cdt");
        CdtWriter.write(oneCharColumnTable("A", "X", "a"), out);
        CdtWriter.write(oneCharColumnTable("B", "Y", "b"), out);
        String content = Files.readString(out, StandardCharsets.UTF_8);
        assertEquals("dataset B\ncol Y type=Char\n---\nb\n---\n", content);
    }
}
