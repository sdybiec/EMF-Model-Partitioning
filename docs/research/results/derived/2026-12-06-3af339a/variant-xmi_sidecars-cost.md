<!-- SPDX-License-Identifier: EPL-2.0 -->

# variant: xmi_sidecars against none, run `2026-12-06-3af339a`

Each cell ran under both, side by side. A side's value is the median over forks of each fork's median; the ratio is xmi_sidecars over none, with a 95% bootstrap interval. Written by `tools/research/paired_cost.py`.

## read-mix: `op_time_p95`

| Mode | Access | Objects | Cell | Forks | none | xmi_sidecars | ratio (95% CI) |
|---|---|--:|---|--:|--:|--:|--:|
| tessera | plain | 1,000,025 | hub_policy root, working_set 1 | 1 + 1 | 0.00 ms | 0.00 ms | 0.999 (one fork) |
| tessera | plain | 1,000,025 | hub_policy root, working_set 256 | 1 + 1 | 0.01 ms | 0.00 ms | 0.912 (one fork) |
| tessera | plain | 1,000,025 | hub_policy root, working_set 64 | 1 + 1 | 0.00 ms | 0.01 ms | 1.296 (one fork) |
| tessera | plain | 1,000,025 | hub_policy root, working_set 8 | 1 + 1 | 0.00 ms | 0.00 ms | 0.935 (one fork) |
| tessera | plain | 1,000,051 | hub_policy sharded, working_set 1 | 1 + 1 | 0.00 ms | 0.00 ms | 1.004 (one fork) |
| tessera | plain | 1,000,051 | hub_policy sharded, working_set 256 | 1 + 1 | 0.01 ms | 0.01 ms | 1.145 (one fork) |
| tessera | plain | 1,000,051 | hub_policy sharded, working_set 64 | 1 + 1 | 0.01 ms | 0.01 ms | 1.096 (one fork) |
| tessera | plain | 1,000,051 | hub_policy sharded, working_set 8 | 1 + 1 | 0.00 ms | 0.00 ms | 0.976 (one fork) |
| tessera | plain | 10,027 | hub_policy sharded, working_set 1 | 1 + 1 | 0.00 ms | 0.00 ms | 1.514 (one fork) |
| tessera | plain | 10,027 | hub_policy sharded, working_set 64 | 1 + 1 | 0.01 ms | 0.01 ms | 1.191 (one fork) |
| tessera | plain | 10,027 | hub_policy sharded, working_set 8 | 1 + 1 | 0.00 ms | 0.00 ms | 1.623 (one fork) |
| tessera | plain | 29,990 | hub_policy sharded, working_set 1 | 1 + 1 | 0.00 ms | 0.00 ms | 0.672 (one fork) |
| tessera | plain | 29,990 | hub_policy sharded, working_set 256 | 1 + 1 | 0.00 ms | 0.01 ms | 1.085 (one fork) |
| tessera | plain | 29,990 | hub_policy sharded, working_set 64 | 1 + 1 | 0.01 ms | 0.00 ms | 0.895 (one fork) |
| tessera | plain | 29,990 | hub_policy sharded, working_set 8 | 1 + 1 | 0.00 ms | 0.00 ms | 0.947 (one fork) |
| tessera | plain | 300,027 | hub_policy sharded, working_set 1 | 1 + 1 | 0.00 ms | 0.00 ms | 1.100 (one fork) |
| tessera | plain | 300,027 | hub_policy sharded, working_set 256 | 1 + 1 | 0.00 ms | 0.01 ms | 1.290 (one fork) |
| tessera | plain | 300,027 | hub_policy sharded, working_set 64 | 1 + 1 | 0.00 ms | 0.01 ms | 1.397 (one fork) |
| tessera | plain | 300,027 | hub_policy sharded, working_set 8 | 1 + 1 | 0.00 ms | 0.00 ms | 1.004 (one fork) |
| tessera | plain | 300,040 | hub_policy root, working_set 1 | 1 + 1 | 0.00 ms | 0.00 ms | 0.982 (one fork) |
| tessera | plain | 300,040 | hub_policy root, working_set 256 | 1 + 1 | 0.00 ms | 0.01 ms | 1.117 (one fork) |
| tessera | plain | 300,040 | hub_policy root, working_set 64 | 1 + 1 | 0.01 ms | 0.01 ms | 1.022 (one fork) |
| tessera | plain | 300,040 | hub_policy root, working_set 8 | 1 + 1 | 0.00 ms | 0.00 ms | 1.012 (one fork) |
| tessera | plain | 30,014 | hub_policy root, working_set 1 | 1 + 1 | 0.00 ms | 0.00 ms | 1.148 (one fork) |
| tessera | plain | 30,014 | hub_policy root, working_set 256 | 1 + 1 | 0.00 ms | 0.01 ms | 1.298 (one fork) |
| tessera | plain | 30,014 | hub_policy root, working_set 64 | 1 + 1 | 0.01 ms | 0.01 ms | 1.055 (one fork) |
| tessera | plain | 30,014 | hub_policy root, working_set 8 | 1 + 1 | 0.00 ms | 0.00 ms | 0.783 (one fork) |
| tessera | plain | 9,989 | hub_policy root, working_set 1 | 1 + 1 | 0.00 ms | 0.00 ms | 1.634 (one fork) |
| tessera | plain | 9,989 | hub_policy root, working_set 64 | 1 + 1 | 0.00 ms | 0.01 ms | 1.185 (one fork) |
| tessera | plain | 9,989 | hub_policy root, working_set 8 | 1 + 1 | 0.00 ms | 0.00 ms | 0.994 (one fork) |
| tessera | plain | 99,968 | hub_policy root, working_set 1 | 1 + 1 | 0.00 ms | 0.00 ms | 1.087 (one fork) |
| tessera | plain | 99,968 | hub_policy root, working_set 256 | 1 + 1 | 0.00 ms | 0.01 ms | 1.089 (one fork) |
| tessera | plain | 99,968 | hub_policy root, working_set 64 | 1 + 1 | 0.01 ms | 0.01 ms | 1.018 (one fork) |
| tessera | plain | 99,968 | hub_policy root, working_set 8 | 1 + 1 | 0.00 ms | 0.00 ms | 0.990 (one fork) |
| tessera | plain | 99,994 | hub_policy sharded, working_set 1 | 1 + 1 | 0.00 ms | 0.00 ms | 0.998 (one fork) |
| tessera | plain | 99,994 | hub_policy sharded, working_set 256 | 1 + 1 | 0.01 ms | 0.01 ms | 1.171 (one fork) |
| tessera | plain | 99,994 | hub_policy sharded, working_set 64 | 1 + 1 | 0.00 ms | 0.01 ms | 1.234 (one fork) |
| tessera | plain | 99,994 | hub_policy sharded, working_set 8 | 1 + 1 | 0.00 ms | 0.00 ms | 1.007 (one fork) |

