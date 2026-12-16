# Báo cáo pha 2: cải tiến hiệu năng và hành vi khi quá tải

> Số liệu đo trên Kaggle ngày 15–16/12/2026, commit `76d87da`. Không sửa số pha 1 vào bảng này; mốc là lần đo lại trên nhánh pha 2.

## 1. Tóm tắt

- Điểm nghẽn: bcrypt ở đăng nhập, đã xác nhận ở mục 4. Đăng nhập đứng ở khoảng 30 lượt/s dù tăng từ 100 lên 1.000 VU. Ở 2.000 VU, p95 đăng nhập 30,6 s trong khi p95 đăng ký 2,0 s.
- Cải tiến đã làm: bulkhead cho bcrypt (N1: tối đa 4 lượt băm cùng lúc, bằng số lõi, hết lượt thì trả ngay 503 `LOGIN_BUSY`), cache đọc TTL 1 s (N2), chuẩn hóa bộ đo (N3). Pool giữ 20.
- Độ trễ khi quá tải giảm rõ. Ở 2.000 VU, p95 giảm từ 12.278 ms xuống 1.355 ms. Ở 1.000 VU, p95 giảm từ 1.387 ms xuống 988 ms. Cả hai đều vượt sai lệch giữa các lần chạy.
- Mức VU cao nhất đạt ngưỡng ADR-08 (không tính 503 `LOGIN_BUSY`): trước là 1.000 VU, sau là 2.000 VU. **Lưu ý:** ở 2.000 VU chỉ 1.174–1.209 trên 2.000 sinh viên đăng nhập được trong 2 phút đo, còn ở mốc là 100 %.
- Thông lượng tổng tăng, từ 813 lên 859 req/s ở 1.000 VU và từ 581 lên 1.045 req/s ở 2.000 VU, nhưng phần tăng chủ yếu là phản hồi 503. Nếu không tính 503, thông lượng có ích lại giảm: từ 813 xuống 724 req/s ở 1.000 VU, từ 581 xuống 492 req/s ở 2.000 VU.
- Lỗi 5xx do hết kết nối DB giảm từ 17 lần ở mốc xuống 0 khi có bulkhead.
- Tính đúng dữ liệu: cả bốn cấu hình đều PASS bảy bất biến ở mọi lần chạy (mỗi cấu hình 12 lần quét; mốc và gộp có thêm lần thử 10.000 VU).
- Kết luận: bulkhead làm đúng việc là giữ các API khác nhanh khi quá tải. Nhưng với 4 lượt và không cho chờ, tốc độ đăng nhập thành công dưới tải hỗn hợp giảm từ khoảng 25 xuống khoảng 7,5 lượt/s (biểu đồ 4). Cache chỉ có tác dụng rõ khi CPU không bị bcrypt chiếm hết. Nên chỉnh N1 rồi đo lại trước khi kết luận là hệ thống chịu được 2.000 VU (mục 13).

## 2. Đề bài và mục tiêu

Theo [phase-2-scope.md](phase-2-scope.md). Ngưỡng đạt của một mức VU theo ADR-08 ([phase-2-adr.md](phase-2-adr.md)): p95 < 3 s, p99 < 5 s, lỗi < 1 % (không tính 409, 422 và 503 `LOGIN_BUSY`, báo riêng), bảy bất biến PASS.

## 3. Điều kiện đo

| Trường | Giá trị |
| --- | --- |
| Máy | Kaggle CPU, 4 vCPU, 31,3 GB RAM, Linux 6.18 |
| Backend, PostgreSQL, k6 | Chạy chung một máy |
| Java / PostgreSQL / k6 | OpenJDK 21.0.12.1 / 16.16 / v0.54.0 |
| Nhánh | `htung` (mọi lần đo) |
| Commit mốc | `76d87da`, đo 15/12/2026 từ 10:34 đến khoảng 11:08 UTC |
| Commit N1 | `76d87da` (cùng commit với mốc, chỉ khác biến môi trường), đo 15/12/2026 từ 23:57 UTC đến khoảng 00:30 UTC ngày 16/12 |
| Commit N2 | `76d87da`, cùng khung giờ với N1 |
| Commit gộp | `76d87da`, cùng khung giờ với N1. N1, N2 và gộp chạy song song trên ba phiên Kaggle riêng |
| Số sinh viên seed | 10.000 |
| Tomcat `max-connections` | 8.192 |
| Kịch bản | `load/k6/full_scenario.js`, mỗi VU đăng nhập một lần |
| Tăng / giữ / giảm tải | 30 s / 60 s / 30 s |
| Giới hạn tốc độ | Nâng gần như vô hạn, số khóa tối đa 200.000 |
| `DB_POOL_SIZE` | 20 (mọi lần đo) |
| `LOGIN_BCRYPT_CONCURRENCY` / `LOGIN_BCRYPT_MAX_WAIT_MS` / `LOGIN_RETRY_AFTER_SECONDS` | Mốc và N2: 100.000 / 0 / 1 (bulkhead coi như tắt). N1 và gộp: 0, tức 4 lượt (bằng số lõi) / 0 / 1, theo dòng log `loginBulkhead bcryptCost=10 maxConcurrent=4 maxWaitMs=0 retryAfterS=1` |
| `READ_CACHE_TTL` / `READ_CACHE_MAX_ENTRIES` | Mốc và N1: 0 (tắt) / –. N2 và gộp: 1 s / 10.000 (mặc định) |

