<!-- SPDX-License-Identifier: EPL-2.0 -->

# Bookkeeping cost, run `2026-12-05-08f9c62-4`

ADR 0015's EMF bookkeeping (dynamic EMF) against today's maps, Tessera only, at the equal heap. Each side's value is the median over forks of each fork's median; the ratio is EMF over maps, with a 95% bootstrap interval. Written by `tools/research/bookkeeping_cost.py`.

## eviction-budget: `read_time`

| Access | Hub | Objects | Cell | Forks | Maps | EMF | EMF / maps (95% CI) |
|---|---|--:|---|--:|--:|--:|--:|
| emf_transaction | root | 99,968 | B = 1, W = 1123, uniform | 3 + 3 | 2,740.09 ms | 2,524.59 ms | 0.921 (0.851–1.074) |
| emf_transaction | root | 99,968 | B = 1, W = 1123, zipf | 3 + 3 | 2,598.69 ms | 2,635.34 ms | 1.014 (0.913–1.144) |
| emf_transaction | root | 99,968 | B = 1024, W = 1123, uniform | 3 + 3 | 1,391.77 ms | 1,564.26 ms | 1.124 (0.929–1.366) |
| emf_transaction | root | 99,968 | B = 1024, W = 1123, zipf | 3 + 3 | 1,023.10 ms | 1,114.08 ms | 1.089 (0.949–1.144) |
| emf_transaction | root | 99,968 | B = 1124, W = 1123, uniform | 3 + 3 | 1,591.67 ms | 1,444.82 ms | 0.908 (0.878–1.131) |
| emf_transaction | root | 99,968 | B = 1124, W = 1123, zipf | 3 + 3 | 1,174.31 ms | 1,050.63 ms | 0.895 (0.770–1.148) |
| emf_transaction | root | 99,968 | B = 16, W = 1123, uniform | 3 + 3 | 2,668.28 ms | 2,752.45 ms | 1.032 (0.999–1.197) |
| emf_transaction | root | 99,968 | B = 16, W = 1123, zipf | 3 + 3 | 2,305.88 ms | 2,262.99 ms | 0.981 (0.910–1.123) |
| emf_transaction | root | 99,968 | B = 256, W = 1123, uniform | 3 + 3 | 2,352.16 ms | 2,402.60 ms | 1.021 (0.813–1.289) |
| emf_transaction | root | 99,968 | B = 256, W = 1123, zipf | 3 + 3 | 1,374.03 ms | 1,531.13 ms | 1.114 (1.002–1.389) |
| emf_transaction | root | 99,968 | B = 4, W = 1123, uniform | 3 + 3 | 2,759.10 ms | 2,696.75 ms | 0.977 (0.896–1.105) |
| emf_transaction | root | 99,968 | B = 4, W = 1123, zipf | 3 + 3 | 2,530.66 ms | 2,421.28 ms | 0.957 (0.837–1.088) |
| emf_transaction | root | 99,968 | B = 64, W = 1123, uniform | 3 + 3 | 2,497.99 ms | 2,560.50 ms | 1.025 (0.986–1.084) |
| emf_transaction | root | 99,968 | B = 64, W = 1123, zipf | 3 + 3 | 1,988.56 ms | 1,877.84 ms | 0.944 (0.886–1.092) |
| emf_transaction | sharded | 99,994 | B = 1, W = 1107, uniform | 3 + 3 | 2,844.09 ms | 3,033.77 ms | 1.067 (1.005–1.121) |
| emf_transaction | sharded | 99,994 | B = 1, W = 1107, zipf | 3 + 3 | 2,850.98 ms | 2,844.17 ms | 0.998 (0.904–1.303) |
| emf_transaction | sharded | 99,994 | B = 1024, W = 1107, uniform | 3 + 3 | 1,562.96 ms | 1,619.53 ms | 1.036 (1.012–1.383) |
| emf_transaction | sharded | 99,994 | B = 1024, W = 1107, zipf | 3 + 3 | 1,218.05 ms | 1,267.14 ms | 1.040 (0.839–1.084) |
| emf_transaction | sharded | 99,994 | B = 1178, W = 1107, uniform | 3 + 3 | 1,692.41 ms | 1,884.05 ms | 1.113 (0.953–1.297) |
| emf_transaction | sharded | 99,994 | B = 1178, W = 1107, zipf | 3 + 3 | 1,086.79 ms | 1,110.87 ms | 1.022 (0.880–1.102) |
| emf_transaction | sharded | 99,994 | B = 16, W = 1107, uniform | 3 + 3 | 2,804.27 ms | 3,113.58 ms | 1.110 (0.951–1.137) |
| emf_transaction | sharded | 99,994 | B = 16, W = 1107, zipf | 3 + 3 | 2,488.15 ms | 2,411.02 ms | 0.969 (0.884–1.067) |
| emf_transaction | sharded | 99,994 | B = 256, W = 1107, uniform | 3 + 3 | 2,637.15 ms | 2,595.50 ms | 0.984 (0.879–1.291) |
| emf_transaction | sharded | 99,994 | B = 256, W = 1107, zipf | 3 + 3 | 1,734.33 ms | 1,555.38 ms | 0.897 (0.845–0.938) |
| emf_transaction | sharded | 99,994 | B = 4, W = 1107, uniform | 3 + 3 | 2,651.07 ms | 2,904.85 ms | 1.096 (0.973–1.198) |
| emf_transaction | sharded | 99,994 | B = 4, W = 1107, zipf | 3 + 3 | 2,710.51 ms | 2,929.58 ms | 1.081 (0.991–1.141) |
| emf_transaction | sharded | 99,994 | B = 64, W = 1107, uniform | 3 + 3 | 3,004.76 ms | 2,877.82 ms | 0.958 (0.929–1.116) |
| emf_transaction | sharded | 99,994 | B = 64, W = 1107, zipf | 3 + 3 | 2,076.56 ms | 2,174.17 ms | 1.047 (0.904–1.078) |
| plain | root | 99,968 | B = 1, W = 1123, uniform | 3 + 3 | 2,423.94 ms | 2,654.76 ms | 1.095 (0.961–1.406) |
| plain | root | 99,968 | B = 1, W = 1123, zipf | 3 + 3 | 2,307.26 ms | 2,302.65 ms | 0.998 (0.955–1.091) |
| plain | root | 99,968 | B = 1024, W = 1123, uniform | 3 + 3 | 1,384.79 ms | 1,439.23 ms | 1.039 (0.868–1.071) |
| plain | root | 99,968 | B = 1024, W = 1123, zipf | 3 + 3 | 965.47 ms | 1,015.22 ms | 1.052 (0.950–1.124) |
| plain | root | 99,968 | B = 1124, W = 1123, uniform | 3 + 3 | 1,497.64 ms | 1,480.66 ms | 0.989 (0.807–1.140) |
| plain | root | 99,968 | B = 1124, W = 1123, zipf | 3 + 3 | 1,178.92 ms | 1,155.10 ms | 0.980 (0.878–1.076) |
| plain | root | 99,968 | B = 16, W = 1123, uniform | 3 + 3 | 2,654.82 ms | 2,488.60 ms | 0.937 (0.806–1.167) |
| plain | root | 99,968 | B = 16, W = 1123, zipf | 3 + 3 | 1,990.78 ms | 2,165.78 ms | 1.088 (0.934–1.178) |
| plain | root | 99,968 | B = 256, W = 1123, uniform | 3 + 3 | 2,256.38 ms | 2,336.38 ms | 1.035 (0.951–1.269) |
| plain | root | 99,968 | B = 256, W = 1123, zipf | 3 + 3 | 1,309.79 ms | 1,434.37 ms | 1.095 (0.943–1.272) |
| plain | root | 99,968 | B = 4, W = 1123, uniform | 3 + 3 | 2,430.54 ms | 2,685.02 ms | 1.105 (1.068–1.206) |
| plain | root | 99,968 | B = 4, W = 1123, zipf | 3 + 3 | 2,318.26 ms | 2,283.81 ms | 0.985 (0.908–1.119) |
| plain | root | 99,968 | B = 64, W = 1123, uniform | 3 + 3 | 2,511.10 ms | 2,358.72 ms | 0.939 (0.917–1.089) |
| plain | root | 99,968 | B = 64, W = 1123, zipf | 3 + 3 | 1,993.84 ms | 1,787.61 ms | 0.897 (0.813–1.064) |
| plain | sharded | 99,994 | B = 1, W = 1107, uniform | 3 + 3 | 2,761.71 ms | 3,039.77 ms | 1.101 (0.966–1.205) |
| plain | sharded | 99,994 | B = 1, W = 1107, zipf | 3 + 3 | 2,491.63 ms | 2,553.09 ms | 1.025 (0.929–1.076) |
| plain | sharded | 99,994 | B = 1024, W = 1107, uniform | 3 + 3 | 1,457.48 ms | 1,479.03 ms | 1.015 (0.891–1.150) |
| plain | sharded | 99,994 | B = 1024, W = 1107, zipf | 3 + 3 | 1,173.39 ms | 1,218.04 ms | 1.038 (0.955–1.154) |
| plain | sharded | 99,994 | B = 1178, W = 1107, uniform | 3 + 3 | 1,532.17 ms | 1,512.44 ms | 0.987 (0.717–1.254) |
| plain | sharded | 99,994 | B = 1178, W = 1107, zipf | 3 + 3 | 1,109.15 ms | 1,122.59 ms | 1.012 (0.859–1.181) |
| plain | sharded | 99,994 | B = 16, W = 1107, uniform | 3 + 3 | 2,635.12 ms | 2,714.04 ms | 1.030 (0.856–1.129) |
| plain | sharded | 99,994 | B = 16, W = 1107, zipf | 3 + 3 | 2,525.91 ms | 2,394.56 ms | 0.948 (0.921–0.993) |
| plain | sharded | 99,994 | B = 256, W = 1107, uniform | 3 + 3 | 2,362.71 ms | 2,559.89 ms | 1.083 (1.000–1.145) |
| plain | sharded | 99,994 | B = 256, W = 1107, zipf | 3 + 3 | 1,510.15 ms | 1,583.43 ms | 1.049 (0.930–1.189) |
| plain | sharded | 99,994 | B = 4, W = 1107, uniform | 3 + 3 | 2,726.72 ms | 2,977.31 ms | 1.092 (0.994–1.175) |
| plain | sharded | 99,994 | B = 4, W = 1107, zipf | 3 + 3 | 2,866.19 ms | 2,807.12 ms | 0.979 (0.847–1.083) |
| plain | sharded | 99,994 | B = 64, W = 1107, uniform | 3 + 3 | 2,628.96 ms | 2,875.35 ms | 1.094 (0.840–1.156) |
| plain | sharded | 99,994 | B = 64, W = 1107, zipf | 3 + 3 | 2,056.41 ms | 1,895.91 ms | 0.922 (0.846–1.137) |

