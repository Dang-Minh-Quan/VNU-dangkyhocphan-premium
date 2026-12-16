# Báo cáo pha 2: cải tiến hiệu năng và hành vi khi quá tải

> Số liệu đo trên Kaggle ngày 15–16/12/2026: commit `76d87da` cho mốc, N1, N2 và gộp v1; commit `41ec4cf` cho gộp v2 (bản chốt) và phép thử pool 10. Không sửa số pha 1 vào bảng này; mốc là lần đo lại trên nhánh pha 2.

## 1. Tóm tắt

- Điểm nghẽn: bcrypt ở đăng nhập, đã xác nhận ở mục 4. Đăng nhập đứng ở khoảng 30 lượt/s dù tăng từ 100 lên 1.000 VU. Ở 2.000 VU, p95 đăng nhập 30,6 s trong khi p95 đăng ký 2,0 s.
- Cải tiến đã làm: bulkhead cho bcrypt (N1), cache đọc TTL 1 s (N2), chuẩn hóa bộ đo (N3), pool giữ 20. Bulkhead có hai bản. Bản v1 cho tối đa 4 lượt băm cùng lúc và trả ngay 503 `LOGIN_BUSY` khi hết lượt. Bản v2 (bản chốt) cho 8 lượt, cho chờ tối đa 2 s trong một hàng chờ theo thứ tự đến trước, hàng dài tối đa 64; hàng đầy thì trả 503 ngay.
- Với gộp v2, mức VU cao nhất đạt ngưỡng ADR-08 tăng từ 1.000 lên 2.000 VU. Ở 2.000 VU, p95 giảm từ 12.278 xuống 2.356 ms và p99 từ 25.220 xuống 3.857 ms. Ở 1.000 VU, p95 giảm từ 1.387 xuống 964 ms. Cả ba đều vượt sai lệch giữa các lần chạy.
- Gộp v2 sửa được nhược điểm của v1: thông lượng có ích (không tính 503) không còn giảm. Ở 1.000 VU là 859 req/s (mốc 813, v1 724), ở 2.000 VU là 578 req/s (mốc 581, v1 492). Ở 2.000 VU, 1.855–1.881 trên 2.000 SV đăng nhập được trong 2 phút (93,5 %), so với 59 % ở v1.
- Cái giá còn lại là sinh viên vào hệ thống chậm hơn mốc khi quá tải. Ở lần chạy chính 1.000 VU, đủ 1.000 SV sau 88 s (mốc 41 s). Ở 2.000 VU, khoảng 6,5 % SV chưa vào được sau 2 phút, trong khi ở mốc là 0 %.
- Pool 10 kém hơn pool 20 ở mọi chỉ số từ 1.000 VU trở lên (thông lượng có ích thấp hơn 10–21 %), nên giữ pool 20.
- Lỗi 5xx do hết kết nối DB: mốc 17 lần, gộp v2 1 lần trong 12 lần quét.
- Thử 10.000 VU (một lần): gộp v2 không còn yêu cầu nào hết thời gian chờ, 1.926 SV đăng nhập được (mốc 2.147, v1 885), nhưng p95 3,8 s nên không đạt. Lưu ý: gộp v2 dùng Tomcat `max-connections` 12.000, còn mốc dùng 8.192.
- Tính đúng dữ liệu: mọi cấu hình đều PASS bảy bất biến ở mọi lần chạy.
- Kết luận: gộp v2 (bulkhead 8 lượt, chờ 2 s, cache 1 s, pool 20) là cấu hình chốt. Hệ thống chịu được 2.000 VU theo ADR-08 trên máy 4 vCPU, với đánh đổi là đăng nhập chậm hơn khi quá tải. Muốn có 100 % SV vào được trong 2 phút ở 2.000 VU thì cần thêm CPU cho bcrypt (mục 13).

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
| Commit gộp v1 | `76d87da`, cùng khung giờ với N1. N1, N2 và gộp v1 chạy song song trên ba phiên Kaggle riêng |
| Commit gộp v2 và pool 10 | `41ec4cf`, đo 16/12/2026: gộp v2 từ 01:12 đến 01:47 UTC, pool 10 từ 01:14 đến 01:42 UTC, chạy song song trên hai phiên Kaggle riêng |
| Số sinh viên seed | 10.000 |
| Tomcat `max-connections` | 8.192 (mốc, N1, N2, gộp v1); 12.000 (gộp v2, pool 10) |
| Kịch bản | `load/k6/full_scenario.js`, mỗi VU đăng nhập một lần. VU nhận 503 `LOGIN_BUSY` thì chờ 1 s rồi thử lại. Từ `41ec4cf`, k6 không tính 503 `LOGIN_BUSY` vào `error_rate`, chờ theo header `Retry-After` (vẫn là 1 s, nên tải tạo ra như cũ) và đo thêm số SV đăng nhập được, thời gian chờ đăng nhập, p95 theo endpoint và tỉ lệ trúng cache |
| Tăng / giữ / giảm tải | 30 s / 60 s / 30 s |
| Giới hạn tốc độ | Nâng gần như vô hạn, số khóa tối đa 200.000 |
| `DB_POOL_SIZE` | 20; riêng phép thử pool là 10 |
| `LOGIN_BCRYPT_CONCURRENCY` / `LOGIN_BCRYPT_MAX_WAIT_MS` / `LOGIN_RETRY_AFTER_SECONDS` | Mốc và N2: 100.000 / 0 / 1 (bulkhead coi như tắt). N1 và gộp v1: 0, tức 4 lượt (bằng số lõi) / 0 / 1, theo dòng log `loginBulkhead bcryptCost=10 maxConcurrent=4 maxWaitMs=0 retryAfterS=1`. Gộp v2 và pool 10: 8 / 2.000 / 1, hàng chờ tối đa 64 (`LOGIN_BCRYPT_MAX_QUEUE`), theo dòng log `loginBulkhead bcryptCost=10 maxConcurrent=8 maxWaitMs=2000 maxQueue=64 retryAfterS=1` |
| `READ_CACHE_TTL` / `READ_CACHE_MAX_ENTRIES` | Mốc và N1: 0 (tắt) / –. N2, gộp v1, gộp v2 và pool 10: 1 s / 10.000 (mặc định) |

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

