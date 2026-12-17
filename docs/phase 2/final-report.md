
# BÁO CÁO TỔNG KẾT PHA 2
# HỆ THỐNG ĐĂNG KÝ HỌC PHẦN

## 1. Giới thiệu

Pha 2 được thực hiện nhằm cải thiện hiệu năng và khả năng chịu tải của hệ thống đăng ký học phần đã được xây dựng trong Pha 1.

Trong Pha 1, hệ thống đã triển khai các chức năng nghiệp vụ cơ bản và các cơ chế bảo đảm tính đúng đắn dữ liệu. Tuy nhiên, khi số lượng người dùng đồng thời tăng cao, hiệu năng hệ thống suy giảm đáng kể.

Pha 2 tập trung cải tiến kiến trúc, kiểm soát tài nguyên và tối ưu khả năng xử lý request.

## 2. Mục tiêu

Các mục tiêu chính:

- Tăng throughput.
- Giảm response time p95 và p99.
- Hạn chế tình trạng CPU quá tải.
- Giảm truy vấn không cần thiết tới PostgreSQL.
- Cải thiện khả năng xử lý khi hệ thống quá tải.
- Duy trì tính đúng đắn của nghiệp vụ đăng ký học phần.
- Hướng tới mục tiêu D6: 10.000 người dùng đồng thời.

## 3. Kiến trúc hệ thống

### 3.1. Kiến trúc Pha 1

Pha 1 sử dụng Layered Architecture, tổ chức hệ thống theo các tầng xử lý.

Các thành phần chính:

- Controller.
- Service.
- Repository.
- PostgreSQL.

### 3.2. Kiến trúc Pha 2

Pha 2 chuyển sang định hướng Service-Based Architecture, triển khai dưới dạng Modular Monolith.

Các module chính:

- Auth.
- Catalog.
- Registration.

Các thành phần cải tiến:

- BCrypt Bulkhead.
- Read Cache.
- HikariCP Connection Pool.
- Idempotency.
- PostgreSQL Transaction và Locking.

Việc chuyển đổi giúp phân chia trách nhiệm nghiệp vụ rõ ràng hơn mà không phải triển khai các microservice độc lập.

## 4. Các cải tiến chính

### 4.1. Modular Monolith

Tổ chức lại mã nguồn theo các module nghiệp vụ.

Lợi ích:

- Dễ bảo trì.
- Giảm phụ thuộc giữa các nhóm nghiệp vụ.
- Thuận lợi cho việc phát triển và kiểm thử.

### 4.2. Bulkhead Authentication

Giới hạn số lượng tác vụ BCrypt chạy đồng thời.

Lợi ích:

- Kiểm soát CPU.
- Hạn chế quá tải do login.
- Từ chối sớm khi không còn tài nguyên xử lý.

### 4.3. Read Cache

Cache các dữ liệu đọc phù hợp để giảm truy vấn lặp tới PostgreSQL.

Cache không được sử dụng để quyết định kết quả đăng ký.

### 4.4. Connection Pool

Sử dụng HikariCP để quản lý kết nối database.

Cấu hình cần được đánh giá theo benchmark và không tăng pool size tùy tiện.

## 5. Kết quả benchmark

### 5.1. So sánh hiệu năng

| VU | P1 Throughput | P1 p95 (ms) | P1 Error (%) | P2 Throughput | P2 p95 (ms) | P2 Error (%) |
|---:|---:|---:|---:|---:|---:|---:|
| 100 | 148,3 | 11,0 | 0 | 149,1 | 8,4 | 0 |
| 300 | 443,9 | 15,8 | 0 | 445,8 | 12,1 | 0 |
| 500 | 711,0 | 98,2 | 0 | 732,5 | 46,9 | 0,094 |
| 1.000 | 784,2 | 1.141,8 | 0,003 | 942,7 | 790,5 | 8,251 |
| 2.000 | 520,6 | 15.184,3 | 0 | 1.027,8 | 1.472,6 | 45,123 |
| 5.000 | 54,4 | 60.654,8 | 52,491 | 1.346,7 | 1.787,5 | 74,794 |
| 7.500 | 68,9 | 61.143,9 | 50,457 | 1.465,7 | 2.046,3 | 81,913 |
| 10.000 | 57,2 | 61.475,7 | 56,894 | 1.493,8 | 2.175,6 | 84,440 |

