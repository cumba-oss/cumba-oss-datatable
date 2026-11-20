#!/usr/bin/env python3
# // OSS-IDENTITY datatable-parquet-uint64: byte-identical in cumba-datatable and cumba-oss-datatable.
# Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.
"""Generates the Parquet fixture(s) in this directory, for the Parquet provider module's tests.

WHY THIS EXISTS
---------------
PLAN-bare-nan-is-mis (owner ruling E5, 2026-09-25: "NaN should get mis"). The one REAL source of a
bare NaN in the stack is a pandas / pyarrow NaN in a Parquet DOUBLE or FLOAT column. The module's
other tests write Parquet through parquet-java, i.e. the same library family the reader uses; this
fixture is produced by pyarrow instead, so the reader meets the bit patterns a real Python export
writes rather than ones a Java writer chose. Written once and committed as a binary: Python is not
part of the build and no test shells out to it.

Regenerate with (pyarrow 24.0.0 / numpy 2.4.3 at the time of writing):

    python3 generate-fixtures.py

The script asserts the stored bits after writing, so a platform that produces a different NaN
pattern fails here rather than silently committing a fixture that tests something else.

bare_nan.parquet -- 4 rows, two nullable columns, no dictionary encoding (a dictionary would merge
the two NaN patterns into one entry), no compression, no statistics:

    row  DBL (DOUBLE)                        FLT (FLOAT)
    0    np.nan      0x7FF8000000000000      np.float32 nan  0x7FC00000
    1    0.0 / 0.0   0xFFF8000000000000      0.0f / 0.0f     0xFFC00000
    2    null                                null
    3    1.25                                1.25

Rows 0 and 1 are the two canonical quiet NaNs of ruling N1 (the arithmetic NaN of x86 carries the
sign bit); row 2 is a Parquet null, which the reader stores as MissingValue.MIS (the format has one
kind of null); row 3 is a present value.

negative_zero.parquet -- PLAN-negative-zero-on-load (NZL O1, owner 2026-09-27: "we drop the sign from
any 0.0 so a -0.0 gets read as 0.0"). pyarrow writes a signed zero as its raw IEEE bits, so this is
the real-world source of a -0.0 in a Parquet DOUBLE or FLOAT column. 3 rows, two non-null columns,
same writer options as above (no dictionary, which would merge the two zeros into one entry):

    row  DBL (DOUBLE)                        FLT (FLOAT)
    0    -0.0        0x8000000000000000      -0.0f       0x80000000
    1     0.0        0x0000000000000000       0.0f       0x00000000
    2    -1.5        0xBFF8000000000000      -1.5f       0xBFC00000

Row 0 is the negative zero, row 1 the positive-zero control, row 2 a non-zero control.

uint64.parquet -- PLAN-bugfix-uint64-as-long (owner ruling CX-D44, 2026-11-09, option 1: "Agree to
option 1"): a pandas uint64 column and a Parquet UINT_64 column are LONG; a value up to 2^63-1 stays
exact, a value above it is MIS_ERROR, with one warning per column. pandas.DataFrame.to_parquet's real
path (pa.Table.from_pandas) writes a numpy uint64 column as a physical INT64 with the logical type
Int(bitWidth=64, isSigned=false), the unsigned value's raw bits; this is the real-world source of a
Parquet UINT_64. 4 rows, one non-null column, same writer options as above (pyarrow 24.0.0 /
pandas 3.0.1 / numpy 2.4.3 at the time of writing):

    row  u (INT64, logical UINT_64)   stored bits            read as
    0    2**53 + 1                    0x0020000000000001     LONG 9007199254740993 (DOUBLE rounds it)
    1    2**63 - 1                    0x7FFFFFFFFFFFFFFF     LONG 9223372036854775807
    2    2**63                        0x8000000000000000     MIS_ERROR
    3    2**64 - 1                    0xFFFFFFFFFFFFFFFF     MIS_ERROR

Row 0 is the first integer a double cannot hold, row 1 the largest a long holds, rows 2 and 3 the
smallest and the largest value above it; the column carries one warning for the two.

uint_narrow.parquet -- the same plan's T2 review (H1): the narrower unsigned integers are LONG and
read as their unsigned value. pyarrow writes a numpy uint8 / uint16 / uint32 column as a physical
INT32 with the logical type Int(bitWidth=8 / 16 / 32, isSigned=false); the reader (Carpet) hands
such a value back as a signed Byte / Short / Integer holding the raw bits, so a value above the
signed maximum arrived negative until the provider un-sign-extended 8 and 16 bits as it did 32.
4 rows, three non-null columns, same writer options as above (pyarrow 24.0.0 / pandas 3.0.1 /
numpy 2.4.3; pandas records its own version in the file's footer, so another pandas writes other
bytes for every fixture written through pandas):

    row  u8 (uint8)  u16 (uint16)  u32 (uint32)   read as (LONG)
    0    200         40000         4000000000     200 / 40000 / 4000000000 (were -56 / -25536 / ok)
    1    255         65535         4294967295     the maxima
    2    128         32768         2147483648     the smallest values above the signed maximum
    3    0           1             127            values a signed type holds alike
"""

