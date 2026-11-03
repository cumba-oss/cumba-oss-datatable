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
     *            configured one first; ADaM: the ADaM CT packages, likewise
     * @param sdtmCtPackages
     *            ADaM: the SDTM CT fallback packages the store holds; empty for SDTM / SEND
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
     * the ADaM view has no configured package and no loader.
     * </p>
     */
    public static Optional<Binding> bind(MetadataStore aStore, StandardsRequest aRequest)
    {
        return aRequest.family() == StandardsRequest.Family.SDTM ? bindSdtm(aStore, aRequest)
                : bindAdam(aStore, aRequest);
    }


    private static Optional<Binding> bindSdtm(MetadataStore store, StandardsRequest aRequest)
    {
        String igKey = MetadataProductKeys.standardsKey(aRequest.standard(), aRequest.version());
        return store.product(igKey).map(stored ->
        {
            StoredProduct ig = withBaseIgView(store, stored);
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
     * the base SENDIG's datasets it does not print ({@link BaseIgView}); every other product is
     * returned as stored. A base the store lacks is a WARNING and today's answer (the carried
     * domains stay on the model tier), never a failed run. This is the data side of the one
     * composition seam ({@code PLAN-bugfix-engine-define} SV): the Define-XML side
     * ({@code StoreLibraryProvider}) and the rule editor ({@code RuleInsight}) read
     * {@link BaseIgView#productOf}, which composes the same way; this method calls
     * {@link BaseIgView#compose} itself because it logs the {@link BaseIgView.Composition}'s added
     * datasets.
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
     * The IG's underlying model product, resolved from its {@code modelHref}
     * ({@code /mdr/<std>/<ver>} → store key {@code models/<std>/<ver>} — the same derivation as the
     * deleted {@code PickleProductSource.modelKeyFromIg} used). {@code null} when the IG names no
     * model or the store lacks it (the provider then falls through to the canonical SUPPQUAL list,
     * tier C).
     */
    private static @Nullable StoredProduct modelFor(MetadataStore store, StoredProduct aIgProduct)
    {
        String href = aIgProduct.modelHref();
        if (href == null)
        {
            return null;
        }
        String[] parts = href.split("/", -1);
        // /mdr/<standard>/<version> → parts = ["", "mdr", standard, version]
        if (parts.length < 4)
        {
            return null;
        }
        String standard = parts[2];
        String version = parts[3];
        if (version.startsWith(standard + "-"))
        {
            version = version.substring(standard.length() + 1);
        }
        return store.product("models/" + standard + "/" + version.replace('.', '-')).orElse(null);
    }
}