## read-mix: `read_mix_time`

| Mode | Access | Objects | Cell | Forks | none | xmi_sidecars | ratio (95% CI) |
|---|---|--:|---|--:|--:|--:|--:|
| tessera | plain | 1,000,025 | hub_policy root, working_set 1 | 1 + 1 | 3.52 ms | 3.97 ms | 1.130 (one fork) |
| tessera | plain | 1,000,025 | hub_policy root, working_set 256 | 1 + 1 | 2,663.56 ms | 2,541.49 ms | 0.954 (one fork) |
| tessera | plain | 1,000,025 | hub_policy root, working_set 64 | 1 + 1 | 80.06 ms | 100.63 ms | 1.257 (one fork) |
| tessera | plain | 1,000,025 | hub_policy root, working_set 8 | 1 + 1 | 4.04 ms | 3.53 ms | 0.873 (one fork) |
| tessera | plain | 1,000,051 | hub_policy sharded, working_set 1 | 1 + 1 | 3.94 ms | 3.73 ms | 0.947 (one fork) |
| tessera | plain | 1,000,051 | hub_policy sharded, working_set 256 | 1 + 1 | 2,932.29 ms | 3,227.74 ms | 1.101 (one fork) |
| tessera | plain | 1,000,051 | hub_policy sharded, working_set 64 | 1 + 1 | 85.86 ms | 104.42 ms | 1.216 (one fork) |
| tessera | plain | 1,000,051 | hub_policy sharded, working_set 8 | 1 + 1 | 3.93 ms | 4.06 ms | 1.034 (one fork) |
| tessera | plain | 10,027 | hub_policy sharded, working_set 1 | 1 + 1 | 3.71 ms | 3.91 ms | 1.052 (one fork) |
| tessera | plain | 10,027 | hub_policy sharded, working_set 64 | 1 + 1 | 91.58 ms | 103.30 ms | 1.128 (one fork) |
| tessera | plain | 10,027 | hub_policy sharded, working_set 8 | 1 + 1 | 3.96 ms | 5.61 ms | 1.416 (one fork) |
| tessera | plain | 29,990 | hub_policy sharded, working_set 1 | 1 + 1 | 4.53 ms | 3.62 ms | 0.799 (one fork) |
| tessera | plain | 29,990 | hub_policy sharded, working_set 256 | 1 + 1 | 2,403.12 ms | 2,371.07 ms | 0.987 (one fork) |
| tessera | plain | 29,990 | hub_policy sharded, working_set 64 | 1 + 1 | 90.11 ms | 87.76 ms | 0.974 (one fork) |
| tessera | plain | 29,990 | hub_policy sharded, working_set 8 | 1 + 1 | 4.24 ms | 3.92 ms | 0.926 (one fork) |
| tessera | plain | 300,027 | hub_policy sharded, working_set 1 | 1 + 1 | 3.31 ms | 4.02 ms | 1.215 (one fork) |
| tessera | plain | 300,027 | hub_policy sharded, working_set 256 | 1 + 1 | 2,371.55 ms | 2,664.75 ms | 1.124 (one fork) |
| tessera | plain | 300,027 | hub_policy sharded, working_set 64 | 1 + 1 | 77.09 ms | 114.32 ms | 1.483 (one fork) |
| tessera | plain | 300,027 | hub_policy sharded, working_set 8 | 1 + 1 | 3.74 ms | 3.67 ms | 0.981 (one fork) |
| tessera | plain | 300,040 | hub_policy root, working_set 1 | 1 + 1 | 3.72 ms | 3.63 ms | 0.977 (one fork) |
| tessera | plain | 300,040 | hub_policy root, working_set 256 | 1 + 1 | 2,439.27 ms | 2,605.59 ms | 1.068 (one fork) |
| tessera | plain | 300,040 | hub_policy root, working_set 64 | 1 + 1 | 89.70 ms | 90.62 ms | 1.010 (one fork) |
| tessera | plain | 300,040 | hub_policy root, working_set 8 | 1 + 1 | 3.72 ms | 3.91 ms | 1.052 (one fork) |
| tessera | plain | 30,014 | hub_policy root, working_set 1 | 1 + 1 | 4.14 ms | 4.47 ms | 1.080 (one fork) |
| tessera | plain | 30,014 | hub_policy root, working_set 256 | 1 + 1 | 2,294.87 ms | 2,726.33 ms | 1.188 (one fork) |
| tessera | plain | 30,014 | hub_policy root, working_set 64 | 1 + 1 | 108.97 ms | 124.09 ms | 1.139 (one fork) |
| tessera | plain | 30,014 | hub_policy root, working_set 8 | 1 + 1 | 4.24 ms | 3.44 ms | 0.810 (one fork) |
| tessera | plain | 9,989 | hub_policy root, working_set 1 | 1 + 1 | 4.00 ms | 5.17 ms | 1.293 (one fork) |
| tessera | plain | 9,989 | hub_policy root, working_set 64 | 1 + 1 | 90.97 ms | 104.44 ms | 1.148 (one fork) |
| tessera | plain | 9,989 | hub_policy root, working_set 8 | 1 + 1 | 3.72 ms | 4.08 ms | 1.097 (one fork) |
| tessera | plain | 99,968 | hub_policy root, working_set 1 | 1 + 1 | 3.66 ms | 4.00 ms | 1.093 (one fork) |
| tessera | plain | 99,968 | hub_policy root, working_set 256 | 1 + 1 | 2,426.83 ms | 2,593.30 ms | 1.069 (one fork) |
| tessera | plain | 99,968 | hub_policy root, working_set 64 | 1 + 1 | 105.70 ms | 104.54 ms | 0.989 (one fork) |
| tessera | plain | 99,968 | hub_policy root, working_set 8 | 1 + 1 | 3.79 ms | 3.95 ms | 1.043 (one fork) |
| tessera | plain | 99,994 | hub_policy sharded, working_set 1 | 1 + 1 | 3.52 ms | 3.64 ms | 1.033 (one fork) |
| tessera | plain | 99,994 | hub_policy sharded, working_set 256 | 1 + 1 | 2,650.11 ms | 2,971.42 ms | 1.121 (one fork) |
| tessera | plain | 99,994 | hub_policy sharded, working_set 64 | 1 + 1 | 82.75 ms | 101.62 ms | 1.228 (one fork) |
| tessera | plain | 99,994 | hub_policy sharded, working_set 8 | 1 + 1 | 4.03 ms | 3.93 ms | 0.976 (one fork) |