## eviction-budget: `heap_used_after`

| Access | Hub | Objects | Cell | Forks | Maps | EMF | EMF / maps (95% CI) | EMF − maps |
|---|---|--:|---|--:|--:|--:|--:|--:|
| emf_transaction | root | 99,968 | B = 1, W = 1123, uniform | 3 + 3 | 20,728 KiB | 20,749 KiB | 1.001 (0.998–1.003) | +21 KiB |
| emf_transaction | root | 99,968 | B = 1, W = 1123, zipf | 3 + 3 | 17,162 KiB | 17,191 KiB | 1.002 (0.997–1.006) | +29 KiB |
| emf_transaction | root | 99,968 | B = 1024, W = 1123, uniform | 3 + 3 | 54,642 KiB | 54,639 KiB | 1.000 (0.998–1.000) | -3 KiB |
| emf_transaction | root | 99,968 | B = 1024, W = 1123, zipf | 3 + 3 | 38,100 KiB | 38,260 KiB | 1.004 (0.999–1.006) | +161 KiB |
| emf_transaction | root | 99,968 | B = 1124, W = 1123, uniform | 3 + 3 | 54,558 KiB | 54,682 KiB | 1.002 (1.002–1.003) | +125 KiB |
| emf_transaction | root | 99,968 | B = 1124, W = 1123, zipf | 3 + 3 | 38,172 KiB | 38,200 KiB | 1.001 (0.999–1.004) | +29 KiB |
| emf_transaction | root | 99,968 | B = 16, W = 1123, uniform | 3 + 3 | 21,295 KiB | 21,190 KiB | 0.995 (0.993–1.005) | -105 KiB |
| emf_transaction | root | 99,968 | B = 16, W = 1123, zipf | 3 + 3 | 17,615 KiB | 17,643 KiB | 1.002 (1.000–1.004) | +28 KiB |
| emf_transaction | root | 99,968 | B = 256, W = 1123, uniform | 3 + 3 | 30,294 KiB | 30,261 KiB | 0.999 (0.997–1.001) | -33 KiB |
| emf_transaction | root | 99,968 | B = 256, W = 1123, zipf | 3 + 3 | 26,578 KiB | 26,719 KiB | 1.005 (1.002–1.010) | +140 KiB |
| emf_transaction | root | 99,968 | B = 4, W = 1123, uniform | 3 + 3 | 20,782 KiB | 20,759 KiB | 0.999 (0.994–1.006) | -24 KiB |
| emf_transaction | root | 99,968 | B = 4, W = 1123, zipf | 3 + 3 | 17,180 KiB | 17,224 KiB | 1.003 (1.000–1.003) | +44 KiB |
| emf_transaction | root | 99,968 | B = 64, W = 1123, uniform | 3 + 3 | 23,051 KiB | 23,058 KiB | 1.000 (0.995–1.007) | +8 KiB |
| emf_transaction | root | 99,968 | B = 64, W = 1123, zipf | 3 + 3 | 19,333 KiB | 19,359 KiB | 1.001 (0.998–1.005) | +26 KiB |
| emf_transaction | sharded | 99,994 | B = 1, W = 1107, uniform | 3 + 3 | 19,514 KiB | 19,512 KiB | 1.000 (0.996–1.010) | -2 KiB |
| emf_transaction | sharded | 99,994 | B = 1, W = 1107, zipf | 3 + 3 | 15,637 KiB | 15,721 KiB | 1.005 (1.000–1.009) | +84 KiB |
| emf_transaction | sharded | 99,994 | B = 1024, W = 1107, uniform | 3 + 3 | 56,229 KiB | 56,370 KiB | 1.002 (0.997–1.004) | +140 KiB |
| emf_transaction | sharded | 99,994 | B = 1024, W = 1107, zipf | 3 + 3 | 38,377 KiB | 38,504 KiB | 1.003 (1.001–1.005) | +127 KiB |
| emf_transaction | sharded | 99,994 | B = 1178, W = 1107, uniform | 3 + 3 | 56,226 KiB | 56,360 KiB | 1.002 (0.997–1.004) | +134 KiB |
| emf_transaction | sharded | 99,994 | B = 1178, W = 1107, zipf | 3 + 3 | 38,419 KiB | 38,570 KiB | 1.004 (1.003–1.005) | +151 KiB |
| emf_transaction | sharded | 99,994 | B = 16, W = 1107, uniform | 3 + 3 | 20,015 KiB | 19,979 KiB | 0.998 (0.991–1.002) | -36 KiB |
| emf_transaction | sharded | 99,994 | B = 16, W = 1107, zipf | 3 + 3 | 16,070 KiB | 16,142 KiB | 1.004 (1.002–1.006) | +71 KiB |
| emf_transaction | sharded | 99,994 | B = 256, W = 1107, uniform | 3 + 3 | 29,018 KiB | 28,993 KiB | 0.999 (0.998–1.005) | -26 KiB |
| emf_transaction | sharded | 99,994 | B = 256, W = 1107, zipf | 3 + 3 | 24,915 KiB | 24,943 KiB | 1.001 (0.999–1.006) | +28 KiB |
| emf_transaction | sharded | 99,994 | B = 4, W = 1107, uniform | 3 + 3 | 19,489 KiB | 19,573 KiB | 1.004 (0.995–1.011) | +84 KiB |
| emf_transaction | sharded | 99,994 | B = 4, W = 1107, zipf | 3 + 3 | 15,670 KiB | 15,727 KiB | 1.004 (1.001–1.006) | +57 KiB |
| emf_transaction | sharded | 99,994 | B = 64, W = 1107, uniform | 3 + 3 | 21,899 KiB | 21,841 KiB | 0.997 (0.993–1.009) | -58 KiB |
| emf_transaction | sharded | 99,994 | B = 64, W = 1107, zipf | 3 + 3 | 17,768 KiB | 17,894 KiB | 1.007 (1.001–1.010) | +125 KiB |
| plain | root | 99,968 | B = 1, W = 1123, uniform | 3 + 3 | 20,296 KiB | 20,210 KiB | 0.996 (0.992–0.999) | -86 KiB |
| plain | root | 99,968 | B = 1, W = 1123, zipf | 3 + 3 | 16,677 KiB | 16,700 KiB | 1.001 (0.999–1.003) | +23 KiB |
| plain | root | 99,968 | B = 1024, W = 1123, uniform | 3 + 3 | 54,820 KiB | 54,861 KiB | 1.001 (1.000–1.003) | +41 KiB |
| plain | root | 99,968 | B = 1024, W = 1123, zipf | 3 + 3 | 38,107 KiB | 38,240 KiB | 1.003 (1.000–1.005) | +133 KiB |
| plain | root | 99,968 | B = 1124, W = 1123, uniform | 3 + 3 | 54,718 KiB | 54,724 KiB | 1.000 (0.998–1.002) | +7 KiB |
| plain | root | 99,968 | B = 1124, W = 1123, zipf | 3 + 3 | 38,147 KiB | 38,191 KiB | 1.001 (0.999–1.003) | +44 KiB |
| plain | root | 99,968 | B = 16, W = 1123, uniform | 3 + 3 | 20,751 KiB | 20,715 KiB | 0.998 (0.990–1.012) | -36 KiB |
| plain | root | 99,968 | B = 16, W = 1123, zipf | 3 + 3 | 17,120 KiB | 17,135 KiB | 1.001 (0.998–1.002) | +15 KiB |
| plain | root | 99,968 | B = 256, W = 1123, uniform | 3 + 3 | 29,483 KiB | 29,550 KiB | 1.002 (1.001–1.004) | +67 KiB |
| plain | root | 99,968 | B = 256, W = 1123, zipf | 3 + 3 | 26,121 KiB | 26,128 KiB | 1.000 (0.997–1.005) | +7 KiB |
| plain | root | 99,968 | B = 4, W = 1123, uniform | 3 + 3 | 20,338 KiB | 20,289 KiB | 0.998 (0.996–1.006) | -48 KiB |
| plain | root | 99,968 | B = 4, W = 1123, zipf | 3 + 3 | 16,701 KiB | 16,735 KiB | 1.002 (1.000–1.008) | +33 KiB |
| plain | root | 99,968 | B = 64, W = 1123, uniform | 3 + 3 | 22,557 KiB | 22,569 KiB | 1.001 (0.999–1.008) | +12 KiB |
| plain | root | 99,968 | B = 64, W = 1123, zipf | 3 + 3 | 18,829 KiB | 18,889 KiB | 1.003 (0.998–1.006) | +60 KiB |
| plain | sharded | 99,994 | B = 1, W = 1107, uniform | 3 + 3 | 19,005 KiB | 19,106 KiB | 1.005 (0.996–1.013) | +101 KiB |
| plain | sharded | 99,994 | B = 1, W = 1107, zipf | 3 + 3 | 15,160 KiB | 15,217 KiB | 1.004 (0.997–1.005) | +57 KiB |
| plain | sharded | 99,994 | B = 1024, W = 1107, uniform | 3 + 3 | 56,400 KiB | 56,494 KiB | 1.002 (0.999–1.003) | +94 KiB |
| plain | sharded | 99,994 | B = 1024, W = 1107, zipf | 3 + 3 | 38,309 KiB | 38,444 KiB | 1.004 (1.000–1.005) | +135 KiB |
| plain | sharded | 99,994 | B = 1178, W = 1107, uniform | 3 + 3 | 56,377 KiB | 56,515 KiB | 1.002 (1.000–1.003) | +139 KiB |
| plain | sharded | 99,994 | B = 1178, W = 1107, zipf | 3 + 3 | 38,343 KiB | 38,381 KiB | 1.001 (1.001–1.003) | +38 KiB |
| plain | sharded | 99,994 | B = 16, W = 1107, uniform | 3 + 3 | 19,547 KiB | 19,555 KiB | 1.000 (0.997–1.007) | +8 KiB |
| plain | sharded | 99,994 | B = 16, W = 1107, zipf | 3 + 3 | 15,633 KiB | 15,674 KiB | 1.003 (0.998–1.018) | +42 KiB |
| plain | sharded | 99,994 | B = 256, W = 1107, uniform | 3 + 3 | 28,315 KiB | 28,352 KiB | 1.001 (1.001–1.003) | +37 KiB |
| plain | sharded | 99,994 | B = 256, W = 1107, zipf | 3 + 3 | 24,324 KiB | 24,388 KiB | 1.003 (1.000–1.007) | +64 KiB |
| plain | sharded | 99,994 | B = 4, W = 1107, uniform | 3 + 3 | 19,104 KiB | 19,124 KiB | 1.001 (1.000–1.006) | +20 KiB |
| plain | sharded | 99,994 | B = 4, W = 1107, zipf | 3 + 3 | 15,178 KiB | 15,262 KiB | 1.006 (1.001–1.013) | +84 KiB |
| plain | sharded | 99,994 | B = 64, W = 1107, uniform | 3 + 3 | 21,351 KiB | 21,349 KiB | 1.000 (0.995–1.009) | -2 KiB |
| plain | sharded | 99,994 | B = 64, W = 1107, zipf | 3 + 3 | 17,326 KiB | 17,324 KiB | 1.000 (0.994–1.006) | -1 KiB |

## Pooled over cells

The geometric mean of the cells' ratios, with a 95% bootstrap interval that resamples every cell's forks at once, or, where a cell has one fork a side, the cells.

| Experiment | Metric | Access | Cells | EMF / maps (95% CI) | Resampled |
|---|---|---|--:|--:|---|
| eviction-budget | `read_time` | emf_transaction | 28 | 1.013 (0.995–1.051) | forks |
| eviction-budget | `read_time` | plain | 28 | 1.020 (0.992–1.047) | forks |
| eviction-budget | `heap_used_after` | emf_transaction | 28 | 1.002 (1.001–1.003) | forks |
| eviction-budget | `heap_used_after` | plain | 28 | 1.001 (1.001–1.003) | forks |
