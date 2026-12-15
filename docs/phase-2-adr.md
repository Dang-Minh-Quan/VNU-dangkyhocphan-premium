# Quyết định kiến trúc pha 2 (ADR)

Mỗi ADR ghi bối cảnh, quyết định, đánh đổi và cách kiểm chứng bằng số đo. Trạng thái "Đề xuất" nghĩa là nhóm chưa chốt; khi chốt thì đổi thành "Đã chốt" kèm ngày. Kiến trúc tổng thể ở [phase-2-to-be.md](phase-2-to-be.md).

| ADR | Nội dung | Trạng thái |
| --- | --- | --- |
| ADR-01 | Bulkhead cho bcrypt ở đăng nhập, trả 503 khi hết lượt | Đề xuất, áp dụng |
| ADR-02 | Giữ bcrypt cost 10 | Đề xuất, áp dụng |
| ADR-03 | Cache đọc TTL ngắn cho `/sections` và `/registration` | Đề xuất, áp dụng |
| ADR-04 | Chọn cỡ pool kết nối bằng số đo (10 hoặc 20) | Đề xuất, áp dụng |
| ADR-05 | Hoãn nhiều instance sau load balancer | Đề xuất, hoãn |
| ADR-06 | Hoãn rate limit trên Redis | Đề xuất, hoãn |
| ADR-07 | Hoãn tách modular monolith / service-based | Đề xuất, hoãn |
| ADR-08 | Sửa ngưỡng D6 thành "mức VU cao nhất giữ p95 < 3 s" | Đề xuất |

---

## ADR-01: Bulkhead cho bcrypt ở đăng nhập

**Bối cảnh.** Ở 1000 VU trên Kaggle, CPU Java trung bình 347 % trên 400 %, p95 đăng nhập 16,2 s, p95 toàn hệ thống 13,4 s. bcrypt cost 10 tốn CPU cố định cho mỗi lần đăng nhập. Khi nhiều lượt băm chạy cùng lúc, chúng tranh CPU với nhau và với các request đăng ký, đọc lớp. Tomcat nhận request vào hàng đợi, nên request chờ nhiều giây rồi mới được xử lý thay vì bị từ chối sớm.

**Quyết định.** `BulkheadPasswordVerifier` bọc `PasswordVerifier` bằng một `Semaphore` có `LOGIN_BCRYPT_CONCURRENCY` lượt (0 = số lõi CPU). Mỗi lượt đăng nhập chờ tối đa `LOGIN_BCRYPT_MAX_WAIT_MS` (mặc định 0, tức từ chối ngay) để lấy lượt; không lấy được thì không chạy bcrypt và trả `503 LOGIN_BUSY` kèm `Retry-After` (`LOGIN_RETRY_AFTER_SECONDS`, mặc định 1). Tài khoản không tồn tại (băm giả) cũng qua bulkhead. `AuthService` không đổi.

**Đánh đổi.**
- Được: CPU còn lại cho đăng ký và đọc; đăng nhập quá tải thất bại nhanh, máy khách thử lại sau 1 s thay vì chờ 16 s.
- Mất: khi quá tải, một phần đăng nhập nhận 503. Mã lỗi `LOGIN_BUSY` đã có trong `API-SPECIFICATION.md` (patch N1); cần ghi thêm vào `open-decisions.md` (như D17).
- Kịch bản k6 hiện nghỉ 1 s rồi thử lại khi đăng nhập thất bại, nên phù hợp với `Retry-After: 1`.

**Kiểm chứng.** So với mốc: p95 của `POST /enrollments` và `GET /sections` giảm; p95 đăng nhập của các lượt thành công giảm; tỷ lệ 503 đăng nhập được báo cáo riêng. Test đơn vị đã có trong patch N1 (`BulkheadPasswordVerifierTest`, `LoginBusyResponseTest`): từ chối khi đầy rồi hồi phục, chờ có giới hạn, trả lượt khi bcrypt ném lỗi, 400 lượt song song không vượt N. So sánh thêm `LOGIN_BCRYPT_MAX_WAIT_MS` = 0 và 200.

**Phương án đã cân nhắc.**
- Thread pool riêng cho đăng nhập: tương đương nhưng phức tạp hơn với Spring MVC đồng bộ.
- Giảm cost bcrypt: xem ADR-02.
- Rate limit đăng nhập chặt hơn: chặn theo người dùng, không chặn theo tải CPU, nên không giải quyết vấn đề.

