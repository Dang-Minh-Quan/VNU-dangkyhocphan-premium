# PHÂN TÍCH KIẾN TRÚC HỆ THỐNG ĐĂNG KÝ HỌC PHẦN
## Phase 2 – VNU Course Registration System

## 1. Giới thiệu

Ở Phase 1, hệ thống đăng ký học phần được xây dựng với các chức năng cơ bản như đăng nhập, tra cứu lớp học phần, đăng ký và hủy đăng ký. Hệ thống sử dụng Spring Boot kết hợp PostgreSQL để xử lý nghiệp vụ và lưu trữ dữ liệu.

Trong Phase 2, nhóm tập trung xem xét khả năng đáp ứng của hệ thống khi số lượng người dùng đồng thời tăng lên đáng kể. Để thực hiện mục tiêu này, nhóm tiến hành phân tích kiến trúc hiện tại, xác định những thành phần có khả năng ảnh hưởng đến hiệu năng và lựa chọn các phương án cải tiến phù hợp.

Tài liệu này trình bày các nội dung chính:

- Phân tích kiến trúc hiện tại (As-Is) của hệ thống ở Phase 1.
- Mô tả cấu trúc dữ liệu và các cơ chế bảo đảm tính đúng đắn.
- Trình bày kiến trúc và những cải tiến đã triển khai trong Phase 2.
- Xác định phương pháp kiểm chứng hiệu quả cải tiến.
- Đề xuất những hướng phát triển tiếp theo chưa nằm trong phạm vi triển khai hiện tại.

Các nội dung về kiến trúc đã triển khai và định hướng tương lai được phân biệt rõ ràng, tránh nhầm lẫn giữa trạng thái hiện tại của hệ thống và những phương án mới chỉ dừng ở mức đề xuất.

## 2. Công nghệ và cấu trúc hệ thống

### 2.1. Công nghệ sử dụng

Hệ thống hiện tại được xây dựng trên Java 17 và Spring Boot 3.5.7. Backend sử dụng Spring MVC để cung cấp REST API, Spring Security và JWT để xác thực người dùng.

PostgreSQL 16 được sử dụng làm hệ quản trị cơ sở dữ liệu. Việc truy cập dữ liệu được thực hiện thông qua Spring JDBC.

Các công nghệ chính:

| Thành phần | Công nghệ |
|---|---|
| Ngôn ngữ | Java 17 |
| Backend | Spring Boot 3.5.7 |
| API | Spring MVC / REST |
| Database | PostgreSQL 16 |
| Truy cập dữ liệu | Spring JDBC |
| Xác thực | Spring Security, JWT |
| Build | Maven |
| Đóng gói và chạy local | Docker Compose |
| Kiểm thử tải | k6 |

### 2.2. Cấu trúc source code

Ở Phase 1, source code được tổ chức thành các package chính: `api`, `domain`, `data`, `auth` và `config`.

| Package | Chức năng |
|---|---|
| `api` | Tiếp nhận request, kiểm tra đầu vào và trả response |
| `domain` | Xử lý nghiệp vụ và quản lý các domain model |
| `domain/port` | Khai báo interface giao tiếp với repository và gateway |
| `data` | Cài đặt repository và thao tác với PostgreSQL bằng JDBC |
| `auth` | Cung cấp chức năng tạo và xử lý JWT |
| `config` | Cấu hình Spring Security, CORS và các thành phần backend |

Trong cấu trúc này, `domain/port` định nghĩa các interface mà tầng nghiệp vụ sử dụng để giao tiếp với dữ liệu và những thành phần bên ngoài. Các implementation tương ứng được đặt trong package `data` hoặc những thành phần phù hợp.

Cách tổ chức này giúp tầng nghiệp vụ không phụ thuộc trực tiếp vào implementation của repository, đồng thời tạo điều kiện thuận lợi cho việc thay đổi hoặc mở rộng các thành phần bên ngoài.

## 3. Phân tích kiến trúc hiện tại (As-Is)

### 3.1. Cấu trúc tổng thể

Có thể khái quát kiến trúc Phase 1 như sau:

