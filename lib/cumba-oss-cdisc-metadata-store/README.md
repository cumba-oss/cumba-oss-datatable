# cumba-oss-cdisc-metadata-store

The unified CDISC metadata store: the one cache format every CDISC Library read of the OSS
conformance engine and its clients goes through. Engine-free; the engine (`cumba-oss-corej-core`)
and the clients read the store from here.

```xml
<dependency>
    <groupId>net.cumba</groupId>
    <artifactId>cumba-oss-cdisc-metadata-store</artifactId>
</dependency>
```

Depends on `cumba-oss-cdisc-library` and `cumba-oss-web-api` (repository `cumba-oss-commons`),
Jackson, Lombok, JSpecify, Pyrolite (`net.razorvine:pickle`, MIT License) and Apache Commons
Compress (Apache License 2.0). The two seed-input libraries are ordinary Maven dependencies.
Apache POI (`poi-ooxml`, Apache License 2.0) reads the user's CDISC codetable mapping files.
The shipped ISO 3166-1 alpha-3 list is data compiled from **Unicode CLDR** release 49 under the
**Unicode License v3** (`Unicode-3.0`): `LICENSE-Unicode-3.0-cldr.txt`, also inside the jar
(`metadata/store/`), and `src/main/resources/licenses.xml` (the About dialog row).

## Packages

