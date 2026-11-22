package net.cumba.datatable.impl.merge;

// OSS-IDENTITY datatable-merge: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static net.cumba.datatable.impl.merge.MergeFixtures.UNSUPPLIED;
import static net.cumba.datatable.impl.merge.MergeFixtures.column;
import static net.cumba.datatable.impl.merge.MergeFixtures.columnNames;
import static net.cumba.datatable.impl.merge.MergeFixtures.request;
import static net.cumba.datatable.impl.merge.MergeFixtures.row;
import static net.cumba.datatable.impl.merge.MergeFixtures.table;
import static net.cumba.datatable.impl.merge.MergeFixtures.text;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.manager.RelrecMergeSpec;
import net.cumba.datatable.merge.Cardinality;
import net.cumba.datatable.merge.CardinalityViolationException;
import net.cumba.datatable.merge.JoinType;
import net.cumba.datatable.merge.KeyColumn;
import net.cumba.datatable.merge.KeyedMergeSpec;
import net.cumba.datatable.merge.MergeIssue;
import net.cumba.datatable.merge.MergeKind;
import net.cumba.datatable.merge.MergeMeta;
import net.cumba.datatable.merge.MergeNaming;
import net.cumba.datatable.merge.MergeStandard;
import net.cumba.datatable.merge.MergedPart;
import net.cumba.datatable.merge.MergedTable;
import net.cumba.datatable.merge.MergedTables;
import net.cumba.datatable.merge.RelrecLinks;
import net.cumba.datatable.merge.RelrecPartSpec;
import net.cumba.datatable.merge.UnresolvedDataset;
import org.junit.jupiter.api.Test;

/**
 * The RELREC part of the merged table — {@code PLAN-merged-evaluation-table} §3.6: the pairs
 * (§3.6.1, incl. SEND, OD-3), the rows (§3.6.2 Examples 1–2), per relationship (§3.6.3, OD-4), the
 * join type (§3.6.4), the missing related domain (P-11) and the missing {@code IDVAR} column (the
 * W0 case decided with the {@code MERGE_ERROR} channel, OD-7).
 */
class MergedTableRelrecTest
{

    private static final String RELREC_HEADER = "STUDYID,RDOMAIN,USUBJID,IDVAR,IDVARVAL,RELID";

    private static IDataTable ae()
    {
        return table("AE", "STUDYID,DOMAIN,USUBJID,AESEQ:N,AETERM", "S1,AE,01-001,1,HEADACHE",
                "S1,AE,01-001,2,NAUSEA");
    }


    private static IDataTable cm()
    {
        return table("CM", "STUDYID,DOMAIN,USUBJID,CMSEQ:N,CMTRT", "S1,CM,01-001,1,ASPIRIN",
                "S1,CM,01-001,2,PARACETAMOL", "S1,CM,01-001,3,OMEPRAZOLE");
    }


    private static IDataTable lb()
    {
        return table("LB", "STUDYID,DOMAIN,USUBJID,LBSEQ:N,LBTESTCD", "S1,LB,01-001,1,ALT",
                "S1,LB,01-001,2,AST", "S1,LB,01-001,3,BILI");
    }


    private static IDataTable relrec(String... aRows)
    {
        return table("RELREC", RELREC_HEADER, aRows);
    }


    private static MergedTable merge(RelrecPartSpec aSpec, IDataTable aPrimary,
            IDataTable... aOthers)
    {
        return MergedTables.build(request(aPrimary, aOthers).relrec(aSpec).build());
    }


    private static RelrecPartSpec all()
    {
        return RelrecPartSpec.builder().build();
    }


    @Test
    void example1_oneCmAndThreeLb_threeRows()
    {
        IDataTable rr = relrec("S1,AE,01-001,AESEQ,1,R1", "S1,CM,01-001,CMSEQ,1,R1",
                "S1,LB,01-001,LBSEQ,1,R1", "S1,LB,01-001,LBSEQ,2,R1", "S1,LB,01-001,LBSEQ,3,R1");
        MergedTable t = merge(all(), ae(), rr, cm(), lb());
        assertEquals(3, t.getRowCount(), "inner: AE seq 2 has no relationship");
        assertEquals(List.of("ASPIRIN", "ASPIRIN", "ASPIRIN"), column(t, "CM.CMTRT"));
        assertEquals(List.of("ALT", "AST", "BILI"), column(t, "LB.LBTESTCD"));
        assertEquals(List.of("1", "1", "1"), column(t, "AESEQ"));
        for (long r = 0; r < 3; r++)
        {
            assertEquals(0, t.getRealRowIndex(r));
        }
        assertTrue(t.isRowMapped());
        assertTrue(t.issues().isEmpty());
        assertEquals(MergeKind.RELREC, t.partOf(t.getMetaData().getColumnIndex("CM.CMTRT")).kind());
        assertEquals("CM",
                t.getMetaData().getColumn("CM.CMTRT").getMetaData(MergeMeta.MERGED_FROM));
        assertEquals("RELREC",
                t.getMetaData().getColumn("CM.CMTRT").getMetaData(MergeMeta.MERGE_KIND));
    }


    @Test
    void example2_twoCmAndThreeLb_sixRows_everyCombination()
    {
        IDataTable rr = relrec("S1,AE,01-001,AESEQ,1,R1", "S1,CM,01-001,CMSEQ,1,R1",
                "S1,CM,01-001,CMSEQ,2,R1", "S1,LB,01-001,LBSEQ,1,R1", "S1,LB,01-001,LBSEQ,2,R1",
                "S1,LB,01-001,LBSEQ,3,R1");
        MergedTable t = merge(all(), ae(), rr, cm(), lb());
        assertEquals(6, t.getRowCount());
        assertEquals(List.of("ASPIRIN", "ASPIRIN", "ASPIRIN", "PARACETAMOL", "PARACETAMOL",
                "PARACETAMOL"), column(t, "CM.CMTRT"));
        assertEquals(List.of("ALT", "AST", "BILI", "ALT", "AST", "BILI"), column(t, "LB.LBTESTCD"));
    }


    @Test
    void perRelationship_od4_relationshipsAreSummedNeverCrossed()
    {
        IDataTable rr = relrec("S1,AE,01-001,AESEQ,1,R1", "S1,CM,01-001,CMSEQ,1,R1",
                "S1,LB,01-001,LBSEQ,1,R1", "S1,AE,01-001,AESEQ,1,R2", "S1,CM,01-001,CMSEQ,3,R2");
        MergedTable t = merge(all(), ae(), rr, cm(), lb());
        assertEquals(2, t.getRowCount());
        assertEquals(List.of("ASPIRIN", "ALT"), row(t, 0, "CM.CMTRT", "LB.LBTESTCD"));
        assertEquals(List.of("OMEPRAZOLE", UNSUPPLIED), row(t, 1, "CM.CMTRT", "LB.LBTESTCD"));
        // a pair shared by two relationships is one row (the browser's rule, kept)
        IDataTable rr2 = relrec("S1,AE,01-001,AESEQ,1,R1", "S1,CM,01-001,CMSEQ,1,R1",
                "S1,AE,01-001,AESEQ,1,R2", "S1,CM,01-001,CMSEQ,1,R2");
        MergedTable t2 = merge(all(), ae(), rr2, cm());
        assertEquals(1, t2.getRowCount());
    }


    @Test
    void joinType_innerDropsUnrelated_leftKeepsThemWithFlags()
    {
        IDataTable rr = relrec("S1,AE,01-001,AESEQ,1,R1", "S1,CM,01-001,CMSEQ,1,R1");
        MergedTable inner = MergedTables
                .build(request(ae(), rr, cm()).relrec(all()).matchedFlags(true).build());
        assertEquals(1, inner.getRowCount());
        assertEquals(List.of("true"), column(inner, "CM._matched_"));
        assertEquals(List.of("true"), column(inner, "RELREC._matched_"));
        MergedTable left = MergedTables.build(request(ae(), rr, cm())
                .relrec(RelrecPartSpec.builder().joinType(JoinType.LEFT).build()).matchedFlags(true)
                .build());
        assertEquals(2, left.getRowCount());
        assertEquals(List.of("ASPIRIN", UNSUPPLIED), column(left, "CM.CMTRT"));
        assertEquals(List.of("true", "false"), column(left, "CM._matched_"));
        assertEquals(List.of("true", "false"), column(left, "RELREC._matched_"));
        assertEquals(1, left.getRealRowIndex(1));
        // RELREC._matched_ is "any relationship", CM._matched_ "this row carries a CM record"
        IDataTable rr2 = relrec("S1,AE,01-001,AESEQ,1,R1", "S1,CM,01-001,CMSEQ,1,R1",
                "S1,AE,01-001,AESEQ,2,R2", "S1,LB,01-001,LBSEQ,1,R2");
        MergedTable t = MergedTables
                .build(request(ae(), rr2, cm(), lb()).relrec(all()).matchedFlags(true).build());
        assertEquals(List.of("true", "false"), column(t, "CM._matched_"));
        assertEquals(List.of("false", "true"), column(t, "LB._matched_"));
        assertEquals(List.of("true", "true"), column(t, "RELREC._matched_"));
    }


    @Test
    void datasetLevelLink_joinsWithinTheSubjectOnEqualIdvarValues()
    {
        IDataTable ae = table("AE", "STUDYID,DOMAIN,USUBJID,AELNKID,AETERM", "S1,AE,01-001,L1,HEAD",
                "S1,AE,01-001,L2,NAUSEA", "S1,AE,01-002,L1,RASH");
        IDataTable fa = table("FA", "STUDYID,DOMAIN,USUBJID,FALNKID,FAOBJ", "S1,FA,01-001,L1,A",
                "S1,FA,01-001,L1,B", "S1,FA,01-002,L1,C", "S1,FA,01-001,L9,Z");
        IDataTable rr = relrec("S1,AE,,AELNKID,,AEFA", "S1,FA,,FALNKID,,AEFA");
        MergedTable t = merge(RelrecPartSpec.builder().joinType(JoinType.LEFT).build(), ae, rr, fa);
        assertEquals(4, t.getRowCount());
        assertEquals(List.of("A", "B", UNSUPPLIED, "C"), column(t, "FA.FAOBJ"));
        assertEquals(List.of(0L, 0L, 1L, 2L), List.of(t.getRealRowIndex(0), t.getRealRowIndex(1),
                t.getRealRowIndex(2), t.getRealRowIndex(3)));
    }