Mức đo: 100, 500, 1.000, 2.000 VU, mỗi mức 3 lần. 10.000 VU chạy 1 lần. Trước mỗi lần chạy, xóa `enrollment`, `idempotency_record` và đặt `enrolled_count = 0`.

## 4. Kiểm chứng điểm nghẽn

Đo riêng đăng nhập bằng `load/k6/login.js` (mốc, `76d87da`):

| VU | Lượt đăng nhập | Lượt/s | p50 (ms) | p95 (ms) | p99 (ms) | Lỗi |
|---:|---:|---:|---:|---:|---:|---:|
| 100 | 1.900 | 31,3 | 1.680 | 2.225 | 2.528 | 0 % |
| 500 | 1.939 | 30,3 | 11.768 | 15.346 | 16.372 | 0 % |
| 1.000 | 1.920 | 29,5 | 19.569 | 28.988 | 30.370 | 0 % |

| Chỉ số | Giá trị |
| --- | --- |
| Số lượt đăng nhập tối đa mỗi giây trên máy này | khoảng 30, gần như không đổi từ 100 đến 1.000 VU |
| Thời gian CPU một lần băm bcrypt cost 10 (ước tính: 4 vCPU / 30 lượt/s) | khoảng 130 ms; là cận trên vì k6 và PostgreSQL chạy chung máy. Chưa đo trực tiếp bằng vòng lặp riêng |
| CPU Java đỉnh ở 1.000 VU (mốc, trung vị 3 lần) | 367 % trên 400 %; CPU toàn máy trung bình 88,7 % |
| p95 đăng nhập / p95 đăng ký ở 1.000 VU (mốc) | 7.913 / 1.111 ms |
| p95 đăng nhập / p95 đăng ký ở 2.000 VU (mốc) | 30.568 / 1.974 ms |

Nhận xét: thông lượng đăng nhập không tăng khi tăng VU, chỉ có độ trễ tăng. Đây là dấu hiệu của một tài nguyên đã bão hòa, và tài nguyên đó là CPU cho bcrypt. Ở 2.000 VU, 2.000 lượt đăng nhập với tốc độ 30 lượt/s cần khoảng 67 s, dài hơn 30 s tăng tải. Vì vậy p95 đăng nhập lên tới 30 s, trong khi p95 đăng ký vẫn dưới 2 s. Mỗi VU chỉ đăng nhập một lần, nhưng ở 2.000 VU thì phần đăng nhập đã đủ làm hỏng p95 toàn hệ thống.

### 4.1 Đăng nhập khi có bulkhead

Cùng `load/k6/login.js`, chạy ở cấu hình N1 và gộp (`LOGIN_BCRYPT_CONCURRENCY=0`, tức 4 lượt, không cho chờ). Lượt nhận 503 được tính là thất bại.

| Cấu hình | VU | Lượt gửi | Lượt thành công | Thành công/s | p95 lượt thành công (ms) | 503 (%) |
| --- | ---:| ---:| ---:| ---:| ---:| ---:|
| N1 | 100 | 4.336 | 1.601 | 26,3 | 142 | 63,1 |
| N1 | 500 | 22.373 | 1.549 | 25,4 | 203 | 93,1 |
| N1 | 1.000 | 44.505 | 1.316 | 21,6 | 288 | 97,0 |
| Gộp | 100 | 4.333 | 1.317 | 21,6 | 176 | 69,6 |
| Gộp | 500 | 22.396 | 1.271 | 20,8 | 238 | 94,3 |
| Gộp | 1.000 | 44.366 | 1.046 | 17,2 | 365 | 97,6 |

Nhận xét: khi chỉ có đăng nhập, bulkhead giữ p95 của lượt thành công dưới 0,4 s, trong khi ở mốc là 2,2 s đến 29 s. Số lượt thành công mỗi giây không tăng so với mốc (khoảng 30 lượt/s), và còn giảm khi số 503 tăng, vì mỗi lượt 503 vẫn tốn CPU (nhận kết nối, đọc JSON, trả lời). N1 và gộp dùng cùng một code đăng nhập nhưng lệch nhau khoảng 20 %. Đây là sai lệch giữa các máy Kaggle (xem mục 12).

## 5. Mốc (trước cải tiến)

Commit `76d87da`, `READ_CACHE_TTL=0`, bulkhead tắt, pool 20. Báo trung vị của 3 lần, kèm khoảng min–max trong ngoặc.

