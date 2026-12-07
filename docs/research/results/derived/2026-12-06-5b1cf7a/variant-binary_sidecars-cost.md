<!-- SPDX-License-Identifier: EPL-2.0 -->

# variant: binary_sidecars against none, run `2026-12-06-5b1cf7a`

Each cell ran under both, side by side. A side's value is the median over forks of each fork's median; the ratio is binary_sidecars over none, with a 95% bootstrap interval. Written by `tools/research/paired_cost.py`.

## cold-start: `open_first_access_time`

| Mode | Access | Objects | Cell | Forks | none | binary_sidecars | ratio (95% CI) |
|---|---|--:|---|--:|--:|--:|--:|
| tessera | plain | 1,000,025 | hub_policy root | 5 + 5 | 701.62 ms | 693.85 ms | 0.989 (0.794–1.285) |
| tessera | plain | 1,000,051 | hub_policy sharded | 5 + 5 | 273.17 ms | 296.81 ms | 1.087 (0.650–1.346) |
| tessera | plain | 10,027 | hub_policy sharded | 5 + 5 | 72.56 ms | 71.53 ms | 0.986 (0.859–1.218) |
| tessera | plain | 29,990 | hub_policy sharded | 5 + 5 | 85.25 ms | 86.37 ms | 1.013 (0.736–1.353) |
| tessera | plain | 3,000,020 | hub_policy sharded | 5 + 5 | 532.34 ms | 518.36 ms | 0.974 (0.757–1.384) |
| tessera | plain | 300,027 | hub_policy sharded | 5 + 5 | 167.51 ms | 162.81 ms | 0.972 (0.758–1.141) |
| tessera | plain | 300,040 | hub_policy root | 5 + 5 | 353.36 ms | 296.10 ms | 0.838 (0.703–1.099) |
| tessera | plain | 30,014 | hub_policy root | 5 + 5 | 144.18 ms | 158.52 ms | 1.099 (0.952–1.473) |
| tessera | plain | 9,989 | hub_policy root | 5 + 5 | 115.43 ms | 104.78 ms | 0.908 (0.718–1.243) |
| tessera | plain | 99,968 | hub_policy root | 5 + 5 | 181.20 ms | 236.18 ms | 1.303 (0.846–1.513) |
| tessera | plain | 99,994 | hub_policy sharded | 5 + 5 | 121.18 ms | 156.28 ms | 1.290 (0.745–1.573) |

## cold-start: `heap_retained_delta`

| Mode | Access | Objects | Cell | Forks | none | binary_sidecars | ratio (95% CI) |
|---|---|--:|---|--:|--:|--:|--:|
| tessera | plain | 1,000,025 | hub_policy root | 5 + 5 | 26,263 KiB | 26,320 KiB | 1.002 (0.999–1.005) |
| tessera | plain | 1,000,051 | hub_policy sharded | 5 + 5 | 10,031 KiB | 10,062 KiB | 1.003 (1.000–1.008) |
| tessera | plain | 10,027 | hub_policy sharded | 5 + 5 | 275 KiB | 299 KiB | 1.085 (1.084–1.086) |
| tessera | plain | 29,990 | hub_policy sharded | 5 + 5 | 470 KiB | 493 KiB | 1.049 (1.049–1.049) |
| tessera | plain | 3,000,020 | hub_policy sharded | 5 + 5 | 30,543 KiB | 30,118 KiB | 0.986 (0.975–1.008) |
| tessera | plain | 300,027 | hub_policy sharded | 5 + 5 | 3,311 KiB | 3,338 KiB | 1.008 (1.008–1.012) |
| tessera | plain | 300,040 | hub_policy root | 5 + 5 | 8,182 KiB | 8,203 KiB | 1.003 (1.001–1.009) |
| tessera | plain | 30,014 | hub_policy root | 5 + 5 | 964 KiB | 987 KiB | 1.025 (1.024–1.026) |
| tessera | plain | 9,989 | hub_policy root | 5 + 5 | 441 KiB | 458 KiB | 1.038 (1.037–1.053) |
| tessera | plain | 99,968 | hub_policy root | 5 + 5 | 2,885 KiB | 2,902 KiB | 1.006 (0.994–1.007) |
| tessera | plain | 99,994 | hub_policy sharded | 5 + 5 | 1,184 KiB | 1,207 KiB | 1.020 (1.019–1.020) |

## Pooled over cells

The geometric mean of the cells' ratios, with a 95% bootstrap interval over every cell's forks, or over the cells where a side has one fork. A cell whose value is 0 under either arm (a save that writes no sidecar) has no ratio, and is left out.

| Experiment | Metric | Mode | Access | Cells | ratio (95% CI) | Resampled |
|---|---|---|---|--:|--:|---|
| cold-start | `open_first_access_time` | tessera | plain | 11 | 1.033 (0.933–1.109) | forks |
| cold-start | `heap_retained_delta` | tessera | plain | 11 | 1.020 (1.018–1.023) | forks |

## Slopes over model size

Theil–Sen slope of log value against log model size, per series of cells that differ only in size, under each arm, with a 95% bootstrap interval over forks within each size.

| Experiment | Metric | Mode | Access | Series | none | binary_sidecars | difference |
|---|---|---|---|---|--:|--:|--:|
| cold-start | `open_first_access_time` | tessera | plain | hub_policy root, heap_series equal | 0.394 (0.354–0.444) | 0.362 (0.332–0.408) | -0.032 |
| cold-start | `open_first_access_time` | tessera | plain | hub_policy sharded, heap_series equal | 0.340 (0.305–0.369) | 0.338 (0.314–0.359) | -0.002 |
| cold-start | `heap_retained_delta` | tessera | plain | hub_policy root, heap_series equal | 0.920 (0.919–0.921) | 0.908 (0.907–0.908) | -0.012 |
| cold-start | `heap_retained_delta` | tessera | plain | hub_policy sharded, heap_series equal | 0.873 (0.872–0.873) | 0.860 (0.859–0.861) | -0.013 |
