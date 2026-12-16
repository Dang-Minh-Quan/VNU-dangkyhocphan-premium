
# ĐÁNH GIÁ HIỆU NĂNG TRƯỚC VÀ SAU PHA 2

## 1. Mục tiêu

Đánh giá tác động của các cải tiến Pha 2 đối với hiệu năng hệ thống đăng ký học phần.

Các chỉ số được sử dụng:

- Throughput.
- p50.
- p95.
- p99.
- Technical error rate.
- CPU và RAM.
- Số lượng kết nối PostgreSQL.

## 2. Môi trường benchmark

| Thành phần | Cấu hình |
|---|---|
| Operating System | Ubuntu 24.04.5 LTS |
| CPU | 4 vCPU |
| RAM | 31,3 GiB |
| Java | OpenJDK 21.0.13.1 |
| PostgreSQL | 16.16 |
| k6 | v0.54.0 |
| JVM | -Xmx2g |
| Backend | Spring Boot |
| Database | PostgreSQL |
| Load Generator | k6 |

Backend, PostgreSQL và k6 được chạy trên cùng một máy benchmark.

Commit baseline:

`8ae5d7ea4e0adc9c9bbb4c0a87f64b7b548d9495`

Commit được ghi nhận trong kết quả benchmark Pha 2:

`dd3df190ebab3d21d3e228a5c6ff6aeacfe5ec84`

## 3. Kết quả so sánh

| VU | P1 req/s | P1 p95 (ms) | P1 p99 (ms) | P1 Error (%) | P2 req/s | P2 p95 (ms) | P2 p99 (ms) | P2 Error (%) |
|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 100 | 148,3 | 11,0 | 18,8 | 0 | 149,1 | 8,4 | 12,6 | 0 |
| 300 | 443,9 | 15,8 | 34,5 | 0 | 445,8 | 12,1 | 27,9 | 0 |
| 500 | 711,0 | 98,2 | 393,1 | 0 | 732,5 | 46,9 | 116,1 | 0,094 |
| 1.000 | 784,2 | 1.141,8 | 5.148,8 | 0,003 | 942,7 | 790,5 | 1.208,3 | 8,251 |
| 2.000 | 520,6 | 15.184,3 | 29.434,8 | 0 | 1.027,8 | 1.472,6 | 1.887,5 | 45,123 |
| 5.000 | 54,4 | 60.654,8 | 61.661,2 | 52,491 | 1.346,7 | 1.787,5 | 2.508,9 | 74,794 |
| 7.500 | 68,9 | 61.143,9 | 61.912,0 | 50,457 | 1.465,7 | 2.046,3 | 3.169,4 | 81,913 |
| 10.000 | 57,2 | 61.475,7 | 62.204,4 | 56,894 | 1.493,8 | 2.175,6 | 2.835,4 | 84,440 |

## 4. Phân tích kết quả

### 4.1. Tại 100–300 VU

Ở mức tải thấp, hai phiên bản có throughput gần tương đương.

Pha 2 cải thiện p95:

- 100 VU: từ 11 ms xuống 8,4 ms.
- 300 VU: từ 15,8 ms xuống 12,1 ms.

Technical error rate vẫn bằng 0%.

Điều này cho thấy các cải tiến không gây suy giảm đáng kể ở mức tải thấp trong môi trường đo.

### 4.2. Tại 500 VU

Throughput tăng từ 711 lên 732,5 req/s.

p95 giảm từ 98,2 ms xuống 46,9 ms.

p99 giảm từ 393,1 ms xuống 116,1 ms.

Tuy nhiên, Pha 2 phát sinh technical error rate 0,094%.

### 4.3. Tại 1.000 VU

Throughput tăng từ 784,2 lên 942,7 req/s.

p95 giảm từ 1.141,8 ms xuống 790,5 ms.

p99 giảm từ 5.148,8 ms xuống 1.208,3 ms.

Đây là cải thiện đáng kể về độ trễ.

Tuy nhiên, technical error rate tăng lên 8,251%. Vì vậy, hệ thống chưa thể được xem là ổn định tại mức tải này nếu tiêu chí yêu cầu error rate dưới 1%.

### 4.4. Tại 2.000 VU

Throughput tăng từ 520,6 lên 1.027,8 req/s.

p95 giảm từ hơn 15 giây xuống khoảng 1,47 giây.

p99 giảm từ hơn 29 giây xuống khoảng 1,89 giây.

