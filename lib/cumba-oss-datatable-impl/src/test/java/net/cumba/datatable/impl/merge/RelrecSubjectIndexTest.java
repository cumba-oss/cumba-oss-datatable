package net.cumba.datatable.impl.merge;

// OSS-IDENTITY datatable-merge: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static net.cumba.datatable.impl.merge.MergeFixtures.table;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.merge.MergeStandard;
import net.cumba.datatable.merge.RelrecLinks;
import net.cumba.datatable.values.IDataValue;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * The RELREC subject index ({@code PLAN-feature-merged-table-performance} P1d): a scanned side that
 * names its subject reads only the rows of that subject instead of every row. The full scan is the
 * oracle —
 * {@link RelrecPairer#resolve(RelrecLinks.Links, IDataTable, net.cumba.datatable.merge.DatasetResolver, boolean)
 * resolve(…, false)} — and the two must give the same pairing (same pairs in the same order, same
 * addressed rows, same issues) over hand fixtures and over random tables with missing and blank
 * subjects, several studies, a RELREC row naming another study, record- and dataset-level links,
 * several subject identifiers.
 */
class RelrecSubjectIndexTest
{

    /** A wrapper that counts the cells of each column it hands out; reads the boxing way. */
    private static final class Counting implements IDataTable
    {

        private final IDataTable base;

        private final int[] reads;

        Counting(IDataTable aBase)
        {
            base = aBase;
            reads = new int[aBase.getColumnCount()];
        }


        @Override
        public DataTableMeta getMetaData()
        {
            return base.getMetaData();
        }


        @Override
        public long getRowCount()
        {
            return base.getRowCount();
        }


        @Override
        public @Nullable Object getValue(long aRow, int aColumn)
        {
            return base.getValue(aRow, aColumn);
        }


        @Override
        public IDataValue getDataValue(long aRow, int aColumn)
        {
            reads[aColumn]++;
            return base.getDataValue(aRow, aColumn);
        }


        int readsOf(String aColumn)
        {
            return reads[getColumnIndex(aColumn)];
        }
    }

    private static RelrecPairer.Pairing pair(IDataTable aRelrec, IDataTable aPrimary,
            Map<String, IDataTable> aRelated, boolean aSubjectIndex)
    {
        RelrecLinks.Links links = RelrecLinks.collect(aRelrec, "AE", null, MergeStandard.SDTM);
        return RelrecPairer.resolve(links, aPrimary, aRelated::get, aSubjectIndex);
    }


    /** The subject index answers exactly the full scan's pairing. */
    private static void assertSameAsTheScan(IDataTable aRelrec, IDataTable aPrimary,
            Map<String, IDataTable> aRelated, String aWhere)
    {
        RelrecPairer.Pairing scan = pair(aRelrec, aPrimary, aRelated, false);
        RelrecPairer.Pairing indexed = pair(aRelrec, aPrimary, aRelated, true);
        assertEquals(scan.pairs(), indexed.pairs(), aWhere + ": pairs");
        assertEquals(scan.addressed(), indexed.addressed(), aWhere + ": addressed rows");
        assertEquals(scan.issues(), indexed.issues(), aWhere + ": issues");
        assertEquals(scan.rdomains(), indexed.rdomains(), aWhere + ": related domains");
        assertEquals(scan.unresolvedDomains(), indexed.unresolvedDomains(),
                aWhere + ": unresolved");
        assertEquals(scan.mixedSkipped(), indexed.mixedSkipped(), aWhere + ": mixed");
    }

    private static final String RELREC = "STUDYID,RDOMAIN,USUBJID,APID,POOLID,IDVAR,IDVARVAL,RELTYPE,RELID";

