package net.cumba.datatable.provider.cdt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import net.cumba.datatable.IDataTable;
import org.junit.jupiter.api.Test;

/**
 * G-208 (DL14's shape, {@link CdtDocumentBlankFormatTest}): an explicit {@code label=""} on a
 * column is read as an empty label — the author's way of saying "no label" — but a
 * {@link CdtDocument} rewrite dropped the token (the column line skipped a blank label), so the
 * re-read column came back without a label and the loader defaulted it to the column name: the
 * rewrite changed what the author wrote. The column line now writes {@code label=""} back.
 */
class CdtDocumentBlankLabelTest
{

    private static final String DOC = """
            dataset LB label="Laboratory"
            col USUBJID type=Char label="Unique Subject Identifier"
            col LBORRES type=Char label=""
            col LBSTRESN type=Num
            ---
            S001 | 5 | 5
            ---
            """;

    @Test
    void anExplicitEmptyLabelSurvivesARewrite()
    {
        CdtDataset lb = CdtParser.parseNamed(DOC, "doc", "LB");
        assertNotNull(lb);
        assertEquals("", lb.getColumns().get(1).getLabel(), "read as empty");

        String text = CdtDocument.parse(DOC).withDataset(lb).text();
        assertTrue(text.contains("col LBORRES type=Char label=\"\""), text);
        CdtDataset again = CdtParser.parseNamed(text, "doc", "LB");
        assertNotNull(again);
        assertEquals("", again.getColumns().get(1).getLabel(),
                "the empty label survives the rewrite:\n" + text);
        assertEquals(DOC, text, "nothing else of the document moves");

        // the loader keeps the empty label instead of defaulting it to the name
        IDataTable table = CdtTableBuilder.build(again, URI.create("test:lb"));
        assertEquals("", table.getMetaData().getColumn(1).getLabel(), text);
    }


    /**
     * Phase 0 (ii) measured, and pinned here: a whitespace-only {@code label=" "} reads as the
     * empty label (the tokenizer strips the trailing whitespace of a token), so its faithful
     * spelling is {@code label=""} — which the rewrite writes.
     */
    @Test
    void aWhitespaceOnlyLabelReadsAsEmptyAndIsWrittenAsEmptyQuotes()
    {
        String doc = """
                dataset LB
                col LBORRES type=Char label=" "
                ---
                5
                ---
                """;
        CdtDataset lb = CdtParser.parseNamed(doc, "doc", "LB");
        assertNotNull(lb);
        assertEquals("", lb.getColumns().getFirst().getLabel(), "label=\" \" reads as \"\"");
        String text = CdtDocument.parse(doc).withDataset(lb).text();
        assertTrue(text.contains("col LBORRES type=Char label=\"\"\n"), text);
        assertEquals("col LBORRES type=Char label=\"\"", CdtDocument.columnLine(
                CdtColumn.builder().name("LBORRES").type(CdtType.CHAR).label(" ").build()));
    }


    /** The control: an absent label stays absent, and the loader defaults it to the name. */
    @Test
    void anAbsentLabelIsNotWrittenBackAndDefaultsToTheName()
    {
        CdtDataset lb = CdtParser.parseNamed(DOC, "doc", "LB");
        assertNotNull(lb);
        assertNull(lb.getColumns().get(2).getLabel(), "no label= token: null");
        String text = CdtDocument.parse(DOC).withDataset(lb).text();
        assertTrue(text.contains("col LBSTRESN type=Num\n"), text);
        assertFalse(text.contains("col LBSTRESN type=Num label="), text);
        CdtDataset again = CdtParser.parseNamed(text, "doc", "LB");
        assertNotNull(again);
        IDataTable table = CdtTableBuilder.build(again, URI.create("test:lb"));
        assertEquals("LBSTRESN", table.getMetaData().getColumn(2).getLabel());
    }
}
