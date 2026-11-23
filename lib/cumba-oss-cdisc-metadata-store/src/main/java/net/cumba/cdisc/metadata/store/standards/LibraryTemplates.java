package net.cumba.cdisc.metadata.store.standards;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiPredicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.cumba.cdisc.metadata.store.StoredDataStructure;
import net.cumba.cdisc.metadata.store.StoredVariable;
import net.cumba.cdisc.metadata.store.StoredVariableSet;
import org.jspecify.annotations.Nullable;

/**
 * {@code PLAN-library-template-label-resolution} — <b>the one template leg</b> of the LIBRARY-level
 * variable read for an ADaM product: how a dataset column finds its published variable when the
 * CDISC Library publishes a <em>naming template</em> ({@code TRTxxP}, {@code AVALCATy}) or a
 * <em>stem</em> ({@code *SDT}) rather than the column's own name. Called by the rule engine's
 * library-backed provider over the structure-keyed candidates of a real product and by the
 * {@code .cdt} harness's map-backed provider over a scenario's {@code #library} rows, so a scenario
 * executes the same resolution the product does (a sidecar lists {@code TRTxxP}, never
 * {@code TRT01P}).
 *
 * <h2>The tiers — first answer wins</h2>
 * <ol>
 * <li><b>literal</b> in the dataset's own structure: the column's name equals a published name,
 * ignoring letter case (register {@code CIT §1});</li>
 * <li><b>index template</b> in the own structure: the column matches exactly one published template
 * under {@link WildcardPattern#indexTemplate} — the same compiled pattern the scope gate and the
 * core-variable walks use. Two matching templates are an ambiguity, and an ambiguity is <b>no
 * answer</b> (the read stops; it does not fall through to a weaker tier);</li>
 * <li>⚠ <b>one published name with two different labels is an ambiguity too</b> (T2 review H1):
 * {@code adam-occds-1-0} / {@code -1-1} and the TIG publish {@code DECDORGw} twice in one structure
 * — {@code PT in Original Dictionary w} (MedDRA) and {@code Standardized Med Name in Orig
 * Dict w} (WHO Drug) — so which label a {@code DECDORG1} column must carry depends on a dictionary
 * the name does not tell. Rows of one name merge only when their labels agree (compared with
 * whitespace collapsed, so a cosmetic double space is no disagreement); otherwise the tier answers
 * nothing. The same holds for a literal name published twice;</li>
 * <li><b>domain template</b> in the own structure, judged in the template tier beside the index
 * templates ({@code PLAN-engine-gap-occds-domain-templates}, OT-D2 / OT-D3): ADaMIG-OCCDS 1.0 / 1.1
 * and the TIG's OCCDS leg publish the occurrence variables of an SDTM domain with the {@code "--"}
 * prefix ({@code --SEV}, {@code --TERM}, {@code --OCCUR}; ADaMIG-OCCDS 1.1 §3: "the standard
 * convention is to use "--"" for the 2-letter prefix, which "is the SDTM domain name"). A
 * {@code --SEV}-style name matches the column that spells the {@code --} out to a two-letter domain
 * code {@code DD} ({@code AESEV} for {@code DD = AE}; letter case ignored) iff {@code DD} is one of
 * the dataset's source domains the <b>caller</b> passes ({@link DomainClass}: the engine derives
 * them from the dataset's occurrence columns, never its name) and the caller's class predicate
 * admits the template for that domain's observation class. A column matching an index template and
 * a domain template of one tier is an ambiguity, as two index templates are. Without domains (the
 * two-argument read) the tier is empty;</li>
 * <li><b>ADSL literal</b>, then <b>ADSL index template</b> (D9): an ADSL variable copied into a BDS
 * or OCCDS dataset resolves to its ADSL row when the dataset's own structure lacks it;</li>
 * <li><b>stem</b>: the longest published {@code *}-stem that is a proper suffix of the column
 * ({@code XXSDT} is {@code *SDT}'s, never {@code *DT}'s; {@code *DT} ⊂ {@code *SDT}, {@code *TM} ⊂
 * {@code *STM}/{@code *ETM}, {@code *DTM} ⊂ {@code *SDTM}/{@code *EDTM}, so the longest suffix is
 * never ambiguous).</li>
 * </ol>
 *
 * <p>
 * <b>The governing chain is a list of tiers</b>, most specific first (a subclass structure, then
 * its base — {@link StandardsView#governingTiers}). Literals are looked up tier by tier before any
 * template, as one flat list was; the template tier, too, is judged tier by tier: the first tier
 * with a matching template answers, so a subclass that re-publishes a name with its own label
 * ({@code adam-adae-1-0}'s {@code AOCCzzFL}) governs its base's row instead of colliding with it.
 * Ambiguity is a property of ONE tier.
 * </p>
 *
 * <p>
 * <b>Cost.</b> A {@link Candidates} compiles each template's pattern once and memoises the
 * resolution of each column it is asked about, so a run that asks the same (structure set, column)
 * for every rule pays for the tier walk once. The memo key holds the caller's sorted
 * {@link DomainClass} pairs and its class predicate too (OT-D8): one {@link Candidates} serves
 * every dataset of a structure set, and two datasets of one structure set can carry different
 * domains, or one domain under different observation classes.
 * </p>
 *
 * <p>
 * <b>Store information, not rule policy</b> (PLAN-metadata-store-split P4, MS-Q9 (5)): which
 * published variable a column is, and the attributes and template that variable carries, is what
 * the store can tell; how a data label is judged against a resolved template
 * ({@code matches_label_template}, the IG's §3 grammar over {@value #ANY_TEXT} and {@code {…}}) is
 * the rule engine's and stays there.
 * </p>
 *
 * <h2>What the answer carries</h2>
 * <ul>
 * <li>a <b>literal</b> hit: the published attributes, {@code name} the published spelling, plus
 * {@value #LABEL_TEMPLATE_KEY} equal to the label — unless the published name itself carries an
 * index marker (a column spelled {@code TRTXXP} hits {@code TRTxxP} literally: it names no concrete
 * variable, so there is no template to hold it to) or the label carries a {@code {…}} phrase;</li>
 * <li>a <b>template</b> hit: {@code name} is the <em>template</em> ({@code TRTxxP}, decision D2 — a
 * rule can still tell a template-resolved column by its lowercase marker), {@code label} is the
 * published label with every index marker substituted as a whole word ({@code Planned Treatment
 * for Period xx} → {@code … Period 01}, {@code Subperiod w} → {@code Subperiod 1}), and
 * {@value #LABEL_TEMPLATE_KEY} is the same text in the matcher's grammar: for a name with a
 * {@code y} or {@code zz} marker a trailing {@code " ..."} is appended, the IG's descriptive tail
 * (D8 expressed through D11: {@code ...} is any text). A label that still carries a {@code {…}}
 * phrase after substitution is served as {@value #LABEL_TEMPLATE_KEY} only, never as {@code label}
 * — the accessor never hands back a template as a value;</li>
 * <li>a <b>domain-template</b> hit (OT-D13): {@code name} is the template ({@code --SEV}, D2), plus
 * its {@code simpleDatatype}, {@code core} and bound codelist family — <b>no {@code label}, no
 * {@value #LABEL_TEMPLATE_KEY}</b> and no description. The IG's {@code --} labels are generic by
 * design ({@code Reported Term}, {@code XX Occurrence}), and the IG says to replace them: "Take
 * care when creating actual metadata to replace "--", "XX", and generic variable labels with the
 * actual 2-letter domain code and label from the SDTM" (ADaMIG-OCCDS 1.1 §3). A label rule
 * therefore skips such a column by its {@code not empty} guard, and the label is judged where the
 * IG puts it, against the SDTM (the engine's carry-over lane stays open for a {@code --} hit). No
 * other tier answers a {@code --} name: a {@code --} entry is no literal and no index
 * template;</li>
 * <li>a <b>stem</b> hit: {@code name} is the longest stem ({@code *SDT}) and
 * {@value #LABEL_TEMPLATE_KEY} that stem's published label verbatim ({@code {Start Date}}; ADaMIG
 * 1.0: {@code Start Date of ...}); and — round-2 ruling R2-3 — <b>one key per published stem the
 * column's name ends in</b>, {@link #stemKey}: {@code label_template:*DT} → {@code {Date}} and
 * {@code label_template:*SDT} → {@code {Start Date}} for {@code RANDSDT}, so the stem-selecting
 * accessor form {@code label_template("LIBRARY", stem="*DT")} serves every stem rule whose
 * authority covers the column, each with its <em>own</em> phrase (a nested column is reported under
 * each such rule). Besides the phrase a stem serves only its <b>bound codelist family</b>
 * ({@code codelist}, {@code ccode}, {@code codelist_coded_values}, {@code codelist_coded_codes},
 * {@code codelist_extensible} — EL6 of {@code PLAN-engine-limits-unowned}: {@code *SDTF} binds
 * DATEFL, so a sponsor {@code LBSDTF} is judged by the rules that read the Library's codelist, as
 * their authority — ADaMIG's "Suffixes for User-Defined Timing" — asks). Never its type or core:
 * serving those would make every type rule judge every sponsor {@code *DT} column — a movement no
 * rule's authority asks for. Rules that read {@code var_label("LIBRARY")} therefore never see a
 * stem (their {@code not empty} guard holds), and a literal or index-template hit carries no stem
 * key at all: a library variable is governed by its own published label, never by the suffix
 * convention, so the stem form answers a missing for it (the structural literal skip of the stem
 * rules).</li>
 * </ul>
 */
