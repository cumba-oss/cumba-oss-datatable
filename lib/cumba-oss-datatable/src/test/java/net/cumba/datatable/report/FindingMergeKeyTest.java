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

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import net.cumba.datatable.merge.Cardinality;
import net.cumba.datatable.merge.JoinType;
import net.cumba.datatable.merge.KeyColumn;
import net.cumba.datatable.merge.MergeKind;
import net.cumba.datatable.merge.MergeStandard;
import net.cumba.datatable.merge.SuppMergeSpec;
import org.junit.jupiter.api.Test;

/**
 * {@link FindingMerge#key()} and the descriptor's JSON form
 * ({@code PLAN-feature-finding-merge-view} FMV-T2, FMV-D1): value-equal descriptors render equal
 * keys, a change of any one field renders a different key, and the escaping keeps the rendering
 * injective; the JSON form — the wire shape the v2 report, the remote transport and the review
 * archive carry — is pinned.
 */
class FindingMergeKeyTest
{

    static FindingMergePart dmPart()
    {
        return FindingMergePart.builder().kind(MergeKind.KEYED).qualifier("DM").source("DM")
                .dataset("DM").member("DM")
                .keys(List.of(KeyColumn.of("STUDYID"), KeyColumn.of("USUBJID")))
                .joinType(JoinType.INNER).cardinality(Cardinality.MANY_TO_ONE).partnerRecorded(true)
                .build();
    }


    static FindingMergePart suppPart()
    {
        return FindingMergePart.builder().kind(MergeKind.SUPP).qualifier("AE").source("SUPPAE")
                .member("SUPPAE").primarySupp(true).build();
    }


    static FindingMerge merge()
    {
        return FindingMerge.builder().stage(List.of(dmPart(), suppPart()))
                .standard(MergeStandard.SDTM).primaryDomain("AE").build();
    }


    private static FindingMerge withDm(
            UnaryOperator<FindingMergePart.FindingMergePartBuilder> aEdit)
    {
        return merge().toBuilder().clearStages()
                .stage(List.of(aEdit.apply(dmPart().toBuilder()).build(), suppPart())).build();
    }


    @Test
    void valueEqualDescriptors_renderEqualKeys()
    {
        assertEquals(merge(), merge());
        assertEquals(merge().key(), merge().key());
        assertEquals(merge().hashCode(), merge().hashCode());
        assertTrue(merge().key().startsWith("SDTM;AE;R|KEYED(DM;DM;DM;[DM];[STUDYID=STUDYID,"),
                merge().key());
    }


    /** FMV-T2: every single-field change moves the key; FMV-C1 removes the keys from it. */
    @Test
    void anyOneFieldChange_rendersADifferentKey()
    {
        Map<String, FindingMerge> variants = new LinkedHashMap<>();
        variants.put("base", merge());
        variants.put("a key", withDm(b -> b.keys(List.of(KeyColumn.of("USUBJID")))));
        variants.put("a sided key", withDm(b -> b
                .keys(List.of(KeyColumn.of("STUDYID"), KeyColumn.sided("USUBJID", "RSUBJID")))));
        variants.put("no key list", withDm(b -> b.keys(null)));
        variants.put("join type", withDm(b -> b.joinType(JoinType.LEFT)));
        variants.put("no join type", withDm(b -> b.joinType(null)));
        variants.put("join as string", withDm(b -> b.joinAsString(true)));
        variants.put("keep missings", withDm(b -> b.keepMissings(false)));
        variants.put("type checked", withDm(b -> b.typeChecked(false)));
        variants.put("cardinality", withDm(b -> b.cardinality(Cardinality.ONE_TO_ONE)));
        variants.put("no cardinality", withDm(b -> b.cardinality(null)));
        variants.put("a resolved name", withDm(b -> b.clearMembers().member("DM1").member("DM2")));
        variants.put("source", withDm(b -> b.source("DM1+DM2")));
        variants.put("dataset", withDm(b -> b.dataset("ADSL")));
        variants.put("no dataset", withDm(b -> b.dataset(null)));
        variants.put("qualifier", withDm(b -> b.qualifier("D")));
        variants.put("kind", withDm(b -> b.kind(MergeKind.CHILD)));
        variants.put("subject keys", withDm(b -> b.subjectKeys(List.of("USUBJID"))));
        variants.put("idvar", withDm(b -> b.idvarColumn("X")));
        variants.put("idvarval", withDm(b -> b.idvarvalColumn("X")));
        variants.put("rdomain", withDm(b -> b.rdomainColumn("X")));
        variants.put("unmatched domains", withDm(b -> b.includeUnmatchedDomains(false)));
        variants.put("primary supp", withDm(b -> b.primarySupp(true)));
        variants.put("partner recorded", withDm(b -> b.partnerRecorded(false)));
        variants.put("replayable", merge().toBuilder().replayable(false).build());
        variants.put("standard", merge().toBuilder().standard(MergeStandard.SEND).build());
        variants.put("primary domain", merge().toBuilder().primaryDomain("AE1").build());
        variants.put("no primary domain", merge().toBuilder().primaryDomain(null).build());
        variants.put("two stages", merge().toBuilder().clearStages().stage(List.of(dmPart()))
                .stage(List.of(suppPart())).build());
        variants.put("part order",
                merge().toBuilder().clearStages().stage(List.of(suppPart(), dmPart())).build());
        Map<String, String> seen = new LinkedHashMap<>();
        for (Map.Entry<String, FindingMerge> e : variants.entrySet())
        {
            String clash = seen.put(e.getValue().key(), e.getKey());
            assertNull(clash, e.getKey() + " renders the key of " + clash);
            if (!"base".equals(e.getKey()))
            {
                assertNotEquals(merge(), e.getValue(), e.getKey());
            }
        }
    }