```mermaid
flowchart TD
    A[Client] --> B[API Layer]
    B --> C[Domain Layer]
    C --> D[Domain Ports]
    D --> E[Data Layer]
    E --> F[(PostgreSQL)]
    C --> G[JWT Token Gateway]
    H[Configuration] -.-> B
    H -.-> C
```

Request từ client đi vào API Layer trước khi được chuyển đến các service trong Domain Layer. Khi cần truy cập dữ liệu, service sử dụng những interface được khai báo trong `domain/port`. Các implementation tương ứng nằm trong package `data` và thực hiện truy vấn PostgreSQL.

Nhìn chung, kiến trúc có sự phân chia tương đối rõ ràng giữa các tầng tiếp nhận request, xử lý nghiệp vụ và truy cập dữ liệu.

### 3.2. Các luồng xử lý chính

Để hiểu rõ hơn cách các thành phần phối hợp, nhóm xem xét bốn luồng nghiệp vụ thường xuyên được sử dụng: đăng nhập, tra cứu lớp học phần, đăng ký và hủy đăng ký.

#### 3.2.1. Luồng đăng nhập

Khi người dùng gửi thông tin đăng nhập, request được tiếp nhận tại `ApiController`. Sau đó, phần xác thực được chuyển đến `AuthService`.

Service làm việc với repository để lấy thông tin tài khoản, kiểm tra mật khẩu và sử dụng `TokenGateway` để tạo JWT khi xác thực thành công.

```mermaid
sequenceDiagram
    participant C as Client
    participant API as ApiController
    participant S as AuthService
    participant R as AccountRepository
    participant P as PasswordVerifier
    participant T as TokenGateway

    C->>API: Gửi thông tin đăng nhập
    API->>S: Xử lý xác thực
    S->>R: Tìm tài khoản
    R-->>S: Thông tin tài khoản
    S->>P: Kiểm tra mật khẩu
    P-->>S: Kết quả xác thực
    S->>T: Tạo JWT
    T-->>S: Token
    S-->>API: Kết quả đăng nhập
    API-->>C: Trả response
```

Trong quá trình phân tích, có thể ghi nhận một số điểm đáng chú ý:

- Hệ thống sử dụng `dummyHash` trong trường hợp không tìm thấy tài khoản nhằm hạn chế sự khác biệt giữa các nhánh xử lý xác thực.
- Việc đăng nhập có kiểm tra điều kiện thời gian theo vai trò.
- Login sử dụng `MemoryRateLimiter` để giới hạn request.
- Trạng thái giới hạn được lưu trong bộ nhớ của từng backend process, chưa được chia sẻ giữa nhiều instance.

#### 3.2.2. Luồng tra cứu lớp học phần

Chức năng tra cứu được cung cấp thông qua endpoint:

`GET /api/v1/sections`

Người dùng có thể tìm kiếm theo học kỳ, mã học phần, từ khóa hoặc lọc các lớp còn chỗ. Kết quả được phân trang bằng cursor, trong đó `section.id` được sử dụng làm vị trí phân trang.

Các tham số được hỗ trợ:

| Tham số | Ý nghĩa |
|---|---|
| `term` | Học kỳ cần tra cứu |
| `courseCode` | Mã học phần |
| `q` | Từ khóa tìm kiếm |
| `hasSeats` | Lọc lớp còn chỗ |
| `cursor` | Vị trí bắt đầu phân trang |
| `limit` | Số lượng kết quả, mặc định 20 và tối đa 100 |

Luồng xử lý:

```mermaid
sequenceDiagram
    participant C as Client
    participant API as ApiController
    participant S as SectionService
    participant R as SectionRepository
    participant DB as PostgreSQL

    C->>API: GET /api/v1/sections
    API->>API: Kiểm tra query parameters
    API->>S: sections(...)
    S->>R: Truy vấn danh sách lớp
    R->>DB: Execute SELECT
    DB-->>R: Kết quả truy vấn
    R-->>S: Danh sách lớp
    S->>S: Tạo kết quả phân trang
    S-->>API: Response body
    API->>API: Tính và kiểm tra ETag
    API-->>C: HTTP 200 hoặc 304
```

