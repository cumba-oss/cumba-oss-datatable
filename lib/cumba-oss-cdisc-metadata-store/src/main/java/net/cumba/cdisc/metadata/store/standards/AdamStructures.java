package net.cumba.cdisc.metadata.store.standards;

import java.util.Locale;
import java.util.Map;
import net.cumba.cdisc.metadata.store.StoredDataStructure;
import org.jspecify.annotations.Nullable;

/**
 * The ADaM structure vocabulary of the store: a published structure's canonical
 * {@link AdamDataStructureDetector#STRUCTURE_TOKENS} token and its canonical {@code subClass}, read
 * through the curated alias and override tables. The single mapping choke point every reader of a
 * stored ADaM structure shares — the standards view's governing chain, the declaration-time check
 * of {@link DeclaredAdamProducts} and the authoring API's scope universe — so "which structures can
 * a token reach" cannot drift between them.
 *
 * <p>
 * Moved whole from the engine's {@code MetadataLibraryProvider} (PLAN-metadata-store-split P4,
 * MS-Q6: information the store serves is the store's API).
 * </p>
 */
public final class AdamStructures
{

    private AdamStructures()
    {
    }

    /**
     * Product {@code class} strings that denote a structure token under a different spelling —
     * upper-cased keys, {@link AdamDataStructureDetector} tokens as values.
     *
     * <p>
     * The CDISC Library renamed the ADaM structure classes at {@code adamig-1-3}. Every other
     * {@code class} value in every ADaM product is already a detector token verbatim, so the first
     * three entries cover every product measured on 2026-08-27:
     * {@code adamig-1-0}/{@code 1-1}/{@code 1-2} ({@code ADSL}, {@code BDS}) and
     * {@code adam-occds-1-0} ({@code OCCDS}).
     * </p>
     *
     * <p>
     * ⭐ <b>{@code ADAE} is the fourth, and it does not travel alone.</b> {@code adam-adae-1-0}
     * publishes its single structure under the class {@code "ADAE"}, which is a spelling of the
     * occurrence data structure and nothing else — without the alias, declaring
     * {@code adam/adam-adae-1-0} is a <b>silent no-op</b>: no token reaches it. ⛔⛔ But the alias
     * alone is a false-positive machine. {@code ADAE} publishes {@code subClass == null}, so the
     * moment it shares the {@code OCCURRENCE DATA STRUCTURE} token with a base structure, the
     * governing chain reads it as a <em>base</em> and {@code required_variables()} demands its 5
     * AE-specific {@code Req} names ({@code AETERM}, {@code AEDECOD}, {@code AEBODSYS},
     * {@code AESER}, {@code AESEQ}) of <b>every</b> occurrence dataset — ADCM, ADMH, everything.
     * {@link #SUBCLASS_OVERRIDES} is what stops that, and the two entries must never be separated:
     * before the alias, {@code ADAE} was harmless only because it shared a token with nothing.
     * </p>
     */
    private static final Map<String, String> ADAM_CLASS_ALIASES = Map.of(//
            "ADSL", AdamDataStructureDetector.ADSL, //
            "BDS", AdamDataStructureDetector.BDS, //
            "OCCDS", AdamDataStructureDetector.OCCDS, //
            "ADAE", AdamDataStructureDetector.OCCDS);

    /**
     * A structure identified by the product that publishes it and its own name — the key shape of
     * {@link #STRUCTURE_CLASS_OVERRIDES} and {@link #SUBCLASS_OVERRIDES}.
     *
     * <p>
     * ⚠ Keyed on {@code (cacheKey, structureName)} rather than on the bare name so an override can
     * never leak onto a like-named structure in another product: {@code adamig-1-3} also publishes
     * a {@code BDS}, and {@code adam-occds-1-1} an {@code AE}.
     * </p>
     *
     * @param cacheKey
     *            the declaring product's {@code standards/...} cache key
     * @param structureName
     *            the structure's published {@code name}, canonicalised (trimmed, upper-cased)
     */
    private record StructureRef(String cacheKey, String structureName)
    {

