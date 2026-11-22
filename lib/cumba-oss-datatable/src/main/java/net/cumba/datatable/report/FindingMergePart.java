package net.cumba.datatable.report;

// OSS-IDENTITY datatable-merge: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.Objects;
import lombok.Builder;
import lombok.NonNull;
import lombok.Singular;
import lombok.Value;
import lombok.extern.jackson.Jacksonized;
import net.cumba.datatable.merge.Cardinality;
import net.cumba.datatable.merge.ChildMergeSpec;
import net.cumba.datatable.merge.JoinType;
import net.cumba.datatable.merge.KeyColumn;
import net.cumba.datatable.merge.KeyedMergeSpec;
import net.cumba.datatable.merge.MergeKind;
import net.cumba.datatable.merge.MergeMeta;
import net.cumba.datatable.merge.MergedPart;
import net.cumba.datatable.merge.RelrecPartSpec;
import net.cumba.datatable.merge.SuppMergeSpec;
import org.jspecify.annotations.Nullable;

/**
 * One part of the merge a finding was evaluated on ({@code PLAN-feature-finding-merge-view}
 * FMV-D1): a non-primary {@link MergedPart} of the engine's merged evaluation view, with the fields
 * of the merge spec that built it, so the merge can be replayed below the engine
 * ({@link FindingMerge#toRequest}) and a partner record can be told apart.
 *
 * <p>
 * One entry per <b>built</b> part, in the view's column order — a {@code Child} spec gives one
 * {@link MergeKind#CHILD CHILD} part per parent domain, a RELREC spec one {@link MergeKind#RELREC
 * RELREC} part per related domain plus its entry's own {@code RELREC._matched_} flag part
 * (qualifier {@code RELREC}), a keyed partner's own supplemental dataset a {@link MergeKind#SUPP
 * SUPP} part of its own after every keyed, child and RELREC part. The spec fields are repeated on
 * each part a spec built. The parts' order is the column order of {@link PartnerRowSlab}.
 * </p>
 *
 * <ul>
 * <li>{@code qualifier}, {@code source} — {@link MergedPart#qualifier()} and
 * {@link MergedPart#source()} (the source's own name; several stacked {@code SUPP--} sources
 * {@code +}-joined).</li>
 * <li>{@code dataset} — the name the merge asked its resolver for: a keyed partner's
 * {@link KeyedMergeSpec#datasetName()}, a {@code Child} spec's fixed parent
 * ({@code ChildMergeSpec.parentDataset}, {@code null} = each row's {@code RDOMAIN}), a RELREC
 * spec's RELREC dataset; {@code null} for a SUPP part.</li>
 * <li>{@code members} — the <b>resolved</b> library members the part's source was built from: one
 * member, or every member of a split-domain union; for a SUPP part the supplemental datasets asked
 * for ({@code SuppMergeSpec.suppDatasets}). Every resolution rule stays in the engine; a replay
 * resolves exactly these names.</li>
 * <li>{@code keys} — a keyed partner's sided key; a SUPP part's authored key ({@code null} = the
 * IG's {@link SuppMergeSpec#DEFAULT_KEYS}); {@code null} otherwise.</li>
 * <li>{@code joinType}, {@code joinAsString}, {@code keepMissings}, {@code typeChecked},
 * {@code cardinality} — the keyed spec's ({@code joinType} and {@code cardinality} also a
 * {@code Child} / RELREC spec's, {@code cardinality} {@code null} for the IG's default there).</li>
 * <li>{@code subjectKeys}, {@code idvarColumn}, {@code idvarvalColumn}, {@code rdomainColumn} — the
 * {@code Child} spec's; {@code null} on every other kind.</li>
 * <li>{@code includeUnmatchedDomains} — the RELREC spec's.</li>
 * <li>{@code primarySupp} — a SUPP part qualifying the primary (its own {@code SUPP--}), not the
 * keyed partner whose qualifier it carries.</li>
 * <li>{@code partnerRecorded} — whether {@link PartnerRowSlab} records this part's partner row:
 * {@code false} for a SUPP part (one row per {@code QNAM} column, FMV-R10), a split-domain union
 * part (FMV-D16) and a part without a source row (the RELREC entry's flag); there the slab holds
 * {@code -1}.</li>
 * </ul>
 *
 * <p>
 * A <b>function partner</b> ({@code PLAN-feature-finding-merge-function-partners} FP-D2): a keyed
 * cross-dataset function call of a rule ({@code read_value(COUNTRY, domain=DM, group=[USUBJID])},
 * {@code record_count(domain=APRELSUB, group=[APID])}) is a {@link MergeKind#KEYED KEYED} part of
 * its own, in a stage after every {@code Match_Datasets} stage, built by {@link #function}. It
 * carries five more fields, all absent from every other part (so a merge without a function part
 * serialises and renders its {@link FindingMerge#key()} exactly as before):
 * </p>
 * <ul>
 * <li>{@code function} — the function's authored name ({@code read_value}); its presence makes the
 * part a function part ({@link #isFunctionPart()}).</li>
 * <li>{@code filtered} — the call has a {@code filter=}; the replay joins unfiltered, the filter
 * being engine language (FP-D5). Written only when {@code true}.</li>
 * <li>{@code selects} — {@link Selection#RECORD} for a call that selects one row of the dataset per
 * key ({@code read_value}, an extreme), {@link Selection#GROUP} for one that reads the key's group
 * of rows ({@code record_count}, {@code distinct}, {@code sequence}; never a recorded row,
 * FP-D4).</li>
 * <li>{@code target} — the column the call reads ({@code COUNTRY}); {@code null} for a group read
 * (FP-D11).</li>
 * <li>{@code via} — the names of the bindings the call stands under ({@code $country}), through
 * which a finding reports the column (FP-D11).</li>
 * </ul>
 * <p>
 * Its {@code qualifier} is {@code <function>:<dataset>} ({@code read_value:DM}, then {@code #2},
 * {@code #3} for a further call of the same function on the same dataset, FP-D3), so it never
 * collides with a {@code Match_Datasets} part of the same dataset. Its replay is a left keyed join
 * on the call's {@code group=} keys, with no cardinality check, no partner filter and no
 * supplemental dataset, whatever the part records ({@link FindingMerge#toRequest}). Its
 * {@code keepMissings} is the call's {@code keep_missings} (a blank-keyed row takes part in a group
 * exactly when the call kept it), and its {@code typeChecked} stays {@code true}: every keyed
 * function call refuses a numeric / character key pair, so its replay refuses it too.
 * </p>
 */
