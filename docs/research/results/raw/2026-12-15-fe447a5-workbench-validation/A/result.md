# Bench against the study's partition-size result

Judged by the rules of the workbench proposal's phase 2 done-criterion, written before the runs. Values are medians across forks; p95 read latency is the `follow` workload's, persist time the `persist` workload's.

## original, 100,000 objects

Forks per size: s = 10: 10, s = 89: 10, s = 1000: 10.

| s | p95 read latency | study | persist time | study |
|--:|--:|--:|--:|--:|
| 10 | 5.84 ms | 7.53 ms | 2.45 s | 3.07 s |
| 89 | 7.62 ms | 9.68 ms | 1.35 s | 1.37 s |
| 1000 | 25.22 ms | 25.11 ms | 1.02 s | 1.12 s |

- **R1**, best size for reads: 10 (study 10): **yes**
- **R2**, best size for persist: 1000 (study 1000): **yes**
- **R3**, ratios to s = 89 within a factor of 1.25: no

| Ratio to s = 89 | bench | study | within |
|---|--:|--:|---|
| p95 read latency, s = 10 | 0.77 | 0.78 | **yes** |
| p95 read latency, s = 1000 | 3.31 | 2.59 | no |
| persist time, s = 10 | 1.81 | 2.24 | **yes** |
| persist time, s = 1000 | 0.75 | 0.82 | **yes** |

**Verdict: reproduces its ranking.**

## twin at scale 1, 100,000 objects

Forks per size: s = 10: 10, s = 89: 10, s = 1000: 10.

| s | p95 read latency | study | persist time | study |
|--:|--:|--:|--:|--:|
| 10 | 5.97 ms | 7.53 ms | 2.54 s | 3.07 s |
| 89 | 8.24 ms | 9.68 ms | 1.44 s | 1.37 s |
| 1000 | 28.59 ms | 25.11 ms | 1.14 s | 1.12 s |

- **R1**, best size for reads: 10 (study 10): **yes**
- **R2**, best size for persist: 1000 (study 1000): **yes**
- **R3**, ratios to s = 89 within a factor of 1.25: no

| Ratio to s = 89 | bench | study | within |
|---|--:|--:|---|
| p95 read latency, s = 10 | 0.72 | 0.78 | **yes** |
| p95 read latency, s = 1000 | 3.47 | 2.59 | no |
| persist time, s = 10 | 1.76 | 2.24 | no |
| persist time, s = 1000 | 0.79 | 0.82 | **yes** |

**Verdict: reproduces its ranking.**
