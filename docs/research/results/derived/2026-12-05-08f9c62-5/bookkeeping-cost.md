<!-- SPDX-License-Identifier: EPL-2.0 -->

# Bookkeeping cost, run `2026-12-05-08f9c62-5`

ADR 0015's EMF bookkeeping (dynamic EMF) against today's maps, Tessera only, at the equal heap. Each side's value is the median over forks of each fork's median; the ratio is EMF over maps, with a 95% bootstrap interval. Written by `tools/research/bookkeeping_cost.py`.

## read-mix: `read_mix_time`

| Access | Hub | Objects | Cell | Forks | Maps | EMF | EMF / maps (95% CI) |
|---|---|--:|---|--:|--:|--:|--:|
| emf_transaction | root | 9,989 | W = 1 | 1 + 1 | 8.81 ms | 8.29 ms | 0.942 (one fork) |
| emf_transaction | root | 9,989 | W = 64 | 1 + 1 | 115.22 ms | 122.07 ms | 1.059 (one fork) |
| emf_transaction | root | 9,989 | W = 8 | 1 + 1 | 8.92 ms | 9.36 ms | 1.049 (one fork) |
| emf_transaction | root | 30,014 | W = 1 | 1 + 1 | 8.55 ms | 9.73 ms | 1.138 (one fork) |
| emf_transaction | root | 30,014 | W = 256 | 1 + 1 | 2,979.46 ms | 3,360.83 ms | 1.128 (one fork) |
| emf_transaction | root | 30,014 | W = 64 | 1 + 1 | 113.80 ms | 126.63 ms | 1.113 (one fork) |
| emf_transaction | root | 30,014 | W = 8 | 1 + 1 | 9.02 ms | 8.54 ms | 0.948 (one fork) |
| emf_transaction | root | 99,968 | W = 1 | 1 + 1 | 9.15 ms | 9.85 ms | 1.076 (one fork) |
| emf_transaction | root | 99,968 | W = 256 | 1 + 1 | 3,230.05 ms | 3,301.53 ms | 1.022 (one fork) |
| emf_transaction | root | 99,968 | W = 64 | 1 + 1 | 117.55 ms | 114.30 ms | 0.972 (one fork) |
| emf_transaction | root | 99,968 | W = 8 | 1 + 1 | 10.91 ms | 8.47 ms | 0.777 (one fork) |
| emf_transaction | root | 300,040 | W = 1 | 1 + 1 | 9.62 ms | 7.82 ms | 0.813 (one fork) |
| emf_transaction | root | 300,040 | W = 256 | 1 + 1 | 3,307.43 ms | 3,467.03 ms | 1.048 (one fork) |
| emf_transaction | root | 300,040 | W = 64 | 1 + 1 | 116.21 ms | 110.84 ms | 0.954 (one fork) |
| emf_transaction | root | 300,040 | W = 8 | 1 + 1 | 8.13 ms | 8.70 ms | 1.071 (one fork) |
| emf_transaction | root | 1,000,025 | W = 1 | 1 + 1 | 8.56 ms | 8.77 ms | 1.024 (one fork) |
| emf_transaction | root | 1,000,025 | W = 256 | 1 + 1 | 3,772.73 ms | 3,513.17 ms | 0.931 (one fork) |
| emf_transaction | root | 1,000,025 | W = 64 | 1 + 1 | 121.04 ms | 119.95 ms | 0.991 (one fork) |
| emf_transaction | root | 1,000,025 | W = 8 | 1 + 1 | 7.86 ms | 8.37 ms | 1.065 (one fork) |
| emf_transaction | sharded | 10,027 | W = 1 | 1 + 1 | 9.03 ms | 8.45 ms | 0.936 (one fork) |
| emf_transaction | sharded | 10,027 | W = 64 | 1 + 1 | 104.96 ms | 114.47 ms | 1.091 (one fork) |
| emf_transaction | sharded | 10,027 | W = 8 | 1 + 1 | 8.25 ms | 9.63 ms | 1.168 (one fork) |
| emf_transaction | sharded | 29,990 | W = 1 | 1 + 1 | 8.07 ms | 8.60 ms | 1.066 (one fork) |
| emf_transaction | sharded | 29,990 | W = 256 | 1 + 1 | 3,590.74 ms | 3,200.65 ms | 0.891 (one fork) |
| emf_transaction | sharded | 29,990 | W = 64 | 1 + 1 | 120.85 ms | 129.01 ms | 1.068 (one fork) |
| emf_transaction | sharded | 29,990 | W = 8 | 1 + 1 | 8.51 ms | 8.94 ms | 1.051 (one fork) |
| emf_transaction | sharded | 99,994 | W = 1 | 1 + 1 | 8.72 ms | 9.49 ms | 1.088 (one fork) |
| emf_transaction | sharded | 99,994 | W = 256 | 1 + 1 | 3,384.79 ms | 3,107.45 ms | 0.918 (one fork) |
| emf_transaction | sharded | 99,994 | W = 64 | 1 + 1 | 115.24 ms | 105.09 ms | 0.912 (one fork) |
| emf_transaction | sharded | 99,994 | W = 8 | 1 + 1 | 10.15 ms | 10.12 ms | 0.998 (one fork) |
| emf_transaction | sharded | 300,027 | W = 1 | 1 + 1 | 8.12 ms | 8.31 ms | 1.023 (one fork) |
| emf_transaction | sharded | 300,027 | W = 256 | 1 + 1 | 3,346.72 ms | 3,559.25 ms | 1.064 (one fork) |
| emf_transaction | sharded | 300,027 | W = 64 | 1 + 1 | 121.58 ms | 124.05 ms | 1.020 (one fork) |
| emf_transaction | sharded | 300,027 | W = 8 | 1 + 1 | 10.14 ms | 8.07 ms | 0.796 (one fork) |
| emf_transaction | sharded | 1,000,051 | W = 1 | 1 + 1 | 8.39 ms | 8.00 ms | 0.953 (one fork) |
| emf_transaction | sharded | 1,000,051 | W = 256 | 1 + 1 | 3,428.30 ms | 3,261.97 ms | 0.951 (one fork) |
| emf_transaction | sharded | 1,000,051 | W = 64 | 1 + 1 | 114.00 ms | 117.77 ms | 1.033 (one fork) |
| emf_transaction | sharded | 1,000,051 | W = 8 | 1 + 1 | 8.64 ms | 10.02 ms | 1.160 (one fork) |
| plain | root | 9,989 | W = 1 | 1 + 1 | 4.22 ms | 5.18 ms | 1.225 (one fork) |
| plain | root | 9,989 | W = 64 | 1 + 1 | 112.08 ms | 110.44 ms | 0.985 (one fork) |
| plain | root | 9,989 | W = 8 | 1 + 1 | 4.63 ms | 4.33 ms | 0.934 (one fork) |
| plain | root | 30,014 | W = 1 | 1 + 1 | 3.98 ms | 3.87 ms | 0.971 (one fork) |
| plain | root | 30,014 | W = 256 | 1 + 1 | 2,806.07 ms | 2,920.51 ms | 1.041 (one fork) |
| plain | root | 30,014 | W = 64 | 1 + 1 | 101.16 ms | 117.34 ms | 1.160 (one fork) |
| plain | root | 30,014 | W = 8 | 1 + 1 | 4.39 ms | 5.33 ms | 1.214 (one fork) |
| plain | root | 99,968 | W = 1 | 1 + 1 | 4.24 ms | 3.78 ms | 0.893 (one fork) |
| plain | root | 99,968 | W = 256 | 1 + 1 | 3,179.48 ms | 3,109.41 ms | 0.978 (one fork) |
| plain | root | 99,968 | W = 64 | 1 + 1 | 120.37 ms | 106.28 ms | 0.883 (one fork) |
| plain | root | 99,968 | W = 8 | 1 + 1 | 4.32 ms | 4.31 ms | 0.997 (one fork) |
| plain | root | 300,040 | W = 1 | 1 + 1 | 4.15 ms | 3.80 ms | 0.917 (one fork) |
| plain | root | 300,040 | W = 256 | 1 + 1 | 3,061.87 ms | 3,007.58 ms | 0.982 (one fork) |
| plain | root | 300,040 | W = 64 | 1 + 1 | 110.75 ms | 121.53 ms | 1.097 (one fork) |
| plain | root | 300,040 | W = 8 | 1 + 1 | 4.76 ms | 4.11 ms | 0.862 (one fork) |
| plain | root | 1,000,025 | W = 1 | 1 + 1 | 3.98 ms | 3.68 ms | 0.924 (one fork) |
| plain | root | 1,000,025 | W = 256 | 1 + 1 | 3,236.11 ms | 3,331.34 ms | 1.029 (one fork) |
| plain | root | 1,000,025 | W = 64 | 1 + 1 | 115.76 ms | 112.36 ms | 0.971 (one fork) |
| plain | root | 1,000,025 | W = 8 | 1 + 1 | 4.56 ms | 4.36 ms | 0.956 (one fork) |
| plain | sharded | 10,027 | W = 1 | 1 + 1 | 4.11 ms | 3.58 ms | 0.872 (one fork) |
| plain | sharded | 10,027 | W = 64 | 1 + 1 | 107.32 ms | 112.11 ms | 1.045 (one fork) |
| plain | sharded | 10,027 | W = 8 | 1 + 1 | 4.47 ms | 4.26 ms | 0.953 (one fork) |
| plain | sharded | 29,990 | W = 1 | 1 + 1 | 3.95 ms | 4.03 ms | 1.021 (one fork) |
| plain | sharded | 29,990 | W = 256 | 1 + 1 | 3,030.97 ms | 3,377.58 ms | 1.114 (one fork) |
| plain | sharded | 29,990 | W = 64 | 1 + 1 | 95.41 ms | 102.01 ms | 1.069 (one fork) |
| plain | sharded | 29,990 | W = 8 | 1 + 1 | 4.20 ms | 4.13 ms | 0.983 (one fork) |
| plain | sharded | 99,994 | W = 1 | 1 + 1 | 3.97 ms | 4.20 ms | 1.057 (one fork) |
| plain | sharded | 99,994 | W = 256 | 1 + 1 | 3,140.29 ms | 2,921.67 ms | 0.930 (one fork) |
| plain | sharded | 99,994 | W = 64 | 1 + 1 | 109.95 ms | 121.95 ms | 1.109 (one fork) |
| plain | sharded | 99,994 | W = 8 | 1 + 1 | 4.29 ms | 4.16 ms | 0.969 (one fork) |
| plain | sharded | 300,027 | W = 1 | 1 + 1 | 3.75 ms | 3.95 ms | 1.052 (one fork) |
| plain | sharded | 300,027 | W = 256 | 1 + 1 | 3,033.23 ms | 2,993.16 ms | 0.987 (one fork) |
| plain | sharded | 300,027 | W = 64 | 1 + 1 | 125.21 ms | 114.04 ms | 0.911 (one fork) |
| plain | sharded | 300,027 | W = 8 | 1 + 1 | 4.37 ms | 4.94 ms | 1.131 (one fork) |
| plain | sharded | 1,000,051 | W = 1 | 1 + 1 | 3.91 ms | 3.93 ms | 1.004 (one fork) |
| plain | sharded | 1,000,051 | W = 256 | 1 + 1 | 3,064.38 ms | 3,371.91 ms | 1.100 (one fork) |
| plain | sharded | 1,000,051 | W = 64 | 1 + 1 | 104.96 ms | 110.75 ms | 1.055 (one fork) |
| plain | sharded | 1,000,051 | W = 8 | 1 + 1 | 4.19 ms | 4.27 ms | 1.017 (one fork) |

