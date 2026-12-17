# Danh sách vấn đề pha 2

Cập nhật 15/12/2026, sau khi đo mốc `76d87da`. P1 phụ trách CPU và xác thực, P2 phụ trách DB và giao dịch, P3 phụ trách kiến trúc và thử tải. Cột "Xử lý" trỏ tới bước trong [phase-2-to-be.md](phase-2-to-be.md) hoặc ADR trong [phase-2-adr.md](phase-2-adr.md).

Mức: **Cao** ảnh hưởng trực tiếp số đo hoặc tính đúng; **Vừa** làm sai lệch số đo hoặc chặn một mức VU; **Thấp** chỉ cần ghi nhận.

| ID | Vấn đề | Bằng chứng | Mức | Xử lý | Phụ trách | Trạng thái |
| --- | --- | --- | --- | --- | --- | --- |
| I-01 | bcrypt chiếm CPU, đăng nhập chậm nhất hệ thống | p95 đăng nhập 16,2 s ở 1000 VU; CPU Java 347 % / 400 % (`load-test-report.md` mục 4.2, 5) | Cao | N1, ADR-01 | P1 | Code xong (patch N1), chờ đo |
| I-02 | Quá tải thì chậm dần, không từ chối sớm | p95 tăng từ 137 ms (50 VU) lên 7 775 ms (500 VU), thông lượng đứng ở 130–140 req/s | Cao | N1, ADR-01 | P1 | Mở |
| I-03 | Mỗi lần đọc `/sections`, `/registration` đều truy vấn DB, kể cả khi trả 304 | `ApiController.cached()` tính ETag từ body đã đọc | Vừa | N2, ADR-03 | P2 | Code xong (patch N2), chờ đo |
| I-04 | Cỡ pool 20 chưa được đo so sánh trên 4 vCPU | `application.yml`: `DB_POOL_SIZE:20`; kết nối đỉnh 21 | Vừa | N2, ADR-04 | P2 | Mở |
| I-05 | `MemoryRateLimiter` cố định tối đa 20.000 khóa | 10.000 VU từ một IP cần 20.001 khóa; VU cuối nhận 429 | Vừa | N3, ADR-06 | P3 | Xong ở mốc (`rate_limit_max_keys` = 200.000) |
| I-06 | Notebook chỉ seed 1.000 sinh viên trong khi `accounts.json` có 10.000 | `loadtest_kaggle.ipynb`: `STUDENTS = 1000` | Vừa | N3 | P3 | Xong ở mốc (seed 10.000) |
| I-07 | Số pha 1 đo với kịch bản cũ (đăng nhập mỗi vòng, `error_rate` đếm sai) | Nhánh `phase2/architecture-loadtest` commit `17a2000` đã sửa | Vừa | N3: đo lại mốc trên nhánh mới | P3 | Xong: mốc đo lại ở `76d87da` |
| I-08 | Sai lệch giữa các lần chạy lớn | Ba lần 1000 VU: p95 12 479, 18 668, 13 418 ms | Vừa | Mỗi mức 3 lần, báo trung vị và min–max (ADR-08) | P3 | Mốc: p95 1.000 VU lệch 1.078–1.414 ms giữa 3 lần |
| I-09 | Ngưỡng D6 (10.000 VU, p95 < 3 s) không đạt được trên 4 vCPU dùng chung | Pha 1 đạt p95 < 3 s ở 100 VU | Cao | ADR-08 | Cả nhóm | Chờ chốt |
| I-10 | k6, backend và PostgreSQL chạy chung một máy | `load-test-report.md` mục 2 | Thấp | Ghi trong phần hạn chế của báo cáo | P3 | Ghi nhận |
| I-11 | 4 lỗi 5xx ở 1000 VU chưa rõ nguyên nhân (500 × 1, 503 × 3) | `load-test-report.md` mục 4.1, 9 | Thấp | Nếu còn thời gian: đọc log backend của lần đo mốc mới | P2 | Đã rõ: 17 lỗi 5xx ở mốc 1.000 VU đều là hết thời gian chờ kết nối DB (pool 20, timeout 5 s); thử ở N2 (pool) |
| I-12 | `forward-headers-strategy: none` sai IP khi đứng sau load balancer | `application.yml` | Thấp | Chỉ cần khi làm ADR-05 | P3 | Hoãn |
| I-13 | Đường phát lại idempotency chưa được thử dưới tải | Tỷ lệ phát lại 0 % (`load-test-report.md` mục 4.5) | Thấp | Ngoài phạm vi 2 ngày; ghi trong hạn chế | P2 | Hoãn |
| I-14 | Chưa có thời gian một lần băm bcrypt đo trên Kaggle | Giả thuyết I-01 mới là suy luận | Vừa | N3: đo và ghi vào báo cáo | P1 | Ước tính khoảng 130 ms/lượt từ `login.js` (khoảng 30 lượt/s); chưa đo trực tiếp |
| I-15 | Mã lỗi mới `503 LOGIN_BUSY` chưa có trong `open-decisions.md` | Phát sinh từ ADR-01; patch N1 đã thêm vào `API-SPECIFICATION.md` | Thấp | Ghi vào `open-decisions.md` khi merge N1 | P1 | Mở |
| I-16 | Tomcat chỉ nhận 8.192 kết nối; ở 10.000 VU một phần VU không mở được kết nối (`dial: i/o timeout`) | Lần thử 10.000 VU ở mốc: 85,46 % request lỗi phía k6 | Thấp | Ghi trong hạn chế; không đổi để giữ so sánh công bằng | P3 | Ghi nhận |
| I-17 | Lần chạy chính 1.000 VU ghi CSV mọi request và chạy khi JVM còn nguội, cho p95 3.536 ms so với 1.078–1.414 ms ở các lần quét | `stats.json` và `sweep_runs.csv` của mốc | Vừa | Chỉ so sánh bằng số quét; lần chạy chính dùng cho biểu đồ | P3 | Ghi nhận |
| I-18 | k6 sinh hơn 100.000 chuỗi metric vì URL hủy chứa id | Cảnh báo trong `sweep_*_k6.txt` | Thấp | Giữ nguyên cho mọi lần đo; nếu sửa thì đo lại mốc | P3 | Ghi nhận |
