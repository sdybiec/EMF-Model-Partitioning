<!-- SPDX-License-Identifier: EPL-2.0 -->

# variant: xmi_sidecars against none, run `2026-12-06-5b1cf7a`

Each cell ran under both, side by side. A side's value is the median over forks of each fork's median; the ratio is xmi_sidecars over none, with a 95% bootstrap interval. Written by `tools/research/paired_cost.py`.

## cold-start: `open_first_access_time`

| Mode | Access | Objects | Cell | Forks | none | xmi_sidecars | ratio (95% CI) |
|---|---|--:|---|--:|--:|--:|--:|
| tessera | plain | 1,000,025 | hub_policy root | 5 + 5 | 701.62 ms | 735.67 ms | 1.049 (0.844–1.276) |
| tessera | plain | 1,000,051 | hub_policy sharded | 5 + 5 | 273.17 ms | 300.53 ms | 1.100 (0.658–1.491) |
| tessera | plain | 10,027 | hub_policy sharded | 5 + 5 | 72.56 ms | 84.38 ms | 1.163 (0.846–1.642) |
| tessera | plain | 29,990 | hub_policy sharded | 5 + 5 | 85.25 ms | 104.51 ms | 1.226 (0.792–1.675) |
| tessera | plain | 3,000,020 | hub_policy sharded | 5 + 5 | 532.34 ms | 531.34 ms | 0.998 (0.776–1.168) |
| tessera | plain | 300,027 | hub_policy sharded | 5 + 5 | 167.51 ms | 195.28 ms | 1.166 (0.909–1.441) |
| tessera | plain | 300,040 | hub_policy root | 5 + 5 | 353.36 ms | 369.85 ms | 1.047 (0.912–1.398) |
| tessera | plain | 30,014 | hub_policy root | 5 + 5 | 144.18 ms | 172.31 ms | 1.195 (0.957–1.566) |
| tessera | plain | 9,989 | hub_policy root | 5 + 5 | 115.43 ms | 111.37 ms | 0.965 (0.804–1.322) |
| tessera | plain | 99,968 | hub_policy root | 5 + 5 | 181.20 ms | 207.92 ms | 1.147 (0.892–1.406) |
| tessera | plain | 99,994 | hub_policy sharded | 5 + 5 | 121.18 ms | 169.61 ms | 1.400 (0.717–1.827) |

## cold-start: `heap_retained_delta`

| Mode | Access | Objects | Cell | Forks | none | xmi_sidecars | ratio (95% CI) |
|---|---|--:|---|--:|--:|--:|--:|
| tessera | plain | 1,000,025 | hub_policy root | 5 + 5 | 26,263 KiB | 26,301 KiB | 1.001 (0.999–1.006) |
| tessera | plain | 1,000,051 | hub_policy sharded | 5 + 5 | 10,031 KiB | 10,024 KiB | 0.999 (0.998–1.001) |
| tessera | plain | 10,027 | hub_policy sharded | 5 + 5 | 275 KiB | 282 KiB | 1.023 (1.021–1.023) |
| tessera | plain | 29,990 | hub_policy sharded | 5 + 5 | 470 KiB | 476 KiB | 1.014 (1.013–1.014) |
| tessera | plain | 3,000,020 | hub_policy sharded | 5 + 5 | 30,543 KiB | 30,085 KiB | 0.985 (0.974–1.020) |
| tessera | plain | 300,027 | hub_policy sharded | 5 + 5 | 3,311 KiB | 3,322 KiB | 1.003 (1.001–1.020) |
| tessera | plain | 300,040 | hub_policy root | 5 + 5 | 8,182 KiB | 8,198 KiB | 1.002 (0.998–1.009) |
| tessera | plain | 30,014 | hub_policy root | 5 + 5 | 964 KiB | 970 KiB | 1.007 (1.006–1.009) |
| tessera | plain | 9,989 | hub_policy root | 5 + 5 | 441 KiB | 448 KiB | 1.014 (0.998–1.015) |
| tessera | plain | 99,968 | hub_policy root | 5 + 5 | 2,885 KiB | 2,888 KiB | 1.001 (1.000–1.002) |
| tessera | plain | 99,994 | hub_policy sharded | 5 + 5 | 1,184 KiB | 1,190 KiB | 1.005 (1.005–1.006) |

## Pooled over cells

The geometric mean of the cells' ratios, with a 95% bootstrap interval over every cell's forks, or over the cells where a side has one fork. A cell whose value is 0 under either arm (a save that writes no sidecar) has no ratio, and is left out.

| Experiment | Metric | Mode | Access | Cells | ratio (95% CI) | Resampled |
|---|---|---|---|--:|--:|---|
| cold-start | `open_first_access_time` | tessera | plain | 11 | 1.127 (1.014–1.222) | forks |
| cold-start | `heap_retained_delta` | tessera | plain | 11 | 1.005 (1.004–1.009) | forks |

## Slopes over model size

Theil–Sen slope of log value against log model size, per series of cells that differ only in size, under each arm, with a 95% bootstrap interval over forks within each size.

| Experiment | Metric | Mode | Access | Series | none | xmi_sidecars | difference |
|---|---|---|---|---|--:|--:|--:|
| cold-start | `open_first_access_time` | tessera | plain | hub_policy root, heap_series equal | 0.394 (0.354–0.444) | 0.404 (0.370–0.433) | +0.010 |
| cold-start | `open_first_access_time` | tessera | plain | hub_policy sharded, heap_series equal | 0.340 (0.305–0.369) | 0.309 (0.277–0.344) | -0.030 |
| cold-start | `heap_retained_delta` | tessera | plain | hub_policy root, heap_series equal | 0.920 (0.919–0.921) | 0.916 (0.916–0.917) | -0.003 |
| cold-start | `heap_retained_delta` | tessera | plain | hub_policy sharded, heap_series equal | 0.873 (0.872–0.873) | 0.869 (0.869–0.869) | -0.004 |
