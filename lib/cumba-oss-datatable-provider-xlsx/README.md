# cumba-oss-datatable-provider-xlsx

Read-only Excel provider for the Cumba OSS data-table SPI, built on
[excel-streaming-reader](https://github.com/pjfanning/excel-streaming-reader)
and Apache POI.

## Maven coordinates

```xml
<dependency>
    <groupId>net.cumba</groupId>
    <artifactId>cumba-oss-datatable-provider-xlsx</artifactId>
    <version>${revision}</version>
</dependency>
```

## Java packages

- `net.cumba.datatable.provider.xlsx.*`
- `net.cumba.datatable.provider.xlsx.library.*`

## SPI registrations

- `IProviderSupplier` → `net.cumba.datatable.provider.xlsx.ExcelProviderSupplier`.
- `ILibrarySupplier` → `net.cumba.datatable.provider.xlsx.library.ExcelLibrarySupplier`,
  so a workbook is browsable as a library of sheets.

## Dependencies

| Module | Scope | Why |
|---|---|---|
| `cumba-oss-datatable` | compile | the provider SPI contract |
| `cumba-oss-datatable-impl` | compile | cached column / table implementations |
| `com.github.pjfanning:excel-streaming-reader` | compile | streaming XLSX reading (wraps Apache POI) |
| `org.projectlombok:lombok` | provided | `@CustomLog` |
| `org.jspecify:jspecify` | compile | nullability annotations (NullAway) |

## Notes

- No exporter is included.
- **Missing values** (owner ruling CX-D48, 2026-11-10): in a numeric or date
  column the error cell `#N/A` and the text `NA` read as `MissingValue.MIS`;
  every other error cell reads `MIS_ERROR`. For type inference an error cell,
  blank text (`""`, spaces only, a formula whose cached result is `""`) and
  the text `NA` are no evidence; `.` is text. In a text column an error cell
  shows its code.
- **NaN and the infinities** (owner rulings IF-D4 / IF-D6, 2026-11-15): Excel
  has no infinity and no NaN, so a sheet holds one only as a text cell: in a
  numeric column the text `NaN`, `Inf`, `-Inf`, `+Inf`, `Infinity`,
  `+Infinity` or `-Infinity` (any case; pandas writes `inf`) reads as
  `MissingValue.NAN`, `POS_INF` or `NEG_INF`. For type inference such a text
  cell is **numeric evidence** (owner, 2026-11-22; the CSV rule for an
  unquoted token — a sheet has no quoting, so every text cell holding exactly
  a token counts): a column of nothing but tokens and blanks types `DOUBLE`,
  so an all-NaN column written as text `NaN` cells reopens as a numeric
  column of `NAN`. It is the only text that counts — a numeric-looking text
  such as `0001` still types its column `STRING`. The cost taken: a character
  column whose whole sample is token text types `DOUBLE`. A number that
  merely overflows a double (a stored `1E+400`, the text `1e400`) is no
  infinity and stays `MIS_ERROR`.
- **Number formats** (`PLAN-xlsx-format-catalog`): a numeric column whose
  sampled data cells all carry the same Excel number format gets the SAS
  display format `ExcelFormatMapping` maps it to, and its values are converted
  to the ones that format expects: `0.00` → `32.2`, `#,##0.00` → `COMMA32.2`
  and `0%` / `0.00%` → `PERCENTN32.` / `PERCENTN32.2` (the number: 25% is
  0.25), `0%;(0%)` / `0.00%;(0.00%)` → `PERCENT8.` / `PERCENT10.2` (the
  width grows with the decimals, `PERCENT(8+d).d`),
  `$#,##0.00` and `$#,##0.00;$-#,##0.00` → `DOLLAR32.2`, `yyyy-mm-dd` → `E8601DA10.` and `dd.mm.yyyy` → `DDMMYYP10.` (SAS **days**,
  the time of day kept as the fraction), `hh:mm:ss` → `TOD8.` and
  `[h]:mm:ss` → `TIME20.` (seconds, durations past 24 h kept),
  `yyyy-mm-dd\Thh:mm:ss` → `E8601DT19.` (SAS seconds). Excel's
  locale-rendered dates (built-in 14 / 22, `[$-F800]`, `[$-F400]`) map to the
  ISO family. The table holds exact equivalences only: a date column whose
  format is unmapped, or whose cells disagree, gets `E8601DT.` with SAS
  seconds; any other column gets no format and keeps its numbers (Excel's
  built-in currency codes 5 to 8 and zero-hiding codes are unmapped). One
  difference is waived by the owner's ruling of 2026-11-26: under the
  one-section `$#,##0.00` Excel writes `-$1.00` where SAS's `DOLLAR` writes
  `$-1.00`. No display format pads (CF-Q8), so a negative `PERCENT` shows
  `(25%)` as in Excel. The file's own format
  wins over a define's, and a define-filled date format never converts a
  General column. The sample decides, like the column types: an opened sheet
  samples `getGuessingRowCount()` rows (10 240 by default), the library tree
  only the first 50 (`ExcelLibraryProvider`, to keep a large workbook cheap to
  list). A column whose formats or date codes change after row 50 can therefore
  show another format, value kind or type in the tree than in the opened
  table; the tree is a best guess, the opened table decides.
- Streaming reader: a workbook is read sheet by sheet without loading the
  whole file into memory.

See the root [README](../../README.md) for project-wide context.