Truy vấn được thực hiện trực tiếp trên PostgreSQL. Repository hỗ trợ lọc dữ liệu và lấy thêm một bản ghi so với `limit` yêu cầu để xác định xem còn trang tiếp theo hay không.

Một điểm cần lưu ý là chức năng tìm kiếm từ khóa hiện sử dụng `ILIKE` với wildcard trên tên học phần, mã học phần và giảng viên. Hiệu quả của cách tìm kiếm này khi dữ liệu tăng lên cần được đánh giá thêm bằng query plan và benchmark.

Ngoài ra, API có sử dụng ETag để hỗ trợ phản hồi `304 Not Modified`. Tuy nhiên, ETag được tạo sau khi service đã truy vấn và dựng dữ liệu response. Vì vậy, cơ chế này hiện chủ yếu giúp giảm dữ liệu truyền qua mạng, chưa loại bỏ được truy vấn xuống database.

#### 3.2.3. Luồng đăng ký học phần

Đây là luồng nghiệp vụ quan trọng nhất của hệ thống vì liên quan trực tiếp đến số lượng chỗ còn lại của lớp học phần và tính nhất quán dữ liệu.

Khi nhận được request, API chuyển yêu cầu đến phần xử lý đăng ký. Hệ thống sử dụng `IdempotencyService` để hỗ trợ xử lý các request được gửi lại. Các thao tác thay đổi dữ liệu được thực hiện trong transaction.

Luồng xử lý tổng quát:

```mermaid
sequenceDiagram
    participant C as Client
    participant API as ApiController
    participant S as EnrollmentService
    participant I as IdempotencyService
    participant DB as PostgreSQL

    C->>API: Gửi yêu cầu đăng ký
    API->>S: Xử lý đăng ký
    S->>I: Kiểm tra Idempotency-Key
    S->>DB: Bắt đầu transaction
    S->>DB: Lock account
    S->>DB: Lock sections theo ID tăng dần
    S->>DB: Kiểm tra điều kiện đăng ký
    S->>DB: Cập nhật enrolled_count
    S->>DB: Insert enrollment
    S->>I: Lưu kết quả request
    S->>DB: Commit transaction
    S-->>API: Kết quả đăng ký
    API-->>C: Trả response
```

Trong quá trình xử lý, hệ thống cần bảo đảm một số nguyên tắc:

- Khóa account trước, sau đó khóa các section theo thứ tự ID tăng dần.
- Các thao tác liên quan đến đăng ký được thực hiện trong transaction.
- Sử dụng idempotency để xử lý request gửi lại.
- Kiểm tra điều kiện nghiệp vụ trước khi ghi nhận đăng ký.
- PostgreSQL là nguồn dữ liệu quyết định cuối cùng về trạng thái đăng ký.

Các điều kiện nghiệp vụ cần được bảo đảm gồm: không đăng ký trùng lớp, không đăng ký hai lớp cùng học phần trong một kỳ, không trùng ca học và không vượt quá giới hạn tín chỉ.

Đặc biệt, dữ liệu cache không được sử dụng để quyết định một lượt đăng ký có thành công hay không. Việc xác nhận chỗ trống và ghi nhận đăng ký phải dựa trên dữ liệu được xử lý trong transaction tại PostgreSQL.

#### 3.2.4. Luồng hủy đăng ký học phần

Tương tự chức năng đăng ký, hủy đăng ký cũng cần được thực hiện trong transaction để tránh tình trạng dữ liệu enrollment và số lượng sinh viên của lớp không đồng nhất.

Luồng xử lý khái quát:

```mermaid
sequenceDiagram
    participant C as Client
    participant API as ApiController
    participant S as EnrollmentService
    participant DB as PostgreSQL

    C->>API: Gửi yêu cầu hủy đăng ký
    API->>S: cancel(...)
    S->>DB: Bắt đầu transaction
    S->>DB: Lock account
    S->>DB: Kiểm tra đợt đăng ký
    S->>DB: Tìm và khóa enrollment
    S->>DB: Kiểm tra kỳ học
    S->>DB: Khóa section
    S->>DB: Xóa enrollment
    S->>DB: Giảm enrolled_count
    S->>DB: Commit transaction
    S-->>API: Kết quả hủy
    API-->>C: Trả response
```

Điểm quan trọng của luồng này là việc xóa enrollment và giảm `enrolled_count` phải được thực hiện nhất quán. Nếu một bước xảy ra lỗi, transaction cần rollback để tránh dữ liệu bị thay đổi một phần.

### 3.3. Những vấn đề ghi nhận từ kiến trúc hiện tại

Sau khi xem xét các luồng xử lý và cách hệ thống truy cập dữ liệu, có thể xác định một số điểm cần tiếp tục kiểm tra khi chuyển sang giai đoạn thử tải.

**Thứ nhất, cơ chế ETag chưa giảm được số lần truy vấn database.**

Request vẫn phải đi qua service và truy vấn dữ liệu trước khi kiểm tra ETag. Khi có nhiều người dùng liên tục tra cứu lớp học phần, PostgreSQL vẫn phải xử lý các truy vấn tương ứng.

**Thứ hai, rate limiter hiện tại chưa phù hợp với mô hình nhiều backend instance.**

`MemoryRateLimiter` lưu trạng thái trong bộ nhớ của từng process. Nếu hệ thống được triển khai thành nhiều instance, mỗi instance sẽ có bộ đếm riêng. Vì vậy, giới hạn request có thể không còn được áp dụng thống nhất trên toàn hệ thống.

**Thứ ba, khả năng mở rộng theo chiều ngang chưa được kiểm chứng.**

Cấu hình local hiện tại mới xác nhận được việc chạy backend và database. Chưa có kết quả benchmark đủ cơ sở để kết luận việc tăng số lượng backend instance sẽ cải thiện throughput đến mức nào.

**Thứ tư, một số truy vấn có thể trở nên tốn kém khi dữ liệu tăng.**

Đáng chú ý là truy vấn tìm kiếm từ khóa sử dụng `ILIKE` với wildcard. Cần kiểm tra query plan và số liệu thực tế trước khi quyết định bổ sung index hoặc thay đổi cách tìm kiếm.

**Cuối cùng, các thao tác đăng ký và hủy có sử dụng locking.**

Đây là cơ chế cần thiết để bảo vệ tính đúng đắn dữ liệu, nhưng khi nhiều request cùng thao tác trên một lớp học phần, có thể xuất hiện tình trạng chờ khóa. Mức độ ảnh hưởng cần được xác định bằng benchmark và các chỉ số từ PostgreSQL.

Những nhận xét trên mới là các vấn đề cần kiểm chứng. Chưa thể khẳng định tất cả đều là bottleneck thực tế khi chưa có kết quả thử tải chuẩn hóa.

## 4. Database và các điều kiện bảo đảm tính đúng đắn

### 4.1. Cấu trúc dữ liệu

Hệ thống hiện sử dụng sáu bảng dữ liệu chính:

| Bảng | Vai trò |
|---|---|
| `account` | Lưu thông tin tài khoản |
| `course` | Lưu danh mục học phần |
| `registration_period` | Quản lý đợt đăng ký |
| `section` | Lưu các lớp học phần |
| `enrollment` | Lưu thông tin đăng ký |
| `idempotency_record` | Lưu trạng thái và kết quả request chống gửi trùng |

Bên cạnh transaction và locking, database còn sử dụng primary key, unique constraint và index để hỗ trợ truy vấn cũng như hạn chế dữ liệu không hợp lệ.

### 4.2. Các ràng buộc và chỉ mục đáng chú ý

Một số ràng buộc và chỉ mục quan trọng:

- Enrollment có unique constraint theo sinh viên và lớp học phần.
- Có index trên `section(term, course_code)`.
- Có index trên `enrollment(section_id)`.
- Idempotency key được ràng buộc theo sinh viên.
- Registration period sử dụng partial unique index để bảo đảm tối đa một đợt đăng ký ở trạng thái `OPEN`.