    /**
     * Hand fixtures: the sdtm-big shape (subject-scoped dataset-level), a blank-subject
     * record-level link, a RELREC row naming another study, a device-of-subject link (two subject
     * identifiers), a subject the primary does not hold, and a missing subject cell.
     */
    @Test
    void handFixtures_pairAsTheScan()
    {
        IDataTable ae = table("AE", "STUDYID,USUBJID,APID,AELNKID,AESEQ:N", "S1,U1,,L1,1",
                "S1,U2,,L2,2", "S1,U1,,L3,3", "S2,U1,,L1,4", "S1,<MIS>,,L1,5", "S1,U3,A1,L1,6",
                "S1,U2,,,7");
        IDataTable ds = table("DS", "STUDYID,USUBJID,APID,DSLNKID,DSSEQ:N", "S1,U1,,L1,1",
                "S1,U2,,L2,2", "S2,U1,,L1,3", "S1,U3,A1,L1,4", "S1,U1,,L3,5", "S1,U9,,L1,6");
        Map<String, IDataTable> related = Map.of("DS", ds);
        List<IDataTable> relrecs = List.of(
                table("RELREC", RELREC, "S1,AE,U1,,,AELNKID,,ONE,R1", "S1,DS,U1,,,DSLNKID,,ONE,R1",
                        "S1,AE,U2,,,AELNKID,,ONE,R1", "S1,DS,U2,,,DSLNKID,,ONE,R1"),
                table("RELREC", RELREC, "S1,AE,,,,AESEQ,1,ONE,R2", "S1,DS,,,,DSSEQ,1,ONE,R2"),
                table("RELREC", RELREC, ",AE,U1,,,AELNKID,,ONE,R3", ",DS,U1,,,DSLNKID,,ONE,R3"),
                table("RELREC", RELREC, "S2,AE,U1,,,AELNKID,,ONE,R4", "S2,DS,U1,,,DSLNKID,,ONE,R4"),
                table("RELREC", RELREC, "S1,AE,U3,A1,,AELNKID,,ONE,R5",
                        "S1,DS,U3,A1,,DSLNKID,,ONE,R5"),
                table("RELREC", RELREC, "S1,AE,U7,,,AELNKID,,ONE,R6", "S1,DS,U7,,,DSLNKID,,ONE,R6"),
                table("RELREC", RELREC, "S1,AE,U1,,,AELNKID,,ONE,R7", "S1,DS,,,,DSLNKID,,ONE,R7"),
                table("RELREC", RELREC, "S1,AE,U2,,,AESEQ,7,ONE,R8", "S1,DS,,,,DSSEQ,2,ONE,R8"));
        for (int i = 0; i < relrecs.size(); i++)
        {
            assertSameAsTheScan(relrecs.get(i), ae, related, "fixture " + i);
            assertSameAsTheScan(relrecs.get(i), new Counting(ae), Map.of("DS", new Counting(ds)),
                    "fixture " + i + " through boxed reads");
        }
        assertTrue(!pair(relrecs.get(0), ae, related, true).pairs().isEmpty(),
                "the sdtm-big shape pairs something");
    }


