package net.cumba.cdisc.metadata.store.standards;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.cumba.cdisc.metadata.store.StoredVariable;
import org.junit.jupiter.api.Test;

/**
 * {@link StandardVariable#scalarAttributes(StoredVariable)} publishes every scalar field of a
 * stored variable under its attribute key, in one fixed order, and none of the list-valued ones;
 * {@link StandardVariable#byOrdinal(List)} sorts by the published ordinal with the unusable ones
 * last.
 */
class StandardVariableTest
{

    private static StoredVariable variable(String aName, String aOrdinal)
    {
        return new StoredVariable(aName, null, aOrdinal, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null);
    }


    @Test
    void everyScalarFieldIsPublishedInTheFixedOrder()
    {
        StoredVariable v = new StoredVariable("AETERM", "Reported Term", "9", "Req", "Topic",
                "Char", "Verbatim term", List.of("A"), "MedDRA", List.of("Y"), "Topic variable",
                "The reported term", "Note", "HEADACHE", "Not in SDTM", "C83371", List.of("C1"));

        Map<String, String> expected = new LinkedHashMap<>();
        expected.put("role", "Topic");
        expected.put("core", "Req");
        expected.put("simpleDatatype", "Char");
        expected.put("label", "Reported Term");
        expected.put("ordinal", "9");
        expected.put("description", "Verbatim term");
        expected.put("roleDescription", "Topic variable");
        expected.put("definition", "The reported term");
        expected.put("notes", "Note");
        expected.put("examples", "HEADACHE");
        expected.put("usageRestrictions", "Not in SDTM");
        expected.put("variableCcode", "C83371");
        expected.put("describedValueDomain", "MedDRA");

        Map<String, String> attrs = StandardVariable.scalarAttributes(v);
        assertEquals(expected, attrs);
        assertEquals(List.copyOf(expected.keySet()), List.copyOf(attrs.keySet()),
                "the insertion order is part of the row");
    }


    @Test
    void anUnparseableOrdinalSortsLastLikeAMissingOne()
    {
        List<StoredVariable> sorted = StandardVariable
                .byOrdinal(List.of(variable("X", "x"), variable("NONE", null), variable("B", "2"),
                        variable("EMPTY", ""), variable("A", "1")));

        assertEquals(List.of("A", "B", "X", "NONE", "EMPTY"),
                sorted.stream().map(StoredVariable::name).toList());
    }
}
