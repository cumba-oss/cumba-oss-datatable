package net.cumba.cdisc.metadata.store.standards;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import lombok.CustomLog;
import net.cumba.cdisc.metadata.store.BaseIgView;
import net.cumba.cdisc.metadata.store.MetadataProductKeys;
import net.cumba.cdisc.metadata.store.MetadataStore;
import net.cumba.cdisc.metadata.store.Presence;
import net.cumba.cdisc.metadata.store.StoredCtPackage;
import net.cumba.cdisc.metadata.store.StoredProduct;
import org.jspecify.annotations.Nullable;

/**
 * Binds the metadata store to one standard and the run's declarations ({@link StandardsRequest}):
 * the IG product read through its base-IG view, its SDTM model, the declared ADaM products in
 * first-match-wins order, the CT packages. The store-reading half of the engine's
 * {@code StoreMetadataProviderFactory}, moved with its dispositions and log lines
 * (PLAN-metadata-store-split P4, MS-Q6).
 */
@CustomLog
public final class StandardsMetadata
{

    /**
     * The products and packages a request bound: the view, and what a datatable-typed library view
     * of the same products is built from.
     *
     * @param view
     *            the standards view over the bound products
     * @param ctPackages
     *            SDTM / SEND: every requested CT package (a missing one substituted empty), the
     *            configured one first; ADaM: the ADaM CT packages, likewise; CDASH: the
     *            {@code cdashct} packages, likewise
     * @param sdtmCtPackages
     *            ADaM: the SDTM CT fallback packages the store holds; CDASH: the {@code sdtmct}
     *            packages the store holds; empty for SDTM / SEND
     * @param publishedCtPackages
     *            the CT package ids the store records as published
     */
    public record Binding(StoreStandardsView view, List<StoredCtPackage> ctPackages,
            List<StoredCtPackage> sdtmCtPackages, List<String> publishedCtPackages)
    {

        public Binding
        {
            ctPackages = List.copyOf(ctPackages);
            sdtmCtPackages = List.copyOf(sdtmCtPackages);
            publishedCtPackages = List.copyOf(publishedCtPackages);
        }
    }

    private StandardsMetadata()
    {
    }


    /**
     * Binds {@code aStore} to {@code aRequest}.
     *
     * <p>
     * Empty: the store serves no product for the request — for SDTM / SEND no IG product, for ADaM
     * a declared product the store lacks (logged at INFO: the run degrades and the
     * library-dependent rules SKIP). The caller stays silent. A store that cannot be read throws an
     * {@code UncheckedIOException} from its reads.
     * </p>
     *
     * <p>
     * SDTM / SEND: a requested-but-absent CT package is substituted empty (logged at WARNING); no
     * package requested keeps a single anonymous empty package. ADaM: the ADaM CT likewise; the
     * SDTM fallback drops a package the store lacks (it was optional). The SDTM / SEND view's
     * configured package is the precedence head, the others reachable through the store's loader;
     * the ADaM view has no configured package and no loader. CDASH: the view is a CDASH-mode
     * {@link StoreStandardsView} ({@link StoreStandardsView#cdash}); its CT lists keep ADaM's
     * dispositions ({@code cdashct} as the ADaM CT, {@code sdtmct} as the SDTM fallback), and its
     * configured package is the merged precedence head — {@code cdashct} first — with the store's
     * loader for the others.
     * </p>
     *
     * <p>
     * ⚠ SDTM / SEND binds <b>only an SDTM-family key</b> ({@code PLAN-corej-engine-cdash-metadata}
     * C-3b): a {@code standards/<std>/<ver>} key for which {@link MetadataProductKeys#sdtmLoaderOf}
     * answers {@code null} — a CDASH IG, a TIG CDASH or ADaM leg, a model — binds nothing, so the
     * store never serves such a product as if it were an SDTM IG (probe 9907-ref fired through that
     * route). Which key counts as SDTM-family is the loader's one answer, so the loader and the
     * bind cannot drift. Its twin: CDASH binds <b>only a CDASH-family key</b>
     * ({@link MetadataProductKeys#isCdashFamily}), so no other family's product is served in the
     * CDASH slot.
     * </p>
     *
     * <p>
     * A TIG leg binds through its own family's binding, from its own product
     * {@code standards/tig/<v>/<leg>} with the leg-qualified version {@code <v>/<leg>}
     * ({@code PLAN-engine-tig-standard-runs} TX-D4 / TX-D5): the SDTM and SEND legs as SDTM-family
     * products (the SEND leg exactly as a SENDIG, with no base-IG composition — it is its own
     * product), the CDASH leg in the CDASH mode, the ADaM leg as a declared or fallback ADaM
     * product. No leg is ever served as SDTMIG, SENDIG, CDASHIG or ADaMIG.
     * </p>
     */
    public static Optional<Binding> bind(MetadataStore aStore, StandardsRequest aRequest)
    {
        return switch (aRequest.family())
        {
        case SDTM -> bindSdtm(aStore, aRequest);
        case ADAM -> bindAdam(aStore, aRequest);
        case CDASH -> bindCdash(aStore, aRequest);
        };
    }


