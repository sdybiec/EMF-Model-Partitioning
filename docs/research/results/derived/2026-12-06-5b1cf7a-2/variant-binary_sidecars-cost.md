<!-- SPDX-License-Identifier: EPL-2.0 -->

# variant: binary_sidecars against none, run `2026-12-06-5b1cf7a-2`

Each cell ran under both, side by side. A side's value is the median over forks of each fork's median; the ratio is binary_sidecars over none, with a 95% bootstrap interval. Written by `tools/research/paired_cost.py`.

## update-save: `save_time`

| Mode | Access | Objects | Cell | Forks | none | binary_sidecars | ratio (95% CI) |
|---|---|--:|---|--:|--:|--:|--:|
| tessera | plain | 1,000,025 | hub_policy root, change_kind A | 2 + 2 | 2.57 ms | 4.34 ms | 1.691 (1.639–1.746) |
| tessera | plain | 1,000,025 | hub_policy root, change_kind S | 2 + 2 | 56.72 ms | 247.21 ms | 4.358 (4.177–4.544) |
| tessera | plain | 1,000,051 | hub_policy sharded, change_kind A | 2 + 2 | 3.14 ms | 5.82 ms | 1.855 (1.777–1.939) |
| tessera | plain | 1,000,051 | hub_policy sharded, change_kind S | 2 + 2 | 62.20 ms | 241.63 ms | 3.885 (3.795–3.979) |
| tessera | plain | 10,027 | hub_policy sharded, change_kind A | 2 + 2 | 2.40 ms | 3.02 ms | 1.257 (1.052–1.483) |
| tessera | plain | 10,027 | hub_policy sharded, change_kind S | 2 + 2 | 9.74 ms | 14.41 ms | 1.480 (1.411–1.551) |
| tessera | plain | 29,990 | hub_policy sharded, change_kind A | 2 + 2 | 2.19 ms | 3.72 ms | 1.702 (1.668–1.736) |
| tessera | plain | 29,990 | hub_policy sharded, change_kind S | 2 + 2 | 11.82 ms | 20.92 ms | 1.771 (1.654–1.896) |
| tessera | plain | 300,027 | hub_policy sharded, change_kind A | 2 + 2 | 2.54 ms | 4.26 ms | 1.680 (1.484–1.892) |
| tessera | plain | 300,027 | hub_policy sharded, change_kind S | 2 + 2 | 23.16 ms | 77.34 ms | 3.340 (3.156–3.546) |
| tessera | plain | 300,040 | hub_policy root, change_kind A | 2 + 2 | 2.40 ms | 3.33 ms | 1.387 (1.267–1.523) |
| tessera | plain | 300,040 | hub_policy root, change_kind S | 2 + 2 | 22.08 ms | 78.27 ms | 3.545 (3.365–3.734) |
| tessera | plain | 30,014 | hub_policy root, change_kind A | 2 + 2 | 2.06 ms | 2.54 ms | 1.229 (1.195–1.265) |
| tessera | plain | 30,014 | hub_policy root, change_kind S | 2 + 2 | 12.89 ms | 20.82 ms | 1.616 (1.562–1.672) |
| tessera | plain | 9,989 | hub_policy root, change_kind A | 2 + 2 | 2.16 ms | 2.50 ms | 1.154 (0.940–1.374) |
| tessera | plain | 9,989 | hub_policy root, change_kind S | 2 + 2 | 8.36 ms | 13.53 ms | 1.619 (1.561–1.680) |
| tessera | plain | 99,968 | hub_policy root, change_kind A | 2 + 2 | 2.42 ms | 2.88 ms | 1.191 (1.100–1.289) |
| tessera | plain | 99,968 | hub_policy root, change_kind S | 2 + 2 | 16.35 ms | 39.54 ms | 2.419 (2.374–2.465) |
| tessera | plain | 99,994 | hub_policy sharded, change_kind A | 2 + 2 | 2.16 ms | 3.22 ms | 1.491 (1.419–1.567) |
| tessera | plain | 99,994 | hub_policy sharded, change_kind S | 2 + 2 | 18.92 ms | 43.45 ms | 2.297 (2.031–2.568) |

