package net.cumba.datatable;

// OSS-IDENTITY datatable-engine-api: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

/**
 * What a value-level where clause reads from the rows of one source &mdash; a table, a table model,
 * a single record &mdash; for its check variables: a {@link #cell cell's state} and, for a present
 * value, its {@link #text text} (PLAN-bugfix-vlm-matcher-missing-ne section 4.1).
 *
 * <p>
 * <b>Allocation-free by shape</b> (owner ruling 2026-11-21 on BF-C10: the shape
 * {@code Function<String, ValueLevelCell>} built one text cell per check per row, +63 B per resolve
 * measured): every state is a shared constant ({@link ValueLevelCell.State}, one cached
 * {@link ValueLevelCell.Missing} per kind), and the text is the value's stored string. The row is
 * an argument, so a table-backed reader is built once per table, not once per row.
 * </p>
 *
 * <p>
 * <b>The call protocol.</b> {@link ValueLevelMatch} asks {@link #cell} first and calls
 * {@link #text} only when that answered {@link ValueLevelCell.State#TEXT}, directly after it, with
 * the same variable and row and no other call in between; a reader may answer {@link #text} from
 * what {@link #cell} read. Neither call answers {@code null}: a missing value is a
 * {@link ValueLevelCell.Missing missing cell} of its kind, an absent column of the value list's own
 * dataset is {@link ValueLevelCell.State#ABSENT}, a value not read is
 * {@link ValueLevelCell.State#UNREAD}.
 * </p>
 */
public interface ValueLevelReader
{

    /**
     * The state of a variable's cell at a row.
     *
     * @param aVariable
     *            the check variable, as the define names it.
     * @param aRow
     *            the row; a reader of a single record ignores it.
     * @return {@link ValueLevelCell.State#TEXT} for a present value (its text by {@link #text}),
     *         the {@link ValueLevelCell#missing cached missing cell} of a missing value's kind,
     *         {@link ValueLevelCell.State#ABSENT} or {@link ValueLevelCell.State#UNREAD}; never
     *         {@code null}.
     */
    ValueLevelCell cell(String aVariable, int aRow);


    /**
     * The text of a variable's present value at a row: a stored string as it is (a blank one
     * included; the matcher compares a blank text as {@code ""}), any other value its string form.
     * Called only directly after {@link #cell} answered {@link ValueLevelCell.State#TEXT} for the
     * same variable and row.
     *
     * @param aVariable
     *            the check variable.
     * @param aRow
     *            the row.
     * @return the text; never {@code null}.
     */
    String text(String aVariable, int aRow);
}
