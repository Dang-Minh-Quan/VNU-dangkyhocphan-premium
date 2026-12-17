# Kiến trúc To-Be pha 2 (bản rút gọn, 15/12/2026)

Tài liệu này thay hướng To-Be cũ (load balancer, rate limit trên Redis, tách module) bằng một hướng nhỏ hơn, nhắm vào điểm nghẽn đã đo được ở pha 1. Lý do của từng lựa chọn nằm trong [phase-2-adr.md](phase-2-adr.md); các vấn đề đã biết nằm trong [phase-2-issues.md](phase-2-issues.md); khung báo cáo đo nằm trong [phase-2-report.md](phase-2-report.md).

## 1. Điểm xuất phát

Số liệu lấy từ [load-test-report.md](load-test-report.md), một máy Kaggle 4 vCPU, commit `8ae5d7e`:

| Quan sát | Số đo | Ý nghĩa |
| --- | --- | --- |
| Thông lượng trần | 130–140 req/s từ 200 VU | Thêm VU chỉ làm hàng đợi dài thêm |
| CPU Java ở 1000 VU | trung bình 347 %, đỉnh 385 % trên 400 % | CPU là tài nguyên cạn trước |
| p95 đăng nhập ở 1000 VU | 16 227 ms | Chậm hơn p95 toàn hệ thống (13 418 ms) |
| p95 đăng ký ở 1000 VU (laptop) | 4 603 ms so với đăng nhập 11 575 ms | Đăng ký nhẹ hơn đăng nhập nhiều |
| Kết nối PostgreSQL đỉnh | 21 (pool 20) | Pool chưa phải giới hạn rõ ràng |
| Lỗi 5xx ở 1000 VU | 4 / 13 863 | Hệ thống chậm dần, không từ chối sớm |

Kết luận làm việc: điểm nghẽn là CPU, và phần lớn CPU đi vào bcrypt (cost 10) ở `POST /auth/login`. Kết luận này là suy luận từ số đo; bước N3 đo thời gian một lần băm trên Kaggle để kiểm chứng.

Nhánh `phase2/architecture-loadtest` (commit `17a2000`) đã đổi kịch bản k6 để mỗi VU đăng nhập một lần rồi dùng lại JWT, và sửa cách đếm `error_rate`. Vì vậy mọi số pha 1 ở trên chỉ dùng để biết bậc độ lớn; mốc so sánh của pha 2 phải đo lại trên nhánh này (N3).

## 2. Mục tiêu đo

Không cam kết 10.000 VU với p95 < 3 s trên một máy 4 vCPU dùng chung với PostgreSQL và k6. Ở mức đó, chỉ riêng 10.000 lượt đăng nhập trong 30 giây tăng tải đã cần khoảng 330 lần băm bcrypt mỗi giây, hơn gấp đôi trần thông lượng của mọi loại request cộng lại hiện nay (130–140 req/s). Báo cáo pha 2 nêu:

1. Mức VU cao nhất mà p95 < 3 s và bất biến PASS, trước và sau cải tiến, trên cùng máy.
2. Thông lượng trần trước và sau.
3. Hành vi khi quá tải: hệ thống trả 503 sớm hay để request chờ nhiều giây.
4. Một lần chạy thử 10.000 VU, ghi nhận như quan sát, không dùng để kết luận đạt hay không.

Đề xuất sửa D6 cho phù hợp nằm ở ADR-08.

## 3. Kiến trúc To-Be

Vẫn là một backend Spring Boot và một PostgreSQL, như pha 1. Thay đổi nằm bên trong backend:

```mermaid
flowchart LR
    K6["k6<br/>đăng nhập một lần mỗi VU"] --> SEC

    subgraph APP["Backend Spring Boot (một instance)"]
        direction LR
        SEC["ApiSecurityFilter<br/>JWT, rate limit (giới hạn đọc từ cấu hình)"]
        API["ApiController"]
        subgraph LOGIN["Đăng nhập"]
            BH["N1: Bulkhead bcrypt<br/>Semaphore N lượt<br/>hết chỗ → 503 LOGIN_BUSY + Retry-After"]
            BC["BCrypt cost 10<br/>(giữ nguyên)"]
        end
        subgraph READ["Đọc"]
            RC["N2: Cache trong bộ nhớ<br/>TTL READ_CACHE_TTL (1 s)<br/>/sections theo bộ tham số, /registration"]
        end
        TX["Đăng ký / hủy<br/>giao dịch, khóa account rồi section<br/>(không đổi)"]
    end

    SEC --> API
    API -->|POST /auth/login| BH --> BC
    API -->|GET /sections, /registration| RC
    API -->|POST, DELETE /enrollments| TX
    RC -->|cache trượt| POOL
    TX --> POOL
    BC -.->|đọc account| POOL
    POOL["N2: HikariCP<br/>thử 10 và 20"] --> PG[("PostgreSQL<br/>nguồn dữ liệu có thẩm quyền")]
```

Bản Mermaid riêng: [diagrams/kien-truc-to-be.mmd](diagrams/kien-truc-to-be.mmd).

### 3.1 N1: Bulkhead cho bcrypt (người phụ trách: P1)

- `BulkheadPasswordVerifier` bọc `PasswordVerifier` bằng một `java.util.concurrent.Semaphore`, giới hạn số lượt băm chạy cùng lúc. `AuthService` không đổi, nên tầng domain không đổi.
- Số lượt đọc từ `LOGIN_BCRYPT_CONCURRENCY` (mặc định 0, tức bằng số lõi CPU JVM thấy). Thời gian chờ lấy lượt đọc từ `LOGIN_BCRYPT_MAX_WAIT_MS` (mặc định 0, tức từ chối ngay); nên đo thêm một lượt với 200 ms để so sánh.
- Không có lượt thì trả `503 LOGIN_BUSY`, header `Retry-After` lấy từ `LOGIN_RETRY_AFTER_SECONDS` (mặc định 1). Request không nằm trong hàng đợi của Tomcat nhiều giây nữa.
- Code và test: patch `phase2/0001-login-bulkhead.patch` (nhánh `phase2/login-bulkhead`).
- Cả nhánh băm giả (`dummyHash`, khi mã đăng nhập không tồn tại) cũng đi qua bulkhead, để thời gian phản hồi không lộ mã nào có thật.
- Giữ cost 10. Giảm cost làm mật khẩu kém an toàn và không phải điều đề bài yêu cầu (ADR-02).
- Thứ tự trong một lượt đăng nhập: rate limit theo mã đăng nhập, đọc `account`, lấy lượt bulkhead, băm, trả lượt, kiểm tra đợt, phát JWT.

Tác động mong đợi: đăng ký và đọc không còn bị bcrypt chiếm hết CPU, nên p95 của các endpoint này giảm. Đăng nhập vượt sức sẽ nhận 503 thay vì chờ 16 s. Tỷ lệ 503 đăng nhập phải báo cáo riêng, không gộp vào lỗi chung.

### 3.2 N2: Cache đọc và cỡ pool (người phụ trách: P2)

- `GET /sections`: cache JSON và ETag theo khóa là bộ tham số (`term`, `courseCode`, `q`, `hasSeats`, `cursor`, `limit`). TTL đọc từ `READ_CACHE_TTL` (mặc định `1s`, `0` tắt cache); số khóa tối đa `READ_CACHE_MAX_ENTRIES` (mặc định 10.000). Khi hết hạn chỉ một request chạy truy vấn (single-flight).
- Header `X-Cache: HIT|MISS` để đo tỉ lệ trúng cache.
- Code và test: `phase2/n2-read-cache/n2-read-cache.patch`.
- `GET /registration`: chỉ cache phần `registration` (đợt hiện tại). `serverTime` vẫn lấy mỗi request.
- ETag và 304 giữ nguyên, vì ETag tính từ body đã cache.
- `PUT /admin/sections` và `PUT /admin/registration` xóa cache của instance sau khi commit.
- Không cache `currentPeriod()` dùng trong giao dịch đăng ký hay trong đăng nhập. Quyết định cấp chỗ và kiểm tra giờ mở vẫn đọc từ DB trong giao dịch (ADR-03).
- Pool: đo `DB_POOL_SIZE` = 10 và 20 (patch N2 truyền biến này qua `docker-compose.yml` và notebook) ở cùng các mức VU, giữ giá trị cho p95 tốt hơn. Không đổi thứ tự khóa hay truy vấn.

