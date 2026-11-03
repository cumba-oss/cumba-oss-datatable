package net.cumba.cdisc.metadata.store;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.TreeSet;
import org.jspecify.annotations.Nullable;

/**
 * One read sheet of a codetable edition: its domain, its key variables (domain-resolved) and its
 * pairings. Identifiers only.
 *
 * @param name
 *            the sheet name as the file holds it
 * @param domain
 *            the SDTM domain the sheet keys ({@code RS}, {@code DD}, …; {@code FA} for a
 *            findings-about sheet)
 * @param keyVariables
 *            the key variables, e.g. {@code [RSCAT, RSTESTCD]}
 * @param sheetDate
 *            the date the sheet name carries ({@code yyyy-MM-dd}), or {@code null} when it carries
 *            none
 * @param pairings
 *            the pairings, sorted and de-duplicated
 */
public record CodetableSheet(String name, String domain, List<String> keyVariables,
        @Nullable String sheetDate, List<CodetablePairing> pairings)
{

    /** Validates the components; sorts and de-duplicates the pairings. */
    public CodetableSheet
    {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(domain, "domain");
        keyVariables = List.copyOf(Objects.requireNonNull(keyVariables, "keyVariables"));
        TreeSet<CodetablePairing> sorted = new TreeSet<>(CodetablePairing.ORDER);
        for (CodetablePairing pairing : Objects.requireNonNull(pairings, "pairings"))
        {
            if (pairing.keyValues().size() != keyVariables.size())
            {
                throw new IllegalArgumentException(
                        "sheet " + name + ": a pairing holds " + pairing.keyValues().size()
                                + " key values for " + keyVariables.size() + " key variables");
            }
            sorted.add(pairing);
        }
        pairings = List.copyOf(new ArrayList<>(sorted));
    }
}