Cùng `load/k6/login.js`, chạy ở cấu hình N1 và gộp v1 (4 lượt, không cho chờ) và gộp v2 (8 lượt, chờ tối đa 2 s). Lượt nhận 503 được tính là thất bại.

| Cấu hình | VU | Lượt gửi | Lượt thành công | Thành công/s | p95 lượt thành công (ms) | 503 (%) |
| --- | ---:| ---:| ---:| ---:| ---:| ---:|
| N1 | 100 | 4.336 | 1.601 | 26,3 | 142 | 63,1 |
| N1 | 500 | 22.373 | 1.549 | 25,4 | 203 | 93,1 |
| N1 | 1.000 | 44.505 | 1.316 | 21,6 | 288 | 97,0 |
| Gộp v1 | 100 | 4.333 | 1.317 | 21,6 | 176 | 69,6 |
| Gộp v1 | 500 | 22.396 | 1.271 | 20,8 | 238 | 94,3 |
| Gộp v1 | 1.000 | 44.366 | 1.046 | 17,2 | 365 | 97,6 |
| Gộp v2 | 100 | 1.886 | 1.884 | 31,2 | 2.022 | 0,1 |
| Gộp v2 | 500 | 18.724 | 1.836 | 29,9 | 2.316 | 90,2 |
| Gộp v2 | 1.000 | 40.808 | 1.628 | 26,2 | 2.399 | 96,0 |

Nhận xét: khi chỉ có đăng nhập, bulkhead giữ p95 của lượt thành công dưới 0,4 s, trong khi ở mốc là 2,2 s đến 29 s. Số lượt thành công mỗi giây không tăng so với mốc (khoảng 30 lượt/s), và còn giảm khi số 503 tăng, vì mỗi lượt 503 vẫn tốn CPU (nhận kết nối, đọc JSON, trả lời). N1 và gộp v1 dùng cùng một code đăng nhập nhưng lệch nhau khoảng 20 %. Đây là sai lệch giữa các máy Kaggle (xem mục 12).

Với gộp v2, số lượt thành công mỗi giây trở lại mức của mốc (26–31 lượt/s), và p95 của lượt thành công chỉ còn 2,0–2,4 s (mốc: 2,2 s ở 100 VU, 15,3 s ở 500 VU, 29,0 s ở 1.000 VU). Con số 2 s đến từ thời gian chờ tối đa trong hàng. Từ 500 VU, phần lớn lượt gửi vẫn nhận 503, vì hàng chờ 64 chỗ đã đầy; các lượt này bị từ chối ngay nên tốn ít CPU.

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

Bộ đo không tách được độ trễ theo endpoint ở các lần quét. Bảng dưới lấy từ lần chạy chính 1.000 VU của mỗi cấu hình (lần có ghi CSV). Số tuyệt đối của lần này bị lệch (mục 5.1), nên chỉ dùng để so sánh tương đối giữa bốn cấu hình. Gộp v2 không đưa vào bảng này vì đã có p95 theo endpoint ở các lần quét (mục 8.2).

| p95 theo endpoint, lần chạy chính 1.000 VU (ms) | Mốc | N1 | N2 | Gộp v1 |
| --- | ---:| ---:| ---:| ---:|
| `GET /sections` | 2.848 | 1.055 | 1.664 | 400 |
| `GET /registration` | 3.645 | 1.015 | 3.282 | 374 |
| `POST /enrollments` | 2.260 | 1.145 | 2.503 | 1.048 |
| `DELETE /enrollments/{id}` | 2.089 | 1.070 | 2.509 | 991 |
| `POST /auth/login` (gồm 503 ở N1 và gộp) | 11.003 | 1.061 | 12.958 | 923 |
| Số lượt `POST /enrollments` | 16.047 | 11.575 | 15.692 | 13.074 |
| SV đăng nhập được / 1.000 | 1.000 | 819 | 1.000 | 826 |

Ở các lần đo trên `76d87da`, k6 chưa đếm header `X-Cache`. Từ `41ec4cf` thì có: ở gộp v2, tỉ lệ `X-Cache: HIT` là 97,4 % ở 100 VU và 99,4–99,6 % từ 500 VU trở lên (trung vị 3 lần). Lý do là kịch bản luôn gọi `/sections` với cùng tham số (`hasSeats=true&limit=10`), nên chỉ có một khóa cache, và với TTL 1 s thì mỗi giây chỉ có khoảng một lần MISS.