import struct
import warnings

import numpy as np
import pyarrow as pa
import pyarrow.parquet as pq

OUT = "bare_nan.parquet"


def bits64(x):
    return struct.unpack("<Q", struct.pack("<d", float(x)))[0]


with warnings.catch_warnings():
    warnings.simplefilter("ignore", RuntimeWarning)
    neg_nan64 = np.float64(0.0) / np.float64(0.0)
    neg_nan32 = np.float32(0.0) / np.float32(0.0)

dbl = np.array([np.nan, neg_nan64, 0.0, 1.25], dtype=np.float64)
flt = np.array([np.float32(np.nan), neg_nan32, 0.0, 1.25], dtype=np.float32)
null_mask = np.array([False, False, True, False])

assert dbl.view(np.uint64)[0] == 0x7FF8000000000000, hex(dbl.view(np.uint64)[0])
assert dbl.view(np.uint64)[1] == 0xFFF8000000000000, hex(dbl.view(np.uint64)[1])
assert flt.view(np.uint32)[0] == 0x7FC00000, hex(flt.view(np.uint32)[0])
assert flt.view(np.uint32)[1] == 0xFFC00000, hex(flt.view(np.uint32)[1])

table = pa.table({
    "DBL": pa.array(dbl, type=pa.float64(), mask=null_mask),
    "FLT": pa.array(flt, type=pa.float32(), mask=null_mask),
})
pq.write_table(table, OUT, use_dictionary=False, compression="NONE", write_statistics=False)

# Verify what was actually written, from the file.
back = pq.read_table(OUT)
d = back.column("DBL").combine_chunks()
f = back.column("FLT").combine_chunks()
assert d.null_count == 1 and f.null_count == 1
assert not d.is_valid()[2].as_py() and not f.is_valid()[2].as_py()
d_bits = np.frombuffer(d.buffers()[1], dtype=np.uint64, count=len(d), offset=d.offset * 8)
f_bits = np.frombuffer(f.buffers()[1], dtype=np.uint32, count=len(f), offset=f.offset * 4)
assert d_bits[0] == 0x7FF8000000000000 and d_bits[1] == 0xFFF8000000000000, [hex(b) for b in d_bits]
assert f_bits[0] == 0x7FC00000 and f_bits[1] == 0xFFC00000, [hex(b) for b in f_bits]
assert d[3].as_py() == 1.25 and f[3].as_py() == 1.25
print(OUT, "written and verified:", [hex(b) for b in d_bits], [hex(b) for b in f_bits])


# --- negative_zero.parquet (PLAN-negative-zero-on-load) -------------------------------------------

OUT_NZ = "negative_zero.parquet"

nz_dbl = np.array([-0.0, 0.0, -1.5], dtype=np.float64)
nz_flt = np.array([-0.0, 0.0, -1.5], dtype=np.float32)
assert nz_dbl.view(np.uint64)[0] == 0x8000000000000000, hex(nz_dbl.view(np.uint64)[0])
assert nz_flt.view(np.uint32)[0] == 0x80000000, hex(nz_flt.view(np.uint32)[0])

nz_table = pa.table({
    "DBL": pa.array(nz_dbl, type=pa.float64()),
    "FLT": pa.array(nz_flt, type=pa.float32()),
})
pq.write_table(nz_table, OUT_NZ, use_dictionary=False, compression="NONE", write_statistics=False)

nz_back = pq.read_table(OUT_NZ)
nd = nz_back.column("DBL").combine_chunks()
nf = nz_back.column("FLT").combine_chunks()
assert nd.null_count == 0 and nf.null_count == 0
nd_bits = np.frombuffer(nd.buffers()[1], dtype=np.uint64, count=len(nd), offset=nd.offset * 8)
nf_bits = np.frombuffer(nf.buffers()[1], dtype=np.uint32, count=len(nf), offset=nf.offset * 4)
assert list(nd_bits) == [0x8000000000000000, 0, 0xBFF8000000000000], [hex(b) for b in nd_bits]
assert list(nf_bits) == [0x80000000, 0, 0xBFC00000], [hex(b) for b in nf_bits]
print(OUT_NZ, "written and verified:", [hex(b) for b in nd_bits], [hex(b) for b in nf_bits])