    /**
     * A hand fixture whose domains hold USUBJID as a NUMBER (DOUBLE and LONG), while RELREC names
     * the subject as text: the subject index keys the scanned side's cells exactly as the scan
     * compares them — whole numbers, a fraction, a missing subject, a subject the primary lacks.
     */
    @Test
    void numericSubjectColumn_pairsAsTheScan()
    {
        IDataTable ae = table("AE", "STUDYID,USUBJID:N,APID,AELNKID,AESEQ:N", "S1,1,,L1,1",
                "S1,2,,L2,2", "S1,1,,L3,3", "S1,<MIS>,,L1,4", "S1,1.5,,L1,5", "S2,1,,L1,6");
        IDataTable ds = table("DS", "STUDYID,USUBJID:L,APID,DSLNKID,DSSEQ:N", "S1,1,,L1,1",
                "S1,2,,L2,2", "S1,1,,L3,3", "S1,9,,L1,4", "S2,1,,L1,5");
        Map<String, IDataTable> related = Map.of("DS", ds);
        List<IDataTable> relrecs = List.of(
                table("RELREC", RELREC, "S1,AE,1,,,AELNKID,,ONE,R1", "S1,DS,1,,,DSLNKID,,ONE,R1",
                        "S1,AE,2,,,AELNKID,,ONE,R1", "S1,DS,2,,,DSLNKID,,ONE,R1"),
                table("RELREC", RELREC, "S1,AE,1.5,,,AELNKID,,ONE,R2",
                        "S1,DS,1.5,,,DSLNKID,,ONE,R2"),
                table("RELREC", RELREC, "S1,AE,1,,,AESEQ,3,ONE,R3", "S1,DS,1,,,DSSEQ,3,ONE,R3"),
                table("RELREC", RELREC, "S1,AE,9,,,AELNKID,,ONE,R4", "S1,DS,9,,,DSLNKID,,ONE,R4"),
                table("RELREC", RELREC, "S1,AE,1.0,,,AELNKID,,ONE,R5",
                        "S1,DS,01,,,DSLNKID,,ONE,R5"));
        for (int i = 0; i < relrecs.size(); i++)
        {
            assertSameAsTheScan(relrecs.get(i), ae, related, "numeric fixture " + i);
            assertSameAsTheScan(relrecs.get(i), new Counting(ae), Map.of("DS", new Counting(ds)),
                    "numeric fixture " + i + " through boxed reads");
        }
        assertTrue(!pair(relrecs.get(0), ae, related, true).pairs().isEmpty(),
                "a numeric subject pairs with its text in RELREC");
    }


    private static String pick(Random aRandom, String... aValues)
    {
        return aValues[aRandom.nextInt(aValues.length)];
    }


    private static IDataTable randomDomain(Random aRandom, String aName, String aLinkColumn,
            String aSeqColumn, int aRows)
    {
        List<String> rows = new ArrayList<>();
        for (int r = 0; r < aRows; r++)
        {
            rows.add(String.join(",", pick(aRandom, "S1", "S1", "S1", "S1", "S2", "", "<MIS>"),
                    pick(aRandom, "U1", "U2", "U3", "U1", "U2", "", "<MIS>", "<MIS_A>"),
                    pick(aRandom, "", "", "", "A1"), pick(aRandom, "", "", "", "P1"),
                    pick(aRandom, "L1", "L2", "L1", "L2", "L3", "", "<MIS>"),
                    Integer.toString(1 + r % 5)));
        }
        return table(aName, "STUDYID,USUBJID,APID,POOLID," + aLinkColumn + "," + aSeqColumn + ":N",
                rows.toArray(String[]::new));
    }


    private static IDataTable randomRelrec(Random aRandom, int aRelationships)
    {
        List<String> rows = new ArrayList<>();
        for (int k = 0; k < aRelationships; k++)
        {
            String relid = "R" + k;
            String study = pick(aRandom, "S1", "S1", "S1", "S2", "", "S9");
            String subject = pick(aRandom, "U1", "U2", "U3", "U1", "", "U8");
            String apid = pick(aRandom, "", "", "", "", "", "", "", "A1");
            String pool = pick(aRandom, "", "", "", "", "", "", "", "P1");
            boolean recordLevel = aRandom.nextInt(3) == 0;
            String aeVar = recordLevel ? pick(aRandom, "AESEQ", "AELNKID") : "AELNKID";
            String aeVal = recordLevel
                    ? (aeVar.equals("AESEQ") ? Integer.toString(1 + aRandom.nextInt(5))
                            : pick(aRandom, "L1", "L2"))
                    : "";
            String dsVar = recordLevel ? pick(aRandom, "DSSEQ", "DSLNKID") : "DSLNKID";
            String dsVal = recordLevel
                    ? (dsVar.equals("DSSEQ") ? Integer.toString(1 + aRandom.nextInt(5))
                            : pick(aRandom, "L1", "L3"))
                    : "";
            // a right side may name another subject, or none (SEND / device shapes)
            String dsSubject = aRandom.nextInt(4) == 0 ? pick(aRandom, "", "U2") : subject;
            rows.add(
                    String.join(",", study, "AE", subject, apid, pool, aeVar, aeVal, "ONE", relid));
            rows.add(String.join(",", study, "DS", dsSubject, apid, pool, dsVar, dsVal, "MANY",
                    relid));
        }
        return table("RELREC", RELREC, rows.toArray(String[]::new));
    }


