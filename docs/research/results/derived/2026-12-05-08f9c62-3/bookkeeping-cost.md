<!-- SPDX-License-Identifier: EPL-2.0 -->

# Bookkeeping cost, run `2026-12-05-08f9c62-3`

ADR 0015's EMF bookkeeping (dynamic EMF) against today's maps, Tessera only, at the equal heap. Each side's value is the median over forks of each fork's median; the ratio is EMF over maps, with a 95% bootstrap interval. Written by `tools/research/bookkeeping_cost.py`.

## cold-random-read: `open_read_time`

| Access | Hub | Objects | Cell | Forks | Maps | EMF | EMF / maps (95% CI) |
|---|---|--:|---|--:|--:|--:|--:|
| emf_transaction | root | 9,989 | uniform, locality medium | 3 + 3 | 654.03 ms | 550.54 ms | 0.842 (0.720–1.048) |
| emf_transaction | root | 9,989 | zipf, locality medium | 3 + 3 | 468.18 ms | 506.36 ms | 1.082 (0.720–1.143) |
| emf_transaction | root | 30,014 | uniform, locality medium | 3 + 3 | 685.79 ms | 620.74 ms | 0.905 (0.847–0.962) |
| emf_transaction | root | 30,014 | zipf, locality medium | 3 + 3 | 480.28 ms | 531.30 ms | 1.106 (0.963–1.324) |
| emf_transaction | root | 99,968 | uniform, locality medium | 3 + 3 | 612.12 ms | 716.17 ms | 1.170 (1.164–1.217) |
| emf_transaction | root | 99,968 | zipf, locality medium | 3 + 3 | 593.73 ms | 558.70 ms | 0.941 (0.749–1.274) |
| emf_transaction | root | 300,040 | uniform, locality medium | 3 + 3 | 785.70 ms | 795.43 ms | 1.012 (0.880–1.163) |
| emf_transaction | root | 300,040 | zipf, locality medium | 3 + 3 | 758.11 ms | 670.37 ms | 0.884 (0.805–0.971) |
| emf_transaction | root | 1,000,025 | uniform, locality medium | 3 + 3 | 1,331.26 ms | 1,318.53 ms | 0.990 (0.855–1.260) |
| emf_transaction | root | 1,000,025 | zipf, locality medium | 3 + 3 | 1,024.14 ms | 1,012.77 ms | 0.989 (0.713–1.316) |
| emf_transaction | sharded | 10,027 | uniform, locality medium | 3 + 3 | 673.65 ms | 672.01 ms | 0.998 (0.861–1.071) |
| emf_transaction | sharded | 10,027 | zipf, locality medium | 3 + 3 | 615.54 ms | 511.41 ms | 0.831 (0.693–1.014) |
| emf_transaction | sharded | 29,990 | uniform, locality medium | 3 + 3 | 642.90 ms | 651.60 ms | 1.014 (0.882–1.394) |
| emf_transaction | sharded | 29,990 | zipf, locality medium | 3 + 3 | 494.72 ms | 556.97 ms | 1.126 (0.781–1.457) |
| emf_transaction | sharded | 99,994 | uniform, locality medium | 3 + 3 | 723.27 ms | 611.03 ms | 0.845 (0.761–1.013) |
| emf_transaction | sharded | 99,994 | zipf, locality medium | 3 + 3 | 723.59 ms | 689.86 ms | 0.953 (0.661–1.315) |
| emf_transaction | sharded | 300,027 | uniform, locality medium | 3 + 3 | 771.29 ms | 708.87 ms | 0.919 (0.792–1.267) |
| emf_transaction | sharded | 300,027 | zipf, locality medium | 3 + 3 | 559.40 ms | 621.77 ms | 1.111 (0.925–1.446) |
| emf_transaction | sharded | 1,000,051 | uniform, locality high | 3 + 3 | 902.69 ms | 858.66 ms | 0.951 (0.842–1.239) |
| emf_transaction | sharded | 1,000,051 | uniform, locality low | 3 + 3 | 927.89 ms | 1,017.80 ms | 1.097 (0.928–1.205) |
| emf_transaction | sharded | 1,000,051 | uniform, locality medium | 3 + 3 | 894.63 ms | 976.58 ms | 1.092 (0.887–1.202) |
| emf_transaction | sharded | 1,000,051 | zipf, locality high | 3 + 3 | 605.72 ms | 748.81 ms | 1.236 (0.956–1.367) |
| emf_transaction | sharded | 1,000,051 | zipf, locality low | 3 + 3 | 877.56 ms | 954.34 ms | 1.087 (0.973–1.122) |
| emf_transaction | sharded | 1,000,051 | zipf, locality medium | 3 + 3 | 737.69 ms | 974.69 ms | 1.321 (0.973–1.593) |
| emf_transaction | sharded | 3,000,020 | uniform, locality medium | 3 + 3 | 1,200.23 ms | 1,339.10 ms | 1.116 (0.804–1.223) |
| emf_transaction | sharded | 3,000,020 | zipf, locality medium | 3 + 3 | 1,038.61 ms | 966.76 ms | 0.931 (0.885–1.227) |
| plain | root | 9,989 | uniform, locality medium | 3 + 3 | 528.49 ms | 582.47 ms | 1.102 (0.961–1.428) |
| plain | root | 9,989 | zipf, locality medium | 3 + 3 | 459.82 ms | 441.30 ms | 0.960 (0.695–1.180) |
| plain | root | 30,014 | uniform, locality medium | 3 + 3 | 577.74 ms | 577.58 ms | 1.000 (0.899–1.110) |
| plain | root | 30,014 | zipf, locality medium | 3 + 3 | 518.32 ms | 422.73 ms | 0.816 (0.687–1.265) |
| plain | root | 99,968 | uniform, locality medium | 3 + 3 | 600.99 ms | 732.35 ms | 1.219 (0.866–1.376) |
| plain | root | 99,968 | zipf, locality medium | 3 + 3 | 630.63 ms | 536.29 ms | 0.850 (0.734–1.004) |
| plain | root | 300,040 | uniform, locality medium | 3 + 3 | 773.76 ms | 777.76 ms | 1.005 (0.940–1.240) |
| plain | root | 300,040 | zipf, locality medium | 3 + 3 | 642.13 ms | 720.64 ms | 1.122 (1.073–1.276) |
| plain | root | 1,000,025 | uniform, locality medium | 3 + 3 | 1,185.96 ms | 1,255.07 ms | 1.058 (0.944–1.152) |
| plain | root | 1,000,025 | zipf, locality medium | 3 + 3 | 950.82 ms | 1,102.94 ms | 1.160 (1.020–1.395) |
| plain | sharded | 10,027 | uniform, locality medium | 3 + 3 | 535.23 ms | 534.24 ms | 0.998 (0.917–1.103) |
| plain | sharded | 10,027 | zipf, locality medium | 3 + 3 | 426.85 ms | 499.11 ms | 1.169 (0.782–1.208) |
| plain | sharded | 29,990 | uniform, locality medium | 3 + 3 | 652.33 ms | 630.64 ms | 0.967 (0.864–1.154) |
| plain | sharded | 29,990 | zipf, locality medium | 3 + 3 | 475.28 ms | 461.68 ms | 0.971 (0.770–1.095) |
| plain | sharded | 99,994 | uniform, locality medium | 3 + 3 | 682.14 ms | 699.95 ms | 1.026 (0.893–1.164) |
| plain | sharded | 99,994 | zipf, locality medium | 3 + 3 | 471.74 ms | 586.37 ms | 1.243 (0.964–1.403) |
| plain | sharded | 300,027 | uniform, locality medium | 3 + 3 | 706.86 ms | 666.71 ms | 0.943 (0.871–1.045) |
| plain | sharded | 300,027 | zipf, locality medium | 3 + 3 | 564.48 ms | 607.28 ms | 1.076 (0.934–1.142) |
| plain | sharded | 1,000,051 | uniform, locality high | 3 + 3 | 775.71 ms | 741.64 ms | 0.956 (0.824–1.040) |
| plain | sharded | 1,000,051 | uniform, locality low | 3 + 3 | 971.60 ms | 942.39 ms | 0.970 (0.889–1.078) |
| plain | sharded | 1,000,051 | uniform, locality medium | 3 + 3 | 970.84 ms | 861.25 ms | 0.887 (0.835–1.167) |
| plain | sharded | 1,000,051 | zipf, locality high | 3 + 3 | 623.94 ms | 662.60 ms | 1.062 (0.843–1.084) |
| plain | sharded | 1,000,051 | zipf, locality low | 3 + 3 | 852.76 ms | 872.99 ms | 1.024 (0.851–1.301) |
| plain | sharded | 1,000,051 | zipf, locality medium | 3 + 3 | 665.30 ms | 751.16 ms | 1.129 (0.916–1.155) |
| plain | sharded | 3,000,020 | uniform, locality medium | 3 + 3 | 1,036.22 ms | 1,203.27 ms | 1.161 (0.955–1.191) |
| plain | sharded | 3,000,020 | zipf, locality medium | 3 + 3 | 930.05 ms | 942.59 ms | 1.013 (0.923–1.076) |