Nhận xét:

- Chỉ bật cache thì kết quả không thay đổi nhiều. Ở 1.000 VU, p95 là 1.213 ms (1.181–1.253) so với 1.387 ms (1.078–1.414) ở mốc. Hai khoảng chồng nhau nên chưa kết luận được. Ở 2.000 VU vẫn KHÔNG ĐẠT (p95 11,5 s), vì CPU vẫn bị bcrypt chiếm (CPU Java đỉnh 395 %). Ở 2.000 VU, p95 đăng ký của N2 cao hơn mốc (2.943 so với 1.974 ms). Chưa rõ nguyên nhân; có thể do khác máy Kaggle.
- Cache có tác dụng rõ khi đi cùng bulkhead. So N1 với gộp v1 ở lần chạy chính, p95 `/sections` giảm từ 1.055 xuống 400 ms, p95 `/registration` giảm từ 1.015 xuống 374 ms, tức khoảng 62 %. Ở các lần quét 1.000 VU, gộp v1 cũng có thông lượng có ích cao hơn N1 (724 so với 667 req/s).
- Số lần hết kết nối DB: mốc 17, N2 3, N1 và gộp v1 0, gộp v2 1.

### 7.2 Cỡ pool

So pool 10 (preset `c3-pool10`) với pool 20, cả hai đều trên cấu hình gộp v2 (`41ec4cf`), chạy cùng giờ trên hai phiên Kaggle khác nhau. Trung vị 3 lần, kèm min–max.

| Chỉ số | Pool 20 | Pool 10 | Thay đổi | Vượt sai lệch? |
| --- | --- | --- | --- | --- |
| Thông lượng có ích ở 1.000 VU (req/s) | 859 (832–879) | 772 (764–774) | −10 % | Có |
| Thông lượng có ích ở 2.000 VU (req/s) | 578 (557–591) | 457 (433–460) | −21 % | Có |
| p95 ở 1.000 VU (ms) | 964 (953–1.065) | 1.174 (1.166–1.192) | +22 % | Có |
| p95 ở 2.000 VU (ms) | 2.356 (2.287–2.495) | 2.600 (2.547–2.694) | +10 % | Có |
| p99 ở 2.000 VU (ms) | 3.857 (3.809–4.024) | 4.218 (4.189–4.351) | +9 % | Có |
| SV đăng nhập được ở 2.000 VU | 1.855–1.881 | 1.688–1.699 | −9 % | Có |
| p95 `/sections` ở 2.000 VU (ms) | 1.876 (1.778–2.099) | 2.025 (1.984–2.126) | +8 % | Không |
| CPU PostgreSQL trung bình ở 1.000 / 2.000 VU (%) | 88 / 62 | 76 / 48 | | |
| Kết nối DB active đỉnh từ 500 VU | 19–20 / 20 | 10 / 10 | | |
| Đạt ADR-08 | Đến 2.000 VU | Đến 2.000 VU | | |

Số lần hết thời gian chờ kết nối (`CannotGetJdbcConnectionException`, `CannotCreateTransactionException`) đếm trong `app.log` của cả lần chạy:

| Cấu hình | Pool | Hết thời gian chờ kết nối | Khi nào |
| --- | ---:| ---:| --- |
| Mốc | 20 | 17 | Ba lần quét 1.000 VU |
| N1 | 20 | 0 | |
| N2 | 20 | 3 | 2 ở 1.000 VU lần 2, 1 ở 2.000 VU |
| Gộp v1 | 20 | 0 | |
| Gộp v2 | 20 | 1 | 2.000 VU lần 1 (01:36 UTC); là lỗi khác duy nhất trong 12 lần quét |
| Gộp v2, pool 10 | 10 | 1 | Lần chạy chính 1.000 VU, không có ở các lần quét |

Giá trị chọn: giữ 20. Với pool 10, mọi kết nối đều bận từ 500 VU (active 10 / 10), nên request phải xếp hàng chờ kết nối. PostgreSQL vì thế làm ít việc hơn (CPU thấp hơn), trong khi CPU Java vẫn còn chỗ, nên thông lượng có ích giảm. Pool 20 cũng chạm 20 / 20 kết nối active ở 500 và 1.000 VU, nhưng gần như không còn lỗi hết kết nối. Chưa thử pool lớn hơn 20; với PostgreSQL chạy chung máy 4 vCPU, tăng pool khó có lợi.

## 8. Gộp N1 + N2

Có hai bản gộp. Bản v1 đo trước, cho thấy bulkhead 4 lượt và không chờ làm SV khó đăng nhập. Bản v2 chỉnh bulkhead rồi đo lại, và là cấu hình chốt.

### 8.1 Gộp v1: bulkhead 4 lượt, không chờ (`76d87da`)

`LOGIN_BCRYPT_CONCURRENCY=0` (4 lượt), `LOGIN_BCRYPT_MAX_WAIT_MS=0`, `READ_CACHE_TTL=1s`, pool 20. Preset `final-v1` trong notebook hiện tại.

