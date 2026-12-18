package net.cumba.datatable.report;

// OSS-IDENTITY datatable-merge: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.Collections;
import java.util.List;
import lombok.Builder;
import lombok.Value;
import lombok.extern.jackson.Jacksonized;
import org.jspecify.annotations.Nullable;

/**
 * One rule of a validation run as the report's source lists it: its identity, its outcome and the
 * metadata the format carries (PLAN-full-validation-report-view §4.1). Part of a
 * {@link ValidationRunSummary}; the capabilities of the summary say which fields the source reports
 * at all.
 *
 * <p>
 * Counts are {@code -1} when the source does not state them. The declared severity is a <b>string,
 * exactly as reported</b> — ⛔ never routed through {@code Severity.fromJson}, which falls back to
 * {@code WARNING} for a word it does not know (a severity the report never stated). The per-rule
 * skip reasons are not duplicated here: skips live once, in
 * {@link ValidationReport#getSkippedRules()} (RV13), and a table derives them per rule.
 * </p>
 */
@Value
@Builder(toBuilder = true)
@Jacksonized
public class ValidationRuleEntry
{

    /** Unknown count. */
    public static final int UNKNOWN_COUNT = -1;

    /** The rule's identifier as the findings carry it (CORE id, Pinnacle 21 id, …). */
    private final String ruleId;

    /** The rule's version, when reported. */
    private final @Nullable String version;

    /** The normalised outcome; {@link RuleRunStatus#UNKNOWN} when the source states none. */
    private final @Nullable RuleRunStatus status;

    /** The outcome exactly as the source wrote it (RV3). */
    private final @Nullable String rawStatus;

    /** The rule's message — a finding's message, or the rule's declared outcome message. */
    private final @Nullable String message;

    /** The rule's description, when the format carries one. */
    private final @Nullable String description;

    /** The rule's declared severity as reported ({@code "Error"}, …), never parsed. */
    private final @Nullable String severity;

    /** The rule's category, when reported. */
    private final @Nullable String category;

    /** The CDISC rule ids as reported (comma-separated when several). */
    private final @Nullable String cdiscRuleIds;

    /** The FDA rule ids as reported. */
    private final @Nullable String fdaRuleIds;

    /** The PMDA rule ids as reported. */
    private final @Nullable String pmdaRuleIds;

    /** Other publisher ids as reported (a Pinnacle 21 "Publisher ID" cell, …). */
    private final @Nullable String otherRuleIds;

    /**
     * The key the rule's forward RELREC merge paired on, as reported (e.g.
     * {@code "STUDYID, USUBJID, RELID"}); coreJ v2 only, {@code null} when the rule states none or
     * the source does not carry it (PLAN-feature-rest-report-surface RS3). An older remote peer
     * reads it as {@code null}: the summary's reader ignores an unknown field.
     */
    private final @Nullable String relrecKey;

    /** The number of findings the rule reported; {@link #UNKNOWN_COUNT} when unknown. */
    @Builder.Default
    private final int findingCount = UNKNOWN_COUNT;

    /** The data sets (domains) the rule reported findings on, in first-seen order. */
    private final @Nullable List<String> datasets;

    /** How often the rule executed, per (rule × data set); {@link #UNKNOWN_COUNT} when unknown. */
    @Builder.Default
    private final int executedCount = UNKNOWN_COUNT;

    /**
     * How often the rule was skipped, per (rule × data set); {@link #UNKNOWN_COUNT} when unknown.
     */
    @Builder.Default
    private final int skippedCount = UNKNOWN_COUNT;

    /** How often the rule errored, per (rule × data set); {@link #UNKNOWN_COUNT} when unknown. */
    @Builder.Default
    private final int erroredCount = UNKNOWN_COUNT;

    /** The first execution error's message, when the rule errored. */
    private final @Nullable String errorMessage;

    /**
     * The rule's runtime in milliseconds summed over its data sets; {@code -1} when not measured.
     */
    @Builder.Default
    private final long runtimeMillis = -1L;

    /**
     * The data sets the rule <b>executed</b> on (its execution status per data set was EXECUTED),
     * sorted; {@code null} = <b>unknown</b> (a CORE / Pinnacle 21 / v1 / older coreJ report), never
     * "not executed" (PLAN-feature-finding-review-status RD-6 / RV-15). A finding review reads it
     * to tell a finding the newer run did not re-check from one it fixed.
     */
    private final @Nullable List<String> executedDatasets;

    /**
     * The subset of {@link #getExecutedDatasets() executedDatasets} on which the per-rule findings
     * cap cut the rule's findings; {@code null} = unknown. A consumer that sees a data set here
     * cannot prove a fix on it (RD-6).
     */
    private final @Nullable List<String> cappedDatasets;

    /**
     * The rule ids the engine's rule-id map merged into this rule, each with the datasets of this
     * run its own scope covered and its map class (PLAN-bugfix-corej-rule-per-domain-copies B2;
     * coreJ v2 only); {@code null} = none reported. An older remote peer does not send it, and a
     * rule nothing was merged into states none: both read as empty (RO-D8).
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private final @Nullable List<FormerRuleId> formerRuleIds;

    /**
     * The content hash of the rule as the run executed it - the hash of its entry in the package
     * the run loaded (coreJ v2 {@code rule_hash}, PLAN-feature-rule-view-source-docs RSD-C17);
     * {@code null} when the report records none (an older engine, another format). A reader tells
     * the rule as run from a later edit of the same rule id by comparing it with the installed
     * corpus's hashes. An older remote peer does not send it and reads past it.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private final @Nullable String ruleHash;

    /**
     * The template this rule was generated from, for a generated copy of an ADaM name template or a
     * declared {@code &NAME&} template (coreJ v2 {@code template_id},
     * {@code PLAN-bugfix-expanded-rule-template-id.md} TI-D4): the authored rule the installed
     * corpus ships, whose version, hash and publisher ids the copy's entry reports. {@code null}
     * for an authored rule and on every path that does not state it. An older remote peer does not
     * send it and reads past it.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private final @Nullable String templateId;

    /**
     * Returns the normalised outcome.
     *
     * @return the status, {@link RuleRunStatus#UNKNOWN} when none; never {@code null}.
     */
    public RuleRunStatus getStatus()
    {
        return status != null ? status : RuleRunStatus.UNKNOWN;
    }


    /**
     * Returns a read only view of the data sets with findings.
     *
     * @return the data sets, empty when none; never {@code null}.
     */
    public List<String> getDatasets()
    {
        return datasets == null ? Collections.emptyList() : Collections.unmodifiableList(datasets);
    }


    /**
     * Returns a read only view of the ids merged into this rule.
     *
     * @return the former ids, empty when none were reported; never {@code null}.
     */
    public List<FormerRuleId> getFormerRuleIds()
    {
        return formerRuleIds == null ? Collections.emptyList()
                : Collections.unmodifiableList(formerRuleIds);
    }
}