@Value
@Builder(toBuilder = true)
@Jacksonized
@JsonInclude(JsonInclude.Include.NON_NULL)
public class FindingMergePart
{

    @NonNull
    MergeKind kind;

    @NonNull
    String qualifier;

    @NonNull
    String source;

    @Nullable
    String dataset;

    @NonNull
    @Singular
    List<String> members;

    @Nullable
    List<KeyColumn> keys;

    @Nullable
    JoinType joinType;

    boolean joinAsString;

    @Builder.Default
    boolean keepMissings = true;

    @Builder.Default
    boolean typeChecked = true;

    @Nullable
    Cardinality cardinality;

    @Nullable
    List<String> subjectKeys;

    @Nullable
    String idvarColumn;

    @Nullable
    String idvarvalColumn;

    @Nullable
    String rdomainColumn;

    @Builder.Default
    boolean includeUnmatchedDomains = true;

    boolean primarySupp;

    boolean partnerRecorded;

    @Nullable
    String function;

    @JsonInclude(JsonInclude.Include.NON_DEFAULT)
    boolean filtered;

    @Nullable
    Selection selects;

    @Nullable
    String target;

    @Nullable
    List<String> via;

    /**
     * What a function partner's call reads of its dataset per key
     * ({@code PLAN-feature-finding-merge-function-partners} FP-D2, FP-D4).
     */
    public enum Selection
    {
        /** One row per key ({@code read_value}, an extreme): the partner row can be recorded. */
        RECORD,
        /** The key's group of rows ({@code record_count}, {@code distinct}): no partner row. */
        GROUP
    }

