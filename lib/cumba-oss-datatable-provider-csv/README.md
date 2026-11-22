# cumba-oss-datatable-provider-csv

Read-only CSV provider for the Cumba OSS data-table SPI. Built on
[univocity-parsers](https://github.com/uniVocity/univocity-parsers)
(declared as a transitive dependency).

## Maven coordinates

```xml
<dependency>
    <groupId>net.cumba</groupId>
    <artifactId>cumba-oss-datatable-provider-csv</artifactId>
    <version>${revision}</version>
</dependency>
```

## Java packages

- `net.cumba.datatable.provider.csv.*`

## SPI registrations

- `IProviderSupplier` → `net.cumba.datatable.provider.csv.CsvProviderSupplier`,
  via `META-INF/services/net.cumba.datatable.provider.IProviderSupplier`,
  picked up by `DataTableProviderFactory.getFactory()` at runtime.

## Dependencies

| Module | Scope | Why |
|---|---|---|
| `cumba-oss-datatable` | compile | the provider SPI contract |
| `cumba-oss-datatable-impl` | compile | `CachedDataTableColumn` (`ColumnCachedDataTable` is the contract's) |

## Notes

- **Missing values and quoting** (owner rulings K7 / K7b, 2026-09-30): an
  **unquoted** `.` cell is the SAS missing `MissingValue.MIS`, and an unquoted
  `._` / `.A`..`.Z` its own special missing (`MIS__`, `MIS_A`..`MIS_Z`), in
  every column type; such a cell is no type evidence. A **quoted** one is
  text. Lower-case `.a`, `.AB` or `..` are ordinary text.
- **`NA`** (owner ruling CX-D48 O4, 2026-11-10): an **unquoted** `NA`,
  exactly, reads as `MissingValue.MIS` in a `DOUBLE` column and is no type
  evidence, as R and pandas write a missing number; a quoted `"NA"` is text,
  and `na`, `N/A` and `NULL` are ordinary text. A quoted blank is text
  evidence in the type-guessing rows and `MIS_ERROR` past them in a `DOUBLE`
  column (O1).
- **Any quoted value is a string** (owner ruling K7c, 2026-09-30): a column
  holding a quoted cell anywhere in the type-guessing rows (`guessingRowCount`,
  default 10 240) -- a quoted number, or a quoted empty `""`, included -- is
  `STRING` and keeps every cell's text. Unquoted cells keep the usual
  inference. Past the scanned rows the types are fixed, so a quoted number in
  a column already typed `DOUBLE` is parsed as that number.
- **NaN and the infinities** (owner rulings IF-D4 / IF-D6, 2026-11-15): an
  **unquoted** NaN or infinity token — `NaN`, `Inf`, `-Inf`, `+Inf`,
  `Infinity`, `+Infinity`, `-Infinity`, in any case, as R (`Inf`, `NaN`) and
  pandas (`inf`, `nan`) write them — reads as `MissingValue.NAN`, `POS_INF` or
  `NEG_INF` in a `DOUBLE` column, and in the scanned rows it is **numeric
  evidence** (owner, 2026-11-22): a column of nothing but tokens and blanks
  types `DOUBLE`, so an all-NaN column written as `NaN` in every row reopens
  as a numeric column of `NAN`, not as the present text `"NaN"`. The cost
  taken: a character column whose whole scanned sample is unquoted tokens
  types `DOUBLE`. A quoted token is text: text evidence in the scanned rows
  and `MIS_ERROR` past them (owner, 2026-11-17: "quoted means text"). A
  literal that merely overflows a double (`1e400`) is no infinity and stays
  `MIS_ERROR`; a signed `+NaN` / `-NaN` is `NAN`.

See the root [README](../../README.md) for project-wide context.
