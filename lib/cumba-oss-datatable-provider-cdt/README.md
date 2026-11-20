# cumba-oss-datatable-provider-cdt

Reader for the `.cdt` (CDISC datatable text) format — the rule-test
corpus uses these as fixtures.

## Maven coordinates

```xml
<dependency>
    <groupId>net.cumba</groupId>
    <artifactId>cumba-oss-datatable-provider-cdt</artifactId>
    <version>${revision}</version>
</dependency>
```

## Java packages

- `net.cumba.datatable.provider.cdt.*`

## SPI registrations

- `IProviderSupplier` → `net.cumba.datatable.provider.cdt.CdtProviderSupplier`.
- `ILibrarySupplier` → `net.cumba.datatable.provider.cdt.library.CdtLibrarySupplier`.

Both are declared under `META-INF/services/` and picked up by
`DataTableProviderFactory` / `LibraryProviderFactory` at runtime.

## Dependencies

| Module | Scope | Why |
|---|---|---|
| `cumba-oss-datatable` | compile | provider SPI |
| `cumba-oss-datatable-impl` | compile | base classes / cached column infra |
| `cumba-oss-datatable-testkit` | test | `TestMetadataFixtures` (attached-metadata tests) |

## Attached metadata

A `.cdt` member read with attached metadata — a define opened as a library
over CDT members, a `.dblib` — is filled exactly as an XPT or SAS7BDAT member
is (the shared `DataTableMetaSupport`):

- The library's label and display format fill a **blank** one; the data set
  label alike. (This module's `DataTableMetaSupport` fills values only; it
  sets no "filled from the define" flags.)
- "Blank" is blank after the CDT's own defaults: an omitted `label=` *is*
  the name and is never filled, and so is an omitted `format=` on a `Date` /
  `Time` / `DateTime` column (its type's default, `DATE9.` / `TIME5.` /
  `DATETIME20.`, is the CDT's own); `label=""`, an omitted `format=` on a
  `Char` / `Num` column and an empty data set label are blank. A blank
  nothing fills stays as the file states it.
- What the CDT states wins (data set > define): a non-blank label or format,
  a stated `length=` (an omitted one takes the library's), and every
  `key=value`, `codelist=` and data set attribute — the library's entry under
  the same key is dropped, so an export never writes the define's value back.
  The library's other keys are added.
- The library's data set is found by the file's URI (without the fragment)
  before the data set name, as for XPT: a library data set whose URI is the
  file matches every data set of a multi-data-set file.
- Without a library, or for a data set whose column names repeat ignoring
  case, nothing is filled and the load is as without metadata.

## Notes

- No exporter: the module registers no `IExporterSupplier` (the OSS stack
  is read-only by design). `CdtWriter` — byte-identical with
  `cumba-datatable` (identity set `datatable-column-meta`) — serialises a
  table back to `.cdt` for the rule-test tooling (`cumba-oss-corej-ruletest`
  `CdtLoader`, `ScenarioCapture`).
- **NaN and the infinities** (owner rulings IF-D4 / IF-D6, 2026-11-15): a
  `Num` column — and only a `Num` column — holds `MissingValue.NAN`,
  `NEG_INF` and `POS_INF` as the unquoted tokens `NaN`, `-Inf` and `Inf`; the
  reader takes them in any case and also as `+Inf`, `Infinity`, `+Infinity`,
  `-Infinity`, and a signed `+NaN` as `NAN`. A literal that merely overflows a
  double (`1e400`) is `MIS_ERROR`. In a `Char` column the same text is text;
  `CdtWriter` writes a kind there as `.`, and in a `Date` / `Time` /
  `DateTime` column as `.` with one warning per column.
- The module's JaCoCo line and Pitest floors are set in its `pom.xml`.

See the root [README](../../README.md) for project-wide context.