| VU | Yêu cầu | req/s | p50 (ms) | p95 (ms) | p99 (ms) | p95 đăng nhập (ms) | p95 đăng ký (ms) | Lỗi (%) | CPU Java đỉnh (%) | Bất biến | Đạt |
|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|:---:|:---:|
| 100 | 18.104 (18.104–18.108) | 148,9 (148,9–148,9) | 5 | 9 (9–9) | 13 (13–14) | 95 | 11 | 0 | 68 (66–69) | PASS ×3 | ĐẠT |
| 500 | 87.444 (86.360–88.124) | 721,3 (709,4–722,2) | 8 | 87 (69–111) | 263 (219–346) | 710 | 105 | 0 | 269 (268–273) | PASS ×3 | ĐẠT |
| 1.000 | 98.645 (97.056–102.501) | 813,0 (797,0–840,6) | 251 | 1.387 (1.078–1.414) | 3.610 (3.578–3.873) | 7.913 | 1.111 | 0; 0; 0,01 | 367 (365–395) | PASS ×3 | ĐẠT |
| 2.000 | 70.813 (70.748–71.061) | 580,8 (580,8–583,7) | 1.056 | 12.278 (12.208–12.301) | 25.220 (25.207–26.068) | 30.568 | 1.974 | 0 | 393 (393–394) | PASS ×3 | KHÔNG ĐẠT |

Mức VU cao nhất giữ p95 < 3 s (và p99 < 5 s, lỗi < 1 %): 1.000 VU. Điểm gãy nằm giữa 1.000 và 2.000 VU. Thông lượng giảm từ 813 req/s ở 1.000 VU xuống 581 req/s ở 2.000 VU, vì CPU dồn cho đăng nhập.

### 5.1 Ghi chú về số mốc

- **Không dùng lần chạy chính 1.000 VU** (`stats.json`, 10:34 UTC: p95 3.536 ms, 538,7 req/s) để so sánh. Lần này ghi mọi request ra CSV (`--out csv`) và chạy ngay sau khi JVM khởi động. Ba lần quét 1.000 VU sau đó không ghi CSV và cho p95 1.078–1.414 ms. Lần chạy chính chỉ dùng cho biểu đồ.
- **17 lỗi 5xx ở 1.000 VU** (4, 4 và 9 ở ba lần chạy) đều là hết thời gian chờ kết nối DB: 12 `CannotGetJdbcConnectionException` và 5 `CannotCreateTransactionException` trong `app.log`, lúc 10:49, 10:51 và 10:53 UTC. Pool 20 có lúc không đủ trong `connection-timeout` 5 s. Đây là nguyên nhân hợp lý cho các lỗi 5xx chưa rõ ở pha 1 (I-11), và là dữ liệu đầu vào cho phép thử pool 10/20 (mục 7.2).
- Ở 2.000 VU, `http_req_failed` khoảng 1,0–1,1 % nhưng `error_rate` bằng 0. `http_req_failed` của k6 tính cả phản hồi 409 và 422 nghiệp vụ, còn `error_rate` thì không.
- k6 cảnh báo có hơn 100.000 chuỗi metric khác nhau, vì URL `DELETE /enrollments/{id}` chứa id. Việc này tốn RAM và CPU của k6 trên máy dùng chung. Giữ nguyên kịch bản cho các lần đo sau để so sánh công bằng. Nếu sửa (gắn `tags: { name: ... }`) thì phải đo lại mốc.

## 6. N1: Bulkhead cho bcrypt

Chỉ bật N1 (`LOGIN_BCRYPT_CONCURRENCY=0`, tức 4 lượt; `LOGIN_BCRYPT_MAX_WAIT_MS=0`), các cấu hình khác giữ như mốc. Báo trung vị của 3 lần, kèm khoảng min–max trong ngoặc.

| VU | Yêu cầu | req/s tổng | req/s không tính 503 | p95 (ms) | p99 (ms) | p95 đăng nhập, gồm 503 (ms) | 503 `LOGIN_BUSY` (% yêu cầu) | SV đăng nhập được | p95 đăng ký (ms) | Lỗi khác (%) | CPU Java đỉnh (%) | Bất biến | Đạt (ADR-08) |
|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|:---:|:---:|
| 100 | 18.056 (18.020–18.056) | 148,2 (148,1–149,0) | 148,2 (148,1–149,0) | 13 (12–16) | 24 (17–29) | 109 | 0 | 100 / 100 | 16 (14–21) | 0 | 82 (72–84) | PASS ×3 | ĐẠT |
| 500 | 82.943 (71.210–83.833) | 683,1 (585,8–688,0) | 680,3 (582,3–685,4) | 184 (168–514) | 369 (354–910) | 614 | 0,4 (0,4–0,6) | 500 / 500 | 208 (184–541) | 0 | 264 (261–268) | PASS ×3 | ĐẠT |
| 1.000 | 92.661 (92.202–97.042) | 761,5 (759,6–796,1) | 667,3 (659,8–686,5) | 1.110 (1.046–1.128) | 1.576 (1.502–1.591) | 1.226 | 13,1 (12,4–13,8) | 1.000 / 1.000 | 1.143 (1.082–1.155) | 0 | 333 (331–334) | PASS ×3 | ĐẠT* |
| 2.000 | 116.580 (116.491–117.720) | 956,7 (955,9–968,0) | 488,0 (480,3–491,7) | 1.688 (1.623–1.746) | 2.175 (2.140–2.222) | 1.833 | 49,0 (48,6–50,4) | 1.346–1.386 / 2.000 | 1.794 (1.742–1.874) | 0 | 348 (347–348) | PASS ×3 | ĐẠT* |