    @Test
    void send_od3_aRelationshipSpansSubjectsAndPools()
    {
        IDataTable cl = table("CL", "STUDYID,DOMAIN,USUBJID,POOLID,CLSEQ:N,CLTEST",
                "S1,CL,A1,,1,OBS", "S1,CL,,P1,1,POOLOBS");
        IDataTable lb = table("LB", "STUDYID,DOMAIN,USUBJID,POOLID,LBSEQ:N,LBTESTCD",
                "S1,LB,A1,,1,ALT", "S1,LB,,P1,1,AST", "S1,LB,,P2,1,BILI");
        // SEND RELREC carries POOLID: a relationship is (STUDYID, RELID); each row names its
        // record by USUBJID or POOLID
        IDataTable rr = table("RELREC", "STUDYID,RDOMAIN,USUBJID,POOLID,IDVAR,IDVARVAL,RELID",
                "S1,CL,A1,,CLSEQ,1,R1", "S1,LB,,P1,LBSEQ,1,R1", "S1,LB,,P2,LBSEQ,1,R1",
                "S1,CL,,P1,CLSEQ,1,R2", "S1,LB,A1,,LBSEQ,1,R2");
        MergedTable t = merge(all(), cl, rr, lb);
        assertEquals(3, t.getRowCount());
        assertEquals(List.of("OBS", "OBS", "POOLOBS"), column(t, "CLTEST"));
        assertEquals(List.of("AST", "BILI", "ALT"), column(t, "LB.LBTESTCD"));
        // and the scan agrees
        RelrecLinks.Links links = RelrecLinks.collect(rr, "CL", null);
        assertTrue(links.send());
        assertEquals(2, links.relationshipCount());
        assertEquals(List.of("LB"), links.selectableDomains());
    }


    @Test
    void sdtm_groupsByStudySubjectAndRelid_soTwoSubjectsSharingARelidAreTwoRelationships()
    {
        IDataTable ae = table("AE", "STUDYID,DOMAIN,USUBJID,AESEQ:N", "S1,AE,01-001,1",
                "S1,AE,01-002,1");
        IDataTable cm = table("CM", "STUDYID,DOMAIN,USUBJID,CMSEQ:N,CMTRT", "S1,CM,01-001,1,A",
                "S1,CM,01-002,1,B");
        IDataTable rr = relrec("S1,AE,01-001,AESEQ,1,R1", "S1,CM,01-001,CMSEQ,1,R1",
                "S1,AE,01-002,AESEQ,1,R1", "S1,CM,01-002,CMSEQ,1,R1");
        MergedTable t = merge(all(), ae, rr, cm);
        assertEquals(List.of("A", "B"), column(t, "CM.CMTRT"));
        assertEquals(2, RelrecLinks.collect(rr, "AE", null).relationshipCount());
    }


    /**
     * EG-CG-W5R-1: SENDIG 3.0's {@code RELID} is "unique value within USUBJID" and "all records for
     * the same USUBJID that have the same RELID are considered related" (SENDIG 3.0 sec. 8.3), so
     * two animals that both use RELID 1 form two relationships: each animal's PP record pairs its
     * own PC record. From SENDIG 3.1 the {@code RELID} is unique within the study: the same RELREC
     * is one relationship, and every PP record pairs both PC records.
     */
    @Test
    void sendig30_twoAnimalsReusingARelid_pairWithinTheAnimal_sendig311StudyWide()
    {
        IDataTable pp = table("PP", "STUDYID,DOMAIN,USUBJID,POOLID,PPSEQ:N,PPTESTCD",
                "S1,PP,A1,,1,CLR", "S1,PP,A2,,1,CLR");
        IDataTable pc = table("PC", "STUDYID,DOMAIN,USUBJID,POOLID,PCSEQ:N,PCSPEC",
                "S1,PC,A1,,1,SERUM", "S1,PC,A2,,1,URINE");
        IDataTable rr = table("RELREC", "STUDYID,RDOMAIN,USUBJID,POOLID,IDVAR,IDVARVAL,RELID",
                "S1,PP,A1,,PPSEQ,1,1", "S1,PC,A1,,PCSEQ,1,1", "S1,PP,A2,,PPSEQ,1,1",
                "S1,PC,A2,,PCSEQ,1,1");
        MergedTable v30 = MergedTables
                .build(request(pp, rr, pc).standard(MergeStandard.SEND_3_0).relrec(all()).build());
        assertEquals(List.of("A1", "A2"), column(v30, "USUBJID"));
        assertEquals(List.of("A1", "A2"), column(v30, "PC.USUBJID"), "never the other animal");
        assertEquals(List.of("SERUM", "URINE"), column(v30, "PC.PCSPEC"));
        MergedTable v311 = MergedTables
                .build(request(pp, rr, pc).standard(MergeStandard.SEND).relrec(all()).build());
        assertEquals(List.of("A1", "A1", "A2", "A2"), column(v311, "USUBJID"));
        assertEquals(List.of("SERUM", "URINE", "SERUM", "URINE"), column(v311, "PC.PCSPEC"));
    }


    /**
     * EG-CG-W5R-1 (RV-RELREC HIGH-1): SENDIG 3.0 sec. 8.3.2 Example 3 (p. 231) relates a clinical
     * observation for a cage (pool CAGE1, CLGRPID FECES1) to two laboratory results on individual
     * subjects (B00001 LBSEQ 47, B00002 LBSEQ 48) under one RELID: the 3.0 "unique within USUBJID"
     * constrains subject rows, and a pool row names no USUBJID, so the cage's record pairs both
     * subjects' records — at 3.0 exactly as at 3.1.1.
     */
    @Test
    void sendig30_example3_aPoolsRecordPairsBothSubjectsRecords_asAt311()
    {
        IDataTable cl = table("CL", "STUDYID,DOMAIN,USUBJID,POOLID,CLSEQ:N,CLGRPID,CLTEST",
                "EFC1234,CL,,CAGE1,1,FECES1,FECES");
        IDataTable lb = table("LB", "STUDYID,DOMAIN,USUBJID,POOLID,LBSEQ:N,LBTESTCD",
                "EFC1234,LB,B00001,,47,OCCBLD", "EFC1234,LB,B00002,,48,OCCBLD");
        IDataTable rr = table("RELREC", "STUDYID,RDOMAIN,USUBJID,POOLID,IDVAR,IDVARVAL,RELID",
                "EFC1234,CL,,CAGE1,CLGRPID,FECES1,1", "EFC1234,LB,B00001,,LBSEQ,47,1",
                "EFC1234,LB,B00002,,LBSEQ,48,1");
        for (MergeStandard standard : List.of(MergeStandard.SEND_3_0, MergeStandard.SEND))
        {
            MergedTable t = MergedTables
                    .build(request(cl, rr, lb).standard(standard).relrec(all()).build());
            assertEquals(List.of("B00001", "B00002"), column(t, "LB.USUBJID"), standard.name());
            assertEquals(List.of("47", "48"), column(t, "LB.LBSEQ"), standard.name());
        }
    }


    /** A cage's clinical observation: one CL record of pool CAGE1. */
    private static IDataTable cage()
    {
        return table("CL", "STUDYID,DOMAIN,USUBJID,POOLID,CLSEQ:N,CLTEST",
                "EFC1234,CL,,CAGE1,1,FECES");
    }


    private static MergedTable send(MergeStandard aStandard, IDataTable aPrimary,
            IDataTable... aOthers)
    {
        return MergedTables
                .build(request(aPrimary, aOthers).standard(aStandard).relrec(all()).build());
    }


    /**
     * EG-CG-W5R-1 (CL-RELREC MED-1): a cage's record related under one RELID to an LB record of
     * B00001 and an MI record of B00002. SENDIG 3.0's RELID is unique within USUBJID, so no merged
     * row holds both animals: each animal's record gets its own row, the other domain not supplied.
     * SENDIG 3.1.1 relates every record of the relationship: one row with both.
     */
    @Test
    void sendig30_aPoolsRecordAcrossTwoDomains_neverPutsTwoAnimalsInOneRow()
    {
        IDataTable lb = table("LB", "STUDYID,DOMAIN,USUBJID,POOLID,LBSEQ:N,LBTESTCD",
                "EFC1234,LB,B00001,,47,OCCBLD");
        IDataTable mi = table("MI", "STUDYID,DOMAIN,USUBJID,POOLID,MISEQ:N,MITESTCD",
                "EFC1234,MI,B00002,,5,MIEXAM");
        IDataTable rr = table("RELREC", "STUDYID,RDOMAIN,USUBJID,POOLID,IDVAR,IDVARVAL,RELID",
                "EFC1234,CL,,CAGE1,CLSEQ,1,1", "EFC1234,LB,B00001,,LBSEQ,47,1",
                "EFC1234,MI,B00002,,MISEQ,5,1");
        MergedTable v30 = send(MergeStandard.SEND_3_0, cage(), rr, lb, mi);
        assertEquals(List.of("B00001", UNSUPPLIED), column(v30, "LB.USUBJID"));
        assertEquals(List.of(UNSUPPLIED, "B00002"), column(v30, "MI.USUBJID"));
        MergedTable v311 = send(MergeStandard.SEND, cage(), rr, lb, mi);
        assertEquals(List.of("B00001"), column(v311, "LB.USUBJID"));
        assertEquals(List.of("B00002"), column(v311, "MI.USUBJID"));
    }