    /**
     * A keyed partner's part.
     *
     * @param aPart
     *            the built part.
     * @param aSpec
     *            the keyed spec that built it.
     * @param aMembers
     *            the resolved members its source was built from.
     * @param aRecorded
     *            whether the partner row is recorded ({@code false} for a split-domain union).
     * @return the part.
     */
    public static FindingMergePart keyed(MergedPart aPart, KeyedMergeSpec aSpec,
            List<String> aMembers, boolean aRecorded)
    {
        return builder().kind(aPart.kind()).qualifier(aPart.qualifier()).source(aPart.source())
                .members(aMembers).partnerRecorded(aRecorded).dataset(aSpec.datasetName())
                .keys(aSpec.getKeys()).joinType(aSpec.getJoinType())
                .joinAsString(aSpec.isJoinAsString()).keepMissings(aSpec.isKeepMissings())
                .typeChecked(aSpec.isTypeChecked()).cardinality(aSpec.getCardinality()).build();
    }


    /**
     * A {@code Child} parent's part.
     *
     * @param aPart
     *            the built part.
     * @param aSpec
     *            the child spec that built it.
     * @param aMembers
     *            the resolved members its source was built from.
     * @param aRecorded
     *            whether the partner row is recorded.
     * @return the part.
     */
    public static FindingMergePart child(MergedPart aPart, ChildMergeSpec aSpec,
            List<String> aMembers, boolean aRecorded)
    {
        return builder().kind(aPart.kind()).qualifier(aPart.qualifier()).source(aPart.source())
                .members(aMembers).partnerRecorded(aRecorded).dataset(aSpec.getParentDataset())
                .joinType(aSpec.getJoinType()).cardinality(aSpec.getCardinality())
                .subjectKeys(aSpec.getSubjectKeys()).idvarColumn(aSpec.getIdvarColumn())
                .idvarvalColumn(aSpec.getIdvarvalColumn()).rdomainColumn(aSpec.getRdomainColumn())
                .build();
    }


    /**
     * A RELREC part — a related domain's, or the RELREC entry's own flag part.
     *
     * @param aPart
     *            the built part.
     * @param aSpec
     *            the RELREC spec that built it (its {@code selection} is not recorded: the engine
     *            never selects).
     * @param aMembers
     *            the resolved members its source was built from.
     * @param aRecorded
     *            whether the partner row is recorded.
     * @return the part.
     */
    public static FindingMergePart relrec(MergedPart aPart, RelrecPartSpec aSpec,
            List<String> aMembers, boolean aRecorded)
    {
        return builder().kind(aPart.kind()).qualifier(aPart.qualifier()).source(aPart.source())
                .members(aMembers).partnerRecorded(aRecorded).dataset(aSpec.getRelrecDataset())
                .joinType(aSpec.getJoinType()).cardinality(aSpec.getCardinality())
                .includeUnmatchedDomains(aSpec.isIncludeUnmatchedDomains()).build();
    }


    /**
     * A supplemental part. Its partner row is never recorded (FMV-R10).
     *
     * @param aPart
     *            the built part.
     * @param aSpec
     *            the supplemental spec that built it.
     * @param aPrimarySupp
     *            whether it qualifies the primary (else the keyed partner of its qualifier).
     * @return the part.
     */
    public static FindingMergePart supp(MergedPart aPart, SuppMergeSpec aSpec, boolean aPrimarySupp)
    {
        return builder().kind(aPart.kind()).qualifier(aPart.qualifier()).source(aPart.source())
                .members(aSpec.getSuppDatasets()).partnerRecorded(false).keys(aSpec.getKeys())
                .primarySupp(aPrimarySupp).build();
    }