| VU | Yêu cầu | req/s tổng | req/s không tính 503 | p50 (ms) | p95 (ms) | p99 (ms) | p95 đăng nhập, gồm 503 (ms) | 503 `LOGIN_BUSY` (% yêu cầu) | SV đăng nhập được | p95 đăng ký (ms) | Lỗi khác (%) | CPU Java đỉnh (%) | Bất biến | Đạt (ADR-08) |
|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|:---:|:---:|
| 100 | 18.084 (18.064–18.092) | 148,5 (148,2–148,7) | 148,5 (148,2–148,7) | 5 | 11 (10–12) | 16 (15–18) | 134 | 0 | 100 / 100 | 13 (12–15) | 0 | 80 (74–86) | PASS ×3 | ĐẠT |
| 500 | 85.590 (83.415–86.335) | 702,5 (685,2–708,6) | 697,0 (680,9–704,3) | 9 | 137 (114–220) | 369 (286–489) | 658 | 0,6 (0,6–0,8) | 500 / 500 | 217 (179–334) | 0 | 293 (290–295) | PASS ×3 | ĐẠT |
| 1.000 | 104.605 (104.544–104.666) | 858,7 (857,8–861,8) | 724,4 (723,9–726,7) | 160 | 988 (982–994) | 1.584 (1.560–1.589) | 1.176 | 15,6 (15,6–15,7) | 1.000 / 1.000 | 1.171 (1.147–1.194) | 0 | 348 (347–348) | PASS ×3 | ĐẠT* |
| 2.000 | 127.444 (125.817–130.860) | 1.045,0 (1.031,4–1.075,3) | 492,1 (491,9–529,0) | 453 | 1.355 (1.296–1.388) | 1.830 (1.757–1.956) | 1.570 | 52,3 (50,8–52,9) | 1.174–1.209 / 2.000 | 1.534 (1.411–1.584) | 0 | 358 (352–361) | PASS ×3 | ĐẠT* |

\* Như mục 6: đạt theo ADR-08 vì 503 `LOGIN_BUSY` được báo riêng. Notebook in "KHÔNG ĐẠT" vì `error_rate` của k6 tính cả 503.

So với N1, gộp v1 nhanh hơn ở mọi mức từ 500 VU trở lên (p95 1.000 VU: 988 so với 1.110 ms; 2.000 VU: 1.355 so với 1.688 ms) và có thông lượng có ích cao hơn ở 1.000 VU (724 so với 667 req/s). Phần chênh này đến từ cache. Số SV đăng nhập được ở 2.000 VU vẫn thấp như N1 (1.174–1.209).

### 8.2 Gộp v2: bulkhead 8 lượt, chờ tối đa 2 s (`41ec4cf`, bản chốt)

`LOGIN_BCRYPT_CONCURRENCY=8`, `LOGIN_BCRYPT_MAX_WAIT_MS=2000`, `LOGIN_BCRYPT_MAX_QUEUE=64`, `READ_CACHE_TTL=1s`, pool 20, Tomcat `max-connections` 12.000. Preset `final`. Trung vị 3 lần, kèm min–max. "Chờ đăng nhập" là thời gian từ lần gửi đăng nhập đầu tiên của VU đến khi đăng nhập được, tính cả các lần nhận 503 và chờ.

| VU | Yêu cầu | req/s tổng | req/s không tính 503 | p50 (ms) | p95 (ms) | p99 (ms) | 503 `LOGIN_BUSY` (% yêu cầu) | SV đăng nhập được | Chờ đăng nhập p95 (ms) | p95 `/sections` (ms) | p95 đăng ký (ms) | Lỗi khác | Bất biến | Đạt (ADR-08) |
|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|:---:|:---:|
| 100 | 18.116 (18.112–18.120) | 149,0 (149,0–149,0) | 149,0 (149,0–149,0) | 4 | 10 (9–10) | 15 (14–16) | 0,0 (0,0–0,0) | 100 / 100 | 97 (96–97) | 1 (1–1) | 11 (11–12) | 0 | PASS ×3 | ĐẠT |
| 500 | 87.800 (87.528–87.920) | 724,5 (717,8–725,5) | 724,5 (717,8–725,5) | 7 | 81 (77–91) | 251 (238–254) | 0,0 (0,0–0,0) | 500 / 500 | 782 (735–797) | 11 (11–15) | 134 (121–143) | 0 | PASS ×3 | ĐẠT |
| 1.000 | 108.186 (104.942–110.206) | 887,4 (862,9–906,8) | 858,9 (831,5–879,0) | 175 | 964 (953–1.065) | 2.254 (2.253–2.391) | 3,2 (3,1–3,6) | 1.000 / 1.000 | 27.900 (27.371–29.042) | 634 (577–640) | 1.064 (1.056–1.125) | 0 | PASS ×3 | ĐẠT |
| 2.000 | 102.183 (98.501–104.056) | 839,1 (808,4–854,8) | 577,8 (556,7–590,6) | 952 | 2.356 (2.287–2.495) | 3.857 (3.809–4.024) | 31,1 (30,9–31,1) | 1.855–1.881 / 2.000 | 89.910 (89.857–90.337) | 1.876 (1.778–2.099) | 2.410 (2.284–2.477) | 1 | PASS ×3 | ĐẠT |

Notebook giờ chấm đúng theo ADR-08 (không tính 503 `LOGIN_BUSY`), nên cột "Đạt" khớp với `capacity.json`: `max_vu_pass_qc` = 2.000. Lỗi khác duy nhất là 1 lần hết kết nối DB ở 2.000 VU lần 1.