public final class LibraryTemplates
{

    /** The attribute key of the resolved label template (the {@code label_template} accessor). */
    public static final String LABEL_TEMPLATE_KEY = "label_template";

    /**
     * The key prefix of the per-stem templates a stem hit carries ({@link #stemKey}): the
     * stem-selecting accessor form {@code label_template("LIBRARY", stem="*DT")} reads
     * {@code label_template:*DT}.
     */
    public static final String STEM_TEMPLATE_KEY_PREFIX = LABEL_TEMPLATE_KEY + ":";

    /** The IG's "any text" placeholder, and the tail appended for a {@code y}/{@code zz} name. */
    public static final String ANY_TEXT = "...";

    private static final String NAME = "name";

    private static final String LABEL = "label";

    private static final String ROLE = "role";

    private static final String STEM_PREFIX = "*";

    /** The published prefix of a domain template ({@code --SEV}): the SDTM domain's two letters. */
    public static final String DOMAIN_TEMPLATE_PREFIX = "--";

    /** The attributes a domain-template hit serves besides the codelist family (OT-D13). */
    private static final List<String> DOMAIN_TEMPLATE_ATTRIBUTES = List.of("simpleDatatype",
            "core");

    private LibraryTemplates()
    {
    }

    /**
     * One source domain of the dataset a read is for, and the SDTM observation class its evidence
     * names ({@code EVENTS}, {@code INTERVENTIONS}, or {@code null} when the evidence names none) —
     * the caller's derivation, which the store does not judge.
     *
     * @param domain
     *            the two-letter domain code, upper-cased here
     * @param observationClass
     *            the class token the caller's predicate understands, or {@code null}
     */
    public record DomainClass(String domain,
            @Nullable String observationClass) implements Comparable<DomainClass>
    {

        /** Upper-cases the domain code. */
        public DomainClass
        {
            domain = Objects.requireNonNull(domain, "domain").toUpperCase(Locale.ROOT);
        }


        @Override
        public int compareTo(DomainClass aOther)
        {
            int byDomain = domain.compareTo(aOther.domain);
            if (byDomain != 0)
            {
                return byDomain;
            }
            String mine = observationClass;
            String theirs = aOther.observationClass;
            if (mine == null || theirs == null)
            {
                return mine == null ? (theirs == null ? 0 : -1) : 1;
            }
            return mine.compareTo(theirs);
        }
    }