    /**
     * ⭐ The differential: random domains and RELRECs (seeded, so a failure reproduces) pair exactly
     * as the full scan does — through column readers and through boxed reads.
     */
    @Test
    void randomTables_pairAsTheScan()
    {
        Random random = new Random(20261101L);
        int paired = 0;
        for (int round = 0; round < 300; round++)
        {
            IDataTable ae = randomDomain(random, "AE", "AELNKID", "AESEQ", 1 + random.nextInt(40));
            IDataTable ds = randomDomain(random, "DS", "DSLNKID", "DSSEQ", 1 + random.nextInt(40));
            IDataTable rr = randomRelrec(random, 1 + random.nextInt(10));
            boolean boxed = random.nextBoolean();
            IDataTable primary = boxed ? new Counting(ae) : ae;
            IDataTable related = boxed ? new Counting(ds) : ds;
            Map<String, IDataTable> resolver = new HashMap<>();
            resolver.put("DS", related);
            assertSameAsTheScan(rr, primary, resolver, "round " + round);
            paired += pair(rr, primary, resolver, true).pairs().size();
        }
        assertTrue(paired > 100, "the random fixtures pair records: " + paired);
    }


    /**
     * The index is what answers: for subject-scoped dataset-level links (the sdtm-big shape) the
     * IDVAR column is read only for the rows of each link's subject — far fewer cells than the
     * scan, which reads every row per link.
     */
    @Test
    void subjectScopedLinks_readOnlyTheirSubjectsRows()
    {
        List<String> aeRows = new ArrayList<>();
        List<String> dsRows = new ArrayList<>();
        List<String> rrRows = new ArrayList<>();
        int subjects = 20;
        for (int s = 0; s < subjects; s++)
        {
            for (int k = 0; k < 5; k++)
            {
                aeRows.add("S1,U" + s + ",,,L" + k + "," + (k + 1));
                dsRows.add("S1,U" + s + ",,,L" + k + "," + (k + 1));
            }
            rrRows.add("S1,AE,U" + s + ",,,AELNKID,,ONE,R" + s);
            rrRows.add("S1,DS,U" + s + ",,,DSLNKID,,ONE,R" + s);
        }
        String header = "STUDYID,USUBJID,APID,POOLID,%s,%s:N";
        IDataTable ae = table("AE", String.format(header, "AELNKID", "AESEQ"),
                aeRows.toArray(String[]::new));
        IDataTable ds = table("DS", String.format(header, "DSLNKID", "DSSEQ"),
                dsRows.toArray(String[]::new));
        IDataTable rr = table("RELREC", RELREC, rrRows.toArray(String[]::new));
        Counting scanAe = new Counting(ae);
        Counting scanDs = new Counting(ds);
        RelrecPairer.Pairing scan = pair(rr, scanAe, Map.of("DS", scanDs), false);
        Counting idxAe = new Counting(ae);
        Counting idxDs = new Counting(ds);
        RelrecPairer.Pairing indexed = pair(rr, idxAe, Map.of("DS", idxDs), true);
        assertEquals(scan.pairs(), indexed.pairs());
        assertEquals(subjects * 5, indexed.pairs().size(), "each subject's L-k records pair");
        // the scan reads every AE row per link, twice (addressed rows, then the join)
        assertEquals(2L * subjects * ae.getRowCount(), scanAe.readsOf("AELNKID"));
        // the index reads only the link's subject's 5 rows, twice
        assertEquals(2 * subjects * 5, idxAe.readsOf("AELNKID"));
        assertEquals(subjects * 5, idxDs.readsOf("DSLNKID"));
    }
}
