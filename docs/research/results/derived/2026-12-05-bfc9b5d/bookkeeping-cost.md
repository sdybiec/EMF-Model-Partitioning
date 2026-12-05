<!-- SPDX-License-Identifier: EPL-2.0 -->

# Bookkeeping cost, run `2026-12-05-bfc9b5d`

ADR 0015's EMF bookkeeping (dynamic EMF) against today's maps, Tessera only, at the equal heap. Each side's value is the median over forks of each fork's median; the ratio is EMF over maps, with a 95% bootstrap interval. Written by `tools/research/bookkeeping_cost.py`.

## cold-start: `open_first_access_time`

| Access | Hub | Objects | Change | Forks | Maps | EMF | EMF / maps (95% CI) |
|---|---|--:|---|--:|--:|--:|--:|
| emf_transaction | root | 9,989 | – | 20 + 20 | 127.61 ms | 128.27 ms | 1.005 (0.941–1.077) |
| emf_transaction | root | 30,014 | – | 20 + 20 | 165.39 ms | 154.04 ms | 0.931 (0.856–1.035) |
| emf_transaction | root | 99,968 | – | 20 + 20 | 221.51 ms | 225.81 ms | 1.019 (0.911–1.082) |
| emf_transaction | root | 300,040 | – | 20 + 20 | 337.53 ms | 364.52 ms | 1.080 (1.004–1.133) |
| emf_transaction | root | 1,000,025 | – | 20 + 20 | 713.61 ms | 708.25 ms | 0.992 (0.948–1.027) |
| emf_transaction | sharded | 10,027 | – | 20 + 20 | 87.28 ms | 88.58 ms | 1.015 (0.901–1.074) |
| emf_transaction | sharded | 29,990 | – | 20 + 20 | 113.10 ms | 107.01 ms | 0.946 (0.891–1.043) |
| emf_transaction | sharded | 99,994 | – | 20 + 20 | 158.78 ms | 156.68 ms | 0.987 (0.912–1.016) |
| emf_transaction | sharded | 300,027 | – | 20 + 20 | 207.46 ms | 208.11 ms | 1.003 (0.934–1.077) |
| emf_transaction | sharded | 1,000,051 | – | 20 + 20 | 287.54 ms | 311.57 ms | 1.084 (1.011–1.174) |
| emf_transaction | sharded | 3,000,020 | – | 5 + 5 | 530.76 ms | 632.35 ms | 1.191 (1.061–1.286) |
| plain | root | 9,989 | – | 20 + 20 | 98.67 ms | 89.83 ms | 0.910 (0.838–0.997) |
| plain | root | 30,014 | – | 20 + 20 | 136.40 ms | 130.31 ms | 0.955 (0.879–1.038) |
| plain | root | 99,968 | – | 20 + 20 | 207.59 ms | 199.10 ms | 0.959 (0.891–1.100) |
| plain | root | 300,040 | – | 20 + 20 | 310.15 ms | 338.16 ms | 1.090 (1.031–1.136) |
| plain | root | 1,000,025 | – | 20 + 20 | 693.58 ms | 713.10 ms | 1.028 (0.952–1.096) |
| plain | sharded | 10,027 | – | 20 + 20 | 66.66 ms | 58.99 ms | 0.885 (0.827–1.015) |
| plain | sharded | 29,990 | – | 20 + 20 | 82.10 ms | 81.66 ms | 0.995 (0.898–1.048) |
| plain | sharded | 99,994 | – | 20 + 20 | 129.52 ms | 127.73 ms | 0.986 (0.929–1.050) |
| plain | sharded | 300,027 | – | 20 + 20 | 176.55 ms | 185.58 ms | 1.051 (0.978–1.102) |
| plain | sharded | 1,000,051 | – | 20 + 20 | 266.10 ms | 294.77 ms | 1.108 (1.014–1.189) |
| plain | sharded | 3,000,020 | – | 5 + 5 | 525.37 ms | 568.37 ms | 1.082 (0.957–1.257) |

## cold-start: `heap_retained_delta`