## update-save: `update_save_time`

| Mode | Access | Objects | Cell | Forks | none | binary_sidecars | ratio (95% CI) |
|---|---|--:|---|--:|--:|--:|--:|
| tessera | plain | 1,000,025 | hub_policy root, change_kind A | 2 + 2 | 2.59 ms | 4.37 ms | 1.685 (1.637–1.736) |
| tessera | plain | 1,000,025 | hub_policy root, change_kind S | 2 + 2 | 56.75 ms | 247.25 ms | 4.357 (4.175–4.543) |
| tessera | plain | 1,000,051 | hub_policy sharded, change_kind A | 2 + 2 | 3.17 ms | 5.85 ms | 1.846 (1.764–1.936) |
| tessera | plain | 1,000,051 | hub_policy sharded, change_kind S | 2 + 2 | 62.23 ms | 241.66 ms | 3.883 (3.793–3.977) |
| tessera | plain | 10,027 | hub_policy sharded, change_kind A | 2 + 2 | 2.44 ms | 3.04 ms | 1.247 (1.038–1.479) |
| tessera | plain | 10,027 | hub_policy sharded, change_kind S | 2 + 2 | 9.96 ms | 14.46 ms | 1.451 (1.358–1.552) |
| tessera | plain | 29,990 | hub_policy sharded, change_kind A | 2 + 2 | 2.21 ms | 3.74 ms | 1.696 (1.663–1.730) |
| tessera | plain | 29,990 | hub_policy sharded, change_kind S | 2 + 2 | 11.85 ms | 21.00 ms | 1.772 (1.654–1.898) |
| tessera | plain | 300,027 | hub_policy sharded, change_kind A | 2 + 2 | 2.57 ms | 4.31 ms | 1.678 (1.471–1.902) |
| tessera | plain | 300,027 | hub_policy sharded, change_kind S | 2 + 2 | 23.19 ms | 77.38 ms | 3.337 (3.153–3.543) |
| tessera | plain | 300,040 | hub_policy root, change_kind A | 2 + 2 | 2.42 ms | 3.37 ms | 1.390 (1.268–1.529) |
| tessera | plain | 300,040 | hub_policy root, change_kind S | 2 + 2 | 22.11 ms | 78.31 ms | 3.541 (3.361–3.730) |
| tessera | plain | 30,014 | hub_policy root, change_kind A | 2 + 2 | 2.10 ms | 2.56 ms | 1.218 (1.185–1.253) |
| tessera | plain | 30,014 | hub_policy root, change_kind S | 2 + 2 | 12.93 ms | 20.87 ms | 1.614 (1.559–1.672) |
| tessera | plain | 9,989 | hub_policy root, change_kind A | 2 + 2 | 2.20 ms | 2.52 ms | 1.145 (0.934–1.362) |
| tessera | plain | 9,989 | hub_policy root, change_kind S | 2 + 2 | 8.43 ms | 13.60 ms | 1.614 (1.549–1.682) |
| tessera | plain | 99,968 | hub_policy root, change_kind A | 2 + 2 | 2.44 ms | 2.91 ms | 1.193 (1.101–1.293) |
| tessera | plain | 99,968 | hub_policy root, change_kind S | 2 + 2 | 16.39 ms | 39.58 ms | 2.414 (2.372–2.458) |
| tessera | plain | 99,994 | hub_policy sharded, change_kind A | 2 + 2 | 2.20 ms | 3.24 ms | 1.472 (1.391–1.561) |
| tessera | plain | 99,994 | hub_policy sharded, change_kind S | 2 + 2 | 18.95 ms | 43.50 ms | 2.296 (2.029–2.566) |

## update-save: `bytes_written`