    /**
     * CL-RELREC MED-1: the cage's record related to both animals' LB and MI records — at 3.0 each
     * row pairs one animal's LB record with the same animal's MI record (B00001 with B00001, B00002
     * with B00002); 3.1.1 forms the whole cross product.
     */
    @Test
    void sendig30_aPoolsRecordAcrossTwoDomains_pairsTheSameAnimalAcrossThem()
    {
        IDataTable lb = table("LB", "STUDYID,DOMAIN,USUBJID,POOLID,LBSEQ:N,LBTESTCD",
                "EFC1234,LB,B00001,,47,OCCBLD", "EFC1234,LB,B00002,,48,OCCBLD");
        IDataTable mi = table("MI", "STUDYID,DOMAIN,USUBJID,POOLID,MISEQ:N,MITESTCD",
                "EFC1234,MI,B00001,,5,MIEXAM", "EFC1234,MI,B00002,,6,MIEXAM");
        IDataTable rr = table("RELREC", "STUDYID,RDOMAIN,USUBJID,POOLID,IDVAR,IDVARVAL,RELID",
                "EFC1234,CL,,CAGE1,CLSEQ,1,1", "EFC1234,LB,B00001,,LBSEQ,47,1",
                "EFC1234,LB,B00002,,LBSEQ,48,1", "EFC1234,MI,B00001,,MISEQ,5,1",
                "EFC1234,MI,B00002,,MISEQ,6,1");
        MergedTable v30 = send(MergeStandard.SEND_3_0, cage(), rr, lb, mi);
        assertEquals(List.of("B00001", "B00002"), column(v30, "LB.USUBJID"));
        assertEquals(List.of("B00001", "B00002"), column(v30, "MI.USUBJID"));
        MergedTable v311 = send(MergeStandard.SEND, cage(), rr, lb, mi);
        assertEquals(List.of("B00001", "B00001", "B00002", "B00002"), column(v311, "LB.USUBJID"));
        assertEquals(List.of("B00001", "B00002", "B00001", "B00002"), column(v311, "MI.USUBJID"));
    }


    /** Every cell of every column, row by row: the whole merged table as text. */
    private static List<List<String>> cells(MergedTable aTable)
    {
        List<List<String>> out = new ArrayList<>();
        for (String c : columnNames(aTable))
        {
            out.add(column(aTable, c));
        }
        return out;
    }


    /**
     * RV-P43 MED-1: when the primary and every related record name at most one USUBJID and at most
     * one POOLID (here animal A1 and pool P1, with a second relationship and a pair two
     * relationships share), every record relates to every other, so SENDIG 3.0 forms exactly the
     * SENDIG 3.1.1 cross product, cell for cell and in its order.
     */
    @Test
    void sendig30_oneAnimalAndOnePool_isTheSendig311CrossProduct_rowForRow()
    {
        IDataTable cl = table("CL", "STUDYID,DOMAIN,USUBJID,POOLID,CLSEQ:N,CLTEST",
                "S1,CL,A1,,1,FECES", "S1,CL,A1,,2,SKIN");
        IDataTable lb = table("LB", "STUDYID,DOMAIN,USUBJID,POOLID,LBSEQ:N,LBTESTCD",
                "S1,LB,A1,,1,ALT", "S1,LB,A1,,2,AST", "S1,LB,A1,,3,BILI");
        IDataTable mi = table("MI", "STUDYID,DOMAIN,USUBJID,POOLID,MISEQ:N,MITESTCD",
                "S1,MI,A1,,1,LIVER", "S1,MI,A1,P1,2,KIDNEY");
        IDataTable pc = table("PC", "STUDYID,DOMAIN,USUBJID,POOLID,PCSEQ:N,PCSPEC",
                "S1,PC,,P1,1,SERUM");
        IDataTable rr = table("RELREC", "STUDYID,RDOMAIN,USUBJID,POOLID,IDVAR,IDVARVAL,RELID",
                "S1,CL,A1,,CLSEQ,1,1", "S1,CL,A1,,CLSEQ,2,1", "S1,LB,A1,,LBSEQ,1,1",
                "S1,LB,A1,,LBSEQ,2,1", "S1,LB,A1,,LBSEQ,3,1", "S1,MI,A1,,MISEQ,1,1",
                "S1,MI,A1,,MISEQ,2,1", "S1,PC,,P1,PCSEQ,1,1", "S1,CL,A1,,CLSEQ,2,2",
                "S1,LB,A1,,LBSEQ,1,2", "S1,LB,A1,,LBSEQ,2,2");
        MergedTable v30 = send(MergeStandard.SEND_3_0, cl, rr, lb, mi, pc);
        MergedTable v311 = send(MergeStandard.SEND, cl, rr, lb, mi, pc);
        // CL 1: 3 x 2 x 1; CL 2: the same 6, then RELID 2's two LB records (not supplied MI, PC)
        assertEquals(14, v311.getRowCount());
        assertEquals(List.of("ALT", "ALT", "AST", "AST", "BILI", "BILI"),
                column(v311, "LB.LBTESTCD").subList(0, 6));
        assertEquals(columnNames(v311), columnNames(v30));
        assertEquals(cells(v311), cells(v30));
    }


    /** RELREC under RELID 1 for the CL primaries and every LB and MI record, record-level. */
    private static IDataTable relrecOfAll(int aPrimaries, IDataTable aLb, IDataTable aMi,
            String aPrimaryIdentity)
    {
        List<String> rows = new ArrayList<>();
        for (int i = 1; i <= aPrimaries; i++)
        {
            rows.add("S1,CL," + aPrimaryIdentity + ",CLSEQ," + i + ",1");
        }
        for (IDataTable t : List.of(aLb, aMi))
        {
            String domain = t.getMetaData().getName();
            for (long r = 0; r < t.getRowCount(); r++)
            {
                rows.add("S1," + domain + "," + text(t, r, "USUBJID") + ",," + domain + "SEQ,"
                        + text(t, r, domain + "SEQ") + ",1");
            }
        }
        return table("RELREC", "STUDYID,RDOMAIN,USUBJID,POOLID,IDVAR,IDVARVAL,RELID",
                rows.toArray(String[]::new));
    }


    /** {@code aCount} records of animal {@code aSubject} in domain {@code aDomain}, seq from 1. */
    private static List<String> records(String aDomain, String aSubject, int aFrom, int aCount)
    {
        List<String> rows = new ArrayList<>();
        for (int i = aFrom; i < aFrom + aCount; i++)
        {
            rows.add("S1," + aDomain + "," + aSubject + ",," + i + ",X");
        }
        return rows;
    }


    private static IDataTable domain(String aDomain, List<String> aRows)
    {
        return table(aDomain,
                "STUDYID,DOMAIN,USUBJID,POOLID," + aDomain + "SEQ:N," + aDomain + "TESTCD",
                aRows.toArray(String[]::new));
    }

    private static final int BIG = 150;

    private static final int PRIMARIES = 16;

    /** Generous: the quadratic maximal-combination filter needed about 25 s for these shapes. */
    private static final Duration BOUND = Duration.ofSeconds(10);

    /**
     * RV-P43 MED-1: one animal's records under one RELID — 150 LB and 150 MI records — form the 22
     * 500-row cross product per primary record without the pairwise search (the maximal-tuple
     * filter over the whole output was quadratic in it: about 5 * 10^8 comparisons per primary
     * record).
     */
    @Test
    void sendig30_oneAnimal150By150_isThePlainCrossProduct_inBoundedTime()
    {
        List<String> clRows = new ArrayList<>();
        for (int i = 1; i <= PRIMARIES; i++)
        {
            clRows.add("S1,CL,A1,," + i + ",FECES");
        }
        IDataTable cl = domain("CL", clRows);
        IDataTable lb = domain("LB", records("LB", "A1", 1, BIG));
        IDataTable mi = domain("MI", records("MI", "A1", 1, BIG));
        IDataTable rr = relrecOfAll(PRIMARIES, lb, mi, "A1,");
        MergedTable v30 = assertTimeoutPreemptively(BOUND,
                () -> send(MergeStandard.SEND_3_0, cl, rr, lb, mi));
        assertEquals((long) PRIMARIES * BIG * BIG, v30.getRowCount());
        // the cross product's order: MI fastest, then LB, then the primary record
        assertEquals(List.of("1", "1", "1"), row(v30, 0, "CLSEQ", "LB.LBSEQ", "MI.MISEQ"));
        assertEquals(List.of("1", "1", "2"), row(v30, 1, "CLSEQ", "LB.LBSEQ", "MI.MISEQ"));
        assertEquals(List.of("1", "2", "1"), row(v30, BIG, "CLSEQ", "LB.LBSEQ", "MI.MISEQ"));
        assertEquals(List.of(String.valueOf(PRIMARIES), String.valueOf(BIG), String.valueOf(BIG)),
                row(v30, v30.getRowCount() - 1, "CLSEQ", "LB.LBSEQ", "MI.MISEQ"));
    }


    /**
     * RV-P43 MED-1, the mixed case: a cage's records related to animal A1's 150 LB and 150 MI
     * records and to one LB record of A2. The relationship names two animals, so the rows are the
     * maximal pairwise-related combinations — A1's 22 500 and A2's one — found without comparing
     * every combination with every other (a combination is maximal when no record of a domain it
     * leaves empty fits it).
     */
    @Test
    void sendig30_aPoolAcrossTwoAnimals150By150_maximalRowsInBoundedTime()
    {
        List<String> clRows = new ArrayList<>();
        for (int i = 1; i <= PRIMARIES; i++)
        {
            clRows.add("S1,CL,,CAGE1," + i + ",FECES");
        }
        IDataTable cl = domain("CL", clRows);
        List<String> lbRows = new ArrayList<>(records("LB", "A1", 1, BIG));
        lbRows.addAll(records("LB", "A2", BIG + 1, 1));
        IDataTable lb = domain("LB", lbRows);
        IDataTable mi = domain("MI", records("MI", "A1", 1, BIG));
        IDataTable rr = relrecOfAll(PRIMARIES, lb, mi, ",CAGE1");
        MergedTable v30 = assertTimeoutPreemptively(BOUND,
                () -> send(MergeStandard.SEND_3_0, cl, rr, lb, mi));
        long perPrimary = (long) BIG * BIG + 1;
        assertEquals(PRIMARIES * perPrimary, v30.getRowCount());
        assertEquals(List.of("1", "A1", "1", "A1", "1"),
                row(v30, 0, "CLSEQ", "LB.USUBJID", "LB.LBSEQ", "MI.USUBJID", "MI.MISEQ"));
        assertEquals(List.of("1", "A1", String.valueOf(BIG), "A1", String.valueOf(BIG)), row(v30,
                perPrimary - 2, "CLSEQ", "LB.USUBJID", "LB.LBSEQ", "MI.USUBJID", "MI.MISEQ"));
        assertEquals(List.of("1", "A2", String.valueOf(BIG + 1), UNSUPPLIED, UNSUPPLIED), row(v30,
                perPrimary - 1, "CLSEQ", "LB.USUBJID", "LB.LBSEQ", "MI.USUBJID", "MI.MISEQ"));
        assertEquals("2", text(v30, perPrimary, "CLSEQ"));
    }


