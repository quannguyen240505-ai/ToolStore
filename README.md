# ToolStore — M01–M03

Nhóm 10 · CNPM 46E · Đại học Quy Nhơn

Project nền tảng cho 6 phân hệ; M03 bổ sung domain mapping INV và kiểm chứng kỹ thuật. **Chưa triển khai trọn vẹn các use case nghiệp vụ**.
Căn cứ: SDD v0.1, Project Plan v0.2, ODD v0.2, SRS tổng hợp v0.2,
Business Rules v1.3 và UI HTML/Figma v0.4. Không thay đổi nhóm tài liệu đó.

## 1. Stack

- Java 25, Maven Wrapper 3.9.16, Spring Boot 4.1.1, Salespoint 11.0.0.
- MySQL 8.0.45, Spring Data JPA/Hibernate, Spring Security.
- Spring MVC, Thymeleaf, Bootstrap 5.3.8 (WebJar, không cần CDN).
- JUnit, Spring Boot Test, JaCoCo 0.8.14; GitHub Actions.
- Không dùng Docker, H2 thay cho MySQL, Mockito, MockMvc hoặc Testcontainers.

## 2. Chạy trên Windows (PowerShell)

Mở thư mục chứa `pom.xml` trong Spring Tools for Eclipse:
File → Import → Maven → Existing Maven Projects.
Project SDK phải là JDK 25; Maven Wrapper tự tải Maven.

### Chuẩn bị database (một lần)

Mở MySQL 8.0.45 đang có trên máy. Kiểm tra bằng `SELECT VERSION();`.
Chạy SQL trong `db/setup.local.example.sql` bằng tài khoản quản trị
sau khi thay hai placeholder mật khẩu bằng mật khẩu riêng, khác nhau.
Chỉ tạo database mới `toolstore_dev` và `toolstore_test`, không dùng
database của dự án Rental. Đừng lưu mật khẩu vào file source; nếu cần
bản SQL riêng thì dùng `db/setup.local.sql` (đã gitignore).
Nếu tên database đã tồn tại, dừng và kiểm tra nguồn gốc; không DROP dữ liệu.

### Build, test thật, chạy

Trong PowerShell ở thư mục project:

```powershell
. .\scripts\set-env.ps1
.\mvnw.cmd -v
.\mvnw.cmd -Pmysql-it clean verify
.\mvnw.cmd spring-boot:run
```

Mở http://localhost:8081 để xem trang kiểm tra nền tảng hoặc vào
http://localhost:8081/login để đăng nhập. Port 8081 được chọn để tránh xung đột với Rental chạy
8080. Nếu cần, đặt `$env:TOOLSTORE_PORT = "8082"` trước khi chạy.
Nếu PowerShell chặn script, kiểm tra nội dung rồi cho phép chỉ trong
phiên hiện tại: `Set-ExecutionPolicy -Scope Process RemoteSigned`;
với file nhận từ internet có thể dùng `Unblock-File .\scripts\set-env.ps1`.
Không thay execution policy toàn máy.

```powershell
# Chỉ build/unit test (không cần MySQL). KHÔNG phải kết quả tích hợp.
.\mvnw.cmd clean verify

# Sau khi cung cấp biến môi trường dev, chạy JAR:
java -jar target\toolstore.jar
```

Nếu đã chạy spring-boot:run, dừng bằng Ctrl+C trước khi chạy JAR.
Biến môi trường chỉ có hiệu lực trong cửa sổ terminal hiện tại.
Nếu dùng Run As Spring Boot App của Eclipse, nhập các biến tương ứng trong
Run Configurations → Environment; không lưu cấu hình chứa bí mật vào Git.
Có thể sửa biến URL khi dùng cổng MySQL khác, nhưng giữ tên schema đúng.

## 3. Cấu trúc và quyền sở hữu

```text
src/main/java/vn/edu/qnu/toolstore/
  ToolStoreApplication.java
  config/     # security / clock / trang kiểm tra nền tảng
  account/    # ACC - Sáng
  product/    # PRD - Sáng
  inventory/  # INV - Quân
  cart/       # CART - Quốc
  sale/       # SALE - Quốc
  order/      # ORD - Quốc ghi đơn; Quân tra cứu
  shared/     # kiểu dùng chung, chỉ thêm khi có giao kèo được thống nhất
src/main/resources/
  templates/
  static/css/
src/test/
  java/
  resources/application-test.yml
```