    /** Whether a published name is a domain template ({@code --SEV}). */
    static boolean isDomainTemplate(String aPublishedName)
    {
        return aPublishedName.length() > DOMAIN_TEMPLATE_PREFIX.length()
                && aPublishedName.startsWith(DOMAIN_TEMPLATE_PREFIX);
    }

    /**
     * One published variable: its name as the Library spells it ({@code TRTxxP}, {@code *SDT},
     * {@code TRTSDT}) and its attributes ({@code label}, {@code simpleDatatype}, {@code core}, …).
     *
     * @param name
     *            the published name
     * @param attributes
     *            the published attributes; a {@code name} entry inside is ignored in favour of
     *            {@code name}
     */
    public record Entry(String name, Map<String, String> attributes)
    {

        public Entry
        {
            Objects.requireNonNull(name, "name");
            attributes = Collections.unmodifiableMap(new LinkedHashMap<>(attributes));
        }
    }


    /**
     * The candidates one read resolves against: the dataset's own governing chain (its tiers, most
     * specific first), the ADSL chain (empty when the dataset is ADSL itself, or no ADSL structure
     * is declared) and the stems (every {@code *}-rooted entry the declared products publish, any
     * structure).
     *
     * <p>
     * Built once per (structure set, subclass set) by the provider and then shared by every read:
     * each template's {@link WildcardPattern} is compiled here, once, and every column's resolution
     * is memoised (T2 review M2). The memo is unbounded on purpose — its keys are the column names
     * a study actually has, a few hundred at most. Thread-safe: the tiers are immutable and the
     * memo is a {@link ConcurrentHashMap}.
     * </p>
     */
    public static final class Candidates
    {

        /** No candidates at all — every read answers the empty map. */
        public static final Candidates NONE = new Candidates(List.of(), List.of(), List.of());

        private final List<Tier> own;

        private final List<Tier> adsl;

        private final List<Entry> stems;

        private final Map<MemoKey, Map<String, String>> resolved = new ConcurrentHashMap<>();