| Mode | Access | Objects | Cell | Forks | none | binary_sidecars | ratio (95% CI) |
|---|---|--:|---|--:|--:|--:|--:|
| tessera | plain | 1,000,025 | hub_policy root, change_kind A | 2 + 2 | 9,835 B | 9,835 B | 1.000 (1.000–1.000) |
| tessera | plain | 1,000,025 | hub_policy root, change_kind S | 2 + 2 | 41,379 B | 41,777 B | 1.010 (1.010–1.010) |
| tessera | plain | 1,000,051 | hub_policy sharded, change_kind A | 2 + 2 | 9,808 B | 9,808 B | 1.000 (1.000–1.000) |
| tessera | plain | 1,000,051 | hub_policy sharded, change_kind S | 2 + 2 | 39,090 B | 39,481 B | 1.010 (1.010–1.010) |
| tessera | plain | 10,027 | hub_policy sharded, change_kind A | 2 + 2 | 9,808 B | 9,808 B | 1.000 (1.000–1.000) |
| tessera | plain | 10,027 | hub_policy sharded, change_kind S | 2 + 2 | 10,572 B | 10,669 B | 1.009 (1.009–1.009) |
| tessera | plain | 29,990 | hub_policy sharded, change_kind A | 2 + 2 | 9,808 B | 9,808 B | 1.000 (1.000–1.000) |
| tessera | plain | 29,990 | hub_policy sharded, change_kind S | 2 + 2 | 11,202 B | 11,306 B | 1.009 (1.009–1.009) |
| tessera | plain | 300,027 | hub_policy sharded, change_kind A | 2 + 2 | 9,808 B | 9,808 B | 1.000 (1.000–1.000) |
| tessera | plain | 300,027 | hub_policy sharded, change_kind S | 2 + 2 | 17,138 B | 17,305 B | 1.010 (1.010–1.010) |
| tessera | plain | 300,040 | hub_policy root, change_kind A | 2 + 2 | 9,835 B | 9,835 B | 1.000 (1.000–1.000) |
| tessera | plain | 300,040 | hub_policy root, change_kind S | 2 + 2 | 21,219 B | 21,421 B | 1.010 (1.010–1.010) |
| tessera | plain | 30,014 | hub_policy root, change_kind A | 2 + 2 | 9,826 B | 9,826 B | 1.000 (1.000–1.000) |
| tessera | plain | 30,014 | hub_policy root, change_kind S | 2 + 2 | 10,590 B | 10,687 B | 1.009 (1.009–1.009) |
| tessera | plain | 9,989 | hub_policy root, change_kind A | 2 + 2 | 9,826 B | 9,826 B | 1.000 (1.000–1.000) |
| tessera | plain | 9,989 | hub_policy root, change_kind S | 2 + 2 | 10,590 B | 10,687 B | 1.009 (1.009–1.009) |
| tessera | plain | 99,968 | hub_policy root, change_kind A | 2 + 2 | 9,835 B | 9,835 B | 1.000 (1.000–1.000) |
| tessera | plain | 99,968 | hub_policy root, change_kind S | 2 + 2 | 14,739 B | 14,878 B | 1.009 (1.009–1.009) |
| tessera | plain | 99,994 | hub_policy sharded, change_kind A | 2 + 2 | 9,808 B | 9,808 B | 1.000 (1.000–1.000) |
| tessera | plain | 99,994 | hub_policy sharded, change_kind S | 2 + 2 | 13,362 B | 13,487 B | 1.009 (1.009–1.009) |

## update-save: `files_written`

| Mode | Access | Objects | Cell | Forks | none | binary_sidecars | ratio (95% CI) |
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

