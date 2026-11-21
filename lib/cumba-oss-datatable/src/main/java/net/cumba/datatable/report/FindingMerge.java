package net.cumba.datatable.report;

// OSS-IDENTITY datatable-merge: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.ArrayList;
import java.util.List;
import lombok.Builder;
import lombok.NonNull;
import lombok.Singular;
import lombok.Value;
import lombok.extern.jackson.Jacksonized;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.merge.Cardinality;
import net.cumba.datatable.merge.DatasetResolver;
import net.cumba.datatable.merge.KeyColumn;
import net.cumba.datatable.merge.MergeException;
import net.cumba.datatable.merge.MergeKind;
import net.cumba.datatable.merge.MergeNaming;
import net.cumba.datatable.merge.MergeRequest;
import net.cumba.datatable.merge.MergeStandard;
import net.cumba.datatable.merge.MergedTable;
import net.cumba.datatable.merge.MergedTables;
import org.jspecify.annotations.Nullable;

/**
 * The merge a finding was evaluated on — the engine's merge signature, serialised
 * ({@code PLAN-feature-finding-merge-view} FMV-D1): the parts of every stage of the merged
 * evaluation view, the standard and the primary's domain the merge read them under, and whether the
 * merge can be replayed without the engine.
 *
 * <ul>
 * <li>{@code stages} — one per {@link MergedTables#build} call, in build order: a chained key
 * ({@code POOLDEF.USUBJID}) builds a later stage on the table the earlier ones built. Each stage
 * lists its parts ({@link FindingMergePart}) in column order, the primary not included.
 * {@link #getParts()} is every stage's parts in order — the columns of {@link PartnerRowSlab}.</li>
 * <li>{@code standard} — the {@link MergeStandard} the {@code SUPP--} / RELREC datasets were read
 * under.</li>
 * <li>{@code primaryDomain} — the primary's domain for the {@code RDOMAIN} comparisons, or
 * {@code null} to read it off the primary.</li>
 * <li>{@code replayable} — {@code false} when a keyed partner was filtered before the merge (a
 * {@code Match_Datasets} {@code Filter}: no replay without the engine, FMV-G3).</li>
 * </ul>
 *
 * <p>
 * The engine's merge always names its columns {@link MergeNaming#QUALIFIED} ({@code DM.AGE}) and
 * publishes the {@code _matched_} flags; a replay does the same. Excluded from the finding's
 * identity (FMV-D2). Two value-equal descriptors render the same {@link #key()}.
 * </p>
 */
@Value
@Builder(toBuilder = true)
@Jacksonized
@JsonInclude(JsonInclude.Include.NON_NULL)
public class FindingMerge
{

    @NonNull
    @Singular
    List<List<FindingMergePart>> stages;

    @NonNull
    @Builder.Default
    MergeStandard standard = MergeStandard.UNKNOWN;

    @Nullable
    String primaryDomain;

    @Builder.Default
    boolean replayable = true;

    /**
     * Every stage's parts, in order: the part index {@link PartnerRowSlab} and
     * {@link MergedTable#parts()} (minus the primary) of a single stage use.
     *
     * @return the parts; never empty for an engine's merge.
     */
    @JsonIgnore
    public List<FindingMergePart> getParts()
    {
        List<FindingMergePart> out = new ArrayList<>();
        for (List<FindingMergePart> stage : stages)
        {
            out.addAll(stage);
        }
        return List.copyOf(out);
    }


    /**
     * The number of {@link #getParts()}, without copying them (a per-row reader asks it).
     *
     * @return every stage's part count, summed.
     */
    @JsonIgnore
    public int partCount()
    {
        int count = 0;
        for (List<FindingMergePart> stage : stages)
        {
            count += stage.size();
        }
        return count;
    }


    /**
     * Whether some part of some stage is a function partner's
     * ({@code PLAN-feature-finding-merge-function-partners} FP-D2, FP-D8: what makes a report
     * {@code "2.2"}).
     *
     * @return {@code true} when a part {@link FindingMergePart#isFunctionPart() is a function
     *         part}.
     */
    public boolean hasFunctionPart()
    {
        for (List<FindingMergePart> stage : stages)
        {
            for (FindingMergePart p : stage)
            {
                if (p.isFunctionPart())
                {
                    return true;
                }
            }
        }
        return false;
    }