Nhận xét:

- So với v1, p95 ở 2.000 VU cao hơn (2.356 so với 1.355 ms) nhưng vẫn dưới 3 s. Lý do: ở v1 gần một nửa số yêu cầu là 503 trả về rất nhanh, kéo p95 xuống; ở v2 nhiều SV vào được hơn và làm việc thật (đăng ký, hủy, xem lớp). So theo endpoint, p95 đăng ký ở 2.000 VU là 2.410 ms (v1 1.534, mốc 1.974).
- Thông lượng có ích ở 1.000 VU là 859 req/s, cao hơn mốc (813) và v1 (724). Khoảng min–max chồng nhẹ với mốc nên chưa nói là tăng chắc chắn; nhưng chắc chắn không còn giảm như v1. Ở 2.000 VU là 578 req/s, ngang mốc (581).
- Tỉ lệ 503 giảm mạnh: 3 % số yêu cầu ở 1.000 VU (v1: 15,6 %) và 31 % ở 2.000 VU (v1: 52 %). Phần lớn lượt đăng nhập giờ chờ trong hàng thay vì bị từ chối.
- Đăng nhập vẫn chậm hơn mốc. Ở 1.000 VU đủ 100 % SV, nhưng p95 thời gian chờ đăng nhập là 27,9 s; ở lần chạy chính đủ 1.000 SV sau 88 s (mốc 41 s, biểu đồ 4). Ở 2.000 VU, p95 thời gian chờ khoảng 90 s và 6,5 % SV chưa vào được sau 2 phút. Ở mốc, p95 một lượt đăng nhập là 30,6 s nhưng mọi SV đều vào được, vì bcrypt chiếm gần hết CPU, đổi lại các API khác chậm (p95 12,3 s).

### 8.3 Tài nguyên (gộp v2 và pool 10)

Từ `41ec4cf`, mỗi lần chạy ghi CPU từng tiến trình mỗi giây và số kết nối DB mỗi 2 s (`*_resources.csv`). Trung vị 3 lần. CPU 100 % là một lõi; máy có 4 lõi (400 %).

| Cấu hình | VU | CPU máy TB (%) | CPU Java TB / đỉnh (%) | CPU PostgreSQL TB (%) | CPU k6 TB (%) | Kết nối DB đỉnh / active đỉnh | Hết kết nối DB (tổng 3 lần) | Cache trúng (%) |
| --- | ---:| ---:| ---:| ---:| ---:| ---:| ---:| ---:|
| Gộp v2, pool 20 | 100 | 17,7 | 28 / 68 | 14 | 16 | 20 / 3 | 0 | 97,4 |
| Gộp v2, pool 20 | 500 | 68,2 | 126 / 267 | 71 | 57 | 20 / 20 | 0 | 99,5 |
| Gộp v2, pool 20 | 1.000 | 87,5 | 180 / 368 | 88 | 62 | 20 / 20 | 0 | 99,6 |
| Gộp v2, pool 20 | 2.000 | 92,4 | 236 / 367 | 62 | 56 | 20 / 19 | 1 | 99,4 |
| Gộp v2, pool 10 | 100 | 17,5 | 28 / 72 | 14 | 16 | 10 / 4 | 0 | 97,4 |
| Gộp v2, pool 10 | 500 | 67,6 | 126 / 298 | 68 | 57 | 10 / 10 | 0 | 99,5 |
| Gộp v2, pool 10 | 1.000 | 85,7 | 186 / 376 | 76 | 61 | 10 / 10 | 0 | 99,5 |
| Gộp v2, pool 10 | 2.000 | 93,4 | 255 / 374 | 48 | 53 | 10 / 10 | 0 | 99,2 |

Nhận xét:

- Ở 2.000 VU, máy dùng trung bình 92–93 % CPU. Java dùng khoảng 236 %, PostgreSQL 62 %, k6 56 %. k6 tự dùng hơn nửa lõi, nên con số này thấp hơn khả năng thật của backend trên một máy riêng.
- CPU PostgreSQL giảm từ 1.000 lên 2.000 VU (88 xuống 62 %), trong khi CPU Java tăng (180 lên 236 %). Phần tăng là bcrypt và xử lý đăng nhập, nên DB không phải điểm nghẽn.
- Tỉ lệ trúng cache trên 99 % từ 500 VU, khớp với ước tính ở mục 7.1.

### 8.4 Chạy thử 10.000 VU (một lần)

| Chỉ số | Mốc | Gộp v1 | Gộp v2 |
| --- | --- | --- | --- |
| Tomcat `max-connections` | 8.192 | 8.192 | 12.000 |
| Yêu cầu | 15.923 | 208.762 | 153.247 |
| req/s | 121,8 | 1.709,6 (không tính 503: 180,1) | 1.238,9 (không tính 503: 222,7) |
| p95 / p99 (ms) | 61.683 / 65.656 | 1.760 / 2.783 | 3.833 / 4.400 |
| Đăng nhập thành công / 503 | 2.147 / – (11.003 lượt thất bại do hết thời gian chờ) | 885 / 186.773 | 1.926 / 125.702 |
| p95 `/sections` / đăng ký (ms) | – | – | 3.895 / 3.920 |
| Lỗi khác (%) | 85,46 (gần như toàn bộ là k6 hết thời gian chờ: `dial: i/o timeout`, `request timeout` 60 s) | 0 (không có yêu cầu nào hết thời gian chờ) | 0 (không có yêu cầu nào hết thời gian chờ, không hết kết nối DB) |
| CPU toàn máy TB / CPU Java đỉnh (%) | 99,6 / 395 | 97,7 / 326 | 97,2 / 353 (k6 TB 92) |
| Bất biến | PASS | PASS | PASS |
| Backend còn chạy sau lần thử | Có | Có | Có |