    private static Optional<Binding> bindSdtm(MetadataStore store, StandardsRequest aRequest)
    {
        String igKey = MetadataProductKeys.standardsKey(aRequest.standard(), aRequest.version());
        if (MetadataProductKeys.sdtmLoaderOf(igKey) == null)
        {
            // C-3b: not an SDTM-family product — never bound as one (a CDASH IG, the TIG CDASH
            // or ADaM leg); the caller sees the unserved product, as for a key the store lacks
            LOGGER.log(System.Logger.Level.DEBUG,
                    "{0} is not an SDTM-family product key; the SDTM binding refuses it", igKey);
            return Optional.empty();
        }
        return store.product(igKey).map(stored ->
        {
            StoredProduct ig = withAssociatedPersonsIg(store, withBaseIgView(store, stored));
            StoredProduct model = modelFor(store, ig);
            List<StoredCtPackage> packages = new ArrayList<>();
            for (String id : aRequest.ctPackageIds())
            {
                // A requested-but-absent package is substituted empty — the pickle path's
                // disposition, kept identical on purpose.
                packages.add(ctPackageOrEmpty(store, id));
            }
            if (packages.isEmpty())
            {
                // No CT selected: keep the pre-merge shape — a single anonymous empty package, so
                // codelist reads degrade to empty exactly as before.
                packages.add(new StoredCtPackage(null, List.of()));
            }
            // The configured package (the codelist-attribute multi-version anchor) is the
            // precedence head; further packages remain reachable via the loader.
            StoredCtPackage head = packages.get(0);
            StoreStandardsView view = new StoreStandardsView(aRequest.standard(),
                    aRequest.version(), ig, model, List.of(), head.id(), head,
                    id -> loadCtPackage(store, id));
            return new Binding(view, packages, List.of(), store.publishedCtPackages());
        });
    }


    private static Optional<Binding> bindAdam(MetadataStore store, StandardsRequest aRequest)
    {
        List<DeclaredAdamProduct> declared;
        try
        {
            declared = DeclaredAdamProducts.assemble(aRequest.standard(), aRequest.version(),
                    aRequest.declaredProducts(), key -> store.product(key).orElseThrow(
                            () -> new IOException("metadata store has no product for key " + key)));
        }
        catch (IOException e)
        {
            LOGGER.log(System.Logger.Level.INFO,
                    "Metadata store cannot serve the declared ADaM products ({0}); the run "
                            + "degrades and the library-dependent rules will SKIP.",
                    e.getMessage());
            return Optional.empty();
        }
        List<StoredCtPackage> adamPackages = new ArrayList<>();
        for (String id : aRequest.adamCtPackageIds())
        {
            adamPackages.add(ctPackageOrEmpty(store, id));
        }
        if (adamPackages.isEmpty())
        {
            // No ADaM CT selected: keep the pre-merge shape — a single anonymous empty package.
            adamPackages.add(new StoredCtPackage(null, List.of()));
        }
        // The SDTM fallback keeps its legacy disposition: a package the store lacks is dropped
        // (it was optional), never substituted by an empty one.
        List<StoredCtPackage> sdtmPackages = new ArrayList<>();
        for (String id : aRequest.sdtmCtPackageIds())
        {
            loadCtPackage(store, id).ifPresent(sdtmPackages::add);
        }
        StoreStandardsView view = new StoreStandardsView(aRequest.standard(), aRequest.version(),
                null, null, declared, null, null, null);
        return Optional
                .of(new Binding(view, adamPackages, sdtmPackages, store.publishedCtPackages()));
    }