---

## ADR-02: Giữ bcrypt cost 10

**Bối cảnh.** Giảm cost từ 10 xuống 8 làm mỗi lần băm nhanh khoảng 4 lần, cách dễ nhất để tăng số đo.

**Quyết định.** Giữ cost 10.

**Lý do.** Cost thấp hơn làm mật khẩu dễ bị dò hơn nếu lộ bảng `account`. Đề bài yêu cầu cải tiến thuộc tính chất lượng mà vẫn giữ những gì pha 1 đã đảm bảo; hạ bảo mật để lấy hiệu năng là đánh đổi khó bảo vệ. Ngoài ra, sinh viên chỉ đăng nhập một lần trong 60 phút, nên đăng nhập không phải đường nóng trong hành vi thật.

**Kiểm chứng.** Ghi thời gian một lần băm cost 10 trên Kaggle (N3) vào báo cáo để người đọc thấy chi phí của lựa chọn này.

---

## ADR-03: Cache đọc TTL ngắn

**Bối cảnh.** Mỗi VU gọi `GET /registration` và `GET /sections?hasSeats=true&limit=10` mỗi vòng lặp. Mỗi lần gọi đều truy vấn PostgreSQL, kể cả khi trả 304, vì ETag tính từ body. PostgreSQL chạy chung máy nên mỗi truy vấn cũng lấy CPU của backend.

**Quyết định.**
- Cache kết quả `GET /sections` (JSON và ETag) theo bộ tham số. TTL đọc từ `READ_CACHE_TTL` (kiểu Duration, mặc định `1s`, `0` tắt cache để đo A/B); số khóa tối đa `READ_CACHE_MAX_ENTRIES` (mặc định 10.000, khi đầy thì khóa mới đi thẳng xuống DB).
- Single-flight: khi hết hạn chỉ một request chạy truy vấn, các request cùng khóa chờ kết quả đó. Lỗi không được cache.
- Header `X-Cache: HIT|MISS` để k6 đo tỉ lệ trúng cache.
- Cache phần `registration` của `GET /registration`; `serverTime` vẫn tính mỗi request.
- Hai endpoint quản trị xóa cache sau khi commit.
- Không cache dữ liệu dùng để ra quyết định: giao dịch đăng ký vẫn đọc đợt và sĩ số trong DB; đăng nhập vẫn đọc đợt trong DB.

**Đánh đổi.**
- Được: bớt phần lớn truy vấn đọc khi nhiều VU gọi cùng tham số.
- Mất: số chỗ trống hiển thị có thể cũ tối đa một TTL (mặc định 1 s). Đăng ký và hủy không xóa cache, vì nếu xóa thì khi tải cao tỉ lệ trúng gần bằng 0. Sinh viên có thể thấy lớp "còn chỗ" rồi nhận 422 khi đăng ký. Điều này đã đúng với pha 1 (API ghi "Chỗ trống chỉ có giá trị tham khảo"), cache chỉ làm khoảng cũ dài hơn.
- Khi chạy nhiều instance (ADR-05), mỗi instance có cache riêng; xóa cache khi quản trị sửa chỉ có hiệu lực ở instance nhận request. Với TTL 1 s thì chấp nhận được.

**Kiểm chứng.** So với mốc: p95 `GET /sections` giảm, req/s tăng; bảy bất biến PASS; TC01–TC14 PASS. Test đã có trong patch N2 (`ReadCacheTest`, 3 test mới trong `BackendIntegrationTest`): cache cũ báo còn chỗ nhưng đăng ký vẫn trả `409 SECTION_FULL`; ghi của quản trị xóa cache; `serverTime` luôn mới.

---

## ADR-04: Chọn cỡ pool kết nối bằng số đo

**Bối cảnh.** Pool HikariCP hiện là 20 (`DB_POOL_SIZE`), kết nối PostgreSQL đỉnh đo được là 21. Trên máy 4 vCPU, nhiều kết nối cùng chạy hơn số nhân có thể làm PostgreSQL tốn thời gian chuyển ngữ cảnh và tranh khóa `section` lâu hơn.