Chỉ là quan sát, không dùng để kết luận đạt hay không. Ở mốc, Tomcat giới hạn 8.192 kết nối nên một phần VU không mở được kết nối (`dial: i/o timeout`), các VU còn lại xếp hàng chờ đăng nhập ở khoảng 30 lượt/s. Ở gộp v1, backend trả lời mọi yêu cầu trong vài giây và không còn yêu cầu nào hết thời gian chờ, nhưng chỉ 885 SV (8,9 %) đăng nhập được, ít hơn mốc (2.147 SV, 21,5 %). Gộp v2 vẫn không có yêu cầu nào hết thời gian chờ và đưa được 1.926 SV (19,3 %) vào, gần bằng mốc, nhưng p95 3,8 s vượt ngưỡng 3 s. Không so thẳng gộp v2 với mốc ở mức này được, vì Tomcat `max-connections` khác nhau (8.192 và 12.000): một phần lỗi `dial: i/o timeout` ở mốc có thể chỉ do giới hạn kết nối. Trên máy 4 vCPU, 10.000 SV cần khoảng 5,5 phút chỉ để băm mật khẩu (30 lượt/s), dài hơn cả lần chạy 2 phút.

## 9. So sánh trước và sau

Cột "Thay đổi" và "Vượt sai lệch" so gộp v2 (bản chốt) với mốc.

| Chỉ số | Mốc | Gộp v1 | Gộp v2 | Thay đổi | Vượt sai lệch? |
| --- | --- | --- | --- | --- | --- |
| Mức VU cao nhất đạt ngưỡng (ADR-08, không tính 503) | 1.000 | 2.000 | 2.000 | +1 mức | – |
| Mức VU cao nhất đạt ngưỡng và ≥ 99 % SV đăng nhập được | 1.000 | 1.000 | 1.000 | Không đổi | – |
| SV đăng nhập được ở 2.000 VU | 2.000 / 2.000 | 1.174–1.209 / 2.000 | 1.855–1.881 / 2.000 | khoảng −7 % | Có |
| Thời gian để 1.000 SV đăng nhập (lần chạy chính 1.000 VU) | khoảng 41 s | 826 SV sau 120 s | khoảng 88 s | Chậm hơn gấp đôi | – |
| Thông lượng có ích ở 1.000 VU, không tính 503 (req/s) | 813 (797–841) | 724 (724–727) | 859 (832–879) | +6 % | Không |
| Thông lượng có ích ở 2.000 VU (req/s) | 581 (581–584) | 492 (492–529) | 578 (557–591) | khoảng 0 % | Không |
| p95 ở 1.000 VU (ms) | 1.387 (1.078–1.414) | 988 (982–994) | 964 (953–1.065) | −30 % | Có |
| p95 ở 2.000 VU (ms) | 12.278 (12.208–12.301) | 1.355 (1.296–1.388) | 2.356 (2.287–2.495) | −81 % | Có |
| p99 ở 2.000 VU (ms) | 25.220 (25.207–26.068) | 1.830 (1.757–1.956) | 3.857 (3.809–4.024) | −85 % | Có |
| p95 đăng ký ở 1.000 VU (ms) | 1.111 (937–1.154) | 1.171 (1.147–1.194) | 1.064 (1.056–1.125) | −4 % | Không |
| p95 đăng ký ở 2.000 VU (ms) | 1.974 (1.935–2.108) | 1.534 (1.411–1.584) | 2.410 (2.284–2.477) | +22 % | Có |
| Lỗi 5xx do hết kết nối DB (12 lần quét) | 17 | 0 | 1 | −16 | – |
| Bất biến PASS | 13 / 13 | 13 / 13 | 13 / 13 | | |

p95 đăng ký ở 2.000 VU của gộp v2 cao hơn mốc vì ở mốc phần lớn VU còn kẹt ở đăng nhập (p95 30,6 s), nên ít người đăng ký cùng lúc hơn. Ở gộp v2, nhiều SV đăng ký cùng lúc hơn nhưng p95 vẫn dưới 3 s.

"Vượt sai lệch" khi khoảng min–max sau không chồng lên khoảng min–max của mốc (ADR-08).

### 9.1 Biểu đồ

![p95 theo mức VU](assets/phase-2/p2-01-p95-theo-vu.png)

Biểu đồ 1. p95 của toàn bộ yêu cầu (thang log). Khi có bulkhead, p95 ở 2.000 VU dưới 3 s; ở mốc và N2 thì tăng gấp khoảng 9 lần so với 1.000 VU. Gộp v2 cao hơn v1 vì ít yêu cầu 503 nhanh hơn và nhiều SV làm việc thật hơn.

![Thông lượng có ích](assets/phase-2/p2-02-thong-luong-co-ich.png)