Các cơ chế này hỗ trợ bảo vệ tính nhất quán dữ liệu ở tầng database, hạn chế phụ thuộc hoàn toàn vào việc kiểm tra ở tầng ứng dụng.

### 4.3. Các bất biến dữ liệu

Hệ thống có file `docker/verify/invariants.sql` để kiểm tra bảy bất biến dữ liệu.

| STT | Điều kiện cần bảo đảm |
|---|---|
| 1 | `enrolled_count` bằng số enrollment có trạng thái `ENROLLED` |
| 2 | Sĩ số nằm trong khoảng từ 0 đến `capacity` |
| 3 | Sinh viên không đăng ký hai lớp cùng học phần trong một kỳ |
| 4 | Sinh viên không đăng ký hai lớp có ca học trùng nhau |
| 5 | Tổng tín chỉ không vượt `credit_limit` |
| 6 | Không có idempotency record `PROCESSING` đã hết hạn bị bỏ sót |
| 7 | Không có nhiều hơn một registration period `OPEN` |

Các điều kiện này không chỉ cần đúng ở trạng thái bình thường mà còn phải được giữ nguyên sau khi hệ thống xử lý lượng lớn request đồng thời.

Vì vậy, việc thực thi `invariants.sql` là bước quan trọng sau mỗi lần benchmark để xác nhận các cải tiến hiệu năng không làm ảnh hưởng đến tính đúng đắn của dữ liệu.

## 5. Mục tiêu và phạm vi cải tiến Phase 2

Từ kết quả phân tích kiến trúc Phase 1, nhóm tập trung cải thiện khả năng xử lý tải mà không làm thay đổi các nguyên tắc nghiệp vụ cốt lõi.

Thay vì tách hệ thống thành nhiều microservice độc lập, nhóm lựa chọn hướng tổ chức theo Modular Monolith. Các chức năng nghiệp vụ được phân chia thành những module có trách nhiệm rõ ràng nhưng vẫn nằm trong cùng một ứng dụng Spring Boot.

Trong phạm vi Phase 2, nhóm tập trung vào ba hướng cải tiến chính:

1. Tổ chức lại ứng dụng theo các module nghiệp vụ.
2. Sử dụng Bulkhead để cô lập tài nguyên cho luồng đăng nhập.
3. Sử dụng Read Cache cho các luồng đọc phù hợp và điều chỉnh Connection Pool bằng HikariCP.

Các cải tiến này hướng đến việc kiểm soát tài nguyên, giảm truy cập dữ liệu lặp lại và cải thiện khả năng xử lý request khi tải tăng.

## 6. Kiến trúc sau cải tiến (Phase 2)

### 6.1. Tổ chức module

Hệ thống được tổ chức thành ba module nghiệp vụ chính:

| Module | Trách nhiệm |
|---|---|
| Auth | Đăng nhập, xác thực và quản lý danh tính |
| Catalog | Tra cứu học phần và lớp học phần |
| Registration | Đăng ký, hủy đăng ký và kiểm tra điều kiện nghiệp vụ |

Cách tổ chức này giúp phân tách trách nhiệm theo nghiệp vụ, giảm sự phụ thuộc giữa các thành phần và tạo điều kiện thuận lợi cho việc bảo trì, mở rộng hệ thống.

Việc chia module không đồng nghĩa với việc mỗi module là một microservice hoặc được triển khai thành một tiến trình riêng. Các module vẫn cùng nằm trong một ứng dụng Spring Boot theo mô hình Modular Monolith.

### 6.2. Các cải tiến được triển khai

#### 6.2.1. Bulkhead cho luồng đăng nhập

Quá trình xác thực mật khẩu có sử dụng BCrypt, là thao tác tiêu tốn CPU. Khi có nhiều yêu cầu đăng nhập đồng thời, các tác vụ này có thể chiếm dụng tài nguyên và ảnh hưởng đến những luồng xử lý khác.

