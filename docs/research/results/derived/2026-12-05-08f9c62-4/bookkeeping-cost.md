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

## eviction-budget: `heap_retained_delta`

| Access | Hub | Objects | Cell | Forks | Maps | EMF | EMF / maps (95% CI) | EMF − maps |
|---|---|--:|---|--:|--:|--:|--:|--:|
| emf_transaction | root | 99,968 | B = 1, W = 1123, uniform | 3 + 3 | 11,077 KiB | 10,968 KiB | 0.990 (0.984–0.994) | -109 KiB |
| emf_transaction | root | 99,968 | B = 1, W = 1123, zipf | 3 + 3 | 7,506 KiB | 7,407 KiB | 0.987 (0.976–0.996) | -99 KiB |
| emf_transaction | root | 99,968 | B = 1024, W = 1123, uniform | 3 + 3 | 44,989 KiB | 44,851 KiB | 0.997 (0.995–0.997) | -138 KiB |
| emf_transaction | root | 99,968 | B = 1024, W = 1123, zipf | 3 + 3 | 28,449 KiB | 28,476 KiB | 1.001 (0.994–1.003) | +27 KiB |
| emf_transaction | root | 99,968 | B = 1124, W = 1123, uniform | 3 + 3 | 44,905 KiB | 44,897 KiB | 1.000 (0.999–1.001) | -7 KiB |
| emf_transaction | root | 99,968 | B = 1124, W = 1123, zipf | 3 + 3 | 28,521 KiB | 28,417 KiB | 0.996 (0.995–1.000) | -104 KiB |
| emf_transaction | root | 99,968 | B = 16, W = 1123, uniform | 3 + 3 | 11,639 KiB | 11,405 KiB | 0.980 (0.976–0.998) | -233 KiB |
| emf_transaction | root | 99,968 | B = 16, W = 1123, zipf | 3 + 3 | 7,960 KiB | 7,855 KiB | 0.987 (0.983–0.992) | -105 KiB |
| emf_transaction | root | 99,968 | B = 256, W = 1123, uniform | 3 + 3 | 20,643 KiB | 20,475 KiB | 0.992 (0.989–0.995) | -168 KiB |
| emf_transaction | root | 99,968 | B = 256, W = 1123, zipf | 3 + 3 | 16,922 KiB | 16,935 KiB | 1.001 (0.996–1.007) | +13 KiB |
| emf_transaction | root | 99,968 | B = 4, W = 1123, uniform | 3 + 3 | 11,129 KiB | 10,973 KiB | 0.986 (0.976–0.999) | -155 KiB |
| emf_transaction | root | 99,968 | B = 4, W = 1123, zipf | 3 + 3 | 7,527 KiB | 7,441 KiB | 0.989 (0.983–0.989) | -86 KiB |
| emf_transaction | root | 99,968 | B = 64, W = 1123, uniform | 3 + 3 | 13,396 KiB | 13,276 KiB | 0.991 (0.981–1.002) | -120 KiB |
| emf_transaction | root | 99,968 | B = 64, W = 1123, zipf | 3 + 3 | 9,679 KiB | 9,572 KiB | 0.989 (0.982–0.996) | -107 KiB |
| emf_transaction | sharded | 99,994 | B = 1, W = 1107, uniform | 3 + 3 | 11,512 KiB | 11,336 KiB | 0.985 (0.975–1.003) | -176 KiB |
| emf_transaction | sharded | 99,994 | B = 1, W = 1107, zipf | 3 + 3 | 7,634 KiB | 7,547 KiB | 0.989 (0.978–0.996) | -87 KiB |
| emf_transaction | sharded | 99,994 | B = 1024, W = 1107, uniform | 3 + 3 | 48,227 KiB | 48,194 KiB | 0.999 (0.993–1.001) | -32 KiB |
| emf_transaction | sharded | 99,994 | B = 1024, W = 1107, zipf | 3 + 3 | 30,374 KiB | 30,299 KiB | 0.998 (0.995–1.001) | -75 KiB |
| emf_transaction | sharded | 99,994 | B = 1178, W = 1107, uniform | 3 + 3 | 48,223 KiB | 48,141 KiB | 0.998 (0.993–1.001) | -82 KiB |
| emf_transaction | sharded | 99,994 | B = 1178, W = 1107, zipf | 3 + 3 | 30,418 KiB | 30,396 KiB | 0.999 (0.998–1.000) | -22 KiB |
| emf_transaction | sharded | 99,994 | B = 16, W = 1107, uniform | 3 + 3 | 12,014 KiB | 11,782 KiB | 0.981 (0.968–0.990) | -231 KiB |
| emf_transaction | sharded | 99,994 | B = 16, W = 1107, zipf | 3 + 3 | 8,068 KiB | 7,967 KiB | 0.987 (0.983–0.990) | -101 KiB |
| emf_transaction | sharded | 99,994 | B = 256, W = 1107, uniform | 3 + 3 | 21,015 KiB | 20,818 KiB | 0.991 (0.990–0.998) | -197 KiB |
| emf_transaction | sharded | 99,994 | B = 256, W = 1107, zipf | 3 + 3 | 16,912 KiB | 16,724 KiB | 0.989 (0.986–0.999) | -189 KiB |
| emf_transaction | sharded | 99,994 | B = 4, W = 1107, uniform | 3 + 3 | 11,489 KiB | 11,356 KiB | 0.988 (0.977–1.004) | -133 KiB |
| emf_transaction | sharded | 99,994 | B = 4, W = 1107, zipf | 3 + 3 | 7,667 KiB | 7,510 KiB | 0.979 (0.975–0.989) | -158 KiB |
| emf_transaction | sharded | 99,994 | B = 64, W = 1107, uniform | 3 + 3 | 13,899 KiB | 13,621 KiB | 0.980 (0.976–1.002) | -278 KiB |
| emf_transaction | sharded | 99,994 | B = 64, W = 1107, zipf | 3 + 3 | 9,766 KiB | 9,718 KiB | 0.995 (0.983–1.001) | -48 KiB |
| plain | root | 99,968 | B = 1, W = 1123, uniform | 3 + 3 | 11,136 KiB | 10,843 KiB | 0.974 (0.969–0.979) | -293 KiB |
| plain | root | 99,968 | B = 1, W = 1123, zipf | 3 + 3 | 7,501 KiB | 7,334 KiB | 0.978 (0.973–0.981) | -167 KiB |
| plain | root | 99,968 | B = 1024, W = 1123, uniform | 3 + 3 | 45,645 KiB | 45,495 KiB | 0.997 (0.996–1.001) | -150 KiB |
| plain | root | 99,968 | B = 1024, W = 1123, zipf | 3 + 3 | 28,930 KiB | 28,888 KiB | 0.999 (0.993–1.001) | -43 KiB |
| plain | root | 99,968 | B = 1124, W = 1123, uniform | 3 + 3 | 45,541 KiB | 45,357 KiB | 0.996 (0.993–0.998) | -184 KiB |
| plain | root | 99,968 | B = 1124, W = 1123, zipf | 3 + 3 | 28,968 KiB | 28,822 KiB | 0.995 (0.992–0.998) | -146 KiB |
| plain | root | 99,968 | B = 16, W = 1123, uniform | 3 + 3 | 11,574 KiB | 11,350 KiB | 0.981 (0.965–1.004) | -224 KiB |
| plain | root | 99,968 | B = 16, W = 1123, zipf | 3 + 3 | 7,958 KiB | 7,771 KiB | 0.976 (0.973–0.982) | -187 KiB |
| plain | root | 99,968 | B = 256, W = 1123, uniform | 3 + 3 | 20,319 KiB | 20,183 KiB | 0.993 (0.992–0.997) | -136 KiB |
| plain | root | 99,968 | B = 256, W = 1123, zipf | 3 + 3 | 16,944 KiB | 16,761 KiB | 0.989 (0.984–0.996) | -183 KiB |
| plain | root | 99,968 | B = 4, W = 1123, uniform | 3 + 3 | 11,161 KiB | 10,922 KiB | 0.979 (0.975–0.993) | -239 KiB |
| plain | root | 99,968 | B = 4, W = 1123, zipf | 3 + 3 | 7,527 KiB | 7,366 KiB | 0.979 (0.973–0.992) | -161 KiB |
| plain | root | 99,968 | B = 64, W = 1123, uniform | 3 + 3 | 13,378 KiB | 13,201 KiB | 0.987 (0.984–0.999) | -176 KiB |
| plain | root | 99,968 | B = 64, W = 1123, zipf | 3 + 3 | 9,651 KiB | 9,521 KiB | 0.987 (0.975–0.992) | -130 KiB |
| plain | sharded | 99,994 | B = 1, W = 1107, uniform | 3 + 3 | 11,456 KiB | 11,424 KiB | 0.997 (0.982–1.007) | -32 KiB |
| plain | sharded | 99,994 | B = 1, W = 1107, zipf | 3 + 3 | 7,641 KiB | 7,535 KiB | 0.986 (0.977–0.992) | -107 KiB |
| plain | sharded | 99,994 | B = 1024, W = 1107, uniform | 3 + 3 | 48,850 KiB | 48,839 KiB | 1.000 (0.996–1.001) | -10 KiB |
| plain | sharded | 99,994 | B = 1024, W = 1107, zipf | 3 + 3 | 30,796 KiB | 30,763 KiB | 0.999 (0.995–1.001) | -33 KiB |
| plain | sharded | 99,994 | B = 1178, W = 1107, uniform | 3 + 3 | 48,862 KiB | 48,833 KiB | 0.999 (0.997–1.001) | -29 KiB |
| plain | sharded | 99,994 | B = 1178, W = 1107, zipf | 3 + 3 | 30,793 KiB | 30,699 KiB | 0.997 (0.997–0.999) | -94 KiB |
| plain | sharded | 99,994 | B = 16, W = 1107, uniform | 3 + 3 | 12,005 KiB | 11,872 KiB | 0.989 (0.983–0.998) | -133 KiB |
| plain | sharded | 99,994 | B = 16, W = 1107, zipf | 3 + 3 | 8,117 KiB | 7,993 KiB | 0.985 (0.982–1.018) | -125 KiB |
| plain | sharded | 99,994 | B = 256, W = 1107, uniform | 3 + 3 | 20,767 KiB | 20,694 KiB | 0.996 (0.995–0.998) | -73 KiB |
| plain | sharded | 99,994 | B = 256, W = 1107, zipf | 3 + 3 | 16,775 KiB | 16,714 KiB | 0.996 (0.990–1.003) | -61 KiB |
| plain | sharded | 99,994 | B = 4, W = 1107, uniform | 3 + 3 | 11,555 KiB | 11,442 KiB | 0.990 (0.988–0.998) | -113 KiB |
| plain | sharded | 99,994 | B = 4, W = 1107, zipf | 3 + 3 | 7,630 KiB | 7,581 KiB | 0.994 (0.984–1.013) | -49 KiB |
| plain | sharded | 99,994 | B = 64, W = 1107, uniform | 3 + 3 | 13,803 KiB | 13,696 KiB | 0.992 (0.983–1.004) | -108 KiB |
| plain | sharded | 99,994 | B = 64, W = 1107, zipf | 3 + 3 | 9,775 KiB | 9,641 KiB | 0.986 (0.977–0.997) | -135 KiB |

## Pooled over cells

The geometric mean of the cells' ratios, with a 95% bootstrap interval that resamples every cell's forks at once, or, where a cell has one fork a side, the cells.

| Experiment | Metric | Access | Cells | EMF / maps (95% CI) | Resampled |
|---|---|---|--:|--:|---|
| eviction-budget | `read_time` | emf_transaction | 28 | 1.013 (0.995–1.051) | forks |
| eviction-budget | `read_time` | plain | 28 | 1.020 (0.992–1.047) | forks |
| eviction-budget | `heap_retained_delta` | emf_transaction | 28 | 0.991 (0.990–0.993) | forks |
| eviction-budget | `heap_retained_delta` | plain | 28 | 0.990 (0.989–0.992) | forks |