## cold-random-read: `heap_retained_delta`

| Access | Hub | Objects | Cell | Forks | Maps | EMF | EMF / maps (95% CI) | EMF − maps |
|---|---|--:|---|--:|--:|--:|--:|--:|
| emf_transaction | root | 9,989 | uniform, locality medium | 3 + 3 | 1,970 KiB | 1,955 KiB | 0.993 (0.990–1.006) | -15 KiB |
| emf_transaction | root | 9,989 | zipf, locality medium | 3 + 3 | 1,815 KiB | 1,817 KiB | 1.001 (1.001–1.001) | +2 KiB |
| emf_transaction | root | 30,014 | uniform, locality medium | 3 + 3 | 2,575 KiB | 2,591 KiB | 1.006 (1.005–1.006) | +15 KiB |
| emf_transaction | root | 30,014 | zipf, locality medium | 3 + 3 | 2,369 KiB | 2,389 KiB | 1.008 (1.008–1.009) | +20 KiB |
| emf_transaction | root | 99,968 | uniform, locality medium | 3 + 3 | 4,661 KiB | 4,707 KiB | 1.010 (1.009–1.023) | +46 KiB |
| emf_transaction | root | 99,968 | zipf, locality medium | 3 + 3 | 4,485 KiB | 4,576 KiB | 1.020 (1.020–1.023) | +91 KiB |
| emf_transaction | root | 300,040 | uniform, locality medium | 3 + 3 | 10,517 KiB | 10,760 KiB | 1.023 (1.019–1.030) | +243 KiB |
| emf_transaction | root | 300,040 | zipf, locality medium | 3 + 3 | 10,307 KiB | 10,571 KiB | 1.026 (1.012–1.027) | +264 KiB |
| emf_transaction | root | 1,000,025 | uniform, locality medium | 3 + 3 | 30,594 KiB | 31,563 KiB | 1.032 (1.027–1.036) | +969 KiB |
| emf_transaction | root | 1,000,025 | zipf, locality medium | 3 + 3 | 29,788 KiB | 30,707 KiB | 1.031 (1.025–1.035) | +919 KiB |
| emf_transaction | sharded | 10,027 | uniform, locality medium | 3 + 3 | 1,864 KiB | 1,865 KiB | 1.000 (1.000–1.007) | +0 KiB |
| emf_transaction | sharded | 10,027 | zipf, locality medium | 3 + 3 | 1,612 KiB | 1,609 KiB | 0.998 (0.995–1.001) | -3 KiB |
| emf_transaction | sharded | 29,990 | uniform, locality medium | 3 + 3 | 2,221 KiB | 2,241 KiB | 1.009 (1.007–1.010) | +19 KiB |
| emf_transaction | sharded | 29,990 | zipf, locality medium | 3 + 3 | 1,832 KiB | 1,855 KiB | 1.013 (0.991–1.016) | +23 KiB |
| emf_transaction | sharded | 99,994 | uniform, locality medium | 3 + 3 | 3,141 KiB | 3,234 KiB | 1.030 (1.016–1.039) | +93 KiB |
| emf_transaction | sharded | 99,994 | zipf, locality medium | 3 + 3 | 2,884 KiB | 2,981 KiB | 1.034 (1.031–1.050) | +97 KiB |
| emf_transaction | sharded | 300,027 | uniform, locality medium | 3 + 3 | 5,951 KiB | 6,260 KiB | 1.052 (1.045–1.057) | +308 KiB |
| emf_transaction | sharded | 300,027 | zipf, locality medium | 3 + 3 | 5,339 KiB | 5,654 KiB | 1.059 (1.058–1.066) | +316 KiB |
| emf_transaction | sharded | 1,000,051 | uniform, locality high | 3 + 3 | 14,167 KiB | 15,299 KiB | 1.080 (1.070–1.084) | +1,132 KiB |
| emf_transaction | sharded | 1,000,051 | uniform, locality low | 3 + 3 | 16,484 KiB | 17,494 KiB | 1.061 (1.060–1.073) | +1,010 KiB |
| emf_transaction | sharded | 1,000,051 | uniform, locality medium | 3 + 3 | 15,148 KiB | 16,151 KiB | 1.066 (1.061–1.075) | +1,004 KiB |
| emf_transaction | sharded | 1,000,051 | zipf, locality high | 3 + 3 | 13,419 KiB | 14,560 KiB | 1.085 (1.065–1.094) | +1,142 KiB |
| emf_transaction | sharded | 1,000,051 | zipf, locality low | 3 + 3 | 15,766 KiB | 16,684 KiB | 1.058 (1.055–1.060) | +918 KiB |
| emf_transaction | sharded | 1,000,051 | zipf, locality medium | 3 + 3 | 14,546 KiB | 15,654 KiB | 1.076 (1.062–1.079) | +1,108 KiB |
| emf_transaction | sharded | 3,000,020 | uniform, locality medium | 3 + 3 | 43,041 KiB | 46,271 KiB | 1.075 (1.072–1.089) | +3,231 KiB |
| emf_transaction | sharded | 3,000,020 | zipf, locality medium | 3 + 3 | 41,308 KiB | 43,709 KiB | 1.058 (1.057–1.088) | +2,400 KiB |
| plain | root | 9,989 | uniform, locality medium | 3 + 3 | 1,819 KiB | 1,799 KiB | 0.989 (0.987–1.000) | -20 KiB |
| plain | root | 9,989 | zipf, locality medium | 3 + 3 | 1,659 KiB | 1,659 KiB | 1.000 (0.999–1.006) | -0 KiB |
| plain | root | 30,014 | uniform, locality medium | 3 + 3 | 2,405 KiB | 2,420 KiB | 1.006 (1.002–1.006) | +15 KiB |
| plain | root | 30,014 | zipf, locality medium | 3 + 3 | 2,217 KiB | 2,233 KiB | 1.007 (1.007–1.009) | +16 KiB |
| plain | root | 99,968 | uniform, locality medium | 3 + 3 | 4,523 KiB | 4,551 KiB | 1.006 (1.005–1.019) | +29 KiB |
| plain | root | 99,968 | zipf, locality medium | 3 + 3 | 4,348 KiB | 4,438 KiB | 1.021 (1.021–1.021) | +90 KiB |
| plain | root | 300,040 | uniform, locality medium | 3 + 3 | 10,352 KiB | 10,676 KiB | 1.031 (1.028–1.034) | +324 KiB |
| plain | root | 300,040 | zipf, locality medium | 3 + 3 | 10,173 KiB | 10,438 KiB | 1.026 (1.025–1.029) | +266 KiB |
| plain | root | 1,000,025 | uniform, locality medium | 3 + 3 | 30,415 KiB | 31,328 KiB | 1.030 (1.023–1.034) | +913 KiB |
| plain | root | 1,000,025 | zipf, locality medium | 3 + 3 | 29,586 KiB | 30,537 KiB | 1.032 (1.031–1.033) | +951 KiB |
| plain | sharded | 10,027 | uniform, locality medium | 3 + 3 | 1,667 KiB | 1,663 KiB | 0.998 (0.967–0.998) | -4 KiB |
| plain | sharded | 10,027 | zipf, locality medium | 3 + 3 | 1,468 KiB | 1,464 KiB | 0.997 (0.997–1.003) | -4 KiB |
| plain | sharded | 29,990 | uniform, locality medium | 3 + 3 | 2,074 KiB | 2,092 KiB | 1.009 (1.007–1.010) | +18 KiB |
| plain | sharded | 29,990 | zipf, locality medium | 3 + 3 | 1,707 KiB | 1,724 KiB | 1.010 (1.009–1.013) | +17 KiB |
| plain | sharded | 99,994 | uniform, locality medium | 3 + 3 | 2,997 KiB | 3,094 KiB | 1.032 (1.029–1.039) | +97 KiB |
| plain | sharded | 99,994 | zipf, locality medium | 3 + 3 | 2,686 KiB | 2,780 KiB | 1.035 (1.033–1.036) | +94 KiB |
| plain | sharded | 300,027 | uniform, locality medium | 3 + 3 | 5,775 KiB | 6,107 KiB | 1.057 (1.047–1.059) | +332 KiB |
| plain | sharded | 300,027 | zipf, locality medium | 3 + 3 | 5,157 KiB | 5,549 KiB | 1.076 (1.075–1.076) | +392 KiB |
| plain | sharded | 1,000,051 | uniform, locality high | 3 + 3 | 14,026 KiB | 15,088 KiB | 1.076 (1.070–1.084) | +1,062 KiB |
| plain | sharded | 1,000,051 | uniform, locality low | 3 + 3 | 16,394 KiB | 17,414 KiB | 1.062 (1.053–1.069) | +1,020 KiB |
| plain | sharded | 1,000,051 | uniform, locality medium | 3 + 3 | 14,940 KiB | 15,952 KiB | 1.068 (1.060–1.076) | +1,011 KiB |
| plain | sharded | 1,000,051 | zipf, locality high | 3 + 3 | 13,241 KiB | 14,429 KiB | 1.090 (1.086–1.093) | +1,188 KiB |
| plain | sharded | 1,000,051 | zipf, locality low | 3 + 3 | 15,431 KiB | 16,608 KiB | 1.076 (1.056–1.081) | +1,177 KiB |
| plain | sharded | 1,000,051 | zipf, locality medium | 3 + 3 | 14,462 KiB | 15,525 KiB | 1.073 (1.065–1.080) | +1,063 KiB |
| plain | sharded | 3,000,020 | uniform, locality medium | 3 + 3 | 43,210 KiB | 45,941 KiB | 1.063 (1.059–1.089) | +2,730 KiB |
| plain | sharded | 3,000,020 | zipf, locality medium | 3 + 3 | 40,514 KiB | 43,551 KiB | 1.075 (1.074–1.076) | +3,037 KiB |

## Pooled over cells

The geometric mean of the cells' ratios, with a 95% bootstrap interval that resamples every cell's forks at once, or, where a cell has one fork a side, the cells.

| Experiment | Metric | Access | Cells | EMF / maps (95% CI) | Resampled |
|---|---|---|--:|--:|---|
| cold-random-read | `open_read_time` | emf_transaction | 26 | 1.014 (0.968–1.057) | forks |
| cold-random-read | `open_read_time` | plain | 26 | 1.029 (0.986–1.060) | forks |
| cold-random-read | `heap_retained_delta` | emf_transaction | 26 | 1.034 (1.033–1.037) | forks |
| cold-random-read | `heap_retained_delta` | plain | 26 | 1.036 (1.034–1.037) | forks |