    /**
     * {@code PLAN-corej-engine-cdash-metadata} CE-D3 / CE-D5 — a CDASH IG ({@code cdashig/<v>}) or
     * the TIG CDASH leg ({@code tig/<v>/cdash}, {@code PLAN-engine-tig-standard-runs} X-3) in the
     * CDASH mode of the view: never {@link #withBaseIgView} (a SEND composition) and never
     * {@link #modelFor} (its {@code modelHref} names the CDASH model, which would land where the
     * SDTM model is served). The {@code cdashct} list keeps the ADaM CT's disposition (a missing
     * package substituted empty, none kept as one anonymous empty package), the {@code sdtmct} list
     * the SDTM fallback's (a missing package dropped). The view's configured package is the
     * precedence head of {@code cdashct} then {@code sdtmct}; the others load through the store.
     */
    private static Optional<Binding> bindCdash(MetadataStore store, StandardsRequest aRequest)
    {
        String igKey = MetadataProductKeys.standardsKey(aRequest.standard(), aRequest.version());
        if (!MetadataProductKeys.isCdashFamily(igKey))
        {
            // the twin of bindSdtm's C-3b (E9 T2 review L5): a CDASH request naming another
            // family's product (an SDTM IG, a model, the TIG SDTM / SEND / ADaM leg) binds
            // nothing, so the store never serves such a product in the CDASH slot
            LOGGER.log(System.Logger.Level.DEBUG,
                    "{0} is not a CDASH-family product key; the CDASH binding refuses it", igKey);
            return Optional.empty();
        }
        return store.product(igKey).map(product ->
        {
            List<StoredCtPackage> cdashPackages = new ArrayList<>();
            for (String id : aRequest.ctPackageIds())
            {
                cdashPackages.add(ctPackageOrEmpty(store, id));
            }
            List<StoredCtPackage> sdtmPackages = new ArrayList<>();
            for (String id : aRequest.sdtmCtPackageIds())
            {
                loadCtPackage(store, id).ifPresent(sdtmPackages::add);
            }
            if (cdashPackages.isEmpty() && sdtmPackages.isEmpty())
            {
                // No CT selected: the pre-merge shape — a single anonymous empty package
                cdashPackages.add(new StoredCtPackage(null, List.of()));
            }
            StoredCtPackage head = !cdashPackages.isEmpty() ? cdashPackages.get(0)
                    : sdtmPackages.get(0);
            StoreStandardsView view = StoreStandardsView.cdash(aRequest.standard(),
                    aRequest.version(), product, head.id(), head, id -> loadCtPackage(store, id));
            return new Binding(view, cdashPackages, sdtmPackages, store.publishedCtPackages());
        });
    }


    /**
     * The total, malformed-safe CT loader handed to the provider: {@link Presence#PRESENT} loads,
     * everything else — including a malformed id from a data row — answers empty so the rule SKIPs
     * instead of the run aborting ({@link MetadataStore#ctPackage} throws on a malformed id by
     * contract; data-derived ids must not reach it unchecked).
     */
    private static Optional<StoredCtPackage> loadCtPackage(MetadataStore store, String aId)
    {
        return store.presence(aId) == Presence.PRESENT ? store.ctPackage(aId) : Optional.empty();
    }


    private static StoredCtPackage ctPackageOrEmpty(MetadataStore store, String aId)
    {
        return loadCtPackage(store, aId).orElseGet(() ->
        {
            LOGGER.log(System.Logger.Level.WARNING,
                    "Metadata store does not hold requested CT package {0}; substituting an "
                            + "empty package (legacy disposition, see the define plan §4.4 for "
                            + "the eventual abort).",
                    aId);
            return new StoredCtPackage(aId, List.of());
        });
    }