        /**
         * One tier each — the shape of a provider with no subclass axis (the {@code .cdt} harness).
         *
         * @param aOwn
         *            the dataset's own structure's entries
         * @param aAdsl
         *            the ADSL entries
         * @param aStems
         *            the stems
         */
        public Candidates(List<Entry> aOwn, List<Entry> aAdsl, List<Entry> aStems)
        {
            this(new Tier[]
            {
                    new Tier(aOwn)
            }, new Tier[]
            {
                    new Tier(aAdsl)
            }, aStems);
        }


        private Candidates(Tier[] aOwn, Tier[] aAdsl, List<Entry> aStems)
        {
            own = List.of(aOwn);
            adsl = List.of(aAdsl);
            stems = List.copyOf(aStems);
        }


        /**
         * The candidates of a governing chain: one entry list per tier, most specific first (a
         * subclass structure, then its base).
         *
         * @param aOwnTiers
         *            the dataset's own chain
         * @param aAdslTiers
         *            the ADSL chain
         * @param aStems
         *            the stems
         * @return the candidates
         */
        public static Candidates ofTiers(List<List<Entry>> aOwnTiers, List<List<Entry>> aAdslTiers,
                List<Entry> aStems)
        {
            return new Candidates(tiersOf(aOwnTiers), tiersOf(aAdslTiers), aStems);
        }


        private static Tier[] tiersOf(List<List<Entry>> aTiers)
        {
            return aTiers.stream().map(Tier::new).toArray(Tier[]::new);
        }
    }


    /**
     * One tier of a governing chain: its entries in publication order, and its index templates
     * grouped by published name with their patterns compiled once. A name published twice with
     * labels that disagree is kept, marked {@code conflicting}: a column it matches has no answer
     * (T2 review H1).
     */
    private static final class Tier
    {

        private final List<Entry> entries;

        private final List<Template> templates;

        private final List<DomainTemplate> domainTemplates;

        Tier(List<Entry> aEntries)
        {
            entries = List.copyOf(aEntries);
            Map<String, Template> byName = new LinkedHashMap<>();
            Map<String, DomainTemplate> byDomainName = new LinkedHashMap<>();
            for (Entry entry : entries)
            {
                if (isDomainTemplate(entry.name()))
                {
                    // kept apart: a -- name is no literal and no index template (OT-D2)
                    DomainTemplate seenDomain = byDomainName.get(entry.name());
                    if (seenDomain == null)
                    {
                        byDomainName.put(entry.name(),
                                new DomainTemplate(entry,
                                        entry.name().substring(DOMAIN_TEMPLATE_PREFIX.length())
                                                .toUpperCase(Locale.ROOT),
                                        false));
                    }
                    else if (!seenDomain.conflicting() && !sameLabel(seenDomain.entry(), entry))
                    {
                        byDomainName.put(entry.name(),
                                new DomainTemplate(seenDomain.entry(), seenDomain.rest(), true));
                    }
                    continue;
                }
                Template seen = byName.get(entry.name());
                if (seen == null)
                {
                    WildcardPattern pattern = WildcardPattern.indexTemplate(entry.name());
                    if (pattern != null)
                    {
                        byName.put(entry.name(), new Template(entry, pattern, false));
                    }
                }
                else if (!seen.conflicting() && !sameLabel(seen.entry(), entry))
                {
                    byName.put(entry.name(), new Template(seen.entry(), seen.pattern(), true));
                }
            }
            templates = List.copyOf(byName.values());
            domainTemplates = List.copyOf(byDomainName.values());
        }
    }


    /** One published index template of a tier, its pattern compiled. */
    private record Template(Entry entry, WildcardPattern pattern, boolean conflicting)
    {
    }


    /**
     * One published domain template of a tier ({@code --SEV}): the upper-cased rest after the
     * prefix ({@code SEV}), and whether the name was published twice with labels that disagree.
     */
    private record DomainTemplate(Entry entry, String rest, boolean conflicting)
    {
    }


    /**
     * The memo key of one read: the column, the caller's (domain, class) pairs sorted, and its
     * class predicate (compared by identity, as a lambda is; a caller passing a fresh predicate per
     * read only misses the memo).
     */
    private record MemoKey(String column, List<DomainClass> domains,
            BiPredicate<String, @Nullable String> applies)
    {
    }


    /** The resolution context of one read: the caller's domains and class predicate. */
    private record Domains(List<DomainClass> pairs, BiPredicate<String, @Nullable String> applies)
    {

        /** No domain: the predicate is never consulted. */
        static final Domains NONE = new Domains(List.of(), (_, _) -> false);
    }

    /**
     * Resolves {@code aColumn} against {@code aCandidates} through the tiers of the class javadoc,
     * memoised per {@link Candidates} and column. No domain is passed, so no domain template
     * matches.
     *
     * @param aColumn
     *            the dataset's column name, in the dataset's own spelling
     * @param aCandidates
     *            the candidates
     * @return the resolved attributes (see the class javadoc), or an empty map when no tier answers
     *         or a tier is ambiguous; never {@code null}
     */
    public static Map<String, String> resolve(@Nullable String aColumn, Candidates aCandidates)
    {
        return resolve(aColumn, aCandidates, Domains.NONE);
    }


