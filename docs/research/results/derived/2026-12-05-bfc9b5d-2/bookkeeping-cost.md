<!-- SPDX-License-Identifier: EPL-2.0 -->

# Bookkeeping cost, run `2026-12-05-bfc9b5d-2`

ADR 0015's EMF bookkeeping (dynamic EMF) against today's maps, Tessera only, at the equal heap. Each side's value is the median over forks of each fork's median; the ratio is EMF over maps, with a 95% bootstrap interval. Written by `tools/research/bookkeeping_cost.py`.

## update-save: `update_save_time`

| Access | Hub | Objects | Change | Forks | Maps | EMF | EMF / maps (95% CI) |
|---|---|--:|---|--:|--:|--:|--:|
| emf_transaction | root | 9,989 | A | 5 + 5 | 3.10 ms | 3.22 ms | 1.040 (0.850–1.257) |
| emf_transaction | root | 9,989 | S | 5 + 5 | 9.80 ms | 9.54 ms | 0.974 (0.877–1.206) |
| emf_transaction | root | 30,014 | A | 5 + 5 | 3.02 ms | 3.38 ms | 1.121 (0.953–1.410) |
| emf_transaction | root | 30,014 | S | 5 + 5 | 13.63 ms | 13.46 ms | 0.988 (0.936–1.038) |
| emf_transaction | root | 99,968 | A | 5 + 5 | 3.41 ms | 3.09 ms | 0.907 (0.855–1.166) |
| emf_transaction | root | 99,968 | S | 5 + 5 | 17.12 ms | 16.72 ms | 0.976 (0.778–1.326) |
| emf_transaction | root | 300,040 | A | 5 + 5 | 3.40 ms | 3.28 ms | 0.965 (0.897–1.068) |
| emf_transaction | root | 300,040 | S | 5 + 5 | 24.20 ms | 23.51 ms | 0.972 (0.849–1.214) |
| emf_transaction | root | 1,000,025 | A | 5 + 5 | 3.57 ms | 3.35 ms | 0.936 (0.784–1.022) |
| emf_transaction | root | 1,000,025 | S | 5 + 5 | 47.29 ms | 48.89 ms | 1.034 (0.976–1.139) |
| emf_transaction | sharded | 10,027 | A | 5 + 5 | 3.32 ms | 3.41 ms | 1.025 (0.776–1.159) |
| emf_transaction | sharded | 10,027 | S | 5 + 5 | 9.19 ms | 9.91 ms | 1.079 (0.957–1.298) |
| emf_transaction | sharded | 29,990 | A | 5 + 5 | 3.64 ms | 3.15 ms | 0.866 (0.694–1.043) |
| emf_transaction | sharded | 29,990 | S | 5 + 5 | 12.31 ms | 14.94 ms | 1.213 (0.992–1.333) |
| emf_transaction | sharded | 99,994 | A | 5 + 5 | 3.43 ms | 3.22 ms | 0.940 (0.860–1.074) |
| emf_transaction | sharded | 99,994 | S | 5 + 5 | 18.36 ms | 17.10 ms | 0.931 (0.806–1.159) |
| emf_transaction | sharded | 300,027 | A | 5 + 5 | 3.63 ms | 3.74 ms | 1.030 (0.853–1.332) |
| emf_transaction | sharded | 300,027 | S | 5 + 5 | 27.82 ms | 28.22 ms | 1.014 (0.936–1.275) |
| emf_transaction | sharded | 1,000,051 | A | 5 + 5 | 4.03 ms | 4.10 ms | 1.018 (0.937–1.248) |
| emf_transaction | sharded | 1,000,051 | S | 5 + 5 | 55.25 ms | 58.33 ms | 1.056 (0.819–1.142) |
| plain | root | 9,989 | A | 5 + 5 | 2.41 ms | 2.41 ms | 0.997 (0.839–1.139) |
| plain | root | 9,989 | S | 5 + 5 | 8.30 ms | 9.36 ms | 1.128 (1.016–1.276) |
| plain | root | 30,014 | A | 5 + 5 | 2.45 ms | 2.44 ms | 0.996 (0.692–1.360) |
| plain | root | 30,014 | S | 5 + 5 | 11.47 ms | 11.48 ms | 1.000 (0.964–1.080) |
| plain | root | 99,968 | A | 5 + 5 | 2.40 ms | 2.67 ms | 1.114 (0.981–1.302) |
| plain | root | 99,968 | S | 5 + 5 | 16.35 ms | 14.46 ms | 0.884 (0.823–0.946) |
| plain | root | 300,040 | A | 5 + 5 | 2.52 ms | 2.51 ms | 0.995 (0.853–1.147) |
| plain | root | 300,040 | S | 5 + 5 | 23.43 ms | 23.45 ms | 1.001 (0.845–1.240) |
| plain | root | 1,000,025 | A | 5 + 5 | 2.88 ms | 2.80 ms | 0.972 (0.818–1.171) |
| plain | root | 1,000,025 | S | 5 + 5 | 47.86 ms | 44.14 ms | 0.922 (0.797–1.078) |
| plain | sharded | 10,027 | A | 5 + 5 | 2.59 ms | 2.59 ms | 0.999 (0.941–1.195) |
| plain | sharded | 10,027 | S | 5 + 5 | 9.26 ms | 8.32 ms | 0.898 (0.713–1.111) |
| plain | sharded | 29,990 | A | 5 + 5 | 2.49 ms | 2.29 ms | 0.921 (0.646–1.147) |
| plain | sharded | 29,990 | S | 5 + 5 | 11.53 ms | 12.48 ms | 1.083 (0.943–1.219) |
| plain | sharded | 99,994 | A | 5 + 5 | 2.49 ms | 2.50 ms | 1.004 (0.844–1.250) |
| plain | sharded | 99,994 | S | 5 + 5 | 15.01 ms | 15.09 ms | 1.005 (0.950–1.067) |
| plain | sharded | 300,027 | A | 5 + 5 | 2.92 ms | 2.87 ms | 0.982 (0.903–1.071) |
| plain | sharded | 300,027 | S | 5 + 5 | 23.00 ms | 22.73 ms | 0.988 (0.879–1.046) |
| plain | sharded | 1,000,051 | A | 5 + 5 | 3.09 ms | 3.01 ms | 0.975 (0.734–1.083) |
| plain | sharded | 1,000,051 | S | 5 + 5 | 41.65 ms | 45.51 ms | 1.093 (0.913–1.261) |