\* Đạt theo ADR-08 vì 503 `LOGIN_BUSY` không tính vào ngưỡng lỗi. Notebook in "KHÔNG ĐẠT" ở 1.000 và 2.000 VU vì nó dùng `error_rate` của k6, trong đó có tính 503.

**Vì sao k6 báo 13–50 % lỗi.** `full_scenario.js` coi mọi lượt đăng nhập không trả 200 là lỗi (`error_rate`), nên mỗi phản hồi 503 `LOGIN_BUSY` bị tính là một lỗi. VU nhận 503 thì `sleep(1)` rồi thử lại ở vòng sau, nên mỗi VU chưa vào được gửi khoảng một yêu cầu đăng nhập mỗi giây. Ở 2.000 VU, khoảng 600–800 VU chưa vào được tạo ra khoảng 470 phản hồi 503 mỗi giây (ở cấu hình gộp là khoảng 550), gần một nửa tổng số yêu cầu. Mọi lỗi trong các lần quét đều là đăng nhập: số lỗi `error_rate` bằng đúng số lượt `login status is 200` thất bại, các check khác đạt 100 %, và `app.log` không có lỗi 5xx nào. Ở lần chạy chính, mã trạng thái chỉ gồm 200, 201, 204 và 503. Vì vậy cột "Lỗi khác" bằng 0. Cột p95 có tính cả 503. Nếu bỏ 503 (`http_req_duration{expected_response:true}`) thì p95 gần như không đổi, ví dụ 514 so với 512 ms ở 500 VU lần 1.

Nhận xét:

- Khi quá tải, các API khác nhanh hơn hẳn. Ở 2.000 VU, p95 giảm từ 12.278 ms xuống 1.688 ms, p99 giảm từ 25.220 ms xuống 2.175 ms. Lỗi hết kết nối DB biến mất (từ 17 lần ở mốc xuống 0). CPU Java đỉnh giảm từ 393 % xuống 348 %.
- Ở 500 VU, N1 chậm hơn mốc một chút (p95 184 so với 87 ms), vì đầu đợt tăng tải có nhiều VU cùng đăng nhập và phải gửi lại.
- Cái giá là sinh viên vào hệ thống chậm hơn nhiều. Ở 2.000 VU chỉ 1.346–1.386 VU đăng nhập được trong 2 phút. Ở lần chạy chính 1.000 VU (biểu đồ 4), mốc có đủ 1.000 SV sau khoảng 41 s, còn N1 chỉ được 819 SV sau 120 s, tức khoảng 7,5 lượt/s. Thông lượng có ích giảm từ 813 xuống 667 req/s ở 1.000 VU, và từ 581 xuống 488 req/s ở 2.000 VU.
- Lý giải (suy luận, chưa đo trực tiếp): ở mốc, hàng trăm luồng cùng băm nên bcrypt chiếm gần hết CPU, và các API khác phải chờ. Với bulkhead, chỉ 4 luồng băm phải chia 4 vCPU với hàng trăm luồng Tomcat, PostgreSQL, k6 và việc trả 503, nên mỗi lượt băm lâu hơn. `LOGIN_BCRYPT_MAX_WAIT_MS=0` khiến VU phải gửi lại mỗi giây, làm tải càng tăng.

## 7. N2: Cache đọc và cỡ pool

### 7.1 Cache

Chỉ bật cache (`READ_CACHE_TTL=1s`, `READ_CACHE_MAX_ENTRIES` mặc định 10.000), các cấu hình khác giữ như mốc. Mốc tương ứng là `READ_CACHE_TTL=0`.