| Mode | Access | Objects | Cell | Forks | none | binary_sidecars | ratio (95% CI) |
|---|---|--:|---|--:|--:|--:|--:|
| tessera | plain | 1,000,025 | hub_policy root, change_kind A | 2 + 2 | 0 B | 0 B | – (baseline 0) |
| tessera | plain | 1,000,025 | hub_policy root, change_kind S | 2 + 2 | 31,403 B | 31,801 B | 1.013 (1.013–1.013) |
| tessera | plain | 1,000,051 | hub_policy sharded, change_kind A | 2 + 2 | 0 B | 0 B | – (baseline 0) |
| tessera | plain | 1,000,051 | hub_policy sharded, change_kind S | 2 + 2 | 29,141 B | 29,532 B | 1.013 (1.013–1.013) |
| tessera | plain | 10,027 | hub_policy sharded, change_kind A | 2 + 2 | 0 B | 0 B | – (baseline 0) |
| tessera | plain | 10,027 | hub_policy sharded, change_kind S | 2 + 2 | 623 B | 720 B | 1.156 (1.156–1.156) |
| tessera | plain | 29,990 | hub_policy sharded, change_kind A | 2 + 2 | 0 B | 0 B | – (baseline 0) |
| tessera | plain | 29,990 | hub_policy sharded, change_kind S | 2 + 2 | 1,253 B | 1,357 B | 1.083 (1.083–1.083) |
| tessera | plain | 300,027 | hub_policy sharded, change_kind A | 2 + 2 | 0 B | 0 B | – (baseline 0) |
| tessera | plain | 300,027 | hub_policy sharded, change_kind S | 2 + 2 | 7,189 B | 7,356 B | 1.023 (1.023–1.023) |
| tessera | plain | 300,040 | hub_policy root, change_kind A | 2 + 2 | 0 B | 0 B | – (baseline 0) |
| tessera | plain | 300,040 | hub_policy root, change_kind S | 2 + 2 | 11,243 B | 11,445 B | 1.018 (1.018–1.018) |
| tessera | plain | 30,014 | hub_policy root, change_kind A | 2 + 2 | 0 B | 0 B | – (baseline 0) |
| tessera | plain | 30,014 | hub_policy root, change_kind S | 2 + 2 | 623 B | 720 B | 1.156 (1.156–1.156) |
| tessera | plain | 9,989 | hub_policy root, change_kind A | 2 + 2 | 0 B | 0 B | – (baseline 0) |
| tessera | plain | 9,989 | hub_policy root, change_kind S | 2 + 2 | 623 B | 720 B | 1.156 (1.156–1.156) |
| tessera | plain | 99,968 | hub_policy root, change_kind A | 2 + 2 | 0 B | 0 B | – (baseline 0) |
| tessera | plain | 99,968 | hub_policy root, change_kind S | 2 + 2 | 4,763 B | 4,902 B | 1.029 (1.029–1.029) |
| tessera | plain | 99,994 | hub_policy sharded, change_kind A | 2 + 2 | 0 B | 0 B | – (baseline 0) |
| tessera | plain | 99,994 | hub_policy sharded, change_kind S | 2 + 2 | 3,413 B | 3,538 B | 1.037 (1.037–1.037) |

## update-save: `sidecar_files_written`

| Mode | Access | Objects | Cell | Forks | none | binary_sidecars | ratio (95% CI) |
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
| update-save | `save_time` | tessera | plain | 20 | 1.879 (1.840–1.917) | forks |
| update-save | `update_save_time` | tessera | plain | 20 | 1.872 (1.831–1.911) | forks |
| update-save | `bytes_written` | tessera | plain | 20 | 1.005 (1.005–1.005) | forks |
| update-save | `files_written` | tessera | plain | 20 | 1.000 (1.000–1.000) | forks |
| update-save | `sidecar_bytes_written` | tessera | plain | 10 | 1.067 (1.067–1.067) | forks |
| update-save | `sidecar_files_written` | tessera | plain | 10 | 1.000 (1.000–1.000) | forks |

## Slopes over model size

Theil–Sen slope of log value against log model size, per series of cells that differ only in size, under each arm, with a 95% bootstrap interval over forks within each size.

