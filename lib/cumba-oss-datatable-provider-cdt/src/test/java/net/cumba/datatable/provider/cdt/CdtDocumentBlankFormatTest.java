package net.cumba.datatable.provider.cdt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * DL14 (INV-19, PLAN-datatable-pitest-survivors PS2): an explicit {@code format=""} on a Date /
 * Time / DateTime column is read as a blank format — the author's way of saying "no display format"
 * — but a {@link CdtDocument} rewrite dropped the token (the writer skips a blank format), so the
 * re-read column came back with the parser's default ({@code DATE9.} etc.): the rewrite changed
 * what the author wrote. The writer now writes {@code format=""} back for those three types.
 */
class CdtDocumentBlankFormatTest
{

    private static final String DOC = """
            dataset DM label="Demographics"
            col USUBJID type=Char
            col RFSTDTC type=Date format=""
            col RFSTTM type=Time format=""
            col RFSTDTM type=DateTime format=""
            col AGE type=Num format=""
            ---
            S001 | 2020-01-01 | 10:30:00 | 2020-01-01T10:30:00 | 42
            ---
            """;

    @Test
    void anExplicitBlankFormatSurvivesARewrite()
    {
        CdtDataset dm = CdtParser.parseNamed(DOC, "doc", "DM");
        assertNotNull(dm);
        assertEquals("", dm.getColumns().get(1).getFormat(), "read as blank");
        assertEquals("", dm.getColumns().get(2).getFormat());
        assertEquals("", dm.getColumns().get(3).getFormat());

        String text = CdtDocument.parse(DOC).withDataset(dm).text();
        CdtDataset again = CdtParser.parseNamed(text, "doc", "DM");
        assertNotNull(again);
        assertEquals("", again.getColumns().get(1).getFormat(),
                "the blank Date format survives the rewrite:\n" + text);
        assertEquals("", again.getColumns().get(2).getFormat(), "Time");
        assertEquals("", again.getColumns().get(3).getFormat(), "DateTime");
        assertTrue(text.contains("col RFSTDTC type=Date format=\"\""), text);
    }


    /**
     * The control: an absent format still derives the default, and a blank Num format stays out.
     */
    @Test
    void anAbsentFormatStillDerivesTheDefaultAndIsNotWrittenBack()
    {
        String doc = """
                dataset DM
                col RFSTDTC type=Date
                ---
                2020-01-01
                ---
                """;
        CdtDataset dm = CdtParser.parseNamed(doc, "doc", "DM");
        assertNotNull(dm);
        assertEquals("DATE9.", dm.getColumns().get(0).getFormat());
        String text = CdtDocument.parse(doc).withDataset(dm).text();
        assertFalse(text.contains("format="), "the derived default is not written back:\n" + text);

        // a Num column's blank format is nothing to say: no token
        CdtDataset full = CdtParser.parseNamed(DOC, "doc", "DM");
        assertNotNull(full);
        String rewritten = CdtDocument.parse(DOC).withDataset(full).text();
        assertFalse(rewritten.contains("col AGE type=Num format="), rewritten);
        CdtDataset again = CdtParser.parseNamed(rewritten, "doc", "DM");
        assertNotNull(again);
        String ageFormat = again.getColumns().get(4).getFormat();
        assertTrue(ageFormat == null || ageFormat.isEmpty(), String.valueOf(ageFormat));
        assertNull(CdtParser.parseNamed("dataset X\ncol A type=Num\n---\n1\n---\n", "doc", "X")
                .getColumns().get(0).getFormat());
    }


    /**
     * A column without a type derives no default format, so its blank format is nothing to say
     * either: no token. A typed Date column with the same blank format is the DL14 case and keeps
     * its {@code format=""}.
     */
    @Test
    void aTypelessColumnsBlankFormatIsNotWrittenBack()
    {
        assertEquals("col C",
                CdtDocument.columnLine(CdtColumn.builder().name("C").format("").build()),
                "a column without a type derives no default; its blank format stays out");
        assertEquals("col C type=Date format=\"\"", CdtDocument
                .columnLine(CdtColumn.builder().name("C").type(CdtType.DATE).format("").build()));
    }
}
