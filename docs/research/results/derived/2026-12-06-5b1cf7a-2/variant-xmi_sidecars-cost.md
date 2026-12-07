<!-- SPDX-License-Identifier: EPL-2.0 -->

# variant: xmi_sidecars against none, run `2026-12-06-5b1cf7a-2`

Each cell ran under both, side by side. A side's value is the median over forks of each fork's median; the ratio is xmi_sidecars over none, with a 95% bootstrap interval. Written by `tools/research/paired_cost.py`.

## update-save: `save_time`

| Mode | Access | Objects | Cell | Forks | none | xmi_sidecars | ratio (95% CI) |
|---|---|--:|---|--:|--:|--:|--:|
| tessera | plain | 1,000,025 | hub_policy root, change_kind A | 2 + 2 | 2.57 ms | 4.87 ms | 1.895 (1.818–1.976) |
| tessera | plain | 1,000,025 | hub_policy root, change_kind S | 2 + 2 | 56.72 ms | 169.69 ms | 2.992 (2.881–3.105) |
| tessera | plain | 1,000,051 | hub_policy sharded, change_kind A | 2 + 2 | 3.14 ms | 6.27 ms | 1.995 (1.919–2.078) |
| tessera | plain | 1,000,051 | hub_policy sharded, change_kind S | 2 + 2 | 62.20 ms | 178.07 ms | 2.863 (2.799–2.930) |
| tessera | plain | 10,027 | hub_policy sharded, change_kind A | 2 + 2 | 2.40 ms | 5.57 ms | 2.320 (2.116–2.544) |
| tessera | plain | 10,027 | hub_policy sharded, change_kind S | 2 + 2 | 9.74 ms | 41.50 ms | 4.260 (4.043–4.486) |
| tessera | plain | 29,990 | hub_policy sharded, change_kind A | 2 + 2 | 2.19 ms | 4.91 ms | 2.245 (2.178–2.311) |
| tessera | plain | 29,990 | hub_policy sharded, change_kind S | 2 + 2 | 11.82 ms | 50.85 ms | 4.304 (4.051–4.574) |
| tessera | plain | 300,027 | hub_policy sharded, change_kind A | 2 + 2 | 2.54 ms | 5.90 ms | 2.325 (2.233–2.425) |
| tessera | plain | 300,027 | hub_policy sharded, change_kind S | 2 + 2 | 23.16 ms | 70.53 ms | 3.046 (2.827–3.291) |
| tessera | plain | 300,040 | hub_policy root, change_kind A | 2 + 2 | 2.40 ms | 4.41 ms | 1.834 (1.705–1.979) |
| tessera | plain | 300,040 | hub_policy root, change_kind S | 2 + 2 | 22.08 ms | 74.56 ms | 3.377 (3.259–3.501) |
| tessera | plain | 30,014 | hub_policy root, change_kind A | 2 + 2 | 2.06 ms | 3.77 ms | 1.827 (1.738–1.919) |
| tessera | plain | 30,014 | hub_policy root, change_kind S | 2 + 2 | 12.89 ms | 49.25 ms | 3.822 (3.409–4.261) |
| tessera | plain | 9,989 | hub_policy root, change_kind A | 2 + 2 | 2.16 ms | 3.56 ms | 1.645 (1.433–1.862) |
| tessera | plain | 9,989 | hub_policy root, change_kind S | 2 + 2 | 8.36 ms | 52.19 ms | 6.244 (4.151–8.450) |
| tessera | plain | 99,968 | hub_policy root, change_kind A | 2 + 2 | 2.42 ms | 4.39 ms | 1.817 (1.728–1.913) |
| tessera | plain | 99,968 | hub_policy root, change_kind S | 2 + 2 | 16.35 ms | 45.28 ms | 2.770 (2.651–2.893) |
| tessera | plain | 99,994 | hub_policy sharded, change_kind A | 2 + 2 | 2.16 ms | 5.15 ms | 2.386 (2.210–2.576) |
| tessera | plain | 99,994 | hub_policy sharded, change_kind S | 2 + 2 | 18.92 ms | 45.49 ms | 2.405 (2.241–2.571) |

## update-save: `update_save_time`