## read-mix: `heap_retained_delta`

| Access | Hub | Objects | Cell | Forks | Maps | EMF | EMF / maps (95% CI) | EMF − maps |
|---|---|--:|---|--:|--:|--:|--:|--:|
| emf_transaction | root | 9,989 | W = 1 | 1 + 1 | 316 KiB | 326 KiB | 1.032 (one fork) | +10 KiB |
| emf_transaction | root | 9,989 | W = 64 | 1 + 1 | 3,318 KiB | 3,320 KiB | 1.001 (one fork) | +3 KiB |
| emf_transaction | root | 9,989 | W = 8 | 1 + 1 | 647 KiB | 656 KiB | 1.014 (one fork) | +9 KiB |
| emf_transaction | root | 30,014 | W = 1 | 1 + 1 | 864 KiB | 894 KiB | 1.035 (one fork) | +30 KiB |
| emf_transaction | root | 30,014 | W = 256 | 1 + 1 | 6,074 KiB | 6,060 KiB | 0.998 (one fork) | -14 KiB |
| emf_transaction | root | 30,014 | W = 64 | 1 + 1 | 3,895 KiB | 3,913 KiB | 1.005 (one fork) | +18 KiB |
| emf_transaction | root | 30,014 | W = 8 | 1 + 1 | 1,200 KiB | 1,230 KiB | 1.025 (one fork) | +30 KiB |
| emf_transaction | root | 99,968 | W = 1 | 1 + 1 | 2,651 KiB | 2,751 KiB | 1.038 (one fork) | +100 KiB |
| emf_transaction | root | 99,968 | W = 256 | 1 + 1 | 8,290 KiB | 8,346 KiB | 1.007 (one fork) | +57 KiB |
| emf_transaction | root | 99,968 | W = 64 | 1 + 1 | 5,901 KiB | 6,000 KiB | 1.017 (one fork) | +99 KiB |
| emf_transaction | root | 99,968 | W = 8 | 1 + 1 | 3,008 KiB | 3,105 KiB | 1.032 (one fork) | +97 KiB |
| emf_transaction | root | 300,040 | W = 1 | 1 + 1 | 7,897 KiB | 8,179 KiB | 1.036 (one fork) | +282 KiB |
| emf_transaction | root | 300,040 | W = 256 | 1 + 1 | 14,957 KiB | 15,222 KiB | 1.018 (one fork) | +265 KiB |
| emf_transaction | root | 300,040 | W = 64 | 1 + 1 | 11,615 KiB | 11,867 KiB | 1.022 (one fork) | +252 KiB |
| emf_transaction | root | 300,040 | W = 8 | 1 + 1 | 8,305 KiB | 8,586 KiB | 1.034 (one fork) | +281 KiB |
| emf_transaction | root | 1,000,025 | W = 1 | 1 + 1 | 25,845 KiB | 26,934 KiB | 1.042 (one fork) | +1,089 KiB |
| emf_transaction | root | 1,000,025 | W = 256 | 1 + 1 | 37,866 KiB | 38,753 KiB | 1.023 (one fork) | +887 KiB |
| emf_transaction | root | 1,000,025 | W = 64 | 1 + 1 | 31,356 KiB | 32,367 KiB | 1.032 (one fork) | +1,011 KiB |
| emf_transaction | root | 1,000,025 | W = 8 | 1 + 1 | 26,515 KiB | 27,523 KiB | 1.038 (one fork) | +1,009 KiB |
| emf_transaction | sharded | 10,027 | W = 1 | 1 + 1 | 150 KiB | 160 KiB | 1.070 (one fork) | +11 KiB |
| emf_transaction | sharded | 10,027 | W = 64 | 1 + 1 | 3,180 KiB | 3,185 KiB | 1.002 (one fork) | +5 KiB |
| emf_transaction | sharded | 10,027 | W = 8 | 1 + 1 | 485 KiB | 495 KiB | 1.020 (one fork) | +10 KiB |
| emf_transaction | sharded | 29,990 | W = 1 | 1 + 1 | 341 KiB | 373 KiB | 1.091 (one fork) | +31 KiB |
| emf_transaction | sharded | 29,990 | W = 256 | 1 + 1 | 5,587 KiB | 5,585 KiB | 1.000 (one fork) | -2 KiB |
| emf_transaction | sharded | 29,990 | W = 64 | 1 + 1 | 3,403 KiB | 3,430 KiB | 1.008 (one fork) | +28 KiB |
| emf_transaction | sharded | 29,990 | W = 8 | 1 + 1 | 680 KiB | 713 KiB | 1.048 (one fork) | +33 KiB |
| emf_transaction | sharded | 99,994 | W = 1 | 1 + 1 | 1,036 KiB | 1,134 KiB | 1.095 (one fork) | +98 KiB |
| emf_transaction | sharded | 99,994 | W = 256 | 1 + 1 | 6,713 KiB | 6,785 KiB | 1.011 (one fork) | +72 KiB |
| emf_transaction | sharded | 99,994 | W = 64 | 1 + 1 | 4,260 KiB | 4,366 KiB | 1.025 (one fork) | +106 KiB |
| emf_transaction | sharded | 99,994 | W = 8 | 1 + 1 | 1,400 KiB | 1,503 KiB | 1.074 (one fork) | +103 KiB |
| emf_transaction | sharded | 300,027 | W = 1 | 1 + 1 | 3,001 KiB | 3,310 KiB | 1.103 (one fork) | +310 KiB |
| emf_transaction | sharded | 300,027 | W = 256 | 1 + 1 | 9,972 KiB | 10,260 KiB | 1.029 (one fork) | +288 KiB |
| emf_transaction | sharded | 300,027 | W = 64 | 1 + 1 | 6,686 KiB | 6,996 KiB | 1.046 (one fork) | +310 KiB |
| emf_transaction | sharded | 300,027 | W = 8 | 1 + 1 | 3,423 KiB | 3,717 KiB | 1.086 (one fork) | +294 KiB |
| emf_transaction | sharded | 1,000,051 | W = 1 | 1 + 1 | 9,701 KiB | 10,774 KiB | 1.111 (one fork) | +1,074 KiB |
| emf_transaction | sharded | 1,000,051 | W = 256 | 1 + 1 | 21,614 KiB | 22,658 KiB | 1.048 (one fork) | +1,044 KiB |
| emf_transaction | sharded | 1,000,051 | W = 64 | 1 + 1 | 15,010 KiB | 16,112 KiB | 1.073 (one fork) | +1,102 KiB |
| emf_transaction | sharded | 1,000,051 | W = 8 | 1 + 1 | 10,400 KiB | 11,468 KiB | 1.103 (one fork) | +1,068 KiB |
| plain | root | 9,989 | W = 1 | 1 + 1 | 316 KiB | 326 KiB | 1.031 (one fork) | +10 KiB |
| plain | root | 9,989 | W = 64 | 1 + 1 | 3,255 KiB | 3,258 KiB | 1.001 (one fork) | +3 KiB |
| plain | root | 9,989 | W = 8 | 1 + 1 | 652 KiB | 662 KiB | 1.014 (one fork) | +9 KiB |
| plain | root | 30,014 | W = 1 | 1 + 1 | 864 KiB | 894 KiB | 1.035 (one fork) | +30 KiB |
| plain | root | 30,014 | W = 256 | 1 + 1 | 5,991 KiB | 5,984 KiB | 0.999 (one fork) | -7 KiB |
| plain | root | 30,014 | W = 64 | 1 + 1 | 3,811 KiB | 3,834 KiB | 1.006 (one fork) | +24 KiB |
| plain | root | 30,014 | W = 8 | 1 + 1 | 1,205 KiB | 1,222 KiB | 1.014 (one fork) | +17 KiB |
| plain | root | 99,968 | W = 1 | 1 + 1 | 2,675 KiB | 2,765 KiB | 1.034 (one fork) | +90 KiB |
| plain | root | 99,968 | W = 256 | 1 + 1 | 8,210 KiB | 8,267 KiB | 1.007 (one fork) | +57 KiB |
| plain | root | 99,968 | W = 64 | 1 + 1 | 5,864 KiB | 5,953 KiB | 1.015 (one fork) | +89 KiB |
| plain | root | 99,968 | W = 8 | 1 + 1 | 3,034 KiB | 3,120 KiB | 1.028 (one fork) | +86 KiB |
| plain | root | 300,040 | W = 1 | 1 + 1 | 7,905 KiB | 8,220 KiB | 1.040 (one fork) | +316 KiB |
| plain | root | 300,040 | W = 256 | 1 + 1 | 14,872 KiB | 15,126 KiB | 1.017 (one fork) | +254 KiB |
| plain | root | 300,040 | W = 64 | 1 + 1 | 11,484 KiB | 11,857 KiB | 1.032 (one fork) | +372 KiB |
| plain | root | 300,040 | W = 8 | 1 + 1 | 8,342 KiB | 8,607 KiB | 1.032 (one fork) | +265 KiB |
| plain | root | 1,000,025 | W = 1 | 1 + 1 | 25,891 KiB | 26,883 KiB | 1.038 (one fork) | +992 KiB |
| plain | root | 1,000,025 | W = 256 | 1 + 1 | 37,770 KiB | 38,675 KiB | 1.024 (one fork) | +904 KiB |
| plain | root | 1,000,025 | W = 64 | 1 + 1 | 31,321 KiB | 32,266 KiB | 1.030 (one fork) | +946 KiB |
| plain | root | 1,000,025 | W = 8 | 1 + 1 | 26,486 KiB | 27,510 KiB | 1.039 (one fork) | +1,025 KiB |
| plain | sharded | 10,027 | W = 1 | 1 + 1 | 150 KiB | 161 KiB | 1.070 (one fork) | +11 KiB |
| plain | sharded | 10,027 | W = 64 | 1 + 1 | 3,113 KiB | 3,108 KiB | 0.998 (one fork) | -5 KiB |
| plain | sharded | 10,027 | W = 8 | 1 + 1 | 490 KiB | 500 KiB | 1.020 (one fork) | +10 KiB |
| plain | sharded | 29,990 | W = 1 | 1 + 1 | 342 KiB | 373 KiB | 1.092 (one fork) | +31 KiB |
| plain | sharded | 29,990 | W = 256 | 1 + 1 | 5,518 KiB | 5,507 KiB | 0.998 (one fork) | -11 KiB |
| plain | sharded | 29,990 | W = 64 | 1 + 1 | 3,322 KiB | 3,347 KiB | 1.008 (one fork) | +25 KiB |
| plain | sharded | 29,990 | W = 8 | 1 + 1 | 685 KiB | 716 KiB | 1.045 (one fork) | +31 KiB |
| plain | sharded | 99,994 | W = 1 | 1 + 1 | 1,050 KiB | 1,151 KiB | 1.096 (one fork) | +101 KiB |
| plain | sharded | 99,994 | W = 256 | 1 + 1 | 6,609 KiB | 6,686 KiB | 1.012 (one fork) | +77 KiB |
| plain | sharded | 99,994 | W = 64 | 1 + 1 | 4,138 KiB | 4,291 KiB | 1.037 (one fork) | +153 KiB |
| plain | sharded | 99,994 | W = 8 | 1 + 1 | 1,426 KiB | 1,525 KiB | 1.069 (one fork) | +99 KiB |
| plain | sharded | 300,027 | W = 1 | 1 + 1 | 3,008 KiB | 3,311 KiB | 1.101 (one fork) | +303 KiB |
| plain | sharded | 300,027 | W = 256 | 1 + 1 | 9,888 KiB | 10,169 KiB | 1.028 (one fork) | +281 KiB |
| plain | sharded | 300,027 | W = 64 | 1 + 1 | 6,630 KiB | 6,937 KiB | 1.046 (one fork) | +307 KiB |
| plain | sharded | 300,027 | W = 8 | 1 + 1 | 3,424 KiB | 3,773 KiB | 1.102 (one fork) | +350 KiB |
| plain | sharded | 1,000,051 | W = 1 | 1 + 1 | 9,765 KiB | 10,756 KiB | 1.102 (one fork) | +991 KiB |
| plain | sharded | 1,000,051 | W = 256 | 1 + 1 | 21,535 KiB | 22,563 KiB | 1.048 (one fork) | +1,028 KiB |
| plain | sharded | 1,000,051 | W = 64 | 1 + 1 | 14,879 KiB | 15,974 KiB | 1.074 (one fork) | +1,096 KiB |
| plain | sharded | 1,000,051 | W = 8 | 1 + 1 | 10,382 KiB | 11,460 KiB | 1.104 (one fork) | +1,078 KiB |

## Pooled over cells

The geometric mean of the cells' ratios, with a 95% bootstrap interval that resamples every cell's forks at once, or, where a cell has one fork a side, the cells.

| Experiment | Metric | Access | Cells | EMF / maps (95% CI) | Resampled |
|---|---|---|--:|--:|---|
| read-mix | `read_mix_time` | emf_transaction | 38 | 1.004 (0.972–1.033) | cells |
| read-mix | `read_mix_time` | plain | 38 | 1.007 (0.979–1.035) | cells |
| read-mix | `heap_retained_delta` | emf_transaction | 38 | 1.039 (1.029–1.049) | cells |
| read-mix | `heap_retained_delta` | plain | 38 | 1.039 (1.029–1.049) | cells |
