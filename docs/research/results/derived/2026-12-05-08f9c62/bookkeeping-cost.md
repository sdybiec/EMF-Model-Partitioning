<!-- SPDX-License-Identifier: EPL-2.0 -->

# Bookkeeping cost, run `2026-12-05-08f9c62`

ADR 0015's EMF bookkeeping (dynamic EMF) against today's maps, Tessera only, at the equal heap. Each side's value is the median over forks of each fork's median; the ratio is EMF over maps, with a 95% bootstrap interval. Written by `tools/research/bookkeeping_cost.py`.

## cold-start: `open_first_access_time`

| Access | Hub | Objects | Cell | Forks | Maps | EMF | EMF / maps (95% CI) |
|---|---|--:|---|--:|--:|--:|--:|
| emf_transaction | root | 9,989 | – | 5 + 5 | 136.23 ms | 135.96 ms | 0.998 (0.756–1.228) |
| emf_transaction | root | 30,014 | – | 5 + 5 | 167.23 ms | 178.01 ms | 1.064 (1.002–1.431) |
| emf_transaction | root | 99,968 | – | 5 + 5 | 264.62 ms | 249.73 ms | 0.944 (0.792–1.226) |
| emf_transaction | root | 300,040 | – | 5 + 5 | 348.85 ms | 378.51 ms | 1.085 (0.846–1.453) |
| emf_transaction | root | 1,000,025 | – | 5 + 5 | 734.27 ms | 767.62 ms | 1.045 (0.883–1.131) |
| emf_transaction | sharded | 10,027 | – | 5 + 5 | 102.13 ms | 79.71 ms | 0.781 (0.612–1.212) |
| emf_transaction | sharded | 29,990 | – | 5 + 5 | 107.11 ms | 126.83 ms | 1.184 (0.932–1.389) |
| emf_transaction | sharded | 99,994 | – | 5 + 5 | 170.00 ms | 162.57 ms | 0.956 (0.767–1.155) |
| emf_transaction | sharded | 300,027 | – | 5 + 5 | 205.84 ms | 230.11 ms | 1.118 (0.740–1.431) |
| emf_transaction | sharded | 1,000,051 | – | 5 + 5 | 331.34 ms | 347.61 ms | 1.049 (0.855–1.249) |
| emf_transaction | sharded | 3,000,020 | – | 5 + 5 | 527.04 ms | 543.55 ms | 1.031 (0.834–1.452) |
| plain | root | 9,989 | – | 5 + 5 | 112.78 ms | 118.11 ms | 1.047 (0.797–1.419) |
| plain | root | 30,014 | – | 5 + 5 | 127.97 ms | 140.87 ms | 1.101 (0.820–1.274) |
| plain | root | 99,968 | – | 5 + 5 | 204.25 ms | 194.60 ms | 0.953 (0.664–1.266) |
| plain | root | 300,040 | – | 5 + 5 | 320.01 ms | 340.94 ms | 1.065 (0.779–1.611) |
| plain | root | 1,000,025 | – | 5 + 5 | 668.01 ms | 683.17 ms | 1.023 (0.914–1.123) |
| plain | sharded | 10,027 | – | 5 + 5 | 71.19 ms | 66.37 ms | 0.932 (0.635–1.314) |
| plain | sharded | 29,990 | – | 5 + 5 | 91.09 ms | 97.39 ms | 1.069 (0.782–1.378) |
| plain | sharded | 99,994 | – | 5 + 5 | 143.16 ms | 140.59 ms | 0.982 (0.942–1.130) |
| plain | sharded | 300,027 | – | 5 + 5 | 211.99 ms | 188.73 ms | 0.890 (0.711–1.226) |
| plain | sharded | 1,000,051 | – | 5 + 5 | 269.25 ms | 331.43 ms | 1.231 (0.919–1.437) |
| plain | sharded | 3,000,020 | – | 5 + 5 | 525.92 ms | 553.47 ms | 1.052 (0.844–1.376) |

## cold-start: `heap_retained_delta`

