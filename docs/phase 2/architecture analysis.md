# PHÂN TÍCH KIẾN TRÚC HỆ THỐNG ĐĂNG KÝ HỌC PHẦN
## Phase 2 – VNU Course Registration System

## 1. Giới thiệu

Ở phase 1, hệ thống đăng ký học phần đã được xây dựng với các chức năng cơ bản như đăng nhập, tra cứu lớp học phần, đăng ký và hủy đăng ký. Hệ thống sử dụng Spring Boot kết hợp PostgreSQL để xử lý nghiệp vụ và lưu trữ dữ liệu.

Trong phase 2, nhóm cần xem xét khả năng đáp ứng của hệ thống khi số lượng người dùng tăng lên đáng kể. Vì vậy, trước khi thực hiện các thay đổi về kiến trúc, cần hiểu rõ cách hệ thống hiện tại được tổ chức, các thành phần phối hợp với nhau như thế nào và những vị trí có khả năng phát sinh vấn đề khi tải tăng cao.

Tài liệu này tập trung vào việc phân tích kiến trúc hiện tại (As-Is), mô tả các luồng xử lý chính và đưa ra định hướng cải tiến cho phase tiếp theo.

## 2. Công nghệ và cấu trúc hệ thống

Hệ thống hiện tại được xây dựng trên Java 17 và Spring Boot 3.5.7. Phần backend sử dụng Spring MVC để cung cấp REST API, Spring Security và JWT để xác thực người dùng. PostgreSQL 16 được sử dụng làm cơ sở dữ liệu, trong khi việc truy cập dữ liệu được thực hiện thông qua Spring JDBC.

Các công nghệ chính đang sử dụng:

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

Về cấu trúc source code, nhóm hiện chia hệ thống thành các package `api`, `domain`, `data`, `auth` và `config`. Trong đó, `domain` chứa các xử lý nghiệp vụ, còn `domain/port` định nghĩa những interface mà tầng nghiệp vụ sử dụng để làm việc với dữ liệu và các thành phần bên ngoài.

Cách tổ chức này giúp phần xử lý nghiệp vụ không phụ thuộc trực tiếp vào implementation của repository.

## 3. Phân tích kiến trúc hiện tại (As-Is)

### 3.1. Cấu trúc tổng thể

Có thể khái quát kiến trúc hiện tại qua sơ đồ sau:

```mermaid
flowchart TD
    C["Client"] --> API["API Layer<br/>Controller, DTO, Security Filter"]
    API --> DOMAIN["Domain Layer<br/>Business Services"]
    DOMAIN --> PORT["Domain Ports<br/>Repository / Gateway Interfaces"]
    PORT --> DATA["Data Layer<br/>JDBC Implementations"]
    DATA --> DB[("PostgreSQL")]

    API --> AUTH["JWT Token Gateway"]
    CONFIG["Configuration"] -.-> API
    CONFIG -.-> AUTH
```

Nhìn chung, request từ client đi vào API layer trước khi được chuyển đến các service trong domain. Khi cần truy cập dữ liệu, service sử dụng các interface được khai báo trong `domain/port`. Các implementation tương ứng nằm trong package `data` và thực hiện truy vấn PostgreSQL.

Một số package có trách nhiệm chính như sau:

| Package | Chức năng |
|---|---|
| `api` | Tiếp nhận request, kiểm tra đầu vào và trả response |
| `domain` | Xử lý nghiệp vụ và quản lý các domain model |
| `domain/port` | Khai báo các interface giao tiếp với repository và gateway |
| `data` | Cài đặt repository và thao tác với PostgreSQL bằng JDBC |
| `auth` | Cung cấp chức năng tạo và xử lý JWT |
| `config` | Cấu hình Spring Security, CORS và backend |

### 3.2. Các luồng xử lý chính

Để hiểu rõ hơn cách các thành phần phối hợp, nhóm xem xét bốn luồng nghiệp vụ thường xuyên được sử dụng: đăng nhập, tra cứu lớp học phần, đăng ký và hủy đăng ký.

#### a. Đăng nhập

Khi người dùng gửi thông tin đăng nhập, request được tiếp nhận tại `ApiController`. Sau đó, phần xác thực được chuyển đến `AuthService`. Service làm việc với repository để lấy thông tin tài khoản, kiểm tra mật khẩu và sử dụng `TokenGateway` để tạo JWT khi xác thực thành công.