    /**
     * A function partner's part ({@code PLAN-feature-finding-merge-function-partners} FP-D2) of a
     * call that keeps blank keys (its {@code keep_missings} default):
     * {@link #function(String, String, String, String, List, List, Selection, boolean, String, List, boolean, boolean)}
     * with {@code aKeepMissings = true}.
     *
     * @param aFunction
     *            the function's authored name ({@code read_value}).
     * @param aQualifier
     *            the part's qualifier, {@code <function>:<dataset>} (FP-D3).
     * @param aSource
     *            the name of the table the call read, as its metadata spells it.
     * @param aDataset
     *            the call's {@code domain=}.
     * @param aMembers
     *            the resolved members the table was built from (several for a split-domain union).
     * @param aKeys
     *            the call's {@code group=} members, sided as authored.
     * @param aSelects
     *            what the call reads per key.
     * @param aFiltered
     *            whether the call has a {@code filter=}.
     * @param aTarget
     *            the column the call reads, or {@code null} (a group read).
     * @param aVia
     *            the bindings the call stands under.
     * @param aRecorded
     *            whether the partner row is recorded ({@code false} for a group read and a
     *            split-domain union, FP-D4).
     * @return the part.
     */
    public static FindingMergePart function(String aFunction, String aQualifier, String aSource,
            String aDataset, List<String> aMembers, List<KeyColumn> aKeys, Selection aSelects,
            boolean aFiltered, @Nullable String aTarget, List<String> aVia, boolean aRecorded)
    {
        return function(aFunction, aQualifier, aSource, aDataset, aMembers, aKeys, aSelects,
                aFiltered, aTarget, aVia, true, aRecorded);
    }


    /**
     * A function partner's part ({@code PLAN-feature-finding-merge-function-partners} FP-D2): a
     * {@link MergeKind#KEYED KEYED} part joined {@link JoinType#LEFT left} with no cardinality
     * check ({@link Cardinality#MANY_TO_MANY}), keeping blank keys as the call did and refusing a
     * numeric / character key pair as every keyed function call does ({@code typeChecked}).
     *
     * @param aFunction
     *            the function's authored name ({@code read_value}).
     * @param aQualifier
     *            the part's qualifier, {@code <function>:<dataset>} (FP-D3).
     * @param aSource
     *            the name of the table the call read, as its metadata spells it.
     * @param aDataset
     *            the call's {@code domain=}.
     * @param aMembers
     *            the resolved members the table was built from (several for a split-domain union).
     * @param aKeys
     *            the call's {@code group=} members, sided as authored.
     * @param aSelects
     *            what the call reads per key.
     * @param aFiltered
     *            whether the call has a {@code filter=}.
     * @param aTarget
     *            the column the call reads, or {@code null} (a group read).
     * @param aVia
     *            the bindings the call stands under.
     * @param aKeepMissings
     *            the call's {@code keep_missings}: whether a blank-keyed row takes part.
     * @param aRecorded
     *            whether the partner row is recorded ({@code false} for a group read and a
     *            split-domain union, FP-D4).
     * @return the part.
     */
    public static FindingMergePart function(String aFunction, String aQualifier, String aSource,
            String aDataset, List<String> aMembers, List<KeyColumn> aKeys, Selection aSelects,
            boolean aFiltered, @Nullable String aTarget, List<String> aVia, boolean aKeepMissings,
            boolean aRecorded)
    {
        return builder().kind(MergeKind.KEYED).qualifier(aQualifier).source(aSource)
                .dataset(aDataset).members(aMembers).keys(List.copyOf(aKeys))
                .joinType(JoinType.LEFT).cardinality(Cardinality.MANY_TO_MANY)
                .keepMissings(aKeepMissings).typeChecked(true).partnerRecorded(aRecorded)
                .function(aFunction).filtered(aFiltered).selects(aSelects).target(aTarget)
                .via(List.copyOf(aVia)).build();
    }


    /**
     * Whether this part is a function partner's: its {@code function} is set.
     *
     * @return {@code true} for a function part.
     */
    @JsonIgnore
    public boolean isFunctionPart()
    {
        return function != null;
    }