Biểu đồ 2. Thông lượng không tính 503. Bulkhead v1 làm thông lượng có ích giảm ở 1.000 và 2.000 VU. Gộp v2 là cấu hình duy nhất có bulkhead mà vẫn bằng hoặc cao hơn mốc ở mọi mức. Pool 10 thấp hơn pool 20 từ 1.000 VU.

![Tỉ lệ sinh viên đăng nhập được](assets/phase-2/p2-03-ty-le-dang-nhap.png)

Biểu đồ 3. Tỉ lệ VU đăng nhập được trong lần chạy (2 phút). Ở 2.000 VU, bulkhead v1 chỉ cho khoảng 60–70 % sinh viên vào được; gộp v2 là 93,5 %, pool 10 là 85 %. Ở 10.000 VU, gộp v2 (19 %) gần bằng mốc (21 %), nhưng hai lần dùng Tomcat `max-connections` khác nhau.

![Số SV đăng nhập theo thời gian](assets/phase-2/p2-04-dang-nhap-theo-thoi-gian.png)

Biểu đồ 4. Lần chạy chính 1.000 VU. Ở mốc và N2, đủ 1.000 SV đăng nhập sau khoảng 41 s. Với bulkhead v1 (N1, gộp v1), tốc độ chỉ còn khoảng 7,5 lượt/s và sau 120 s mới có khoảng 820 SV. Gộp v2 đủ 1.000 SV sau 88 s (pool 10: 91 s), tức khoảng 11 lượt/s.

Các biểu đồ chi tiết của từng lần chạy (thông lượng theo thời gian, mã trạng thái, tài nguyên, kết nối DB) nằm trong thư mục `charts/` của mỗi gói kết quả.

## 10. Tính đúng dữ liệu

| Lần chạy | a | b | c | d | e | f | g | Kết quả |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Mốc, 12 lần quét (100–2.000 VU) | 0 | 0 | 0 | 0 | 0 | 0 | 0 | PASS |
| Mốc, thử 10.000 VU | 0 | 0 | 0 | 0 | 0 | 0 | 0 | PASS (0 bản ghi `PROCESSING`) |
| N1, 12 lần quét | 0 | 0 | 0 | 0 | 0 | 0 | 0 | PASS |
| N2, 12 lần quét | 0 | 0 | 0 | 0 | 0 | 0 | 0 | PASS |
| Gộp v1, 12 lần quét | 0 | 0 | 0 | 0 | 0 | 0 | 0 | PASS |
| Gộp v1, thử 10.000 VU | 0 | 0 | 0 | 0 | 0 | 0 | 0 | PASS |
| Gộp v2, 12 lần quét | 0 | 0 | 0 | 0 | 0 | 0 | 0 | PASS |
| Gộp v2, thử 10.000 VU | 0 | 0 | 0 | 0 | 0 | 0 | 0 | PASS (0 bản ghi `PROCESSING`) |
| Gộp v2 pool 10, 12 lần quét | 0 | 0 | 0 | 0 | 0 | 0 | 0 | PASS |

Cache không làm sai dữ liệu: số chỗ trống có thể cũ tối đa 1 s, nhưng đăng ký vẫn khóa lớp và kiểm tra sĩ số trong giao dịch, nên không lớp nào vượt sĩ số (bất biến b).

TC01–TC14: …

## 11. Đánh đổi đã chấp nhận

| Cải tiến | Đánh đổi |
| --- | --- |
| Bulkhead bcrypt | Khi quá tải, SV vào hệ thống chậm hơn mốc. Với bản chốt (8 lượt, chờ tối đa 2 s): ở 1.000 VU cần 88 s để đủ 1.000 SV (mốc 41 s); ở 2.000 VU khoảng 6,5 % SV chưa vào được sau 2 phút, p95 thời gian chờ đăng nhập khoảng 90 s. Đổi lại, các API khác giữ p95 dưới 3 s. Mỗi lượt đang chờ giữ một luồng Tomcat (mặc định 200), nên hàng chờ giới hạn 64; hàng đầy thì trả 503 ngay. Bản v1 (4 lượt, không chờ) tệ hơn nhiều: chỉ khoảng 7,5 lượt/s, 40 % SV chưa vào được ở 2.000 VU |
| Cache đọc | Số chỗ hiển thị cũ tối đa một TTL (1 s); đăng ký vẫn quyết định trong giao dịch |
| Cỡ pool 20 | Giữ nguyên. Pool 10 làm thông lượng có ích giảm 10–21 % (mục 7.2). Pool 20 còn 1 lần hết kết nối trong 12 lần quét |
| Giữ bcrypt cost 10 | Đăng nhập vẫn tốn CPU; không đổi bảo mật để lấy số đo |

## 12. Hạn chế của phép đo