# --- null_column.parquet (PLAN-bugfix-empty-column-type U4, ruling ECT-Q4) ------------------------
#
# A pandas column holding only None: pyarrow infers the null type and writes it as a physical INT32
# with the Parquet logical type UNKNOWN ("Null"); only nulls can be stored in it. This is the common
# real-world "no type" column (an all-None pandas column exported with to_parquet). 3 rows, written
# through pandas (the real path), beside a present INT64 column (pyarrow 24.0.0 / pandas 3.0.1 at
# the time of writing; run alone, the sections above were not re-run):
#
#     row  ID (INT64)  X (INT32, logical UNKNOWN)
#     0    1           null
#     1    2           null
#     2    3           null

import pandas as pd

OUT_NULL = "null_column.parquet"

null_df = pd.DataFrame({"ID": [1, 2, 3], "X": [None, None, None]})
null_table = pa.Table.from_pandas(null_df, preserve_index=False)
assert null_table.schema.field("X").type == pa.null(), null_table.schema
pq.write_table(null_table, OUT_NULL, use_dictionary=False, compression="NONE",
               write_statistics=False)

null_meta = pq.ParquetFile(OUT_NULL).metadata.schema.column(1)
assert null_meta.name == "X" and null_meta.physical_type == "INT32", null_meta
assert str(null_meta.logical_type) == "Null", null_meta.logical_type
assert pq.read_table(OUT_NULL).column("X").null_count == 3
print(OUT_NULL, "written and verified:", null_meta.physical_type, null_meta.logical_type)


# --- uint64.parquet (PLAN-bugfix-uint64-as-long, ruling CX-D44) ----------------------------------

OUT_U64 = "uint64.parquet"

u64_df = pd.DataFrame({"u": np.array([2**53 + 1, 2**63 - 1, 2**63, 2**64 - 1], dtype="uint64")})
u64_table = pa.Table.from_pandas(u64_df, preserve_index=False)
assert u64_table.schema.field("u").type == pa.uint64(), u64_table.schema
pq.write_table(u64_table, OUT_U64, use_dictionary=False, compression="NONE",
               write_statistics=False)

u64_meta = pq.ParquetFile(OUT_U64).metadata.schema.column(0)
assert u64_meta.name == "u" and u64_meta.physical_type == "INT64", u64_meta
assert str(u64_meta.logical_type) == "Int(bitWidth=64, isSigned=false)", u64_meta.logical_type
u64_back = pq.read_table(OUT_U64).column("u").combine_chunks()
assert u64_back.type == pa.uint64() and u64_back.null_count == 0, u64_back.type
assert u64_back.to_pylist() == [2**53 + 1, 2**63 - 1, 2**63, 2**64 - 1], u64_back.to_pylist()
print(OUT_U64, "written and verified:", u64_meta.logical_type, u64_back.to_pylist())


# --- uint_narrow.parquet (PLAN-bugfix-uint64-as-long T2 review H1) ---------------------------------

OUT_NARROW = "uint_narrow.parquet"

narrow_rows = {
    "u8": ([200, 255, 128, 0], "uint8", pa.uint8(), 8),
    "u16": ([40000, 65535, 32768, 1], "uint16", pa.uint16(), 16),
    "u32": ([4000000000, 4294967295, 2147483648, 127], "uint32", pa.uint32(), 32),
}
narrow_df = pd.DataFrame({k: np.array(v[0], dtype=v[1]) for k, v in narrow_rows.items()})
narrow_table = pa.Table.from_pandas(narrow_df, preserve_index=False)
for k, v in narrow_rows.items():
    assert narrow_table.schema.field(k).type == v[2], narrow_table.schema
pq.write_table(narrow_table, OUT_NARROW, use_dictionary=False, compression="NONE",
               write_statistics=False)

narrow_file = pq.ParquetFile(OUT_NARROW)
for i, (k, v) in enumerate(narrow_rows.items()):
    m = narrow_file.metadata.schema.column(i)
    assert m.name == k and m.physical_type == "INT32", m
    assert str(m.logical_type) == "Int(bitWidth=%d, isSigned=false)" % v[3], m.logical_type
    back = pq.read_table(OUT_NARROW).column(k).combine_chunks()
    assert back.type == v[2] and back.null_count == 0 and back.to_pylist() == v[0], back
print(OUT_NARROW, "written and verified:",
      [str(narrow_file.metadata.schema.column(i).logical_type) for i in range(3)])


