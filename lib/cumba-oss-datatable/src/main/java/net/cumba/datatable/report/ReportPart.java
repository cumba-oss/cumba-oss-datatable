package net.cumba.datatable.report;

// OSS-IDENTITY datatable-merge: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

/**
 * The parts of an attached validation report a manager materialises as a table
 * ({@code IDataTableManager.getReportPartAsTable}): the flattened findings, the rules of the run
 * and its data sets (PLAN-full-validation-report-view §4.1). On the remote protocol the part
 * travels as its {@link #name()}.
 */
public enum ReportPart
{

    /**
     * The findings, one row per row-level (or data-set-level) occurrence — the same table as
     * {@code IDataTableManager.getReportAsTable}.
     */
    FINDINGS,

    /** The rules of the run, one row per {@link ValidationRuleEntry}. */
    RULES,

    /** The data sets of the run, one row per {@link ValidationDatasetEntry}. */
    DATASETS,

    /**
     * The finding review's reviewer's-guide summary (PLAN-feature-finding-review-status RV-4): one
     * row per finding group × review status. Served only by a manager that reports
     * {@code Feature.FINDING_REVIEW}, while the review is active for the library; a peer that does
     * not know the part refuses it, so a client asks for it only under that feature.
     */
    REVIEW_SUMMARY,

    /**
     * The finding review's <i>Review detail</i> rows (PLAN-feature-finding-review-status RV-4,
     * round 1 M4): one row per comment version and per status event, over the summary's findings (a
     * RESOLVED finding or a status with {@code export: false} has none). Served under the same
     * condition as {@link #REVIEW_SUMMARY}.
     */
    REVIEW_DETAIL;
}
