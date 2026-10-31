# `undecodable_utf8.sas7bdat` — fixture of `BdatUndecodableTextTest`

Written by this stack's own `WriterBdat` (`cumba-sas-utils-writer`, 2026-10-31); no third-party
data. It is all ASCII; the test byte-patches copies of it to make text the declared encoding
cannot decode (PLAN-xpt-undecodable-bytes D9).

| property | value |
|---|---|
| declared encoding | UTF-8 (header byte `0x14` at offset 70) |
| page size | 8192 (5 pages, so row 700 is on the third page) |
| dataset name / label | `UNDEC` / `DSLABEL-MARK` |
| variables | `NUM` numeric 8 (label `Row number`), `TXT` character 16 (label `COLUMN-LBL`) |
| rows | 1000: `NUM` = row number, `TXT` = `row <n>`, except row 700 = `CELL-MARK` |

The markers `CELL-MARK`, `COLUMN-LBL` and `DSLABEL-MARK` each occur once in the file, so a test
finds the byte to patch by searching for them. The generator was:

```java
WriterBdat w = new WriterBdat();
w.setDatasetName("UNDEC");
w.setFileLabel("DSLABEL-MARK");
w.setPageSize(8192);
w.setCharset(StandardCharsets.UTF_8, 0x14);
w.addVariable("NUM", VariableType.NUMERIC, 8).setLabel("Row number");
w.addVariable("TXT", VariableType.CHARACTER, 16).setLabel("COLUMN-LBL");
w.beginWrite(out, 1000);
for (int i = 1; i <= 1000; i++)
{
    w.writeRow(new Object[] { (double) i, i == 700 ? "CELL-MARK" : "row " + i });
}
w.endWrite();
```
