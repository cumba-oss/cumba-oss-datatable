# cumba-oss-datatable-study

The shared CDISC study readers below the engine: what a loaded data set says about itself as
CDISC data. One implementation for the OSS conformance engine and its clients.

```xml
<dependency>
    <groupId>net.cumba</groupId>
    <artifactId>cumba-oss-datatable-study</artifactId>
</dependency>
```

Depends on `cumba-oss-datatable` (the API module) and `cumba-oss-cdisc-metadata-store` only — no
conformance engine.

| class (`net.cumba.datatable.study`) | what |
|---|---|
| `DomainOfHead` | the CDISC domain of a data set's head: the `DOMAIN` cell of row 0, else the caller's declared domain (never for a supplemental or relationship data set), else the split-name heuristic |
| `SplitDatasets` | the canonical unsplit name of a split data set |
| `TrialSummaryCt` | the CDISC CT versions a Trial Summary states |
| `HeadFactsOf` | the value facts of a head (domain, member name, column names) the store's standards API reads |
| `CdiscLibraryMetadataLibrary`, `MetadataKeys` | the datatable-typed view of the store's products and its metadata-key contract |

The api-model test glue (`ApiModelLibraries`) is published as this module's test-jar.
