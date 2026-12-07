<!-- SPDX-License-Identifier: EPL-2.0 -->

# variant: xmi_sidecars against none, run `2026-12-06-346fb2d`

Each cell ran under both, side by side. A side's value is the median over forks of each fork's median; the ratio is xmi_sidecars over none, with a 95% bootstrap interval. Written by `tools/research/paired_cost.py`.

## update-save: `save_time`

| Mode | Access | Objects | Cell | Forks | none | xmi_sidecars | ratio (95% CI) |
|---|---|--:|---|--:|--:|--:|--:|
| tessera | plain | 1,000,025 | hub_policy root, change_kind A | 2 + 2 | 2.55 ms | 4.82 ms | 1.889 (1.836–1.942) |
| tessera | plain | 1,000,025 | hub_policy root, change_kind S | 2 + 2 | 57.50 ms | 162.39 ms | 2.824 (2.729–2.920) |
| tessera | plain | 1,000,051 | hub_policy sharded, change_kind A | 2 + 2 | 2.84 ms | 5.35 ms | 1.883 (1.779–1.993) |
| tessera | plain | 1,000,051 | hub_policy sharded, change_kind S | 2 + 2 | 65.33 ms | 146.93 ms | 2.249 (2.103–2.410) |
| tessera | plain | 10,027 | hub_policy sharded, change_kind A | 2 + 2 | 2.29 ms | 3.67 ms | 1.603 (1.309–1.970) |
| tessera | plain | 10,027 | hub_policy sharded, change_kind S | 2 + 2 | 9.13 ms | 20.08 ms | 2.201 (1.592–3.066) |
| tessera | plain | 29,990 | hub_policy sharded, change_kind A | 2 + 2 | 2.41 ms | 3.68 ms | 1.526 (1.383–1.682) |
| tessera | plain | 29,990 | hub_policy sharded, change_kind S | 2 + 2 | 11.69 ms | 27.22 ms | 2.328 (2.223–2.443) |
| tessera | plain | 300,027 | hub_policy sharded, change_kind A | 2 + 2 | 2.88 ms | 4.82 ms | 1.676 (1.373–1.998) |
| tessera | plain | 300,027 | hub_policy sharded, change_kind S | 2 + 2 | 22.94 ms | 57.03 ms | 2.487 (2.346–2.634) |
| tessera | plain | 300,040 | hub_policy root, change_kind A | 2 + 2 | 2.32 ms | 4.14 ms | 1.786 (1.529–2.112) |
| tessera | plain | 300,040 | hub_policy root, change_kind S | 2 + 2 | 23.37 ms | 61.01 ms | 2.611 (2.342–2.908) |
| tessera | plain | 30,014 | hub_policy root, change_kind A | 2 + 2 | 1.81 ms | 3.25 ms | 1.800 (1.615–1.987) |
| tessera | plain | 30,014 | hub_policy root, change_kind S | 2 + 2 | 12.19 ms | 25.51 ms | 2.092 (1.963–2.232) |
| tessera | plain | 9,989 | hub_policy root, change_kind A | 2 + 2 | 1.85 ms | 2.84 ms | 1.540 (1.320–1.808) |
| tessera | plain | 9,989 | hub_policy root, change_kind S | 2 + 2 | 10.42 ms | 25.34 ms | 2.433 (1.895–3.146) |
| tessera | plain | 99,968 | hub_policy root, change_kind A | 2 + 2 | 1.99 ms | 3.46 ms | 1.741 (1.489–2.010) |
| tessera | plain | 99,968 | hub_policy root, change_kind S | 2 + 2 | 19.47 ms | 41.18 ms | 2.115 (1.928–2.306) |
| tessera | plain | 99,994 | hub_policy sharded, change_kind A | 2 + 2 | 2.47 ms | 4.39 ms | 1.776 (1.549–2.032) |
| tessera | plain | 99,994 | hub_policy sharded, change_kind S | 2 + 2 | 19.57 ms | 37.54 ms | 1.918 (1.795–2.054) |

## update-save: `update_save_time`