    /**
     * RV-P43 LOW-1 / LOW-2: animal A1's PP record related under one RELID to a PC record of pool
     * P1, an LB record of pool P2 and an MI record carrying both A1 and P2. SENDIG 3.0 never puts
     * two pools in one row (pool to pool only within one POOLID), and a record naming both a
     * subject and a pool is the subject's: the MI record joins both pools' rows. Were it read as
     * P2's, P1's row would lose it.
     */
    @Test
    void sendig30_aSubjectsRecordAcrossTwoPools_neverTwoPoolsInOneRow_aRecordWithBothIsTheSubjects()
    {
        IDataTable pp = table("PP", "STUDYID,DOMAIN,USUBJID,POOLID,PPSEQ:N,PPTESTCD",
                "S1,PP,A1,,1,CLR");
        IDataTable pc = table("PC", "STUDYID,DOMAIN,USUBJID,POOLID,PCSEQ:N,PCSPEC",
                "S1,PC,,P1,1,SERUM");
        IDataTable lb = table("LB", "STUDYID,DOMAIN,USUBJID,POOLID,LBSEQ:N,LBTESTCD",
                "S1,LB,,P2,1,ALT");
        IDataTable mi = table("MI", "STUDYID,DOMAIN,USUBJID,POOLID,MISEQ:N,MITESTCD",
                "S1,MI,A1,P2,1,LIVER");
        IDataTable rr = table("RELREC", "STUDYID,RDOMAIN,USUBJID,POOLID,IDVAR,IDVARVAL,RELID",
                "S1,PP,A1,,PPSEQ,1,1", "S1,PC,,P1,PCSEQ,1,1", "S1,LB,,P2,LBSEQ,1,1",
                "S1,MI,A1,,MISEQ,1,1");
        MergedTable v30 = send(MergeStandard.SEND_3_0, pp, rr, pc, lb, mi);
        assertEquals(List.of("P1", UNSUPPLIED), column(v30, "PC.POOLID"));
        assertEquals(List.of(UNSUPPLIED, "P2"), column(v30, "LB.POOLID"));
        assertEquals(List.of("A1", "A1"), column(v30, "MI.USUBJID"), "the subject's on both rows");
        MergedTable v311 = send(MergeStandard.SEND, pp, rr, pc, lb, mi);
        assertEquals(List.of("P1"), column(v311, "PC.POOLID"));
        assertEquals(List.of("P2"), column(v311, "LB.POOLID"));
    }


    @Test
    void aMissingRelatedDomain_isReportedForTheCallerToDecide_p11()
    {
        IDataTable rr = relrec("S1,AE,01-001,AESEQ,1,R1", "S1,CM,01-001,CMSEQ,1,R1",
                "S1,LB,01-001,LBSEQ,1,R1");
        MergedTable t = merge(RelrecPartSpec.builder().joinType(JoinType.LEFT).build(), ae(), rr,
                cm());
        assertEquals(List.of(new UnresolvedDataset(MergeKind.RELREC, "LB")),
                t.unresolvedDatasets());
        assertEquals(List.of("ASPIRIN", UNSUPPLIED), column(t, "CM.CMTRT"));
        assertFalse(columnNames(t).contains("LB.LBTESTCD"), "no columns for an unknown schema");
        MergedTable none = merge(all(), ae());
        assertEquals(List.of(new UnresolvedDataset(MergeKind.RELREC, "RELREC")),
                none.unresolvedDatasets());
        assertEquals(2, none.getRowCount(), "no RELREC: nothing merged, nothing dropped");
    }


    @Test
    void aRelatedDomainLackingTheColumnRelrecNames_isFlagged_od7()
    {
        IDataTable rr = relrec("S1,AE,01-001,AESEQ,1,R1", "S1,CM,01-001,CMGRPID,1,R1");
        MergedTable t = merge(RelrecPartSpec.builder().joinType(JoinType.LEFT).build(), ae(), rr,
                cm());
        assertEquals(List.of(UNSUPPLIED, UNSUPPLIED), column(t, "CM.CMTRT"));
        MergeIssue issue = t.issues().get(0);
        assertEquals(MergeKind.RELREC, issue.kind());
        assertEquals("CM", issue.column());
        assertEquals("RELREC names column CMGRPID of related domain CM, which CM does not have"
                + " (RELREC rows 2)", issue.message());
        assertEquals(List.of(1L), issue.sourceRows());
        assertEquals(issue.message(),
                t.getMetaData().getColumn("CM.CMTRT").getMetaData(MergeMeta.MERGE_ERROR));
        // the primary lacking the column named for it is the same channel
        IDataTable rr2 = relrec("S1,AE,01-001,AEGRPID,1,R1", "S1,CM,01-001,CMSEQ,1,R1");
        MergedTable t2 = merge(RelrecPartSpec.builder().joinType(JoinType.LEFT).build(), ae(), rr2,
                cm());
        assertTrue(t2.issues().get(0).message().contains("names column AEGRPID of AE"),
                t2.issues().get(0).message());
    }


    @Test
    void selection_restrictsToDomainsOrRelids_unselectedDomainsAreNeverResolved()
    {
        IDataTable rr = relrec("S1,AE,01-001,AESEQ,1,R1", "S1,CM,01-001,CMSEQ,1,R1",
                "S1,LB,01-001,LBSEQ,1,R1", "S1,AE,01-001,AESEQ,2,R2", "S1,CM,01-001,CMSEQ,3,R2");
        RelrecMergeSpec cmOnly = RelrecMergeSpec.builder()
                .relationship(RelrecMergeSpec.Item.builder().rdomain("cm").build()).build();
        MergedTable t = merge(RelrecPartSpec.builder().selection(cmOnly).build(), ae(), rr, cm());
        assertEquals(List.of("ASPIRIN", "OMEPRAZOLE"), column(t, "CM.CMTRT"));
        assertFalse(columnNames(t).contains("LB.LBTESTCD"));
        assertTrue(t.unresolvedDatasets().isEmpty(), "LB was never asked for");
        RelrecMergeSpec r2 = RelrecMergeSpec.builder()
                .relationship(RelrecMergeSpec.Item.builder().rdomain("CM").relid("R2").build())
                .build();
        MergedTable t2 = merge(RelrecPartSpec.builder().selection(r2).build(), ae(), rr, cm());
        assertEquals(List.of("OMEPRAZOLE"), column(t2, "CM.CMTRT"));
        assertEquals(1, t2.getRealRowIndex(0));
        // The selection is applied to the LINKS, before pairing (T2 review L3, pinned by
        // PLAN-merge-followups item 4): AE row 0's only relationship is R1, unselected, so the
        // record neither pairs (inner drops it) nor counts as addressed (left: both flags false)
        assertEquals(1, t2.getRowCount(), "the unselected record is not addressed");
        MergedTable left = MergedTables.build(request(ae(), rr, cm())
                .relrec(RelrecPartSpec.builder().selection(r2).joinType(JoinType.LEFT).build())
                .matchedFlags(true).build());
        assertEquals(2, left.getRowCount());
        assertEquals(List.of("false", "true"), column(left, "RELREC._matched_"),
                "an unselected relationship does not make the record addressed");
        assertEquals(List.of("false", "true"), column(left, "CM._matched_"));
    }


    /**
     * L4 (W1 review, re-pinned): a related domain whose links mix record- and dataset-level joins
     * still pairs nothing, but is no longer a silent INFO skip — its columns are present, not
     * supplied, and flagged.
     */
    @Test
    void mixedRecordAndDatasetLevelLinks_pairNothing_andFlagTheDomain()
    {
        IDataTable ae = table("AE", "STUDYID,DOMAIN,USUBJID,AESEQ:N,AELNKID", "S1,AE,01-001,1,L1");
        IDataTable fa = table("FA", "STUDYID,DOMAIN,USUBJID,FASEQ:N,FALNKID,FAOBJ",
                "S1,FA,01-001,1,L1,A");
        IDataTable rr = relrec("S1,AE,01-001,AESEQ,1,R1", "S1,FA,01-001,FASEQ,1,R1",
                "S1,AE,,AELNKID,,R2", "S1,FA,,FALNKID,,R2");
        RelrecLinks.RelrecScan scan = RelrecLinks.scan(rr, "AE");
        assertEquals(List.of("FA"), scan.mixedSkipped());
        assertTrue(scan.selectable().isEmpty());
        MergedTable t = merge(RelrecPartSpec.builder().joinType(JoinType.LEFT).build(), ae, rr, fa);
        assertEquals(1, t.getRowCount());
        assertEquals(List.of(UNSUPPLIED), column(t, "FA.FAOBJ"));
        MergeIssue issue = t.issues().get(0);
        assertEquals(1, t.issues().size());
        assertEquals("FA", issue.column());
        assertTrue(issue.message().contains("both record-level and dataset-level"),
                issue.message());
        assertEquals(List.of(1L, 3L), issue.sourceRows());
        assertEquals(issue.message(),
                t.getMetaData().getColumn("FA.FAOBJ").getMetaData(MergeMeta.MERGE_ERROR));
        // the browser's setting keeps the flagged part too (M2)
        MergedTable browser = merge(RelrecPartSpec.builder().joinType(JoinType.LEFT)
                .includeUnmatchedDomains(false).build(), ae, rr, fa);
        assertEquals(List.of(UNSUPPLIED), column(browser, "FA.FAOBJ"));
    }