    /**
     * Whether any of the five function fields is set — what a report reader refuses under a
     * {@code Report_Version} that predates them (FP-D8).
     *
     * @return {@code true} when {@code function}, {@code filtered}, {@code selects}, {@code target}
     *         or {@code via} is set.
     */
    @JsonIgnore
    public boolean carriesFunctionFields()
    {
        return function != null || filtered || selects != null || target != null || via != null;
    }


    /**
     * The text this part's merge key renders to on a merged column ({@link MergeMeta#MERGE_KEYS},
     * written by the shared builder the same way): a keyed partner's key, a SUPP part's effective
     * key, a {@code Child} part's subject keys (bare); empty for a RELREC part.
     *
     * @return the rendered key.
     */
    @JsonIgnore
    public String renderedKeys()
    {
        return switch (kind)
        {
        case KEYED -> MergeMeta.renderKeys(Objects.requireNonNullElse(keys, List.of()));
        case SUPP -> MergeMeta
                .renderKeys(Objects.requireNonNullElse(keys, SuppMergeSpec.DEFAULT_KEYS));
        case CHILD -> MergeMeta.renderKeys(Objects
                .requireNonNullElse(subjectKeys, ChildMergeSpec.builder().build().getSubjectKeys())
                .stream().map(KeyColumn::of).toList());
        case RELREC, PRIMARY -> "";
        };
    }


    /**
     * The keyed spec this part replays. A function part's is always a left join with no cardinality
     * check: the call read every primary row, matched or not, and checked no cardinality (FP-D2);
     * its {@code keepMissings} and {@code typeChecked} are the call's, as recorded.
     *
     * @param aSupp
     *            the partner's own supplemental spec, or {@code null}.
     * @return the spec.
     */
    KeyedMergeSpec toKeyedSpec(@Nullable SuppMergeSpec aSupp)
    {
        boolean fn = isFunctionPart();
        return KeyedMergeSpec.builder().qualifier(qualifier).dataset(dataset)
                .keys(Objects.requireNonNullElse(keys, List.of()))
                .joinType(fn ? JoinType.LEFT : Objects.requireNonNullElse(joinType, JoinType.INNER))
                .joinAsString(joinAsString).keepMissings(keepMissings).typeChecked(typeChecked)
                .cardinality(fn ? Cardinality.MANY_TO_MANY
                        : Objects.requireNonNullElse(cardinality, Cardinality.MANY_TO_MANY))
                .supp(aSupp).build();
    }


    /**
     * The child spec this part replays.
     *
     * @return the spec.
     */
    ChildMergeSpec toChildSpec()
    {
        ChildMergeSpec.ChildMergeSpecBuilder b = ChildMergeSpec.builder().parentDataset(dataset)
                .joinType(Objects.requireNonNullElse(joinType, JoinType.INNER))
                .cardinality(cardinality);
        if (subjectKeys != null)
        {
            b.subjectKeys(subjectKeys);
        }
        if (idvarColumn != null)
        {
            b.idvarColumn(idvarColumn);
        }
        if (idvarvalColumn != null)
        {
            b.idvarvalColumn(idvarvalColumn);
        }
        if (rdomainColumn != null)
        {
            b.rdomainColumn(rdomainColumn);
        }
        return b.build();
    }


    /**
     * The RELREC spec this part replays.
     *
     * @return the spec.
     */
    RelrecPartSpec toRelrecSpec()
    {
        RelrecPartSpec.RelrecPartSpecBuilder b = RelrecPartSpec.builder()
                .joinType(Objects.requireNonNullElse(joinType, JoinType.INNER))
                .cardinality(cardinality).includeUnmatchedDomains(includeUnmatchedDomains);
        if (dataset != null)
        {
            b.relrecDataset(dataset);
        }
        return b.build();
    }


    /**
     * The supplemental spec this part replays.
     *
     * @return the spec.
     */
    SuppMergeSpec toSuppSpec()
    {
        return SuppMergeSpec.builder().suppDatasets(members).keys(keys).build();
    }
}