## update-save: `save_time`

| Access | Hub | Objects | Change | Forks | Maps | EMF | EMF / maps (95% CI) |
|---|---|--:|---|--:|--:|--:|--:|
| emf_transaction | root | 9,989 | A | 5 + 5 | 2.43 ms | 2.66 ms | 1.094 (0.836–1.259) |
| emf_transaction | root | 9,989 | S | 5 + 5 | 9.13 ms | 8.81 ms | 0.965 (0.864–1.215) |
| emf_transaction | root | 30,014 | A | 5 + 5 | 2.45 ms | 2.72 ms | 1.109 (0.983–1.376) |
| emf_transaction | root | 30,014 | S | 5 + 5 | 12.91 ms | 12.83 ms | 0.993 (0.943–1.034) |
| emf_transaction | root | 99,968 | A | 5 + 5 | 2.83 ms | 2.57 ms | 0.908 (0.858–1.140) |
| emf_transaction | root | 99,968 | S | 5 + 5 | 16.47 ms | 16.15 ms | 0.981 (0.783–1.334) |
| emf_transaction | root | 300,040 | A | 5 + 5 | 2.87 ms | 2.70 ms | 0.943 (0.882–1.037) |
| emf_transaction | root | 300,040 | S | 5 + 5 | 23.35 ms | 22.79 ms | 0.976 (0.842–1.234) |
| emf_transaction | root | 1,000,025 | A | 5 + 5 | 3.04 ms | 2.82 ms | 0.927 (0.770–0.996) |
| emf_transaction | root | 1,000,025 | S | 5 + 5 | 46.61 ms | 48.30 ms | 1.036 (0.975–1.136) |
| emf_transaction | sharded | 10,027 | A | 5 + 5 | 2.82 ms | 2.77 ms | 0.985 (0.744–1.172) |
| emf_transaction | sharded | 10,027 | S | 5 + 5 | 8.58 ms | 9.33 ms | 1.088 (0.962–1.289) |
| emf_transaction | sharded | 29,990 | A | 5 + 5 | 3.05 ms | 2.61 ms | 0.856 (0.660–1.048) |
| emf_transaction | sharded | 29,990 | S | 5 + 5 | 11.80 ms | 14.31 ms | 1.212 (0.997–1.349) |
| emf_transaction | sharded | 99,994 | A | 5 + 5 | 2.83 ms | 2.69 ms | 0.951 (0.860–1.043) |
| emf_transaction | sharded | 99,994 | S | 5 + 5 | 17.69 ms | 16.55 ms | 0.936 (0.821–1.167) |
| emf_transaction | sharded | 300,027 | A | 5 + 5 | 3.08 ms | 3.22 ms | 1.045 (0.905–1.350) |
| emf_transaction | sharded | 300,027 | S | 5 + 5 | 27.20 ms | 27.58 ms | 1.014 (0.932–1.262) |
| emf_transaction | sharded | 1,000,051 | A | 5 + 5 | 3.35 ms | 3.52 ms | 1.052 (0.971–1.209) |
| emf_transaction | sharded | 1,000,051 | S | 5 + 5 | 54.58 ms | 57.71 ms | 1.057 (0.820–1.143) |
| plain | root | 9,989 | A | 5 + 5 | 2.39 ms | 2.39 ms | 0.999 (0.839–1.146) |
| plain | root | 9,989 | S | 5 + 5 | 8.23 ms | 9.29 ms | 1.128 (1.017–1.282) |
| plain | root | 30,014 | A | 5 + 5 | 2.43 ms | 2.42 ms | 0.995 (0.692–1.355) |
| plain | root | 30,014 | S | 5 + 5 | 11.44 ms | 11.43 ms | 1.000 (0.965–1.077) |
| plain | root | 99,968 | A | 5 + 5 | 2.38 ms | 2.64 ms | 1.113 (0.980–1.309) |
| plain | root | 99,968 | S | 5 + 5 | 16.30 ms | 14.40 ms | 0.883 (0.825–0.945) |
| plain | root | 300,040 | A | 5 + 5 | 2.49 ms | 2.49 ms | 0.999 (0.854–1.150) |
| plain | root | 300,040 | S | 5 + 5 | 23.39 ms | 23.42 ms | 1.001 (0.847–1.240) |
| plain | root | 1,000,025 | A | 5 + 5 | 2.84 ms | 2.75 ms | 0.967 (0.811–1.174) |
| plain | root | 1,000,025 | S | 5 + 5 | 47.81 ms | 44.10 ms | 0.922 (0.797–1.078) |
| plain | sharded | 10,027 | A | 5 + 5 | 2.55 ms | 2.56 ms | 1.006 (0.944–1.205) |
| plain | sharded | 10,027 | S | 5 + 5 | 9.21 ms | 8.26 ms | 0.897 (0.716–1.109) |
| plain | sharded | 29,990 | A | 5 + 5 | 2.47 ms | 2.27 ms | 0.921 (0.649–1.146) |
| plain | sharded | 29,990 | S | 5 + 5 | 11.48 ms | 12.44 ms | 1.083 (0.942–1.218) |
| plain | sharded | 99,994 | A | 5 + 5 | 2.46 ms | 2.47 ms | 1.004 (0.847–1.247) |
| plain | sharded | 99,994 | S | 5 + 5 | 14.96 ms | 15.05 ms | 1.006 (0.951–1.069) |
| plain | sharded | 300,027 | A | 5 + 5 | 2.87 ms | 2.85 ms | 0.992 (0.904–1.072) |
| plain | sharded | 300,027 | S | 5 + 5 | 22.96 ms | 22.69 ms | 0.988 (0.879–1.048) |
| plain | sharded | 1,000,051 | A | 5 + 5 | 3.05 ms | 2.99 ms | 0.981 (0.738–1.088) |
| plain | sharded | 1,000,051 | S | 5 + 5 | 41.61 ms | 45.46 ms | 1.093 (0.914–1.262) |

## Pooled over cells

The geometric mean of the cells' ratios, with a 95% bootstrap interval that resamples every cell's forks at once.

| Experiment | Metric | Access | Cells | EMF / maps (95% CI) |
|---|---|---|--:|--:|
| update-save | `update_save_time` | emf_transaction | 20 | 1.001 (0.968–1.042) |
| update-save | `update_save_time` | plain | 20 | 0.996 (0.964–1.040) |
| update-save | `save_time` | emf_transaction | 20 | 1.003 (0.967–1.041) |
| update-save | `save_time` | plain | 20 | 0.997 (0.965–1.043) |
