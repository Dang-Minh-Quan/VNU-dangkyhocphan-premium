# Phase 2 · Đánh giá tầng dữ liệu trên nhánh dang

## Kết quả thực nghiệm

Mốc trước là 11bbb13. Bản sau dùng UPDATE RETURNING trong IdempotencyRepositoryImpl và truyền DB_POOL_SIZE vào api qua Compose. Thí nghiệm đặt DB_POOL_SIZE trực tiếp cho cả hai JVM. Cùng pool thì chỉ khác mã xử lý SQL. Thời gian tính bằng mili giây. Mỗi ô là trung vị của ba vòng sau khởi động, không phải phân vị gộp.

| PostgreSQL | Bản | Pool | Chu kỳ/s | p50 đăng ký | p95 đăng ký | p99 đăng ký |
|---|---|---:|---:|---:|---:|---:|
|16.6|Gốc|20|369,94|10,050|25,697|30,767|
|16.6|SQL mới|20|347,24|10,860|26,644|33,515|
|16.6|Gốc|4|442,64|9,225|14,252|18,458|
|16.6|SQL mới|4|452,78|8,948|13,292|15,308|
|18.6|Gốc|20|445,68|7,981|21,244|28,503|
|18.6|SQL mới|20|448,53|9,048|21,998|25,867|
|18.6|SQL mới|4|424,07|9,440|13,735|16,375|

Trên PG16, gộp SQL giảm một lượt JDBC khi hoàn tất yêu cầu mới. Ở pool 20, thông lượng trung vị giảm 6,1% và p95 tăng 3,7%. Ở pool 4, thông lượng tăng 2,3% và p95 giảm 6,7% so với bản gốc cùng pool. Các dải số đo chồng lấn. Chưa đủ bằng chứng để kết luận SQL mới tăng tốc toàn hệ thống.

So sánh bản gốc pool 20 với SQL mới pool 4 trên PG16 cho mức tăng 22,4% chu kỳ/s và giảm 48,3% p95. Bản gốc pool 4 cũng cải thiện rõ nên kích thước pool giải thích phần lớn chênh lệch quan sát được. Pool nhỏ giới hạn số giao dịch đồng thời chờ cùng một hàng. Cần đo thêm thời gian chờ khóa và chờ mượn kết nối để xác minh nguyên nhân. Giữ mặc định 20 cho đến khi thử tải hỗn hợp. Trên PG18 thông lượng trung vị giảm khi đổi pool 20 xuống 4 ở bản SQL mới.

## Phương pháp và phạm vi

- Windows, Java 17, Spring Boot 3.5.7, PostgreSQL riêng trên loopback. Dùng Eclipse Compiler và JUnit Console vì javac gặp AccessDeniedException và pg_ctl nhúng gặp lỗi tạo token Windows. Chỉ trong bản sao chạy thử, thay phần tạo EmbeddedPostgres bằng nguồn JDBC đến database thử mới và cấp role api_test trong cluster riêng. Các assertion của bộ test được giữ nguyên.
- EnrollmentBenchmark gọi RegistrationService trực tiếp. Mỗi cấu hình có một JVM, một vòng nóng máy rồi ba vòng nối tiếp, cùng 8 luồng, 8 tài khoản, một lớp còn 30 chỗ, mỗi luồng 30 chu kỳ đăng ký rồi hủy. Mỗi yêu cầu dùng key mới. Lịch sử idempotency tăng dần trong từng JVM. Độ trễ đo riêng lệnh đăng ký. Thông lượng tính cả đăng ký và hủy. Vòng 0 được lưu trong CSV để đối chiếu.
- Mỗi vòng xác nhận 240 đăng ký mới, hủy xong còn 0 enrollment, đồng thời chạy toàn bộ 7 truy vấn docker/verify/invariants.sql. Cả 28 vòng kể cả khởi động đều đạt 7/7. Kiểm thử riêng tranh chỗ cuối nằm trong BackendIntegrationTest.
- Phép đo không đi qua HTTP, JWT, bcrypt hoặc mạng Tailscale. Kết quả ở đây chỉ dùng cho tầng dịch vụ và PostgreSQL. Mục tiêu D6 cần kịch bản k6 của nhóm trên Kaggle, dữ liệu và tài khoản đủ tải, đo CPU/RAM và thống nhất cách tính error_rate trước cả hai mốc.

## Index

Chạy docker/verify/phase2_index_ab.sql bằng psql. Các bảng tạm sao chép cấu trúc và index hiện có, tạo 1.000 môn, 5.000 lớp, lọc theo một mã môn và sắp theo ID, trả 5 dòng. Trên PG16, trung vị 3 lượt EXPLAIN ANALYZE giảm từ 0,082 xuống 0,043 ms với index (course_code,id), chi phí lưu trữ 176 kB. Mức giảm tuyệt đối 0,039 ms. PG18 chọn index gốc cả hai lần. Script rollback sau đo. Chưa triển khai index vào bảng thật do chưa đo chi phí ghi và tần suất tra mã môn.

## Tái lập và kiểm tra

Trong Maven chọn test cho bộ hồi quy. Chạy riêng EnrollmentBenchmark.hotSection từ nút Run bên cạnh phương thức trong IntelliJ với DB_POOL_SIZE lần lượt 20 và 4. Trên bản cũ dùng cùng file benchmark. Với Maven, chọn mục tiêu test và truyền -Dtest=EnrollmentBenchmark#hotSection. Dùng Java 17 và thiết lập múi giờ UTC nếu cần. Bản trong repo dùng PostgreSQL nhúng theo cấu hình kiểm thử gốc. Để khớp phiên bản trong bảng cần cùng PostgreSQL 16.6 hoặc 18.6 và cơ chế cấp database riêng như trên. Không trỏ fixture test vào dữ liệu phát triển vì seed test làm trống bảng.

Trong lúc k6 chạy, lấy mẫu docker/verify/phase2_metrics.sql định kỳ bằng kết nối quản trị vào đúng database benchmark. Các bộ đếm xact_commit, xact_rollback, blks_hit, blks_read và deadlocks tính theo chênh lệch cuối trừ đầu, kiểm tra stats_reset. waiting_lock là số session đang chờ khóa tại từng thời điểm. Dùng kết quả này cùng CPU/RAM và chỉ số Hikari để chọn pool khi triển khai.

## Kết quả hồi quy

Cả hai bản qua 30/30 ca trên từng phiên bản PostgreSQL 16.6 và 18.6, tổng cộng 120 lượt chạy thành công, 0 bỏ qua. File suite16-before và suite16-after là log PostgreSQL 16.6. File before-3 và after-3 là log PostgreSQL 18.6. Lỗi synthetic failure là tình huống được chủ động tạo trong ca kiểm tra rollback.
