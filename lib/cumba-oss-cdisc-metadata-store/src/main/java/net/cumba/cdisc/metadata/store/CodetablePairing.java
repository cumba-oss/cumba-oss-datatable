package net.cumba.cdisc.metadata.store;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * One pairing of a codetable sheet: a key tuple paired with one listed term of a codelist, or with
 * a whole codelist (both term components {@code null}: the codetable's "Additional Response
 * Codelists" column). Identifiers only.
 *
 * @param keyValues
 *            the key values, in the order of the sheet's {@link CodetableSheet#keyVariables()}
 * @param codelistConceptId
 *            the paired codelist's C-code
 * @param codelistSubmissionValue
 *            the paired codelist's submission value as the header names it; {@code null} when the
 *            file does not name it
 * @param termConceptId
 *            the paired term's C-code; {@code null} for a whole-codelist pairing, or for a term
 *            whose C-code cell is not a C-code (then the pairing is
 *            {@link CodetableRole#UNCLASSIFIED})
 * @param termSubmissionValue
 *            the paired term's submission value; {@code null} for a whole-codelist pairing
 * @param role
 *            what the codelist stands for relative to the key's test
 */
public record CodetablePairing(List<String> keyValues, String codelistConceptId,
        @Nullable String codelistSubmissionValue, @Nullable String termConceptId,
        @Nullable String termSubmissionValue, CodetableRole role)
{

    private static final Comparator<@Nullable String> NULLS_FIRST = Comparator
            .nullsFirst(Comparator.naturalOrder());

    /** The deterministic order the store writes pairings in. */
    static final Comparator<CodetablePairing> ORDER = Comparator
            .comparing(CodetablePairing::keyValues, CodetablePairing::compareLists)
            .thenComparing(CodetablePairing::codelistConceptId)
            .thenComparing(CodetablePairing::codelistSubmissionValue, NULLS_FIRST)
            .thenComparing(CodetablePairing::termConceptId, NULLS_FIRST)
            .thenComparing(CodetablePairing::termSubmissionValue, NULLS_FIRST)
            .thenComparing(CodetablePairing::role);

    /** Validates the components and copies the key values. */
    public CodetablePairing
    {
        keyValues = List.copyOf(Objects.requireNonNull(keyValues, "keyValues"));
        Objects.requireNonNull(codelistConceptId, "codelistConceptId");
        Objects.requireNonNull(role, "role");
    }


    /** Whether this pairing names a whole codelist rather than one listed term. */
    public boolean wholeCodelist()
    {
        return termConceptId == null && termSubmissionValue == null;
    }


    private static int compareLists(List<String> aLeft, List<String> aRight)
    {
        for (int i = 0; i < Math.min(aLeft.size(), aRight.size()); i++)
        {
            int byElement = aLeft.get(i).compareTo(aRight.get(i));
            if (byElement != 0)
            {
                return byElement;
            }
        }
        return Integer.compare(aLeft.size(), aRight.size());
    }
}