| Access | Hub | Objects | Cell | Forks | Maps | EMF | EMF / maps (95% CI) | EMF − maps |
|---|---|--:|---|--:|--:|--:|--:|--:|
| emf_transaction | root | 9,989 | – | 5 + 5 | 553 KiB | 563 KiB | 1.017 (1.017–1.017) | +9 KiB |
| emf_transaction | root | 30,014 | – | 5 + 5 | 1,073 KiB | 1,104 KiB | 1.029 (1.027–1.029) | +31 KiB |
| emf_transaction | root | 99,968 | – | 5 + 5 | 2,960 KiB | 3,070 KiB | 1.037 (1.025–1.049) | +110 KiB |
| emf_transaction | root | 300,040 | – | 5 + 5 | 8,329 KiB | 8,598 KiB | 1.032 (1.025–1.042) | +270 KiB |
| emf_transaction | root | 1,000,025 | – | 5 + 5 | 26,500 KiB | 27,340 KiB | 1.032 (1.030–1.043) | +839 KiB |
| emf_transaction | sharded | 10,027 | – | 5 + 5 | 386 KiB | 392 KiB | 1.016 (1.015–1.025) | +6 KiB |
| emf_transaction | sharded | 29,990 | – | 5 + 5 | 581 KiB | 611 KiB | 1.053 (1.053–1.054) | +31 KiB |
| emf_transaction | sharded | 99,994 | – | 5 + 5 | 1,296 KiB | 1,398 KiB | 1.079 (1.078–1.079) | +102 KiB |
| emf_transaction | sharded | 300,027 | – | 5 + 5 | 3,399 KiB | 3,714 KiB | 1.093 (1.092–1.093) | +316 KiB |
| emf_transaction | sharded | 1,000,051 | – | 5 + 5 | 10,189 KiB | 11,207 KiB | 1.100 (1.097–1.107) | +1,018 KiB |
| emf_transaction | sharded | 3,000,020 | – | 5 + 5 | 30,135 KiB | 33,281 KiB | 1.104 (1.103–1.132) | +3,146 KiB |
| plain | root | 9,989 | – | 5 + 5 | 419 KiB | 426 KiB | 1.017 (1.015–1.018) | +7 KiB |
| plain | root | 30,014 | – | 5 + 5 | 939 KiB | 967 KiB | 1.030 (1.028–1.030) | +28 KiB |
| plain | root | 99,968 | – | 5 + 5 | 2,840 KiB | 2,938 KiB | 1.034 (1.033–1.049) | +98 KiB |
| plain | root | 300,040 | – | 5 + 5 | 8,158 KiB | 8,470 KiB | 1.038 (1.033–1.045) | +312 KiB |
| plain | root | 1,000,025 | – | 5 + 5 | 26,307 KiB | 27,197 KiB | 1.034 (1.031–1.036) | +890 KiB |
| plain | sharded | 10,027 | – | 5 + 5 | 253 KiB | 260 KiB | 1.027 (1.025–1.029) | +7 KiB |
| plain | sharded | 29,990 | – | 5 + 5 | 446 KiB | 474 KiB | 1.062 (1.061–1.063) | +28 KiB |
| plain | sharded | 99,994 | – | 5 + 5 | 1,198 KiB | 1,296 KiB | 1.081 (1.080–1.082) | +97 KiB |
| plain | sharded | 300,027 | – | 5 + 5 | 3,266 KiB | 3,574 KiB | 1.094 (1.092–1.095) | +308 KiB |
| plain | sharded | 1,000,051 | – | 5 + 5 | 10,032 KiB | 11,073 KiB | 1.104 (1.099–1.109) | +1,042 KiB |
| plain | sharded | 3,000,020 | – | 5 + 5 | 29,999 KiB | 33,143 KiB | 1.105 (1.078–1.123) | +3,145 KiB |

## Pooled over cells

The geometric mean of the cells' ratios, with a 95% bootstrap interval that resamples every cell's forks at once, or, where a cell has one fork a side, the cells.

| Experiment | Metric | Access | Cells | EMF / maps (95% CI) | Resampled |
|---|---|---|--:|--:|---|
| cold-start | `open_first_access_time` | emf_transaction | 11 | 1.018 (0.952–1.101) | forks |
| cold-start | `open_first_access_time` | plain | 11 | 1.028 (0.956–1.122) | forks |
| cold-start | `heap_retained_delta` | emf_transaction | 11 | 1.053 (1.052–1.057) | forks |
| cold-start | `heap_retained_delta` | plain | 11 | 1.056 (1.054–1.058) | forks |