    /**
     * The request that replays stage {@code aStage} on the table built so far
     * ({@code PLAN-feature-finding-merge-view} §2.3): the stage's keyed parts (each with its own
     * supplemental part), its {@code Child} spec, its RELREC spec and the primary's supplemental
     * spec, read back from the parts that carry them; qualified naming, {@code _matched_} flags,
     * the recorded standard and primary domain. A function partner's part replays as a left keyed
     * join with no cardinality check, no partner filter and no supplemental spec, whatever it
     * records ({@code PLAN-feature-finding-merge-function-partners} FP-D2, FP-D5).
     *
     * @param aStage
     *            the stage, {@code 0 <= aStage < stages.size()}.
     * @param aStagePrimary
     *            the primary for stage 0, else the table stage {@code aStage - 1} built.
     * @param aResolver
     *            resolves the names the parts ask for ({@code FindingMergePart.dataset}, the
     *            supplemental and RELREC datasets) to the members recorded in
     *            {@code FindingMergePart.members}.
     * @return the request.
     * @throws IllegalStateException
     *             when the merge is not replayable.
     * @throws IndexOutOfBoundsException
     *             for an invalid stage.
     */
    public MergeRequest toRequest(int aStage, IDataTable aStagePrimary, DatasetResolver aResolver)
    {
        if (!replayable)
        {
            throw new IllegalStateException(
                    "the merge filters a partner before matching; it cannot be replayed");
        }
        List<FindingMergePart> parts = stages.get(aStage);
        MergeRequest.MergeRequestBuilder b = MergeRequest.builder().primary(aStagePrimary)
                .primaryDomain(primaryDomain).resolver(aResolver).naming(MergeNaming.QUALIFIED)
                .matchedFlags(true).standard(standard);
        boolean child = false;
        boolean relrec = false;
        for (FindingMergePart p : parts)
        {
            switch (p.getKind())
            {
            case KEYED -> b.keyed(p.isFunctionPart() ? p.toKeyedSpec(null)
                    : p.toKeyedSpec(suppSpecOf(partnerSupp(parts, p.getQualifier()))));
            case CHILD ->
            {
                if (!child)
                {
                    b.child(p.toChildSpec());
                    child = true;
                }
            }
            case RELREC ->
            {
                if (!relrec)
                {
                    b.relrec(p.toRelrecSpec());
                    relrec = true;
                }
            }
            case SUPP ->
            {
                if (p.isPrimarySupp())
                {
                    b.supp(p.toSuppSpec());
                }
            }
            case PRIMARY -> throw new IllegalStateException(
                    "a finding merge lists no primary part: " + p.getQualifier());
            }
        }
        return b.build();
    }


    /**
     * Replays the merge on the given primary, stage by stage.
     *
     * @param aPrimary
     *            the primary data set (the finding's member).
     * @param aResolver
     *            the resolver of {@link #toRequest}.
     * @return the table of every stage, in order; the last one is the merged evaluation view.
     * @throws MergeException
     *             when a stage cannot be built.
     * @throws IllegalStateException
     *             when the merge is not replayable or no implementation is on the class path.
     */
    public List<MergedTable> replay(IDataTable aPrimary, DatasetResolver aResolver)
        throws MergeException
    {
        List<MergedTable> out = new ArrayList<>(stages.size());
        IDataTable primary = aPrimary;
        for (int s = 0; s < stages.size(); s++)
        {
            MergedTable view = MergedTables.build(toRequest(s, primary, aResolver));
            out.add(view);
            primary = view;
        }
        return out;
    }


    /**
     * The canonical text of the whole descriptor (FMV-D1, FMV-D11): every field of every part of
     * every stage, the standard, the primary domain and {@code replayable}, each name escaped, so
     * value-equal descriptors render equal keys and descriptors differing in any field render
     * different ones. The merged view's reuse key and the report row's {@code _merge_key}.
     *
     * @return the key.
     */
    public String key()
    {
        StringBuilder sb = new StringBuilder(64);
        sb.append(standard.name()).append(';').append(text(primaryDomain)).append(';')
                .append(replayable ? 'R' : 'N');
        for (List<FindingMergePart> stage : stages)
        {
            sb.append('|');
            for (int i = 0; i < stage.size(); i++)
            {
                if (i > 0)
                {
                    sb.append('+');
                }
                appendPart(sb, stage.get(i));
            }
        }
        return sb.toString();
    }


