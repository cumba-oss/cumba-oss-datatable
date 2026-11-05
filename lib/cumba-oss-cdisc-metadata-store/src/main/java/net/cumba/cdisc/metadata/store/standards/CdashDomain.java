package net.cumba.cdisc.metadata.store.standards;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import net.cumba.cdisc.metadata.store.StoredDomain;
import net.cumba.cdisc.metadata.store.StoredField;
import net.cumba.cdisc.metadata.store.StoredScenario;
import org.jspecify.annotations.Nullable;

/**
 * One domain of a CDASH IG product as a CDASH-mode {@link StoreStandardsView} serves it
 * ({@code PLAN-corej-engine-cdash-metadata} CE-D3, CE-D12): its code, label and class, the
 * domain-level field table in ordinal order and the scenarios that specialise it, built once per
 * bound view.
 *
 * <p>
 * ⚠ A domain's field table can be <b>absent</b>: CDASHIG 2.3 publishes 11 of its 42 domains (DM,
 * DS, EG, GF, LB, MB, MI, MS, PC, PE, SA) with <b>no</b> domain-level field — their fields exist
 * only in scenarios — and 1.1.1 publishes CO with neither fields nor scenarios.
 * {@link #hasFieldTable()} says so explicitly: a reader must never take the empty {@link #fields()}
 * of such a domain for the IG's answer (the field list of a scenario-only domain is the matched
 * scenario's, which only a placed scenario can give —
 * {@code PLAN-corej-engine-cdash-dates-scenarios}).
 * </p>
 *
 * @param code
 *            the domain code ({@code AE}), upper case
 * @param label
 *            the domain label, or {@code null}
 * @param className
 *            the CDASH class the domain belongs to ({@code Events}), or {@code null}
 * @param fields
 *            the domain-level fields in ordinal order, nameless fields dropped; empty when the IG
 *            publishes no domain-level field table
 * @param scenarios
 *            the scenarios that specialise the domain (their {@code domainName} is the code), in
 *            source order; empty when it has none
 */
public record CdashDomain(String code, @Nullable String label, @Nullable String className,
        List<StoredField> fields, List<StoredScenario> scenarios)
{

    public CdashDomain
    {
        Objects.requireNonNull(code, "code");
        fields = List.copyOf(fields);
        scenarios = List.copyOf(scenarios);
    }


    /**
     * Builds the domain from its stored form: the fields sorted by ordinal (an unparsable or
     * missing ordinal sorts last, stably), a nameless field dropped.
     *
     * @param aDomain
     *            the stored domain; its name is the code
     * @param aClassName
     *            the owning class's name
     * @param aScenarios
     *            the scenarios naming this domain
     * @return the domain, or {@code null} when the stored domain carries no name
     */
    static @Nullable CdashDomain of(StoredDomain aDomain, @Nullable String aClassName,
            List<StoredScenario> aScenarios)
    {
        String name = aDomain.name();
        if (name == null || name.isBlank())
        {
            return null;
        }
        return new CdashDomain(name.strip().toUpperCase(Locale.ROOT), aDomain.label(), aClassName,
                ordered(aDomain.fields()), aScenarios);
    }


    /** The fields in ordinal order, nameless ones dropped. */
    static List<StoredField> ordered(List<StoredField> aFields)
    {
        List<StoredField> named = new ArrayList<>(aFields.size());
        for (StoredField f : aFields)
        {
            if (f.name() != null && !f.name().isBlank())
            {
                named.add(f);
            }
        }
        named.sort(Comparator.comparingInt(f -> ordinalOf(f.ordinal())));
        return named;
    }


    private static int ordinalOf(@Nullable String aOrdinal)
    {
        if (aOrdinal == null || aOrdinal.isBlank())
        {
            return Integer.MAX_VALUE;
        }
        try
        {
            return Integer.parseInt(aOrdinal.strip());
        }
        catch (NumberFormatException _)
        {
            return Integer.MAX_VALUE;
        }
    }


    /**
     * Whether the IG publishes a domain-level field table for this domain — {@code false} for a
     * scenario-only domain (and for a domain the IG lists with no field at all).
     *
     * @return {@code true} when {@link #fields()} is the IG's field list of the domain
     */
    public boolean hasFieldTable()
    {
        return !fields.isEmpty();
    }


    /**
     * The domain-level field names in ordinal order.
     *
     * @return the names; empty when {@link #hasFieldTable()} is {@code false}
     */
    public List<String> fieldNames()
    {
        List<String> out = new ArrayList<>(fields.size());
        for (StoredField f : fields)
        {
            out.add(Objects.requireNonNull(f.name(), "named by of()"));
        }
        return List.copyOf(out);
    }
}
