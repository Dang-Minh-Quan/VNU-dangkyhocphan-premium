# Báo cáo pha 2: cải tiến hiệu năng và hành vi khi quá tải

> Khung báo cáo. Các ô "…" điền sau khi đo. Không sửa số pha 1 vào bảng này; mốc là lần đo lại trên nhánh pha 2.

## 1. Tóm tắt

- Điểm nghẽn: …(xác nhận hoặc bác bỏ giả thuyết bcrypt chiếm CPU, dẫn số đo ở mục 4)
- Cải tiến đã làm: bulkhead cho bcrypt (N1), cache đọc TTL ngắn và chọn cỡ pool (N2), chuẩn hóa bộ đo (N3).
- Mức VU cao nhất giữ p95 < 3 s: trước … VU, sau … VU.
- Thông lượng trần: trước … req/s, sau … req/s.
- Tính đúng dữ liệu: bảy bất biến PASS ở … / … lần chạy.

## 2. Đề bài và mục tiêu

Theo [phase-2-scope.md](phase-2-scope.md). Ngưỡng đạt của một mức VU theo ADR-08 ([phase-2-adr.md](phase-2-adr.md)): p95 < 3 s, p99 < 5 s, lỗi < 1 % (không tính 409, 422 và 503 `LOGIN_BUSY`, báo riêng), bảy bất biến PASS.

## 3. Điều kiện đo

| Trường | Giá trị |
| --- | --- |
| Máy | Kaggle CPU, 4 vCPU, … GB RAM |
| Backend, PostgreSQL, k6 | Chạy chung một máy |
| Java / PostgreSQL / k6 | … / … / … |
| Nhánh | `phase2/architecture-loadtest` |
| Commit mốc | … |
| Commit N1 | … |
| Commit N2 | … |
| Commit gộp | … |
| Số sinh viên seed | 10.000 |
| Kịch bản | `load/k6/full_scenario.js`, mỗi VU đăng nhập một lần |
| Tăng / giữ / giảm tải | 30 s / 60 s / 30 s |
| Giới hạn tốc độ | Nâng gần như vô hạn, số khóa tối đa … |
| `DB_POOL_SIZE` | … |
| `LOGIN_BCRYPT_CONCURRENCY` / `LOGIN_BCRYPT_MAX_WAIT_MS` / `LOGIN_RETRY_AFTER_SECONDS` | … / … / … (lấy từ dòng log `loginBulkhead` khi khởi động) |
| `READ_CACHE_TTL` / `READ_CACHE_MAX_ENTRIES` | … / … |

Mức đo: 100, 500, 1.000, 2.000 VU, mỗi mức 3 lần. 10.000 VU chạy 1 lần. Trước mỗi lần chạy, xóa `enrollment`, `idempotency_record` và đặt `enrolled_count = 0`.

## 4. Kiểm chứng điểm nghẽn

| Chỉ số | Giá trị |
| --- | --- |
| Thời gian một lần băm bcrypt cost 10 trên Kaggle (trung vị của … lần) | … ms |
| Số lần băm tối đa mỗi giây trên 4 vCPU (ước tính từ dòng trên) | … |
| CPU Java ở 1.000 VU (mốc) | … % |
| p95 đăng nhập / p95 đăng ký ở 1.000 VU (mốc) | … / … ms |

Nhận xét: …

## 5. Mốc (trước cải tiến)

Báo trung vị của 3 lần, kèm khoảng min–max trong ngoặc.

| VU | Yêu cầu | req/s | p50 (ms) | p95 (ms) | p99 (ms) | p95 đăng nhập (ms) | p95 đăng ký (ms) | Lỗi (%) | CPU Java (%) | Bất biến | Đạt |
|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|:---:|:---:|
| 100 | … | … | … | … | … | … | … | … | … | … | … |
| 500 | … | … | … | … | … | … | … | … | … | … | … |
| 1.000 | … | … | … | … | … | … | … | … | … | … | … |
| 2.000 | … | … | … | … | … | … | … | … | … | … | … |

## 6. N1: Bulkhead cho bcrypt

Chỉ bật N1, các cấu hình khác giữ như mốc.

| VU | req/s | p95 (ms) | p99 (ms) | p95 đăng nhập thành công (ms) | 503 `LOGIN_BUSY` (%) | p95 đăng ký (ms) | p95 `/sections` (ms) | Lỗi khác (%) | CPU Java (%) | Bất biến |
|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|:---:|
| 100 | … | … | … | … | … | … | … | … | … | … |
| 500 | … | … | … | … | … | … | … | … | … | … |
| 1.000 | … | … | … | … | … | … | … | … | … | … |
| 2.000 | … | … | … | … | … | … | … | … | … | … |

Nhận xét: …

## 7. N2: Cache đọc và cỡ pool

### 7.1 Cache

Chỉ bật cache (`READ_CACHE_TTL=1s`), các cấu hình khác giữ như mốc. Mốc tương ứng là `READ_CACHE_TTL=0`.

