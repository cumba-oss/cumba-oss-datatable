package net.cumba.datatable.impl.merge;

// OSS-IDENTITY datatable-merge: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static net.cumba.datatable.impl.merge.MergeFixtures.columnNames;
import static net.cumba.datatable.impl.merge.MergeFixtures.resolver;
import static net.cumba.datatable.impl.merge.MergeFixtures.table;
import static net.cumba.datatable.impl.merge.MergeFixtures.text;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.merge.Cardinality;
import net.cumba.datatable.merge.ChildMergeSpec;
import net.cumba.datatable.merge.DatasetResolver;
import net.cumba.datatable.merge.JoinType;
import net.cumba.datatable.merge.KeyColumn;
import net.cumba.datatable.merge.KeyedMergeSpec;
import net.cumba.datatable.merge.MergeNaming;
import net.cumba.datatable.merge.MergeRequest;
import net.cumba.datatable.merge.MergeStandard;
import net.cumba.datatable.merge.MergedPart;
import net.cumba.datatable.merge.MergedTable;
import net.cumba.datatable.merge.MergedTables;
import net.cumba.datatable.merge.RelrecPartSpec;
import net.cumba.datatable.merge.SuppMergeSpec;
import net.cumba.datatable.report.FindingMerge;
import net.cumba.datatable.report.FindingMergePart;
import org.junit.jupiter.api.Test;

/**
 * {@link FindingMerge} from built merges ({@code PLAN-feature-finding-merge-view} FMV-T1): a
 * descriptor recorded from the requests the engine builds — a keyed partner with its own and the
 * primary's supplemental datasets, a chained key ({@code POOLDEF} → a later stage), a {@code Child}
 * and a RELREC merge — round-trips through Jackson and rebuilds requests equal to the originals,
 * and its replay builds the same table (names and cells).
 */
class FindingMergeReplayTest
{

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** The engine's request shape: qualified names, flags, an explicit dataset per keyed spec. */
    private static MergeRequest.MergeRequestBuilder engine(IDataTable aPrimary,
            DatasetResolver aResolver)
    {
        return MergeRequest.builder().primary(aPrimary).resolver(aResolver)
                .naming(MergeNaming.QUALIFIED).matchedFlags(true).standard(MergeStandard.SDTM);
    }


    /** Records the descriptor of one stage as the engine will: one part per built part. */
    private static List<FindingMergePart> describe(MergedTable aView, MergeRequest aRequest)
    {
        List<FindingMergePart> out = new ArrayList<>();
        List<MergedPart> parts = aView.parts();
        boolean primarySuppSeen = false;
        for (MergedPart p : parts.subList(1, parts.size()))
        {
            List<String> members = List.of(p.source());
            out.add(switch (p.kind())
            {
            case KEYED -> FindingMergePart.keyed(p, aRequest.getKeyed().stream()
                    .filter(k -> k.getQualifier().equals(p.qualifier())).findFirst().orElseThrow(),
                    members, true);
            case CHILD -> FindingMergePart.child(p, aRequest.getChild(), members, true);
            case RELREC -> FindingMergePart.relrec(p, aRequest.getRelrec(),
                    "RELREC".equals(p.qualifier()) ? List.of() : members,
                    !"RELREC".equals(p.qualifier()));
            case SUPP ->
            {
                // the builder adds the primary's SUPP first, then each partner's
                boolean primary = !primarySuppSeen && aRequest.getSupp() != null;
                primarySuppSeen |= primary;
                SuppMergeSpec spec = primary ? aRequest.getSupp()
                        : aRequest.getKeyed().stream()
                                .filter(k -> k.getQualifier().equals(p.qualifier())).findFirst()
                                .orElseThrow().getSupp();
                yield FindingMergePart.supp(p, spec, primary);
            }
            case PRIMARY -> throw new AssertionError(p);
            });
        }
        return out;
    }


    private static void assertSameRequest(MergeRequest aExpected, MergeRequest aActual)
    {
        assertEquals(aExpected.getKeyed(), aActual.getKeyed(), "keyed");
        assertEquals(aExpected.getChild(), aActual.getChild(), "child");
        assertEquals(aExpected.getRelrec(), aActual.getRelrec(), "relrec");
        assertEquals(aExpected.getSupp(), aActual.getSupp(), "supp");
        assertEquals(aExpected.getStandard(), aActual.getStandard(), "standard");
        assertEquals(aExpected.getPrimaryDomain(), aActual.getPrimaryDomain(), "primary domain");
        assertEquals(aExpected.getNaming(), aActual.getNaming(), "naming");
        assertEquals(aExpected.isMatchedFlags(), aActual.isMatchedFlags(), "flags");
    }


