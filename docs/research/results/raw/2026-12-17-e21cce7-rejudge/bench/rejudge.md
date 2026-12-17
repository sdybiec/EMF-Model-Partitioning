# Bench against the study's runner, same commit and machine

Judged by the workbench proposal's "Re-judging phase 2, written before the run (2026-12-16)". Values are medians across forks.

## The reference

| s | runner p95 read | study | runner persist | study |
|--:|--:|--:|--:|--:|
| 10 | 11.45 ms | 16.29 ms | 13.20 s | 84.97 s |
| 89 | 8.52 ms | 13.73 ms | 6.79 s | 8.24 s |
| 1000 | 16.35 ms | 24.13 ms | 5.97 s | 6.25 s |

| Ratio to s = 89 | runner | study | runner ÷ study |
|---|--:|--:|--:|
| p95 read latency, s = 10 | 1.34 | 1.19 | 1.13 |
| p95 read latency, s = 1000 | 1.92 | 1.76 | 1.09 |
| persist time, s = 10 | 1.94 | 10.31 | 0.19 |
| persist time, s = 1000 | 0.88 | 0.76 | 1.16 |

## original

Forks per size: s = 10: 5, s = 89: 5, s = 1000: 5.

| s | p95 read latency | runner | persist time | runner |
|--:|--:|--:|--:|--:|
| 10 | 12.45 ms | 11.45 ms | 13.60 s | 13.20 s |
| 89 | 8.11 ms | 8.52 ms | 7.04 s | 6.79 s |
| 1000 | 15.99 ms | 16.35 ms | 6.11 s | 5.97 s |

- **R1**, best size for reads: 89 (runner 89): **yes**
- **R2**, best size for persist: 1000 (runner 1000): **yes**
- **R3**, ratios to s = 89 within a factor of 1.25 of the runner's: **yes**
- **R4**, each median within a factor of 1.25 of the runner's: **yes**

| Ratio to s = 89 | bench | runner | bench ÷ runner |
|---|--:|--:|--:|
| p95 read latency, s = 10 | 1.54 | 1.34 | 1.14 |
| p95 read latency, s = 1000 | 1.97 | 1.92 | 1.03 |
| persist time, s = 10 | 1.93 | 1.94 | 0.99 |
| persist time, s = 1000 | 0.87 | 0.88 | 0.99 |

| Median | bench ÷ runner |
|---|--:|
| p95 read latency, s = 10 | 1.09 |
| p95 read latency, s = 89 | 0.95 |
| p95 read latency, s = 1000 | 0.98 |
| persist time, s = 10 | 1.03 |
| persist time, s = 89 | 1.04 |
| persist time, s = 1000 | 1.02 |

**R1, R2, R3, R4: all hold.**

## twin at scale 1

Forks per size: s = 10: 5, s = 89: 5, s = 1000: 5.

| s | p95 read latency | runner | persist time | runner |
|--:|--:|--:|--:|--:|
| 10 | 13.34 ms | 11.45 ms | 15.80 s | 13.20 s |
| 89 | 9.16 ms | 8.52 ms | 9.17 s | 6.79 s |
| 1000 | 19.29 ms | 16.35 ms | 8.16 s | 5.97 s |

- **R1**, best size for reads: 89 (runner 89): **yes**
- **R2**, best size for persist: 1000 (runner 1000): **yes**
- **R3**, ratios to s = 89 within a factor of 1.25 of the runner's: **yes**
- **R4**, each median within a factor of 1.25 of the runner's: no (reported; not required)

| Ratio to s = 89 | bench | runner | bench ÷ runner |
|---|--:|--:|--:|
| p95 read latency, s = 10 | 1.46 | 1.34 | 1.08 |
| p95 read latency, s = 1000 | 2.11 | 1.92 | 1.10 |
| persist time, s = 10 | 1.72 | 1.94 | 0.89 |
| persist time, s = 1000 | 0.89 | 0.88 | 1.01 |

| Median | bench ÷ runner |
|---|--:|
| p95 read latency, s = 10 | 1.17 |
| p95 read latency, s = 89 | 1.08 |
| p95 read latency, s = 1000 | 1.18 |
| persist time, s = 10 | 1.20 |
| persist time, s = 89 | 1.35 |
| persist time, s = 1000 | 1.37 |

**R1, R2, R3: all hold.**

## twin at scale 10 of the 10⁵ model

Forks per size: s = 10: 5, s = 89: 5, s = 1000: 5.

| s | p95 read latency | runner | persist time | runner |
|--:|--:|--:|--:|--:|
| 10 | 12.70 ms | 11.45 ms | 16.04 s | 13.20 s |
| 89 | 9.04 ms | 8.52 ms | 9.19 s | 6.79 s |
| 1000 | 20.64 ms | 16.35 ms | 8.41 s | 5.97 s |

- **R1**, best size for reads: 89 (runner 89): **yes**
- **R2**, best size for persist: 1000 (runner 1000): **yes**
- **R3**, ratios to s = 89 within a factor of 1.25 of the runner's: **yes**
- **R4**, each median within a factor of 1.25 of the runner's: no (reported; not required)

| Ratio to s = 89 | bench | runner | bench ÷ runner |
|---|--:|--:|--:|
| p95 read latency, s = 10 | 1.40 | 1.34 | 1.05 |
| p95 read latency, s = 1000 | 2.28 | 1.92 | 1.19 |
| persist time, s = 10 | 1.75 | 1.94 | 0.90 |
| persist time, s = 1000 | 0.92 | 0.88 | 1.04 |

| Median | bench ÷ runner |
|---|--:|
| p95 read latency, s = 10 | 1.11 |
| p95 read latency, s = 89 | 1.06 |
| p95 read latency, s = 1000 | 1.26 |
| persist time, s = 10 | 1.21 |
| persist time, s = 89 | 1.35 |
| persist time, s = 1000 | 1.41 |

**R1, R2: all hold.**

## Verdict

**The re-judging test is passed.** original: yes; twin at scale 1: yes; twin at scale 10 of the 10⁵ model: yes.
