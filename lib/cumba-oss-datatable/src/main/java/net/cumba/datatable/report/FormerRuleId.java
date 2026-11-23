package net.cumba.datatable.report;

// OSS-IDENTITY datatable-merge: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

/**
 * One rule id that was merged into a reported rule (PLAN-bugfix-corej-rule-per-domain-copies, owner
 * ruling R4: <i>"map them to the surviving id"</i>), as the engine reports it on the surviving
 * rule's {@link ValidationRuleEntry#getFormerRuleIds() entry}: the removed id, the datasets of
 * <b>this run</b> the removed rule's own scope covered — resolved by the engine with its own scope
 * matcher (domains, classes and ADaM structures alike), so no reader resolves a scope — and the map
 * class ({@code UNION}, {@code GENERALISED}, {@code ALIGN}, {@code REWRITE},
 * {@code VERSION-WIDENED}). A finding review reads it to let a rating written under the removed id
 * follow its finding on exactly those datasets (MD-17); the class decides whether that rating shows
 * "rule changed" (MD-10).
 *
 * @param id
 *            the removed rule id.
 * @param datasets
 *            the datasets of this run the removed rule's scope covered, sorted as reported; empty
 *            when it covered none.
 * @param mapClass
 *            the map class, as reported; {@code null} when the source states none.
 */
public record FormerRuleId(@JsonProperty("id") String id,
        @JsonProperty("datasets") List<String> datasets,
        @JsonProperty("class") @Nullable String mapClass)
{

    /** The one map class that leaves the check on every covered dataset unchanged (MD-10). */
    public static final String UNION = "UNION";

    /**
     * Normalises: an absent dataset list reads as empty.
     *
     * @param id
     *            the removed rule id.
     * @param datasets
     *            the covered datasets, or {@code null}.
     * @param mapClass
     *            the map class, or {@code null}.
     */
    @JsonCreator
    public FormerRuleId
    {
        datasets = datasets == null ? List.of() : List.copyOf(datasets);
    }


    /**
     * Returns whether the removed rule's scope covered the dataset (letter case ignored).
     *
     * @param aDataset
     *            the dataset name, or {@code null}.
     * @return {@code true} when it is one of {@link #datasets()}.
     */
    public boolean covers(@Nullable String aDataset)
    {
        if (aDataset == null)
        {
            return false;
        }
        String up = aDataset.toUpperCase(Locale.ROOT);
        for (String d : datasets)
        {
            if (d != null && d.toUpperCase(Locale.ROOT).equals(up))
            {
                return true;
            }
        }
        return false;
    }


    /**
     * Returns whether the merge left the check unchanged on the covered datasets: a {@code UNION}
     * row (MD-10). Every other class, and an unstated one, changed it.
     *
     * @return {@code true} for {@link #UNION}.
     */
    @JsonIgnore
    public boolean isUnion()
    {
        return UNION.equals(mapClass);
    }
}
