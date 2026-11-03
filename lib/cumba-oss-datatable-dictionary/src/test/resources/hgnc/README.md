# HGNC complete set — CC0 excerpt

`hgnc_complete_set.txt` is an excerpt of the HGNC complete set, downloaded on **2026-11-03** from
<https://storage.googleapis.com/public-download-files/hgnc/tsv/tsv/hgnc_complete_set.txt>
(HTTP `Last-Modified: Fri, 30 Oct 2026 14:04:37 GMT`, 16 986 126 bytes, 45 289 rows, all `Approved`).
HGNC releases all its data under the Creative Commons Public Domain (CC0) licence
(<https://www.genenames.org/about/license/>), so the excerpt may be redistributed.

- The header row and **18 rows** are copied byte for byte from that file (all 53 columns): A1BG, ABCB4P1
  (no `date_modified`), ALK, FRRS1 (the file's newest `date_modified`, `2026-10-23`, its version),
  KRAS, MET, NTRK1, PIK3CA, BRAF, BRCA1, BRCA2, RET, ROS1, C1orf21 (a mixed-case symbol), TP53,
  CD274 (aliases `PD-L1`, …, previous symbol `PDCD1LG1`), EGFR, ERBB2 (aliases `HER2`, `NEU`, …,
  previous symbol `NGL`), in the file's order.
- The complete set carries no withdrawn entry, so the **last two rows** are built from the HGNC
  withdrawn file (<https://storage.googleapis.com/public-download-files/hgnc/tsv/tsv/withdrawn.txt>,
  same date, also CC0): `HGNC:1` `A12M1` *Entry Withdrawn* and `HGNC:6` `A1S9T` *Merged/Split*, laid
  out in the complete set's columns (`hgnc_id`, `symbol`, `status`; every other cell empty).