| Mode | Access | Objects | Cell | Forks | none | xmi_sidecars | ratio (95% CI) |
|---|---|--:|---|--:|--:|--:|--:|
| tessera | plain | 1,000,025 | hub_policy root, change_kind A | 2 + 2 | 2.59 ms | 4.89 ms | 1.887 (1.811–1.968) |
| tessera | plain | 1,000,025 | hub_policy root, change_kind S | 2 + 2 | 56.75 ms | 169.72 ms | 2.991 (2.880–3.104) |
| tessera | plain | 1,000,051 | hub_policy sharded, change_kind A | 2 + 2 | 3.17 ms | 6.29 ms | 1.985 (1.903–2.073) |
| tessera | plain | 1,000,051 | hub_policy sharded, change_kind S | 2 + 2 | 62.23 ms | 178.11 ms | 2.862 (2.798–2.929) |
| tessera | plain | 10,027 | hub_policy sharded, change_kind A | 2 + 2 | 2.44 ms | 5.60 ms | 2.298 (2.090–2.528) |
| tessera | plain | 10,027 | hub_policy sharded, change_kind S | 2 + 2 | 9.96 ms | 41.55 ms | 4.170 (3.887–4.477) |
| tessera | plain | 29,990 | hub_policy sharded, change_kind A | 2 + 2 | 2.21 ms | 4.94 ms | 2.241 (2.179–2.303) |
| tessera | plain | 29,990 | hub_policy sharded, change_kind S | 2 + 2 | 11.85 ms | 50.89 ms | 4.295 (4.041–4.565) |
| tessera | plain | 300,027 | hub_policy sharded, change_kind A | 2 + 2 | 2.57 ms | 5.92 ms | 2.308 (2.210–2.414) |
| tessera | plain | 300,027 | hub_policy sharded, change_kind S | 2 + 2 | 23.19 ms | 70.57 ms | 3.043 (2.825–3.288) |
| tessera | plain | 300,040 | hub_policy root, change_kind A | 2 + 2 | 2.42 ms | 4.44 ms | 1.832 (1.702–1.978) |
| tessera | plain | 300,040 | hub_policy root, change_kind S | 2 + 2 | 22.11 ms | 74.60 ms | 3.374 (3.255–3.498) |
| tessera | plain | 30,014 | hub_policy root, change_kind A | 2 + 2 | 2.10 ms | 3.79 ms | 1.801 (1.706–1.902) |
| tessera | plain | 30,014 | hub_policy root, change_kind S | 2 + 2 | 12.93 ms | 49.30 ms | 3.813 (3.398–4.253) |
| tessera | plain | 9,989 | hub_policy root, change_kind A | 2 + 2 | 2.20 ms | 3.58 ms | 1.631 (1.419–1.848) |
| tessera | plain | 9,989 | hub_policy root, change_kind S | 2 + 2 | 8.43 ms | 52.23 ms | 6.196 (4.101–8.424) |
| tessera | plain | 99,968 | hub_policy root, change_kind A | 2 + 2 | 2.44 ms | 4.42 ms | 1.813 (1.726–1.907) |
| tessera | plain | 99,968 | hub_policy root, change_kind S | 2 + 2 | 16.39 ms | 45.32 ms | 2.765 (2.648–2.885) |
| tessera | plain | 99,994 | hub_policy sharded, change_kind A | 2 + 2 | 2.20 ms | 5.18 ms | 2.353 (2.161–2.562) |
| tessera | plain | 99,994 | hub_policy sharded, change_kind S | 2 + 2 | 18.95 ms | 45.52 ms | 2.402 (2.239–2.567) |

## update-save: `bytes_written`

