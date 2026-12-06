<!-- SPDX-License-Identifier: EPL-2.0 -->

# Bookkeeping cost, run `2026-12-05-08f9c62-2`

ADR 0015's EMF bookkeeping (dynamic EMF) against today's maps, Tessera only, at the equal heap. Each side's value is the median over forks of each fork's median; the ratio is EMF over maps, with a 95% bootstrap interval. Written by `tools/research/bookkeeping_cost.py`.

## update-save: `update_save_time`

| Access | Hub | Objects | Cell | Forks | Maps | EMF | EMF / maps (95% CI) |
|---|---|--:|---|--:|--:|--:|--:|
| emf_transaction | root | 9,989 | change A | 2 + 2 | 3.15 ms | 2.83 ms | 0.900 (0.856–0.946) |
| emf_transaction | root | 9,989 | change S | 2 + 2 | 10.34 ms | 10.14 ms | 0.981 (0.929–1.039) |
| emf_transaction | root | 30,014 | change A | 2 + 2 | 3.04 ms | 3.20 ms | 1.050 (0.999–1.101) |
| emf_transaction | root | 30,014 | change S | 2 + 2 | 13.32 ms | 13.36 ms | 1.003 (0.980–1.026) |
| emf_transaction | root | 99,968 | change A | 2 + 2 | 3.06 ms | 3.12 ms | 1.020 (0.925–1.116) |
| emf_transaction | root | 99,968 | change S | 2 + 2 | 15.99 ms | 18.80 ms | 1.175 (1.040–1.322) |
| emf_transaction | root | 300,040 | change A | 2 + 2 | 3.78 ms | 3.37 ms | 0.893 (0.797–1.007) |
| emf_transaction | root | 300,040 | change S | 2 + 2 | 23.92 ms | 24.77 ms | 1.035 (0.981–1.094) |
| emf_transaction | root | 1,000,025 | change A | 2 + 2 | 3.42 ms | 3.54 ms | 1.035 (0.983–1.089) |
| emf_transaction | root | 1,000,025 | change S | 2 + 2 | 44.55 ms | 51.36 ms | 1.153 (1.027–1.283) |
| emf_transaction | sharded | 10,027 | change A | 2 + 2 | 2.99 ms | 3.16 ms | 1.058 (0.888–1.253) |
| emf_transaction | sharded | 10,027 | change S | 2 + 2 | 10.36 ms | 9.30 ms | 0.897 (0.843–0.954) |
| emf_transaction | sharded | 29,990 | change A | 2 + 2 | 3.33 ms | 3.03 ms | 0.910 (0.776–1.085) |
| emf_transaction | sharded | 29,990 | change S | 2 + 2 | 12.29 ms | 13.88 ms | 1.130 (1.034–1.227) |
| emf_transaction | sharded | 99,994 | change A | 2 + 2 | 3.18 ms | 2.97 ms | 0.935 (0.795–1.111) |
| emf_transaction | sharded | 99,994 | change S | 2 + 2 | 16.97 ms | 17.39 ms | 1.025 (0.995–1.055) |
| emf_transaction | sharded | 300,027 | change A | 2 + 2 | 3.44 ms | 3.70 ms | 1.074 (0.976–1.183) |
| emf_transaction | sharded | 300,027 | change S | 2 + 2 | 27.12 ms | 27.72 ms | 1.022 (0.881–1.183) |
| emf_transaction | sharded | 1,000,051 | change A | 2 + 2 | 4.02 ms | 3.64 ms | 0.906 (0.859–0.956) |
| emf_transaction | sharded | 1,000,051 | change S | 2 + 2 | 55.78 ms | 53.88 ms | 0.966 (0.885–1.055) |
| plain | root | 9,989 | change A | 2 + 2 | 2.65 ms | 2.34 ms | 0.883 (0.690–1.149) |
| plain | root | 9,989 | change S | 2 + 2 | 9.15 ms | 9.19 ms | 1.005 (0.925–1.094) |
| plain | root | 30,014 | change A | 2 + 2 | 2.34 ms | 2.80 ms | 1.196 (1.040–1.359) |
| plain | root | 30,014 | change S | 2 + 2 | 11.68 ms | 12.49 ms | 1.070 (1.012–1.134) |
| plain | root | 99,968 | change A | 2 + 2 | 2.42 ms | 2.54 ms | 1.050 (0.977–1.126) |
| plain | root | 99,968 | change S | 2 + 2 | 15.22 ms | 14.71 ms | 0.967 (0.863–1.082) |
| plain | root | 300,040 | change A | 2 + 2 | 2.43 ms | 2.71 ms | 1.114 (1.006–1.246) |
| plain | root | 300,040 | change S | 2 + 2 | 20.35 ms | 22.19 ms | 1.091 (0.956–1.261) |
| plain | root | 1,000,025 | change A | 2 + 2 | 3.10 ms | 2.88 ms | 0.930 (0.811–1.069) |
| plain | root | 1,000,025 | change S | 2 + 2 | 41.94 ms | 42.25 ms | 1.007 (0.980–1.036) |
| plain | sharded | 10,027 | change A | 2 + 2 | 2.99 ms | 2.36 ms | 0.787 (0.744–0.833) |
| plain | sharded | 10,027 | change S | 2 + 2 | 8.93 ms | 9.13 ms | 1.022 (0.909–1.156) |
| plain | sharded | 29,990 | change A | 2 + 2 | 2.31 ms | 2.71 ms | 1.175 (0.881–1.469) |
| plain | sharded | 29,990 | change S | 2 + 2 | 11.26 ms | 11.71 ms | 1.040 (0.943–1.142) |
| plain | sharded | 99,994 | change A | 2 + 2 | 2.70 ms | 2.49 ms | 0.923 (0.856–0.998) |
| plain | sharded | 99,994 | change S | 2 + 2 | 14.40 ms | 16.03 ms | 1.113 (1.075–1.153) |
| plain | sharded | 300,027 | change A | 2 + 2 | 2.80 ms | 2.74 ms | 0.976 (0.929–1.026) |
| plain | sharded | 300,027 | change S | 2 + 2 | 22.36 ms | 21.25 ms | 0.950 (0.872–1.033) |
| plain | sharded | 1,000,051 | change A | 2 + 2 | 3.11 ms | 3.04 ms | 0.980 (0.909–1.061) |
| plain | sharded | 1,000,051 | change S | 2 + 2 | 41.15 ms | 42.35 ms | 1.029 (0.915–1.148) |