Mỗi phân hệ tổ chức lớp theo trách nhiệm controller/service/domain/repository/dto
khi triển khai theo UML, không sinh model trùng từ đầu.
Các package-info giữ chỗ; không chứa class nghiệp vụ.
**Xác thực ACC:** đăng nhập bằng username qua Salespoint tại `/login`.
Tài khoản đăng nhập cần có hồ sơ ACC, đang hoạt động và có đúng một vai trò
nghiệp vụ. Phiên không hoạt động hết hạn sau 30 phút. Spring Security xoay
session ID khi đăng nhập và yêu cầu CSRF cho các yêu cầu POST, gồm đăng xuất
tại `/logout` và đổi mật khẩu cá nhân tại `/account/password`.
Phiên dùng mật khẩu tạm chỉ cho đổi mật khẩu và đăng xuất.
Khi đổi mật khẩu tạm, ACC lưu mật khẩu mới, gỡ yêu cầu đổi và tăng
`securityVersion` trong cùng transaction dưới khóa tài khoản. Sau commit,
phiên thực hiện thao tác được cập nhật version để tiếp tục. Các phiên mang
version cũ phải đăng nhập lại. Nếu rollback, mật khẩu, cờ và hiệu lực phiên
giữ nguyên. Đổi mật khẩu thông thường giữ nguyên version của các phiên.

**Quản trị ACC:** OWNER quản lý MANAGER/STAFF tại `/account`. Khóa, đổi
vai trò và đặt lại mật khẩu làm mất hiệu lực các phiên cũ sau khi lưu thành công.
Mật khẩu tạm chỉ xuất hiện trong phản hồi tạo hoặc đặt lại dành cho OWNER.