    @Test
    void escaping_keepsTheRenderingInjective()
    {
        List<String> keys = new ArrayList<>();
        keys.add(withDm(b -> b.clearMembers().member("A,B")).key());
        keys.add(withDm(b -> b.clearMembers().member("A").member("B")).key());
        keys.add(withDm(b -> b.qualifier("D;M")).key());
        keys.add(withDm(b -> b.qualifier("D\\;M")).key());
        keys.add(withDm(b -> b.dataset("~")).key());
        keys.add(withDm(b -> b.dataset(null)).key());
        keys.add(withDm(b -> b.keys(List.of(KeyColumn.sided("A=B", "C")))).key());
        keys.add(withDm(b -> b.keys(List.of(KeyColumn.sided("A", "B=C")))).key());
        assertEquals(keys.size(), keys.stream().distinct().count(), keys.toString());
    }


    @Test
    void parts_flattenTheStagesInOrder()
    {
        FindingMerge two = merge().toBuilder().clearStages().stage(List.of(dmPart()))
                .stage(List.of(suppPart())).build();
        assertEquals(List.of(dmPart(), suppPart()), two.getParts());
        assertEquals(merge().getParts(), two.getParts());
        assertEquals(2, two.partCount(), "the part count sums the stages without a copy");
        assertEquals(1, two.toBuilder().clearStages().stage(List.of(dmPart())).build().partCount());
        assertEquals("STUDYID=STUDYID, USUBJID=USUBJID", dmPart().renderedKeys());
        assertEquals(net.cumba.datatable.merge.MergeMeta.renderKeys(SuppMergeSpec.DEFAULT_KEYS),
                suppPart().renderedKeys(), "a SUPP part without authored keys: the IG's");
        assertEquals("", dmPart().toBuilder().kind(MergeKind.RELREC).build().renderedKeys());
        assertEquals("STUDYID=STUDYID, USUBJID=USUBJID, POOLID=POOLID",
                dmPart().toBuilder().kind(MergeKind.CHILD).build().renderedKeys(),
                "a Child part without recorded subject keys: the IG's");
        assertEquals("",
                dmPart().toBuilder().kind(MergeKind.KEYED).keys(null).build().renderedKeys());
    }


    @Test
    void aNonReplayableMerge_refusesARequest()
    {
        FindingMerge filtered = merge().toBuilder().replayable(false).build();
        assertFalse(filtered.isReplayable());
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> filtered.toRequest(0, new net.cumba.datatable.ColumnCachedDataTable(
                        net.cumba.datatable.DataTableMeta.builder().name("AE")
                                .columns(new net.cumba.datatable.DataTableColumnMeta[0]).build()),
                        name -> null));
        assertTrue(e.getMessage().contains("cannot be replayed"), e.getMessage());
    }


    /** The wire shape, pinned: a renamed field breaks every reader of a written report. */
    @Test
    void jsonForm_isPinned_andRoundTrips() throws Exception
    {
        ObjectMapper mapper = new ObjectMapper();
        String json = mapper.writeValueAsString(merge());
        assertEquals("{\"stages\":[[{\"kind\":\"KEYED\",\"qualifier\":\"DM\",\"source\":\"DM\","
                + "\"dataset\":\"DM\",\"members\":[\"DM\"],\"keys\":[{\"left\":\"STUDYID\","
                + "\"right\":\"STUDYID\"},{\"left\":\"USUBJID\",\"right\":\"USUBJID\"}],"
                + "\"joinType\":\"INNER\",\"joinAsString\":false,\"keepMissings\":true,"
                + "\"typeChecked\":true,\"cardinality\":\"MANY_TO_ONE\","
                + "\"includeUnmatchedDomains\":true,\"primarySupp\":false,"
                + "\"partnerRecorded\":true},{\"kind\":\"SUPP\",\"qualifier\":\"AE\","
                + "\"source\":\"SUPPAE\",\"members\":[\"SUPPAE\"],\"joinAsString\":false,"
                + "\"keepMissings\":true,\"typeChecked\":true,\"includeUnmatchedDomains\":true,"
                + "\"primarySupp\":true,\"partnerRecorded\":false}]],\"standard\":\"SDTM\","
                + "\"primaryDomain\":\"AE\",\"replayable\":true}", json);
        FindingMerge back = mapper.readValue(json, FindingMerge.class);
        assertEquals(merge(), back);
        assertEquals(merge().key(), back.key());
        FindingMerge sparse = mapper.readValue(
                "{\"stages\":[[{\"kind\":\"KEYED\","
                        + "\"qualifier\":\"DM\",\"source\":\"DM\",\"members\":[\"DM\"]}]]}",
                FindingMerge.class);
        assertTrue(sparse.isReplayable(), "an absent flag takes the builder's default");
        assertSame(MergeStandard.UNKNOWN, sparse.getStandard());
        assertTrue(sparse.getParts().get(0).isKeepMissings());
        assertTrue(sparse.getParts().get(0).isTypeChecked());
    }
}