    private static void assertSameTable(IDataTable aExpected, IDataTable aActual)
    {
        assertEquals(columnNames(aExpected), columnNames(aActual));
        assertEquals(aExpected.getRowCount(), aActual.getRowCount());
        for (long r = 0; r < aExpected.getRowCount(); r++)
        {
            for (String c : columnNames(aExpected))
            {
                assertEquals(text(aExpected, r, c), text(aActual, r, c), c + " row " + r);
            }
        }
    }


    private static FindingMerge roundTrip(FindingMerge aMerge) throws Exception
    {
        FindingMerge back = MAPPER.readValue(MAPPER.writeValueAsString(aMerge), FindingMerge.class);
        assertEquals(aMerge, back);
        assertEquals(aMerge.key(), back.key());
        return back;
    }


    @Test
    void keyedWithBothSupplementals_rebuildsTheRequestAndTheTable() throws Exception
    {
        IDataTable ae = table("AE", "STUDYID,DOMAIN,USUBJID,AESEQ:N,AETERM",
                "S1,AE,01-001,1,HEADACHE", "S1,AE,01-002,1,RASH", "S1,AE,01-009,1,COUGH");
        IDataTable dm = table("DM", "STUDYID,DOMAIN,USUBJID,AGE:N", "S1,DM,01-002,61",
                "S1,DM,01-001,54");
        String suppHeader = "STUDYID,RDOMAIN,USUBJID,IDVAR,IDVARVAL,QNAM,QLABEL,QVAL";
        IDataTable suppae = table("SUPPAE", suppHeader, "S1,AE,01-001,AESEQ,1,AETRTEM,TE,Y");
        IDataTable suppdm = table("SUPPDM", suppHeader, "S1,DM,01-002,,,RACEOTH,Other,X");
        DatasetResolver resolver = resolver(dm, suppae, suppdm);
        MergeRequest request = engine(ae, resolver).primaryDomain("AE")
                .keyed(KeyedMergeSpec.builder().qualifier("DM").dataset("DM")
                        .key(KeyColumn.of("STUDYID")).key(KeyColumn.of("USUBJID"))
                        .cardinality(Cardinality.MANY_TO_ONE)
                        .supp(SuppMergeSpec.builder().suppDataset("SUPPDM").build()).build())
                .supp(SuppMergeSpec.builder().suppDataset("SUPPAE").build()).build();
        MergedTable view = MergedTables.build(request);
        FindingMerge merge = roundTrip(FindingMerge.builder().stage(describe(view, request))
                .standard(MergeStandard.SDTM).primaryDomain("AE").build());
        assertEquals(List.of("DM", "AE", "DM"),
                merge.getParts().stream().map(FindingMergePart::getQualifier).toList(),
                "keyed DM, the primary's SUPPAE, then DM's SUPPDM");
        assertSameRequest(request, merge.toRequest(0, ae, resolver));
        List<MergedTable> replay = merge.replay(ae, resolver);
        assertEquals(1, replay.size());
        assertSameTable(view, replay.get(0));
    }


