# cumba-oss-datatable-testkit

Test helpers for the [`cumba-oss-datatable`](../cumba-oss-datatable) contract, published as
ordinary **main** code so consumers depend on a normal jar instead of a `test-jar`.

| Class | What it builds |
|---|---|
| `MockTable` | a real in-memory `IDataTable` from a fluent column spec: the production cell classes (`DataValueString` / `DataValueLong` / `DataValueDouble` / `DataValueMissing`), the real `DataTableMeta`, and the `IDataTable` / `IDataTableColumn` interface defaults for everything else — no Mockito. `MockTableBufferParityTest` (`cumba-oss-datatable-impl`) pins it against `ColumnCachedDataTable`, accessor by accessor |
| `TestMetadataFixtures` | in-memory `IMetadataLibrary` / `IDataTableMetadata` / `IColumnMetadata` / `ICodeList` fixtures |
| `LoggerCapture` | a capture of what production code logs through `System.Logger` (JUL-backed): `attach(name)` / `attachRoot()` in try-with-resources, then `records()` / `messages()` / `parametersOf(i)` / `indexOfMessageContaining(s)` |
| `SyntheticDataTable` | a fast, **real** `IDataTable` over plain arrays for harnesses that build thousands of small tables or one of millions of rows, where `MockTable`'s per-cell `IDataValue` objects are not wanted; typed columns, an empty / `null` cell reads as missing; implements `IDataTable` directly (the testkit depends on the API module only) |
| `IDataTableReadConcurrencyContract` | checks an `IDataTable` implementation against the interface's concurrent-reads contract (owner ruling 2026-10-12, §3.10): a warm arm (`check`) re-reads an already touched instance from several threads against a serial reference read, a cold arm (`checkCold`) hands every round a fresh instance so the first touch of every lazy structure happens under contention |

## Maven coordinates

```xml
<dependency>
    <groupId>net.cumba</groupId>
    <artifactId>cumba-oss-datatable-testkit</artifactId>
    <version>${revision}</version>
    <scope>test</scope>
</dependency>
```

## Java packages

- `net.cumba.datatable.testkit.*`

## Dependencies

| Module | Scope | Why |
|---|---|---|
| `cumba-oss-datatable` | compile | the `IDataTable` / `IMetadataLibrary` contracts the fixtures build against |
| `org.jspecify:jspecify` | compile | nullability annotations (NullAway) |

The testkit has **no Mockito dependency**: `MockTable` is a real table, and a consumer that mocks
something else declares its own Mockito.

## Why it exists

Both classes lived in `corej-core`'s **test** tree until 2026-09-01 and were reached across
the module boundary by a `<type>test-jar</type>` dependency. They name nothing from `cdisc-core` —
only `net.cumba.datatable.*`, jspecify and `java.*` — so they belong to datatable, and a
published datatable artifact must not carry `net.cumba.corej.core.*` packages: that is a permanent
split package against `cdisc-core`'s own test tree, unfixable once on Central. Hence
`net.cumba.datatable.testkit`. Decided during the internal `PLAN-corej-restructure` migration §4
(that plan lives in the internal monorepo, not this repo).

## ⚠ Two things to know before writing a fixture

- **`MockTable` indexes columns by KIND, not declaration order** — `col` → `colSasMissing` →
  `colLong` → `colDouble`. Declaring `col("S",…).colLong("L",…).colDouble("D",…).colSasMissing("M",…)`
  yields indices `S=0, M=1, L=2, D=3`. Pinned by
  `MockTableTest.mixedColumnKindsAreIndexedByKIND_notByDeclarationOrder`.
- **Every column must declare the same row count.** A ragged table is rejected by `build()`
  with an `IllegalStateException` naming the column (a real table would pad and serve
  `MIS_ERROR`; a fixture must not assert over data the test did not declare).

`colSasMissing` types its column from its data: all-numeric present values give a `LONG` column
answering boxed `Long`s, anything else gives a `STRING` column. Missing cells are
`MissingValue.MIS` rendering `"."` either way — that is what keeps fold-detection assertions
non-vacuous.

See the root [README](../../README.md) for project-wide context.