    /**
     * Resolves {@code aColumn} as {@link #resolve(String, Candidates)} does, with the
     * domain-template tier of the class javadoc open for the dataset's source domains
     * ({@code PLAN-engine-gap-occds-domain-templates}). Which domains a dataset has, and which
     * observation class admits which topic template, is the caller's reading of the dataset (the
     * engine's {@code AdamSourceDomain}); how a {@code --} name is spelled out is the store's.
     *
     * @param aColumn
     *            the dataset's column name, in the dataset's own spelling
     * @param aCandidates
     *            the candidates
     * @param aDomains
     *            the dataset's source domains with their observation classes; empty = no domain
     *            template matches (no evidence, OT-D5)
     * @param aTemplateApplies
     *            whether a published {@code --} name (first argument) applies to a domain of the
     *            given observation class (second, may be {@code null}); a pure function, one per
     *            caller
     * @return the resolved attributes, or an empty map; never {@code null}
     */
    public static Map<String, String> resolve(@Nullable String aColumn, Candidates aCandidates,
            Set<DomainClass> aDomains, BiPredicate<String, @Nullable String> aTemplateApplies)
    {
        return resolve(aColumn, aCandidates, aDomains.isEmpty() ? Domains.NONE
                : new Domains(aDomains.stream().sorted().toList(), aTemplateApplies));
    }


    /**
     * Resolves {@code aColumn} as {@link #resolve(String, Candidates, Set, BiPredicate)} does, for
     * a caller that holds the dataset's domains once per dataset as an unmodifiable list in
     * {@link DomainClass}'s natural order without duplicates (the engine's per-table memo): the
     * read then neither sorts nor copies, which the hot path wants (one read per rule and column;
     * RV-P59T2a LOW-2). Such a list shares the memo with the set form's read of the same domains; a
     * list in another order answers the same and is only memoised apart.
     *
     * @param aColumn
     *            the dataset's column name, in the dataset's own spelling
     * @param aCandidates
     *            the candidates
     * @param aSortedDomains
     *            the dataset's source domains with their observation classes, sorted, no
     *            duplicates; empty = no domain template matches (no evidence, OT-D5)
     * @param aTemplateApplies
     *            as in {@link #resolve(String, Candidates, Set, BiPredicate)}
     * @return the resolved attributes, or an empty map; never {@code null}
     */
    public static Map<String, String> resolve(@Nullable String aColumn, Candidates aCandidates,
            List<DomainClass> aSortedDomains,
            BiPredicate<String, @Nullable String> aTemplateApplies)
    {
        // List.copyOf returns an unmodifiable List.of / List.copyOf list itself (no copy): the
        // memo key must not be a list its caller can still change
        return resolve(aColumn, aCandidates, aSortedDomains.isEmpty() ? Domains.NONE
                : new Domains(List.copyOf(aSortedDomains), aTemplateApplies));
    }


    private static Map<String, String> resolve(@Nullable String aColumn, Candidates aCandidates,
            Domains aDomains)
    {
        if (aColumn == null || aColumn.isEmpty())
        {
            return Map.of();
        }
        return aCandidates.resolved.computeIfAbsent(
                new MemoKey(aColumn, aDomains.pairs(), aDomains.applies()),
                k -> resolveUncached(k.column(), aCandidates, aDomains));
    }


    private static Map<String, String> resolveUncached(String aColumn, Candidates aCandidates,
            Domains aDomains)
    {
        Hit hit = firstLiteral(aColumn, aCandidates.own);
        if (hit == Hit.NONE)
        {
            hit = firstTemplate(aColumn, aCandidates.own, aDomains);
        }
        if (hit == Hit.NONE)
        {
            hit = firstLiteral(aColumn, aCandidates.adsl);
        }
        if (hit == Hit.NONE)
        {
            hit = firstTemplate(aColumn, aCandidates.adsl, aDomains);
        }
        if (hit == Hit.NONE)
        {
            return stem(aColumn, aCandidates.stems);
        }
        // an ambiguity is no answer: the read stops, it does not fall through
        return hit.attributes;
    }


    /** The literal tier over a chain: the first tier publishing the name answers. */
    private static Hit firstLiteral(String aColumn, List<Tier> aChain)
    {
        for (Tier tier : aChain)
        {
            Hit hit = literal(aColumn, tier);
            if (hit != Hit.NONE)
            {
                return hit;
            }
        }
        return Hit.NONE;
    }