| VU | Yêu cầu | req/s | p50 (ms) | p95 (ms) | p99 (ms) | p95 đăng nhập (ms) | p95 đăng ký (ms) | Lỗi (%) | CPU Java đỉnh (%) | Bất biến | Đạt |
|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|:---:|:---:|
| 100 | 18.096 (18.092–18.104) | 148,8 (148,7–148,9) | 5 | 10 (10–10) | 15 (14–16) | 102 | 12 (12–13) | 0 | 68 (67–79) | PASS ×3 | ĐẠT |
| 500 | 87.956 (87.596–88.484) | 722,2 (722,1–727,4) | 7 | 78 (62–95) | 237 (209–271) | 675 | 125 (113–151) | 0 | 270 (268–277) | PASS ×3 | ĐẠT |
| 1.000 | 98.519 (95.884–100.304) | 810,0 (789,6–824,2) | 186 | 1.213 (1.181–1.253) | 3.665 (3.646–4.166) | 9.378 | 1.233 (1.161–1.236) | < 0,01 (2 lỗi / 3 lần) | 370 (368–376) | PASS ×3 | ĐẠT |
| 2.000 | 69.110 (67.227–69.898) | 567,6 (551,8–574,4) | 965 | 11.533 (9.716–12.031) | 19.552 (16.845–24.340) | 23.869 | 2.943 (2.907–4.621) | < 0,01 (1 lỗi / 3 lần) | 395 (394–396) | PASS ×3 | KHÔNG ĐẠT |

Bộ đo không tách được độ trễ theo endpoint ở các lần quét. Bảng dưới lấy từ lần chạy chính 1.000 VU của mỗi cấu hình (lần có ghi CSV). Số tuyệt đối của lần này bị lệch (mục 5.1), nên chỉ dùng để so sánh tương đối giữa bốn cấu hình.

| p95 theo endpoint, lần chạy chính 1.000 VU (ms) | Mốc | N1 | N2 | Gộp |
| --- | ---:| ---:| ---:| ---:|
| `GET /sections` | 2.848 | 1.055 | 1.664 | 400 |
| `GET /registration` | 3.645 | 1.015 | 3.282 | 374 |
| `POST /enrollments` | 2.260 | 1.145 | 2.503 | 1.048 |
| `DELETE /enrollments/{id}` | 2.089 | 1.070 | 2.509 | 991 |
| `POST /auth/login` (gồm 503 ở N1 và gộp) | 11.003 | 1.061 | 12.958 | 923 |
| Số lượt `POST /enrollments` | 16.047 | 11.575 | 15.692 | 13.074 |
| SV đăng nhập được / 1.000 | 1.000 | 819 | 1.000 | 826 |

Tỉ lệ `X-Cache: HIT` chưa đo được, vì k6 không đếm header này. Ước tính: kịch bản luôn gọi `/sections` với cùng tham số (`hasSeats=true&limit=10`), nên chỉ có một khóa cache. Với TTL 1 s, mỗi giây chỉ có khoảng một lần MISS trên vài trăm yêu cầu, nên tỉ lệ trúng có thể trên 99 % từ 500 VU trở lên. Đây là ước tính, chưa phải số đo.

Nhận xét:

- Chỉ bật cache thì kết quả không thay đổi nhiều. Ở 1.000 VU, p95 là 1.213 ms (1.181–1.253) so với 1.387 ms (1.078–1.414) ở mốc. Hai khoảng chồng nhau nên chưa kết luận được. Ở 2.000 VU vẫn KHÔNG ĐẠT (p95 11,5 s), vì CPU vẫn bị bcrypt chiếm (CPU Java đỉnh 395 %). Ở 2.000 VU, p95 đăng ký của N2 cao hơn mốc (2.943 so với 1.974 ms). Chưa rõ nguyên nhân; có thể do khác máy Kaggle.
- Cache có tác dụng rõ khi đi cùng bulkhead. So N1 với gộp ở lần chạy chính, p95 `/sections` giảm từ 1.055 xuống 400 ms, p95 `/registration` giảm từ 1.015 xuống 374 ms, tức khoảng 62 %. Ở các lần quét 1.000 VU, gộp cũng có thông lượng có ích cao hơn N1 (724 so với 667 req/s).
- Số lần hết kết nối DB: mốc 17, N2 3, N1 và gộp 0.

### 7.2 Cỡ pool

Chưa đo pool 10 (preset `c3-pool10` chưa chạy). Mọi lần đo đều dùng pool 20. Số lần hết thời gian chờ kết nối (`CannotGetJdbcConnectionException`, `CannotCreateTransactionException`) đếm trong `app.log` của cả lần chạy:

| Cấu hình | Pool | Hết thời gian chờ kết nối | Khi nào |
| --- | ---:| ---:| --- |
| Mốc | 20 | 17 | Ba lần quét 1.000 VU |
| N1 | 20 | 0 | |
| N2 | 20 | 3 | 2 ở 1.000 VU lần 2, 1 ở 2.000 VU |
| Gộp | 20 | 0 | |

Giá trị chọn: giữ 20. Khi đã có bulkhead thì không còn lần hết kết nối nào, và chưa có số đo pool 10 để so sánh. Suy luận (chưa kiểm chứng riêng): ở mốc, hết kết nối xảy ra vì CPU bị bcrypt chiếm làm giao dịch giữ kết nối lâu hơn, chứ không hẳn vì pool quá nhỏ.