    /**
     * OD-5 (W1 review M4): unauthored, a dataset-level relationship's RELTYPE is its cardinality,
     * checked within that relationship — TU ONE to TR ONE, but one tumour links two results.
     */
    @Test
    void m4_reltypeIsTheIgDefault_perRelationship()
    {
        IDataTable tu = table("TU", "STUDYID,DOMAIN,USUBJID,TUSEQ:N,TULNKID", "S1,TU,01-001,1,T01",
                "S1,TU,01-001,2,T02");
        IDataTable tr = table("TR", "STUDYID,DOMAIN,USUBJID,TRSEQ:N,TRLNKID", "S1,TR,01-001,1,T01",
                "S1,TR,01-001,2,T01", "S1,TR,01-001,3,T02");
        IDataTable one = table("RELREC", "STUDYID,RDOMAIN,USUBJID,IDVAR,IDVARVAL,RELTYPE,RELID",
                "S1,TU,,TULNKID,,ONE,R1", "S1,TR,,TRLNKID,,ONE,R1");
        CardinalityViolationException ex = assertThrows(CardinalityViolationException.class,
                () -> merge(all(), tu, one, tr));
        assertEquals("TR", ex.dataset());
        assertTrue(ex.getMessage().contains("in relationship R1"), ex.getMessage());
        assertTrue(ex.getMessage().startsWith("Cardinality 1:1"), ex.getMessage());
        IDataTable many = table("RELREC", "STUDYID,RDOMAIN,USUBJID,IDVAR,IDVARVAL,RELTYPE,RELID",
                "S1,TU,,TULNKID,,ONE,R1", "S1,TR,,TRLNKID,,MANY,R1");
        MergedTable t = merge(all(), tu, many, tr);
        assertEquals(List.of("1", "2", "3"), column(t, "TR.TRSEQ"), "1:n holds");
        // the browser passes n:m (P-12): RELTYPE is not checked, the WARNING names the relationship
        try (var logs = LogCapture.of(MergeBuilder.class))
        {
            MergedTable browser = merge(
                    RelrecPartSpec.builder().cardinality(Cardinality.MANY_TO_MANY).build(), tu, one,
                    tr);
            assertEquals(3, browser.getRowCount());
            assertTrue(logs.anyMessageContains(
                    "disagrees with the 1:1 that RELTYPE states for" + " relationship R1 with TR"),
                    logs.records().toString());
        }
    }


    @Test
    void browserNaming_dropsStructuralKeys_renamesOnAClash()
    {
        IDataTable ae = table("AE", "STUDYID,DOMAIN,USUBJID,AESEQ:N,FAOBJ,FA_FAOBJ,FA_FAOBJ_2",
                "S1,AE,01-001,1,x,y,z");
        IDataTable fa = table("FA", "STUDYID,DOMAIN,USUBJID,FASEQ:N,FAOBJ", "S1,FA,01-001,1,OBJ");
        IDataTable rr = relrec("S1,AE,01-001,AESEQ,1,R1", "S1,FA,01-001,FASEQ,1,R1");
        MergedTable t = MergedTables.build(
                request(ae, rr, fa).relrec(RelrecPartSpec.builder().joinType(JoinType.LEFT).build())
                        .naming(MergeNaming.BROWSER).build());
        assertEquals(List.of("STUDYID", "DOMAIN", "USUBJID", "AESEQ", "FAOBJ", "FA_FAOBJ",
                "FA_FAOBJ_2", "FASEQ", "FA_FAOBJ_3"), columnNames(t));
        assertEquals("OBJ", text(t, 0, "FA_FAOBJ_3"));
    }


    @Test
    void includeUnmatchedDomains_false_leavesOutADomainNoRecordPairsWith()
    {
        IDataTable rr = relrec("S1,AE,01-001,AESEQ,1,R1", "S1,CM,01-001,CMSEQ,1,R1",
                "S1,AE,01-001,AESEQ,9,R2", "S1,LB,01-001,LBSEQ,1,R2");
        MergedTable with = merge(RelrecPartSpec.builder().joinType(JoinType.LEFT).build(), ae(), rr,
                cm(), lb());
        assertTrue(columnNames(with).contains("LB.LBTESTCD"));
        assertEquals(List.of(UNSUPPLIED, UNSUPPLIED), column(with, "LB.LBTESTCD"));
        MergedTable without = merge(RelrecPartSpec.builder().joinType(JoinType.LEFT)
                .includeUnmatchedDomains(false).build(), ae(), rr, cm(), lb());
        assertFalse(columnNames(without).contains("LB.LBTESTCD"));
        assertEquals(List.of("ASPIRIN", UNSUPPLIED), column(without, "CM.CMTRT"));
    }


    @Test
    void cardinality_overThePairsOfEachDomain()
    {
        IDataTable rr = relrec("S1,AE,01-001,AESEQ,1,R1", "S1,CM,01-001,CMSEQ,1,R1",
                "S1,CM,01-001,CMSEQ,2,R1");
        CardinalityViolationException ex = assertThrows(CardinalityViolationException.class,
                () -> merge(RelrecPartSpec.builder().cardinality(Cardinality.MANY_TO_ONE).build(),
                        ae(), rr, cm()));
        assertEquals("CM", ex.dataset());
        MergedTable ok = merge(
                RelrecPartSpec.builder().cardinality(Cardinality.ONE_TO_MANY).build(), ae(), rr,
                cm());
        assertEquals(2, ok.getRowCount());
        IDataTable rr2 = relrec("S1,AE,01-001,AESEQ,1,R1", "S1,CM,01-001,CMSEQ,1,R1",
                "S1,AE,01-001,AESEQ,2,R2", "S1,CM,01-001,CMSEQ,1,R2");
        assertThrows(CardinalityViolationException.class,
                () -> merge(RelrecPartSpec.builder().cardinality(Cardinality.ONE_TO_ONE).build(),
                        ae(), rr2, cm()));
    }


    @Test
    void relrecComposesWithAKeyedExpansion_mq11()
    {
        IDataTable dm = table("DM", "STUDYID,USUBJID,AGE:N", "S1,01-001,54", "S1,01-001,55");
        IDataTable rr = relrec("S1,AE,01-001,AESEQ,1,R1", "S1,CM,01-001,CMSEQ,1,R1",
                "S1,CM,01-001,CMSEQ,2,R1");
        MergedTable t = MergedTables.build(request(ae(), rr, cm(), dm)
                .keyed(KeyedMergeSpec.builder().qualifier("DM").key(KeyColumn.of("STUDYID"))
                        .key(KeyColumn.of("USUBJID")).build())
                .relrec(all()).build());
        assertEquals(4, t.getRowCount());
        assertEquals(List.of("54", "54", "55", "55"), column(t, "DM.AGE"));
        assertEquals(List.of("ASPIRIN", "PARACETAMOL", "ASPIRIN", "PARACETAMOL"),
                column(t, "CM.CMTRT"));
    }


    @Test
    void scanOffersExactlyWhatTheMergePairs()
    {
        IDataTable rr = relrec("S1,AE,01-001,AESEQ,1,R1", "S1,CM,01-001,CMSEQ,1,R1",
                "S1,LB,01-001,LBSEQ,1,R1", "S1,AE,01-001,AESEQ,2,R2", "S1,EX,01-001,EXSEQ,1,R2");
        RelrecLinks.RelrecScan scan = RelrecLinks.scan(rr, "AE");
        assertEquals(List.of("CM", "LB", "EX"), scan.selectable());
        assertTrue(scan.mixedSkipped().isEmpty());
        assertEquals(RelrecLinks.RelrecScan.empty(), RelrecLinks.scan(rr, null));
        assertEquals(RelrecLinks.RelrecScan.empty(),
                RelrecLinks.scan(table("RELREC", "RDOMAIN,USUBJID", "AE,01-001"), "AE"));
        assertEquals(RelrecLinks.Links.empty(),
                RelrecLinks.collect(table("RELREC", "RDOMAIN,RELID", "AE,R1"), "AE", null));
    }


    /**
     * H1 (W1 review), the RELREC shape: inner (the default) — AE seq 1 pairs with two CM records,
     * AE seq 2 with none, so the row count stays 2 while row 1 is AE seq 1's second pair. Before
     * the fix part 0 read AE seq 2 on row 1 beside CM seq 2.
     */
    @Test
    void h1_inner_oneRecordDoubled_oneDropped_everyPartReadsOneRecord()
    {
        IDataTable rr = relrec("S1,AE,01-001,AESEQ,1,R1", "S1,CM,01-001,CMSEQ,1,R1",
                "S1,CM,01-001,CMSEQ,2,R1");
        MergedTable t = merge(all(), ae(), rr, cm());
        assertEquals(2, t.getRowCount());
        assertEquals(List.of("1", "1"), column(t, "AESEQ"));
        assertEquals(List.of("HEADACHE", "HEADACHE"), column(t, "AETERM"));
        assertEquals(List.of("ASPIRIN", "PARACETAMOL"), column(t, "CM.CMTRT"));
        assertEquals(List.of(0L, 0L), List.of(t.getRealRowIndex(0), t.getRealRowIndex(1)));
        assertTrue(t.isRowMapped());
    }


    private static RelrecPartSpec left()
    {
        return RelrecPartSpec.builder().joinType(JoinType.LEFT).build();
    }


    /**
     * M1 (T2 review): a split FA dataset's dataset-level relationship names the DATASET
     * ({@code FAMH}), not the domain (SDTMIG 3.4 sec. 4.1.7 rule 8); the merge compared
     * {@code RDOMAIN} with the primary's domain only and never linked it. The primary answers to
     * its domain and to its dataset name, on both link shapes (one code path).
     */
    @Test
    void m1_splitFa_aRelrecRowNamingThePrimarysDatasetName_links()
    {
        IDataTable famh = table("FAMH", "STUDYID,DOMAIN,USUBJID,FASEQ:N,FALNKID,FAOBJ",
                "S1,FA,01-001,1,L1,ASTHMA", "S1,FA,01-001,2,L9,RASH");
        IDataTable mh = table("MH", "STUDYID,DOMAIN,USUBJID,MHSEQ:N,MHLNKID,MHTERM",
                "S1,MH,01-001,1,L1,ASTHMA");
        MergedTable dataset = merge(left(), famh,
                relrec("S1,FAMH,,FALNKID,,R1", "S1,MH,,MHLNKID,,R1"), mh);
        assertEquals(List.of("ASTHMA", UNSUPPLIED), column(dataset, "MH.MHTERM"));
        MergedTable record = merge(left(), famh,
                relrec("S1,FAMH,01-001,FASEQ,2,R2", "S1,MH,01-001,MHSEQ,1,R2"), mh);
        assertEquals(List.of(UNSUPPLIED, "ASTHMA"), column(record, "MH.MHTERM"));
        MergedTable domain = merge(left(), famh, relrec("S1,FA,,FALNKID,,R1", "S1,MH,,MHLNKID,,R1"),
                mh);
        assertEquals(List.of("ASTHMA", UNSUPPLIED), column(domain, "MH.MHTERM"),
                "the domain still links");
        // the planted control: a name that is neither the domain nor the dataset links nothing
        MergedTable other = merge(left(), famh,
                relrec("S1,FAXX,,FALNKID,,R1", "S1,MH,,MHLNKID,,R1"), mh);
        assertFalse(columnNames(other).contains("MH.MHTERM"));
    }


