# cumba-oss-datatable-provider-dsj

Dataset-JSON v1.1 (DSJ2) provider for the Cumba OSS data-table SPI. Reads
CDISC Dataset-JSON files into `IDataTable` instances using the
`cumba-oss-cdisc-dsj` Jackson model.

## Maven coordinates

```xml
<dependency>
    <groupId>net.cumba</groupId>
    <artifactId>cumba-oss-datatable-provider-dsj</artifactId>
    <version>${revision}</version>
</dependency>
```

## Java packages

- `net.cumba.datatable.provider.dsj.*`

## SPI registrations

- `IProviderSupplier` → `net.cumba.datatable.provider.dsj.DsjProviderSupplier`,
  via `META-INF/services/net.cumba.datatable.provider.IProviderSupplier`,
  picked up by `DataTableProviderFactory.getFactory()` at runtime.

## Dependencies

| Module | Scope | Why |
|---|---|---|
| `cumba-oss-datatable` | compile | provider SPI |
| `cumba-oss-datatable-impl` | compile | cached column infra |
| `cumba-oss-cdisc-dsj` | compile | Dataset-JSON DTO model |

## Reading

### Type mapping and missing values

| DSJ `dataType`                        | `DataValueType`    |
| ------------------------------------- | ------------------ |
| `integer` (or `targetDataType=INTEGER`) | `DOUBLE` (since J2: a non-conformant decimal in an integer column is not truncated) |
| `decimal`, `float`, `double` (or `targetDataType=DECIMAL`) | `DOUBLE` |
| `boolean`                             | `BOOLEAN`          |
| `date`, `datetime`, `time`, `URI`, `string` | `STRING`     |

Missing and malformed cells (owner rulings 2026-09-25 and CX-D48, 2026-11-10):

- A JSON `null` is `MissingValue.MIS` in every column type.
- In a decimal column (`dataType` or `targetDataType` is `decimal`; its values are JSON strings) an
  empty or blank string is `MissingValue.MIS` too: Dataset-JSON has no other way to write a missing
  decimal.
- In a decimal column a string may also spell a missing kind (owner ruling IF-D7, 2026-11-15): a
  `MissingValue` display string or alias, exactly (`"."`, `".A"`, `"NA"`, `"NaN"`, `"Inf"`,
  `"+Inf"`, `"-Inf"`, `"<ERR>"`, ...), or a NaN / infinity token in any case, as another tool writes
  it (`"nan"`, `"inf"`, `"-Infinity"`). It is read as that kind - `"Inf"` as `POS_INF`, `"-Inf"` as
  `NEG_INF`, `"NaN"` as `NAN`. A decimal string that merely overflows a double (`"1e400"`) is no
  infinity and stays `MIS_ERROR`.
- A present value that violates the column type is `MissingValue.MIS_ERROR` in that cell, never a
  failed load: an unparseable or misplaced-comma decimal string (`"abc"`, `"1,5"`), an empty or
  blank string where a JSON number is expected (`integer`, `float`, `double`), the text `"NaN"`
  or `"Inf"` in such a number-typed column (a string is no JSON number), a non-finite or inexact
  number, a non-boolean in a `boolean` column, a
  date the mapper cannot read.
- A blank string in a date / time column mapped to a SAS number is `MIS`.
- An empty string in a character column stays `""` (distinct from a `null`, `MIS`).
- A bare `NaN`, `Infinity` or `-Infinity` token (not JSON) is a `MissingValue.MIS_ERROR` cell
  (`<ERR>`) and the rest of the file loads (owner ruling CX-D48 O6, 2026-11-10).
- Unexpected value shapes (a nested object or array) yield `MissingValue.MIS_UNKNOWN`.

### Labels

The dataset label and every column label are right-trimmed on load like the string values
(`CDT.trimRight`: trailing chars up to U+0020 and U+00A0); leading blanks are content and stay. A label
with nothing left sets no label, so a library label can still fill it.

## Notes

Only the Dataset-JSON v1.1 (DSJ2) reader ships; the older DSJ v1.0
provider is not part of this project.

See the root [README](../../README.md) for project-wide context.