Bulkhead được sử dụng để giới hạn tài nguyên đồng thời dành cho luồng đăng nhập. Qua đó, hệ thống có thể cô lập một phần áp lực xử lý và giảm nguy cơ luồng đăng nhập chiếm dụng quá nhiều tài nguyên của ứng dụng.

Bulkhead không làm cho hệ thống có năng lực vô hạn và cũng không thay thế cơ chế bảo vệ ở các tầng khác. Khi vượt giới hạn, request có thể phải chờ hoặc nhận phản hồi từ chối theo chính sách được cấu hình.

#### 6.2.2. Read Cache cho các luồng đọc phù hợp

Read Cache được sử dụng để giảm số lần truy cập PostgreSQL đối với dữ liệu đọc có thể tái sử dụng.

Mục tiêu là giảm tải truy vấn lặp lại và cải thiện thời gian phản hồi cho các chức năng tra cứu.

Cache không được sử dụng làm nguồn dữ liệu quyết định cho nghiệp vụ đăng ký học phần. Việc kiểm tra điều kiện, xác nhận chỗ trống và ghi nhận đăng ký vẫn phải dựa trên dữ liệu được xử lý trong transaction tại PostgreSQL.

#### 6.2.3. Điều chỉnh Connection Pool bằng HikariCP

HikariCP quản lý tập kết nối từ ứng dụng đến PostgreSQL. Việc điều chỉnh cấu hình pool nhằm kiểm soát số lượng kết nối đồng thời, hạn chế tình trạng ứng dụng tạo quá nhiều kết nối hoặc phải chờ kết nối trong điều kiện tải cao.

Cấu hình connection pool cần được đánh giá cùng với năng lực của PostgreSQL và điều kiện môi trường benchmark.

Tăng số lượng kết nối không mặc nhiên làm throughput tăng, vì database vẫn có giới hạn tài nguyên và khả năng xử lý riêng.

### 6.3. Sơ đồ kiến trúc Phase 2

```mermaid
flowchart TD
    A[Clients / k6] --> B[Spring Boot Application - Modular Monolith]

    B --> C[Auth Module]
    B --> D[Catalog Module]
    B --> E[Registration Module]

    C --> F[Login Bulkhead]
    D --> G[Read Cache]

    C --> H[HikariCP Connection Pool]
    D --> H
    E --> H

    H --> I[(PostgreSQL)]
```

Sơ đồ thể hiện các thành phần chính trong phạm vi cải tiến Phase 2.

Đây là mô hình triển khai ở mức logic: các module cùng nằm trong một ứng dụng Spring Boot, không phải các backend instance độc lập.

HikariCP quản lý kết nối đến PostgreSQL. Read Cache chỉ hỗ trợ các luồng đọc phù hợp, không thay thế transaction, locking hoặc dữ liệu chuẩn của nghiệp vụ đăng ký.

### 6.4. Nguyên tắc bảo đảm tính đúng đắn

Các cải tiến hiệu năng không được làm thay đổi nguyên tắc bảo đảm dữ liệu của hệ thống:

- Các thao tác đăng ký và hủy đăng ký tiếp tục được thực hiện trong transaction.
- Thứ tự locking được duy trì để hạn chế xung đột và nguy cơ deadlock.
- Idempotency tiếp tục được sử dụng để xử lý request gửi lại.
- PostgreSQL là nguồn dữ liệu quyết định cuối cùng đối với trạng thái đăng ký và sĩ số lớp.
- Cache không được dùng để quyết định một lượt đăng ký có thành công hay không.

Như vậy, mục tiêu của Phase 2 không chỉ là tăng khả năng xử lý request mà còn phải duy trì các điều kiện bảo đảm tính nhất quán dữ liệu đã xây dựng ở Phase 1.

## 7. Kiểm chứng hiệu năng và định hướng phát triển tiếp theo

### 7.1. Phương pháp kiểm chứng

Để đánh giá hiệu quả của các phương án cải tiến, nhóm sử dụng kết quả Phase 1 làm baseline và so sánh với kết quả sau khi triển khai Phase 2.