| Mode | Access | Objects | Cell | Forks | none | xmi_sidecars | ratio (95% CI) |
|---|---|--:|---|--:|--:|--:|--:|
| tessera | plain | 1,000,025 | hub_policy root, change_kind A | 2 + 2 | 9,835 B | 9,835 B | 1.000 (1.000–1.000) |
| tessera | plain | 1,000,025 | hub_policy root, change_kind S | 2 + 2 | 41,379 B | 43,657 B | 1.055 (1.055–1.055) |
| tessera | plain | 1,000,051 | hub_policy sharded, change_kind A | 2 + 2 | 9,808 B | 9,808 B | 1.000 (1.000–1.000) |
| tessera | plain | 1,000,051 | hub_policy sharded, change_kind S | 2 + 2 | 39,090 B | 41,319 B | 1.057 (1.057–1.057) |
| tessera | plain | 10,027 | hub_policy sharded, change_kind A | 2 + 2 | 9,808 B | 9,808 B | 1.000 (1.000–1.000) |
| tessera | plain | 10,027 | hub_policy sharded, change_kind S | 2 + 2 | 10,572 B | 10,720 B | 1.014 (1.014–1.014) |
| tessera | plain | 29,990 | hub_policy sharded, change_kind A | 2 + 2 | 9,808 B | 9,808 B | 1.000 (1.000–1.000) |
| tessera | plain | 29,990 | hub_policy sharded, change_kind S | 2 + 2 | 11,202 B | 11,422 B | 1.020 (1.020–1.020) |
| tessera | plain | 300,027 | hub_policy sharded, change_kind A | 2 + 2 | 9,808 B | 9,808 B | 1.000 (1.000–1.000) |
| tessera | plain | 300,027 | hub_policy sharded, change_kind S | 2 + 2 | 17,138 B | 17,799 B | 1.039 (1.039–1.039) |
| tessera | plain | 300,040 | hub_policy root, change_kind A | 2 + 2 | 9,835 B | 9,835 B | 1.000 (1.000–1.000) |
| tessera | plain | 300,040 | hub_policy root, change_kind S | 2 + 2 | 21,219 B | 22,125 B | 1.043 (1.043–1.043) |
| tessera | plain | 30,014 | hub_policy root, change_kind A | 2 + 2 | 9,826 B | 9,826 B | 1.000 (1.000–1.000) |
| tessera | plain | 30,014 | hub_policy root, change_kind S | 2 + 2 | 10,590 B | 10,738 B | 1.014 (1.014–1.014) |
| tessera | plain | 9,989 | hub_policy root, change_kind A | 2 + 2 | 9,826 B | 9,826 B | 1.000 (1.000–1.000) |
| tessera | plain | 9,989 | hub_policy root, change_kind S | 2 + 2 | 10,590 B | 10,738 B | 1.014 (1.014–1.014) |
| tessera | plain | 99,968 | hub_policy root, change_kind A | 2 + 2 | 9,835 B | 9,835 B | 1.000 (1.000–1.000) |
| tessera | plain | 99,968 | hub_policy root, change_kind S | 2 + 2 | 14,739 B | 15,204 B | 1.032 (1.032–1.032) |
| tessera | plain | 99,994 | hub_policy sharded, change_kind A | 2 + 2 | 9,808 B | 9,808 B | 1.000 (1.000–1.000) |
| tessera | plain | 99,994 | hub_policy sharded, change_kind S | 2 + 2 | 13,362 B | 13,729 B | 1.027 (1.027–1.027) |

## update-save: `files_written`

| Mode | Access | Objects | Cell | Forks | none | xmi_sidecars | ratio (95% CI) |
|---|---|--:|---|--:|--:|--:|--:|
| tessera | plain | 1,000,025 | hub_policy root, change_kind A | 2 + 2 | 1.0 | 1.0 | 1.000 (1.000–1.000) |
| tessera | plain | 1,000,025 | hub_policy root, change_kind S | 2 + 2 | 2.0 | 2.0 | 1.000 (1.000–1.000) |
| tessera | plain | 1,000,051 | hub_policy sharded, change_kind A | 2 + 2 | 1.0 | 1.0 | 1.000 (1.000–1.000) |
| tessera | plain | 1,000,051 | hub_policy sharded, change_kind S | 2 + 2 | 2.0 | 2.0 | 1.000 (1.000–1.000) |
| tessera | plain | 10,027 | hub_policy sharded, change_kind A | 2 + 2 | 1.0 | 1.0 | 1.000 (1.000–1.000) |
| tessera | plain | 10,027 | hub_policy sharded, change_kind S | 2 + 2 | 2.0 | 2.0 | 1.000 (1.000–1.000) |
| tessera | plain | 29,990 | hub_policy sharded, change_kind A | 2 + 2 | 1.0 | 1.0 | 1.000 (1.000–1.000) |
| tessera | plain | 29,990 | hub_policy sharded, change_kind S | 2 + 2 | 2.0 | 2.0 | 1.000 (1.000–1.000) |
| tessera | plain | 300,027 | hub_policy sharded, change_kind A | 2 + 2 | 1.0 | 1.0 | 1.000 (1.000–1.000) |
| tessera | plain | 300,027 | hub_policy sharded, change_kind S | 2 + 2 | 2.0 | 2.0 | 1.000 (1.000–1.000) |
| tessera | plain | 300,040 | hub_policy root, change_kind A | 2 + 2 | 1.0 | 1.0 | 1.000 (1.000–1.000) |
| tessera | plain | 300,040 | hub_policy root, change_kind S | 2 + 2 | 2.0 | 2.0 | 1.000 (1.000–1.000) |
| tessera | plain | 30,014 | hub_policy root, change_kind A | 2 + 2 | 1.0 | 1.0 | 1.000 (1.000–1.000) |
| tessera | plain | 30,014 | hub_policy root, change_kind S | 2 + 2 | 2.0 | 2.0 | 1.000 (1.000–1.000) |
| tessera | plain | 9,989 | hub_policy root, change_kind A | 2 + 2 | 1.0 | 1.0 | 1.000 (1.000–1.000) |
| tessera | plain | 9,989 | hub_policy root, change_kind S | 2 + 2 | 2.0 | 2.0 | 1.000 (1.000–1.000) |
| tessera | plain | 99,968 | hub_policy root, change_kind A | 2 + 2 | 1.0 | 1.0 | 1.000 (1.000–1.000) |
| tessera | plain | 99,968 | hub_policy root, change_kind S | 2 + 2 | 2.0 | 2.0 | 1.000 (1.000–1.000) |
| tessera | plain | 99,994 | hub_policy sharded, change_kind A | 2 + 2 | 1.0 | 1.0 | 1.000 (1.000–1.000) |
| tessera | plain | 99,994 | hub_policy sharded, change_kind S | 2 + 2 | 2.0 | 2.0 | 1.000 (1.000–1.000) |