    /**
     * L1 (T2 review): the RELREC link value canonicalised numeric-looking text whatever the
     * column's type ({@code "01"} paired with {@code "1"} in a character column), unlike the SUPP
     * and Child pointers (§3.5.2). The token is normalised by the {@code IDVAR} column's type on
     * each side ({@code JoinToken.normalize}): a character column compares the stripped text.
     */
    @Test
    void l1_linkValuesCompareByTheIdvarColumnsType_likeSuppAndChild()
    {
        IDataTable ae = table("AE", "STUDYID,DOMAIN,USUBJID,AESEQ:N,AESPID,AETERM",
                "S1,AE,01-001,1,1,HEADACHE");
        IDataTable cm = table("CM", "STUDYID,DOMAIN,USUBJID,CMSEQ:N,CMSPID,CMTRT",
                "S1,CM,01-001,1,01,ASPIRIN");
        // record-level, a character column: "01" is not "1"
        MergedTable character = merge(left(), ae,
                relrec("S1,AE,01-001,AESPID,01,R1", "S1,CM,01-001,CMSPID,01,R1"), cm);
        assertEquals(List.of(UNSUPPLIED), column(character, "CM.CMTRT"));
        // record-level, a numeric column: 1.0 and 01 are 1 (the control)
        MergedTable numeric = merge(left(), ae,
                relrec("S1,AE,01-001,AESEQ,1.0,R1", "S1,CM,01-001,CMSEQ,01,R1"), cm);
        assertEquals(List.of("ASPIRIN"), column(numeric, "CM.CMTRT"));
        // dataset-level, character columns: AESPID "1" and CMSPID "01" are not equal
        MergedTable dataset = merge(left(), ae, relrec("S1,AE,,AESPID,,R1", "S1,CM,,CMSPID,,R1"),
                cm);
        assertEquals(List.of(UNSUPPLIED), column(dataset, "CM.CMTRT"));
        // dataset-level, character columns: the stripped text is equal (the control)
        IDataTable cm2 = table("CM", "STUDYID,DOMAIN,USUBJID,CMSEQ:N,CMSPID,CMTRT",
                "S1,CM,01-001,1, 1 ,ASPIRIN");
        MergedTable stripped = merge(left(), ae, relrec("S1,AE,,AESPID,,R1", "S1,CM,,CMSPID,,R1"),
                cm2);
        assertEquals(List.of("ASPIRIN"), column(stripped, "CM.CMTRT"));
    }


    /**
     * L3 (T2 review), P-1: a related domain RELREC names but the resolver does not supply must
     * never empty a record — its reads are not-supplied. Under {@code inner} a record whose only
     * relationship led to the unsupplied domain was dropped, and {@code RELREC._matched_} carried
     * "this row holds a related record" instead of "the record has a relationship" (P-14): a record
     * is matched when a RELREC row addresses it, whether or not its partner is supplied.
     */
    @Test
    void l3_p1_inner_anUnresolvedRelatedDomain_keepsTheRecord_readsNotSupplied()
    {
        IDataTable rr = relrec("S1,AE,01-001,AESEQ,1,R1", "S1,XX,01-001,XXSEQ,1,R1",
                "S1,AE,01-001,AESEQ,2,R2", "S1,CM,01-001,CMSEQ,1,R2");
        MergedTable t = MergedTables
                .build(request(ae(), rr, cm()).relrec(all()).matchedFlags(true).build());
        assertEquals(List.of(new UnresolvedDataset(MergeKind.RELREC, "XX")),
                t.unresolvedDatasets());
        assertEquals(List.of("1", "2"), column(t, "AESEQ"),
                "inner: AE seq 1 has a relationship (with XX) and is kept");
        assertEquals(List.of(UNSUPPLIED, "ASPIRIN"), column(t, "CM.CMTRT"));
        assertEquals(List.of("false", "true"), column(t, "CM._matched_"));
        assertEquals(List.of("true", "true"), column(t, "RELREC._matched_"));
        // a dangling link (CM seq 9 does not exist) is a relationship too: kept, CM not supplied
        IDataTable dangling = relrec("S1,AE,01-001,AESEQ,1,R1", "S1,CM,01-001,CMSEQ,9,R1");
        MergedTable d = MergedTables
                .build(request(ae(), dangling, cm()).relrec(all()).matchedFlags(true).build());
        assertEquals(List.of("1"), column(d, "AESEQ"));
        assertEquals(List.of(UNSUPPLIED), column(d, "CM.CMTRT"));
        assertEquals(List.of("false"), column(d, "CM._matched_"));
        assertEquals(List.of("true"), column(d, "RELREC._matched_"));
        // the control: a record no RELREC row addresses is still dropped (AE seq 2)
        assertEquals(1, d.getRowCount());
    }


    /**
     * M2 (W1 review): under the browser's setting ({@code includeUnmatchedDomains(false)}) a
     * related domain whose only link names a column it lacks has no pairs — its issue was dropped
     * with the part. It must still be published, and the domain's columns carry it so the browser
     * (which reads {@code MERGE_ERROR} from the column metadata) warns.
     */
    @Test
    void m2_aDomainWithAnIssueButNoPairs_surfacesItUnderTheBrowserSetting()
    {
        IDataTable rr = relrec("S1,AE,01-001,AESEQ,1,R1", "S1,CM,01-001,CMGRPID,1,R1");
        for (boolean includeUnmatched : new boolean[]
        {
                true, false
        })
        {
            MergedTable t = MergedTables
                    .build(request(ae(), rr, cm()).primaryDomain("AE").naming(MergeNaming.BROWSER)
                            .relrec(RelrecPartSpec.builder().joinType(JoinType.LEFT)
                                    .includeUnmatchedDomains(includeUnmatched).build())
                            .build());
            assertEquals(1, t.issues().size(), "includeUnmatched=" + includeUnmatched);
            assertTrue(t.issues().get(0).message().contains("CMGRPID"),
                    t.issues().get(0).message());
            assertEquals(List.of(UNSUPPLIED, UNSUPPLIED), column(t, "CMTRT"));
            assertEquals(t.issues().get(0).message(),
                    t.getMetaData().getColumn("CMTRT").getMetaData(MergeMeta.MERGE_ERROR));
        }
    }

    // ---- the addressed set (P-14) over every link shape, read through RELREC._matched_ ----


    private static MergedTable leftWithFlags(IDataTable aPrimary, IDataTable aRelrec,
            IDataTable... aRelated)
    {
        IDataTable[] others = new IDataTable[aRelated.length + 1];
        others[0] = aRelrec;
        System.arraycopy(aRelated, 0, others, 1, aRelated.length);
        return MergedTables
                .build(request(aPrimary, others).relrec(left()).matchedFlags(true).build());
    }


    /**
     * A link naming a study addresses that study's record only: the primary holds the same subject
     * and sequence number in two studies, RELREC names {@code S1}. Both link shapes.
     */
    @Test
    void addressed_aLinkNamingAStudy_addressesThatStudysRecordOnly()
    {
        IDataTable ae = table("AE", "STUDYID,DOMAIN,USUBJID,AESEQ:N,AELNKID", "S1,AE,01-001,1,L1",
                "S2,AE,01-001,1,L1");
        IDataTable cm = table("CM", "STUDYID,DOMAIN,USUBJID,CMSEQ:N,CMLNKID,CMTRT",
                "S1,CM,01-001,1,L1,ASPIRIN");
        MergedTable record = leftWithFlags(ae,
                relrec("S1,AE,01-001,AESEQ,1,R1", "S1,CM,01-001,CMSEQ,1,R1"), cm);
        assertEquals(List.of("true", "false"), column(record, "RELREC._matched_"));
        assertEquals(List.of("ASPIRIN", UNSUPPLIED), column(record, "CM.CMTRT"));
        MergedTable dataset = leftWithFlags(ae, relrec("S1,AE,,AELNKID,,R1", "S1,CM,,CMLNKID,,R1"),
                cm);
        assertEquals(List.of("true", "false"), column(dataset, "RELREC._matched_"));
        assertEquals(List.of("ASPIRIN", UNSUPPLIED), column(dataset, "CM.CMTRT"));
        // the control: a study the primary does not hold addresses nothing
        MergedTable none = leftWithFlags(ae, relrec("S9,AE,,AELNKID,,R1", "S9,CM,,CMLNKID,,R1"),
                cm);
        assertEquals(List.of("false", "false"), column(none, "RELREC._matched_"));
    }


    /** A link naming no study ({@code STUDYID} blank) addresses the record in every study. */
    @Test
    void addressed_aLinkNamingNoStudy_addressesEveryStudy()
    {
        IDataTable ae = table("AE", "STUDYID,DOMAIN,USUBJID,AESEQ:N,AELNKID", "S1,AE,01-001,1,L1",
                "S2,AE,01-001,1,L1", "S2,AE,01-001,2,L2");
        IDataTable cm = table("CM", "STUDYID,DOMAIN,USUBJID,CMSEQ:N,CMLNKID,CMTRT",
                "S1,CM,01-001,1,L1,ASPIRIN");
        MergedTable record = leftWithFlags(ae,
                relrec(",AE,01-001,AESEQ,1,R1", ",CM,01-001,CMSEQ,1,R1"), cm);
        assertEquals(List.of("true", "true", "false"), column(record, "RELREC._matched_"));
        assertEquals(List.of("ASPIRIN", UNSUPPLIED, UNSUPPLIED), column(record, "CM.CMTRT"),
                "the pairs still join within the study");
        MergedTable dataset = leftWithFlags(ae, relrec(",AE,,AELNKID,,R1", ",CM,,CMLNKID,,R1"), cm);
        assertEquals(List.of("true", "true", "true"), column(dataset, "RELREC._matched_"));
        assertEquals(List.of("ASPIRIN", UNSUPPLIED, UNSUPPLIED), column(dataset, "CM.CMTRT"));
    }


