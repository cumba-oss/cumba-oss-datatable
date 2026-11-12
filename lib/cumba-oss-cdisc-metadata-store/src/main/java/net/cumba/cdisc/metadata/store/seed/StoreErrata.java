package net.cumba.cdisc.metadata.store.seed;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import net.cumba.cdisc.metadata.store.MetadataStore;
import net.cumba.cdisc.metadata.store.StoreProvenance;
import net.cumba.cdisc.metadata.store.StoredClass;
import net.cumba.cdisc.metadata.store.StoredCodelist;
import net.cumba.cdisc.metadata.store.StoredCtPackage;
import net.cumba.cdisc.metadata.store.StoredDataStructure;
import net.cumba.cdisc.metadata.store.StoredDataset;
import net.cumba.cdisc.metadata.store.StoredDomain;
import net.cumba.cdisc.metadata.store.StoredField;
import net.cumba.cdisc.metadata.store.StoredProduct;
import net.cumba.cdisc.metadata.store.StoredScenario;
import net.cumba.cdisc.metadata.store.StoredTerm;
import net.cumba.cdisc.metadata.store.StoredVariable;
import net.cumba.cdisc.metadata.store.StoredVariableSet;
import org.jspecify.annotations.Nullable;

/**
 * The store's <b>errata register</b> (PLAN-store-library-content-errata D1): the corrections the
 * seeder applies to the projected products where the CDISC Library content deviates from the
 * printed standard, or a later version of the same standard corrects it. The register is the
 * resource {@value #RESOURCE}; every entry cites its row of {@code cumba-corej-rules}
 * {@code registers/rule-review-results/CDISC-METADATA-ISSUES.md} (issues {@code #282},
 * {@code #283}, {@code #284}, {@code #493}; {@code #285} is deliberately NOT applied). Applied by
 * {@link SeedRun} to the products projected <em>from the source this run</em>, after
 * {@link StoreProjection}'s text normalisation, so every seeding surface — CLI, REST, data browser,
 * OSS twin — writes the same store. The register's last entries ({@value #KIND_CT_UNQUOTE}) name a
 * CT <em>package</em> instead, applied by the separate CT pass {@link #applyCt(Map)} (below).
 *
 * <h2>Entry kinds</h2>
 * <ul>
 * <li>{@code set-attribute}: one scalar or list attribute of a variable, CDASH field, variable set
 * or data structure; {@code expected} is the value the source must still carry (as projected and
 * normalised), {@code corrected} replaces it.</li>
 * <li>{@code normalised}: the site must have been changed by {@link StoreTextNormaliser} in this
 * run and now hold {@code corrected}; nothing is written.</li>
 * <li>{@code add-variable}: a class-table root inserted after a named variable, ordinals renumbered
 * (the SDTM 1.5–1.8 domain-specific tables, D2).</li>
 * <li>{@code add-field}: a CDASH IG domain field appended with the ordinal it carries.</li>
 * <li>{@code set-order}: an ADaM structure's variable sets reordered ({@code expected} is the
 * current order, exactly); the sets' existing ordinals are reassigned in the new order.</li>
 * <li>{@code remove-set}: an ADaM variable set removed ({@code expected} is its variable
 * names).</li>
 * <li>{@code move-field}: a CDASH model field moved from a class to a domain.</li>
 * <li>{@value #KIND_CT_UNQUOTE} (PLAN-bugfix-ct-quoted-values D1, issue {@code #493}): a CT package
 * whose values arrive wrapped in CSV quotes ({@code "1,3-Beta-D-Glucan"}, RFC 4180 doubled inner
 * quotes); {@code product} is the package id and {@code expected} the census of
 * {@linkplain #csvWrapped(String) CSV-wrapped values} per field ({@code term.submissionValue},
 * {@code codelist.definition}, …; one per codelist/term occurrence). Unlike every other kind it is
 * applied on EVERY seed run, to the held copy of the package whether fetched or carried from the
 * existing store (CT is otherwise carried untouched): an exact census is unquoted (outer pair
 * stripped, {@code ""} → {@code "}); a package without any wrapped value is <em>clean</em> (a
 * notice, in no list); any other census is stale. It names no {@code sources} (the census gate
 * makes a correction idempotent for either source), and these entries close the register, so the
 * report lists every entry in register order.</li>
 * </ul>
 *
 * <h2>Source scoping</h2> An entry may name the seed {@code sources} it applies to
 * ({@value #SOURCE_PICKLE}, {@value #SOURCE_WEBAPI}); absent means every source. The rows
 * {@code CDISC-METADATA-ISSUES} flags "(seed?)" — the encoding of newlines, quotes, {@code =} and
 * HTML entities, which may originate in the pickle rather than the Library — are registered for
 * {@value #SOURCE_PICKLE} only, so a Web API seed never "corrects" a value the API may serve right:
 * there they are reported as not applicable to the source, never applied and never stale.
 *
 * <h2>Outcomes (D4)</h2> An entry is {@code applied}; {@code stale} — its product is in this run's
 * source but the target inside it (container, variable, field, the agreeing copies of a model
 * dataset) is gone or no longer carries the expected value (CDISC fixed it upstream, or a rule
 * changed under it): reported in the seed report, NOT applied, never silently re-applied, and a
 * failing real-corpus test until the entry is retired — deliberately NOT a seed warning, because a
 * production seed reads the source's default branch, where CDISC may legitimately be ahead of the
 * register, and must not fail for it; {@code unreached} — the product is not in this run's source
 * at all (a partial source, a dropped product); or {@code not applicable} — the entry is scoped to
 * another source. The real-corpus test asserts every entry applied. A {@value #KIND_CT_UNQUOTE}
 * entry is reported by the CT pass alone, as applied, stale (no warning either: a carried copy
 * never changes, so a warning would fail every seed) or unreached (the package is not held); never
 * as not applicable.
 *
 * <h2>Digest</h2> {@link #digest()} is the sha256 of the register resource. The seed records it in
 * the store manifest's provenance ({@link #PROVENANCE_SOURCE}), and a re-seed never carries a
 * baseline product corrected under a different register (see {@link SeedRun}).
 *
 * <p>
 * The class is public for its three static accessors alone (R-N19 N19-M1, the owner's "API by
 * responsibility"): {@link #shippedDigest()}, {@link #recordedDigest(MetadataStore)} and
 * {@link #isCurrent(MetadataStore)} tell a surface that opens an existing store whether the store
 * was corrected under this build's register — a register change reaches a store only through a
 * seed, so a surface that would otherwise keep the store (the rule editor, coreJ REST) re-seeds it
 * when it was not. The register itself, its entries and outcomes stay package-private.
 * </p>
 */
public final class StoreErrata
{

    /** The register resource on the class path. */
    static final String RESOURCE = "/metadata/store/store-errata.json";

    /** The seed source name of {@link PickleStoreSeeder} for the {@code sources} scoping. */
    static final String SOURCE_PICKLE = "pickle";

    /** The seed source name of {@link WebApiStoreSeeder} for the {@code sources} scoping. */
    static final String SOURCE_WEBAPI = "webapi";

    /** The entry kind that corrects a CT package's CSV quoting (PLAN-bugfix-ct-quoted-values). */
    static final String KIND_CT_UNQUOTE = "ct-unquote";

    /** The provenance line's source name under which a seed records {@link #digest()}. */
    static final String PROVENANCE_SOURCE = "errata-register";

    /** The prefix of the provenance line's ref ahead of the hex digest. */
    static final String DIGEST_PREFIX = "sha256:";

    private static final Set<String> SOURCES = Set.of(SOURCE_PICKLE, SOURCE_WEBAPI);

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final Set<String> KINDS = Set.of("set-attribute", "normalised", "add-variable",
            "add-field", "set-order", "remove-set", "move-field", KIND_CT_UNQUOTE);

    /**
     * The store's CT package id grammar ({@code StoreFormat.CT_PACKAGE_ID}), re-checked here as the
     * seeders do, so a {@value #KIND_CT_UNQUOTE} entry never names a product key.
     */
    private static final java.util.regex.Pattern CT_PACKAGE_ID = java.util.regex.Pattern
            .compile("[a-z][a-z0-9-]*ct-\\d{4}-\\d{2}-\\d{2}");

    private static final String CODELIST = "codelist.";

    private static final String TERM = "term.";