| VU | req/s | p95 (ms) | p95 `/sections` (ms) | p95 `/registration` (ms) | Tỉ lệ `X-Cache: HIT` (%) | p95 đăng ký (ms) | Lỗi (%) | Bất biến |
|---:|---:|---:|---:|---:|---:|---:|---:|:---:|
| 100 | … | … | … | … | … | … | … | … |
| 500 | … | … | … | … | … | … | … | … |
| 1.000 | … | … | … | … | … | … | … | … |
| 2.000 | … | … | … | … | … | … | … | … |

### 7.2 Cỡ pool

Đo sau khi đã có N1.

| VU | Pool | req/s | p95 (ms) | p95 đăng ký (ms) | Kết nối đỉnh | Hết thời gian chờ kết nối | Bất biến |
|---:|---:|---:|---:|---:|---:|---:|:---:|
| 500 | 10 | … | … | … | … | … | … |
| 500 | 20 | … | … | … | … | … | … |
| 1.000 | 10 | … | … | … | … | … | … |
| 1.000 | 20 | … | … | … | … | … | … |

Giá trị chọn: … vì …

## 8. Gộp N1 + N2

| VU | Yêu cầu | req/s | p50 (ms) | p95 (ms) | p99 (ms) | p95 đăng nhập thành công (ms) | 503 `LOGIN_BUSY` (%) | p95 đăng ký (ms) | Lỗi khác (%) | CPU Java (%) | Bất biến | Đạt |
|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|:---:|:---:|
| 100 | … | … | … | … | … | … | … | … | … | … | … | … |
| 500 | … | … | … | … | … | … | … | … | … | … | … | … |
| 1.000 | … | … | … | … | … | … | … | … | … | … | … | … |
| 2.000 | … | … | … | … | … | … | … | … | … | … | … | … |

### 8.1 Chạy thử 10.000 VU (một lần)

| Chỉ số | Mốc | Gộp |
| --- | --- | --- |
| Yêu cầu | … | … |
| req/s | … | … |
| p95 / p99 (ms) | … / … | … / … |
| Đăng nhập thành công / 503 | … / … | … / … |
| Lỗi khác (%) | … | … |
| Bất biến | … | … |

Chỉ là quan sát, không dùng để kết luận đạt hay không.

## 9. So sánh trước và sau

| Chỉ số | Mốc | Sau N1 + N2 | Thay đổi | Vượt sai lệch giữa các lần chạy? |
| --- | --- | --- | --- | --- |
| Mức VU cao nhất đạt ngưỡng | … | … | … | … |
| Thông lượng trần (req/s) | … | … | … | … |
| p95 ở 1.000 VU (ms) | … | … | … | … |
| p95 đăng ký ở 1.000 VU (ms) | … | … | … | … |
| p95 đăng nhập thành công ở 1.000 VU (ms) | … | … | … | … |
| Request chờ > 10 s ở 1.000 VU (%) | … | … | … | … |
| Bất biến PASS | … / … | … / … | | |

"Vượt sai lệch" khi khoảng min–max sau không chồng lên khoảng min–max của mốc (ADR-08).

## 10. Tính đúng dữ liệu

| Lần chạy | a | b | c | d | e | f | g | Kết quả |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| … | … | … | … | … | … | … | … | … |

TC01–TC14: …

## 11. Đánh đổi đã chấp nhận

| Cải tiến | Đánh đổi |
| --- | --- |
| Bulkhead bcrypt | Khi quá tải, một phần đăng nhập nhận 503 và phải thử lại |
| Cache đọc | Số chỗ hiển thị cũ tối đa một TTL (… s); đăng ký vẫn quyết định trong giao dịch |
| Cỡ pool … | … |
| Giữ bcrypt cost 10 | Đăng nhập vẫn tốn CPU; không đổi bảo mật để lấy số đo |

## 12. Hạn chế của phép đo

- k6, backend và PostgreSQL chạy chung một máy 4 vCPU, nên k6 lấy bớt CPU của backend.
- Không đo qua mạng (Tailscale); không có độ trễ mạng.
- Giới hạn tốc độ được nâng gần như vô hạn để đo ứng dụng.
- Đường phát lại idempotency chưa được thử dưới tải.
- Mỗi mức chỉ chạy 3 lần; 10.000 VU chạy 1 lần.

## 13. Đề xuất cho giai đoạn sau

Theo ADR-05 đến ADR-07:

1. Tách k6 và PostgreSQL khỏi máy backend, rồi mới đo nhiều instance sau load balancer (cần sửa `forward-headers-strategy`, `/health` allowlist).
2. Rate limit dùng chung (Redis hoặc PostgreSQL) khi có nhiều instance.
3. Tách modular monolith theo ranh giới `auth`, `enrollment`, `idempotency` đã có trong `domain/`.
4. Hàng đợi đăng ký và trả 202 (D3, D4) nếu vẫn cần chịu đột biến lớn hơn.

## Phụ lục

- Gói kết quả mỗi lần chạy: `load/results/…`
- Danh sách vấn đề: [phase-2-issues.md](phase-2-issues.md)
- Kiến trúc: [phase-2-to-be.md](phase-2-to-be.md)