| package | what |
|---|---|
| `net.cumba.cdisc.metadata.store` | the store model (`Stored*` records), the zip format (`ZipMetadataStore`, `MetadataStoreWriter`, `StoreFormat`, `Varint`), `MetadataProductKeys`, `MetadataProductCatalogue`, `CtSelection`, `CtStandardRef`, `BaseIgView`, `MetadataStoreLocation` (the engine run's location rule) |
| `net.cumba.cdisc.metadata.store.seed` | the seeders (`PickleStoreSeeder`, `WebApiStoreSeeder`, `SeedRun`), the store errata and supplements, `CdiscLibraryAccess` |
| `net.cumba.cdisc.metadata.store.seed.codetable` | the codetable folder reader (`CodetableFolderReader`, `CodetableSheetParser`, `CodetableHeaders`, `CodetableRoles`, `CodetableIds`) |
| `net.cumba.cdisc.metadata.store.pickle` | the pickle cache reader and its sources (local, HTTP archive) — a seed input only |
| `net.cumba.cdisc.metadata.store.standards` | the standards API of the store: value-keyed questions (model and IG variables per domain and class, labels, codelists, CT, products, keys) answered with their provenance (`StandardsMetadata`, `StandardsView`, `StoreCatalogue`, `CatalogueDataset`, `Answer`, `Provenance`), and the value-keyed vocabulary (`DatasetClassLadder`, `DomainClassMap`, the ADaM structure and subclass detectors, `AdamStructures`, `DeclaredAdamProducts`, `UsageRestrictions`, `ProductKeyResolver`, `LibraryTemplates`) |

**Download bounds of the HTTP archive source** (`HttpArchivePickleSource`, a seed input only) —
fixed constants, no property: the connection by 30 s, the ref advertisement's head by 60 s and the
archive's by 30 min, and **every read of either body by 60 s without a byte**
(`HttpArchivePickleSource.BODY_STALL`). A body that keeps arriving is never cut; one that stalls
fails the seed with a `SocketTimeoutException` naming the URL (without its user info) and the bound
in milliseconds.

Resources: `metadata/store/*.json` (the field manifest, errata and supplements) and
`metadata/domain-class-map.json`. The shared store fixtures (`MetadataStoreFixtures`,
`CorruptStores`, `RealCorpusLocator`, `SeedFixtures`, `LoggerCapture`, the api-model projection)
are published as this module's test-jar; `SeedFixtures` also carries the test-jar seams to the
package-private errata register and the pickle-scoped Web API seeder the engine's real-corpus
tests use.

## Codetables (the optional `ct/codetables.json` part)

CDISC publishes its codetable mapping files (which test code is paired with which codelist terms)
outside the CDISC Library, so the store cannot fetch them: the user downloads them and points the
seed at the folder (`StoreSeedOptions.withCodetablesDir`). `CodetableFolderReader` reads every
`<ID>_Codetable_Mapping_<yyyy-MM-dd>.xlsx` / `.xls` of a known id (`CodetableIds.KNOWN`) and keeps
**identifiers only** — per edition and sheet the domain, the key variables, and per pairing the key
values, the codelist and term C-codes and submission values and the column's role
(`CodetableRoles`: RESULT / UNIT / UNCLASSIFIED, a closed roster keyed on the codelist submission
value; off the roster reads UNCLASSIFIED and is never answered). Every other file, a misfit sheet
or an off-roster codelist is a report line (`StoreSeedReport.codetableLines()`), never a warning.

`StoreCodetablesUpdate.update(store, target, folder, dryRun)` rebuilds only this part of an existing
store from a folder: no source is read, every other entry is copied byte for byte, the manifest's
part hashes are recomputed and its `store-codetables` line replaced (inserted before the errata line
in a store that has none). The folder is read first, a store of another format version is refused,
and a folder yielding zero editions over a store whose part holds editions (or a part a newer reader
wrote) is refused with nothing written.

The part is additive: the store format stays 5. A store without the part reads `NOT_SEEDED`; a
part written by an older reader revision reads `OUTDATED`; a reader that predates the part verifies
its declared hash and ignores it. Without a folder a re-seed carries the existing part forward;
`refresh` drops it. The `store-codetables` provenance line records the part's sha256, its editions
and the reader revision. Tests run on synthetic workbooks generated in the test; a test over the
real CDISC files runs in internal builds only (it is not part of this repository).

## Reference lists (the optional `ref/reference-lists.json` part)

Code lists of external standards the store ships beside the CDISC content
(PLAN-feature-store-iso3166-countries; exception E17 of `cdisc-library-access.md`). Today one list,
`ISO3166-1-ALPHA3`: the 249 ISO 3166-1 alpha-3 code elements, **codes only** (no names, no alpha-2,
no numeric), compiled from Unicode CLDR release 49 (`supplementalData.xml` `territoryCodes` ×
`validity/region.xml` `regular`, minus the eight ids ISO does not officially assign), pinned by both
files' sha256 in the resource `metadata/store/reference-lists.json`. No seed source is read for it
and nothing is downloaded at seed or validation time. `ShippedReferenceListsTest` re-runs the
derivation over verbatim copies of both files (`src/test/resources/cldr-49/`) and compares the JDK's
list; the corpus compares CDISC CT C66786 of the real store.

Every seed writes the part (`SeedRun`, both seeders) and a `store-reference-lists` provenance line
(`sha256:<resource> lists:<id@edition,…>`). The part is additive (format 5 unchanged) and carries a
`revision` (1): a store without it reads `NOT_SEEDED`; a newer revision is hash-verified but not
bound (`FROM_NEWER_READER`). The reader is an allowlist decoder; the code grammar is checked per
known list id, and a list id this build does not know is kept (and carried by a re-seed) but never
served. A re-seed over a newer build's part replaces it and says so
(`StoreSeedReport.referenceListLines()`). `StoreReferenceLists.isCurrent(store)` /
`writtenByNewerBuild(store)` tell a surface that opens an existing store whether to re-seed it.

## Tests that read the real pickle corpus

The seeder tests (`PickleStoreSeederTest`, `WebApiStoreSeederTest`, `StoreSeederConformanceTest`,
…) run over the synthetic fixtures (`SeedFixtures`) and need no corpus. Three tests read the REAL
CDISC pickle corpus: `PickleIgModelLinkGuardTest` (every SDTM-family IG in the corpus still links
its Model) and leg 5 of `StoreFieldManifestTest` (every key the corpus publishes is a stored field
or a recorded exclusion; without the corpus it walks only the synthetic fixtures) check the seed
input itself; `StoreSeederRealDataConformanceTest` (moved here from the engine in PACK N) pins the
seed over it - the two seeders byte-identical, the product and CT counts, the E14 supplement
applied, every field the format bumps admitted. Its byte-identity leg also needs the recorded web
cache at `/data/cdisc.metadata.library-cache` and skips, by name, without it. Point `CDISC_PICKLE_CACHE_DIR` (or `-Dcdisc.pickle.cache.dir`) at
one; the corpus is not part of this repository and has no location it can be assumed to occupy.
Without it they skip (`assumeTrue`). The real-corpus errata test (`StoreErrataRealCorpusTest`)
and the engine's reads of the real seed (`Dart12SupplementRealStoreTest`, …) live in
`cumba-oss-corej-core` (repository `cumba-oss-corej`).