    /**
     * A record-level link whose RELREC row names no subject ({@code USUBJID} blank) addresses the
     * records with {@code IDVAR == IDVARVAL} in every subject (the scan); the pairs join within the
     * subject.
     */
    @Test
    void addressed_aRecordLevelLinkNamingNoSubject_addressesEverySubjectsRecord()
    {
        IDataTable ae = table("AE", "STUDYID,DOMAIN,USUBJID,AESEQ:N,AETERM", "S1,AE,01-001,1,HEAD",
                "S1,AE,01-001,2,NAUSEA", "S1,AE,01-002,1,RASH");
        IDataTable cm = table("CM", "STUDYID,DOMAIN,USUBJID,CMSEQ:N,CMTRT",
                "S1,CM,01-001,1,ASPIRIN", "S1,CM,01-002,1,CREAM");
        MergedTable t = leftWithFlags(ae, relrec("S1,AE,,AESEQ,1,R1", "S1,CM,,CMSEQ,1,R1"), cm);
        assertEquals(List.of("true", "false", "true"), column(t, "RELREC._matched_"));
        assertEquals(List.of("ASPIRIN", UNSUPPLIED, "CREAM"), column(t, "CM.CMTRT"));
    }


    /**
     * A dataset-level link whose RELREC row names a subject addresses that subject's records only
     * (the scan, filtered to the subject), not every record carrying a value in {@code IDVAR}.
     */
    @Test
    void addressed_aDatasetLevelLinkNamingASubject_addressesThatSubjectOnly()
    {
        IDataTable ae = table("AE", "STUDYID,DOMAIN,USUBJID,AELNKID,AETERM", "S1,AE,01-001,L1,HEAD",
                "S1,AE,01-002,L1,RASH", "S1,AE,01-001,L2,NAUSEA");
        IDataTable fa = table("FA", "STUDYID,DOMAIN,USUBJID,FALNKID,FAOBJ", "S1,FA,01-001,L1,A",
                "S1,FA,01-002,L1,B");
        MergedTable t = leftWithFlags(ae,
                relrec("S1,AE,01-001,AELNKID,,R1", "S1,FA,01-001,FALNKID,,R1"), fa);
        assertEquals(List.of("true", "false", "true"), column(t, "RELREC._matched_"));
        assertEquals(List.of("A", UNSUPPLIED, UNSUPPLIED), column(t, "FA.FAOBJ"),
                "L2 has no FA record; 01-002 is outside the link's subject");
    }


    /**
     * The {@code IDVAR} column of the primary at column 0, numeric: the link value is normalised by
     * the column's type ({@code 1.0} is {@code 1}), the record is addressed and paired.
     */
    @Test
    void addressed_theIdvarColumnAtColumnZero_isNumericAndAddressed()
    {
        IDataTable ae = table("AE", "AESEQ:N,STUDYID,DOMAIN,USUBJID,AETERM", "1,S1,AE,01-001,HEAD",
                "2,S1,AE,01-001,NAUSEA");
        MergedTable t = leftWithFlags(ae,
                relrec("S1,AE,01-001,AESEQ,1.0,R1", "S1,CM,01-001,CMSEQ,1,R1"), cm());
        assertEquals(List.of("true", "false"), column(t, "RELREC._matched_"));
        assertEquals(List.of("ASPIRIN", UNSUPPLIED), column(t, "CM.CMTRT"));
        MergedTable dataset = leftWithFlags(
                table("AE", "AELNKID:N,STUDYID,DOMAIN,USUBJID", "1,S1,AE,01-001", "7,S1,AE,01-001"),
                relrec("S1,AE,,AELNKID,,R1", "S1,CM,,CMLNKID,,R1"),
                table("CM", "STUDYID,DOMAIN,USUBJID,CMLNKID:N,CMTRT", "S1,CM,01-001,1,ASPIRIN"));
        assertEquals(List.of("true", "true"), column(dataset, "RELREC._matched_"));
        assertEquals(List.of("ASPIRIN", UNSUPPLIED), column(dataset, "CM.CMTRT"));
    }


    /**
     * A primary without {@code USUBJID} and a dataset-level link naming no subject: nothing to join
     * within, so the domain is flagged (OD-7), nothing is addressed, and the merge completes.
     */
    @Test
    void addressed_aPrimaryWithoutUsubjid_isFlagged_andAddressesNothing()
    {
        IDataTable ae = table("AE", "STUDYID,DOMAIN,AELNKID,AETERM", "S1,AE,L1,HEAD");
        IDataTable fa = table("FA", "STUDYID,DOMAIN,USUBJID,FALNKID,FAOBJ", "S1,FA,01-001,L1,A");
        MergedTable t = leftWithFlags(ae, relrec("S1,AE,,AELNKID,,R1", "S1,FA,,FALNKID,,R1"), fa);
        assertEquals(List.of("false"), column(t, "RELREC._matched_"));
        assertEquals(List.of(UNSUPPLIED), column(t, "FA.FAOBJ"));
        assertEquals(1, t.issues().size());
        assertEquals(
                "RELREC names no subject identifier for AE in its relationship with FA, so"
                        + " the link joins within USUBJID, which it does not have (RELREC rows 1)",
                t.issues().get(0).message());
    }


    /** Two issues of one related domain are one {@link MergeIssue}: messages and rows joined. */
    @Test
    void twoIssuesOfOneDomain_areReportedAsOne()
    {
        IDataTable rr = relrec("S1,AE,01-001,AEGRPID,1,R1", "S1,CM,01-001,CMGRPID,1,R1");
        MergedTable t = merge(left(), ae(), rr, cm());
        assertEquals(1, t.issues().size());
        MergeIssue issue = t.issues().get(0);
        assertEquals("RELREC names column CMGRPID of related domain CM, which CM does not have"
                + " (RELREC rows 2); RELREC names column AEGRPID of AE for its relationship with"
                + " CM, which it does not have (RELREC rows 1)", issue.message());
        assertEquals(List.of(1L, 0L), issue.sourceRows());
    }


    /** The RELREC flag column is its own part: the part's columns are exactly that column. */
    @Test
    void theRelrecFlagColumn_isItsOwnPart()
    {
        IDataTable rr = relrec("S1,AE,01-001,AESEQ,1,R1", "S1,CM,01-001,CMSEQ,1,R1");
        MergedTable t = leftWithFlags(ae(), rr, cm());
        int flag = t.getMetaData().getColumnIndex("RELREC._matched_");
        assertTrue(flag >= 0);
        MergedPart part = t.partOf(flag);
        assertEquals(MergeKind.RELREC, part.kind());
        assertEquals("RELREC", part.qualifier());
        assertEquals(flag, part.firstColumn());
        assertEquals(1, part.columnCount());
        assertEquals(flag, part.matchedColumn());
    }


    /**
     * The pairs are ordered by primary record before the rows are built: R1 links AE seq 2 with CM
     * seq 1, R2 links AE seq 1 with CM seq 2 — in RELREC order the second record's pair comes
     * first, the merged rows still follow the primary.
     */
    @Test
    void pairs_followThePrimaryOrder_whateverTheRelrecOrder()
    {
        IDataTable rr = relrec("S1,AE,01-001,AESEQ,2,R1", "S1,CM,01-001,CMSEQ,1,R1",
                "S1,AE,01-001,AESEQ,1,R2", "S1,CM,01-001,CMSEQ,2,R2");
        MergedTable t = merge(all(), ae(), rr, cm());
        assertEquals(List.of("1", "2"), column(t, "AESEQ"));
        assertEquals(List.of("PARACETAMOL", "ASPIRIN"), column(t, "CM.CMTRT"));
        assertEquals(List.of(0L, 1L), List.of(t.getRealRowIndex(0), t.getRealRowIndex(1)));
    }


    /**
     * A pair two relationships share is one row, and the rows after it are intact: R1 pairs AE seq
     * 1 with CM seq 1; R2 pairs it with CM seq 1 again and with CM seq 2.
     */
    @Test
    void aPairSharedByTwoRelationships_isOneRow_theNextRowIntact()
    {
        IDataTable rr = relrec("S1,AE,01-001,AESEQ,1,R1", "S1,CM,01-001,CMSEQ,1,R1",
                "S1,AE,01-001,AESEQ,1,R2", "S1,CM,01-001,CMSEQ,1,R2", "S1,CM,01-001,CMSEQ,2,R2");
        MergedTable t = merge(all(), ae(), rr, cm());
        assertEquals(List.of("ASPIRIN", "PARACETAMOL"), column(t, "CM.CMTRT"));
        assertEquals(List.of("1", "1"), column(t, "AESEQ"));
    }


    /**
     * OD-5, one-sided {@code RELTYPE}: {@code ONE} on the primary's row alone is {@code 1:n} (two
     * primary records may not share a related record), on the related row alone {@code n:1}; the
     * message names the records by their 1-based rows.
     */
    @Test
    void oneSidedReltype_isCheckedOnThatSide_andNamesTheRows()
    {
        IDataTable tu = table("TU", "STUDYID,DOMAIN,USUBJID,TUSEQ:N,TULNKID", "S1,TU,01-001,1,L1",
                "S1,TU,01-001,2,L1");
        IDataTable tr = table("TR", "STUDYID,DOMAIN,USUBJID,TRSEQ:N,TRLNKID", "S1,TR,01-001,1,L1",
                "S1,TR,01-001,2,L1");
        String header = "STUDYID,RDOMAIN,USUBJID,IDVAR,IDVARVAL,RELTYPE,RELID";
        IDataTable primaryOne = table("RELREC", header, "S1,TU,,TULNKID,,ONE,R1",
                "S1,TR,,TRLNKID,,,R1");
        CardinalityViolationException left = assertThrows(CardinalityViolationException.class,
                () -> merge(all(), tu, primaryOne, tr));
        assertEquals("the primary dataset", left.dataset());
        assertEquals(
                "Cardinality 1:n: the primary dataset has duplicate key (primary records"
                        + " related to TR record 1 in relationship R1) at rows 1 and 2",
                left.getMessage());
        IDataTable relatedOne = table("RELREC", header, "S1,TU,,TULNKID,,,R1",
                "S1,TR,,TRLNKID,,ONE,R1");
        CardinalityViolationException right = assertThrows(CardinalityViolationException.class,
                () -> merge(all(), tu, relatedOne, tr));
        assertEquals("TR", right.dataset());
        assertEquals("Cardinality n:1: TR has duplicate key (TR records related to primary record"
                + " 1 in relationship R1) at rows 1 and 2", right.getMessage());
        // the control: no RELTYPE at all is n:m, four rows
        IDataTable none = table("RELREC", header, "S1,TU,,TULNKID,,,R1", "S1,TR,,TRLNKID,,,R1");
        assertEquals(4, merge(all(), tu, none, tr).getRowCount());
    }


