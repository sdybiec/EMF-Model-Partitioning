# Bench against the study's partition-size result

Judged by the rules of the workbench proposal's phase 2 done-criterion, written before the runs. Values are medians across forks; p95 read latency is the `follow` workload's, persist time the `persist` workload's.

## original, 1,000,000 objects

Forks per size: s = 10: 5, s = 89: 5, s = 1000: 5.

| s | p95 read latency | study | persist time | study |
|--:|--:|--:|--:|--:|
| 10 | 12.45 ms | 16.29 ms | 13.60 s | 84.97 s |
| 89 | 8.11 ms | 13.73 ms | 7.04 s | 8.24 s |
| 1000 | 15.99 ms | 24.13 ms | 6.11 s | 6.25 s |

- **R1**, best size for reads: 89 (study 89): **yes**
- **R2**, best size for persist: 1000 (study 1000): **yes**
- **R3**, ratios to s = 89 within a factor of 1.25: no

| Ratio to s = 89 | bench | study | within |
|---|--:|--:|---|
| p95 read latency, s = 10 | 1.54 | 1.19 | no |
| p95 read latency, s = 1000 | 1.97 | 1.76 | **yes** |
| persist time, s = 10 | 1.93 | 10.31 | no |
| persist time, s = 1000 | 0.87 | 0.76 | **yes** |

**Verdict: reproduces its ranking.**

## twin at scale 1, 1,000,000 objects

Forks per size: s = 10: 5, s = 89: 5, s = 1000: 5.

| s | p95 read latency | study | persist time | study |
|--:|--:|--:|--:|--:|
| 10 | 13.34 ms | 16.29 ms | 15.80 s | 84.97 s |
| 89 | 9.16 ms | 13.73 ms | 9.17 s | 8.24 s |
| 1000 | 19.29 ms | 24.13 ms | 8.16 s | 6.25 s |

- **R1**, best size for reads: 89 (study 89): **yes**
- **R2**, best size for persist: 1000 (study 1000): **yes**
- **R3**, ratios to s = 89 within a factor of 1.25: no

| Ratio to s = 89 | bench | study | within |
|---|--:|--:|---|
| p95 read latency, s = 10 | 1.46 | 1.19 | **yes** |
| p95 read latency, s = 1000 | 2.11 | 1.76 | **yes** |
| persist time, s = 10 | 1.72 | 10.31 | no |
| persist time, s = 1000 | 0.89 | 0.76 | **yes** |

**Verdict: reproduces its ranking.**

## twin at scale 10 of the 10⁵ model, 1,000,000 objects

Forks per size: s = 10: 5, s = 89: 5, s = 1000: 5.

| s | p95 read latency | study | persist time | study |
|--:|--:|--:|--:|--:|
| 10 | 12.70 ms | 16.29 ms | 16.04 s | 84.97 s |
| 89 | 9.04 ms | 13.73 ms | 9.19 s | 8.24 s |
| 1000 | 20.64 ms | 24.13 ms | 8.41 s | 6.25 s |

- **R1**, best size for reads: 89 (study 89): **yes**
- **R2**, best size for persist: 1000 (study 1000): **yes**
- **R3**, ratios to s = 89 within a factor of 1.25: no

| Ratio to s = 89 | bench | study | within |
|---|--:|--:|---|
| p95 read latency, s = 10 | 1.40 | 1.19 | **yes** |
| p95 read latency, s = 1000 | 2.28 | 1.76 | no |
| persist time, s = 10 | 1.75 | 10.31 | no |
| persist time, s = 1000 | 0.92 | 0.76 | **yes** |

**Verdict: reproduces its ranking.**

## Done-criterion

Tier B: original reproduces its ranking; twin at scale 1 reproduces its ranking; twin at scale 10 reproduces its ranking. **Phase 2's done-criterion is not met.**
