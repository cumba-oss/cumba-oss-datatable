package net.cumba.cdisc.metadata.store.standards;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import net.cumba.cdisc.metadata.store.StoredField;
import org.junit.jupiter.api.Test;

/**
 * {@link CdashDomain#ordered(List)}: the named fields by their published ordinal (surrounding
 * blanks allowed); a field without a usable ordinal — none, blank or not a number — sorts after
 * every numbered one, in its stored order; a nameless field is dropped.
 */
class CdashDomainTest
{

    private static StoredField field(String aName, String aOrdinal)
    {
        return new StoredField(aName, null, aOrdinal, null, null, null, null, null, null, null,
                null, null, null, null);
    }


    @Test
    void fieldsSortByOrdinalWithTheUnusableOnesLast()
    {
        List<StoredField> ordered = CdashDomain
                .ordered(List.of(field("NOORD", null), field("TEXT", "x"), field("B", "2"),
                        field("", "0"), field("BLANK", " "), field("A", " 1 ")));

        assertEquals(List.of("A", "B", "NOORD", "TEXT", "BLANK"),
                ordered.stream().map(StoredField::name).toList());
    }
}
