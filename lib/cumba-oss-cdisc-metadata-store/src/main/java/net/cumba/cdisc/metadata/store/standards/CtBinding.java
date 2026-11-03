package net.cumba.cdisc.metadata.store.standards;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import net.cumba.cdisc.metadata.store.MetadataStore;
import net.cumba.cdisc.metadata.store.Presence;
import net.cumba.cdisc.metadata.store.StoredCodelist;
import net.cumba.cdisc.metadata.store.StoredCtPackage;
import net.cumba.cdisc.metadata.store.StoredTerm;
import org.jspecify.annotations.Nullable;

/**
 * The store's CT packages bound for one Define-XML check, merged in precedence order
 * (PLAN-define-ct-evaluation §4.1): the FIRST package in the requested list that holds a c-code (or
 * a name) wins — D1's "merge, never first-wins" at package level, first-wins per codelist. The
 * order itself is the caller's (D-2 lives in the engine's {@code DefineStoreBinding}), so this is a
 * pure projection with one test surface for the order. Built by {@link StoreCatalogue#ctBinding};
 * the rule engine's {@code StoreCtProvider} adapts it to its CT interface
 * (PLAN-metadata-store-split P4).
 *
 * <p>
 * D-6: a codelist whose {@code conceptId} or {@code extensible} is unpublished is left out entirely
 * — "unknown to CT", which every CT kind treats as out of reach — and a term whose
 * {@code submissionValue} or {@code conceptId} is unpublished is dropped. Measured 0 / 38 575
 * codelists in the real corpus, so this only keeps a future unpublished field from mis-firing.
 * D-15: names are indexed exactly as CT spells them (no case folding — the rule says "defined in
 * CT", and CT spells a name one way); a codelist without a name stays reachable by c-code.
 * </p>
 *
 * <p>
 * Perf: only the SELECTED packages are materialised, once per define run — one {@code sdtmct}
 * package is ~1 100 codelists, a few MB of {@code String} maps; no boxed-primitive structures.
 * </p>
 */
public final class CtBinding
{

    /**
     * One bound codelist.
     *
     * @param conceptId
     *            its c-code
     * @param extensible
     *            whether CT publishes it extensible
     * @param terms
     *            submission value → term c-code, the first term of a submission value kept
     * @param preferredTerm
     *            its NCI preferred term (the QRS class and role a consumer reads from it), or
     *            {@code null} when unpublished
     */
    public record Codelist(String conceptId, boolean extensible, Map<String, String> terms,
            @Nullable String preferredTerm)
    {

        public Codelist
        {
            terms = Map.copyOf(terms);
        }
    }

    private final Map<String, Codelist> byCCode;

    private final Map<String, Codelist> byName;

    private final List<String> packageIds;

    private CtBinding(Map<String, Codelist> aByCCode, Map<String, Codelist> aByName,
            List<String> aPackageIds)
    {
        byCCode = aByCCode;
        byName = aByName;
        packageIds = aPackageIds;
    }


    /**
     * Materialises the named packages from {@code aStore}.
     *
     * @param aStore
     *            the open store
     * @param aPackageIds
     *            the packages to bind, in precedence order; every id must be
     *            {@link Presence#PRESENT} — the caller checks (D3) and this method fails loudly on
     *            one that is not
     * @return the binding
     * @throws IllegalStateException
     *             if a package is not held after all
     */
    static CtBinding of(MetadataStore aStore, List<String> aPackageIds)
    {
        Map<String, Codelist> byCCode = new HashMap<>();
        Map<String, Codelist> byName = new HashMap<>();
        for (String id : aPackageIds)
        {
            StoredCtPackage pkg = aStore.ctPackage(id).orElseThrow(() -> new IllegalStateException(
                    "CT package " + id + " vanished after its presence check"));
            for (StoredCodelist cl : pkg.codelists())
            {
                if (cl.conceptId() == null || cl.extensible() == null)
                {
                    continue; // D-6: unpublished identity or extensibility => unknown to CT
                }
                if (byCCode.containsKey(cl.conceptId())
                        && (cl.name() == null || byName.containsKey(cl.name())))
                {
                    continue; // first wins on both indexes: no term map is built for a loser
                }
                // The guard above lets a c-code LOSER through whenever its name is still free;
                // putIfAbsent then keeps the earlier winner on the c-code index, so the c-code
                // winner — and with it the preferred term a consumer classes it by — is the first
                // codelist of that c-code, classed or not (SR3 / T8, review LOW 8).
                Codelist codelist = toCodelist(cl);
                byCCode.putIfAbsent(cl.conceptId(), codelist);
                if (cl.name() != null)
                {
                    byName.putIfAbsent(cl.name(), codelist);
                }
            }
        }
        return new CtBinding(Map.copyOf(byCCode), Map.copyOf(byName), List.copyOf(aPackageIds));
    }


    private static Codelist toCodelist(StoredCodelist aCodelist)
    {
        Map<String, String> terms = new HashMap<>();
        for (StoredTerm term : aCodelist.terms())
        {
            if (term.submissionValue() != null && term.conceptId() != null)
            {
                terms.putIfAbsent(term.submissionValue(), term.conceptId());
            }
        }
        return new Codelist(Objects.requireNonNull(aCodelist.conceptId()),
                Boolean.TRUE.equals(aCodelist.extensible()), terms, aCodelist.preferredTerm());
    }


    /** The winning codelist of a c-code, or empty for a c-code the bound packages do not hold. */
    public Optional<Codelist> byCCode(String aCCode)
    {
        return Optional.ofNullable(byCCode.get(aCCode));
    }


    /** The winning codelist of a name, as CT spells it, or empty. */
    public Optional<Codelist> byName(String aName)
    {
        return Optional.ofNullable(byName.get(aName));
    }


    /** The names the bound packages index, as CT spells them (no order). */
    public Set<String> names()
    {
        return byName.keySet();
    }


    /** Every c-code's winning codelist (no order). */
    public Collection<Codelist> codelists()
    {
        return byCCode.values();
    }


    /** The bound package ids, in precedence order. */
    public List<String> packageIds()
    {
        return List.copyOf(packageIds);
    }


    /** How many distinct codelists (by c-code) the bound packages contribute. */
    public int count()
    {
        return byCCode.size();
    }
}