## 8. Gộp N1 + N2

`LOGIN_BCRYPT_CONCURRENCY=0` (4 lượt), `LOGIN_BCRYPT_MAX_WAIT_MS=0`, `READ_CACHE_TTL=1s`, pool 20.

| VU | Yêu cầu | req/s tổng | req/s không tính 503 | p50 (ms) | p95 (ms) | p99 (ms) | p95 đăng nhập, gồm 503 (ms) | 503 `LOGIN_BUSY` (% yêu cầu) | SV đăng nhập được | p95 đăng ký (ms) | Lỗi khác (%) | CPU Java đỉnh (%) | Bất biến | Đạt (ADR-08) |
|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|:---:|:---:|
| 100 | 18.084 (18.064–18.092) | 148,5 (148,2–148,7) | 148,5 (148,2–148,7) | 5 | 11 (10–12) | 16 (15–18) | 134 | 0 | 100 / 100 | 13 (12–15) | 0 | 80 (74–86) | PASS ×3 | ĐẠT |
| 500 | 85.590 (83.415–86.335) | 702,5 (685,2–708,6) | 697,0 (680,9–704,3) | 9 | 137 (114–220) | 369 (286–489) | 658 | 0,6 (0,6–0,8) | 500 / 500 | 217 (179–334) | 0 | 293 (290–295) | PASS ×3 | ĐẠT |
| 1.000 | 104.605 (104.544–104.666) | 858,7 (857,8–861,8) | 724,4 (723,9–726,7) | 160 | 988 (982–994) | 1.584 (1.560–1.589) | 1.176 | 15,6 (15,6–15,7) | 1.000 / 1.000 | 1.171 (1.147–1.194) | 0 | 348 (347–348) | PASS ×3 | ĐẠT* |
| 2.000 | 127.444 (125.817–130.860) | 1.045,0 (1.031,4–1.075,3) | 492,1 (491,9–529,0) | 453 | 1.355 (1.296–1.388) | 1.830 (1.757–1.956) | 1.570 | 52,3 (50,8–52,9) | 1.174–1.209 / 2.000 | 1.534 (1.411–1.584) | 0 | 358 (352–361) | PASS ×3 | ĐẠT* |

\* Như mục 6: đạt theo ADR-08 vì 503 `LOGIN_BUSY` được báo riêng. Notebook in "KHÔNG ĐẠT" vì `error_rate` của k6 tính cả 503.

So với N1, gộp nhanh hơn ở mọi mức từ 500 VU trở lên (p95 1.000 VU: 988 so với 1.110 ms; 2.000 VU: 1.355 so với 1.688 ms) và có thông lượng có ích cao hơn ở 1.000 VU (724 so với 667 req/s). Phần chênh này đến từ cache. Số SV đăng nhập được ở 2.000 VU vẫn thấp như N1 (1.174–1.209).

### 8.1 Chạy thử 10.000 VU (một lần)

| Chỉ số | Mốc | Gộp |
| --- | --- | --- |
| Yêu cầu | 15.923 | 208.762 |
| req/s | 121,8 | 1.709,6 (không tính 503: 180,1) |
| p95 / p99 (ms) | 61.683 / 65.656 | 1.760 / 2.783 |
| Đăng nhập thành công / 503 | 2.147 / – (11.003 lượt thất bại do hết thời gian chờ) | 885 / 186.773 |
| Lỗi khác (%) | 85,46 (gần như toàn bộ là k6 hết thời gian chờ: `dial: i/o timeout`, `request timeout` 60 s) | 0 (không có yêu cầu nào hết thời gian chờ) |
| CPU toàn máy TB / CPU Java đỉnh (%) | 99,6 / 395 | 97,7 / 326 |
| Bất biến | PASS | PASS |
| Backend còn chạy sau lần thử | Có | Có |

Chỉ là quan sát, không dùng để kết luận đạt hay không. Ở mốc, Tomcat giới hạn 8.192 kết nối nên một phần VU không mở được kết nối (`dial: i/o timeout`), các VU còn lại xếp hàng chờ đăng nhập ở khoảng 30 lượt/s. Ở cấu hình gộp, backend trả lời mọi yêu cầu trong vài giây và không còn yêu cầu nào hết thời gian chờ, nhưng chỉ 885 SV (8,9 %) đăng nhập được, ít hơn mốc (2.147 SV, 21,5 %). Đây cũng là vấn đề đã thấy ở 2.000 VU.

## 9. So sánh trước và sau