| Mode | Access | Objects | Cell | Forks | none | xmi_sidecars | ratio (95% CI) |
|---|---|--:|---|--:|--:|--:|--:|
| tessera | plain | 1,000,025 | hub_policy root, change_kind A | 2 + 2 | 2.58 ms | 4.85 ms | 1.883 (1.826–1.939) |
| tessera | plain | 1,000,025 | hub_policy root, change_kind S | 2 + 2 | 57.54 ms | 162.43 ms | 2.823 (2.728–2.919) |
| tessera | plain | 1,000,051 | hub_policy sharded, change_kind A | 2 + 2 | 2.87 ms | 5.38 ms | 1.874 (1.765–1.988) |
| tessera | plain | 1,000,051 | hub_policy sharded, change_kind S | 2 + 2 | 65.40 ms | 147.00 ms | 2.248 (2.101–2.409) |
| tessera | plain | 10,027 | hub_policy sharded, change_kind A | 2 + 2 | 2.32 ms | 3.69 ms | 1.590 (1.295–1.961) |
| tessera | plain | 10,027 | hub_policy sharded, change_kind S | 2 + 2 | 9.17 ms | 20.16 ms | 2.199 (1.588–3.069) |
| tessera | plain | 29,990 | hub_policy sharded, change_kind A | 2 + 2 | 2.44 ms | 3.72 ms | 1.522 (1.371–1.687) |
| tessera | plain | 29,990 | hub_policy sharded, change_kind S | 2 + 2 | 11.73 ms | 27.25 ms | 2.322 (2.217–2.437) |
| tessera | plain | 300,027 | hub_policy sharded, change_kind A | 2 + 2 | 2.91 ms | 4.85 ms | 1.666 (1.368–1.979) |
| tessera | plain | 300,027 | hub_policy sharded, change_kind S | 2 + 2 | 22.99 ms | 57.07 ms | 2.483 (2.342–2.630) |
| tessera | plain | 300,040 | hub_policy root, change_kind A | 2 + 2 | 2.35 ms | 4.17 ms | 1.774 (1.514–2.107) |
| tessera | plain | 300,040 | hub_policy root, change_kind S | 2 + 2 | 23.40 ms | 61.05 ms | 2.609 (2.341–2.906) |
| tessera | plain | 30,014 | hub_policy root, change_kind A | 2 + 2 | 1.84 ms | 3.28 ms | 1.781 (1.584–1.985) |
| tessera | plain | 30,014 | hub_policy root, change_kind S | 2 + 2 | 12.23 ms | 25.56 ms | 2.090 (1.962–2.230) |
| tessera | plain | 9,989 | hub_policy root, change_kind A | 2 + 2 | 1.86 ms | 2.86 ms | 1.538 (1.319–1.804) |
| tessera | plain | 9,989 | hub_policy root, change_kind S | 2 + 2 | 10.48 ms | 25.40 ms | 2.425 (1.892–3.129) |
| tessera | plain | 99,968 | hub_policy root, change_kind A | 2 + 2 | 2.00 ms | 3.48 ms | 1.737 (1.484–2.007) |
| tessera | plain | 99,968 | hub_policy root, change_kind S | 2 + 2 | 19.51 ms | 41.23 ms | 2.113 (1.926–2.302) |
| tessera | plain | 99,994 | hub_policy sharded, change_kind A | 2 + 2 | 2.52 ms | 4.44 ms | 1.762 (1.542–2.010) |
| tessera | plain | 99,994 | hub_policy sharded, change_kind S | 2 + 2 | 19.62 ms | 37.59 ms | 1.916 (1.792–2.054) |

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
| update-save | `save_time` | tessera | plain | 20 | 1.993 (1.926–2.054) | forks |
| update-save | `update_save_time` | tessera | plain | 20 | 1.986 (1.922–2.051) | forks |
| update-save | `bytes_written` | tessera | plain | 20 | 1.016 (1.016–1.016) | forks |
| update-save | `files_written` | tessera | plain | 20 | 1.000 (1.000–1.000) | forks |
| update-save | `sidecar_bytes_written` | tessera | plain | 10 | 1.139 (1.139–1.139) | forks |
| update-save | `sidecar_files_written` | tessera | plain | 10 | 1.000 (1.000–1.000) | forks |

## Slopes over model size

Theil–Sen slope of log value against log model size, per series of cells that differ only in size, under each arm, with a 95% bootstrap interval over forks within each size.

| Experiment | Metric | Mode | Access | Series | none | xmi_sidecars | difference |
|---|---|---|---|---|--:|--:|--:|
| update-save | `save_time` | tessera | plain | hub_policy root, change_kind A, heap_series equal | 0.083 (0.051–0.097) | 0.108 (0.089–0.134) | +0.026 |
| update-save | `save_time` | tessera | plain | hub_policy root, change_kind S, heap_series equal | 0.341 (0.310–0.372) | 0.384 (0.358–0.418) | +0.043 |
| update-save | `save_time` | tessera | plain | hub_policy sharded, change_kind A, heap_series equal | 0.048 (0.025–0.088) | 0.091 (0.053–0.131) | +0.043 |
| update-save | `save_time` | tessera | plain | hub_policy sharded, change_kind S, heap_series equal | 0.397 (0.315–0.439) | 0.381 (0.321–0.427) | -0.016 |
| update-save | `update_save_time` | tessera | plain | hub_policy root, change_kind A, heap_series equal | 0.087 (0.051–0.095) | 0.108 (0.089–0.134) | +0.022 |
| update-save | `update_save_time` | tessera | plain | hub_policy root, change_kind S, heap_series equal | 0.340 (0.310–0.370) | 0.384 (0.357–0.417) | +0.044 |
| update-save | `update_save_time` | tessera | plain | hub_policy sharded, change_kind A, heap_series equal | 0.048 (0.022–0.086) | 0.093 (0.056–0.131) | +0.044 |
| update-save | `update_save_time` | tessera | plain | hub_policy sharded, change_kind S, heap_series equal | 0.396 (0.314–0.438) | 0.380 (0.320–0.427) | -0.016 |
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