| Access | Hub | Objects | Change | Forks | Maps | EMF | EMF / maps (95% CI) | EMF − maps |
|---|---|--:|---|--:|--:|--:|--:|--:|
| emf_transaction | root | 9,989 | – | 20 + 20 | 551 KiB | 557 KiB | 1.011 (1.010–1.011) | +6 KiB |
| emf_transaction | root | 30,014 | – | 20 + 20 | 1,075 KiB | 1,112 KiB | 1.034 (1.033–1.035) | +36 KiB |
| emf_transaction | root | 99,968 | – | 20 + 20 | 2,921 KiB | 3,063 KiB | 1.049 (1.048–1.058) | +142 KiB |
| emf_transaction | root | 300,040 | – | 20 + 20 | 8,262 KiB | 8,680 KiB | 1.051 (1.048–1.051) | +418 KiB |
| emf_transaction | root | 1,000,025 | – | 20 + 20 | 26,384 KiB | 27,704 KiB | 1.050 (1.049–1.052) | +1,319 KiB |
| emf_transaction | sharded | 10,027 | – | 20 + 20 | 386 KiB | 392 KiB | 1.015 (1.015–1.016) | +6 KiB |
| emf_transaction | sharded | 29,990 | – | 20 + 20 | 585 KiB | 617 KiB | 1.054 (1.053–1.054) | +32 KiB |
| emf_transaction | sharded | 99,994 | – | 20 + 20 | 1,283 KiB | 1,428 KiB | 1.113 (1.112–1.113) | +145 KiB |
| emf_transaction | sharded | 300,027 | – | 20 + 20 | 3,363 KiB | 3,822 KiB | 1.136 (1.136–1.137) | +459 KiB |
| emf_transaction | sharded | 1,000,051 | – | 20 + 20 | 10,164 KiB | 11,590 KiB | 1.140 (1.137–1.141) | +1,426 KiB |
| emf_transaction | sharded | 3,000,020 | – | 5 + 5 | 30,147 KiB | 34,534 KiB | 1.146 (1.131–1.167) | +4,387 KiB |
| plain | root | 9,989 | – | 20 + 20 | 418 KiB | 422 KiB | 1.009 (1.008–1.009) | +4 KiB |
| plain | root | 30,014 | – | 20 + 20 | 940 KiB | 970 KiB | 1.032 (1.031–1.034) | +31 KiB |
| plain | root | 99,968 | – | 20 + 20 | 2,852 KiB | 2,979 KiB | 1.044 (1.043–1.046) | +127 KiB |
| plain | root | 300,040 | – | 20 + 20 | 8,164 KiB | 8,569 KiB | 1.050 (1.047–1.053) | +404 KiB |
| plain | root | 1,000,025 | – | 20 + 20 | 26,258 KiB | 27,569 KiB | 1.050 (1.049–1.051) | +1,312 KiB |
| plain | sharded | 10,027 | – | 20 + 20 | 248 KiB | 253 KiB | 1.019 (1.017–1.019) | +5 KiB |
| plain | sharded | 29,990 | – | 20 + 20 | 447 KiB | 476 KiB | 1.065 (1.063–1.065) | +29 KiB |
| plain | sharded | 99,994 | – | 20 + 20 | 1,156 KiB | 1,287 KiB | 1.113 (1.113–1.113) | +131 KiB |
| plain | sharded | 300,027 | – | 20 + 20 | 3,228 KiB | 3,656 KiB | 1.133 (1.132–1.134) | +428 KiB |
| plain | sharded | 1,000,051 | – | 20 + 20 | 9,989 KiB | 11,434 KiB | 1.145 (1.141–1.146) | +1,445 KiB |
| plain | sharded | 3,000,020 | – | 5 + 5 | 30,004 KiB | 34,293 KiB | 1.143 (1.114–1.164) | +4,289 KiB |

## Pooled over cells

The geometric mean of the cells' ratios, with a 95% bootstrap interval that resamples every cell's forks at once.

| Experiment | Metric | Access | Cells | EMF / maps (95% CI) |
|---|---|---|--:|--:|
| cold-start | `open_first_access_time` | emf_transaction | 11 | 1.021 (0.995–1.044) |
| cold-start | `open_first_access_time` | plain | 11 | 1.002 (0.978–1.033) |
| cold-start | `heap_retained_delta` | emf_transaction | 11 | 1.071 (1.070–1.073) |
| cold-start | `heap_retained_delta` | plain | 11 | 1.072 (1.069–1.074) |
