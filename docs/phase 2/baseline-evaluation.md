# BASELINE PERFORMANCE EVALUATION

## 1. Mục tiêu

Tài liệu này ghi nhận kết quả đo hiệu năng ban đầu (Baseline) của hệ thống đăng ký học phần trước khi thực hiện các cải tiến kiến trúc trong Phase 2.

Mục tiêu của benchmark:

- Đánh giá khả năng xử lý request khi số lượng người dùng đồng thời tăng.
- Xác định giới hạn tải hiện tại của hệ thống.
- Theo dõi throughput, response time và technical error rate.
- Quan sát mức sử dụng tài nguyên CPU và RAM.
- Kiểm tra tính toàn vẹn dữ liệu sau mỗi lần chạy thông qua 7 SQL invariants.
- Tạo mốc tham chiếu để so sánh với kết quả sau cải tiến.

## 2. Môi trường kiểm thử

### 2.1. Phần cứng và hệ điều hành

| Thành phần | Giá trị |
|---|---|
| Platform | Kaggle CPU Notebook |
| Operating System | Ubuntu 24.04.5 LTS |
| CPU | 4 vCPU |
| RAM | 31.3 GiB |
| Execution model | Backend, PostgreSQL và k6 chạy trên cùng máy |

### 2.2. Phần mềm

| Thành phần | Phiên bản |
|---|---|
| Java | 21.0.13.1 |
| PostgreSQL | 16.16 |
| k6 | 0.54.0 |
| Spring Boot | 3.5.7 |
| JVM Heap | -Xmx2g |

### 2.3. Phiên bản source code

- Repository: VNU-dangkyhocphan-premium
- Baseline commit: `8ae5d7ea4e0adc9c9bbb4c0a87f64b7b548d9495`

### 2.4. Các sai khác môi trường

Môi trường benchmark có một số khác biệt so với phiên bản mục tiêu:

- Java 21.0.13.1 thay vì Java 21.0.12.
- PostgreSQL 16.16 thay vì PostgreSQL 16.15.
- Backend, PostgreSQL và k6 sử dụng chung tài nguyên của máy Kaggle.

Ngoài ra, các biến cấu hình rate limit được nâng lên trong runtime để tránh giới hạn request theo IP khi toàn bộ VU chạy từ cùng một máy. Vì vậy, kết quả baseline này không đại diện cho việc đánh giá chính sách rate limiting mặc định của ứng dụng.

## 3. Cấu hình benchmark

### 3.1. Dữ liệu kiểm thử

| Loại dữ liệu | Số lượng |
|---|---:|
| Student accounts | 10,000 |
| Admin accounts | 1 |
| Courses | 8 |
| Sections | 12 |
| Registration periods OPEN | 1 |
| Enrollments ban đầu | 0 |

Mỗi Virtual User sử dụng một tài khoản sinh viên riêng biệt. Mỗi VU thực hiện đăng nhập một lần và tái sử dụng JWT trong các request tiếp theo.

### 3.2. Workload

Kịch bản kiểm thử mô phỏng các thao tác chính:

1. Đăng nhập.
2. Lấy thông tin kỳ đăng ký.
3. Tra cứu các lớp học phần còn chỗ.
4. Đăng ký học phần.
5. Hủy đăng ký học phần.

Các phản hồi nghiệp vụ hợp lệ như HTTP 409 và HTTP 422 không được tính là lỗi kỹ thuật.

### 3.3. Load profile

| Tham số | Giá trị |
|---|---|
| Virtual Users | 100, 300, 500, 1,000, 2,000, 5,000, 7,500, 10,000 |
| Repetitions | 3 lần/mức tải |
| Ramp-up | 30 giây |
| Steady state | 60 giây |
| Ramp-down | 30 giây |
| Tổng thời gian mỗi lượt | 120 giây |
| Tổng số lượt | 24 |

## 4. Kết quả benchmark

### 4.1. Tổng hợp kết quả

| VU | Throughput (req/s) | p95 (ms) | p99 (ms) | Technical error rate |
|---:|---:|---:|---:|---:|
| 100 | 148.3 | 11 | 17 | 0% |
| 300 | 443.7 | 15.9 | 34.8 | 0% |
| 500 | 709.5 | 101.3 | 377.8 | 0% |
| 1,000 | 786.4 | 1,150 | 5,084 | 0.0037% |
| 2,000 | 506.8 | 14,448 | 27,271 | 0.0027% |
| 5,000 | 54.9 | 61,984 | 63,460 | 53.31% |
| 7,500 | 67.7 | 61,111 | 62,122 | 53.93% |
| 10,000 | 63.0 | 69,263 | 79,238 | 49.74% |