Khi khởi tạo DEV mới, cung cấp đồng thời `TOOLSTORE_OWNER_USERNAME`,
`TOOLSTORE_OWNER_FULL_NAME`, `TOOLSTORE_OWNER_EMAIL`, `TOOLSTORE_OWNER_PHONE`
và `TOOLSTORE_OWNER_PASSWORD` qua cấu hình môi trường cục bộ. Khởi tạo lặp lại
giữ nguyên OWNER hiện có. Gỡ các biến khởi tạo sau khi tài khoản đã sẵn sàng.
Xem [kế hoạch và ma trận truy vết Issue #6](docs/ACC_ACCOUNT_MANAGEMENT.md).

**Danh mục sản phẩm PRD:** OWNER/MANAGER quản lý sản phẩm, hình ảnh ngoài JAR
và trạng thái kinh doanh (`ACTIVE`/`INACTIVE`) tại `/products`; STAFF xem và tìm
kiếm sản phẩm đang kinh doanh (kể cả tồn 0, không xem ngưỡng cảnh báo).
Giao kèo liên phân hệ `ProductCatalogService`, `ProductSnapshot`, `ProductStatus`
đặt tại `vn.edu.qnu.toolstore.product` (không phụ thuộc `inventory`).
Cập nhật giá bán hiệu lực từ 00:00 ngày kế tiếp thuộc phạm vi Issue #8.
Xem [kế hoạch và ma trận truy vết Issue #7](docs/PRD_PRODUCT_CATALOG.md).
Các URL nghiệp vụ chưa triển khai vẫn bị từ chối.

**Shared configuration:** Clock dùng Asia/Ho_Chi_Minh; JVM khi chạy main
cũng đặt giờ cửa hàng để phù hợp thời gian Salespoint. Điều này chỉ chuẩn bị
hạ tầng, chưa triển khai giá hiệu lực lúc 00:00. Ảnh/upload nằm ngoài JAR,
trong local-data/uploads (đã gitignore).
`ddl-auto=update` chỉ dùng cho dev/test mới, không dành cho production.
Cần xem xét migration phiên bản lược đồ trước bàn giao cuối.

## 4. Kiểm thử

- Unit: `StoreTimeConfigurationTest` — 2 case.
- Integration: `ToolStoreFoundationIT` — 5 case trong profile `mysql-it`:
  khởi tạo Salespoint, JDBC với MySQL 8.0.45/schema test, đọc repository JPA,
  PasswordEncoder và HTTP thật kiểm chứng fail-closed + Bootstrap.
- Kết quả trong `target/surefire-reports`, `target/failsafe-reports`
  và `target/site/jacoco/index.html`. Đây không phải kiểm thử 148 Scenario.

MySQL integration test bắt buộc dùng riêng schema `toolstore_test`.
Không trỏ test về dev hoặc database dự án khác.
Workflow CI sẽ tải MySQL 8.0.45 native, khởi tạo DB tạm, build/test, dọn sạch,
và upload executable JAR + minh chứng (không tự deploy).
Kết quả CI thật của M03 và link test evidence được ghi ở `VALIDATION.md`.

## 5. GitHub

Tạo một repository riêng, chưa khởi tạo README trên GitHub nếu push project này.
Trong thư mục project:

```powershell
git init -b main
git add .
git commit -m "chore: initialize ToolStore M01 M02 foundation"
git remote add origin <URL_REPOSITORY_CUA_NHOM>
git push -u origin main
git switch -c develop
git push -u origin develop
```

Tạo PR vào develop: `feat/acc-...`, `feat/prd-...`, `feat/inv-...`,
`feat/cart-...`, `feat/sale-...`, `feat/ord-...`.
Bật branch protection cho main/develop khi repo và plan GitHub hỗ trợ;
yêu cầu PR review và CI pass. Không commit secrets, target hay file IDE.
Cấu hình CI dùng MySQL native 8.0.45, không Docker. Không cấu hình deployment
server vì SDD chốt chạy local bằng executable JAR.

## 6. M03 — Domain mapping và kiểm chứng Salespoint

Phạm vi hiện tại: ODD v0.2, Method Contracts INV/ORD v0.3, CART/SALE v0.4,
ACC/PRD v0.1, Business Rules v1.3. Không thay đổi Use Case, giao diện,
phân quyền hay phương án giao dịch đã chốt.

- Production INV: `InventoryMetadata`, `StockReceipt`, `StockReceiptLine`,
  `StockChange`, các enum và repository. Metadata không chứa số tồn;
  `InventoryLockRepository` khóa `UniqueInventoryItem` thật trong transaction,
  không cộng/trừ kho. `StockReceipt` bảo vệ bất biến của phiếu và không cho
  sửa phiếu hoàn tất.
- ACC/PRD/CART/SALE/ORD: các lớp `Mapping*` chỉ là fixture JPA tại
  `src/test/java/vn/edu/qnu/toolstoremapping`, được scan rõ ràng bởi cấu hình
  test. Chúng không có trong JAR, không phải model nghiệp vụ chính thức
  và không thay thế lớp do Sáng/Quốc triển khai.
- `SalespointVndTest` kiểm chứng mặc định EUR của Salespoint khi rỗng và
  cách tính tổng VND từ native OrderLine, không sửa giá gốc.
- `SalespointDomainMappingIT` kiểm chứng mapping MySQL, giá hiệu lực,
  phiếu nhập, snapshot đơn/payment, listener, rollback T1/T2 và khóa tồn
  bằng transaction thật. Không dùng H2 hoặc mock.

M03 không hoàn thành service/controller/UI, tạo tài khoản thật, chống lặp
toàn bộ Checkout hoặc phân quyền. Các service tiếp theo phải phối hợp khóa
theo thứ tự ACC → giỏ/lượt hoặc phiếu → sản phẩm → tồn → metadata.
Chạy `-Pmysql-it clean verify` và review PR trước khi tích hợp.
Xem `VALIDATION.md` để biết phép kiểm nào đã thực sự chạy.

## 7. Kết quả kiểm tra gói

Xem `VALIDATION.md` để phân biệt kiểm chứng đã chạy và việc còn mở.

Tài liệu API:
- https://st.inf.tu-dresden.de/SalesPoint/
- https://st.inf.tu-dresden.de/SalesPoint/changelog.html
- https://docs.spring.io/spring-boot/4.1/