### 5.2. Nhận xét

Ở mức tải thấp, hai phiên bản có throughput gần tương đương. Pha 2 có response time tốt hơn.

Ở mức tải trung bình và cao, Pha 2 cải thiện đáng kể throughput và giảm p95, p99 so với Pha 1.

Tuy nhiên, technical error rate tăng mạnh khi tải tăng cao.

Điều này cho thấy Pha 2 đã cải thiện năng lực xử lý request nhưng chưa giải quyết triệt để vấn đề ổn định khi hệ thống quá tải.

## 6. Đánh giá D6 – 10.000 VU

Kết quả tại 10.000 VU:

| Chỉ số | Kết quả |
|---|---:|
| Throughput | 1.493,8 req/s |
| p95 | 2.175,6 ms |
| p99 | 2.835,4 ms |
| Technical error rate | 84,440% |
| D6 passing runs | 0 |

**Kết luận: KHÔNG ĐẠT D6.**

Mặc dù p95 và p99 đáp ứng các ngưỡng tham khảo về latency, technical error rate vượt xa giới hạn 1%.

Vì vậy, hệ thống chưa thể được xem là đáp ứng ổn định 10.000 người dùng đồng thời.

## 7. Đánh giá tính đúng đắn dữ liệu

Hệ thống duy trì các cơ chế:

- PostgreSQL Transaction.
- Locking.
- Idempotency.
- Kiểm tra điều kiện đăng ký.
- Kiểm tra sĩ số và các ràng buộc nghiệp vụ.

Có script kiểm tra bảy database invariants tại:

`docker/verify/invariants.sql`

Bảy invariants đã PASS.

## 8. Hạn chế

### 8.1. Technical Error Rate cao

Tỷ lệ lỗi tăng mạnh ở tải cao, đặc biệt tại 5.000–10.000 VU.

### 8.2. MemoryRateLimiter

Giới hạn 20.000 key có thể gây ra HTTP 429 khi lượng request tăng cao.

Cần tiếp tục kiểm tra chính sách quản lý key và phân loại lỗi.

### 8.3. Môi trường benchmark

Load generator, backend và PostgreSQL sử dụng chung 4 vCPU.

Do đó kết quả chịu ảnh hưởng bởi cạnh tranh tài nguyên giữa các thành phần.

### 8.4. Thiếu metrics

Chưa thu thập đầy đủ:

- PostgreSQL process CPU/RAM.
- JVM Heap.
- Garbage Collection.
- Lock Wait.
- Query Plan.

### 8.5. Thiếu báo cáo kiểm thử độc lập

Cần bổ sung các báo cáo riêng cho Login Stress, Read Stress, Registration Stress và Idempotency Stress.

## 9. Hướng phát triển tiếp theo

1. Xử lý vấn đề HTTP 429 từ MemoryRateLimiter.
2. Phân loại đầy đủ technical errors.
3. Tách load generator khỏi backend/database.
4. Bổ sung metrics cho JVM và PostgreSQL.
5. Hoàn thiện biên bản TC01–TC14.
6. Lưu output bảy invariants.
7. Chạy lại benchmark sau khi sửa lỗi.
8. Đánh giá Redis và khả năng scale-out khi có môi trường phù hợp.

## 10. Kết luận

Pha 2 đã đạt được những cải thiện đáng kể về throughput và response time so với Pha 1.

Việc chuyển sang Modular Monolith, bổ sung Bulkhead và Read Cache giúp cải thiện cách tổ chức và kiểm soát tài nguyên của hệ thống.

Tuy nhiên, technical error rate vẫn ở mức cao khi số lượng người dùng đồng thời tăng lớn. Do đó, mục tiêu D6 10.000 VU chưa đạt được.

Kết quả Pha 2 là cơ sở quan trọng để tiếp tục tối ưu khả năng chịu tải, kiểm soát quá tải và nâng cao độ ổn định của hệ thống.