    /**
     * The template tier over a chain — index templates and domain templates together: the first
     * tier with a matching template answers.
     */
    private static Hit firstTemplate(String aColumn, List<Tier> aChain, Domains aDomains)
    {
        for (Tier tier : aChain)
        {
            Hit hit = template(aColumn, tier, aDomains);
            if (hit != Hit.NONE)
            {
                return hit;
            }
        }
        return Hit.NONE;
    }


    /**
     * The index markers of a published name ({@code y}, {@code zz} …), or an empty list for a
     * literal or a stem.
     */
    static List<String> markersOf(String aPublishedName)
    {
        WildcardPattern pattern = WildcardPattern.indexTemplate(aPublishedName);
        return pattern == null ? List.of() : pattern.groupNames();
    }


    /**
     * Whether the IG allows descriptive text after the label: the name carries {@code y} or
     * {@code zz}.
     */
    static boolean allowsDescriptiveTail(String aPublishedName)
    {
        List<String> markers = markersOf(aPublishedName);
        return markers.contains("y") || markers.contains("zz");
    }

    /**
     * The outcome of one tier: an answer, nothing ({@link #NONE}), or an ambiguity
     * ({@link #AMBIGUOUS}, which carries the empty map — no answer, and the read stops).
     */
    private static final class Hit
    {

        static final Hit NONE = new Hit(Map.of());

        static final Hit AMBIGUOUS = new Hit(Map.of());

        private final Map<String, String> attributes;

        Hit(Map<String, String> aAttributes)
        {
            attributes = aAttributes;
        }
    }

    private static Hit literal(String aColumn, Tier aTier)
    {
        Entry first = null;
        for (Entry entry : aTier.entries)
        {
            if (!isDomainTemplate(entry.name()) && entry.name().equalsIgnoreCase(aColumn))
            {
                if (first == null)
                {
                    first = entry;
                }
                else if (!sameLabel(first, entry))
                {
                    return Hit.AMBIGUOUS; // T2 review H1: one name, two labels
                }
            }
        }
        if (first == null)
        {
            return Hit.NONE;
        }
        Map<String, String> out = withName(first);
        String label = first.attributes().get(LABEL);
        if (label != null && !hasPhrase(label) && markersOf(first.name()).isEmpty())
        {
            out.put(LABEL_TEMPLATE_KEY, label);
        }
        return new Hit(Collections.unmodifiableMap(out));
    }


    private static Hit template(String aColumn, Tier aTier, Domains aDomains)
    {
        Template match = null;
        Map<String, String> captured = null;
        for (Template candidate : aTier.templates)
        {
            Map<String, String> markers = candidate.pattern().capture(aColumn);
            if (markers == null)
            {
                continue;
            }
            if (match != null)
            {
                return Hit.AMBIGUOUS; // two different templates match the column
            }
            match = candidate;
            captured = markers;
        }
        DomainTemplate domainMatch = null;
        for (DomainTemplate candidate : aTier.domainTemplates)
        {
            if (!matchesDomainTemplate(aColumn, candidate, aDomains))
            {
                continue;
            }
            if (match != null || domainMatch != null)
            {
                return Hit.AMBIGUOUS; // OT-D3: two templates of one tier match the column
            }
            domainMatch = candidate;
        }
        if (domainMatch != null)
        {
            return domainMatch.conflicting() ? Hit.AMBIGUOUS : domainHit(domainMatch.entry());
        }
        if (match == null || captured == null)
        {
            return Hit.NONE;
        }
        if (match.conflicting())
        {
            return Hit.AMBIGUOUS; // T2 review H1: one template name, two labels (DECDORGw)
        }
        Map<String, String> out = withName(match.entry());
        String label = match.entry().attributes().get(LABEL);
        if (label != null)
        {
            String substituted = substituteMarkers(label, captured);
            if (hasPhrase(substituted))
            {
                out.remove(LABEL);
            }
            else
            {
                out.put(LABEL, substituted);
            }
            String template = substituted;
            if (allowsDescriptiveTail(match.entry().name()) && !substituted.endsWith(ANY_TEXT))
            {
                template = substituted + " " + ANY_TEXT;
            }
            out.put(LABEL_TEMPLATE_KEY, template);
        }
        return new Hit(Collections.unmodifiableMap(out));
    }


    /**
     * Whether {@code aColumn} is the template's rest behind a two-letter domain code {@code DD}
     * ({@code AESEV} for {@code --SEV}) that is one of the dataset's domains and whose observation
     * class the caller's predicate admits the template for (OT-D1, OT-D4, OT-D6).
     */
    private static boolean matchesDomainTemplate(String aColumn, DomainTemplate aTemplate,
            Domains aDomains)
    {
        String rest = aTemplate.rest();
        if (aColumn.length() != DOMAIN_TEMPLATE_PREFIX.length() + rest.length())
        {
            return false;
        }
        String upper = aColumn.toUpperCase(Locale.ROOT);
        if (!upper.endsWith(rest))
        {
            return false;
        }
        String prefix = upper.substring(0, DOMAIN_TEMPLATE_PREFIX.length());
        for (DomainClass domain : aDomains.pairs())
        {
            if (domain.domain().equals(prefix)
                    && aDomains.applies().test(aTemplate.entry().name(), domain.observationClass()))
            {
                return true;
            }
        }
        return false;
    }


