package net.cumba.cdisc.metadata.store.standards;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.cumba.cdisc.metadata.store.StoredVariable;
import org.jspecify.annotations.Nullable;

/**
 * One variable of a standards walk: the {@code --}-substituted name, every scalar attribute the
 * source published ({@link LibraryVariableAttributes#KEYS} minus {@code name}) and where the row
 * came from.
 *
 * @param name
 *            the substituted variable name
 * @param attributes
 *            the published scalar attributes, insertion-ordered
 * @param provenance
 *            the walk tier and product that supplied the row
 */
public record StandardVariable(String name, Map<String, String> attributes, Provenance provenance)
{

    public StandardVariable
    {
        Objects.requireNonNull(name, "name");
        // an unmodifiable VIEW, not a copy: the walks build each row's map and never touch it
        // again, and a copy per row would cost the hot path an allocation for nothing
        attributes = Collections.unmodifiableMap(Objects.requireNonNull(attributes, "attributes"));
        Objects.requireNonNull(provenance, "provenance");
    }


    /** The row's {@code role}, or {@code ""} when it publishes none. */
    public String role()
    {
        return attributes.getOrDefault("role", "");
    }


    /**
     * The Python-{@code variables_metadata}-shaped row: the substituted name plus every scalar
     * source attribute the variable published. Unmodifiable.
     */
    public Map<String, String> toAttributeMap()
    {
        Map<String, String> out = new LinkedHashMap<>(attributes);
        out.put("name", name);
        return Collections.unmodifiableMap(out);
    }


    /**
     * ⭐ The ONE place a stored variable becomes a filter row. Publishes every <b>scalar</b> field
     * the source populated — {@link LibraryVariableAttributes#KEYS} minus {@code name}, which the
     * {@code --} substitution owns and {@link #toAttributeMap()} adds. A field the source did not
     * publish stays absent from the map (an empty string is kept). ⛔ The three list-valued stored
     * fields — {@code valueList}, {@code codelistSubmissionValues}, {@code codelistIds} — are
     * deliberately NOT published (P2 ruling, 2026-09-08).
     *
     * @param aVariable
     *            the stored variable
     * @return a mutable, insertion-ordered attribute map holding only the published fields
     */
    public static Map<String, String> scalarAttributes(StoredVariable aVariable)
    {
        Map<String, String> attrs = new LinkedHashMap<>();
        putAttr(attrs, "role", aVariable.role());
        putAttr(attrs, "core", aVariable.core());
        putAttr(attrs, "simpleDatatype", aVariable.simpleDatatype());
        putAttr(attrs, "label", aVariable.label());
        putAttr(attrs, "ordinal", aVariable.ordinal());
        putAttr(attrs, "description", aVariable.description());
        putAttr(attrs, "roleDescription", aVariable.roleDescription());
        putAttr(attrs, "definition", aVariable.definition());
        putAttr(attrs, "notes", aVariable.notes());
        putAttr(attrs, "examples", aVariable.examples());
        putAttr(attrs, "usageRestrictions", aVariable.usageRestrictions());
        putAttr(attrs, "variableCcode", aVariable.variableCcode());
        putAttr(attrs, "describedValueDomain", aVariable.describedValueDomain());
        return attrs;
    }


    /**
     * A copy of {@code aVariables} sorted by their published {@code ordinal}; a missing or
     * unparseable ordinal sorts last, ties keep their order.
     */
    public static List<StoredVariable> byOrdinal(List<StoredVariable> aVariables)
    {
        List<StoredVariable> copy = new ArrayList<>(aVariables);
        copy.sort((a, b) -> Integer.compare(parseOrdinal(a.ordinal()), parseOrdinal(b.ordinal())));
        return copy;
    }


    private static int parseOrdinal(@Nullable String aOrdinal)
    {
        if (aOrdinal == null || aOrdinal.isEmpty())
        {
            return Integer.MAX_VALUE;
        }
        try
        {
            return Integer.parseInt(aOrdinal);
        }
        catch (NumberFormatException _)
        {
            return Integer.MAX_VALUE;
        }
    }


    /** Puts an attribute when the stored field is present; an empty string is kept. */
    private static void putAttr(Map<String, String> aMap, String aKey, @Nullable String aValue)
    {
        if (aValue != null)
        {
            aMap.put(aKey, aValue);
        }
    }
}
