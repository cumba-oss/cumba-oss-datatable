# cumba-oss-datatable-impl

Concrete implementations on top of the `cumba-oss-datatable` contract:
the plain `IDataBuffer` family (int / long / double / Object), column
caching, sort / filter / merge views, the provider and library bases, and
the SPI factories. `AbstractDataTable`, `ColumnCachedDataTable`,
`OverlayDataTable`, `UnionDataTable` and `KeyMatchIndex` live in the
contract module, which the conformance engine compiles against alone.

## Maven coordinates

```xml
<dependency>
    <groupId>net.cumba</groupId>
    <artifactId>cumba-oss-datatable-impl</artifactId>
    <version>${revision}</version>
</dependency>
```

## Java packages

- `net.cumba.datatable.impl` (column caching, support classes) and its
  subpackages `databuffer`, `view` (sort / filter / merge views),
  `merge`, `index`, `library` (with the `.dblib` format), `metadata`,
  `provider` + `io` (provider bases and factories) and `support`

## SPI registrations

- `ILibrarySupplier` → `net.cumba.datatable.impl.library.dblib.DataBrowserLibrarySupplier`,
  via `META-INF/services/net.cumba.datatable.library.ILibrarySupplier` — makes
  the `.dblib` library format loadable through `LibraryProviderFactory`.

## Dependencies

| Module | Scope | Why |
|---|---|---|
| `cumba-oss-datatable` | compile | the contract this module implements |
| `cumba-oss-help` | compile | CDT helpers used in impl code |

## Notes

- Does **not** carry the compression / dictionary-coding buffers retired in v1
  (`DataBufferFactor`, `DataBufferFactorDouble`, `DataBufferXBit`,
  `DataBuffer0Bit`, `AdjustingDataBuffer`, `DataBufferFloat`,
  `DataBufferString`, `FactorView`, `UnmappedValueScanner`).
- Buffer factory (`DefaultDataBufferFactory`) returns:
  - `DataBufferDouble` for `DOUBLE` value columns (NaN = missing)
  - `DataBufferLong` for `LONG` value columns (`Long.MIN_VALUE` =
    missing)
  - `DataBufferInt` for small indexes (range-backed;
    `Integer.MIN_VALUE` = missing)
  - `DataBufferObject` for `STRING` / `OTHER` / `BOOLEAN`
  - `IDataBufferNumeric createForRange(long min, long max)` picks int
    vs long backing.
- **Per-module JaCoCo override**: `jacoco.line.coverage` is `0.70` (vs
  the project default of `0.80`) until focused tests are added on the
  new plain `DataBufferInt` / `Long` / `Double` / `Object` impls.

See the root [README](../../README.md) for project-wide context.
