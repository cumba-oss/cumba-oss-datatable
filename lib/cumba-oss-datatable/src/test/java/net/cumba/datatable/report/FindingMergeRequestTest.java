package net.cumba.datatable.report;

// OSS-IDENTITY datatable-merge: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.cumba.datatable.ColumnCachedDataTable;
import net.cumba.datatable.DataTableColumnMeta;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.merge.Cardinality;
import net.cumba.datatable.merge.ChildMergeSpec;
import net.cumba.datatable.merge.DatasetResolver;
import net.cumba.datatable.merge.JoinType;
import net.cumba.datatable.merge.KeyColumn;
import net.cumba.datatable.merge.KeyedMergeSpec;
import net.cumba.datatable.merge.MergeKind;
import net.cumba.datatable.merge.MergeNaming;
import net.cumba.datatable.merge.MergeRequest;
import net.cumba.datatable.merge.MergeStandard;
import net.cumba.datatable.merge.MergedPart;
import net.cumba.datatable.merge.RelrecPartSpec;
import net.cumba.datatable.merge.SuppMergeSpec;
import org.junit.jupiter.api.Test;

/**
 * The part factories and {@link FindingMerge#toRequest} ({@code PLAN-feature-finding-merge-view}
 * FMV-D1, FMV-T1's request half, without a merge implementation): each built part records its
 * spec's fields, and the stage's request regroups them — the keyed specs with their own
 * supplemental spec, one {@code Child} and one RELREC spec however many parts they built, the
 * primary's supplemental spec — under qualified naming and flags. (The replay of real merges:
 * {@code FindingMergeReplayTest} in {@code cumba-datatable-impl}.)
 */
class FindingMergeRequestTest
{

    private static final IDataTable PRIMARY = new ColumnCachedDataTable(
            DataTableMeta.builder().name("SUPPAE").columns(new DataTableColumnMeta[0]).build());

    private static final DatasetResolver RESOLVER = name -> null;

    private static final KeyedMergeSpec DM = KeyedMergeSpec.builder().qualifier("DM").dataset("DM")
            .key(KeyColumn.of("STUDYID")).key(KeyColumn.sided("USUBJID", "RSUBJID"))
            .joinType(JoinType.LEFT).joinAsString(true).keepMissings(false).typeChecked(false)
            .cardinality(Cardinality.MANY_TO_ONE).supp(SuppMergeSpec.builder().suppDataset("SUPPDM")
                    .keys(List.of(KeyColumn.of("USUBJID"))).build())
            .build();

    private static final ChildMergeSpec CHILD = ChildMergeSpec.builder()
            .subjectKeys(List.of("USUBJID")).idvarColumn("IV").idvarvalColumn("IVV")
            .rdomainColumn("RD").joinType(JoinType.LEFT).cardinality(Cardinality.ONE_TO_MANY)
            .build();

    private static final RelrecPartSpec RELREC = RelrecPartSpec.builder().relrecDataset("RR")
            .joinType(JoinType.LEFT).includeUnmatchedDomains(false).build();

    private static final SuppMergeSpec PRIMARY_SUPP = SuppMergeSpec.builder()
            .suppDataset("SUPPSUPPAE").build();

    private static MergedPart part(MergeKind aKind, String aQualifier, String aSource)
    {
        return new MergedPart(aKind, aQualifier, aSource, 10, 2, -1, 3);
    }


    private static FindingMerge merge()
    {
        List<FindingMergePart> stage0 = List.of(
                FindingMergePart.keyed(part(MergeKind.KEYED, "DM", "DM"), DM, List.of("DM"), true),
                FindingMergePart.child(part(MergeKind.CHILD, "AE", "AE"), CHILD, List.of("AE"),
                        true),
                FindingMergePart.child(part(MergeKind.CHILD, "CM", "CM"), CHILD, List.of("CM"),
                        true),
                FindingMergePart.relrec(part(MergeKind.RELREC, "LB", "LB"), RELREC,
                        List.of("LB1", "LB2"), false),
                FindingMergePart.relrec(part(MergeKind.RELREC, "RELREC", "RR"), RELREC, List.of(),
                        false),
                FindingMergePart.supp(part(MergeKind.SUPP, "SUPPAE", "SUPPSUPPAE"), PRIMARY_SUPP,
                        true),
                FindingMergePart.supp(part(MergeKind.SUPP, "DM", "SUPPDM"), DM.getSupp(), false));
        KeyedMergeSpec pp = KeyedMergeSpec.builder().qualifier("PP").dataset("PP")
                .key(KeyColumn.sided("DM.POOLID", "POOLID")).build();
        return FindingMerge.builder().stage(stage0)
                .stage(List.of(FindingMergePart.keyed(part(MergeKind.KEYED, "PP", "PP"), pp,
                        List.of("PP"), true)))
                .standard(MergeStandard.SEND).primaryDomain("AE").build();
    }