- k6, backend và PostgreSQL chạy chung một máy 4 vCPU, nên k6 lấy bớt CPU của backend.
- Không đo qua mạng (Tailscale); không có độ trễ mạng.
- Giới hạn tốc độ được nâng gần như vô hạn để đo ứng dụng.
- Đường phát lại idempotency chưa được thử dưới tải.
- Mỗi mức chỉ chạy 3 lần; 10.000 VU chạy 1 lần.
- Chỉ đo 4 mức VU. Mốc đạt ở 1.000 VU và gãy ở 2.000 VU, nên không biết chính xác điểm gãy nằm ở đâu giữa hai mức này.
- Thời gian một lần băm bcrypt được suy ra từ số lượt đăng nhập mỗi giây, chưa đo trực tiếp.
- Mốc chạy trên một phiên Kaggle lúc 10:34 UTC 15/12. N1, N2 và gộp v1 chạy song song trên ba phiên Kaggle khác lúc 23:57 UTC. Gộp v2 và pool 10 chạy song song trên hai phiên khác lúc 01:12 UTC 16/12. Ở `login.js`, N1 và gộp v1 chạy cùng code đăng nhập nhưng lệch nhau khoảng 20 %, nên chênh lệch dưới khoảng 20 % giữa hai cấu hình chưa chắc là do code.
- Gộp v2 và pool 10 dùng Tomcat `max-connections` 12.000, các lần khác dùng 8.192. Ở 100–2.000 VU không ảnh hưởng (số kết nối luôn dưới 8.192), nhưng ở lần thử 10.000 VU thì có.
- k6 dùng trung bình 53–62 % CPU (hơn nửa lõi) từ 500 VU trở lên. Đây là CPU backend không được dùng.
- Ở `sweep.csv` của notebook, cột "Hết kết nối DB" là trung vị của 3 lần; tổng số phải xem `sweep_runs.csv`.
- Tỉ lệ trúng cache, thời gian chờ đăng nhập, CPU từng tiến trình và số kết nối DB chỉ đo được từ `41ec4cf` (gộp v2, pool 10).
- `login_duration_ms` gộp cả lượt 200 và 503, nên p95 đăng nhập của N1 và gộp không so trực tiếp được với mốc. Với mốc, N1, N2 và gộp v1, thời gian đến khi đăng nhập được chỉ có ở lần chạy chính (biểu đồ 4).
- Độ trễ theo endpoint chỉ có ở lần chạy chính (có ghi CSV), không có ở các lần quét.
- Phép thử pool chỉ so 10 với 20, chưa thử lớn hơn 20.

## 13. Đề xuất cho giai đoạn sau

Đã làm sau lần đo đầu: chỉnh bulkhead (8 lượt, chờ tối đa 2 s, hàng chờ 64) và sửa k6 để đếm riêng 503 `LOGIN_BUSY`, chờ theo `Retry-After`. Kết quả ở mục 8.2.

Việc nên làm tiếp nếu còn thời gian:

1. Nếu cần SV vào nhanh hơn khi quá tải, thử thêm một mức bulkhead (ví dụ 12 lượt, hoặc chờ 3 s) và đo ở 1.000 và 2.000 VU. Tiêu chí: thời gian để đủ SV đăng nhập gần mốc hơn, trong khi p95 các API khác vẫn dưới 3 s. Trên 4 vCPU, tổng số lượt đăng nhập mỗi giây không vượt quá khoảng 30, nên chỉ có thể dời CPU giữa đăng nhập và các API khác.
2. Đo thêm mức 1.500 VU để biết điểm gãy của mốc nằm ở đâu giữa 1.000 và 2.000 VU.
3. Chốt ADR-08 với nhóm, vì mục tiêu D6 ban đầu (10.000 VU) không đạt được trên một máy 4 vCPU.

Theo ADR-05 đến ADR-07:

4. Tách k6 và PostgreSQL khỏi máy backend, rồi mới đo nhiều instance sau load balancer (cần sửa `forward-headers-strategy`, `/health` allowlist).
5. Rate limit dùng chung (Redis hoặc PostgreSQL) khi có nhiều instance.
6. Tách modular monolith theo ranh giới `auth`, `enrollment`, `idempotency` đã có trong `domain/`.
7. Hàng đợi đăng ký và trả 202 (D3, D4) nếu vẫn cần chịu đột biến lớn hơn.

## Phụ lục

- Gói kết quả (`sweep_runs.csv`, `trial.json`, `login_bench.csv`, `invariants.json`, `stats.json`, `requests.csv.gz`, `app.log`, `charts/`): `load_results_baseline_76d87da.zip`, `load_results_c1-bulkhead_76d87da.zip`, `load_results_c2-cache_76d87da.zip`, `load_results_final_76d87da.zip` (gộp v1, nay là preset `final-v1`), `load_results_final_41ec4cf.zip` (gộp v2), `load_results_c3-pool10_41ec4cf.zip` (pool 10). Gói của `41ec4cf` có thêm `sweep_runs.csv` với các cột mới, `*_resources.csv` cho từng lần chạy và `capacity.json` có cấu hình đã dùng.
- Với `76d87da`: số SV đăng nhập được, số 503 và thông lượng không tính 503 lấy từ `sweep_<VU>_run<n>_k6.txt` (check `login status is 200`, `http_reqs`). Với `41ec4cf`: lấy thẳng từ `sweep_runs.csv` (metric `login_success`, `login_busy`, `login_wait_ms`). Độ trễ theo endpoint và biểu đồ 4 lấy từ `stats.json` và `requests.csv.gz` của lần chạy chính.
- Biểu đồ so sánh: `docs/assets/phase-2/`.
- Danh sách vấn đề: [phase-2-issues.md](phase-2-issues.md)
- Kiến trúc: [phase-2-to-be.md](phase-2-to-be.md)
