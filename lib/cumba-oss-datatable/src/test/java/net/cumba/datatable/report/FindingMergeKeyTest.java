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


    /**
     * A function partner ({@code PLAN-feature-finding-merge-function-partners} FP-D2):
     * {@code read_value(COUNTRY, domain=DM, group=[USUBJID], mode="FIRST")} bound to
     * {@code $country}.
     */
    static FindingMergePart functionPart()
    {
        return FindingMergePart.function("read_value", "read_value:DM", "DM", "DM", List.of("DM"),
                List.of(KeyColumn.of("USUBJID")), FindingMergePart.Selection.RECORD, false,
                "COUNTRY", List.of("$country"), true);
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
        variants.put("function", withDm(b -> b.function("read_value")));
        variants.put("filtered", withDm(b -> b.filtered(true)));
        variants.put("selects", withDm(b -> b.selects(FindingMergePart.Selection.RECORD)));
        variants.put("selects a group", withDm(b -> b.selects(FindingMergePart.Selection.GROUP)));
        variants.put("target", withDm(b -> b.target("COUNTRY")));
        variants.put("via", withDm(b -> b.via(List.of("$country"))));
        variants.put("an empty via", withDm(b -> b.function("read_value").via(List.of())));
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
        keys.add(withDm(b -> b.function("f;g")).key());
        keys.add(withDm(b -> b.function("f").target("g")).key());
        keys.add(withDm(b -> b.function("f").via(List.of("$a,$b"))).key());
        keys.add(withDm(b -> b.function("f").via(List.of("$a", "$b"))).key());
        keys.add(withDm(b -> b.function("f").target("~")).key());
        keys.add(withDm(b -> b.function("f").target(null)).key());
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


    /**
     * FP-D2 / T2: a function part and a {@code Match_Datasets} keyed part on the same dataset and
     * keys render different keys, and a merge without a function part renders today's key byte for
     * byte (the {@code _merge_key} of every report written before stays valid).
     */
    @Test
    void aFunctionPart_rendersADifferentKey_thanAKeyedPartOnTheSameKeys()
    {
        FindingMergePart function = functionPart();
        FindingMergePart keyed = function.toBuilder().function(null).filtered(false).selects(null)
                .target(null).via(null).build();
        assertFalse(keyed.carriesFunctionFields());
        String functionKey = FindingMerge.builder().stage(List.of(function)).primaryDomain("CM")
                .build().key();
        String keyedKey = FindingMerge.builder().stage(List.of(keyed)).primaryDomain("CM").build()
                .key();
        assertNotEquals(keyedKey, functionKey);
        assertEquals(
                "UNKNOWN;CM;R|KEYED(read_value:DM;DM;DM;[DM];[USUBJID=USUBJID];left;011;n:m;"
                        + "~;~;~;~;101)",
                keyedKey, "a part without function fields: today's rendering");
        assertEquals("UNKNOWN;CM;R|KEYED(read_value:DM;DM;DM;[DM];[USUBJID=USUBJID];left;011;n:m;"
                + "~;~;~;~;101;read_value;0;RECORD;COUNTRY;[$country])", functionKey);
        assertTrue(merge().key().endsWith(";101)+SUPP(AE;SUPPAE;~;[SUPPAE];~;~;011;~;~;~;~;~;110)"),
                merge().key());
    }


    /** FP-D2 / T1: the function fields' wire shape, pinned, and its round trip. */
    @Test
    void functionPartJsonForm_isPinned_andRoundTrips() throws Exception
    {
        ObjectMapper mapper = new ObjectMapper();
        FindingMerge merge = FindingMerge.builder().stage(List.of(functionPart()))
                .stage(List.of(functionPart().toBuilder().qualifier("record_count:TP")
                        .function("record_count").source("TP").dataset("TP").clearMembers()
                        .member("TP").keys(List.of(KeyColumn.sided("DM.RPATHCD", "RPATHCD")))
                        .selects(FindingMergePart.Selection.GROUP).filtered(true).target(null)
                        .via(List.of("$n")).partnerRecorded(false).build()))
                .standard(MergeStandard.SEND).primaryDomain("CM").build();
        String json = mapper.writeValueAsString(merge);
        assertEquals("{\"stages\":[[{\"kind\":\"KEYED\",\"qualifier\":\"read_value:DM\","
                + "\"source\":\"DM\",\"dataset\":\"DM\",\"members\":[\"DM\"],"
                + "\"keys\":[{\"left\":\"USUBJID\",\"right\":\"USUBJID\"}],"
                + "\"joinType\":\"LEFT\",\"joinAsString\":false,\"keepMissings\":true,"
                + "\"typeChecked\":true,\"cardinality\":\"MANY_TO_MANY\","
                + "\"includeUnmatchedDomains\":true,\"primarySupp\":false,"
                + "\"partnerRecorded\":true,\"function\":\"read_value\",\"selects\":\"RECORD\","
                + "\"target\":\"COUNTRY\",\"via\":[\"$country\"]}],[{\"kind\":\"KEYED\","
                + "\"qualifier\":\"record_count:TP\",\"source\":\"TP\",\"dataset\":\"TP\","
                + "\"members\":[\"TP\"],\"keys\":[{\"left\":\"DM.RPATHCD\","
                + "\"right\":\"RPATHCD\"}],\"joinType\":\"LEFT\",\"joinAsString\":false,"
                + "\"keepMissings\":true,\"typeChecked\":true,\"cardinality\":\"MANY_TO_MANY\","
                + "\"includeUnmatchedDomains\":true,\"primarySupp\":false,"
                + "\"partnerRecorded\":false,\"function\":\"record_count\",\"filtered\":true,"
                + "\"selects\":\"GROUP\",\"via\":[\"$n\"]}]],\"standard\":\"SEND\","
                + "\"primaryDomain\":\"CM\",\"replayable\":true}", json);
        FindingMerge back = mapper.readValue(json, FindingMerge.class);
        assertEquals(merge, back);
        assertEquals(merge.key(), back.key());
        assertTrue(back.hasFunctionPart());
        assertFalse(merge().hasFunctionPart());
        assertFalse(mapper.writeValueAsString(merge()).contains("filtered"),
                "an unset filter flag is not written: a non-function part's JSON is today's");
    }
}