    private static @Nullable FindingMergePart partnerSupp(List<FindingMergePart> aParts,
            String aQualifier)
    {
        for (FindingMergePart p : aParts)
        {
            if (p.getKind() == MergeKind.SUPP && !p.isPrimarySupp()
                    && p.getQualifier().equals(aQualifier))
            {
                return p;
            }
        }
        return null;
    }


    private static net.cumba.datatable.merge.@Nullable SuppMergeSpec suppSpecOf(
            @Nullable FindingMergePart aPart)
    {
        return aPart == null ? null : aPart.toSuppSpec();
    }


    private static void appendPart(StringBuilder aOut, FindingMergePart aPart)
    {
        aOut.append(aPart.getKind().name()).append('(').append(esc(aPart.getQualifier()))
                .append(';').append(esc(aPart.getSource())).append(';')
                .append(text(aPart.getDataset())).append(';').append(names(aPart.getMembers()))
                .append(';').append(keys(aPart.getKeys())).append(';')
                .append(aPart.getJoinType() == null ? "~" : aPart.getJoinType().text()).append(';')
                .append(flag(aPart.isJoinAsString())).append(flag(aPart.isKeepMissings()))
                .append(flag(aPart.isTypeChecked())).append(';')
                .append(cardinality(aPart.getCardinality())).append(';')
                .append(aPart.getSubjectKeys() == null ? "~" : names(aPart.getSubjectKeys()))
                .append(';').append(text(aPart.getIdvarColumn())).append(';')
                .append(text(aPart.getIdvarvalColumn())).append(';')
                .append(text(aPart.getRdomainColumn())).append(';')
                .append(flag(aPart.isIncludeUnmatchedDomains())).append(flag(aPart.isPrimarySupp()))
                .append(flag(aPart.isPartnerRecorded()));
        if (aPart.carriesFunctionFields())
        {
            // PLAN-feature-finding-merge-function-partners FP-D2: five more fields, rendered
            // only on a part that carries one, so every other part keeps its key. The field
            // count tells the two shapes apart, so the rendering stays injective.
            aOut.append(';').append(text(aPart.getFunction())).append(';')
                    .append(flag(aPart.isFiltered())).append(';')
                    .append(aPart.getSelects() == null ? "~" : aPart.getSelects().name())
                    .append(';').append(text(aPart.getTarget())).append(';')
                    .append(aPart.getVia() == null ? "~" : names(aPart.getVia()));
        }
        aOut.append(')');
    }


    private static char flag(boolean aValue)
    {
        return aValue ? '1' : '0';
    }


    private static String cardinality(@Nullable Cardinality aCardinality)
    {
        return aCardinality == null ? "~" : aCardinality.text();
    }


    private static String keys(@Nullable List<KeyColumn> aKeys)
    {
        if (aKeys == null)
        {
            return "~";
        }
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < aKeys.size(); i++)
        {
            if (i > 0)
            {
                sb.append(',');
            }
            sb.append(esc(aKeys.get(i).left())).append('=').append(esc(aKeys.get(i).right()));
        }
        return sb.append(']').toString();
    }


    private static String names(List<String> aNames)
    {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < aNames.size(); i++)
        {
            if (i > 0)
            {
                sb.append(',');
            }
            sb.append(esc(aNames.get(i)));
        }
        return sb.append(']').toString();
    }


    /** A nullable name: {@code ~} for none, else the escaped name. */
    private static String text(@Nullable String aValue)
    {
        return aValue == null ? "~" : esc(aValue);
    }


    /** Escapes every character the key's grammar uses, so the rendering stays injective. */
    private static String esc(String aValue)
    {
        StringBuilder sb = null;
        for (int i = 0; i < aValue.length(); i++)
        {
            char c = aValue.charAt(i);
            if ("\\;|+()[],=~".indexOf(c) >= 0)
            {
                if (sb == null)
                {
                    sb = new StringBuilder(aValue.length() + 4).append(aValue, 0, i);
                }
                sb.append('\\');
            }
            if (sb != null)
            {
                sb.append(c);
            }
        }
        return sb == null ? aValue : sb.toString();
    }
}