# --- non_finite.parquet (PLAN-feature-infinity-missing-values, rulings IF-D4 / IF-D6) -------------
#
# Owner, 2026-11-15: "I would propose to add +- infinity and normal NaN as MissingValue enums. If we
# find them in a supporting format data set they get handled like normal and mapped accordingly".
# Parquet holds all three in DOUBLE and FLOAT, and pandas writes them routinely (max() over an empty
# group is -inf, 1.0 / 0.0 is inf). 5 rows, two nullable columns, same writer options as above
# (pyarrow 24.0.0 / numpy 2.4.3 at the time of writing; run alone, the sections above were not
# re-run):
#
#     row  DBL (DOUBLE)                    FLT (FLOAT)            read as
#     0    1.5                             1.5                    1.5
#     1    nan   0x7FF8000000000000        nan   0x7FC00000       MissingValue.NAN
#     2    inf   0x7FF0000000000000        inf   0x7F800000       MissingValue.POS_INF
#     3    -inf  0xFFF0000000000000        -inf  0xFF800000       MissingValue.NEG_INF
#     4    null                            null                   MissingValue.MIS
#
# non_finite.oracle.tsv is what PYARROW reads back from the written file, one line per cell
# (column, 0-based row, kind, value): is_valid -> "missing", is_nan -> "nan", is_inf with the sign
# -> "inf" / "-inf", else "number" with repr(float). The provider's test compares the loaded table
# with it cell by cell (testkit NonFiniteReadContract) -- the reader's NaN / infinity arms cannot be
# checked from the table alone, because a NaN stored un-mapped reads back as MIS.

import pyarrow.compute as pc

OUT_NF = "non_finite.parquet"
ORACLE_NF = "non_finite.oracle.tsv"

nf_dbl = np.array([1.5, np.nan, np.inf, -np.inf, 0.0], dtype=np.float64)
nf_flt = np.array([1.5, np.nan, np.inf, -np.inf, 0.0], dtype=np.float32)
nf_mask = np.array([False, False, False, False, True])
assert list(nf_dbl.view(np.uint64)[1:4]) == [0x7FF8000000000000, 0x7FF0000000000000,
                                             0xFFF0000000000000], [hex(b) for b in nf_dbl.view(np.uint64)]
assert list(nf_flt.view(np.uint32)[1:4]) == [0x7FC00000, 0x7F800000, 0xFF800000], \
    [hex(b) for b in nf_flt.view(np.uint32)]

nf_table = pa.table({
    "DBL": pa.array(nf_dbl, type=pa.float64(), mask=nf_mask),
    "FLT": pa.array(nf_flt, type=pa.float32(), mask=nf_mask),
})
pq.write_table(nf_table, OUT_NF, use_dictionary=False, compression="NONE", write_statistics=False)

# Verify what was actually written, from the file, and write the oracle from the same read.
nf_back = pq.read_table(OUT_NF)
oracle_lines = ["# What pyarrow %s reads back from %s (generate-fixtures.py)." % (pa.__version__, OUT_NF),
                "column\trow\tkind\tvalue"]
for name, width, dtype in (("DBL", 8, np.uint64), ("FLT", 4, np.uint32)):
    col = nf_back.column(name).combine_chunks()
    assert len(col) == 5 and col.null_count == 1, (name, len(col), col.null_count)
    valid = col.is_valid().to_pylist()
    is_nan = pc.is_nan(col).to_pylist()
    is_inf = pc.is_inf(col).to_pylist()
    raw = np.frombuffer(col.buffers()[1], dtype=dtype, count=len(col), offset=col.offset * width)
    for row in range(len(col)):
        if not valid[row]:
            kind, value = "missing", "-"
        elif is_nan[row]:
            kind, value = "nan", "-"
        elif is_inf[row]:
            kind, value = ("inf" if col[row].as_py() > 0 else "-inf"), "-"
        else:
            kind, value = "number", repr(float(col[row].as_py()))
        oracle_lines.append("%s\t%d\t%s\t%s" % (name, row, kind, value))
    kinds = [line.split("\t")[2] for line in oracle_lines[-5:]]
    assert kinds == ["number", "nan", "inf", "-inf", "missing"], (name, kinds)
    if name == "DBL":
        assert list(raw[1:4]) == [0x7FF8000000000000, 0x7FF0000000000000, 0xFFF0000000000000], \
            [hex(b) for b in raw]
    else:
        assert list(raw[1:4]) == [0x7FC00000, 0x7F800000, 0xFF800000], [hex(b) for b in raw]
with open(ORACLE_NF, "w", encoding="utf-8", newline="\n") as f:
    f.write("\n".join(oracle_lines) + "\n")
print(OUT_NF, "written and verified;", ORACLE_NF, "written:", len(oracle_lines) - 2, "cells")
