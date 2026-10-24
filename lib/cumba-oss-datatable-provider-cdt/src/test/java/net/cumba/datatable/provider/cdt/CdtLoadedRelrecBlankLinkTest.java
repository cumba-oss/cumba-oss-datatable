package net.cumba.datatable.provider.cdt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.merge.JoinType;
import net.cumba.datatable.merge.MergeRequest;
import net.cumba.datatable.merge.MergedTable;
import net.cumba.datatable.merge.MergedTables;
import net.cumba.datatable.merge.RelrecPartSpec;
import net.cumba.datatable.values.IDataValue;
import org.junit.jupiter.api.Test;

/**
 * {@code PLAN-corej-engine-followups-0e} EF2 (a), on a <b>provider-loaded</b> fixture (phase 0
 * (ii), pre-go review M5): a hand-built {@code ""} in the merge tests decides nothing about what a
 * loader actually hands the RELREC pairing. This test loads the three datasets through the CDT
 * provider — a blank {@code Char} field is {@code ""}, present, not a missing
 * ({@code CdtMissingValueTest.blankFieldKeepsItsHistoricalMeaning}) — and merges them: a record
 * whose link variable is blank takes part in no dataset-level relationship (SDTMIG 3.4 §8.3 relates
 * the records that have the same value of {@code IDVAR}), is not {@code RELREC._matched_}, and
 * stays in the view unmatched ({@code JKM R4}: no row is removed).
 */
class CdtLoadedRelrecBlankLinkTest
{

    private static final String STUDY = """
            dataset RELREC label="Related Records"
            col STUDYID  type=Char
            col RDOMAIN  type=Char
            col USUBJID  type=Char
            col IDVAR    type=Char
            col IDVARVAL type=Char
            col RELTYPE  type=Char
            col RELID    type=Char
            ---
            S1 | AE |  | AELNKID  |  | ONE  | R1
            S1 | FA |  | FALNKGRP |  | MANY | R1
            ---

            dataset AE label="Adverse Events"
            col STUDYID type=Char
            col DOMAIN  type=Char
            col USUBJID type=Char
            col AESEQ   type=Num
            col AETERM  type=Char
            col AELNKID type=Char
            ---
            S1 | AE | 001 | 1 | RASH     | A1
            S1 | AE | 001 | 2 | HEADACHE |
            S1 | AE | 001 | 3 | NAUSEA   |
            ---

            dataset FA label="Findings About"
            col STUDYID  type=Char
            col DOMAIN   type=Char
            col USUBJID  type=Char
            col FASEQ    type=Num
            col FALNKGRP type=Char
            col FAOBJ    type=Char
            ---
            S1 | FA | 001 | 1 | A1 | SEV
            S1 | FA | 001 | 2 |    | REL
            ---
            """;

    private static Map<String, IDataTable> load()
    {
        Map<String, IDataTable> byName = new TreeMap<>();
        for (CdtDataset ds : CdtParser.parseAll(STUDY, "study"))
        {
            IDataTable t = CdtTableBuilder.build(ds, URI.create("test:" + ds.getName()));
            byName.put(t.getMetaData().getName().toUpperCase(Locale.ROOT), t);
        }
        return byName;
    }


    private static List<String> column(IDataTable aTable, String aColumn)
    {
        int col = aTable.getMetaData().getColumnIndex(aColumn);
        assertTrue(col >= 0, "no column " + aColumn);
        List<String> out = new ArrayList<>();
        for (long r = 0; r < aTable.getRowCount(); r++)
        {
            if (!aTable.isSupplied(r, col))
            {
                out.add("·");
                continue;
            }
            IDataValue dv = aTable.getDataValue(r, col);
            out.add(dv.isMissingOrInvalid() ? "<missing>" : dv.getValueAsString());
        }
        return out;
    }


    @Test
    void aBlankLinkValueLoadedByTheProviderIsPresentAndPairsNothing()
    {
        Map<String, IDataTable> tables = load();
        IDataTable ae = tables.get("AE");
        IDataValue blank = ae.getDataValue(1, ae.getMetaData().getColumnIndex("AELNKID"));
        assertFalse(blank.isMissingOrInvalid(), "the loader contract: a blank Char cell is \"\"");
        assertEquals("", blank.getValueAsString());

        MergedTable t = MergedTables.build(MergeRequest.builder().primary(ae)
                .resolver(name -> tables.get(name.toUpperCase(Locale.ROOT)))
                .relrec(RelrecPartSpec.builder().joinType(JoinType.LEFT).build()).matchedFlags(true)
                .build());
        assertEquals(List.of("1", "2", "3"), column(t, "AESEQ"), "left: every record stays");
        assertEquals(List.of("SEV", "·", "·"), column(t, "FA.FAOBJ"),
                "A1 pairs A1; the two blank-linked AE records pair nothing — not the blank FA");
        assertEquals(List.of("true", "false", "false"), column(t, "RELREC._matched_"),
                "a record without a link value is not addressed (P-14)");
        assertTrue(t.issues().isEmpty(), t.issues().toString());
    }
}