```mermaid
sequenceDiagram
    autonumber
    actor Client
    participant API as ApiController
    participant Auth as AuthService
    participant Account as AccountRepository
    participant Verify as PasswordVerifier
    participant JWT as TokenGateway

    Client->>API: Gửi thông tin đăng nhập
    API->>Auth: Xử lý xác thực
    Auth->>Account: Tìm tài khoản
    Account-->>Auth: Thông tin tài khoản
    Auth->>Verify: Kiểm tra mật khẩu
    Verify-->>Auth: Kết quả xác thực
    Auth->>JWT: Tạo JWT
    JWT-->>Auth: Token
    Auth-->>API: Kết quả đăng nhập
    API-->>Client: Trả response
```

Trong quá trình phân tích, có thể ghi nhận một số điểm đáng chú ý:

1. Hệ thống sử dụng `dummyHash` trong trường hợp không tìm thấy tài khoản để hạn chế sự khác biệt giữa các nhánh xử lý xác thực.
2. Việc đăng nhập có kiểm tra điều kiện thời gian theo vai trò.
3. Login sử dụng `MemoryRateLimiter` để giới hạn request.
4. Trạng thái giới hạn được lưu trong bộ nhớ của từng backend process, chưa được chia sẻ giữa nhiều instance.

#### b. Tra cứu lớp học phần

Chức năng tra cứu được cung cấp thông qua endpoint `GET /api/v1/sections`.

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

Luồng xử lý của chức năng này:

```mermaid
sequenceDiagram
    autonumber
    actor Client
    participant API as ApiController
    participant Service as SectionService
    participant Repo as SectionRepository
    participant DB as PostgreSQL

    Client->>API: GET /api/v1/sections
    API->>API: Kiểm tra query parameters
    API->>Service: sections(...)
    Service->>Repo: Truy vấn danh sách lớp
    Repo->>DB: Execute SELECT
    DB-->>Repo: Kết quả truy vấn
    Repo-->>Service: Danh sách lớp
    Service->>Service: Tạo kết quả phân trang
    Service-->>API: Response body
    API->>API: Tính và kiểm tra ETag
    API-->>Client: HTTP 200 hoặc 304
```

Truy vấn được thực hiện trực tiếp trên PostgreSQL. Repository hỗ trợ lọc dữ liệu và lấy thêm một bản ghi so với `limit` yêu cầu để xác định xem còn trang tiếp theo hay không.

Một điểm cần lưu ý là chức năng tìm kiếm từ khóa hiện sử dụng `ILIKE` với wildcard trên tên học phần, mã học phần và giảng viên. Hiệu quả của cách tìm kiếm này khi dữ liệu tăng lên cần được đánh giá thêm bằng query plan và benchmark.

Ngoài ra, API có sử dụng ETag để hỗ trợ phản hồi `304 Not Modified`. Tuy nhiên, ETag được tạo sau khi service đã truy vấn và dựng dữ liệu response. Vì vậy, cơ chế này hiện chủ yếu giúp giảm dữ liệu truyền qua mạng, chưa loại bỏ được truy vấn xuống database.

#### c. Đăng ký học phần

Đây là luồng nghiệp vụ quan trọng nhất của hệ thống vì liên quan trực tiếp đến số lượng chỗ còn lại của lớp học phần và tính nhất quán dữ liệu.

Khi nhận được request, API chuyển yêu cầu đến phần xử lý đăng ký. Hệ thống sử dụng `IdempotencyService` để hỗ trợ xử lý các request được gửi lại. Các thao tác thay đổi dữ liệu được thực hiện trong transaction.

Có thể mô tả luồng tổng quát như sau:

```mermaid
sequenceDiagram
    autonumber
    actor Client
    participant API as ApiController
    participant Service as EnrollmentService
    participant Idem as IdempotencyService
    participant DB as PostgreSQL

    Client->>API: Gửi yêu cầu đăng ký
    API->>Service: Xử lý đăng ký
    Service->>Idem: Kiểm tra Idempotency-Key
    Service->>DB: Bắt đầu transaction
    Service->>DB: Lock account
    Service->>DB: Lock sections theo ID tăng dần
    Service->>DB: Kiểm tra điều kiện đăng ký
    Service->>DB: Cập nhật enrolled_count
    Service->>DB: Insert enrollment
    Service->>Idem: Lưu kết quả request
    Service->>DB: Commit transaction
    Service-->>API: Kết quả đăng ký
    API-->>Client: Trả response
```

Trong quá trình xử lý, hệ thống cần bảo đảm một số nguyên tắc:

1. Khóa account trước, sau đó khóa các section theo thứ tự ID tăng dần.
2. Các thao tác liên quan đến đăng ký được thực hiện trong transaction.
3. Sử dụng idempotency để xử lý request gửi lại.
4. Kiểm tra điều kiện nghiệp vụ trước khi ghi nhận đăng ký.
5. PostgreSQL là nguồn dữ liệu quyết định cuối cùng về trạng thái đăng ký.

Các điều kiện nghiệp vụ cần được bảo đảm gồm: không đăng ký trùng lớp, không đăng ký hai lớp cùng học phần trong một kỳ, không trùng ca học và không vượt quá giới hạn tín chỉ.

Đặc biệt, dữ liệu cache không được sử dụng để quyết định một lượt đăng ký có thành công hay không. Việc xác nhận chỗ trống và ghi nhận đăng ký phải dựa trên dữ liệu được xử lý trong transaction tại PostgreSQL.

#### d. Hủy đăng ký học phần

Tương tự chức năng đăng ký, hủy đăng ký cũng cần được thực hiện trong transaction để tránh tình trạng dữ liệu enrollment và số lượng sinh viên của lớp không đồng nhất.

Luồng xử lý khái quát:

```mermaid
sequenceDiagram
    autonumber
    actor Client
    participant API as ApiController
    participant Service as EnrollmentService
    participant DB as PostgreSQL

    Client->>API: Gửi yêu cầu hủy đăng ký
    API->>Service: cancel(...)
    Service->>DB: Bắt đầu transaction
    Service->>DB: Lock account
    Service->>DB: Kiểm tra đợt đăng ký
    Service->>DB: Tìm và khóa enrollment
    Service->>DB: Kiểm tra kỳ học
    Service->>DB: Khóa section
    Service->>DB: Xóa enrollment
    Service->>DB: Giảm enrolled_count
    Service->>DB: Commit transaction
    Service-->>API: Kết quả hủy
    API-->>Client: Trả response
```

Điểm quan trọng của luồng này là việc xóa enrollment và giảm `enrolled_count` phải được thực hiện nhất quán. Nếu một bước xảy ra lỗi, transaction cần rollback để tránh dữ liệu bị thay đổi một phần.

## 4. Một số vấn đề ghi nhận từ kiến trúc hiện tại

Sau khi xem xét các luồng xử lý và cách hệ thống truy cập dữ liệu, có thể xác định một số điểm cần tiếp tục kiểm tra khi chuyển sang phase thử tải.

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

## 5. Database và các điều kiện bảo đảm tính đúng đắn

Hệ thống hiện sử dụng sáu bảng dữ liệu chính:

| Bảng | Vai trò |
|---|---|
| `account` | Lưu thông tin tài khoản |
| `course` | Lưu danh mục học phần |
| `registration_period` | Quản lý đợt đăng ký |
| `section` | Lưu các lớp học phần |
| `enrollment` | Lưu thông tin đăng ký |
| `idempotency_record` | Lưu trạng thái và kết quả request chống gửi trùng |

Bên cạnh transaction và locking, database còn sử dụng các primary key, unique constraint và index để hỗ trợ truy vấn cũng như hạn chế dữ liệu không hợp lệ.

Một số ràng buộc đáng chú ý:

- Enrollment có unique constraint theo sinh viên và lớp học phần.
- Có index trên `section(term, course_code)`.
- Có index trên `enrollment(section_id)`.
- Idempotency key được ràng buộc theo sinh viên.
- Registration period sử dụng partial unique index để bảo đảm tối đa một đợt đăng ký ở trạng thái `OPEN`.

Ngoài ra, hệ thống có file `docker/verify/invariants.sql` để kiểm tra bảy bất biến dữ liệu. Đây là bước cần thực hiện sau mỗi lần benchmark để xác nhận hệ thống không bị sai lệch dữ liệu khi chịu tải lớn.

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

## 6. Định hướng cải tiến kiến trúc (To-Be)

Từ cấu trúc hiện tại và mục tiêu của phase 2, nhóm định hướng sử dụng Service-Based Architecture. Tuy nhiên, thay vì tách hệ thống thành nhiều microservice ngay từ đầu, các chức năng sẽ được tổ chức thành những module rõ ràng trong một ứng dụng Spring Boot theo mô hình Modular Monolith.

### 6.1. Tổ chức module

Ba module dự kiến gồm:

| Module | Trách nhiệm |
|---|---|
| Auth | Đăng nhập, xác thực và quản lý danh tính |
| Catalog | Tra cứu học phần và lớp học phần |
| Registration | Đăng ký, hủy đăng ký và kiểm tra điều kiện |

### 6.2. Các mẫu kiến trúc được lựa chọn