    /** The census fields of a {@value #KIND_CT_UNQUOTE} entry: every text field of the CT model. */
    private static final Set<String> CENSUS_FIELDS = Set.of(CODELIST + "submissionValue",
            CODELIST + "conceptId", CODELIST + "name", CODELIST + "preferredTerm",
            CODELIST + "definition", CODELIST + "synonyms", TERM + "submissionValue",
            TERM + "conceptId", TERM + "preferredTerm", TERM + "definition", TERM + "synonyms");

    /** One register entry; the optional members are read per kind. */
    record Entry(String id, String issue, String product, String kind, JsonNode node)
    {

        /**
         * The entry's locator ({@code where}: class, domain, dataset, …). The engine's real-data
         * conformance test reads it through the test-jar's {@code SeedFixtures.errataRegister()}.
         *
         * @return the locator's members by name
         */
        Map<String, String> where()
        {
            return locator(node.path("where"));
        }


        String attribute()
        {
            return node.path("attribute").asText();
        }


        JsonNode expected()
        {
            return node.path("expected");
        }


        JsonNode corrected()
        {
            return node.path("corrected");
        }


        String authority()
        {
            return node.path("authority").asText();
        }


        /** The seed sources this entry applies to; empty for every source. */
        Set<String> sources()
        {
            Set<String> sources = new java.util.TreeSet<>();
            node.path("sources").forEach(n -> sources.add(n.asText()));
            return sources;
        }


        boolean appliesTo(String aSource)
        {
            Set<String> sources = sources();
            return sources.isEmpty() || sources.contains(aSource);
        }


        private static Map<String, String> locator(JsonNode aWhere)
        {
            Map<String, String> where = new LinkedHashMap<>();
            for (Map.Entry<String, JsonNode> e : aWhere.properties())
            {
                where.put(e.getKey(), e.getValue().asText());
            }
            return where;
        }
    }


    /**
     * What applying the register did.
     *
     * @param products
     *            the products with the applied entries written
     * @param applied
     *            the ids applied
     * @param stale
     *            {@code <id>: <reason>} for every entry whose target exists but whose expected
     *            value no longer matches, or whose target is gone from a product this source holds
     *            — reported, not applied
     * @param unreached
     *            {@code <id>: <reason>} for every entry whose product is not in this source at all
     * @param notApplicable
     *            {@code <id>: <reason>} for every entry scoped to other seed sources
     */
    record Outcome(Map<String, StoredProduct> products, List<String> applied, List<String> stale,
            List<String> unreached, List<String> notApplicable)
    {
    }


    /**
     * What the CT pass ({@link #applyCt(Map)}) did.
     *
     * @param corrected
     *            the corrected packages by id — only those an applied entry rewrote
     * @param applied
     *            the ids applied
     * @param stale
     *            {@code <id>: <reason>} for every entry whose package holds wrapped values in
     *            another census than the registered one — reported, not applied
     * @param unreached
     *            {@code <id>: <reason>} for every entry whose package is not held
     * @param clean
     *            {@code <id>: <package>} for every entry whose package holds no wrapped value (a
     *            corrected or an uncorrupted copy) — a notice only
     */
    record CtOutcome(Map<String, StoredCtPackage> corrected, List<String> applied,
            List<String> stale, List<String> unreached, List<String> clean)
    {

        /** The outcome before the CT pass ran: nothing in any list. */
        static final CtOutcome NONE = new CtOutcome(Map.of(), List.of(), List.of(), List.of(),
                List.of());
    }


    /** A located, rewritable target inside one product. */
    private record Target(String path, List<String> paths, @Nullable Object current,
            Function<UnaryOperator<Object>, StoredProduct> rewrite)
    {

        Target(String aPath, @Nullable Object aCurrent,
                Function<UnaryOperator<Object>, StoredProduct> aRewrite)
        {
            this(aPath, List.of(aPath), aCurrent, aRewrite);
        }
    }


    /** Thrown inside an application to report a stale entry with its reason. */
    private static final class StaleEntry extends Exception
    {

        private static final long serialVersionUID = 1L;

        StaleEntry(String aReason)
        {
            super(aReason);
        }
    }

    private final List<Entry> entries;

    private final String digest;

    private StoreErrata(List<Entry> aEntries, String aDigest)
    {
        entries = List.copyOf(aEntries);
        digest = aDigest;
    }


    /**
     * This build's errata register as a seed records it in the store manifest's provenance: the ref
     * {@code sha256:<lower-case hex>} of the provenance line {@value #PROVENANCE_SOURCE}, over the
     * bytes of the shipped resource {@value #RESOURCE}.
     *
     * @return the digest ref, never {@code null}
     * @throws IllegalStateException
     *             when the shipped register is missing or malformed — a build defect, as
     *             {@link #load()}
     */
    public static String shippedDigest()
    {
        return Shipped.DIGEST;
    }


    /**
     * The errata register digest {@code aStore} records — the ref of its first
     * {@value #PROVENANCE_SOURCE} provenance line, in the form {@link #shippedDigest()} returns.
     *
     * @param aStore
     *            an open store
     * @return the recorded ref, or {@code null} when the store records none (seeded before the
     *         register existed, or written by hand)
     */
    public static @Nullable String recordedDigest(MetadataStore aStore)
    {
        for (StoreProvenance line : aStore.manifest().provenance())
        {
            if (PROVENANCE_SOURCE.equals(line.source()))
            {
                return line.ref();
            }
        }
        return null;
    }


    /**
     * Whether {@code aStore} was corrected under this build's errata register: it records
     * {@link #shippedDigest()}, which every seed of this build writes. {@code false} for a store
     * seeded under another register or before the register existed — its products and CT packages
     * miss this build's corrections until a seed replaces it.
     *
     * @param aStore
     *            an open store
     * @return whether the store records this build's register
     */
    public static boolean isCurrent(MetadataStore aStore)
    {
        return records(aStore, shippedDigest());
    }


    /**
     * Whether any {@value #PROVENANCE_SOURCE} provenance line of {@code aStore} has the ref
     * {@code aRef} — the one comparison {@link #isCurrent} and the seed's baseline check share.
     */
    static boolean records(MetadataStore aStore, String aRef)
    {
        return aStore.manifest().provenance().stream().anyMatch(
                line -> PROVENANCE_SOURCE.equals(line.source()) && aRef.equals(line.ref()));
    }


    /**
     * Loads the register from the class path.
     *
     * @return the register
     * @throws IllegalStateException
     *             when the resource is missing or malformed — a build defect, never a runtime
     *             condition
     */
    static StoreErrata load()
    {
        try (InputStream in = StoreErrata.class.getResourceAsStream(RESOURCE))
        {
            if (in == null)
            {
                throw new IllegalStateException("errata register missing: " + RESOURCE);
            }
            byte[] bytes = in.readAllBytes();
            return new StoreErrata(parse(MAPPER.readTree(bytes)).entries(), sha256(bytes));
        }
        catch (IOException e)
        {
            throw new UncheckedIOException("errata register unreadable: " + RESOURCE, e);
        }
    }


    /**
     * Parses a register document ({@code {"entries": [...]}}).
     *
     * @param aDocument
     *            the document
     * @return the register; its {@link #digest()} is that of the document's compact JSON
     * @throws IllegalStateException
     *             on a duplicate id, an unknown kind, an entry without product or issue, a
     *             {@code sources} member that is not a non-empty list of known sources, or a
     *             malformed {@value #KIND_CT_UNQUOTE} entry (see {@link #checkCtUnquote})
     */
    static StoreErrata parse(JsonNode aDocument)
    {
        List<Entry> entries = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        boolean ctPass = false;
        for (JsonNode node : aDocument.path("entries"))
        {
            String id = node.path("id").asText();
            String kind = node.path("kind").asText();
            String product = node.path("product").asText();
            String issue = node.path("issue").asText();
            if (id.isEmpty() || !ids.add(id))
            {
                throw new IllegalStateException("errata register: missing or duplicate id " + id);
            }
            if (!KINDS.contains(kind))
            {
                throw new IllegalStateException("errata register: " + id + " has unknown kind "
                        + kind + " (known: " + KINDS + ")");
            }
            if (product.isEmpty() || !issue.startsWith("#"))
            {
                throw new IllegalStateException(
                        "errata register: " + id + " needs a product and a #issue row");
            }
            checkSources(id, node.get("sources"));
            if (KIND_CT_UNQUOTE.equals(kind))
            {
                checkCtUnquote(id, product, node);
                ctPass = true;
            }
            else if (ctPass)
            {
                throw new IllegalStateException("errata register: " + id + " follows a "
                        + KIND_CT_UNQUOTE + " entry - those close the register, so the report"
                        + " lists every entry in register order");
            }
            entries.add(new Entry(id, issue, product, kind, node));
        }
        try
        {
            return new StoreErrata(entries, sha256(MAPPER.writeValueAsBytes(aDocument)));
        }
        catch (com.fasterxml.jackson.core.JsonProcessingException e)
        {
            throw new IllegalStateException("errata register: not serialisable", e);
        }
    }