| Experiment | Metric | Mode | Access | Series | none | binary_sidecars | difference |
|---|---|---|---|---|--:|--:|--:|
| update-save | `save_time` | tessera | plain | hub_policy root, change_kind A, heap_series equal | 0.042 (0.031–0.052) | 0.141 (0.094–0.159) | +0.099 |
| update-save | `save_time` | tessera | plain | hub_policy root, change_kind S, heap_series equal | 0.326 (0.315–0.360) | 0.591 (0.577–0.612) | +0.265 |
| update-save | `save_time` | tessera | plain | hub_policy sharded, change_kind A, heap_series equal | 0.058 (0.043–0.079) | 0.122 (0.109–0.168) | +0.064 |
| update-save | `save_time` | tessera | plain | hub_policy sharded, change_kind S, heap_series equal | 0.344 (0.320–0.367) | 0.595 (0.579–0.601) | +0.251 |
| update-save | `update_save_time` | tessera | plain | hub_policy root, change_kind A, heap_series equal | 0.040 (0.027–0.049) | 0.140 (0.094–0.157) | +0.099 |
| update-save | `update_save_time` | tessera | plain | hub_policy root, change_kind S, heap_series equal | 0.321 (0.308–0.359) | 0.590 (0.576–0.611) | +0.270 |
| update-save | `update_save_time` | tessera | plain | hub_policy sharded, change_kind A, heap_series equal | 0.057 (0.042–0.081) | 0.122 (0.107–0.170) | +0.065 |
| update-save | `update_save_time` | tessera | plain | hub_policy sharded, change_kind S, heap_series equal | 0.343 (0.319–0.366) | 0.594 (0.578–0.600) | +0.251 |
| update-save | `bytes_written` | tessera | plain | hub_policy root, change_kind A, heap_series equal | 0.000 (0.000–0.000) | 0.000 (0.000–0.000) | +0.000 |
| update-save | `bytes_written` | tessera | plain | hub_policy root, change_kind S, heap_series equal | 0.299 (0.299–0.299) | 0.299 (0.299–0.299) | +0.000 |
| update-save | `bytes_written` | tessera | plain | hub_policy sharded, change_kind A, heap_series equal | 0.000 (0.000–0.000) | 0.000 (0.000–0.000) | +0.000 |
| update-save | `bytes_written` | tessera | plain | hub_policy sharded, change_kind S, heap_series equal | 0.206 (0.206–0.206) | 0.206 (0.206–0.206) | +0.000 |
| update-save | `files_written` | tessera | plain | hub_policy root, change_kind A, heap_series equal | -0.000 (0.000–0.000) | -0.000 (0.000–0.000) | +0.000 |
| update-save | `files_written` | tessera | plain | hub_policy root, change_kind S, heap_series equal | -0.000 (0.000–0.000) | -0.000 (0.000–0.000) | +0.000 |
| update-save | `files_written` | tessera | plain | hub_policy sharded, change_kind A, heap_series equal | 0.000 (0.000–0.000) | 0.000 (0.000–0.000) | +0.000 |
| update-save | `files_written` | tessera | plain | hub_policy sharded, change_kind S, heap_series equal | 0.000 (0.000–0.000) | 0.000 (0.000–0.000) | +0.000 |
| update-save | `sidecar_bytes_written` | tessera | plain | hub_policy root, change_kind S, heap_series equal | 0.852 (0.852–0.852) | 0.828 (0.828–0.828) | -0.025 |
| update-save | `sidecar_bytes_written` | tessera | plain | hub_policy sharded, change_kind S, heap_series equal | 0.795 (0.795–0.795) | 0.765 (0.765–0.765) | -0.030 |
| update-save | `sidecar_files_written` | tessera | plain | hub_policy root, change_kind S, heap_series equal | -0.000 (0.000–0.000) | -0.000 (0.000–0.000) | +0.000 |
| update-save | `sidecar_files_written` | tessera | plain | hub_policy sharded, change_kind S, heap_series equal | 0.000 (0.000–0.000) | 0.000 (0.000–0.000) | +0.000 |