    /**
     * {@code PLAN-send-base-ig-view} ({@code LVC-F1} (b)) — a SENDIG-AR / SENDIG-DART product gets
     * the base SENDIG's datasets it does not print ({@link BaseIgView}; SENDIG-GENETOX 1.0 is in
     * its scope too, with nothing to add on today's store); every other product is returned as
     * stored. A base the store lacks is a WARNING and today's answer (the carried domains stay on
     * the model tier), never a failed run. This is the data side of the one composition seam
     * ({@code PLAN-bugfix-engine-define} SV): the Define-XML side ({@code StoreLibraryProvider})
     * and the rule editor ({@code RuleInsight}) read {@link BaseIgView#productOf}, which composes
     * the same way; this method calls {@link BaseIgView#compose} itself because it logs the
     * {@link BaseIgView.Composition}'s added datasets.
     */
    private static StoredProduct withBaseIgView(MetadataStore store, StoredProduct aIg)
    {
        String baseKey = BaseIgView.baseKeyFor(aIg.key());
        if (baseKey == null)
        {
            return aIg;
        }
        Optional<StoredProduct> base = store.product(baseKey);
        if (base.isEmpty())
        {
            LOGGER.log(System.Logger.Level.WARNING,
                    "Metadata store does not hold {1}, the base IG of {0}; the SENDIG domains {0} "
                            + "does not print are judged against the SDTM model only.",
                    aIg.key(), baseKey);
            return aIg;
        }
        BaseIgView.Composition view = BaseIgView.compose(aIg, base.get());
        LOGGER.log(System.Logger.Level.DEBUG,
                "Base-IG view: {0} reads {1} dataset(s) from {2}: {3}", aIg.key(),
                view.addedDatasets().size(), baseKey, view.addedDatasets());
        return view.product();
    }


    /**
     * {@code STORE-AP3} — an SDTMIG 3.2 / 3.3 / 3.4 product gets the datasets SDTMIG-AP 1.0 defines
     * and it does not print ({@code APDM}, {@code APRELSUB}; {@link BaseIgView}'s Associated
     * Persons composition); every other product is returned as given. The data side of the same
     * seam {@link BaseIgView#productOf} composes for the other readers. A store without the
     * Associated Persons IG answers today's product (logged at DEBUG: the {@code AP--} datasets
     * keep their parent's walk), never a failed run.
     */
    private static StoredProduct withAssociatedPersonsIg(MetadataStore store, StoredProduct aIg)
    {
        String apKey = BaseIgView.associatedPersonsKeyFor(aIg.key());
        if (apKey == null)
        {
            return aIg;
        }
        Optional<StoredProduct> ap = store.product(apKey);
        if (ap.isEmpty())
        {
            LOGGER.log(System.Logger.Level.DEBUG,
                    "Metadata store does not hold {1}; {0} reads no SDTMIG-AP dataset definition "
                            + "(APDM / APRELSUB keep their parent domain''s walk).",
                    aIg.key(), apKey);
            return aIg;
        }
        BaseIgView.Composition view = BaseIgView.composeAssociatedPersons(aIg, ap.get());
        LOGGER.log(System.Logger.Level.DEBUG,
                "Associated Persons view: {0} reads {1} dataset(s) from {2}: {3}", aIg.key(),
                view.addedDatasets().size(), apKey, view.addedDatasets());
        return view.product();
    }


    /**
     * The IG's underlying model product, resolved from its {@code modelHref} through the one
     * derivation of the link ({@link MetadataProductKeys#modelKeyOf}: {@code /mdr/<std>/<ver>} →
     * store key {@code models/<std>/<ver>}, the same derivation the deleted
     * {@code PickleProductSource.modelKeyFromIg} used). {@code null} when the IG names no model or
     * the store lacks it (the provider then falls through to the canonical SUPPQUAL list, tier C).
     */
    private static @Nullable StoredProduct modelFor(MetadataStore store, StoredProduct aIgProduct)
    {
        return MetadataProductKeys.modelKeyOf(aIgProduct.modelHref()).flatMap(store::product)
                .orElse(null);
    }
}