    @Test
    void chainedKey_replaysStageByStage() throws Exception
    {
        IDataTable ae = table("AE", "STUDYID,DOMAIN,USUBJID,AESEQ:N", "S1,AE,01-001,1",
                "S1,AE,01-002,1");
        IDataTable pooldef = table("POOLDEF", "STUDYID,USUBJID,POOLID", "S1,01-001,P1",
                "S1,01-002,P2");
        IDataTable pp = table("PP", "STUDYID,POOLID,PPORRES", "S1,P2,7.5", "S1,P1,3.1");
        DatasetResolver resolver = resolver(pooldef, pp);
        MergeRequest stage0 = engine(ae, resolver)
                .keyed(KeyedMergeSpec.builder().qualifier("POOLDEF").dataset("POOLDEF")
                        .key(KeyColumn.of("STUDYID")).key(KeyColumn.of("USUBJID")).build())
                .build();
        MergedTable view0 = MergedTables.build(stage0);
        MergeRequest stage1 = engine(view0, resolver).keyed(
                KeyedMergeSpec.builder().qualifier("PP").dataset("PP").key(KeyColumn.of("STUDYID"))
                        .key(KeyColumn.sided("POOLDEF.POOLID", "POOLID")).build())
                .build();
        MergedTable view1 = MergedTables.build(stage1);
        FindingMerge merge = roundTrip(FindingMerge.builder().stage(describe(view0, stage0))
                .stage(describe(view1, stage1)).standard(MergeStandard.SDTM).build());
        assertEquals(2, merge.getStages().size());
        assertSameRequest(stage0, merge.toRequest(0, ae, resolver));
        assertSameRequest(stage1, merge.toRequest(1, view0, resolver));
        List<MergedTable> replay = merge.replay(ae, resolver);
        assertEquals(2, replay.size());
        assertSameTable(view1, replay.get(1));
        assertEquals("7.5", text(replay.get(1), 1, "PP.PPORRES"));
    }


    @Test
    void child_rebuildsTheChildSpec() throws Exception
    {
        IDataTable supp = table("SUPPX", "STUDYID,RDOMAIN,USUBJID,IDVAR,IDVARVAL,QNAM,QVAL",
                "S1,AE,01-001,AESEQ,2,Q,a", "S1,CM,01-001,CMSEQ,4,Q,b");
        IDataTable ae = table("AE", "STUDYID,DOMAIN,USUBJID,AESEQ:N,AESMIE", "S1,AE,01-001,1,N",
                "S1,AE,01-001,2,Y");
        IDataTable cm = table("CM", "STUDYID,DOMAIN,USUBJID,CMSEQ:N,CMTRT",
                "S1,CM,01-001,4,ASPIRIN");
        DatasetResolver resolver = resolver(ae, cm);
        MergeRequest request = engine(supp, resolver).child(ChildMergeSpec.builder()
                .subjectKeys(List.of("USUBJID")).joinType(JoinType.LEFT).build()).build();
        MergedTable view = MergedTables.build(request);
        FindingMerge merge = roundTrip(FindingMerge.builder().stage(describe(view, request))
                .standard(MergeStandard.SDTM).build());
        assertEquals(2, merge.getParts().size(), "one part per parent domain");
        assertEquals("USUBJID=USUBJID", merge.getParts().get(0).renderedKeys());
        assertSameRequest(request, merge.toRequest(0, supp, resolver));
        assertSameTable(view, merge.replay(supp, resolver).get(0));
    }


    @Test
    void relrec_rebuildsTheRelrecSpec_theFlagPartRecordsNothing() throws Exception
    {
        IDataTable ae = table("AE", "STUDYID,DOMAIN,USUBJID,AESEQ:N,AETERM",
                "S1,AE,01-001,1,HEADACHE", "S1,AE,01-001,2,NAUSEA");
        IDataTable cm = table("CM", "STUDYID,DOMAIN,USUBJID,CMSEQ:N,CMTRT",
                "S1,CM,01-001,1,ASPIRIN");
        IDataTable rr = table("RELREC", "STUDYID,RDOMAIN,USUBJID,IDVAR,IDVARVAL,RELID",
                "S1,AE,01-001,AESEQ,1,R1", "S1,CM,01-001,CMSEQ,1,R1");
        DatasetResolver resolver = resolver(rr, cm);
        MergeRequest request = engine(ae, resolver)
                .relrec(RelrecPartSpec.builder().cardinality(Cardinality.MANY_TO_ONE).build())
                .build();
        MergedTable view = MergedTables.build(request);
        FindingMerge merge = roundTrip(FindingMerge.builder().stage(describe(view, request))
                .standard(MergeStandard.SDTM).build());
        assertEquals(List.of("CM", "RELREC"),
                merge.getParts().stream().map(FindingMergePart::getQualifier).toList());
        FindingMergePart flag = merge.getParts().get(1);
        assertEquals(List.of(), flag.getMembers());
        assertFalse(flag.isPartnerRecorded());
        assertSameRequest(request, merge.toRequest(0, ae, resolver));
        assertNull(merge.toRequest(0, ae, resolver).getRelrec().getSelection());
        assertSameTable(view, merge.replay(ae, resolver).get(0));
    }
}