    /**
     * A domain-template hit (OT-D13): the template's name, type, core and codelist family — never
     * its generic label, a label template or its description (ADaMIG-OCCDS 1.1 §3).
     */
    private static Hit domainHit(Entry aEntry)
    {
        Map<String, String> out = new LinkedHashMap<>();
        out.put(NAME, aEntry.name());
        for (String key : DOMAIN_TEMPLATE_ATTRIBUTES)
        {
            putPresent(out, key, aEntry.attributes().get(key));
        }
        for (String key : LibraryVariableAttributes.CODELIST_ATTRIBUTES)
        {
            putPresent(out, key, aEntry.attributes().get(key));
        }
        return new Hit(Collections.unmodifiableMap(out));
    }


    private static void putPresent(Map<String, String> aOut, String aKey, @Nullable String aValue)
    {
        if (aValue != null)
        {
            aOut.put(aKey, aValue);
        }
    }


    /**
     * Whether two rows of one name agree on their label, compared with whitespace collapsed (a run
     * of whitespace is one space, the ends stripped): a cosmetic double space is no disagreement.
     * Our store holds no such pair (measured 2026-10-04: no ADaM or TIG label carries a double or
     * an edge space — the seeder normalises them), so the collapse only keeps a future print defect
     * from turning one template into no answer.
     */
    private static boolean sameLabel(Entry aFirst, Entry aSecond)
    {
        return Objects.equals(collapseWhitespace(aFirst.attributes().get(LABEL)),
                collapseWhitespace(aSecond.attributes().get(LABEL)));
    }


    private static @Nullable String collapseWhitespace(@Nullable String aLabel)
    {
        return aLabel == null ? null : WHITESPACE_RUN.matcher(aLabel.strip()).replaceAll(" ");
    }

    private static final Pattern WHITESPACE_RUN = Pattern.compile("\\s+");

    private static Map<String, String> stem(String aColumn, List<Entry> aStems)
    {
        String upper = aColumn.toUpperCase(Locale.ROOT);
        Entry best = null;
        Map<String, String> byStem = new LinkedHashMap<>();
        for (Entry entry : aStems)
        {
            String name = entry.name();
            if (!name.startsWith(STEM_PREFIX) || name.length() < 2)
            {
                continue;
            }
            String suffix = name.substring(1).toUpperCase(Locale.ROOT);
            // A proper suffix: the root (`*`) binds at least one character.
            if (upper.length() > suffix.length() && upper.endsWith(suffix))
            {
                if (best == null || suffix.length() > best.name().length() - 1)
                {
                    best = entry;
                }
                String label = entry.attributes().get(LABEL);
                if (label != null)
                {
                    // R2-3: every stem the name ends in serves its own phrase under its own key
                    byStem.putIfAbsent(stemKey(name), label);
                }
            }
        }
        if (best == null)
        {
            return Map.of();
        }
        Map<String, String> out = new LinkedHashMap<>();
        out.put(NAME, best.name());
        String label = best.attributes().get(LABEL);
        if (label != null)
        {
            out.put(LABEL_TEMPLATE_KEY, label);
        }
        out.putAll(byStem);
        // EL6 (PLAN-engine-limits-unowned, P1 probe red on LBSDTF): the longest stem's bound
        // codelist is a published obligation too — *SDTF / *DTF bind DATEFL, *TMF TIMEFL — so a
        // stem hit serves its codelist family (never its type or core). A stem without a codelist
        // (*DT) carries no such key, so nothing changes for it.
        for (String key : LibraryVariableAttributes.CODELIST_ATTRIBUTES)
        {
            String v = best.attributes().get(key);
            if (v != null)
            {
                out.put(key, v);
            }
        }
        return Collections.unmodifiableMap(out);
    }


    /**
     * The attribute key under which a stem hit carries the named stem's template:
     * {@code label_template:*DT}. The stem is upper-cased, as {@link #stemsOf} keys the published
     * stems, so {@code stem="*dt"} and {@code stem="*DT"} read the same entry.
     *
     * @param aStem
     *            a {@code *}-rooted stem as a rule names it ({@code *DT})
     * @return the key
     */
    public static String stemKey(String aStem)
    {
        return STEM_TEMPLATE_KEY_PREFIX + aStem.toUpperCase(Locale.ROOT);
    }