        static StructureRef of(String aCacheKey, @Nullable String aStructureName)
        {
            return new StructureRef(aCacheKey.trim().toLowerCase(Locale.ROOT),
                    aStructureName == null ? "" : aStructureName.trim().toUpperCase(Locale.ROOT));
        }
    }

    /**
     * Published structures whose {@code class} is <b>null</b>, with the class the published content
     * establishes. Without an entry here such a structure is skipped outright by
     * {@code adamStructuresForToken} and is unreachable by any token.
     *
     * <p>
     * One case today: {@code adam-tte-1-0}'s {@code BDS for TTE} publishes no class at all.
     * {@code BASIC DATA STRUCTURE} is not a guess — {@code adamig-1-3/TTE} publishes exactly that
     * class for the same concept, the structure carries {@code CNSR} (the engine's own TTE
     * signature column), and its six {@code Req} names ({@code AVAL}, {@code PARAM},
     * {@code PARAMCD}, {@code STUDYID}, {@code TRTP}, {@code USUBJID}) are BDS's own.
     * </p>
     */
    private static final Map<StructureRef, String> STRUCTURE_CLASS_OVERRIDES = Map.of(
            StructureRef.of("standards/adam/adam-tte-1-0", "BDS for TTE"),
            AdamDataStructureDetector.BDS);

    /**
     * Published structures whose {@code subClass} is <b>null</b> but whose identity as a
     * specialisation is established by their published variable content.
     *
     * <p>
     * ⛔⛔ <b>This is why "null {@code subClass} ⇒ base" is wrong.</b> A null {@code subClass} is an
     * absence of information, not a statement of base-ness, and {@code governingChain} necessarily
     * reads it as one. Corroboration, measured 2026-08-27 against the pickle cache:
     * </p>
     * <ul>
     * <li>{@code adam-adae-1-0/ADAE} — <b>0</b> {@code core} conflicts against the {@code OCCDS}
     * base across 48 shared names (vs <b>7</b> against {@code adam-occds-1-1/AE}), and of its 37
     * unique variables <b>5 are {@code Req} and all 5 are AE-specific</b>. It is an
     * {@code ADVERSE EVENT} structure.</li>
     * <li>{@code adam-tte-1-0/BDS for TTE} — publishes {@code CNSR} and BDS's own {@code Req} set;
     * {@code adamig-1-3/TTE} publishes {@code TIME-TO-EVENT} for the same concept.</li>
     * </ul>
     *
     * <p>
     * ⚑ This is <b>not</b> synthesis (ruling 4). Ruling 4 forbids inventing metadata CDISC never
     * published — a label for {@code APAE}. Classifying a <em>published</em> structure into the
     * <em>published</em> vocabulary is a vocabulary alias, the same move
     * {@link #ADAM_CLASS_ALIASES} already makes for {@code adam-occds-1-0}'s class {@code "OCCDS"}.
     * </p>
     */
    private static final Map<StructureRef, String> SUBCLASS_OVERRIDES = Map.of(//
            StructureRef.of("standards/adam/adam-adae-1-0", "ADAE"),
            AdamSubclassDetector.ADVERSE_EVENT, //
            StructureRef.of("standards/adam/adam-tte-1-0", "BDS for TTE"),
            AdamSubclassDetector.TIME_TO_EVENT);

