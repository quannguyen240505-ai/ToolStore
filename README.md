# ToolStore — Hệ thống quản lý cửa hàng dụng cụ sửa chữa

**Đồ án Phát triển phần mềm hướng đối tượng (OOSD) · Nhóm 10 · CNPM 46E · Đại học Quy Nhơn**

ToolStore là ứng dụng bán hàng tại quầy cho một cửa hàng và một kho dụng cụ sửa chữa. Hệ thống hỗ trợ quản lý tài khoản, danh mục sản phẩm, tồn kho, nhập hàng, giỏ hàng, thanh toán mô phỏng và tra cứu lịch sử bán hàng. Giá trị tiền tệ sử dụng VND nguyên.

**Final Release v1.0.0 — 02/01/2027.** Mã nguồn nghiệp vụ đã tích hợp vào `main` qua [PR #36](https://github.com/quannguyen240505-ai/ToolStore/pull/36), được review độc lập và kiểm thử hồi quy 270/270 PASS. Mốc nghiệm thu: [`d7b90d9`](https://github.com/quannguyen240505-ai/ToolStore/commit/d7b90d9815974c8d15cb803898fb37d698902675). v1.0.0 là tên phiên bản bàn giao đồ án; Maven POM giữ `0.0.1-SNAPSHOT`. Mốc phát hành được xác định bằng commit, không yêu cầu Git tag.

## 1. Thành viên và phạm vi phụ trách

| Thành viên | Trách nhiệm |
| --- | --- |
| Nguyễn Minh Quân — [quannguyen240505-ai](https://github.com/quannguyen240505-ai) | Nhóm trưởng; INV, ORD (đọc/tra cứu), UI foundation, tích hợp hệ thống, QA và release |
| Phan Văn Sáng — [Phanvansang2911](https://github.com/Phanvansang2911) | ACC, PRD, tìm kiếm nâng cao EX-04 |
| Bùi Minh Quốc — [buiminhquoc2004-collab](https://github.com/buiminhquoc2004-collab) | CART, SALE, ghi nhận đơn hàng; phối hợp tích hợp |

## 2. Chức năng

| Phân hệ | Chức năng chính | Vai trò |
| --- | --- | --- |
| ACC — Account | Đăng nhập, đăng xuất, đổi mật khẩu; tạo, chỉnh sửa, khóa/mở khóa, đổi vai trò và đặt lại mật khẩu tài khoản | Mọi vai trò tự quản lý mật khẩu; chỉ OWNER quản trị MANAGER/STAFF |
| PRD — Product | Danh mục, tìm kiếm tên/mã và thuộc tính đặc thù (EX-04); thêm, sửa, ngừng/kích hoạt kinh doanh, lịch giá hiệu lực từ 00:00 ngày kế tiếp | OWNER/MANAGER quản lý; STAFF đọc sản phẩm đang kinh doanh |
| INV — Inventory | Tra cứu tồn kho; phiếu nhập nhiều dòng, xác nhận nguyên tử, lịch sử; thiết lập ngưỡng và cảnh báo tồn (EX-03) | OWNER/MANAGER quản lý; STAFF chỉ xem tồn và trạng thái được phép |
| CART — Cart | Giỏ hàng theo nhân viên; thêm, cập nhật, xóa dòng, làm trống; tổng tiền phía server | STAFF |
| SALE — Sale | Xác nhận giỏ, thanh toán CASH hoặc BANK_TRANSFER mô phỏng; ghi đơn, payment và cập nhật tồn trong giao dịch | STAFF |
| ORD — Order Query | Lịch sử đơn hoàn tất, phân trang 10 đơn/trang, tra cứu chính xác theo mã và chi tiết theo quyền | OWNER/MANAGER xem đầy đủ; STAFF xem đơn mình bán, tra mã đơn khác chỉ nhận thông tin giới hạn |

Không có bán hàng trực tuyến, giao hàng, nhiều chi nhánh, kết nối ngân hàng thật, đổi trả hoặc sửa/hủy đơn đã hoàn tất. Hệ thống phục vụ người dùng nội bộ; khách mua tại quầy không có tài khoản.

## 3. Công nghệ

| Thành phần | Công nghệ / phiên bản |
| --- | --- |
| Java & build | JDK 25, Maven Wrapper 3.9.16 |
| Application | Spring Boot 4.1.1, Salespoint 11.0.0 |
| Persistence | MySQL 8.0.45 (môi trường kiểm chứng), Spring Data JPA, Hibernate |
| Web & security | Spring MVC, Thymeleaf, Spring Security, Bootstrap 5.3.8 WebJar |
| Kiến trúc | Modular Monolith, Spring Modulith |
| Kiểm thử | JUnit, Spring Boot Test, MySQL integration test, ChromeDriver/Python browser QA, JaCoCo 0.8.14 |
| CI | GitHub Actions — native MySQL, không Docker |

Phiên bản dependency và quy tắc toolchain xem [pom.xml](pom.xml). Không dùng H2 thay cho MySQL; không sử dụng Mockito, MockMvc hay Testcontainers trong bộ kiểm thử hiện hành.

## 4. Kiến trúc và thiết kế hướng đối tượng

Ứng dụng chạy một tiến trình, chia trách nhiệm thành sáu module. Controller xử lý HTTP và view, service điều phối nghiệp vụ/transaction, domain giữ invariant, repository truy cập dữ liệu. Giao tiếp liên module qua contract và Named Interface được kiểm tra bằng Architecture Test.

Salespoint được tái sử dụng qua UserAccounts, Catalog, UniqueInventory và OrderManagement. ToolStore mở rộng Product/Order và lưu snapshot nghiệp vụ; UniqueInventoryItem là nguồn số lượng tồn duy nhất. Khi hoàn tất bán, listener của Salespoint cập nhật tồn đúng một lần, INV ghi metadata trong cùng transaction thay vì trừ tồn lần nữa.

- **GoF Strategy:** [PaymentStrategy](src/main/java/vn/edu/qnu/toolstore/sale/service/payment/PaymentStrategy.java) định nghĩa giao kèo đánh giá thanh toán; [CashStrategy](src/main/java/vn/edu/qnu/toolstore/sale/service/payment/CashStrategy.java) và [TransferStrategy](src/main/java/vn/edu/qnu/toolstore/sale/service/payment/TransferStrategy.java) hiện thực hai phương thức. Kết quả chuyển khoản được mô phỏng phía server, không liên hệ ngân hàng.
- **Tính nhất quán:** checkout tách bước tiếp nhận T1 và hoàn tất T2; kiểm quyền lại khi ghi, khóa dữ liệu theo thứ tự thống nhất, giữ snapshot giá và người bán, bảo vệ xác nhận lặp. Nếu chưa xác định được kết quả, không tự coi PROCESSING là FAILED.
- **Bảo mật:** role OWNER/MANAGER/STAFF; kiểm quyền backend và service, CSRF cho POST, hash mật khẩu, session timeout 30 phút, thu hồi phiên khi khóa/đổi vai trò/reset mật khẩu. Mật khẩu tạm buộc đổi trước khi thực hiện nghiệp vụ khác.

MVC, Repository, DI và Modular Monolith là tổ chức kiến trúc/kỹ thuật, không được tính là GoF Design Pattern.

```text
src/main/java/vn/edu/qnu/toolstore/
  ToolStoreApplication.java
  account/       ACC
  product/       PRD
  inventory/     INV
  cart/          CART
  sale/          SALE (ghi nhận đơn)
  order/         ORD (tra cứu đơn)
  config/        cấu hình chung
  shared/        thành phần dùng chung
src/main/resources/
  application.yml
  templates/     Thymeleaf layouts, fragments, màn hình module
  static/        CSS và tài nguyên giao diện
src/test/
  java/          Unit, Architecture và Integration Tests
  resources/     cấu hình và fixture kiểm thử
scripts/         cấu hình môi trường và CI
db/              SQL chuẩn bị database
docs/            tài liệu kỹ thuật theo chức năng
.github/workflows/ci.yml
```

## 5. Cài đặt và khởi chạy (Windows PowerShell)

### 5.1. Chuẩn bị

- Cài JDK 25, Git, MySQL Community 8.0.45; kiểm tra `java -version`, `git --version` và `SELECT VERSION();` trong MySQL.
- Maven Wrapper có sẵn, không cần cài Maven riêng; cần mạng để tải dependency từ Maven Central và Salespoint.
- Có thể import thư mục chứa `pom.xml` trong Spring Tools for Eclipse: File → Import → Maven → Existing Maven Projects.

Nếu chưa có repository cục bộ:

```powershell
git clone https://github.com/quannguyen240505-ai/ToolStore.git
cd ToolStore
git switch main
.\mvnw.cmd -v
```

### 5.2. Chuẩn bị database (một lần)

Chạy [db/setup.local.example.sql](db/setup.local.example.sql) bằng tài khoản quản trị MySQL sau khi thay hai placeholder bằng mật khẩu riêng. Tạo hai schema `toolstore_dev` và `toolstore_test` với tài khoản/quyền riêng. Không dùng database của dự án khác, không DROP database đang có, không commit bản SQL chứa mật khẩu.

### 5.3. Khởi tạo OWNER và chạy ứng dụng

Trong PowerShell ở thư mục project:

```powershell
. .\scripts\set-env.ps1 -Mode dev
```

Script hỏi mật khẩu MySQL DEV. Với database mới chưa có OWNER, cung cấp **đồng thời** năm biến môi trường sau bằng dữ liệu demo riêng của người chạy:

```powershell
$env:TOOLSTORE_OWNER_USERNAME = Read-Host "OWNER username"
$env:TOOLSTORE_OWNER_FULL_NAME = Read-Host "OWNER full name"
$env:TOOLSTORE_OWNER_EMAIL = Read-Host "OWNER email"
$env:TOOLSTORE_OWNER_PHONE = Read-Host "OWNER phone"
$ownerPassword = Read-Host "OWNER password" -AsSecureString
$env:TOOLSTORE_OWNER_PASSWORD = ([PSCredential]::new("owner", $ownerPassword)).GetNetworkCredential().Password
Remove-Variable ownerPassword

.\mvnw.cmd spring-boot:run
```

Mở [http://localhost:8081/login](http://localhost:8081/login). Nếu khởi tạo thành công, đăng nhập OWNER bằng thông tin vừa nhập, tạo MANAGER/STAFF qua màn hình Tài khoản, đổi mật khẩu tạm theo yêu cầu, tạo sản phẩm và nhập kho để có dữ liệu demo. Không sử dụng mật khẩu test fixture để đăng nhập DEV. Khởi tạo lặp giữ nguyên OWNER đã có; sau khi dừng ứng dụng, gỡ các biến bootstrap khỏi terminal:

```powershell
Remove-Item Env:TOOLSTORE_OWNER_USERNAME, Env:TOOLSTORE_OWNER_FULL_NAME, Env:TOOLSTORE_OWNER_EMAIL, Env:TOOLSTORE_OWNER_PHONE, Env:TOOLSTORE_OWNER_PASSWORD -ErrorAction SilentlyContinue
```

App mặc định bind `127.0.0.1:8081`; có thể đổi cổng bằng `$env:TOOLSTORE_PORT = "8082"`. Nếu PowerShell chặn script, kiểm tra nội dung và dùng `Set-ExecutionPolicy -Scope Process RemoteSigned` chỉ trong phiên hiện tại. Không đổi execution policy toàn máy.

### 5.4. Chạy Executable JAR

```powershell
. .\scripts\set-env.ps1 -Mode dev
.\mvnw.cmd clean verify
java -jar target\toolstore.jar
```

Với DEV mới, vẫn cần biến bootstrap OWNER như mục 5.3. Dừng tiến trình đang chạy trước khi khởi chạy JAR. Có thể tải artifact `toolstore-jar` từ Main CI bên dưới, giải nén và chạy bằng Java 25 trong cùng môi trường DEV đã cấu hình.

### 5.5. Cấu hình môi trường

| Biến | Mục đích |
| --- | --- |
| `TOOLSTORE_DB_URL`, `TOOLSTORE_DB_USERNAME`, `TOOLSTORE_DB_PASSWORD` | Kết nối DEV |
| `TOOLSTORE_TEST_DB_URL`, `TOOLSTORE_TEST_DB_USERNAME`, `TOOLSTORE_TEST_DB_PASSWORD` | Kết nối TEST riêng |
| `TOOLSTORE_OWNER_*` | Năm biến khởi tạo OWNER ở mục 5.3 |
| `TOOLSTORE_PORT`, `TOOLSTORE_BIND_ADDRESS` | Port/bind address (mặc định 8081/127.0.0.1) |
| `TOOLSTORE_STORAGE_DIR` | Nơi lưu ảnh sản phẩm ngoài JAR (mặc định ./local-data/uploads) |

Mật khẩu chỉ tồn tại trong môi trường tiến trình/terminal, không đưa vào Git hay báo cáo. Giữ database và thư mục ảnh khi restart. Cấu hình hiện tại dùng Hibernate `ddl-auto=update` cho môi trường đồ án; không phải cơ chế migration production. Múi giờ cửa hàng Asia/Ho_Chi_Minh; JDBC UTC.

## 6. Kiểm thử và CI

Chỉ Unit/Architecture + build JAR (không phải kiểm thử tích hợp MySQL):

```powershell
.\mvnw.cmd clean verify
```

Full Regression với MySQL thật:

```powershell
. .\scripts\set-env.ps1 -Mode test
.\mvnw.cmd -Pmysql-it clean verify
```

Chỉ chạy với schema `toolstore_test`. TestDatabaseGuard bảo vệ môi trường test. Browser QA cục bộ cần Chrome, ChromeDriver tương thích và `python3` thực trên PATH; bật `$env:TOOLSTORE_CHROME_QA = "true"` trước khi chạy full regression nếu đã chuẩn bị đủ. CI thực hiện Chrome QA tự động.

### Final Release — 02/01/2027

| Bộ kiểm thử | Kết quả |
| --- | ---: |
| Unit & Architecture | 145/145 PASS |
| MySQL Integration | 125/125 PASS |
| Full Regression | **270/270 PASS** |
| Failures / Errors / Skipped | 0 / 0 / 0 |
| Chrome E2E CASH & BANK_TRANSFER | PASS |
| Executable JAR | PASS |

Minh chứng: [Develop CI](https://github.com/quannguyen240505-ai/ToolStore/actions/runs/53276921231), [Release PR CI](https://github.com/quannguyen240505-ai/ToolStore/actions/runs/53280498746), [Main CI](https://github.com/quannguyen240505-ai/ToolStore/actions/runs/53285241334). CI xuất artifact `toolstore-jar` và `test-evidence` (Surefire, Failsafe, JaCoCo và ảnh/log Chrome nếu có trong run). Các artifact có thời hạn lưu trên GitHub.

Báo cáo cục bộ: `target/surefire-reports/`, `target/failsafe-reports/`, `target/site/jacoco/index.html`. Xem [VALIDATION.md](VALIDATION.md) để phân biệt các checkpoint lịch sử và kết quả release.

## 7. Tài liệu và giới hạn nghiệm thu

- [Google Drive hồ sơ nhóm](https://drive.google.com/drive/folders/1ndf9cIfjgdaKua_u5C4RBnYFPlbl-yLS) — Requirements, Analysis, System Design, Object Design, UI/UX, Implementation, Testing và Final Deliverables; quyền truy cập theo thư mục nhóm.
- [Figma UI/UX Design](https://www.figma.com/design/QNzukT9fEkNE81kRVkaPPP/ToolStore-%E2%80%93-UI-UX-Design) — thiết kế giao diện, không phải minh chứng runtime.
- [ACC](docs/ACC_ACCOUNT_MANAGEMENT.md), [PRD](docs/PRD_PRODUCT_CATALOG.md), [ACC/PRD Regression](docs/ACC_PRD_REGRESSION.md), [CART/SALE](docs/testing/CART_SALE_IMPLEMENTATION_GATES.md), [ORD](docs/ORD_ORDER_QUERY.md).
- [Salespoint Reference](https://st.inf.tu-dresden.de/SalesPoint/salespoint-reference.html) · [Spring Boot](https://docs.spring.io/spring-boot/4.1/) · [GoF Design Patterns](https://refactoring.guru/design-patterns).

Giới hạn: phạm vi một cửa hàng, một kho và thanh toán mô phỏng; rate limiter tra cứu ORD dùng bộ nhớ tiến trình, không chia sẻ qua nhiều instance và mất trạng thái khi restart. Kiểm tra persistence sau restart được nhóm thực hiện thủ công; chưa nghiệm thu crash recovery giữa transaction. 270 test tự động PASS không có nghĩa toàn bộ 148 Scenario hoặc 93 Business Rules đã được thực thi độc lập. Hệ thống chưa được nghiệm thu như một dịch vụ production công khai.

## 8. Git workflow

`main` là nhánh bàn giao, `develop` là nhánh tích hợp. Thay đổi theo nhánh chức năng `feat/<function>` hoặc nhánh phù hợp loại công việc, Conventional Commits, PR và review độc lập; CI phải thành công trước khi merge. Không commit secrets, dữ liệu cục bộ, file IDE hoặc `target/`. CI build/test/package, không tự deploy. Quy ước chi tiết lưu trong 06. Implementation trên Drive.