    private static void checkSources(String aId, @Nullable JsonNode aSources)
    {
        if (aSources == null)
        {
            return;
        }
        if (!aSources.isArray() || aSources.isEmpty())
        {
            throw new IllegalStateException("errata register: " + aId
                    + " has sources that are not a non-empty list (omit the member for every"
                    + " source)");
        }
        for (JsonNode source : aSources)
        {
            if (!SOURCES.contains(source.asText()))
            {
                throw new IllegalStateException("errata register: " + aId + " names the unknown"
                        + " source " + source + " (known: " + SOURCES + ")");
            }
        }
    }


    /**
     * A {@value #KIND_CT_UNQUOTE} entry names a CT package id, no {@code sources}, an
     * {@code authority}, and a census: a non-empty object of known fields to positive counts.
     */
    private static void checkCtUnquote(String aId, String aProduct, JsonNode aNode)
    {
        if (!CT_PACKAGE_ID.matcher(aProduct).matches())
        {
            throw new IllegalStateException("errata register: " + aId + " (" + KIND_CT_UNQUOTE
                    + ") names " + aProduct + ", which is no CT package id");
        }
        if (aNode.has("sources"))
        {
            throw new IllegalStateException("errata register: " + aId + " (" + KIND_CT_UNQUOTE
                    + ") names sources - its census gate applies it to every source");
        }
        if (aNode.path("authority").asText().isBlank())
        {
            throw new IllegalStateException(
                    "errata register: " + aId + " (" + KIND_CT_UNQUOTE + ") names no authority");
        }
        JsonNode census = aNode.path("expected");
        if (!census.isObject() || census.isEmpty())
        {
            throw new IllegalStateException("errata register: " + aId + " (" + KIND_CT_UNQUOTE
                    + ") needs its census as a non-empty expected object");
        }
        for (Map.Entry<String, JsonNode> field : census.properties())
        {
            JsonNode count = field.getValue();
            if (!CENSUS_FIELDS.contains(field.getKey()) || !count.isIntegralNumber()
                    || !count.canConvertToInt() || count.asInt() <= 0)
            {
                throw new IllegalStateException("errata register: " + aId + " (" + KIND_CT_UNQUOTE
                        + ") census " + field.getKey() + "=" + count
                        + " is not a known field with a positive count (fields: "
                        + new java.util.TreeSet<>(CENSUS_FIELDS) + ")");
            }
        }
    }


    /**
     * The sha256 (lower-case hex) of the register: of the resource's bytes for {@link #load()}, of
     * the document's compact JSON for {@link #parse(JsonNode)}.
     *
     * @return the digest
     */
    String digest()
    {
        return digest;
    }


