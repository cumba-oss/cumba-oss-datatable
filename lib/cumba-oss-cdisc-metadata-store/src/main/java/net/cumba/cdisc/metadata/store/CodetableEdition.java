package net.cumba.cdisc.metadata.store;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * One edition of one codetable, as the user's folder held it at seed time: the codetable id (the
 * file name's prefix, upper case: {@code ONCOLOGY}, {@code DD}, …), the edition date (the file
 * name's date) and its read sheets.
 *
 * @param id
 *            the codetable id, upper case
 * @param edition
 *            the edition date, {@code yyyy-MM-dd}
 * @param sheets
 *            the read sheets, sorted by name
 */
public record CodetableEdition(String id, String edition, List<CodetableSheet> sheets)
{

    /** The deterministic order of editions: by id, then by date. */
    static final Comparator<CodetableEdition> ORDER = Comparator.comparing(CodetableEdition::id)
            .thenComparing(CodetableEdition::edition);

    /** Validates the components and sorts the sheets by name. */
    public CodetableEdition
    {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(edition, "edition");
        sheets = List.copyOf(Objects.requireNonNull(sheets, "sheets").stream()
                .sorted(Comparator.comparing(CodetableSheet::name)).toList());
        for (int i = 1; i < sheets.size(); i++)
        {
            if (sheets.get(i - 1).name().equals(sheets.get(i).name()))
            {
                throw new IllegalArgumentException("codetable " + id + "@" + edition
                        + " holds two sheets named " + sheets.get(i).name());
            }
        }
    }
}