Trong phase 2, nhóm lựa chọn hai mẫu để kiểm soát lượng request khi hệ thống có nhiều người dùng truy cập đồng thời:

**Rate Limiting:** Giới hạn số lượng request mà một client được phép gửi trong một khoảng thời gian. Trạng thái giới hạn dự kiến được lưu trên Redis để các backend instance sử dụng chung, thay cho `MemoryRateLimiter` hiện tại.

**Throttling:** Điều tiết lượng request được chuyển vào hệ thống dựa trên khả năng xử lý thực tế. Cơ chế này dự kiến được đặt tại tầng tiếp nhận request, giúp hạn chế tình trạng backend bị quá tải và có thể từ chối request khi cần thiết.

Hai cơ chế có vai trò bổ trợ nhau: Rate Limiting kiểm soát tần suất request, còn Throttling điều tiết tải theo khả năng xử lý của hệ thống. Ngưỡng áp dụng sẽ được xác định thông qua benchmark, tránh giới hạn quá thấp gây ảnh hưởng đến người dùng hợp lệ.

### 6.3. Sơ đồ kiến trúc To-Be

```mermaid
flowchart TB
    CLIENT["Clients / k6"]
    THROTTLE["Throttling Layer"]
    LB["Load Balancer"]

    subgraph INSTANCES["Backend Instances"]
        direction LR
        subgraph APP1["Spring Boot Instance 1"]
            A1["Auth"]
            C1["Catalog"]
            R1["Registration"]
        end

        subgraph APP2["Spring Boot Instance 2"]
            A2["Auth"]
            C2["Catalog"]
            R2["Registration"]
        end
    end

    REDIS[("Redis<br/>Shared Rate Limiting")]
    DB[("PostgreSQL")]

    CLIENT --> THROTTLE
    THROTTLE --> LB
    LB --> APP1
    LB --> APP2

    A1 -. "Rate Limit" .-> REDIS
    A2 -. "Rate Limit" .-> REDIS

    APP1 --> DB
    APP2 --> DB
```

Trong mô hình này, Throttling Layer điều tiết request trước khi chúng được phân phối qua Load Balancer đến các backend instance. Mỗi instance vẫn chứa đầy đủ các module Auth, Catalog và Registration.

Redis được sử dụng để chia sẻ trạng thái Rate Limiting giữa các instance, giúp giới hạn request được áp dụng thống nhất trên toàn hệ thống. PostgreSQL tiếp tục là nguồn dữ liệu chính.

Đối với nghiệp vụ đăng ký học phần, PostgreSQL vẫn phải chịu trách nhiệm xác nhận điều kiện và ghi nhận kết quả. Không sử dụng cache để thay thế transaction hoặc cơ chế locking hiện tại.

### 6.4. Luồng xử lý Rate Limiting

Rate Limiting được sử dụng để kiểm soát số lượng request mà một client có thể gửi trong một khoảng thời gian nhất định. Redis đóng vai trò lưu trữ trạng thái giới hạn dùng chung giữa các backend instance.

**Sơ đồ tuần tự:**

```mermaid
sequenceDiagram
    autonumber
    participant C as Client
    participant B as Backend Instance
    participant R as Redis
    participant DB as PostgreSQL

    C->>B: Gửi request
    B->>R: Kiểm tra và cập nhật bộ đếm
    R-->>B: Trả kết quả kiểm tra

    alt Vượt giới hạn
        B-->>C: 429 Too Many Requests
    else Chưa vượt giới hạn
        B->>DB: Xử lý nghiệp vụ (nếu cần)
        DB-->>B: Trả kết quả
        B-->>C: Response
    end
```

**Các bước xử lý:**

1. Client gửi request đến một Backend Instance bất kỳ.
2. Backend xác định client và chính sách Rate Limiting tương ứng.
3. Backend kiểm tra và cập nhật bộ đếm request trên Redis.
4. Nếu client đã vượt hạn mức, Backend từ chối request và trả về `429 Too Many Requests`.
5. Nếu chưa vượt hạn mức, request được tiếp tục xử lý nghiệp vụ.
6. Backend trả kết quả về Client.

**Yêu cầu thiết kế:**

- Việc kiểm tra và cập nhật bộ đếm trên Redis cần đảm bảo tính atomic để tránh sai lệch khi có nhiều request đồng thời.
- Các backend instance phải sử dụng chung chính sách giới hạn.
- Cần xác định phương án xử lý khi Redis không khả dụng.
- Ngưỡng giới hạn sẽ được xác định thông qua benchmark và kiểm thử thực tế.