Các thử nghiệm cần được thực hiện trong điều kiện môi trường, dữ liệu và cấu hình tương đương nhằm hạn chế sai lệch khi so sánh.

Những chỉ số đánh giá chính bao gồm:

| Chỉ số | Ý nghĩa |
|---|---|
| Throughput | Số lượng request được xử lý trong một giây |
| p95 Latency | Thời gian phản hồi của 95% request |
| p99 Latency | Thời gian phản hồi của 99% request |
| Error Rate | Tỷ lệ request gặp lỗi |
| CPU Usage | Mức sử dụng CPU |
| RAM Usage | Mức sử dụng bộ nhớ |

Các nhóm kịch bản kiểm thử:

| Kịch bản | Mục tiêu |
|---|---|
| Login Stress Test | Đánh giá khả năng xử lý đồng thời của chức năng đăng nhập |
| Read Stress Test | Đánh giá hiệu quả xử lý các request tra cứu |
| Registration Stress Test | Kiểm tra khả năng xử lý đăng ký đồng thời |
| Idempotency Test | Kiểm tra khả năng chống xử lý trùng request |
| Mixed Workload | Đánh giá hệ thống khi nhiều nhóm chức năng hoạt động đồng thời |

Ngoài các chỉ số hiệu năng, nhóm cần kiểm tra lại tính đúng đắn của dữ liệu sau mỗi lần thử tải.

Cụ thể:

- Chạy bộ kiểm thử TC01–TC14 để đánh giá các chức năng nghiệp vụ.
- Thực thi `docker/verify/invariants.sql` để kiểm tra bảy bất biến dữ liệu.
- Đối chiếu kết quả đăng ký, sĩ số lớp và trạng thái idempotency sau khi hệ thống chịu tải.

### 7.2. Tiêu chí đánh giá hiệu quả cải tiến

Một phương án cải tiến chỉ được xem là có hiệu quả khi kết quả thực nghiệm cho thấy sự cải thiện có thể đo lường được.

Nhóm sử dụng các tiêu chí sau:

- Throughput tăng so với baseline trong cùng điều kiện thử nghiệm.
- p95 và p99 latency giảm hoặc được duy trì ổn định hơn khi tải tăng.
- Tỷ lệ lỗi kỹ thuật không tăng bất thường.
- Các chức năng nghiệp vụ vẫn hoạt động chính xác.
- Bảy database invariants tiếp tục được bảo đảm sau khi thử tải.

Đặc biệt, không đánh giá hiệu năng chỉ dựa trên throughput. Một hệ thống có throughput cao nhưng tỷ lệ request thất bại lớn không thể được xem là đáp ứng tốt yêu cầu chịu tải.

Do đó, khi phân tích kết quả benchmark, cần xem xét đồng thời throughput, latency, error rate và tính đúng đắn của dữ liệu.

### 7.3. Định hướng phát triển tiếp theo

Bên cạnh những cải tiến đã triển khai trong Phase 2, nhóm xác định một số hướng phát triển có thể nghiên cứu trong các giai đoạn tiếp theo.

#### 7.3.1. Redis Shared Rate Limiting

`MemoryRateLimiter` hiện lưu trạng thái trong bộ nhớ của từng backend process. Khi triển khai nhiều instance, mỗi process sẽ có bộ đếm riêng.

Có thể nghiên cứu sử dụng Redis để lưu trạng thái rate limiting dùng chung, giúp các backend instance áp dụng giới hạn request thống nhất hơn.

Đây là hướng phát triển tiếp theo, không phải thành phần đã được triển khai trong Phase 2.

#### 7.3.2. Throttling Layer

Có thể nghiên cứu bổ sung một tầng kiểm soát lưu lượng request trước khi request đi vào các thành phần xử lý nghiệp vụ.

Mục tiêu là kiểm soát lượng request được tiếp nhận, hạn chế tình trạng hệ thống bị quá tải khi lưu lượng tăng đột biến.

Việc lựa chọn chính sách throttling cần dựa trên đặc điểm của từng nhóm API và yêu cầu nghiệp vụ.

