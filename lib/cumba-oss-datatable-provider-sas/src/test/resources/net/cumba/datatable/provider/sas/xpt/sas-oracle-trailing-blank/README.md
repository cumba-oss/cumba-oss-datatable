# `sas-oracle-trailing-blank` — multi-record XPORT members with trailing blank rows

Byte copies of the fixtures in `cumba-formats`' `cumba-sas-utils`
(`lib/cumba-sas-utils/src/test/resources/net/cumba/sasutils/xpt/sas-oracle-trailing-blank/`): the 13 grid files
`tb_l<L>.xpt` and `tb_demo.xpt` as SAS 9.4 M7 wrote them, and SAS's two readings of them - `grid-counts.csv` (the
`LIBNAME XPORT` engine's count and `%XPT2LOC`'s) and `tb3_rows.csv` (every demo row by both readers). That directory's
`README.md` is their provenance record (Linux X64, UTF-8 session; synthetic data; no byte changed; SHA-256 of each
file; no SAS log kept) and explains why `%XPT2LOC` is the oracle: the engine drops records, a known SAS defect.