    @Test
    void factories_recordTheSpecFieldsOnEachPart()
    {
        List<FindingMergePart> parts = merge().getParts();
        assertEquals(8, parts.size());
        FindingMergePart dm = parts.get(0);
        assertEquals(MergeKind.KEYED, dm.getKind());
        assertEquals("DM", dm.getDataset());
        assertEquals(DM.getKeys(), dm.getKeys());
        assertEquals("STUDYID=STUDYID, USUBJID=RSUBJID", dm.renderedKeys());
        assertTrue(dm.isJoinAsString());
        assertFalse(dm.isKeepMissings());
        assertFalse(dm.isTypeChecked());
        assertTrue(dm.isPartnerRecorded());
        FindingMergePart cm = parts.get(2);
        assertEquals(List.of("USUBJID"), cm.getSubjectKeys());
        assertEquals("RD", cm.getRdomainColumn());
        assertEquals("USUBJID=USUBJID", cm.renderedKeys());
        assertNull(cm.getDataset(), "the Child spec names no fixed parent");
        FindingMergePart lb = parts.get(3);
        assertEquals("RR", lb.getDataset());
        assertEquals(List.of("LB1", "LB2"), lb.getMembers(), "a split union's members");
        assertFalse(lb.isIncludeUnmatchedDomains());
        FindingMergePart dmSupp = parts.get(6);
        assertFalse(dmSupp.isPartnerRecorded(), "FMV-R10: a SUPP part records no partner row");
        assertFalse(dmSupp.isPrimarySupp());
        assertEquals("USUBJID=USUBJID", dmSupp.renderedKeys());
        assertTrue(parts.get(5).isPrimarySupp());
        assertNull(parts.get(5).getKeys(), "the IG's key stays implicit");
    }


    @Test
    void toRequest_regroupsTheParts_intoTheStagesSpecs()
    {
        MergeRequest r0 = merge().toRequest(0, PRIMARY, RESOLVER);
        assertSame(PRIMARY, r0.getPrimary());
        assertSame(RESOLVER, r0.getResolver());
        assertEquals(List.of(DM), r0.getKeyed(), "the keyed spec with its own SUPP spec");
        assertEquals(CHILD, r0.getChild(), "one Child spec for its two parent parts");
        assertEquals(RELREC, r0.getRelrec(), "one RELREC spec for its domain and flag parts");
        assertEquals(PRIMARY_SUPP, r0.getSupp());
        assertEquals(MergeStandard.SEND, r0.getStandard());
        assertEquals("AE", r0.getPrimaryDomain());
        assertSame(MergeNaming.QUALIFIED, r0.getNaming());
        assertTrue(r0.isMatchedFlags());
        MergeRequest r1 = merge().toRequest(1, PRIMARY, RESOLVER);
        assertEquals(1, r1.getKeyed().size());
        assertEquals(List.of(KeyColumn.sided("DM.POOLID", "POOLID")),
                r1.getKeyed().get(0).getKeys());
        assertNull(r1.getSupp());
        assertNull(r1.getChild());
        assertNull(r1.getRelrec());
        assertThrows(IndexOutOfBoundsException.class,
                () -> merge().toRequest(2, PRIMARY, RESOLVER));
    }


    @Test
    void toRequest_fillsTheDefaultsOfAnUnrecordedField()
    {
        FindingMergePart bare = FindingMergePart.builder().kind(MergeKind.KEYED).qualifier("DM")
                .source("DM").build();
        FindingMergePart child = FindingMergePart.builder().kind(MergeKind.CHILD).qualifier("AE")
                .source("AE").build();
        FindingMergePart relrec = FindingMergePart.builder().kind(MergeKind.RELREC)
                .qualifier("RELREC").source("RELREC").build();
        MergeRequest r = FindingMerge.builder().stage(List.of(bare, child, relrec)).build()
                .toRequest(0, PRIMARY, RESOLVER);
        KeyedMergeSpec k = r.getKeyed().get(0);
        assertEquals(List.of(), k.getKeys());
        assertEquals(JoinType.INNER, k.getJoinType());
        assertEquals(Cardinality.MANY_TO_MANY, k.getCardinality());
        assertNull(k.getSupp());
        assertEquals(ChildMergeSpec.builder().build(), r.getChild());
        assertEquals(RelrecPartSpec.builder().build(), r.getRelrec());
        assertSame(MergeStandard.UNKNOWN, r.getStandard());
    }


