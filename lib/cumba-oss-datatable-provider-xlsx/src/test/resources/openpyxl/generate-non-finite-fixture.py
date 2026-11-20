#!/usr/bin/env python3
"""Writes non-finite-tokens.xlsx for PLAN-feature-infinity-missing-values (P2, IF-R9).

An EXTERNAL producer, deliberately not POI. Excel has no infinity and no NaN, so a sheet holds one
only as TEXT: pandas.DataFrame.to_excel writes float('inf') as the string cell "inf" (its inf_rep)
and a frame built in R and written with writexl spells "Inf" / "NaN". This file holds those text
cells between real numbers, written by openpyxl - the library behind pandas' writer.

Sheet DATA (the header, then 8 rows):
    ID  | X                                   read as
    r1  | 1.5        (number)                 1.5
    r2  | "inf"      (text)                   MissingValue.POS_INF
    r3  | "-inf"     (text)                   MissingValue.NEG_INF
    r4  | "NaN"      (text)                   MissingValue.NAN
    r5  | "Inf"      (text)                   MissingValue.POS_INF
    r6  | (no cell)                           MissingValue.MIS
    r7  | "-Infinity" (text)                  MissingValue.NEG_INF
    r8  | 2.5        (number)                 2.5

The script reads the file back with openpyxl and asserts the cell types before it reports success:
the tokens must be string cells ("s"), the numbers numeric ("n") - a writer that converted "inf" to
a number would otherwise leave a fixture that tests something else.

Run: python3 generate-non-finite-fixture.py   (openpyxl 3.1.5; writes next to itself; the
cell content is deterministic, the zip timestamps are not)
"""
import datetime
from pathlib import Path

import openpyxl

OUT = Path(__file__).with_name("non-finite-tokens.xlsx")
ROWS = [("r1", 1.5), ("r2", "inf"), ("r3", "-inf"), ("r4", "NaN"), ("r5", "Inf"), ("r6", None),
        ("r7", "-Infinity"), ("r8", 2.5)]

wb = openpyxl.Workbook()
wb.properties.created = datetime.datetime(2026, 11, 19)
wb.properties.modified = datetime.datetime(2026, 11, 19)
ws = wb.active
ws.title = "DATA"
ws.append(["ID", "X"])
for row in ROWS:
    ws.append(list(row))
wb.save(OUT)

back = openpyxl.load_workbook(OUT)["DATA"]
cells = [(back.cell(row=r, column=2).data_type, back.cell(row=r, column=2).value)
         for r in range(2, 2 + len(ROWS))]
assert cells == [("n", 1.5), ("s", "inf"), ("s", "-inf"), ("s", "NaN"), ("s", "Inf"), ("n", None),
                 ("s", "-Infinity"), ("n", 2.5)], cells
print(OUT.name, "written and verified:", cells)