| Chỉ số | Mốc | Sau N1 + N2 | Thay đổi | Vượt sai lệch giữa các lần chạy? |
| --- | --- | --- | --- | --- |
| Mức VU cao nhất đạt ngưỡng (ADR-08, không tính 503) | 1.000 | 2.000 | +1 mức | – |
| SV đăng nhập được ở 2.000 VU | 2.000 / 2.000 | 1.174–1.209 / 2.000 | khoảng −41 % | Có |
| Thông lượng tổng cao nhất (req/s) | 813 (797–841) ở 1.000 VU | 1.045 (1.031–1.075) ở 2.000 VU | +29 %, phần lớn là 503 | Có |
| Thông lượng có ích ở 1.000 VU, không tính 503 (req/s) | 813 (797–841) | 724 (724–727) | −11 % | Có |
| Thông lượng có ích ở 2.000 VU (req/s) | 581 (581–584) | 492 (492–529) | −15 % | Có |
| p95 ở 1.000 VU (ms) | 1.387 (1.078–1.414) | 988 (982–994) | −29 % | Có |
| p95 ở 2.000 VU (ms) | 12.278 (12.208–12.301) | 1.355 (1.296–1.388) | −89 % | Có |
| p95 đăng ký ở 1.000 VU (ms) | 1.111 (937–1.154) | 1.171 (1.147–1.194) | +5 % | Không |
| p95 đăng nhập ở 1.000 VU (ms) | 7.913 (gần như toàn lượt thành công) | 1.176 (gồm cả 503) | Không so trực tiếp được | – |
| Thời gian để 1.000 SV đăng nhập (lần chạy chính) | khoảng 41 s | 826 SV sau 120 s | Chậm hơn nhiều | – |
| Lỗi 5xx ở 1.000 VU (tổng 3 lần) | 17 (hết thời gian chờ kết nối DB) | 0 | −17 | Có |
| Bất biến PASS | 13 / 13 | 13 / 13 | | |

"Vượt sai lệch" khi khoảng min–max sau không chồng lên khoảng min–max của mốc (ADR-08).

### 9.1 Biểu đồ

![p95 theo mức VU](assets/phase-2/p2-01-p95-theo-vu.png)

Biểu đồ 1. p95 của toàn bộ yêu cầu (thang log). Khi có bulkhead, đường p95 gần như phẳng từ 1.000 đến 2.000 VU; ở mốc và N2 thì tăng gấp khoảng 9 lần.

![Thông lượng có ích](assets/phase-2/p2-02-thong-luong-co-ich.png)

Biểu đồ 2. Thông lượng không tính 503. Bulkhead làm thông lượng có ích giảm ở 1.000 và 2.000 VU; cache bù lại một phần.

![Tỉ lệ sinh viên đăng nhập được](assets/phase-2/p2-03-ty-le-dang-nhap.png)

Biểu đồ 3. Tỉ lệ VU đăng nhập được trong lần chạy (2 phút). Ở 2.000 VU, khi có bulkhead chỉ khoảng 60–70 % sinh viên vào được.

![Số SV đăng nhập theo thời gian](assets/phase-2/p2-04-dang-nhap-theo-thoi-gian.png)

Biểu đồ 4. Lần chạy chính 1.000 VU. Ở mốc và N2, đủ 1.000 SV đăng nhập sau khoảng 41 s. Khi có bulkhead, tốc độ chỉ còn khoảng 7,5 lượt/s và sau 120 s mới có khoảng 820 SV.

Các biểu đồ chi tiết của từng lần chạy (thông lượng theo thời gian, mã trạng thái, tài nguyên, kết nối DB) nằm trong thư mục `charts/` của mỗi gói kết quả.

## 10. Tính đúng dữ liệu

| Lần chạy | a | b | c | d | e | f | g | Kết quả |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Mốc, 12 lần quét (100–2.000 VU) | 0 | 0 | 0 | 0 | 0 | 0 | 0 | PASS |
| Mốc, thử 10.000 VU | 0 | 0 | 0 | 0 | 0 | 0 | 0 | PASS (0 bản ghi `PROCESSING`) |
| N1, 12 lần quét | 0 | 0 | 0 | 0 | 0 | 0 | 0 | PASS |
| N2, 12 lần quét | 0 | 0 | 0 | 0 | 0 | 0 | 0 | PASS |
| Gộp, 12 lần quét | 0 | 0 | 0 | 0 | 0 | 0 | 0 | PASS |
| Gộp, thử 10.000 VU | 0 | 0 | 0 | 0 | 0 | 0 | 0 | PASS |

Cache không làm sai dữ liệu: số chỗ trống có thể cũ tối đa 1 s, nhưng đăng ký vẫn khóa lớp và kiểm tra sĩ số trong giao dịch, nên không lớp nào vượt sĩ số (bất biến b).

TC01–TC14: …

## 11. Đánh đổi đã chấp nhận