## read-mix: `heap_retained_delta`

| Mode | Access | Objects | Cell | Forks | none | xmi_sidecars | ratio (95% CI) |
|---|---|--:|---|--:|--:|--:|--:|
| tessera | plain | 1,000,025 | hub_policy root, working_set 1 | 1 + 1 | 25,875 KiB | 25,897 KiB | 1.001 (one fork) |
| tessera | plain | 1,000,025 | hub_policy root, working_set 256 | 1 + 1 | 38,545 KiB | 38,545 KiB | 1.000 (one fork) |
| tessera | plain | 1,000,025 | hub_policy root, working_set 64 | 1 + 1 | 31,575 KiB | 31,547 KiB | 0.999 (one fork) |
| tessera | plain | 1,000,025 | hub_policy root, working_set 8 | 1 + 1 | 26,564 KiB | 26,583 KiB | 1.001 (one fork) |
| tessera | plain | 1,000,051 | hub_policy sharded, working_set 1 | 1 + 1 | 9,702 KiB | 9,727 KiB | 1.003 (one fork) |
| tessera | plain | 1,000,051 | hub_policy sharded, working_set 256 | 1 + 1 | 22,379 KiB | 22,387 KiB | 1.000 (one fork) |
| tessera | plain | 1,000,051 | hub_policy sharded, working_set 64 | 1 + 1 | 15,166 KiB | 15,198 KiB | 1.002 (one fork) |
| tessera | plain | 1,000,051 | hub_policy sharded, working_set 8 | 1 + 1 | 10,405 KiB | 10,435 KiB | 1.003 (one fork) |
| tessera | plain | 10,027 | hub_policy sharded, working_set 1 | 1 + 1 | 153 KiB | 151 KiB | 0.993 (one fork) |
| tessera | plain | 10,027 | hub_policy sharded, working_set 64 | 1 + 1 | 3,164 KiB | 3,164 KiB | 1.000 (one fork) |
| tessera | plain | 10,027 | hub_policy sharded, working_set 8 | 1 + 1 | 501 KiB | 500 KiB | 0.998 (one fork) |
| tessera | plain | 29,990 | hub_policy sharded, working_set 1 | 1 + 1 | 345 KiB | 344 KiB | 0.997 (one fork) |
| tessera | plain | 29,990 | hub_policy sharded, working_set 256 | 1 + 1 | 5,739 KiB | 5,723 KiB | 0.997 (one fork) |
| tessera | plain | 29,990 | hub_policy sharded, working_set 64 | 1 + 1 | 3,400 KiB | 3,407 KiB | 1.002 (one fork) |
| tessera | plain | 29,990 | hub_policy sharded, working_set 8 | 1 + 1 | 697 KiB | 696 KiB | 0.998 (one fork) |
| tessera | plain | 300,027 | hub_policy sharded, working_set 1 | 1 + 1 | 3,073 KiB | 3,067 KiB | 0.998 (one fork) |
| tessera | plain | 300,027 | hub_policy sharded, working_set 256 | 1 + 1 | 10,266 KiB | 10,252 KiB | 0.999 (one fork) |
| tessera | plain | 300,027 | hub_policy sharded, working_set 64 | 1 + 1 | 6,760 KiB | 6,746 KiB | 0.998 (one fork) |
| tessera | plain | 300,027 | hub_policy sharded, working_set 8 | 1 + 1 | 3,511 KiB | 3,494 KiB | 0.995 (one fork) |
| tessera | plain | 300,040 | hub_policy root, working_set 1 | 1 + 1 | 7,951 KiB | 7,948 KiB | 1.000 (one fork) |
| tessera | plain | 300,040 | hub_policy root, working_set 256 | 1 + 1 | 15,264 KiB | 15,255 KiB | 0.999 (one fork) |
| tessera | plain | 300,040 | hub_policy root, working_set 64 | 1 + 1 | 11,696 KiB | 11,633 KiB | 0.995 (one fork) |
| tessera | plain | 300,040 | hub_policy root, working_set 8 | 1 + 1 | 8,360 KiB | 8,358 KiB | 1.000 (one fork) |
| tessera | plain | 30,014 | hub_policy root, working_set 1 | 1 + 1 | 840 KiB | 839 KiB | 0.999 (one fork) |
| tessera | plain | 30,014 | hub_policy root, working_set 256 | 1 + 1 | 6,202 KiB | 6,201 KiB | 1.000 (one fork) |
| tessera | plain | 30,014 | hub_policy root, working_set 64 | 1 + 1 | 3,883 KiB | 3,887 KiB | 1.001 (one fork) |
| tessera | plain | 30,014 | hub_policy root, working_set 8 | 1 + 1 | 1,189 KiB | 1,187 KiB | 0.999 (one fork) |
| tessera | plain | 9,989 | hub_policy root, working_set 1 | 1 + 1 | 319 KiB | 318 KiB | 0.997 (one fork) |
| tessera | plain | 9,989 | hub_policy root, working_set 64 | 1 + 1 | 3,313 KiB | 3,317 KiB | 1.001 (one fork) |
| tessera | plain | 9,989 | hub_policy root, working_set 8 | 1 + 1 | 662 KiB | 661 KiB | 0.998 (one fork) |
| tessera | plain | 99,968 | hub_policy root, working_set 1 | 1 + 1 | 2,710 KiB | 2,707 KiB | 0.999 (one fork) |
| tessera | plain | 99,968 | hub_policy root, working_set 256 | 1 + 1 | 8,442 KiB | 8,432 KiB | 0.999 (one fork) |
| tessera | plain | 99,968 | hub_policy root, working_set 64 | 1 + 1 | 5,911 KiB | 5,920 KiB | 1.002 (one fork) |
| tessera | plain | 99,968 | hub_policy root, working_set 8 | 1 + 1 | 3,073 KiB | 3,067 KiB | 0.998 (one fork) |
| tessera | plain | 99,994 | hub_policy sharded, working_set 1 | 1 + 1 | 1,027 KiB | 1,025 KiB | 0.998 (one fork) |
| tessera | plain | 99,994 | hub_policy sharded, working_set 256 | 1 + 1 | 6,875 KiB | 6,856 KiB | 0.997 (one fork) |
| tessera | plain | 99,994 | hub_policy sharded, working_set 64 | 1 + 1 | 4,225 KiB | 4,227 KiB | 1.000 (one fork) |
| tessera | plain | 99,994 | hub_policy sharded, working_set 8 | 1 + 1 | 1,415 KiB | 1,413 KiB | 0.999 (one fork) |