    /**
     * Every index marker replaced, as a whole word, by the digits the column bound to it:
     * {@code Planned Treatment for Period xx} + {@code {xx=01}} → {@code Planned Treatment for
     * Period 01}. A marker inside a word ({@code Fixxed}) is left alone.
     */
    static String substituteMarkers(String aLabel, Map<String, String> aCaptured)
    {
        String out = aLabel;
        for (Map.Entry<String, String> e : aCaptured.entrySet())
        {
            Pattern marker = MARKER_WORDS.get(e.getKey());
            if (marker == null)
            {
                marker = markerWord(e.getKey());
            }
            out = marker.matcher(out).replaceAll(Matcher.quoteReplacement(e.getValue()));
        }
        return out;
    }


    private static Pattern markerWord(String aMarker)
    {
        return Pattern.compile("(?<![A-Za-z])" + Pattern.quote(aMarker) + "(?![A-Za-z])");
    }

    /**
     * The whole-word pattern of each index marker {@link WildcardPattern} knows, compiled once (T2
     * review M2); a marker outside this set is compiled on the spot.
     */
    private static final Map<String, Pattern> MARKER_WORDS = Map.of("xx", markerWord("xx"), "zz",
            markerWord("zz"), "y", markerWord("y"), "w", markerWord("w"));

    private static boolean hasPhrase(String aLabel)
    {
        return aLabel.indexOf('{') >= 0;
    }


    private static Map<String, String> withName(Entry aEntry)
    {
        Map<String, String> out = new LinkedHashMap<>(aEntry.attributes());
        out.put(NAME, aEntry.name());
        return out;
    }


    /**
     * The entries of a stored ADaM data structure, read from its stored variables: every variable
     * set flattened, by published ordinal, each with its scalar attributes
     * ({@link StandardVariable#scalarAttributes}) minus {@code role}, which ADaM does not publish.
     * A variable without a name is skipped. ⚠ The rule engine serves the structures of the
     * <em>first</em> declared product from its library view instead, whose columns carry the
     * codelist family the stored variables do not (its own reader of the view).
     *
     * @param aStructure
     *            the stored data structure
     * @return the entries, in published order
     */
    public static List<Entry> storedEntries(StoredDataStructure aStructure)
    {
        List<StoredVariable> all = new ArrayList<>();
        for (StoredVariableSet set : aStructure.variableSets())
        {
            all.addAll(set.variables());
        }
        List<Entry> out = new ArrayList<>();
        for (StoredVariable v : StandardVariable.byOrdinal(all))
        {
            String name = v.name();
            if (name == null || name.isEmpty())
            {
                continue;
            }
            Map<String, String> attrs = StandardVariable.scalarAttributes(v);
            attrs.remove(ROLE); // ADaM publishes no role
            out.add(new Entry(name, attrs));
        }
        return List.copyOf(out);
    }


    /**
     * The stored descriptions of a data structure's variables, by upper-cased name, the first of a
     * name kept — what a reader of the structure's library view adds to its columns, which carry
     * none (R2-1 (ii): the core-variable walk reads the published source token, {@code CM.CMTRT},
     * from it, and must find it whether the structure is served from the view or from the store).
     *
     * @param aStructure
     *            the stored data structure
     * @return upper-cased variable name → description
     */
    public static Map<String, String> storedDescriptions(StoredDataStructure aStructure)
    {
        Map<String, String> out = new HashMap<>();
        for (StoredVariableSet set : aStructure.variableSets())
        {
            for (StoredVariable v : set.variables())
            {
                if (v.name() != null && v.description() != null)
                {
                    out.putIfAbsent(v.name().toUpperCase(Locale.ROOT), v.description());
                }
            }
        }
        return Map.copyOf(out);
    }


    /**
     * The entries of a map-backed row set: {@code name} → attributes, the name read from the map.
     */
    public static List<Entry> entriesOf(Map<String, Map<String, String>> aRowsByKey)
    {
        List<Entry> out = new ArrayList<>(aRowsByKey.size());
        for (Map.Entry<String, Map<String, String>> e : aRowsByKey.entrySet())
        {
            Map<String, String> attributes = e.getValue();
            String name = attributes.get(NAME);
            out.add(new Entry(name != null && !name.isEmpty() ? name : e.getKey(), attributes));
        }
        return out;
    }


    /** The {@code *}-rooted entries of {@code aEntries}, first occurrence of each name kept. */
    public static List<Entry> stemsOf(List<Entry> aEntries)
    {
        Map<String, Entry> byName = new LinkedHashMap<>();
        for (Entry entry : aEntries)
        {
            if (entry.name().startsWith(STEM_PREFIX))
            {
                byName.putIfAbsent(entry.name().toUpperCase(Locale.ROOT), entry);
            }
        }
        return List.copyOf(byName.values());
    }
}