Đây là mức cải thiện hiệu năng rất rõ so với baseline.

Tuy nhiên, technical error rate đạt 45,123%, cho thấy hệ thống vẫn gặp vấn đề nghiêm trọng khi tải tăng cao.

### 4.5. Tại 5.000–10.000 VU

Pha 1 có throughput giảm mạnh và latency tăng tới khoảng 60 giây.

Pha 2 duy trì throughput khoảng 1.346–1.494 req/s và p95 khoảng 1,79–2,18 giây.

Mặc dù vậy, technical error rate tăng lên mức 74,794–84,440%.

Do đó, throughput cao hơn không đồng nghĩa với việc hệ thống xử lý thành công và ổn định toàn bộ request.

## 5. Đánh giá mục tiêu D6 – 10.000 VU

Kết quả tại 10.000 VU:

| Chỉ số | Kết quả |
|---|---:|
| Throughput | 1.493,8 req/s |
| p95 | 2.175,6 ms |
| p99 | 2.835,4 ms |
| Technical error rate | 84,440% |
| D6 passing runs | 0 |

**Kết luận: KHÔNG ĐẠT D6.**

Mặc dù p95 và p99 nằm dưới các ngưỡng tham khảo 3 giây và 5 giây, tỷ lệ lỗi vượt quá ngưỡng 1%.

D6 yêu cầu đồng thời thỏa mãn các điều kiện hiệu năng và tính ổn định. Vì vậy không thể tuyên bố hệ thống đã đạt mục tiêu 10.000 VU.

## 6. Phân tích nguyên nhân lỗi

### 6.1. Giới hạn MemoryRateLimiter

Theo code observations trong kết quả benchmark, MemoryRateLimiter giới hạn tối đa 20.000 key đồng thời.

Các key được sử dụng:

- login.
- account.
- IP.

Ở mức 10.000 VU, hệ thống có thể cần xấp xỉ 20.001 key.

Điều này có thể khiến một số request nhận HTTP 429.

Tuy nhiên, chưa có thống kê status code đầy đủ để kết luận 429 là nguyên nhân duy nhất hoặc chiếm toàn bộ tỷ lệ lỗi.

### 6.2. Cạnh tranh tài nguyên benchmark

k6, backend và PostgreSQL chạy trên cùng một máy 4 vCPU.

Do đó, load generator cũng tiêu thụ CPU và cạnh tranh tài nguyên với backend/database.

Kết quả benchmark cần được hiểu trong giới hạn môi trường này.

### 6.3. Thiếu một số chỉ số quan sát

Các chỉ số chưa được thu thập đầy đủ:

- CPU/RAM riêng process PostgreSQL.
- JVM Heap.
- Garbage Collection.
- PostgreSQL Lock Wait.
- Query Plan.

Vì vậy chưa đủ dữ liệu để xác định chính xác toàn bộ nguyên nhân gây lỗi ở tải cao.

## 7. Đánh giá tổng thể

| Tiêu chí | Đánh giá |
|---|---|
| Throughput | Cải thiện rõ rệt |
| p95 | Cải thiện rõ rệt |
| p99 | Cải thiện rõ rệt |
| Technical error rate | Chưa đạt ở tải cao |
| Tính đúng đắn dữ liệu | Cần đính kèm output invariants |
| Mục tiêu 10.000 VU | Không đạt D6 |

## 8. Hướng cải tiến tiếp theo

1. Phân loại lỗi HTTP 429, 503, 5xx và timeout.
2. Kiểm tra giới hạn và chính sách quản lý key của MemoryRateLimiter.
3. Đánh giá shared rate limiter nếu có nhiều backend instance.
4. Tách load generator khỏi backend/database.
5. Thu thập thêm JVM và PostgreSQL metrics.
6. Chạy lại benchmark sau khi xử lý lỗi.
7. Kiểm tra lại bảy database invariants sau mỗi lần thử tải.

## 9. Kết luận

Pha 2 đã cải thiện đáng kể throughput và response time so với baseline, đặc biệt ở mức tải cao.

Tuy nhiên, technical error rate vẫn rất lớn khi tăng số lượng người dùng đồng thời. Do đó, kết quả hiện tại thể hiện sự cải thiện về năng lực xử lý trong môi trường benchmark nhưng chưa chứng minh hệ thống đạt trạng thái ổn định ở 10.000 VU.

Đây là hạn chế quan trọng cần được ghi nhận trong báo cáo tổng kết.