| Cải tiến | Đánh đổi |
| --- | --- |
| Bulkhead bcrypt | Khi quá tải, phần lớn lượt đăng nhập nhận 503 và phải thử lại. Với 4 lượt và không cho chờ, tốc độ đăng nhập thành công dưới tải hỗn hợp chỉ còn khoảng 7,5 lượt/s (mốc khoảng 25), nên ở 2.000 VU khoảng 40 % sinh viên chưa vào được sau 2 phút. Cần chỉnh lại (mục 13) |
| Cache đọc | Số chỗ hiển thị cũ tối đa một TTL (1 s); đăng ký vẫn quyết định trong giao dịch |
| Cỡ pool 20 | Giữ nguyên; chưa có số đo pool 10 để so sánh |
| Giữ bcrypt cost 10 | Đăng nhập vẫn tốn CPU; không đổi bảo mật để lấy số đo |

## 12. Hạn chế của phép đo

- k6, backend và PostgreSQL chạy chung một máy 4 vCPU, nên k6 lấy bớt CPU của backend.
- Không đo qua mạng (Tailscale); không có độ trễ mạng.
- Giới hạn tốc độ được nâng gần như vô hạn để đo ứng dụng.
- Đường phát lại idempotency chưa được thử dưới tải.
- Mỗi mức chỉ chạy 3 lần; 10.000 VU chạy 1 lần.
- Chỉ đo 4 mức VU. Mốc đạt ở 1.000 VU và gãy ở 2.000 VU, nên không biết chính xác điểm gãy nằm ở đâu giữa hai mức này.
- Thời gian một lần băm bcrypt được suy ra từ số lượt đăng nhập mỗi giây, chưa đo trực tiếp.
- Mốc chạy trên một phiên Kaggle lúc 10:34 UTC 15/12. N1, N2 và gộp chạy song song trên ba phiên Kaggle khác lúc 23:57 UTC. Ở `login.js`, N1 và gộp chạy cùng code đăng nhập nhưng lệch nhau khoảng 20 %, nên chênh lệch dưới khoảng 20 % giữa hai cấu hình chưa chắc là do code.
- k6 không đếm header `X-Cache`, nên tỉ lệ trúng cache chỉ là ước tính.
- `login_duration_ms` gộp cả lượt 200 và 503, nên p95 đăng nhập của N1 và gộp không so trực tiếp được với mốc. Bộ đo cũng không đo được thời gian từ lúc VU bắt đầu đến khi đăng nhập được; biểu đồ 4 chỉ có cho lần chạy chính.
- Độ trễ theo endpoint chỉ có ở lần chạy chính (có ghi CSV), không có ở các lần quét.
- Chưa chạy phép thử pool 10 (`c3-pool10`).

## 13. Đề xuất cho giai đoạn sau

Việc nên làm ngay, trước khi kết luận về N1:

1. Chỉnh bulkhead rồi đo lại ở 1.000 và 2.000 VU. Hai hướng cần thử: cho chờ ngắn thay vì trả 503 ngay (`LOGIN_BCRYPT_MAX_WAIT_MS` khoảng 2.000 ms, để bớt lượt gửi lại), và tăng số lượt (`LOGIN_BCRYPT_CONCURRENCY` 8). Tiêu chí: số SV đăng nhập được và thông lượng có ích không thấp hơn mốc, trong khi p95 vẫn dưới 3 s. Notebook hiện chưa truyền `LOGIN_BCRYPT_MAX_WAIT_MS`, nên cần thêm một preset.
2. Sửa k6 để đếm 503 `LOGIN_BUSY` riêng (không tính vào `error_rate`) và chờ theo `Retry-After`, để notebook chấm đạt đúng theo ADR-08.

Theo ADR-05 đến ADR-07:

3. Tách k6 và PostgreSQL khỏi máy backend, rồi mới đo nhiều instance sau load balancer (cần sửa `forward-headers-strategy`, `/health` allowlist).
4. Rate limit dùng chung (Redis hoặc PostgreSQL) khi có nhiều instance.
5. Tách modular monolith theo ranh giới `auth`, `enrollment`, `idempotency` đã có trong `domain/`.
6. Hàng đợi đăng ký và trả 202 (D3, D4) nếu vẫn cần chịu đột biến lớn hơn.

## Phụ lục

- Gói kết quả (`sweep_runs.csv`, `trial.json`, `login_bench.csv`, `invariants.json`, `stats.json`, `requests.csv.gz`, `app.log`, `charts/`): `load_results_baseline_76d87da.zip`, `load_results_c1-bulkhead_76d87da.zip`, `load_results_c2-cache_76d87da.zip`, `load_results_final_76d87da.zip`.
- Số SV đăng nhập được, số 503 và thông lượng không tính 503 lấy từ `sweep_<VU>_run<n>_k6.txt` (check `login status is 200`, `http_reqs`). Độ trễ theo endpoint và biểu đồ 4 lấy từ `stats.json` và `requests.csv.gz` của lần chạy chính.
- Biểu đồ so sánh: `docs/assets/phase-2/`.
- Danh sách vấn đề: [phase-2-issues.md](phase-2-issues.md)
- Kiến trúc: [phase-2-to-be.md](phase-2-to-be.md)