## update-save: `sidecar_bytes_written`

| Mode | Access | Objects | Cell | Forks | none | xmi_sidecars | ratio (95% CI) |
|---|---|--:|---|--:|--:|--:|--:|
| tessera | plain | 1,000,025 | hub_policy root, change_kind A | 2 + 2 | 0 B | 0 B | – (baseline 0) |
| tessera | plain | 1,000,025 | hub_policy root, change_kind S | 2 + 2 | 31,403 B | 33,681 B | 1.073 (1.073–1.073) |
| tessera | plain | 1,000,051 | hub_policy sharded, change_kind A | 2 + 2 | 0 B | 0 B | – (baseline 0) |
| tessera | plain | 1,000,051 | hub_policy sharded, change_kind S | 2 + 2 | 29,141 B | 31,370 B | 1.076 (1.076–1.076) |
| tessera | plain | 10,027 | hub_policy sharded, change_kind A | 2 + 2 | 0 B | 0 B | – (baseline 0) |
| tessera | plain | 10,027 | hub_policy sharded, change_kind S | 2 + 2 | 623 B | 771 B | 1.238 (1.238–1.238) |
| tessera | plain | 29,990 | hub_policy sharded, change_kind A | 2 + 2 | 0 B | 0 B | – (baseline 0) |
| tessera | plain | 29,990 | hub_policy sharded, change_kind S | 2 + 2 | 1,253 B | 1,473 B | 1.176 (1.176–1.176) |
| tessera | plain | 300,027 | hub_policy sharded, change_kind A | 2 + 2 | 0 B | 0 B | – (baseline 0) |
| tessera | plain | 300,027 | hub_policy sharded, change_kind S | 2 + 2 | 7,189 B | 7,850 B | 1.092 (1.092–1.092) |
| tessera | plain | 300,040 | hub_policy root, change_kind A | 2 + 2 | 0 B | 0 B | – (baseline 0) |
| tessera | plain | 300,040 | hub_policy root, change_kind S | 2 + 2 | 11,243 B | 12,149 B | 1.081 (1.081–1.081) |
| tessera | plain | 30,014 | hub_policy root, change_kind A | 2 + 2 | 0 B | 0 B | – (baseline 0) |
| tessera | plain | 30,014 | hub_policy root, change_kind S | 2 + 2 | 623 B | 771 B | 1.238 (1.238–1.238) |
| tessera | plain | 9,989 | hub_policy root, change_kind A | 2 + 2 | 0 B | 0 B | – (baseline 0) |
| tessera | plain | 9,989 | hub_policy root, change_kind S | 2 + 2 | 623 B | 771 B | 1.238 (1.238–1.238) |
| tessera | plain | 99,968 | hub_policy root, change_kind A | 2 + 2 | 0 B | 0 B | – (baseline 0) |
| tessera | plain | 99,968 | hub_policy root, change_kind S | 2 + 2 | 4,763 B | 5,228 B | 1.098 (1.098–1.098) |
| tessera | plain | 99,994 | hub_policy sharded, change_kind A | 2 + 2 | 0 B | 0 B | – (baseline 0) |
| tessera | plain | 99,994 | hub_policy sharded, change_kind S | 2 + 2 | 3,413 B | 3,780 B | 1.108 (1.108–1.108) |

