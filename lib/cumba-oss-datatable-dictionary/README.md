# cumba-oss-datatable-dictionary

The external-dictionary code the OSS conformance engine reads and seeds its dictionary store with
(MedDRA, WHODrug, LOINC, UNII, SNOMED CT, MED-RT, the SEND neoplasm classes, the HGNC gene symbols), shared by the engine
(`cumba-oss-corej-core`) and its command-line client (`cumba-oss-corej-cli`, `--install-dictionaries`).

```xml
<dependency>
    <groupId>net.cumba</groupId>
    <artifactId>cumba-oss-datatable-dictionary</artifactId>
</dependency>
```

Depends on Jackson (`jackson-core`, `jackson-databind`) and JSpecify only.

## Packages

| package | what |
|---|---|
| `net.cumba.datatable.dictionary.house` | `ValueMapDictionary` — the immutable model of one house-format dictionary file (house formats 1 to 3) in three load profiles (`ENGINE`, everything the rule functions read — every section but `decodes`; `FORMAT`, the streamed subset a format reader needs; `FULL`, the union); `LevelScopedHierarchy`; `HouseDictionaryReader` (streaming); `DictionaryFileCache` (process-wide, size + mtime revalidated, LRU 16; an entry serves only a profile its own serves, a cross-profile miss parses `FULL`); `RuntimeDictionaryProvider` and `DictionaryStore` (the engine's provider and store binder); `HouseFormatValidator`; `DictionaryStoreReader`, `DictionaryVersions`, `DictionaryTypes`, `DictionaryLevels` |
| `net.cumba.datatable.dictionary.convert` | the eight converters (the seven above and `HgncConverter`), `DictionaryInstaller`, `InstallReport`, the sources (`LocalDictionarySource`, `HttpDictionarySource`), `RawDictionaryFiles`, `DictionaryLicences` (+ `/dictionary-licences/`), `DictionaryDirectoryResolver` |

Both packages are byte-identical with `cumba-datatable-dictionary`'s (guarded by the internal
`check_oss_identity.py`, PINNED set `datatable-dictionary`). That module's third package, `format`
(dictionary-backed formats for a data table's format catalog), is not carried here: this repository
has no format catalog.

## Download bounds

`HttpDictionarySource` bounds a download by fixed constants, no property: the connection by 30 s,
the answer's head by 30 min, and **every read of the body by 60 s without a byte**
(`HttpDictionarySource.BODY_STALL`, also over the 512-byte format sniff). A body that keeps
arriving is never cut; one that stalls fails that dictionary's acquisition with a
`SocketTimeoutException` naming the URL (without its user info) and the bound in milliseconds.

## House format 3

The installer writes `"house_format": 3` for every type. Format 2 added the `decodes` section
(level → code → decode), which gives the code levels of MedDRA (`LLTCD` … `SOCCD`) and WHODrug
(`ATCCD`, and the drug codes of the new `DRUGCD` level) their names; it lies outside `pairs` and
`attributes`, so the pair lookups of the rule functions cannot see it. A reader of house format 1
ignores the field and the section. Format 3 adds MedDRA's `LLT` / `LLTCD` levels to
`hierarchy_by_level`, each LLT under its one PT — and the hierarchy rules read them, so **a MedDRA
file below format 3 runs no LLT check**: a rule reading `--LLT` / `--LLTCD` is SKIPPED with *"its
house file was installed before house format 3 — re-install the MedDRA dictionary"*
(`RuntimeDictionaryProvider.hierarchyGapDetail`). Re-install it **without** `--skip-installed` — a
skip of such a file says so (*"house format 2: no LLT checks; re-install without
--skip-installed"*).

Installer behaviour (`convert.DictionaryInstaller`):

- The header is written **first** — `type`, `version`, `source`, `retrieved`, `house_format` — so a
  header read stops after those five fields.
- A `decodes` entry is **not content**: a file holding only `decodes` is treated as not loaded and
  its rules SKIP.
- Each house file is written to `<name>.tmp` and moved into place atomically; a failed write leaves
  the previous file intact.
- `DictionaryInstaller.Selection`: `KEEP` (default) leaves an existing `selected-versions.json`
  entry alone, `NEW_VERSION` rebinds only to a version not yet in the store, `ALWAYS` rebinds also
  to one already installed (the CLI's `--set-default`). The first install of a type always binds.
- An install may name the version it expects; the installer refuses, writing nothing, when its own
  version read of the distribution disagrees.
- A local distribution's files are digested as they are read; `SOURCES.md` records their SHA-256.