*Các giá trị trên là số liệu tổng hợp trung bình của ba lần chạy tại mỗi mức tải.*

### 4.2. Phân tích theo mức tải

**100–300 VU**

Hệ thống duy trì độ trễ thấp, throughput tăng theo số lượng người dùng và không ghi nhận lỗi kỹ thuật trong kết quả tổng hợp.

**500 VU**

Throughput tiếp tục tăng. Tuy nhiên, p95 và p99 bắt đầu tăng đáng kể so với mức tải thấp hơn, cho thấy độ trễ đã có dấu hiệu nhạy cảm hơn với tải đồng thời.

**1,000 VU**

Throughput đạt mức cao nhất trong các mức tải đã thử. Tuy nhiên, p99 vượt ngưỡng 5 giây, cho thấy một nhóm request có thời gian phản hồi rất cao.

**2,000 VU**

Throughput giảm trong khi p95 tăng lên hơn 14 giây. Đây là dấu hiệu rõ ràng cho thấy hệ thống bắt đầu mất khả năng duy trì thời gian phản hồi ổn định.

**5,000–10,000 VU**

Hệ thống xuất hiện tỷ lệ lỗi kỹ thuật rất cao, response time tăng lên hàng chục giây và throughput giảm mạnh. Các lượt chạy ở nhóm tải này không đáp ứng được mục tiêu hiệu năng.

## 5. Tài nguyên hệ thống

Trong nhóm tải cao từ 5,000 đến 10,000 VU:

- CPU toàn máy được ghi nhận ở mức khoảng 97–99%.
- CPU tiến trình Java có thời điểm sử dụng khoảng 360% trên môi trường 4 vCPU.
- Xuất hiện nhiều request timeout và lỗi, trong đó login là endpoint đáng chú ý.

Các dấu hiệu này cho thấy tài nguyên xử lý của môi trường benchmark đã tiến gần mức bão hòa.

*Lưu ý: Các số liệu CPU cần được đối chiếu với file system metrics và log của từng lượt chạy khi cần phân tích sâu.*

## 6. Kiểm tra tính toàn vẹn dữ liệu

Sau các lượt benchmark, nhóm thực hiện kiểm tra bằng `docker/verify/invariants.sql`.

Kết quả tổng hợp:

| Hạng mục | Kết quả |
|---|---|
| Invariant 1 | PASS |
| Invariant 2 | PASS |
| Invariant 3 | PASS |
| Invariant 4 | PASS |
| Invariant 5 | PASS |
| Invariant 6 | PASS |
| Invariant 7 | PASS |
| Tổng số | 7/7 PASS |

Các kết quả này cho thấy những điều kiện toàn vẹn dữ liệu được kiểm tra vẫn được duy trì sau benchmark.

## 7. Đánh giá chung

Kết quả baseline cho thấy hệ thống hoạt động tương đối ổn định ở mức tải thấp và trung bình. Tuy nhiên, khi số lượng người dùng đồng thời tăng cao, response time tăng mạnh, throughput suy giảm và tỷ lệ lỗi kỹ thuật tăng đáng kể.

Có thể xác định các vấn đề cần tiếp tục điều tra:

1. Khả năng xử lý CPU của backend khi tải đồng thời cao.
2. Chi phí xử lý xác thực và đăng nhập.
3. Khả năng đáp ứng của PostgreSQL và connection pool.
4. Tình trạng request timeout và hàng đợi xử lý khi hệ thống quá tải.
5. Khả năng mở rộng khi triển khai nhiều backend instance.

Đây là các hướng điều tra tiếp theo, chưa phải kết luận nguyên nhân gốc nếu chưa có profiling và dữ liệu đo chuyên sâu.

## 8. Kết luận

Baseline đã hoàn thành 24/24 lượt benchmark trên 8 mức tải, mỗi mức được lặp lại 3 lần.

Kết quả cho thấy hệ thống chưa đáp ứng được các mục tiêu hiệu năng ở mức tải cao. Tuy nhiên, cả 7 SQL invariants đều PASS trong kết quả tổng hợp.

Các số liệu baseline sẽ được sử dụng làm cơ sở so sánh với từng cải tiến kiến trúc trong Phase 2.