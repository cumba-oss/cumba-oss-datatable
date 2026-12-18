# `sas-oracle-p0` — SAS7BDAT members SAS wrote, and SAS's reading of them

Byte copies of thirteen of the SAS-written members in `cumba-formats`' `cumba-sas-utils`
(`lib/cumba-sas-utils/src/test/resources/net/cumba/sasutils/bdat/sas-oracle-p0/`) - `trunc`, `bigend`, `bigend2`,
`hputf8`, `solaris`, `encrypt`, `aes`, `hpenc`, `w32aes`, and the cut labels `utf8`, `lbllead`, `lblcut2`, `lblmod` -
together with SAS's readings `rd_m1_print_trunc.csv` (`PROC PRINT` of `trunc`), `rd_values.csv`, `corpus_bigend2.tsv`,
`corpus_utf8.tsv`, `columns-all.tsv` and `tables.tsv` of the same runs. That
directory's `README.md` is their provenance record (SAS 9.4 M7, Linux X64, UTF-8 session; synthetic data; the header's
host fields zeroed; gzipped; MD5 and size of each member; no SAS log kept).