    private static IDataTable mixedRelrec(int aRelationships)
    {
        String[] rows = new String[2 * aRelationships];
        for (int i = 0; i < aRelationships; i++)
        {
            boolean recordLevel = i % 2 == 0;
            rows[2 * i] = "S1,AE,01-001,AESEQ," + (recordLevel ? "1" : "") + ",R" + i;
            rows[2 * i + 1] = "S1,FA,01-001,FASEQ," + (recordLevel ? "1" : "") + ",R" + i;
        }
        return relrec(rows);
    }


    /** The RELREC rows an issue lists are capped at 20, then {@code ...}. */
    @Test
    void anIssuesRowList_isCappedAtTwenty()
    {
        IDataTable ae = table("AE", "STUDYID,DOMAIN,USUBJID,AESEQ:N", "S1,AE,01-001,1");
        IDataTable fa = table("FA", "STUDYID,DOMAIN,USUBJID,FASEQ:N,FAOBJ", "S1,FA,01-001,1,A");
        StringBuilder twenty = new StringBuilder();
        for (int i = 0; i < 20; i++)
        {
            twenty.append(i > 0 ? ", " : "").append(2 * i + 2);
        }
        MergedTable exact = merge(left(), ae, mixedRelrec(20), fa);
        assertTrue(exact.issues().get(0).message().endsWith("(RELREC rows " + twenty + ")"),
                exact.issues().get(0).message());
        MergedTable over = merge(left(), ae, mixedRelrec(21), fa);
        assertTrue(over.issues().get(0).message().endsWith("(RELREC rows " + twenty + ", ...)"),
                over.issues().get(0).message());
        assertEquals(21, over.issues().get(0).sourceRows().size());
    }

    // ---- EF2: a dataset-level link never pairs a blank link value
    // (PLAN-corej-engine-followups-0e) ----


    /** AE and FA with one populated link value each and two records per table without one. */
    private static IDataTable aeWithBlankLinks()
    {
        return table("AE", "STUDYID,DOMAIN,USUBJID,AESEQ:N,AELNKID,AETERM",
                "S1,AE,01-001,1,L1,HEADACHE", "S1,AE,01-001,2,,NAUSEA", "S1,AE,01-002,1,,RASH");
    }


    private static IDataTable faWithBlankLinks()
    {
        return table("FA", "STUDYID,DOMAIN,USUBJID,FASEQ:N,FALNKGRP,FAOBJ", "S1,FA,01-001,1,L1,SEV",
                "S1,FA,01-001,2,,REL", "S1,FA,01-002,1,,SEV");
    }


    /**
     * {@code PLAN-corej-engine-followups-0e} EF2 (a) (owner 2026-10-23; the register row <i>"A
     * RELREC dataset-level link never pairs a blank link value"</i>): SDTMIG 3.4 §8.3 relates the
     * records that have the same value of {@code IDVAR} within {@code USUBJID} — a record whose
     * link variable is blank takes part in no relationship. The <b>indexed</b> path (a blank RELREC
     * {@code USUBJID}): the AE records without an {@code AELNKID} pair with nothing — not with the
     * FA records that are blank too — are not addressed ({@code RELREC._matched_} false, P-14), and
     * stay in the view unmatched: no row is removed ({@code JKM R4} holds).
     */
    @Test
    void ef2_indexedDatasetLevelLink_aBlankLinkValuePairsNothingAndIsNotAddressed()
    {
        MergedTable t = leftWithFlags(aeWithBlankLinks(),
                relrec("S1,AE,,AELNKID,,R1", "S1,FA,,FALNKGRP,,R1"), faWithBlankLinks());
        assertEquals(List.of("1", "2", "1"), column(t, "AESEQ"), "left: every record stays");
        assertEquals(List.of("SEV", UNSUPPLIED, UNSUPPLIED), column(t, "FA.FAOBJ"),
                "L1 pairs L1; a blank link value pairs nothing, not even another blank");
        assertEquals(List.of("true", "false", "false"), column(t, "RELREC._matched_"),
                "a record without a link value is not addressed");
        assertEquals(List.of("true", "false", "false"), column(t, "FA._matched_"));
        assertTrue(t.issues().isEmpty());
        // the same link naming no study takes the all-keys arm of the indexed path
        MergedTable anyStudy = leftWithFlags(aeWithBlankLinks(),
                relrec(",AE,,AELNKID,,R1", ",FA,,FALNKGRP,,R1"), faWithBlankLinks());
        assertEquals(List.of("SEV", UNSUPPLIED, UNSUPPLIED), column(anyStudy, "FA.FAOBJ"));
        assertEquals(List.of("true", "false", "false"), column(anyStudy, "RELREC._matched_"));
    }


    /**
     * The <b>scan</b> path: a subject-scoped dataset-level link (RELREC {@code USUBJID} populated,
     * {@code IDVARVAL} blank) takes {@code joinByScan}, and {@code addressPrimary} its scan arm — a
     * blank link value forms no key there either, on either side.
     */
    @Test
    void ef2_scannedDatasetLevelLink_aBlankLinkValuePairsNothingAndIsNotAddressed()
    {
        MergedTable t = leftWithFlags(aeWithBlankLinks(),
                relrec("S1,AE,01-001,AELNKID,,R1", "S1,FA,01-001,FALNKGRP,,R1"),
                faWithBlankLinks());
        assertEquals(List.of("SEV", UNSUPPLIED, UNSUPPLIED), column(t, "FA.FAOBJ"),
                "L1 pairs L1 within the subject; the blank link value of 01-001 pairs nothing");
        assertEquals(List.of("true", "false", "false"), column(t, "RELREC._matched_"));
        assertTrue(t.issues().isEmpty());
    }


    /**
     * The control: a record-level link (both {@code IDVARVAL}s populated) is untouched — it pairs
     * the two records its values name whatever their link columns hold ({@code JKM R4} / {@code R5}
     * stand for record-level RELREC), and a record-level link is what makes the blank-linked AE
     * record addressed.
     */
    @Test
    void ef2_recordLevelLinksAreUnchanged()
    {
        MergedTable t = leftWithFlags(aeWithBlankLinks(),
                relrec("S1,AE,01-001,AESEQ,2,R1", "S1,FA,01-001,FASEQ,2,R1"), faWithBlankLinks());
        assertEquals(List.of(UNSUPPLIED, "REL", UNSUPPLIED), column(t, "FA.FAOBJ"),
                "AE seq 2 (blank AELNKID) is related to FA seq 2 by the record-level link");
        assertEquals(List.of("false", "true", "false"), column(t, "RELREC._matched_"));
    }


    /**
     * Under the RELREC entry's default {@code inner} join a record whose dataset-level link value
     * is blank is not addressed, so it leaves the merged view like any record no RELREC row
     * addresses (EF2 (a) decides the pairing; the join type decides what an unaddressed record does
     * — the review item of PLAN-corej-engine-followups-0e, 2026-10-24). The other domain's records
     * are untouched: the blank-linked FA records are simply never paired.
     */
    @Test
    void ef2_underInnerABlankLinkedRecordLeavesTheView()
    {
        MergedTable t = MergedTables.build(
                request(aeWithBlankLinks(), relrec("S1,AE,,AELNKID,,R1", "S1,FA,,FALNKGRP,,R1"),
                        faWithBlankLinks()).relrec(all()).matchedFlags(true).build());
        assertEquals(1, t.getRowCount(), "only the record with a link value stays");
        assertEquals(List.of("1"), column(t, "AESEQ"));
        assertEquals(List.of("SEV"), column(t, "FA.FAOBJ"), "L1 pairs L1, nothing else");
        assertEquals(List.of("true"), column(t, "RELREC._matched_"));
        assertEquals(List.of("true"), column(t, "FA._matched_"));
        assertEquals(0L, t.getRealRowIndex(0));
        assertTrue(t.issues().isEmpty());
    }

    // ---- DL9 / DL-Q3: the RELREC flag when no related domain resolves ----


    /**
     * DL9 / DL-Q3 (a) ({@code PLAN-bugfix-datatable-formats-leftovers}, handed to
     * {@code PLAN-corej-engine-followups-0e}; by the never-null doctrine): the
     * {@code RELREC._matched_} flag is published whenever flags are requested — "not addressed" is
     * a value, never an absent column — also when <b>no</b> related domain resolves, where the
     * builder used to publish nothing. Its per-row value stays P-14's (T2 review L3): a record a
     * RELREC row addresses is matched although its partner domain is unsupplied; a record no row
     * addresses is {@code false} — so with no addressed record every row is {@code false}.
     */
    @Test
    void dl9_theRelrecFlagIsPublishedWhenNoRelatedDomainResolves()
    {
        IDataTable rr = relrec("S1,AE,01-001,AESEQ,1,R1", "S1,XX,01-001,XXSEQ,1,R1");
        MergedTable t = MergedTables
                .build(request(ae(), rr).relrec(left()).matchedFlags(true).build());
        assertEquals(List.of(new UnresolvedDataset(MergeKind.RELREC, "XX")),
                t.unresolvedDatasets());
        assertTrue(t.getMetaData().getColumnIndex("RELREC._matched_") >= 0,
                "the flag column exists although no related domain resolved: " + columnNames(t));
        assertEquals(List.of("true", "false"), column(t, "RELREC._matched_"),
                "AE seq 1 is addressed by the link to the unsupplied XX (P-14), seq 2 by none");
        assertEquals(MergeKind.RELREC,
                t.partOf(t.getMetaData().getColumnIndex("RELREC._matched_")).kind());
        // no record addressed at all (the link names a sequence AE does not carry): every row
        // FALSE, the column still there
        IDataTable none = relrec("S1,AE,01-001,AESEQ,9,R1", "S1,XX,01-001,XXSEQ,1,R1");
        MergedTable n = MergedTables
                .build(request(ae(), none).relrec(left()).matchedFlags(true).build());
        assertEquals(List.of("false", "false"), column(n, "RELREC._matched_"));
        // flags not requested: nothing is published, as before
        MergedTable plain = MergedTables.build(request(ae(), none).relrec(left()).build());
        assertTrue(plain.getMetaData().getColumnIndex("RELREC._matched_") < 0);
    }
}