    private static String sha256(byte[] aBytes)
    {
        try
        {
            return java.util.HexFormat.of()
                    .formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(aBytes));
        }
        catch (java.security.NoSuchAlgorithmException e)
        {
            throw new IllegalStateException("JVM without SHA-256", e);
        }
    }


    /**
     * The register's entries in file order.
     *
     * @return the entries
     */
    List<Entry> entries()
    {
        return entries;
    }


    /**
     * Applies the register to the products projected from this run's source.
     *
     * @param aProducts
     *            the products by key (not modified)
     * @param aNormalisedSites
     *            the sites {@link StoreProjection#normalisedSites()} changed this run
     * @param aSource
     *            the seed source ({@value #SOURCE_PICKLE} or {@value #SOURCE_WEBAPI}) — an entry
     *            scoped to other sources is reported as not applicable and left alone
     * @return the rewritten products and the per-entry outcomes
     */
    Outcome apply(Map<String, StoredProduct> aProducts, Collection<String> aNormalisedSites,
            String aSource)
    {
        Map<String, StoredProduct> products = new TreeMap<>(aProducts);
        Set<String> sites = new HashSet<>(aNormalisedSites);
        List<String> applied = new ArrayList<>();
        List<String> stale = new ArrayList<>();
        List<String> unreached = new ArrayList<>();
        List<String> notApplicable = new ArrayList<>();
        for (Entry entry : entries)
        {
            if (KIND_CT_UNQUOTE.equals(entry.kind()))
            {
                // the CT pass (applyCt) reports these entries, never the product pass (C M1)
                continue;
            }
            if (!entry.appliesTo(aSource))
            {
                notApplicable.add(entry.id() + ": registered for " + entry.sources()
                        + ", not applicable to a " + aSource + " seed");
                continue;
            }
            StoredProduct product = products.get(entry.product());
            if (product == null)
            {
                unreached.add(entry.id() + ": product " + entry.product() + " not in this source");
                continue;
            }
            try
            {
                StoredProduct rewritten = switch (entry.kind())
                {
                case "set-attribute" -> setAttribute(product, entry);
                case "normalised" -> assertNormalised(product, entry, sites);
                case "add-variable" -> addVariable(product, entry);
                case "add-field" -> addField(product, entry);
                case "set-order" -> setOrder(product, entry);
                case "remove-set" -> removeSet(product, entry);
                case "move-field" -> moveField(product, entry);
                default -> throw new IllegalStateException(entry.kind());
                };
                products.put(entry.product(), rewritten);
                applied.add(entry.id());
            }
            catch (StaleEntry e)
            {
                stale.add(entry.id() + ": " + e.getMessage());
            }
        }
        return new Outcome(products, applied, stale, unreached, notApplicable);
    }


    /**
     * The CT pass: applies the {@value #KIND_CT_UNQUOTE} entries to the CT packages this run holds
     * — fetched or carried alike — gated by each entry's census (D1).
     *
     * @param aHeld
     *            the held packages by id (not modified)
     * @return the corrected packages and the per-entry outcomes
     */
    CtOutcome applyCt(Map<String, StoredCtPackage> aHeld)
    {
        Map<String, StoredCtPackage> corrected = new TreeMap<>();
        List<String> applied = new ArrayList<>();
        List<String> stale = new ArrayList<>();
        List<String> unreached = new ArrayList<>();
        List<String> clean = new ArrayList<>();
        for (Entry entry : entries)
        {
            if (!KIND_CT_UNQUOTE.equals(entry.kind()))
            {
                continue;
            }
            StoredCtPackage pkg = aHeld.get(entry.product());
            if (pkg == null)
            {
                unreached.add(entry.id() + ": package " + entry.product() + " not in this source");
                continue;
            }
            Map<String, Integer> census = csvCensus(pkg);
            Map<String, Integer> expected = new TreeMap<>();
            entry.expected().properties()
                    .forEach(field -> expected.put(field.getKey(), field.getValue().asInt()));
            if (census.isEmpty())
            {
                clean.add(entry.id() + ": " + entry.product());
            }
            else if (census.equals(expected))
            {
                corrected.put(entry.product(), unquoteCsv(pkg));
                applied.add(entry.id());
            }
            else
            {
                stale.add(entry.id() + ": CSV-wrapped census expected " + expected + " but package "
                        + entry.product() + " now holds " + census);
            }
        }
        return new CtOutcome(corrected, applied, stale, unreached, clean);
    }


    /**
     * The CT package ids the register's {@value #KIND_CT_UNQUOTE} entries name — the packages the
     * seed's CSV-quote guard leaves to them.
     *
     * @return the ids
     */
    Set<String> ctPackages()
    {
        Set<String> ids = new java.util.TreeSet<>();
        for (Entry entry : entries)
        {
            if (KIND_CT_UNQUOTE.equals(entry.kind()))
            {
                ids.add(entry.product());
            }
        }
        return ids;
    }

    // ------------------------------------------------------------------ CSV quoting of CT values


    /**
     * Whether a value is <b>CSV-wrapped</b> (plan §1 M1, RFC 4180): at least three characters, a
     * {@code "} at both ends, an inner text that holds no {@code "} once its {@code ""} pairs are
     * removed, and a comma — what a CSV writer makes of a comma-bearing value. Values that merely
     * hold or start with quotes ({@code He said "x", y}, {@code "keep away"}) are not.
     *
     * @param aValue
     *            the value, may be {@code null}
     * @return whether it is CSV-wrapped
     */
    static boolean csvWrapped(@Nullable String aValue)
    {
        // a quote pair around at least the comma: the plan's "length >= 2" guard, tightened by the
        // comma every wrapped value holds
        if (aValue == null || aValue.length() < 3 || aValue.charAt(0) != '"'
                || aValue.charAt(aValue.length() - 1) != '"')
        {
            return false;
        }
        int end = aValue.length() - 1;
        boolean comma = false;
        int i = 1;
        while (i < end)
        {
            char c = aValue.charAt(i);
            if (c == '"')
            {
                if (i + 1 >= end || aValue.charAt(i + 1) != '"')
                {
                    return false;
                }
                i += 2;
            }
            else
            {
                comma |= c == ',';
                i++;
            }
        }
        return comma;
    }


    /** The value with its CSV wrapping removed (RFC 4180); any other value unchanged. */
    private static @Nullable String unwrap(@Nullable String aValue)
    {
        return aValue != null && csvWrapped(aValue)
                ? aValue.substring(1, aValue.length() - 1).replace("\"\"", "\"")
                : aValue;
    }


    private static @Nullable List<String> unwrap(@Nullable List<String> aValues)
    {
        if (aValues == null)
        {
            return null;
        }
        List<String> out = new ArrayList<>(aValues.size());
        for (String value : aValues)
        {
            out.add(unwrap(value));
        }
        return out;
    }


    /** The package with every CSV-wrapped value of every text field unwrapped. */
    private static StoredCtPackage unquoteCsv(StoredCtPackage aPackage)
    {
        List<StoredCodelist> codelists = new ArrayList<>(aPackage.codelists().size());
        for (StoredCodelist c : aPackage.codelists())
        {
            List<StoredTerm> terms = new ArrayList<>(c.terms().size());
            for (StoredTerm t : c.terms())
            {
                terms.add(new StoredTerm(unwrap(t.submissionValue()), unwrap(t.conceptId()),
                        unwrap(t.preferredTerm()), unwrap(t.definition()), unwrap(t.synonyms())));
            }
            codelists.add(new StoredCodelist(unwrap(c.submissionValue()), unwrap(c.conceptId()),
                    unwrap(c.name()), unwrap(c.preferredTerm()), unwrap(c.definition()),
                    unwrap(c.synonyms()), c.extensible(), terms));
        }
        return new StoredCtPackage(aPackage.id(), codelists);
    }


    /**
     * The census of a package's CSV-wrapped values: per field ({@code term.submissionValue}, …) the
     * count, one per codelist/term occurrence (a term the store holds once per codelist counts once
     * there, so a fetched and a carried copy agree), synonyms element-wise; fields without one are
     * absent.
     *
     * @param aPackage
     *            the package
     * @return the non-zero counts by field, sorted
     */
    static Map<String, Integer> csvCensus(StoredCtPackage aPackage)
    {
        Map<String, Integer> census = new TreeMap<>();
        for (StoredCodelist codelist : aPackage.codelists())
        {
            count(codelist, census);
        }
        return census;
    }


    /**
     * The number of CSV-wrapped values of one codelist, its terms included — the seed's guard sums
     * it per package.
     *
     * @param aCodelist
     *            the codelist
     * @return the count
     */
    static int csvWrappedValues(StoredCodelist aCodelist)
    {
        Map<String, Integer> census = new TreeMap<>();
        count(aCodelist, census);
        int sum = 0;
        for (int n : census.values())
        {
            sum += n;
        }
        return sum;
    }


    private static void count(StoredCodelist aCodelist, Map<String, Integer> aCensus)
    {
        count(aCensus, CODELIST + "submissionValue", aCodelist.submissionValue());
        count(aCensus, CODELIST + "conceptId", aCodelist.conceptId());
        count(aCensus, CODELIST + "name", aCodelist.name());
        count(aCensus, CODELIST + "preferredTerm", aCodelist.preferredTerm());
        count(aCensus, CODELIST + "definition", aCodelist.definition());
        count(aCensus, CODELIST + "synonyms", aCodelist.synonyms());
        for (StoredTerm term : new java.util.LinkedHashSet<>(aCodelist.terms()))
        {
            count(aCensus, TERM + "submissionValue", term.submissionValue());
            count(aCensus, TERM + "conceptId", term.conceptId());
            count(aCensus, TERM + "preferredTerm", term.preferredTerm());
            count(aCensus, TERM + "definition", term.definition());
            count(aCensus, TERM + "synonyms", term.synonyms());
        }
    }


    private static void count(Map<String, Integer> aCensus, String aField, @Nullable String aValue)
    {
        if (csvWrapped(aValue))
        {
            aCensus.merge(aField, 1, Integer::sum);
        }
    }


    private static void count(Map<String, Integer> aCensus, String aField,
            @Nullable List<String> aValues)
    {
        if (aValues != null)
        {
            for (String value : aValues)
            {
                count(aCensus, aField, value);
            }
        }
    }

    // ------------------------------------------------------------------ the kinds


    private static StoredProduct setAttribute(StoredProduct aProduct, Entry aEntry)
        throws StaleEntry
    {
        Target target = locate(aProduct, aEntry.where());
        String attribute = aEntry.attribute();
        Object current = attributeOf(target.current(), attribute);
        Object expected = fromJson(aEntry.expected());
        if (!Objects.equals(current, expected))
        {
            throw new StaleEntry(attribute + " expected " + describe(expected) + " but the source"
                    + " now holds " + describe(current) + " at " + target.path());
        }
        Object corrected = fromJson(aEntry.corrected());
        return target.rewrite().apply(o -> withAttribute(o, attribute, corrected));
    }


    private static StoredProduct assertNormalised(StoredProduct aProduct, Entry aEntry,
            Set<String> aSites)
        throws StaleEntry
    {
        Target target = locate(aProduct, aEntry.where());
        String attribute = aEntry.attribute();
        for (String path : target.paths())
        {
            String site = path + "." + attribute;
            if (!aSites.contains(site))
            {
                throw new StaleEntry("the seeder's normalisation no longer changes " + site
                        + " - the source no longer carries the defect");
            }
        }
        Object current = attributeOf(target.current(), attribute);
        Object corrected = fromJson(aEntry.corrected());
        if (!Objects.equals(current, corrected))
        {
            throw new StaleEntry(attribute + " normalised to " + describe(current)
                    + " rather than the registered " + describe(corrected) + " at "
                    + target.path());
        }
        return aProduct;
    }


    private static StoredProduct addVariable(StoredProduct aProduct, Entry aEntry) throws StaleEntry
    {
        String className = aEntry.where().get("class");
        String after = aEntry.node().path("after").asText();
        JsonNode spec = aEntry.node().path("variable");
        String name = spec.path("name").asText();
        int index = indexOfClass(aProduct, className);
        if (index < 0)
        {
            throw new StaleEntry("class " + className + " not in " + aProduct.key());
        }
        StoredClass clazz = aProduct.classes().get(index);
        List<StoredVariable> vars = new ArrayList<>(clazz.classVariables());
        int at = -1;
        for (int i = 0; i < vars.size(); i++)
        {
            String n = vars.get(i).name();
            if (name.equals(n))
            {
                throw new StaleEntry(name + " is already in class " + className
                        + " - the source now carries it");
            }
            if (after.equals(n))
            {
                at = i;
            }
            if (!Integer.toString(i + 1).equals(vars.get(i).ordinal()))
            {
                throw new StaleEntry("class " + className + " ordinals are no longer contiguous"
                        + " 1.." + vars.size() + " (" + n + " is " + vars.get(i).ordinal()
                        + "), so the inserted ordinal cannot be derived");
            }
        }
        if (at < 0)
        {
            throw new StaleEntry(
                    "the position variable " + after + " is not in class " + className);
        }
        StoredVariable added = StoredVariable.builder().name(name).label(text(spec, "label"))
                .simpleDatatype(text(spec, "simpleDatatype")).role(text(spec, "role"))
                .roleDescription(text(spec, "roleDescription"))
                .description(text(spec, "description"))
                .usageRestrictions(text(spec, "usageRestrictions")).build();
        vars.add(at + 1, added);
        List<StoredVariable> renumbered = new ArrayList<>(vars.size());
        for (int i = 0; i < vars.size(); i++)
        {
            renumbered.add(
                    withVariableAttribute(vars.get(i), "ordinal", Integer.toString(i + 1), null));
        }
        return withClass(aProduct, index, withClassVariables(clazz, renumbered));
    }


    private static StoredProduct addField(StoredProduct aProduct, Entry aEntry) throws StaleEntry
    {
        Map<String, String> where = aEntry.where();
        JsonNode spec = aEntry.node().path("field");
        String name = spec.path("name").asText();
        int ci = indexOfClass(aProduct, where.get("class"));
        if (ci < 0)
        {
            throw new StaleEntry("class " + where.get("class") + " not in " + aProduct.key());
        }
        StoredClass clazz = aProduct.classes().get(ci);
        int di = indexOf(clazz.domains(), StoredDomain::name, where.get("domain"));
        if (di < 0)
        {
            throw new StaleEntry("domain " + where.get("domain") + " not in class "
                    + where.get("class") + " of " + aProduct.key());
        }
        StoredDomain domain = clazz.domains().get(di);
        if (indexOf(domain.fields(), StoredField::name, name) >= 0)
        {
            throw new StaleEntry(name + " is already a field of domain " + domain.name()
                    + " - the source now carries it");
        }
        StoredField added = StoredField.builder().name(name).ordinal(text(spec, "ordinal"))
                .core(text(spec, "core")).label(text(spec, "label"))
                .definition(text(spec, "definition")).simpleDatatype(text(spec, "simpleDatatype"))
                .completionInstructions(text(spec, "completionInstructions"))
                .implementationNotes(text(spec, "implementationNotes"))
                .mappingInstructions(text(spec, "mappingInstructions")).prompt(text(spec, "prompt"))
                .questionText(text(spec, "questionText")).build();
        List<StoredField> fields = new ArrayList<>(domain.fields());
        fields.add(added);
        List<StoredDomain> domains = new ArrayList<>(clazz.domains());
        domains.set(di, new StoredDomain(domain.name(), domain.label(), domain.ordinal(),
                domain.description(), fields));
        return withClass(aProduct, ci,
                new StoredClass(clazz.name(), clazz.label(), clazz.ordinal(),
                        clazz.classVariables(), clazz.datasets(), clazz.description(), domains,
                        clazz.scenarios(), clazz.cdashModelFields()));
    }


    private static StoredProduct setOrder(StoredProduct aProduct, Entry aEntry) throws StaleEntry
    {
        String structureName = aEntry.where().get("structure");
        int si = indexOf(aProduct.dataStructures(), StoredDataStructure::name, structureName);
        if (si < 0)
        {
            throw new StaleEntry("structure " + structureName + " not in " + aProduct.key());
        }
        StoredDataStructure structure = aProduct.dataStructures().get(si);
        List<String> current = structure.variableSets().stream().map(StoredVariableSet::name)
                .toList();
        List<String> expected = stringList(aEntry.expected());
        List<String> corrected = stringList(aEntry.corrected());
        if (!current.equals(expected))
        {
            throw new StaleEntry(
                    "set order expected " + expected + " but the source now holds " + current);
        }
        if (corrected == null || !new HashSet<>(corrected).equals(new HashSet<>(current))
                || corrected.size() != current.size())
        {
            throw new StaleEntry("the corrected order " + corrected
                    + " is not a permutation of the current sets " + current);
        }
        List<String> ordinals = new ArrayList<>();
        for (StoredVariableSet set : structure.variableSets())
        {
            ordinals.add(set.ordinal() == null ? "" : set.ordinal());
        }
        ordinals.sort((a, b) -> Integer.compare(ordinalOf(a), ordinalOf(b)));
        List<StoredVariableSet> reordered = new ArrayList<>();
        for (int i = 0; i < corrected.size(); i++)
        {
            StoredVariableSet set = structure.variableSets().get(
                    indexOf(structure.variableSets(), StoredVariableSet::name, corrected.get(i)));
            String ordinal = ordinals.get(i).isEmpty() ? set.ordinal() : ordinals.get(i);
            reordered.add(new StoredVariableSet(set.name(), set.label(), ordinal, set.variables(),
                    set.description()));
        }
        return withStructure(aProduct, si, withSets(structure, reordered));
    }


    private static StoredProduct removeSet(StoredProduct aProduct, Entry aEntry) throws StaleEntry
    {
        Map<String, String> where = aEntry.where();
        int si = indexOf(aProduct.dataStructures(), StoredDataStructure::name,
                where.get("structure"));
        if (si < 0)
        {
            throw new StaleEntry(
                    "structure " + where.get("structure") + " not in " + aProduct.key());
        }
        StoredDataStructure structure = aProduct.dataStructures().get(si);
        int vi = indexOf(structure.variableSets(), StoredVariableSet::name, where.get("set"));
        if (vi < 0)
        {
            throw new StaleEntry("set " + where.get("set") + " not in structure "
                    + where.get("structure") + " of " + aProduct.key());
        }
        List<String> names = structure.variableSets().get(vi).variables().stream()
                .map(StoredVariable::name).toList();
        List<String> expected = stringList(aEntry.expected());
        if (!names.equals(expected))
        {
            throw new StaleEntry("set " + where.get("set") + " expected the variables " + expected
                    + " but the source now holds " + names);
        }
        List<StoredVariableSet> sets = new ArrayList<>(structure.variableSets());
        sets.remove(vi);
        return withStructure(aProduct, si, withSets(structure, sets));
    }


    private static StoredProduct moveField(StoredProduct aProduct, Entry aEntry) throws StaleEntry
    {
        String name = aEntry.node().path("field").asText();
        String fromClass = aEntry.node().path("from").path("class").asText();
        String toDomain = aEntry.node().path("to").path("domain").asText();
        boolean create = aEntry.node().path("createDomain").asBoolean(false);
        int ci = indexOfClass(aProduct, fromClass);
        if (ci < 0)
        {
            throw new StaleEntry("class " + fromClass + " not in " + aProduct.key());
        }
        StoredClass clazz = aProduct.classes().get(ci);
        int fi = indexOf(clazz.cdashModelFields(), StoredField::name, name);
        if (fi < 0)
        {
            throw new StaleEntry(name + " is no longer a field of class " + fromClass);
        }
        int di = indexOf(aProduct.domains(), StoredDomain::name, toDomain);
        if (di < 0 && !create)
        {
            throw new StaleEntry("domain " + toDomain + " is not in " + aProduct.key()
                    + " and the entry does not create it");
        }
        StoredDomain domain = di < 0 ? new StoredDomain(toDomain, null, null, null, List.of())
                : aProduct.domains().get(di);
        if (indexOf(domain.fields(), StoredField::name, name) >= 0)
        {
            throw new StaleEntry(
                    name + " is already a field of domain " + toDomain + " - the source moved it");
        }
        List<StoredField> fromFields = new ArrayList<>(clazz.cdashModelFields());
        StoredField moved = fromFields.remove(fi);
        List<StoredField> toFields = new ArrayList<>(domain.fields());
        toFields.add(moved);
        List<StoredDomain> domains = new ArrayList<>(aProduct.domains());
        StoredDomain rewrittenDomain = new StoredDomain(domain.name(), domain.label(),
                domain.ordinal(), domain.description(), toFields);
        if (di < 0)
        {
            domains.add(rewrittenDomain);
        }
        else
        {
            domains.set(di, rewrittenDomain);
        }
        List<StoredClass> classes = new ArrayList<>(aProduct.classes());
        classes.set(ci,
                new StoredClass(clazz.name(), clazz.label(), clazz.ordinal(),
                        clazz.classVariables(), clazz.datasets(), clazz.description(),
                        clazz.domains(), clazz.scenarios(), fromFields));
        return withDomains(withClasses(aProduct, classes), domains);
    }

    // ------------------------------------------------------------------ locating


    /**
     * Resolves a {@code where} locator to its target: a variable (class / dataset / structure+set),
     * a CDASH field (class+domain / class+scenario / class / domain), a variable set
     * (structure+set) or a data structure. The path mirrors {@link StoreProjection}'s site paths.
     */
    private static Target locate(StoredProduct aProduct, Map<String, String> aWhere)
        throws StaleEntry
    {
        String key = aProduct.key();
        if (aWhere.containsKey("field"))
        {
            return locateField(aProduct, aWhere);
        }
        if (aWhere.containsKey("structure"))
        {
            int si = indexOf(aProduct.dataStructures(), StoredDataStructure::name,
                    aWhere.get("structure"));
            if (si < 0)
            {
                throw new StaleEntry("structure " + aWhere.get("structure") + " not in " + key);
            }
            StoredDataStructure structure = aProduct.dataStructures().get(si);
            String path = key + "/dataStructures[" + structure.name() + "]";
            if (!aWhere.containsKey("set"))
            {
                return new Target(path, structure, op -> withStructure(aProduct, si,
                        (StoredDataStructure) op.apply(structure)));
            }
            int vi = indexOf(structure.variableSets(), StoredVariableSet::name, aWhere.get("set"));
            if (vi < 0)
            {
                throw new StaleEntry("set " + aWhere.get("set") + " not in structure "
                        + structure.name() + " of " + key);
            }
            StoredVariableSet set = structure.variableSets().get(vi);
            String setPath = path + "/variableSets[" + set.name() + "]";
            if (!aWhere.containsKey("variable"))
            {
                return new Target(setPath, set, op ->
                {
                    List<StoredVariableSet> sets = new ArrayList<>(structure.variableSets());
                    sets.set(vi, (StoredVariableSet) op.apply(set));
                    return withStructure(aProduct, si, withSets(structure, sets));
                });
            }
            int xi = indexOf(set.variables(), StoredVariable::name, aWhere.get("variable"));
            if (xi < 0)
            {
                throw new StaleEntry("variable " + aWhere.get("variable") + " not in set "
                        + set.name() + " of " + key);
            }
            StoredVariable variable = set.variables().get(xi);
            return new Target(setPath + "/variables[" + variable.name() + "]", variable, op ->
            {
                List<StoredVariable> vars = new ArrayList<>(set.variables());
                vars.set(xi, (StoredVariable) op.apply(variable));
                List<StoredVariableSet> sets = new ArrayList<>(structure.variableSets());
                sets.set(vi, new StoredVariableSet(set.name(), set.label(), set.ordinal(), vars,
                        set.description()));
                return withStructure(aProduct, si, withSets(structure, sets));
            });
        }
        if (aWhere.containsKey("dataset"))
        {
            return locateDatasetVariable(aProduct, aWhere.get("dataset"), aWhere.get("variable"));
        }
        if (aWhere.containsKey("class"))
        {
            int ci = indexOfClass(aProduct, aWhere.get("class"));
            if (ci < 0)
            {
                throw new StaleEntry("class " + aWhere.get("class") + " not in " + key);
            }
            StoredClass clazz = aProduct.classes().get(ci);
            int xi = indexOf(clazz.classVariables(), StoredVariable::name, aWhere.get("variable"));
            if (xi < 0)
            {
                throw new StaleEntry("variable " + aWhere.get("variable") + " not in class "
                        + clazz.name() + " of " + key);
            }
            StoredVariable variable = clazz.classVariables().get(xi);
            String path = key + "/classes[" + clazz.name() + "]/classVariables[" + variable.name()
                    + "]";
            return new Target(path, variable, op ->
            {
                List<StoredVariable> vars = new ArrayList<>(clazz.classVariables());
                vars.set(xi, (StoredVariable) op.apply(variable));
                return withClass(aProduct, ci, withClassVariables(clazz, vars));
            });
        }
        throw new StaleEntry("locator " + aWhere + " names no class, dataset, structure or field");
    }


    /**
     * A dataset variable: under the dataset's class and — in the SDTM models, which publish every
     * dataset twice, byte-identical — at the product's top level as well. Every copy is rewritten,
     * so the two views of a model dataset never diverge; the copies must agree before the entry
     * applies.
     */
    private static Target locateDatasetVariable(StoredProduct aProduct, @Nullable String aDataset,
            @Nullable String aVariable)
        throws StaleEntry
    {
        String key = aProduct.key();
        List<String> paths = new ArrayList<>();
        List<Function<UnaryOperator<Object>, UnaryOperator<StoredProduct>>> rewrites = new ArrayList<>();
        StoredVariable first = null;
        for (int ci = 0; ci < aProduct.classes().size(); ci++)
        {
            StoredClass clazz = aProduct.classes().get(ci);
            int di = indexOf(clazz.datasets(), StoredDataset::name, aDataset);
            if (di < 0)
            {
                continue;
            }
            StoredDataset dataset = clazz.datasets().get(di);
            int xi = indexOf(dataset.variables(), StoredVariable::name, aVariable);
            if (xi < 0)
            {
                throw new StaleEntry("variable " + aVariable + " not in dataset " + aDataset
                        + " (class " + clazz.name() + ") of " + key);
            }
            StoredVariable variable = dataset.variables().get(xi);
            if (first == null)
            {
                first = variable;
            }
            else if (!first.equals(variable))
            {
                throw new StaleEntry("the copies of " + aDataset + "." + aVariable + " in " + key
                        + " differ, so one correction cannot serve both");
            }
            paths.add(key + "/classes[" + clazz.name() + "]/datasets[" + dataset.name()
                    + "]/variables[" + variable.name() + "]");
            int classIndex = ci;
            rewrites.add(op -> product ->
            {
                StoredClass c = product.classes().get(classIndex);
                StoredDataset d = c.datasets().get(di);
                List<StoredVariable> vars = new ArrayList<>(d.variables());
                vars.set(xi, (StoredVariable) op.apply(d.variables().get(xi)));
                List<StoredDataset> datasets = new ArrayList<>(c.datasets());
                datasets.set(di, withVariables(d, vars));
                return withClass(product, classIndex,
                        new StoredClass(c.name(), c.label(), c.ordinal(), c.classVariables(),
                                datasets, c.description(), c.domains(), c.scenarios(),
                                c.cdashModelFields()));
            });
        }
        int di = indexOf(aProduct.datasets(), StoredDataset::name, aDataset);
        if (di >= 0)
        {
            StoredDataset dataset = aProduct.datasets().get(di);
            int xi = indexOf(dataset.variables(), StoredVariable::name, aVariable);
            if (xi < 0)
            {
                throw new StaleEntry(
                        "variable " + aVariable + " not in dataset " + aDataset + " of " + key);
            }
            StoredVariable variable = dataset.variables().get(xi);
            if (first == null)
            {
                first = variable;
            }
            else if (!first.equals(variable))
            {
                throw new StaleEntry("the copies of " + aDataset + "." + aVariable + " in " + key
                        + " differ, so one correction cannot serve both");
            }
            paths.add(key + "/datasets[" + dataset.name() + "]/variables[" + variable.name() + "]");
            rewrites.add(op -> product ->
            {
                StoredDataset d = product.datasets().get(di);
                List<StoredVariable> vars = new ArrayList<>(d.variables());
                vars.set(xi, (StoredVariable) op.apply(d.variables().get(xi)));
                List<StoredDataset> datasets = new ArrayList<>(product.datasets());
                datasets.set(di, withVariables(d, vars));
                return withDatasets(product, datasets);
            });
        }
        if (first == null)
        {
            throw new StaleEntry("dataset " + aDataset + " not in " + key);
        }
        return new Target(paths.get(0), paths, first, op ->
        {
            StoredProduct product = aProduct;
            for (Function<UnaryOperator<Object>, UnaryOperator<StoredProduct>> rewrite : rewrites)
            {
                product = rewrite.apply(op).apply(product);
            }
            return product;
        });
    }


    private static Target locateField(StoredProduct aProduct, Map<String, String> aWhere)
        throws StaleEntry
    {
        String key = aProduct.key();
        String name = aWhere.get("field");
        if (!aWhere.containsKey("class"))
        {
            int di = indexOf(aProduct.domains(), StoredDomain::name, aWhere.get("domain"));
            if (di < 0)
            {
                throw new StaleEntry("domain " + aWhere.get("domain") + " not in " + key);
            }
            StoredDomain domain = aProduct.domains().get(di);
            int fi = indexOf(domain.fields(), StoredField::name, name);
            if (fi < 0)
            {
                throw new StaleEntry(
                        "field " + name + " not in domain " + domain.name() + " of " + key);
            }
            StoredField field = domain.fields().get(fi);
            String path = key + "/domains[" + domain.name() + "]/fields[" + field.name() + "]";
            return new Target(path, field, op ->
            {
                List<StoredField> fields = new ArrayList<>(domain.fields());
                fields.set(fi, (StoredField) op.apply(field));
                List<StoredDomain> domains = new ArrayList<>(aProduct.domains());
                domains.set(di, new StoredDomain(domain.name(), domain.label(), domain.ordinal(),
                        domain.description(), fields));
                return withDomains(aProduct, domains);
            });
        }
        int ci = indexOfClass(aProduct, aWhere.get("class"));
        if (ci < 0)
        {
            throw new StaleEntry("class " + aWhere.get("class") + " not in " + key);
        }
        StoredClass clazz = aProduct.classes().get(ci);
        String classPath = key + "/classes[" + clazz.name() + "]";
        if (aWhere.containsKey("domain"))
        {
            int di = indexOf(clazz.domains(), StoredDomain::name, aWhere.get("domain"));
            if (di < 0)
            {
                throw new StaleEntry("domain " + aWhere.get("domain") + " not in class "
                        + clazz.name() + " of " + key);
            }
            StoredDomain domain = clazz.domains().get(di);
            int fi = indexOf(domain.fields(), StoredField::name, name);
            if (fi < 0)
            {
                throw new StaleEntry(
                        "field " + name + " not in domain " + domain.name() + " of " + key);
            }
            StoredField field = domain.fields().get(fi);
            String path = classPath + "/domains[" + domain.name() + "]/fields[" + field.name()
                    + "]";
            return new Target(path, field, op ->
            {
                List<StoredField> fields = new ArrayList<>(domain.fields());
                fields.set(fi, (StoredField) op.apply(field));
                List<StoredDomain> domains = new ArrayList<>(clazz.domains());
                domains.set(di, new StoredDomain(domain.name(), domain.label(), domain.ordinal(),
                        domain.description(), fields));
                return withClass(aProduct, ci,
                        new StoredClass(clazz.name(), clazz.label(), clazz.ordinal(),
                                clazz.classVariables(), clazz.datasets(), clazz.description(),
                                domains, clazz.scenarios(), clazz.cdashModelFields()));
            });
        }
        if (aWhere.containsKey("scenario"))
        {
            int si = indexOf(clazz.scenarios(), StoredScenario::scenario, aWhere.get("scenario"));
            if (si < 0)
            {
                throw new StaleEntry("scenario " + aWhere.get("scenario") + " not in class "
                        + clazz.name() + " of " + key);
            }
            StoredScenario scenario = clazz.scenarios().get(si);
            int fi = indexOf(scenario.fields(), StoredField::name, name);
            if (fi < 0)
            {
                throw new StaleEntry(
                        "field " + name + " not in scenario " + scenario.scenario() + " of " + key);
            }
            StoredField field = scenario.fields().get(fi);
            String path = classPath + "/scenarios[" + scenario.scenario() + "]/fields["
                    + field.name() + "]";
            return new Target(path, field, op ->
            {
                List<StoredField> fields = new ArrayList<>(scenario.fields());
                fields.set(fi, (StoredField) op.apply(field));
                List<StoredScenario> scenarios = new ArrayList<>(clazz.scenarios());
                scenarios.set(si, new StoredScenario(scenario.scenario(), scenario.domain(),
                        scenario.domainName(), scenario.ordinal(), fields));
                return withClass(aProduct, ci,
                        new StoredClass(clazz.name(), clazz.label(), clazz.ordinal(),
                                clazz.classVariables(), clazz.datasets(), clazz.description(),
                                clazz.domains(), scenarios, clazz.cdashModelFields()));
            });
        }
        int fi = indexOf(clazz.cdashModelFields(), StoredField::name, name);
        if (fi < 0)
        {
            throw new StaleEntry("field " + name + " not in class " + clazz.name() + " of " + key);
        }
        StoredField field = clazz.cdashModelFields().get(fi);
        String path = classPath + "/cdashModelFields[" + field.name() + "]";
        return new Target(path, field, op ->
        {
            List<StoredField> fields = new ArrayList<>(clazz.cdashModelFields());
            fields.set(fi, (StoredField) op.apply(field));
            return withClass(aProduct, ci,
                    new StoredClass(clazz.name(), clazz.label(), clazz.ordinal(),
                            clazz.classVariables(), clazz.datasets(), clazz.description(),
                            clazz.domains(), clazz.scenarios(), fields));
        });
    }

    // ------------------------------------------------------------------ attributes


    /** The named attribute of a variable, field, set or structure; {@code null} when absent. */
    static @Nullable Object attributeOf(@Nullable Object aTarget, String aAttribute)
    {
        if (aTarget instanceof StoredVariable v)
        {
            return switch (aAttribute)
            {
            case "name" -> v.name();
            case "label" -> v.label();
            case "ordinal" -> v.ordinal();
            case "core" -> v.core();
            case "role" -> v.role();
            case "simpleDatatype" -> v.simpleDatatype();
            case "description" -> v.description();
            case "describedValueDomain" -> v.describedValueDomain();
            case "roleDescription" -> v.roleDescription();
            case "definition" -> v.definition();
            case "notes" -> v.notes();
            case "examples" -> v.examples();
            case "usageRestrictions" -> v.usageRestrictions();
            case "variableCcode" -> v.variableCcode();
            case "codelistIds" -> v.codelistIds();
            case "codelistSubmissionValues" -> v.codelistSubmissionValues();
            default -> throw new IllegalArgumentException(
                    "not a variable attribute: " + aAttribute);
            };
        }
        if (aTarget instanceof StoredField f)
        {
            return switch (aAttribute)
            {
            case "name" -> f.name();
            case "label" -> f.label();
            case "ordinal" -> f.ordinal();
            case "core" -> f.core();
            case "definition" -> f.definition();
            case "simpleDatatype" -> f.simpleDatatype();
            case "completionInstructions" -> f.completionInstructions();
            case "implementationNotes" -> f.implementationNotes();
            case "mappingInstructions" -> f.mappingInstructions();
            case "prompt" -> f.prompt();
            case "questionText" -> f.questionText();
            case "codelistIds" -> f.codelistIds();
            default -> throw new IllegalArgumentException("not a field attribute: " + aAttribute);
            };
        }
        if (aTarget instanceof StoredVariableSet s)
        {
            return switch (aAttribute)
            {
            case "name" -> s.name();
            case "label" -> s.label();
            case "ordinal" -> s.ordinal();
            case "description" -> s.description();
            default -> throw new IllegalArgumentException("not a set attribute: " + aAttribute);
            };
        }
        if (aTarget instanceof StoredDataStructure d)
        {
            return switch (aAttribute)
            {
            case "label" -> d.label();
            case "description" -> d.description();
            default -> throw new IllegalArgumentException(
                    "not a structure attribute: " + aAttribute);
            };
        }
        throw new IllegalArgumentException("no attributes on " + aTarget);
    }


    @SuppressWarnings("unchecked")
    private static Object withAttribute(Object aTarget, String aAttribute, @Nullable Object aValue)
    {
        String s = aValue instanceof String str ? str : null;
        List<String> l = aValue instanceof List<?> list ? (List<String>) list : null;
        if (aTarget instanceof StoredVariable v)
        {
            return withVariableAttribute(v, aAttribute, s, l);
        }
        if (aTarget instanceof StoredField f)
        {
            return withFieldAttribute(f, aAttribute, s, l);
        }
        if (aTarget instanceof StoredVariableSet set)
        {
            return switch (aAttribute)
            {
            case "name" -> new StoredVariableSet(s, set.label(), set.ordinal(), set.variables(),
                    set.description());
            case "label" -> new StoredVariableSet(set.name(), s, set.ordinal(), set.variables(),
                    set.description());
            case "ordinal" -> new StoredVariableSet(set.name(), set.label(), s, set.variables(),
                    set.description());
            case "description" -> new StoredVariableSet(set.name(), set.label(), set.ordinal(),
                    set.variables(), s);
            default -> throw new IllegalArgumentException("not a set attribute: " + aAttribute);
            };
        }
        if (aTarget instanceof StoredDataStructure d)
        {
            return switch (aAttribute)
            {
            case "label" -> new StoredDataStructure(d.name(), s, d.ordinal(), d.className(),
                    d.subClass(), d.variableSets(), d.description());
            case "description" -> new StoredDataStructure(d.name(), d.label(), d.ordinal(),
                    d.className(), d.subClass(), d.variableSets(), s);
            default -> throw new IllegalArgumentException(
                    "not a structure attribute: " + aAttribute);
            };
        }
        throw new IllegalArgumentException("no attributes on " + aTarget);
    }


    /**
     * The variable with one attribute replaced — through the record's canonical constructor, not
     * the Lombok builder, because a builder type in a signature is invisible to the javadoc gate.
     */
    private static StoredVariable withVariableAttribute(StoredVariable v, String aAttribute,
            @Nullable String s, @Nullable List<String> l)
    {
        String name = v.name();
        String label = v.label();
        String ordinal = v.ordinal();
        String core = v.core();
        String role = v.role();
        String simpleDatatype = v.simpleDatatype();
        String description = v.description();
        String describedValueDomain = v.describedValueDomain();
        List<String> codelistSubmissionValues = v.codelistSubmissionValues();
        String roleDescription = v.roleDescription();
        String definition = v.definition();
        String notes = v.notes();
        String examples = v.examples();
        String usageRestrictions = v.usageRestrictions();
        String variableCcode = v.variableCcode();
        List<String> codelistIds = v.codelistIds();
        switch (aAttribute)
        {
        case "name" -> name = s;
        case "label" -> label = s;
        case "ordinal" -> ordinal = s;
        case "core" -> core = s;
        case "role" -> role = s;
        case "simpleDatatype" -> simpleDatatype = s;
        case "description" -> description = s;
        case "describedValueDomain" -> describedValueDomain = s;
        case "roleDescription" -> roleDescription = s;
        case "definition" -> definition = s;
        case "notes" -> notes = s;
        case "examples" -> examples = s;
        case "usageRestrictions" -> usageRestrictions = s;
        case "variableCcode" -> variableCcode = s;
        case "codelistIds" -> codelistIds = l;
        case "codelistSubmissionValues" -> codelistSubmissionValues = l;
        default -> throw new IllegalArgumentException("not a variable attribute: " + aAttribute);
        }
        return new StoredVariable(name, label, ordinal, core, role, simpleDatatype, description,
                v.valueList(), describedValueDomain, codelistSubmissionValues, roleDescription,
                definition, notes, examples, usageRestrictions, variableCcode, codelistIds);
    }


    private static StoredField withFieldAttribute(StoredField f, String aAttribute,
            @Nullable String s, @Nullable List<String> l)
    {
        String name = f.name();
        String label = f.label();
        String ordinal = f.ordinal();
        String core = f.core();
        String definition = f.definition();
        String simpleDatatype = f.simpleDatatype();
        String completionInstructions = f.completionInstructions();
        String implementationNotes = f.implementationNotes();
        String mappingInstructions = f.mappingInstructions();
        String prompt = f.prompt();
        String questionText = f.questionText();
        List<String> codelistIds = f.codelistIds();
        switch (aAttribute)
        {
        case "name" -> name = s;
        case "label" -> label = s;
        case "ordinal" -> ordinal = s;
        case "core" -> core = s;
        case "definition" -> definition = s;
        case "simpleDatatype" -> simpleDatatype = s;
        case "completionInstructions" -> completionInstructions = s;
        case "implementationNotes" -> implementationNotes = s;
        case "mappingInstructions" -> mappingInstructions = s;
        case "prompt" -> prompt = s;
        case "questionText" -> questionText = s;
        case "codelistIds" -> codelistIds = l;
        default -> throw new IllegalArgumentException("not a field attribute: " + aAttribute);
        }
        return new StoredField(name, label, ordinal, core, definition, simpleDatatype,
                f.codelistSubmissionValues(), completionInstructions, implementationNotes,
                mappingInstructions, prompt, questionText, f.domainSpecific(), codelistIds);
    }

    // ------------------------------------------------------------------ record copies


    private static StoredProduct withClasses(StoredProduct p, List<StoredClass> aClasses)
    {
        return new StoredProduct(p.key(), p.name(), p.label(), p.version(), p.modelHref(),
                p.description(), p.effectiveDate(), p.registrationStatus(), p.source(), aClasses,
                p.datasets(), p.dataStructures(), p.domains());
    }


    private static StoredProduct withDatasets(StoredProduct p, List<StoredDataset> aDatasets)
    {
        return new StoredProduct(p.key(), p.name(), p.label(), p.version(), p.modelHref(),
                p.description(), p.effectiveDate(), p.registrationStatus(), p.source(), p.classes(),
                aDatasets, p.dataStructures(), p.domains());
    }


    private static StoredProduct withStructures(StoredProduct p,
            List<StoredDataStructure> aStructures)
    {
        return new StoredProduct(p.key(), p.name(), p.label(), p.version(), p.modelHref(),
                p.description(), p.effectiveDate(), p.registrationStatus(), p.source(), p.classes(),
                p.datasets(), aStructures, p.domains());
    }


    private static StoredProduct withDomains(StoredProduct p, List<StoredDomain> aDomains)
    {
        return new StoredProduct(p.key(), p.name(), p.label(), p.version(), p.modelHref(),
                p.description(), p.effectiveDate(), p.registrationStatus(), p.source(), p.classes(),
                p.datasets(), p.dataStructures(), aDomains);
    }


    private static StoredProduct withClass(StoredProduct aProduct, int aIndex, StoredClass aClass)
    {
        List<StoredClass> classes = new ArrayList<>(aProduct.classes());
        classes.set(aIndex, aClass);
        return withClasses(aProduct, classes);
    }


    private static StoredProduct withStructure(StoredProduct aProduct, int aIndex,
            StoredDataStructure aStructure)
    {
        List<StoredDataStructure> structures = new ArrayList<>(aProduct.dataStructures());
        structures.set(aIndex, aStructure);
        return withStructures(aProduct, structures);
    }


    private static StoredClass withClassVariables(StoredClass c, List<StoredVariable> aVariables)
    {
        return new StoredClass(c.name(), c.label(), c.ordinal(), aVariables, c.datasets(),
                c.description(), c.domains(), c.scenarios(), c.cdashModelFields());
    }


    private static StoredDataset withVariables(StoredDataset d, List<StoredVariable> aVariables)
    {
        return new StoredDataset(d.name(), d.label(), d.ordinal(), d.datasetStructure(), aVariables,
                d.description(), d.status());
    }


    private static StoredDataStructure withSets(StoredDataStructure d,
            List<StoredVariableSet> aSets)
    {
        return new StoredDataStructure(d.name(), d.label(), d.ordinal(), d.className(),
                d.subClass(), aSets, d.description());
    }

    // ------------------------------------------------------------------ small helpers


    private static int indexOfClass(StoredProduct aProduct, @Nullable String aName)
    {
        return indexOf(aProduct.classes(), StoredClass::name, aName);
    }


    private static <T> int indexOf(List<T> aList, Function<T, @Nullable String> aName,
            @Nullable String aWanted)
    {
        if (aWanted == null)
        {
            return -1;
        }
        for (int i = 0; i < aList.size(); i++)
        {
            if (aWanted.equals(aName.apply(aList.get(i))))
            {
                return i;
            }
        }
        return -1;
    }


    private static int ordinalOf(String aOrdinal)
    {
        try
        {
            return aOrdinal.isEmpty() ? Integer.MAX_VALUE : Integer.parseInt(aOrdinal);
        }
        catch (NumberFormatException _)
        {
            return Integer.MAX_VALUE;
        }
    }


    private static @Nullable String text(JsonNode aNode, String aField)
    {
        JsonNode value = aNode.get(aField);
        return value == null || value.isNull() ? null : value.asText();
    }


    private static @Nullable List<String> stringList(JsonNode aNode)
    {
        if (aNode == null || aNode.isNull() || aNode.isMissingNode() || !aNode.isArray())
        {
            return null;
        }
        List<String> out = new ArrayList<>();
        aNode.forEach(n -> out.add(n.asText()));
        return out;
    }


    /** A JSON scalar or string array as the attribute value type ({@code null} for null). */
    private static @Nullable Object fromJson(JsonNode aNode)
    {
        if (aNode == null || aNode.isNull() || aNode.isMissingNode())
        {
            return null;
        }
        if (aNode.isArray())
        {
            return stringList(aNode);
        }
        return aNode.asText();
    }


    private static String describe(@Nullable Object aValue)
    {
        return aValue == null ? "<absent>" : "'" + aValue + "'";
    }

    /** This build's register digest, computed once on first use (a holder, as the supplements'). */
    private static final class Shipped
    {

        static final String DIGEST = DIGEST_PREFIX + load().digest();
    }
}