    @Test
    void aPrimaryPart_isNoPartOfAFindingMerge()
    {
        FindingMerge wrong = FindingMerge.builder().stage(List.of(FindingMergePart.builder()
                .kind(MergeKind.PRIMARY).qualifier("AE").source("AE").build())).build();
        assertThrows(IllegalStateException.class, () -> wrong.toRequest(0, PRIMARY, RESOLVER));
        assertEquals("", wrong.getParts().get(0).renderedKeys());
    }


    /**
     * {@code COREJ-SEND-4033}'s shape ({@code PLAN-feature-finding-merge-function-partners} FP-D2,
     * T6's model half): {@code Match_Datasets DM}, then
     * {@code record_count(domain=TP, group=[DM.RPATHCD, RSTGCD], filter=…)} in a stage of its own.
     */
    private static FindingMerge functionMerge()
    {
        KeyedMergeSpec dm = KeyedMergeSpec.builder().qualifier("DM").dataset("DM")
                .key(KeyColumn.of("USUBJID")).cardinality(Cardinality.MANY_TO_ONE).build();
        return FindingMerge.builder()
                .stage(List.of(FindingMergePart.keyed(part(MergeKind.KEYED, "DM", "DM"), dm,
                        List.of("DM"), true)))
                .stage(List.of(FindingMergePart.function("record_count", "record_count:TP", "TP",
                        "TP", List.of("TP"),
                        List.of(KeyColumn.sided("DM.RPATHCD", "RPATHCD"), KeyColumn.of("RSTGCD")),
                        FindingMergePart.Selection.GROUP, true, null, List.of("$tp"), false)))
                .standard(MergeStandard.SEND).primaryDomain("EX").build();
    }


    @Test
    void theFunctionFactory_recordsTheCallSite()
    {
        FindingMergePart tp = functionMerge().getParts().get(1);
        assertEquals(MergeKind.KEYED, tp.getKind(), "FP-D2: MergeKind stays unchanged");
        assertEquals("record_count", tp.getFunction());
        assertEquals("record_count:TP", tp.getQualifier());
        assertEquals("TP", tp.getSource());
        assertEquals("TP", tp.getDataset());
        assertEquals(List.of("TP"), tp.getMembers());
        assertEquals("DM.RPATHCD=RPATHCD, RSTGCD=RSTGCD", tp.renderedKeys());
        assertSame(FindingMergePart.Selection.GROUP, tp.getSelects());
        assertTrue(tp.isFiltered());
        assertNull(tp.getTarget(), "a group read names no target column");
        assertEquals(List.of("$tp"), tp.getVia());
        assertFalse(tp.isPartnerRecorded());
        assertSame(JoinType.LEFT, tp.getJoinType());
        assertSame(Cardinality.MANY_TO_MANY, tp.getCardinality());
        assertTrue(tp.isFunctionPart());
        assertTrue(tp.carriesFunctionFields());
        FindingMergePart dm = functionMerge().getParts().get(0);
        assertFalse(dm.isFunctionPart());
        assertFalse(dm.carriesFunctionFields());
        assertTrue(functionMerge().hasFunctionPart());
        assertFalse(merge().hasFunctionPart());
        assertTrue(dm.toBuilder().target("X").build().carriesFunctionFields(),
                "any one function field marks the part (the reader refuses it under 2.1)");
        assertFalse(dm.toBuilder().target("X").build().isFunctionPart());
    }


    /**
     * T3: a function stage replays as a keyed left join with its sided keys, no cardinality check
     * and no supplemental spec, and a filtered call replays unfiltered (FP-D5: the merge stays
     * replayable, no partner mask).
     */
    @Test
    void toRequest_replaysAFunctionStage_asAnUnfilteredLeftKeyedJoin()
    {
        FindingMerge merge = functionMerge();
        assertTrue(merge.isReplayable(), "FP-D5: a filtered function part keeps the replay");
        MergeRequest r0 = merge.toRequest(0, PRIMARY, RESOLVER);
        assertEquals(Cardinality.MANY_TO_ONE, r0.getKeyed().get(0).getCardinality());
        MergeRequest r1 = merge.toRequest(1, PRIMARY, RESOLVER);
        assertEquals(1, r1.getKeyed().size());
        KeyedMergeSpec tp = r1.getKeyed().get(0);
        assertEquals("record_count:TP", tp.getQualifier());
        assertEquals("TP", tp.datasetName());
        assertEquals(List.of(KeyColumn.sided("DM.RPATHCD", "RPATHCD"), KeyColumn.of("RSTGCD")),
                tp.getKeys());
        assertSame(JoinType.LEFT, tp.getJoinType());
        assertSame(Cardinality.MANY_TO_MANY, tp.getCardinality());
        assertNull(tp.getPartnerMask(), "the filter is engine language: never replayed");
        assertNull(tp.getSupp());
        assertNull(r1.getSupp());
        assertNull(r1.getChild());
        assertNull(r1.getRelrec());
        assertSame(MergeNaming.QUALIFIED, r1.getNaming());
        assertTrue(r1.isMatchedFlags());
        assertEquals("EX", r1.getPrimaryDomain());
        assertEquals(MergeStandard.SEND, r1.getStandard());
    }