    /**
     * A structure's {@code subClass}, canonicalised; {@code null} when it is a base structure.
     * Reads {@link #SUBCLASS_OVERRIDES} first — a published null is an <em>absence of
     * information</em>, and for the two structures listed there the published variable content
     * supplies what the field omits. Public so the authoring API's scope universe
     * ({@code RuleInsight}) reads a stored structure exactly as this provider does, rather than
     * through a parallel table (pack-2 review 8a-A F7).
     *
     * @param aCacheKey
     *            the declaring product's cache key ({@code standards/adam/...})
     * @param aStructure
     *            a published ADaM data structure
     * @return the canonical subclass, or {@code null} for a base structure
     */
    public static @Nullable String subClassOf(String aCacheKey, StoredDataStructure aStructure)
    {
        String override = SUBCLASS_OVERRIDES.get(StructureRef.of(aCacheKey, aStructure.name()));
        if (override != null)
        {
            return override;
        }
        String raw = aStructure.subClass();
        if (raw == null || raw.isBlank())
        {
            return null;
        }
        return raw.trim().toUpperCase(Locale.ROOT);
    }


    /**
     * The structure token {@code aStructure} maps onto — its published {@code class} run through
     * {@link #ADAM_CLASS_ALIASES}, or {@link #STRUCTURE_CLASS_OVERRIDES} when the product publishes
     * no class at all — or {@code null} when it maps to no
     * {@link AdamDataStructureDetector#STRUCTURE_TOKENS} token and is therefore invisible to every
     * lookup.
     *
     * <p>
     * ⚠⚠ <b>The single mapping choke point.</b> {@code adamStructuresForToken} matches against it
     * and {@code DeclaredAdamProducts.assemble}'s declaration-time check (plan §6b) reports on it,
     * so "which structures can a token reach" and "which structures did we just tell the user are
     * unreachable" cannot drift apart.
     * </p>
     *
     * @param aCacheKey
     *            the declaring product's cache key — the override maps are keyed by it
     * @param aStructure
     *            a published ADaM data structure
     * @return the canonical structure token, or {@code null} when the structure maps to none
     */
    public static @Nullable String structureTokenOf(String aCacheKey,
            StoredDataStructure aStructure)
    {
        String override = STRUCTURE_CLASS_OVERRIDES
                .get(StructureRef.of(aCacheKey, aStructure.name()));
        if (override != null)
        {
            return override;
        }
        return canonicalStructureToken(aStructure.className());
    }


    /**
     * A published — or study-declared — ADaM {@code class} string reduced to its canonical
     * {@link AdamDataStructureDetector#STRUCTURE_TOKENS} token, or {@code null} when it maps to
     * none.
     *
     * <p>
     * ⚠⚠ <b>The alias step is the whole point.</b> The CDISC Library renamed the ADaM structure
     * classes at {@code adamig-1-3}: {@code 1-0}/{@code 1-1}/{@code 1-2} spell them {@code ADSL}
     * and {@code BDS}, {@code adam-occds-1-0} spells {@code OCCDS}, {@code adam-adae-1-0} spells
     * {@code ADAE}. A comparison against the raw string alone answers {@code 1-3} and silently
     * matches nothing for the older products.
     * </p>
     *
     * <p>
     * ⛔ <b>Phase 11 finding F1.</b> This was inlined in {@link #structureTokenOf} while
     * {@code findStoredDataStructureByClassName} compared raw {@code class} strings and
     * {@code adamClassForDomain} returned one verbatim — so declaring {@code adam/adam-adae-1-0}
     * made {@code getDatasetClass("ADAE")} answer the raw {@code "ADAE"}, which is in no token
     * vocabulary any consumer knows (the Library walks' class-keyed grouping,
     * {@code LibraryValidator}'s AP-inherit walk, {@code ScopeMatcher.describeClassMismatch}).
     * Factoring it here makes the mapping a single implementation shared by every caller.
     * </p>
     */
    public static @Nullable String canonicalStructureToken(@Nullable String aPublishedClass)
    {
        if (aPublishedClass == null || aPublishedClass.isBlank())
        {
            return null;
        }
        String upper = aPublishedClass.trim().toUpperCase(Locale.ROOT);
        String canonical = ADAM_CLASS_ALIASES.getOrDefault(upper, upper);
        return AdamDataStructureDetector.STRUCTURE_TOKENS.contains(canonical) ? canonical : null;
    }
}