## update-save: `sidecar_files_written`

| Mode | Access | Objects | Cell | Forks | none | xmi_sidecars | ratio (95% CI) |
|---|---|--:|---|--:|--:|--:|--:|
| tessera | plain | 1,000,025 | hub_policy root, change_kind A | 2 + 2 | 0.0 | 0.0 | – (baseline 0) |
| tessera | plain | 1,000,025 | hub_policy root, change_kind S | 2 + 2 | 1.0 | 1.0 | 1.000 (1.000–1.000) |
| tessera | plain | 1,000,051 | hub_policy sharded, change_kind A | 2 + 2 | 0.0 | 0.0 | – (baseline 0) |
| tessera | plain | 1,000,051 | hub_policy sharded, change_kind S | 2 + 2 | 1.0 | 1.0 | 1.000 (1.000–1.000) |
| tessera | plain | 10,027 | hub_policy sharded, change_kind A | 2 + 2 | 0.0 | 0.0 | – (baseline 0) |
| tessera | plain | 10,027 | hub_policy sharded, change_kind S | 2 + 2 | 1.0 | 1.0 | 1.000 (1.000–1.000) |
| tessera | plain | 29,990 | hub_policy sharded, change_kind A | 2 + 2 | 0.0 | 0.0 | – (baseline 0) |
| tessera | plain | 29,990 | hub_policy sharded, change_kind S | 2 + 2 | 1.0 | 1.0 | 1.000 (1.000–1.000) |
| tessera | plain | 300,027 | hub_policy sharded, change_kind A | 2 + 2 | 0.0 | 0.0 | – (baseline 0) |
| tessera | plain | 300,027 | hub_policy sharded, change_kind S | 2 + 2 | 1.0 | 1.0 | 1.000 (1.000–1.000) |
| tessera | plain | 300,040 | hub_policy root, change_kind A | 2 + 2 | 0.0 | 0.0 | – (baseline 0) |
| tessera | plain | 300,040 | hub_policy root, change_kind S | 2 + 2 | 1.0 | 1.0 | 1.000 (1.000–1.000) |
| tessera | plain | 30,014 | hub_policy root, change_kind A | 2 + 2 | 0.0 | 0.0 | – (baseline 0) |
| tessera | plain | 30,014 | hub_policy root, change_kind S | 2 + 2 | 1.0 | 1.0 | 1.000 (1.000–1.000) |
| tessera | plain | 9,989 | hub_policy root, change_kind A | 2 + 2 | 0.0 | 0.0 | – (baseline 0) |
| tessera | plain | 9,989 | hub_policy root, change_kind S | 2 + 2 | 1.0 | 1.0 | 1.000 (1.000–1.000) |
| tessera | plain | 99,968 | hub_policy root, change_kind A | 2 + 2 | 0.0 | 0.0 | – (baseline 0) |
| tessera | plain | 99,968 | hub_policy root, change_kind S | 2 + 2 | 1.0 | 1.0 | 1.000 (1.000–1.000) |
| tessera | plain | 99,994 | hub_policy sharded, change_kind A | 2 + 2 | 0.0 | 0.0 | – (baseline 0) |
| tessera | plain | 99,994 | hub_policy sharded, change_kind S | 2 + 2 | 1.0 | 1.0 | 1.000 (1.000–1.000) |

## Pooled over cells

The geometric mean of the cells' ratios, with a 95% bootstrap interval over every cell's forks, or over the cells where a side has one fork. A cell whose value is 0 under either arm (a save that writes no sidecar) has no ratio, and is left out.

| Experiment | Metric | Mode | Access | Cells | ratio (95% CI) | Resampled |
|---|---|---|---|--:|--:|---|
| update-save | `save_time` | tessera | plain | 20 | 2.645 (2.567–2.709) | forks |
| update-save | `update_save_time` | tessera | plain | 20 | 2.631 (2.553–2.697) | forks |
| update-save | `bytes_written` | tessera | plain | 20 | 1.016 (1.016–1.016) | forks |
| update-save | `files_written` | tessera | plain | 20 | 1.000 (1.000–1.000) | forks |
| update-save | `sidecar_bytes_written` | tessera | plain | 10 | 1.139 (1.139–1.139) | forks |
| update-save | `sidecar_files_written` | tessera | plain | 10 | 1.000 (1.000–1.000) | forks |