#### 7.3.3. Load Balancer và mở rộng nhiều backend instance

Một hướng phát triển khác là triển khai nhiều backend instance và sử dụng Load Balancer để phân phối request.

Phương án này cần được đánh giá cùng với khả năng chia sẻ trạng thái giữa các instance, đặc biệt đối với xác thực, rate limiting và quản lý tài nguyên.

Trước khi triển khai, nhóm cần kiểm chứng khả năng mở rộng theo chiều ngang bằng benchmark trong môi trường có cấu hình phù hợp.

#### 7.3.4. Tối ưu truy vấn và cơ chế cache

Ngoài Read Cache đã triển khai, nhóm có thể tiếp tục phân tích query plan của các truy vấn tra cứu, đặc biệt là những truy vấn sử dụng `ILIKE` với wildcard.

Việc bổ sung index hoặc thay đổi cách tìm kiếm chỉ nên thực hiện sau khi có số liệu chứng minh truy vấn đang gây ảnh hưởng đáng kể đến hiệu năng.

Đối với cache, cần tiếp tục đánh giá chính sách hết hạn, cập nhật và vô hiệu hóa dữ liệu để hạn chế tình trạng dữ liệu cũ được sử dụng trong các chức năng tra cứu.

## 8. Kết luận

Qua quá trình phân tích và cải tiến, nhóm nhận thấy hệ thống đăng ký học phần đã có nền tảng kiến trúc tương đối rõ ràng, với sự phân chia giữa tầng API, xử lý nghiệp vụ và truy cập dữ liệu.

Ở Phase 1, việc sử dụng Domain Ports giúp giảm sự phụ thuộc giữa tầng nghiệp vụ và các implementation bên ngoài. Bên cạnh đó, transaction, locking, idempotency và database constraints đóng vai trò quan trọng trong việc bảo đảm tính nhất quán dữ liệu, đặc biệt đối với nghiệp vụ đăng ký học phần có nhiều request đồng thời.

Tuy nhiên, kiến trúc ban đầu vẫn tồn tại một số điểm cần cải thiện khi số lượng người dùng tăng cao:

- Luồng đăng nhập sử dụng BCrypt có thể tiêu tốn nhiều tài nguyên CPU khi chịu tải lớn.
- `MemoryRateLimiter` chưa hỗ trợ chia sẻ trạng thái giữa nhiều backend instance.
- Cơ chế ETag hiện tại chưa loại bỏ được các truy vấn xuống database.
- Các truy vấn tìm kiếm và cơ chế locking cần được đánh giá thêm khi quy mô dữ liệu và số lượng request tăng.
- Khả năng mở rộng theo chiều ngang chưa được kiểm chứng.

Trong Phase 2, nhóm lựa chọn tổ chức hệ thống theo mô hình Modular Monolith với ba module nghiệp vụ chính: Auth, Catalog và Registration. Đồng thời, nhóm triển khai Bulkhead cho luồng đăng nhập, Read Cache cho các chức năng đọc phù hợp và điều chỉnh Connection Pool bằng HikariCP.

Các cải tiến này hướng đến việc kiểm soát tài nguyên, giảm tải truy vấn lặp lại và cải thiện khả năng xử lý request mà không làm thay đổi nguyên tắc bảo đảm tính đúng đắn của nghiệp vụ đăng ký học phần.

Trong các giai đoạn tiếp theo, nhóm có thể tiếp tục nghiên cứu Redis Shared Rate Limiting, Throttling Layer và Load Balancer kết hợp nhiều backend instance nhằm nâng cao khả năng mở rộng của hệ thống.

Cuối cùng, hiệu quả của các cải tiến cần được đánh giá dựa trên kết quả benchmark trong điều kiện tương đương, kết hợp với kiểm thử nghiệp vụ và kiểm tra bảy database invariants. Chỉ khi đồng thời cải thiện hiệu năng và duy trì tính đúng đắn dữ liệu, kiến trúc sau cải tiến mới có thể được xem là đáp ứng tốt hơn yêu cầu chịu tải của hệ thống.