    /**
     * T3: whatever join a function part records, its replay is a left join without a cardinality
     * check and without the partner's supplemental dataset: the function read every row of the
     * primary and only the dataset it names.
     */
    @Test
    void toRequest_ofAFunctionPart_ignoresARecordedJoinCardinalityAndSupp()
    {
        FindingMergePart odd = FindingMergeKeyTest.functionPart().toBuilder()
                .joinType(JoinType.INNER).cardinality(Cardinality.ONE_TO_ONE).build();
        FindingMergePart supp = FindingMergePart.supp(
                part(MergeKind.SUPP, "read_value:DM", "SUPPDM"),
                SuppMergeSpec.builder().suppDataset("SUPPDM").build(), false);
        MergeRequest r = FindingMerge.builder().stage(List.of(odd, supp)).primaryDomain("CM")
                .build().toRequest(0, PRIMARY, RESOLVER);
        KeyedMergeSpec dm = r.getKeyed().get(0);
        assertSame(JoinType.LEFT, dm.getJoinType());
        assertSame(Cardinality.MANY_TO_MANY, dm.getCardinality());
        assertNull(dm.getSupp());
        assertEquals(List.of(KeyColumn.of("USUBJID")), dm.getKeys());
        assertEquals("DM", dm.datasetName());
        KeyedMergeSpec plain = FindingMerge.builder()
                .stage(List.of(
                        odd.toBuilder().function(null).selects(null).target(null).via(null).build(),
                        supp))
                .build().toRequest(0, PRIMARY, RESOLVER).getKeyed().get(0);
        assertSame(JoinType.INNER, plain.getJoinType(), "a Match_Datasets part: as recorded");
        assertSame(Cardinality.ONE_TO_ONE, plain.getCardinality());
        assertEquals(List.of("SUPPDM"), plain.getSupp().getSuppDatasets());
    }


    /**
     * RV-P24a L2: a function part carries its call's {@code keep_missings} into the replay — a call
     * written {@code keep_missings=false} drops blank-keyed rows, so its replay must too — and
     * refuses a numeric / character key pair as the call does ({@code typeChecked}); the flag is
     * part of the merge key, so the two calls never share a merged view.
     */
    @Test
    void aFunctionPart_replaysItsCallsKeepMissings()
    {
        FindingMergePart dropping = FindingMergePart.function("read_value", "read_value:DM", "DM",
                "DM", List.of("DM"), List.of(KeyColumn.of("USUBJID")),
                FindingMergePart.Selection.RECORD, false, "COUNTRY", List.of("$country"), false,
                true);
        assertFalse(dropping.isKeepMissings(), "the call's keep_missings=false");
        assertTrue(dropping.isTypeChecked());
        FindingMergePart keeping = FindingMergePart.function("read_value", "read_value:DM", "DM",
                "DM", List.of("DM"), List.of(KeyColumn.of("USUBJID")),
                FindingMergePart.Selection.RECORD, false, "COUNTRY", List.of("$country"), true);
        assertTrue(keeping.isKeepMissings(), "the call's default keeps blank keys");
        assertTrue(keeping.isTypeChecked());

        KeyedMergeSpec spec = FindingMerge.builder().stage(List.of(dropping)).primaryDomain("CM")
                .build().toRequest(0, PRIMARY, RESOLVER).getKeyed().get(0);
        assertFalse(spec.isKeepMissings(), "the replay drops blank-keyed rows as the call did");
        assertTrue(spec.isTypeChecked());
        assertTrue(FindingMerge.builder().stage(List.of(keeping)).primaryDomain("CM").build()
                .toRequest(0, PRIMARY, RESOLVER).getKeyed().get(0).isKeepMissings());
        assertNotEquals(
                FindingMerge.builder().stage(List.of(dropping)).primaryDomain("CM").build().key(),
                FindingMerge.builder().stage(List.of(keeping)).primaryDomain("CM").build().key(),
                "two calls differing in keep_missings replay differently");
    }
}