## Slopes over model size

Theil–Sen slope of log value against log model size, per series of cells that differ only in size, under each arm, with a 95% bootstrap interval over forks within each size.

| Experiment | Metric | Mode | Access | Series | none | xmi_sidecars | difference |
|---|---|---|---|---|--:|--:|--:|
| update-save | `save_time` | tessera | plain | hub_policy root, change_kind A, heap_series equal | 0.042 (0.031–0.052) | 0.066 (0.042–0.095) | +0.024 |
| update-save | `save_time` | tessera | plain | hub_policy root, change_kind S, heap_series equal | 0.326 (0.315–0.360) | 0.221 (0.171–0.341) | -0.105 |
| update-save | `save_time` | tessera | plain | hub_policy sharded, change_kind A, heap_series equal | 0.058 (0.043–0.079) | 0.049 (0.040–0.060) | -0.010 |
| update-save | `save_time` | tessera | plain | hub_policy sharded, change_kind S, heap_series equal | 0.344 (0.320–0.367) | 0.274 (0.236–0.281) | -0.070 |
| update-save | `update_save_time` | tessera | plain | hub_policy root, change_kind A, heap_series equal | 0.040 (0.027–0.049) | 0.066 (0.041–0.095) | +0.026 |
| update-save | `update_save_time` | tessera | plain | hub_policy root, change_kind S, heap_series equal | 0.321 (0.308–0.359) | 0.221 (0.171–0.341) | -0.100 |
| update-save | `update_save_time` | tessera | plain | hub_policy sharded, change_kind A, heap_series equal | 0.057 (0.042–0.081) | 0.048 (0.037–0.059) | -0.009 |
| update-save | `update_save_time` | tessera | plain | hub_policy sharded, change_kind S, heap_series equal | 0.343 (0.319–0.366) | 0.274 (0.236–0.281) | -0.070 |
| update-save | `bytes_written` | tessera | plain | hub_policy root, change_kind A, heap_series equal | 0.000 (0.000–0.000) | 0.000 (0.000–0.000) | +0.000 |
| update-save | `bytes_written` | tessera | plain | hub_policy root, change_kind S, heap_series equal | 0.299 (0.299–0.299) | 0.309 (0.309–0.309) | +0.010 |
| update-save | `bytes_written` | tessera | plain | hub_policy sharded, change_kind A, heap_series equal | 0.000 (0.000–0.000) | 0.000 (0.000–0.000) | +0.000 |
| update-save | `bytes_written` | tessera | plain | hub_policy sharded, change_kind S, heap_series equal | 0.206 (0.206–0.206) | 0.214 (0.214–0.214) | +0.009 |
| update-save | `files_written` | tessera | plain | hub_policy root, change_kind A, heap_series equal | -0.000 (0.000–0.000) | -0.000 (0.000–0.000) | +0.000 |
| update-save | `files_written` | tessera | plain | hub_policy root, change_kind S, heap_series equal | -0.000 (0.000–0.000) | -0.000 (0.000–0.000) | +0.000 |
| update-save | `files_written` | tessera | plain | hub_policy sharded, change_kind A, heap_series equal | 0.000 (0.000–0.000) | 0.000 (0.000–0.000) | +0.000 |
| update-save | `files_written` | tessera | plain | hub_policy sharded, change_kind S, heap_series equal | 0.000 (0.000–0.000) | 0.000 (0.000–0.000) | +0.000 |
| update-save | `sidecar_bytes_written` | tessera | plain | hub_policy root, change_kind S, heap_series equal | 0.852 (0.852–0.852) | 0.825 (0.825–0.825) | -0.027 |
| update-save | `sidecar_bytes_written` | tessera | plain | hub_policy sharded, change_kind S, heap_series equal | 0.795 (0.795–0.795) | 0.755 (0.755–0.755) | -0.041 |
| update-save | `sidecar_files_written` | tessera | plain | hub_policy root, change_kind S, heap_series equal | -0.000 (0.000–0.000) | -0.000 (0.000–0.000) | +0.000 |
| update-save | `sidecar_files_written` | tessera | plain | hub_policy sharded, change_kind S, heap_series equal | 0.000 (0.000–0.000) | 0.000 (0.000–0.000) | +0.000 |