Tác động mong đợi: số chỗ trống hiển thị có thể cũ tối đa một TTL (1 s), điều API đã ghi rõ ("Chỗ trống chỉ có giá trị tham khảo"). Bớt truy vấn đọc thì bớt CPU cho PostgreSQL, vốn chạy chung máy với backend.

### 3.3 N3: Chuẩn hóa bộ đo (người phụ trách: P3)

- Đo trên nhánh `phase2/architecture-loadtest`, ghi commit của mỗi lần đo.
- Seed 10.000 sinh viên (`STUDENTS = 10000` trong notebook) cho khớp `load/k6/accounts.json`.
- Giới hạn số khóa của `MemoryRateLimiter` (hiện cố định 20.000) đọc từ cấu hình, để lần chạy 10.000 VU từ một IP không bị 429 giả.
- Đo thời gian một lần băm bcrypt cost 10 trên Kaggle (vòng lặp nhỏ trong JUnit hoặc `jshell`) để kiểm chứng giả thuyết điểm nghẽn.
- Mức đo: 100, 500, 1.000, 2.000 VU, mỗi mức 3 lần; 10.000 VU chạy thử 1 lần. Bất biến chạy sau mỗi lần.
- Ghi p50, p95, p99, req/s, tỷ lệ lỗi, tỷ lệ 503 đăng nhập, p95 đăng nhập, p95 đăng ký, CPU Java, CPU toàn máy.

## 4. Những gì không đổi

- API pha 1: không thêm endpoint, không đổi mã trạng thái, trừ `503 LOGIN_BUSY` mới ở `POST /auth/login` (đã thêm vào `API-SPECIFICATION.md` trong patch N1; cần ghi thêm vào `open-decisions.md` như D17 đã làm với các mã lỗi mới).
- Giao dịch đăng ký, thứ tự khóa `account` rồi `section`, idempotency, cập nhật sĩ số có điều kiện.
- Bảy bất biến trong `docker/verify/invariants.sql`.
- TC01–TC14.

## 5. Đề xuất hoãn

Ghi trong báo cáo như hướng tiếp theo, chưa làm ở pha 2. Lý do chi tiết ở ADR-05 đến ADR-07.

| Hướng | Lý do hoãn |
| --- | --- |
| Nhiều backend sau load balancer | Trên cùng 4 vCPU không thêm được CPU; cần sửa `forward-headers-strategy`, `/health` allowlist và rate limit dùng chung trước |
| Rate limit trên Redis | Chỉ cần khi có nhiều instance; thêm một tiến trình tranh CPU trên cùng máy |
| Tách modular monolith / service-based | Không đổi hiệu năng; rủi ro hồi quy cao trong 2 ngày |
| Hàng đợi đăng ký, trả 202 | Đổi API pha 1 (D3, D4) |

## 6. Lịch

| Thời gian | Việc |
| --- | --- |
| Tối 15/12 | N3: seed 10.000 SV, cấu hình rate limiter, đo mốc (baseline) |
| Chiều 16/12 | Đo N1 riêng, N2 riêng (pool 10 và 20) |
| Tối 16/12 | Gộp N1 + N2, đo lại toàn bộ, chạy thử 10.000 VU |
| 17/12 | Điền [phase-2-report.md](phase-2-report.md), cập nhật D6 |