## Pooled over cells

The geometric mean of the cells' ratios, with a 95% bootstrap interval over every cell's forks, or over the cells where a side has one fork. A cell whose value is 0 under either arm (a save that writes no sidecar) has no ratio, and is left out.

| Experiment | Metric | Mode | Access | Cells | ratio (95% CI) | Resampled |
|---|---|---|---|--:|--:|---|
| read-mix | `op_time_p95` | tessera | plain | 38 | 1.086 (1.026–1.149) | cells |
| read-mix | `read_mix_time` | tessera | plain | 38 | 1.070 (1.027–1.117) | cells |
| read-mix | `heap_retained_delta` | tessera | plain | 38 | 0.999 (0.998–1.000) | cells |

## Slopes over model size

Theil–Sen slope of log value against log model size, per series of cells that differ only in size, under each arm, with a 95% bootstrap interval over forks within each size.

| Experiment | Metric | Mode | Access | Series | none | xmi_sidecars | difference |
|---|---|---|---|---|--:|--:|--:|
| read-mix | `op_time_p95` | tessera | plain | hub_policy root, working_set 1, eviction_budget 64, heap_series equal | -0.025 (one fork) | -0.141 (one fork) | -0.116 |
| read-mix | `op_time_p95` | tessera | plain | hub_policy root, working_set 256, eviction_budget 64, heap_series equal | 0.044 (one fork) | -0.039 (one fork) | -0.083 |
| read-mix | `op_time_p95` | tessera | plain | hub_policy root, working_set 64, eviction_budget 64, heap_series equal | -0.018 (one fork) | 0.003 (one fork) | +0.021 |
| read-mix | `op_time_p95` | tessera | plain | hub_policy root, working_set 8, eviction_budget 64, heap_series equal | -0.020 (one fork) | -0.009 (one fork) | +0.011 |
| read-mix | `op_time_p95` | tessera | plain | hub_policy sharded, working_set 1, eviction_budget 64, heap_series equal | 0.005 (one fork) | -0.031 (one fork) | -0.037 |
| read-mix | `op_time_p95` | tessera | plain | hub_policy sharded, working_set 256, eviction_budget 64, heap_series equal | 0.045 (one fork) | 0.055 (one fork) | +0.010 |
| read-mix | `op_time_p95` | tessera | plain | hub_policy sharded, working_set 64, eviction_budget 64, heap_series equal | -0.014 (one fork) | -0.003 (one fork) | +0.011 |
| read-mix | `op_time_p95` | tessera | plain | hub_policy sharded, working_set 8, eviction_budget 64, heap_series equal | -0.007 (one fork) | -0.055 (one fork) | -0.048 |
| read-mix | `read_mix_time` | tessera | plain | hub_policy root, working_set 1, eviction_budget 64, heap_series equal | -0.033 (one fork) | -0.089 (one fork) | -0.056 |
| read-mix | `read_mix_time` | tessera | plain | hub_policy root, working_set 256, eviction_budget 64, heap_series equal | 0.041 (one fork) | -0.020 (one fork) | -0.061 |
| read-mix | `read_mix_time` | tessera | plain | hub_policy root, working_set 64, eviction_budget 64, heap_series equal | -0.056 (one fork) | -0.029 (one fork) | +0.027 |
| read-mix | `read_mix_time` | tessera | plain | hub_policy root, working_set 8, eviction_budget 64, heap_series equal | 0.004 (one fork) | -0.013 (one fork) | -0.017 |
| read-mix | `read_mix_time` | tessera | plain | hub_policy sharded, working_set 1, eviction_budget 64, heap_series equal | -0.028 (one fork) | 0.007 (one fork) | +0.035 |
| read-mix | `read_mix_time` | tessera | plain | hub_policy sharded, working_set 256, eviction_budget 64, heap_series equal | 0.050 (one fork) | 0.069 (one fork) | +0.019 |
| read-mix | `read_mix_time` | tessera | plain | hub_policy sharded, working_set 64, eviction_budget 64, heap_series equal | -0.029 (one fork) | 0.021 (one fork) | +0.050 |
| read-mix | `read_mix_time` | tessera | plain | hub_policy sharded, working_set 8, eviction_budget 64, heap_series equal | -0.014 (one fork) | -0.047 (one fork) | -0.033 |
| read-mix | `heap_retained_delta` | tessera | plain | hub_policy root, working_set 1, eviction_budget 64, heap_series equal | 0.975 (one fork) | 0.975 (one fork) | +0.000 |
| read-mix | `heap_retained_delta` | tessera | plain | hub_policy root, working_set 256, eviction_budget 64, heap_series equal | 0.530 (one fork) | 0.530 (one fork) | +0.000 |
| read-mix | `heap_retained_delta` | tessera | plain | hub_policy root, working_set 64, eviction_budget 64, heap_series equal | 0.484 (one fork) | 0.483 (one fork) | -0.002 |
| read-mix | `heap_retained_delta` | tessera | plain | hub_policy root, working_set 8, eviction_budget 64, heap_series equal | 0.824 (one fork) | 0.825 (one fork) | +0.000 |
| read-mix | `heap_retained_delta` | tessera | plain | hub_policy sharded, working_set 1, eviction_budget 64, heap_series equal | 0.929 (one fork) | 0.929 (one fork) | +0.001 |
| read-mix | `heap_retained_delta` | tessera | plain | hub_policy sharded, working_set 256, eviction_budget 64, heap_series equal | 0.376 (one fork) | 0.378 (one fork) | +0.001 |
| read-mix | `heap_retained_delta` | tessera | plain | hub_policy sharded, working_set 64, eviction_budget 64, heap_series equal | 0.319 (one fork) | 0.319 (one fork) | -0.001 |
| read-mix | `heap_retained_delta` | tessera | plain | hub_policy sharded, working_set 8, eviction_budget 64, heap_series equal | 0.681 (one fork) | 0.681 (one fork) | -0.000 |