## update-save: `save_time`

| Access | Hub | Objects | Cell | Forks | Maps | EMF | EMF / maps (95% CI) |
|---|---|--:|---|--:|--:|--:|--:|
| emf_transaction | root | 9,989 | change A | 2 + 2 | 2.63 ms | 2.34 ms | 0.889 (0.844–0.936) |
| emf_transaction | root | 9,989 | change S | 2 + 2 | 9.69 ms | 9.36 ms | 0.966 (0.908–1.030) |
| emf_transaction | root | 30,014 | change A | 2 + 2 | 2.54 ms | 2.68 ms | 1.054 (1.005–1.105) |
| emf_transaction | root | 30,014 | change S | 2 + 2 | 12.70 ms | 12.72 ms | 1.001 (0.971–1.032) |
| emf_transaction | root | 99,968 | change A | 2 + 2 | 2.53 ms | 2.59 ms | 1.023 (0.939–1.108) |
| emf_transaction | root | 99,968 | change S | 2 + 2 | 15.37 ms | 18.12 ms | 1.179 (1.043–1.326) |
| emf_transaction | root | 300,040 | change A | 2 + 2 | 3.16 ms | 2.81 ms | 0.890 (0.801–0.999) |
| emf_transaction | root | 300,040 | change S | 2 + 2 | 23.34 ms | 24.17 ms | 1.035 (0.980–1.096) |
| emf_transaction | root | 1,000,025 | change A | 2 + 2 | 2.81 ms | 2.89 ms | 1.028 (0.963–1.097) |
| emf_transaction | root | 1,000,025 | change S | 2 + 2 | 43.96 ms | 50.61 ms | 1.151 (1.027–1.281) |
| emf_transaction | sharded | 10,027 | change A | 2 + 2 | 2.45 ms | 2.62 ms | 1.071 (0.918–1.241) |
| emf_transaction | sharded | 10,027 | change S | 2 + 2 | 9.73 ms | 8.76 ms | 0.900 (0.846–0.957) |
| emf_transaction | sharded | 29,990 | change A | 2 + 2 | 2.78 ms | 2.49 ms | 0.896 (0.759–1.075) |
| emf_transaction | sharded | 29,990 | change S | 2 + 2 | 11.73 ms | 12.98 ms | 1.107 (1.036–1.180) |
| emf_transaction | sharded | 99,994 | change A | 2 + 2 | 2.63 ms | 2.49 ms | 0.947 (0.784–1.157) |
| emf_transaction | sharded | 99,994 | change S | 2 + 2 | 16.40 ms | 16.73 ms | 1.020 (0.987–1.054) |
| emf_transaction | sharded | 300,027 | change A | 2 + 2 | 2.91 ms | 3.14 ms | 1.079 (0.983–1.187) |
| emf_transaction | sharded | 300,027 | change S | 2 + 2 | 26.60 ms | 27.08 ms | 1.018 (0.873–1.184) |
| emf_transaction | sharded | 1,000,051 | change A | 2 + 2 | 3.48 ms | 3.09 ms | 0.889 (0.828–0.953) |
| emf_transaction | sharded | 1,000,051 | change S | 2 + 2 | 55.13 ms | 53.22 ms | 0.965 (0.883–1.057) |
| plain | root | 9,989 | change A | 2 + 2 | 2.62 ms | 2.32 ms | 0.884 (0.693–1.148) |
| plain | root | 9,989 | change S | 2 + 2 | 9.09 ms | 9.13 ms | 1.004 (0.927–1.091) |
| plain | root | 30,014 | change A | 2 + 2 | 2.30 ms | 2.77 ms | 1.203 (1.048–1.364) |
| plain | root | 30,014 | change S | 2 + 2 | 11.63 ms | 12.44 ms | 1.070 (1.014–1.132) |
| plain | root | 99,968 | change A | 2 + 2 | 2.39 ms | 2.51 ms | 1.046 (0.971–1.126) |
| plain | root | 99,968 | change S | 2 + 2 | 15.17 ms | 14.67 ms | 0.967 (0.864–1.083) |
| plain | root | 300,040 | change A | 2 + 2 | 2.41 ms | 2.67 ms | 1.111 (1.003–1.243) |
| plain | root | 300,040 | change S | 2 + 2 | 20.31 ms | 22.15 ms | 1.091 (0.955–1.262) |
| plain | root | 1,000,025 | change A | 2 + 2 | 3.05 ms | 2.85 ms | 0.933 (0.818–1.067) |
| plain | root | 1,000,025 | change S | 2 + 2 | 41.88 ms | 42.21 ms | 1.008 (0.980–1.036) |
| plain | sharded | 10,027 | change A | 2 + 2 | 2.96 ms | 2.34 ms | 0.790 (0.745–0.838) |
| plain | sharded | 10,027 | change S | 2 + 2 | 8.87 ms | 9.08 ms | 1.024 (0.909–1.158) |
| plain | sharded | 29,990 | change A | 2 + 2 | 2.29 ms | 2.69 ms | 1.177 (0.881–1.473) |
| plain | sharded | 29,990 | change S | 2 + 2 | 11.21 ms | 11.66 ms | 1.040 (0.942–1.142) |
| plain | sharded | 99,994 | change A | 2 + 2 | 2.67 ms | 2.46 ms | 0.920 (0.847–1.000) |
| plain | sharded | 99,994 | change S | 2 + 2 | 14.35 ms | 15.99 ms | 1.114 (1.075–1.154) |
| plain | sharded | 300,027 | change A | 2 + 2 | 2.78 ms | 2.70 ms | 0.973 (0.924–1.025) |
| plain | sharded | 300,027 | change S | 2 + 2 | 22.31 ms | 21.22 ms | 0.951 (0.873–1.035) |
| plain | sharded | 1,000,051 | change A | 2 + 2 | 3.07 ms | 2.99 ms | 0.974 (0.904–1.055) |
| plain | sharded | 1,000,051 | change S | 2 + 2 | 41.11 ms | 42.28 ms | 1.028 (0.915–1.148) |

## Pooled over cells

The geometric mean of the cells' ratios, with a 95% bootstrap interval that resamples every cell's forks at once, or, where a cell has one fork a side, the cells.

| Experiment | Metric | Access | Cells | EMF / maps (95% CI) | Resampled |
|---|---|---|--:|--:|---|
| update-save | `update_save_time` | emf_transaction | 20 | 1.005 (0.981–1.030) | forks |
| update-save | `update_save_time` | plain | 20 | 1.011 (0.978–1.042) | forks |
| update-save | `save_time` | emf_transaction | 20 | 1.002 (0.978–1.026) | forks |
| update-save | `save_time` | plain | 20 | 1.011 (0.980–1.043) | forks |