**Quyết định.** Đo `DB_POOL_SIZE` = 10 và 20 ở 500 và 1.000 VU, mỗi mức 3 lần, sau khi đã có N1. Chọn giá trị có p95 thấp hơn; nếu hai khoảng số đo chồng nhau thì giữ 20 (không đổi khi không có bằng chứng).

**Đánh đổi.** Pool nhỏ hơn có thể làm request chờ kết nối (`connection-timeout` 5 s) nếu giao dịch dài. Ghi lại số lần hết thời gian chờ kết nối, nếu có.

---

## ADR-05: Hoãn nhiều instance sau load balancer

**Bối cảnh.** Hướng To-Be cũ đề xuất chạy nhiều backend sau load balancer.

**Quyết định.** Không làm ở pha 2. Ghi vào báo cáo như hướng tiếp theo.

**Lý do.**
- Mọi lần đo chạy trên cùng một máy Kaggle 4 vCPU. Thêm instance trên cùng máy không thêm CPU; chỉ thêm JVM tranh CPU và RAM.
- Cần sửa trước: `server.forward-headers-strategy: none` làm mọi request sau load balancer có cùng IP, nên giới hạn theo IP và danh sách IP của `/health` (D19) sai; rate limit trong bộ nhớ không dùng chung giữa các instance (ADR-06).
- Không thể làm và đo xong trong 2 ngày.

**Điều kiện để làm lại.** Có máy backend riêng, tách k6 và PostgreSQL khỏi máy backend.

---

## ADR-06: Hoãn rate limit trên Redis

**Bối cảnh.** `MemoryRateLimiter` lưu cửa sổ đếm trong bộ nhớ của một instance, giới hạn 20.000 khóa.

**Quyết định.** Không chuyển sang Redis ở pha 2. Chỉ cho giới hạn số khóa đọc từ cấu hình (N3).

**Lý do.**
- Với một instance, giới hạn trong bộ nhớ đúng và nhanh hơn một lần gọi mạng tới Redis.
- Redis chạy chung máy sẽ tranh CPU với backend, đúng tài nguyên đang thiếu.
- Lần đo đặt giới hạn rất cao để đo ứng dụng, nên Redis không làm số đo tốt hơn.
- Giới hạn 20.000 khóa chỉ chạm ở đúng 10.000 VU từ một IP (1 khóa IP + 10.000 khóa tài khoản + 10.000 khóa đăng nhập), nên sửa bằng cấu hình là đủ.

**Điều kiện để làm lại.** Khi làm ADR-05.

---

## ADR-07: Hoãn tách modular monolith / service-based

**Bối cảnh.** Bản "Chốt Phase 2" chọn kiến trúc Service-Based / modular monolith.

**Quyết định.** Không tách module ở pha 2. Báo cáo mô tả ranh giới module hiện có (gói `domain/auth`, `domain/enrollment`, `domain/idempotency`, `domain/port`) và hướng tách sau này.

**Lý do.**
- Tách module không giảm CPU của bcrypt hay số truy vấn, nên không cải thiện số đo.
- Đổi cấu trúc gói và wiring trong 2 ngày có rủi ro hồi quy với giao dịch, thứ tự khóa và idempotency, là những thứ pha 2 phải giữ.
- Code đã có tầng `port` tách domain khỏi JDBC, là nền tốt nếu tách sau.

---

## ADR-08: Sửa ngưỡng D6

**Bối cảnh.** D6 trong bản "Chốt Phase 2" đặt 10.000 VU với p95 < 3 s, p99 < 5 s, lỗi < 1 %. Pha 1 đạt p95 < 3 s ở 100 VU trên Kaggle. Đạt 10.000 VU cần tăng gần 100 lần trên cùng phần cứng.

**Quyết định đề xuất.** Ngưỡng đạt của một mức VU: p95 < 3 s, p99 < 5 s, lỗi (không tính 409, 422, và 503 `LOGIN_BUSY` báo riêng) < 1 %, bảy bất biến PASS. Báo cáo nêu mức VU cao nhất đạt ngưỡng, trước và sau cải tiến. 10.000 VU chạy thử một lần, ghi kết quả như quan sát. Khi nhóm chốt, cập nhật D6 trong [open-decisions.md](open-decisions.md).

**Cách so sánh.** Mỗi mức chạy 3 lần, báo trung vị và khoảng min–max. Một cải tiến được coi là có tác dụng khi khoảng min–max sau cải tiến không chồng lên khoảng của mốc.
