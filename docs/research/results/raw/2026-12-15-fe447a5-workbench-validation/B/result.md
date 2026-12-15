# Bench against the study's partition-size result

Judged by the rules of the workbench proposal's phase 2 done-criterion, written before the runs. Values are medians across forks; p95 read latency is the `follow` workload's, persist time the `persist` workload's.

## original, 1,000,000 objects

Forks per size: s = 10: 5, s = 89: 5, s = 1000: 5.

| s | p95 read latency | study | persist time | study |
|--:|--:|--:|--:|--:|
| 10 | 14.34 ms | 16.29 ms | 36.07 s | 84.97 s |
| 89 | 8.89 ms | 13.73 ms | 8.86 s | 8.24 s |
| 1000 | 28.36 ms | 24.13 ms | 6.37 s | 6.25 s |

- **R1**, best size for reads: 89 (study 89): **yes**
- **R2**, best size for persist: 1000 (study 1000): **yes**
- **R3**, ratios to s = 89 within a factor of 1.25: no

| Ratio to s = 89 | bench | study | within |
|---|--:|--:|---|
| p95 read latency, s = 10 | 1.61 | 1.19 | no |
| p95 read latency, s = 1000 | 3.19 | 1.76 | no |
| persist time, s = 10 | 4.07 | 10.31 | no |
| persist time, s = 1000 | 0.72 | 0.76 | **yes** |

**Verdict: reproduces its ranking.**

## twin at scale 1, 1,000,000 objects

Forks per size: s = 10: 5, s = 89: 5, s = 1000: 5.

| s | p95 read latency | study | persist time | study |
|--:|--:|--:|--:|--:|
| 10 | 12.48 ms | 16.29 ms | 37.44 s | 84.97 s |
| 89 | 9.42 ms | 13.73 ms | 9.41 s | 8.24 s |
| 1000 | 29.10 ms | 24.13 ms | 7.86 s | 6.25 s |

- **R1**, best size for reads: 89 (study 89): **yes**
- **R2**, best size for persist: 1000 (study 1000): **yes**
- **R3**, ratios to s = 89 within a factor of 1.25: no

| Ratio to s = 89 | bench | study | within |
|---|--:|--:|---|
| p95 read latency, s = 10 | 1.32 | 1.19 | **yes** |
| p95 read latency, s = 1000 | 3.09 | 1.76 | no |
| persist time, s = 10 | 3.98 | 10.31 | no |
| persist time, s = 1000 | 0.84 | 0.76 | **yes** |

**Verdict: reproduces its ranking.**

## twin at scale 10 of the 10⁵ model, 1,000,000 objects

Forks per size: s = 10: 5, s = 89: 5, s = 1000: 5.

| s | p95 read latency | study | persist time | study |
|--:|--:|--:|--:|--:|
| 10 | 14.22 ms | 16.29 ms | 38.73 s | 84.97 s |
| 89 | 8.87 ms | 13.73 ms | 9.34 s | 8.24 s |
| 1000 | 30.77 ms | 24.13 ms | 7.58 s | 6.25 s |

- **R1**, best size for reads: 89 (study 89): **yes**
- **R2**, best size for persist: 1000 (study 1000): **yes**
- **R3**, ratios to s = 89 within a factor of 1.25: no

| Ratio to s = 89 | bench | study | within |
|---|--:|--:|---|
| p95 read latency, s = 10 | 1.60 | 1.19 | no |
| p95 read latency, s = 1000 | 3.47 | 1.76 | no |
| persist time, s = 10 | 4.15 | 10.31 | no |
| persist time, s = 1000 | 0.81 | 0.76 | **yes** |

**Verdict: reproduces its ranking.**

## Done-criterion

Tier B: original reproduces its ranking; twin at scale 1 reproduces its ranking; twin at scale 10 reproduces its ranking. **Phase 2's done-criterion is not met.**