### 6.5. Luồng xử lý Throttling

Throttling được sử dụng để điều tiết lượng request đi vào hệ thống dựa trên khả năng xử lý thực tế. Cơ chế này được đặt tại tầng tiếp nhận request, phía trước Load Balancer.

**Sơ đồ tuần tự:**

```mermaid
sequenceDiagram
    autonumber
    participant C as Client
    participant T as Throttling Layer
    participant LB as Load Balancer
    participant B as Backend Instance
    participant DB as PostgreSQL

    C->>T: Gửi request
    T->>T: Kiểm tra tình trạng tải hệ thống

    alt Hệ thống quá tải
        T-->>C: 503 Service Unavailable
    else Hệ thống còn khả năng xử lý
        T->>LB: Chuyển tiếp request
        LB->>B: Phân phối request
        B->>DB: Xử lý nghiệp vụ (nếu cần)
        DB-->>B: Trả kết quả
        B-->>LB: Response
        LB-->>T: Response
        T-->>C: Response
    end
```

**Các bước xử lý:**

1. Client gửi request đến Throttling Layer.
2. Throttling Layer kiểm tra trạng thái tải hiện tại của hệ thống.
3. Nếu hệ thống vượt ngưỡng chịu tải, request có thể bị từ chối hoặc trì hoãn.
4. Nếu hệ thống còn khả năng xử lý, request được chuyển đến Load Balancer.
5. Load Balancer phân phối request đến một Backend Instance.
6. Backend xử lý nghiệp vụ và truy cập PostgreSQL khi cần thiết.
7. Kết quả được trả về Client thông qua các thành phần trung gian.

**Yêu cầu thiết kế:**

- Ngưỡng quá tải cần dựa trên kết quả benchmark thay vì đặt tùy ý.
- Các chỉ số đánh giá tải có thể bao gồm CPU, độ trễ request và số lượng request đang xử lý.
- Throttling Layer không được trở thành nút thắt cổ chai mới.
- Cần xác định chính sách từ chối hoặc trì hoãn request phù hợp khi hệ thống gần hoặc vượt ngưỡng chịu tải.

## 7. Kế hoạch thực hiện và kiểm chứng

Việc cải tiến cần được thực hiện theo từng bước để có thể xác định chính xác thay đổi nào mang lại hiệu quả.

Trước tiên, nhóm cần chuẩn hóa lại kịch bản k6 và dữ liệu thử nghiệm, sau đó chạy baseline trên commit gốc của Pha 1. Kết quả này sẽ được dùng làm mốc so sánh cho các lần cải tiến tiếp theo.

Sau khi có baseline, từng phương án sẽ được đánh giá riêng:

1. Thử nghiệm nhiều backend instance kết hợp Load Balancer.
2. Triển khai Rate Limiting dùng Redis và so sánh với `MemoryRateLimiter` hiện tại.
3. Triển khai Throttling tại tầng tiếp nhận request và đánh giá khả năng kiểm soát tải.
4. Kết hợp các phương án có hiệu quả và chạy benchmark tổng hợp.

Mỗi thay đổi cần được benchmark trong cùng điều kiện thử nghiệm. Sau đó, nhóm mới kết hợp những phương án thực sự có hiệu quả và chạy benchmark tổng hợp.

Trong toàn bộ quá trình, ngoài các chỉ số về latency, throughput và error rate, nhóm phải kiểm tra lại bảy bất biến dữ liệu và bộ test TC01–TC14. Việc cải thiện tốc độ không được đánh đổi bằng tính đúng đắn của nghiệp vụ.

## 8. Kết luận

Qua việc phân tích source code, có thể thấy hệ thống Pha 1 đã có sự phân chia tương đối rõ giữa tầng API, xử lý nghiệp vụ và truy cập dữ liệu. Các cơ chế transaction, locking và idempotency đóng vai trò quan trọng trong việc bảo vệ nghiệp vụ đăng ký học phần.

Tuy nhiên, hệ thống vẫn còn một số điểm cần đánh giá thêm khi số lượng người dùng tăng lên, đặc biệt là cơ chế rate limiting và khả năng chạy nhiều backend instance.

Trong Pha 2, nhóm sẽ tiếp tục phát triển theo hướng Modular Monolith, kết hợp triển khai và đánh giá Rate Limiting, Throttling cùng Load Balancer. Các thay đổi sẽ được đánh giá bằng benchmark trước và sau cải tiến, kết hợp kiểm tra tính đúng đắn dữ liệu để lựa chọn phương án phù hợp.