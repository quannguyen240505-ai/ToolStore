# ToolStore — Validation & Release Evidence

> Kết quả hiện hành: xem mục **Final Release v1.0.0** bên cuối file. Các mục trước đó là lịch sử tại từng checkpoint, kể cả trạng thái "chờ" tại thời điểm ghi; không dùng chúng thay cho kết luận release. Lịch sử evidence được giữ nguyên.

# Foundation validation — 29/12/2026 (Asia/Ho_Chi_Minh)

Kết quả validation gói M01–M02 ban đầu (lịch sử). Xem kết quả CI M03 ở cuối file.

## Executed, PASS
- JDK Amazon Corretto 25.0.5.1; Apache Maven 3.9.16.
- Actual Maven `clean verify` with project POM and dependencies against the
  official repositories (Maven Central and TU Dresden), all sources compiled,
  including the integration test source.
- Unit test: 2 run, 0 failures, 0 errors, 0 skipped.
- Executable Spring Boot JAR repackaged successfully. Inspected the archive:
  Salespoint 11.0.0, Spring Boot 4.1.1, Bootstrap 5.3.8 and MySQL Connector/J
  9.7.0 present; no H2/Mockito runtime artifact observed.
- JaCoCo 0.8.14 report generated.
- CI YAML parsed and native MySQL shell script passed bash syntax validation.

Last build tail (without machine-specific paths):

```text
Tests run: 2, Failures: 0, Errors: 0, Skipped: 0
spring-boot:4.1.1:repackage
jacoco:0.8.14:report
BUILD SUCCESS
Total time: 15.328 s
Finished at: 2026-12-29T00:01:04+07:00
```

## Pending, not PASS
- Native MySQL 8.4.13 binary and data-directory initialization were successful.
  Server startup was blocked by the validation environment:
  "Can't start server: UNIX Socket : Operation not permitted".
- Consequently the five Spring Boot/MySQL integration cases, real HTTP and
  security-chain behavior, schema creation and end-to-end startup have NOT
  been verified. Run `mvnw.cmd -Pmysql-it clean verify` with the two dedicated
  MySQL schemas as described in README.
- GitHub Actions workflow is supplied but has not run on GitHub yet.
- JAR and build output are deliberately excluded from the ZIP. Rebuild locally.
- Maven/Java runtime trust configuration used for validation is environment
  specific and is NOT included; do not disable certificate validation.

Only the project foundation is delivered. M03 and business use cases are
not implemented, and no 148 business scenarios are claimed to have passed.

---

# M03 — Domain mapping (29/12/2026)

## Căn cứ và ranh giới

- ODD v0.2 §2–3, §6; INV/ORD Method Contracts v0.3 §2.1–2.10;
  CART/SALE Method Contracts v0.4; ACC/PRD v0.1.
- Chỉ INV mapping là mã production. Mapping ACC/PRD/CART/SALE/ORD là
  fixture test; không thay đổi phần nghiệp vụ của thành viên khác.
- Chưa có endpoint, service xử lý hoàn tất nhập/bán, tạo mã phiếu/đơn,
  xử lý phiên, recovery sau restart, kiểm quyền ORD hay UI mới.

## Kiểm chứng

| Phạm vi | Test |
| --- | --- |
| Ngưỡng, trạng thái, bất biến phiếu | InventoryMetadataTest, StockReceiptTest |
| Mặc định EUR và tổng VND từ OrderLine | SalespointVndTest |
| UserAccount/profile, Product subclass, Catalog, lịch giá | SalespointDomainMappingIT |
| Phiếu nhập và native UniqueInventoryItem | SalespointDomainMappingIT |
| ToolStoreOrder, snapshots, PaymentInfo CASH/BANK_TRANSFER, Accountancy, listener | SalespointDomainMappingIT |
| Rollback T2 khi T1 đã commit; thiếu tồn; unique attempt; khóa concurrent | SalespointDomainMappingIT |

Môi trường validation: Amazon Corretto 25.0.5.1, Maven 3.9.16, Salespoint
11.0.0. Chạy `clean verify` bằng cache dependency chính thức đã tải: **BUILD SUCCESS,
12 test chạy, 0 failure, 0 error, 0 skipped** (2 test foundation + 10 test M03).
JAR đóng gói thành công; các fixture chỉ ở test classpath. 10 case MySQL M03
đã biên dịch, chưa chạy local. MySQL 8.4.13 native không khởi động được tại môi trường này vì
`Can't start server: UNIX Socket : Operation not permitted`.
Do đó không đánh dấu các case MySQL PASS từ chạy local.
### GitHub Actions — PASS

- Commit kiểm chứng: `116021ed9cdd945ac73a67c7876bddfd303c6912`.
- Workflow [ToolStore CI — run 52446629593](https://github.com/quannguyen240505-ai/ToolStore/actions/runs/52446629593);
  job `build` đã hoàn tất success ngày 29/12/2026.
- Log xác nhận Java 25.0.5.1, MySQL native 8.4.13, JDBC schema
  `toolstore_test`, `BUILD SUCCESS`.
- 12 unit test PASS (2 foundation + 10 M03).
- 15 MySQL integration test PASS (5 foundation + 10 M03).
- Tổng: **27/27 PASS**, 0 failure, 0 error, 0 skipped.
- Lỗi MySQL 1062 trong log là kết quả mong đợi của test duplicate
  `attemptId` (unique constraint), không phải lỗi build.
- Hai artifact đã xuất: `toolstore-jar`, `test-evidence` (Surefire,
  Failsafe và JaCoCo). Minh chứng D03/D04 ở mức phạm vi M03, không phải
  nghiệm thu toàn bộ đồ án.

PR #1 về develop vẫn cần review độc lập; không tự merge.

Các fixture mapping chưa chứng minh CartMutationReceipt, recovery
PROCESSING qua khởi động lại, chống lặp toàn bộ use case, khóa đầy đủ từng
phân hệ hay security. Các bước đó thuộc implementation của service.

## M03 - Kiểm chứng sau khi xử lý Review (30/12/2026)

- Xử lý các finding về Domain Locking và Test Database Protection trong PR #1.
- Giữ nguyên Business Rules và Method Contracts đã thống nhất.
- Chuẩn hóa MySQL 8.0.45 cho môi trường local và CI.
- Cấu hình Transaction Isolation READ_COMMITTED cho ToolStore.
- Bổ sung Regression Test để kiểm tra dữ liệu dưới khóa và bảo vệ cơ sở dữ liệu kiểm thử.

### Kiểm thử trên máy local - PASS

- Java: Temurin 25.0.2.
- Maven: 3.9.16.
- MySQL: 8.0.45.
- Cơ sở dữ liệu: toolstore_test.
- Lệnh kiểm thử: mvn -Pmysql-it clean verify.
- Unit Test: 14/14 PASS.
- Integration Test: 17/17 PASS.
- Tổng cộng: 31/31 PASS, không có Failure, Error hoặc Skipped.
- BUILD SUCCESS trong 20.831 giây.
- Thời điểm hoàn thành: 00:27:26 ngày 30/12/2026 (UTC+7).

### GitHub Actions

- Đã cố định gói MySQL 8.0.45 native và mã SHA-256.
- Đã kiểm chứng thành công trên Ubuntu 22.04 với MySQL 8.0.45 native.
- Checkpoint: 48966723dd622d2f8e3791fbc989b955d985726a.
- [CI Push - Run 52578282630](https://github.com/quannguyen240505-ai/ToolStore/actions/runs/52578282630): PASS.
- [CI Pull Request - Run 52578292935](https://github.com/quannguyen240505-ai/ToolStore/actions/runs/52578292935): PASS.
- Mỗi lượt kiểm thử: 14 Unit Test + 17 Integration Test = 31/31 PASS.
- Không có Failure, Error hoặc Skipped.
- BUILD SUCCESS; xuất thành công artifact toolstore-jar và test-evidence.
- Quốc đã review độc lập và Approve checkpoint 4896672 trong phạm vi M03.
- PR #1 cần được thành viên khác review trước khi merge vào develop.
## Shared UI Foundation và YAML — Kiểm chứng local (30/12/2026)

### Phạm vi

- Triển khai Shared UI Foundation theo Design System v0.4.
- Bổ sung Main Layout, Auth Layout, Header, Sidebar và
  các Thymeleaf Component dùng chung.
- Kiểm chứng hiển thị giao diện và Dialog trên trình duyệt.
- Chuyển application.properties sang application.yml.
- Chuyển application-test.properties sang application-test.yml.
- Chuẩn hóa quy tắc làm việc và tổ chức Test.
- Không thay đổi Business Rules hoặc Method Contracts.

### Kết quả Regression Test mới nhất

- Môi trường: Spring Tool Suite, Java 25, MySQL 8.0.45.
- Maven Goals: clean verify.
- Maven Profile: mysql-it.
- Unit Test: 14/14 PASS.
- Integration Test: 17/17 PASS.
- Tổng cộng: 31/31 PASS.
- Failure: 0.
- Error: 0.
- Skipped: 0.
- BUILD SUCCESS trong 19.348 giây.
- Thời điểm: 14:16:35 ngày 30/12/2026 (UTC+7).

### Trạng thái tích hợp

- Đã kiểm chứng trên môi trường local.
- Checkpoint đã kiểm chứng: 6a56a77748918b9e416176324d371f75bdbe6b60.
- [CI Push - Run 52704105059](https://github.com/quannguyen240505-ai/ToolStore/actions/runs/52704105059): PASS.
- [CI Pull Request - Run 52704147416](https://github.com/quannguyen240505-ai/ToolStore/actions/runs/52704147416): PASS.
- Mỗi lượt kiểm thử: 14 Unit Test + 17 Integration Test = 31/31 PASS.
- Không có Failure, Error hoặc Skipped.
- GitHub ghi nhận PR #22 ở trạng thái APPROVED tại checkpoint trên.
- Cập nhật hướng dẫn cổng 8081 và bổ sung kiểm thử HTTP cho base.css.
- Regression Test sau Review: 31/31 PASS (14 Unit Test + 17 Integration Test).
- MySQL 8.0.45, database toolstore_test, READ_COMMITTED.
- Không có Failure, Error hoặc Skipped.
- BUILD SUCCESS trong 33.528 giây.
- Hoàn thành lúc 20:41:19 ngày 30/12/2026 (UTC+7).
- Đang chờ CI xác nhận commit xử lý góp ý.
- Chưa merge vào develop.
- Phạm vi kiểm chứng là Shared UI Foundation và Regression Test
  của nền tảng, không phải nghiệm thu toàn bộ nghiệp vụ.

## Issue #5 — Xác thực và quản lý phiên ACC (31/12/2026)

- Nhánh `feat/acc-auth-session` bắt đầu tại `e8e70aa06f8bfbf436a35e77558d02b40aee455d`.
- Chạy `mvnw.cmd -Pmysql-it clean verify` với Java Temurin 25.0.2 và Maven 3.9.16.
  Máy chủ MySQL Community 8.0.45 chạy riêng tại localhost:33306 với schema
  `toolstore_test`, tài khoản test riêng và isolation READ_COMMITTED.
- Lượt triển khai ban đầu **BUILD SUCCESS, 40/40 PASS, 0 failure, 0 error, 0 skipped**.
  Surefire chạy 16 unit test. Failsafe chạy 7 ca ACC trên HTTP/MySQL thật và
  17 ca regression Foundation/Domain Mapping.
- Các ca ACC xác minh username không phân biệt hoa thường, lỗi đăng nhập, CSRF,
  xoay session ID, xóa credential, OWNER kế thừa MANAGER, giới hạn mật khẩu
  tạm, đổi mật khẩu, đăng xuất, thu hồi phiên theo version và sự kiện kết
  thúc phiên ngoài transaction. Ca T2 xác minh khóa tài khoản, đọc lại họ
  tên và từ chối khi trạng thái, role hoặc version không hợp lệ.
- Xác minh cấu hình timeout 1.800 giây. Ca hết hạn dùng timeout 1 giây trong
  phiên test để quan sát Tomcat thực sự vô hiệu phiên và từ chối cookie cũ.
- Đối chiếu UI với source plugin Completion/Rearrange ACC/PRD v0.4 và xác
  minh HTML render qua HTTP. Chưa đối chiếu hình ảnh trực tiếp trên Figma
  do giới hạn lượt đọc MCP.
- Báo cáo nằm trong `target/surefire-reports`, `target/failsafe-reports`
  và `target/site/jacoco/index.html`.

### Final pre-commit review

- Giữ toàn bộ 40 ca ban đầu. Bổ sung 3 ca HTTP cho đăng nhập theo đúng
  username đã chuẩn hóa, đăng xuất khi hồ sơ ACC không còn và thay thuộc tính
  theo dõi trong một phiên vẫn hợp lệ.
- Chạy lại `mvnw.cmd -Pmysql-it clean verify` trên MySQL 8.0.45 với schema
  riêng `toolstore_test`. **BUILD SUCCESS, 43/43 PASS**, gồm 16 unit test và
  27 integration test. 0 failure, 0 error, 0 skipped.
- JaCoCo package ACC ghi nhận 313/341 dòng và 127/174 nhánh được chạy.
- Kiểm tra whitespace với baseline và các file mới đều đạt. Secret scan
  theo mẫu trên 30 file còn tồn tại ghi nhận hai khớp giả, gồm đường dẫn
  đổi mật khẩu và mật khẩu fixture của integration test.
- Giao kèo T2 và sự kiện kết thúc phiên được kiểm chứng ở phía ACC. Việc
  lưu `acceptedSecurityVersion` và xử lý `endOpenForSession` phía SALE
  thuộc Issue #15.

### Review PR #23 — Package ACC và phiên dùng mật khẩu tạm

- Giữ đường dẫn package và chữ ký tích hợp của `AccountContext`,
  `AccountAccessService`, `SessionLifecycleService` và `SessionEndedEvent`.
  Chuyển các lớp triển khai và test sang package theo trách nhiệm.
- Theo phương án đã duyệt cho UC-ACC-03, đổi mật khẩu tạm cập nhật hash,
  cờ `mustChangePassword` và `securityVersion` trong cùng transaction dưới
  khóa tài khoản. Chỉ phiên thực hiện đổi mật khẩu nhận version mới sau commit.
- Ca mới đăng nhập hai phiên, ép MySQL từ chối ghi profile để kiểm tra
  rollback, rồi đổi thành công để xác minh phiên A tiếp tục và phiên B phải
  đăng nhập lại. Ca này cũng kiểm tra đổi mật khẩu thông thường giữ nguyên
  version và hiệu lực của hai phiên.
- Chạy `mvnw.cmd -Pmysql-it clean verify` với Java 25, MySQL 8.0.45 thật
  và schema riêng `toolstore_test`. **BUILD SUCCESS, 44/44 PASS**, gồm
  16 unit test và 28 integration test. 0 failure, 0 error, 0 skipped.

## Issue #6 — Quản lý tài khoản và phân quyền ACC (31/12/2026)

- Nhánh `feat/acc-account-management`, baseline develop
  `aa3d07666393d482c71c2d2da918ec0a59dedb1f`. Đối chiếu UC-ACC-04/05,
  Business Rules v1.3, Method Contracts ACC/PRD v0.3 và ODD v0.3.
  Xem [ma trận truy vết](docs/ACC_ACCOUNT_MANAGEMENT.md).
- `mvnw.cmd -Pmysql-it clean verify` trên Java Temurin 25.0.2, Maven 3.9.16
  và MySQL Community 8.0.45 cô lập, schema riêng `toolstore_test` tại
  `localhost:33306` với isolation `READ_COMMITTED` và `TestDatabaseGuard`.
  **BUILD SUCCESS, 55/55 PASS** trong `01:19 min` (hoàn tất lúc `22:53:14`
  ngày `31/12/2026`, UTC+7): gồm **19 unit test** và **36 integration test**,
  0 failure, 0 error, 0 skipped. Toàn bộ 44 ca regression Issue #5 giữ nguyên
  và đã chạy PASS.
- Bổ sung 3 unit test (`AccountInputValidatorTest`) và 8 integration test
  (`AccountAdministrationIT`) kiểm chứng: khởi tạo OWNER duy nhất, phân quyền
  HTTP/CSRF với OWNER/MANAGER/STAFF và phiên mật khẩu tạm, tạo/sửa tài khoản,
  hai phiên OWNER tạo trùng username đồng thời, khóa/mở khóa/đổi vai trò,
  đặt lại mật khẩu tài khoản hoạt động & khóa, thao tác lặp trả `409` không
  thu hồi phiên, form validation `400` giữ dữ liệu, chặn tiêm trường `username`/`role`,
  truy cập ID không hợp lệ/OWNER trả `404`, rollback bằng `CHECK` tạm trên
  schema test, và fallback `admin-credential-fallback.html` (HTTP `200`,
  `Cache-Control: no-store`) khi tạo/reset đã commit nhưng truy vấn nạp lại
  danh sách trong `showCredential()` thất bại.
- Giữ nguyên `recheckForWrite(ctx): void`, cấu hình CI, dependency và
  `TestDatabaseGuard`.
- Quân đã xác nhận đồng ý hai điểm: (1) chuẩn hóa email trim/lowercase và
  SĐT Việt Nam 10 chữ số (`+84` → `0`); (2) bản sửa tối thiểu hai biểu thức
  `links.get(key)` trong fragment `nav-item.html` (Shared UI).
- Giao diện đối chiếu source plugin Completion/Rearrange v0.4 và render
  qua HTTP. Chưa đối chiếu hình ảnh trực tiếp trên canvas Figma vì giới
  hạn lượt đọc MCP. Code review và tích hợp vào develop đang chờ.

## Issue #7 — Quản lý danh mục sản phẩm PRD (01/01/2027)

- Nhánh `feat/prd-product-catalog`, baseline `develop`
  `bb32744c7ff1c448f74bedcfd237faf2ac66a606` (sau khi PR #24 đã merge).
  Đối chiếu UC-PRD-01/02, Business Rules v1.3, Method Contracts ACC/PRD v0.3,
  ODD v0.3 và UI/UX v0.4. Xem [ma trận truy vết](docs/PRD_PRODUCT_CATALOG.md).
- `mvnw.cmd -Pmysql-it clean verify` trên Java Temurin 25.0.2, Maven 3.9.16
  và MySQL Community 8.0.45 cô lập, schema riêng `toolstore_test` tại
  `localhost:33306` với isolation `READ_COMMITTED` và `TestDatabaseGuard`.
  **BUILD SUCCESS, 65/65 PASS** trong `01:13 min` (hoàn tất lúc `07:51:22`
  ngày `01/01/2027`, UTC+7): gồm **26 unit test** và **39 integration test**,
  0 failure, 0 error, 0 skipped. Toàn bộ 55 ca regression Issue #5/#6/M03
  giữ nguyên và đã chạy PASS.
- Bổ sung 7 unit test (`ToolProductTest`, `ProductInputValidatorTest`,
  `ProductImageStorageTest`) và 3 integration test tổng hợp trên MySQL thật
  (`ProductCatalogIT`) kiểm chứng: giao kèo `ProductCatalogService`
  (`getProduct`, `isActive`, `getSaleProduct`, `lockProducts` theo
  `Comparator.comparing(ProductIdentifier::toString)` và khóa đồng thời MySQL),
  danh sách/tìm kiếm cơ bản & nâng cao `AND`, phân quyền OWNER/MANAGER/STAFF
  và phiên mật khẩu tạm, tạo/sửa/ngừng/kích hoạt bảo toàn SKU/giá/tồn/ngưỡng,
  khởi tạo tồn `0` + ngưỡng mặc định `5` nguyên tử, validate ảnh thật ngoài JAR
  và rollback xóa sạch sản phẩm cùng ảnh mồ côi khi khởi tạo tồn thất bại.
- JaCoCo package `product`: `589/699` dòng (`84.3%`), `257/436` nhánh (`58.9%`).
- Giữ nguyên `recheckForWrite(ctx): void`, `TestDatabaseGuard`, `pom.xml`, CI
  và toàn bộ package `inventory` (dùng adapter nội bộ `ProductStockGateway`
  chờ Quân triển khai `InventoryService` ở Issue #9).
- Cập nhật tối thiểu cấu hình test-only `DomainMappingConfiguration` để gỡ
  `CHECK` constraint tự sinh trên cột `dtype` của bảng `product` trong
  `toolstore_test` giúp fixture M03 `M03_TOOL_PRODUCT` cùng tồn tại với
  `ToolProduct` (không thay đổi assertion nào trong `SalespointDomainMappingIT`).
- Không triển khai trước chức năng cập nhật giá theo lịch (thuộc Issue #8).
  Code review và tích hợp vào `develop` đang chờ.

### Review PR #25 — Kiểm chứng xử lý góp ý

- Thống nhất chỉ hỗ trợ ảnh PNG, JPEG và GIF (bỏ WEBP, giữ nguyên giới hạn
  1 MB). Xác thực toàn bộ nội dung ảnh tải lên trong `ProductImageStorage`
  bằng `ImageIO.read(...)` (kiểm tra `width > 0 && height > 0`), từ chối tệp
  chỉ có magic bytes, tệp bị cắt cụt hoặc ảnh WEBP; đồng bộ giao diện
  `form.html` và thông báo validation.
- Sửa `deleteOrphanOnRollback(String)` chỉ xóa tệp ảnh mới tạo khi
  `TransactionSynchronization.afterCompletion(int)` nhận đúng trạng thái
  `STATUS_ROLLED_BACK`, giữ nguyên tệp khi trạng thái là `STATUS_UNKNOWN`.
- Đổi header `GET /products/{id}/image` trong `ProductBrowseController` sang
  `Cache-Control: no-store` để tránh lưu đệm cục bộ ảnh bảo vệ sau đăng xuất
  hoặc thu hồi phiên.
- Bổ sung kiểm tra `SELECT DATABASE(), CURRENT_USER()` trong cấu hình
  test-only `DomainMappingConfiguration` trước khi gỡ `CHECK` constraint cột
  `dtype` trên `toolstore_test`.
- Bổ sung kiểm thử đơn vị và tích hợp cho tệp ảnh cắt cụt (HTTP `400`),
  từ chối ảnh WEBP, `STATUS_UNKNOWN` vs `STATUS_ROLLED_BACK`, và header
  `Cache-Control: no-store`.
- Chạy lại `mvnw.cmd -Pmysql-it clean verify` với Java Temurin 25.0.2,
  Maven 3.9.16 và MySQL Community 8.0.45 cô lập (`toolstore_test`,
  `READ_COMMITTED`): **BUILD SUCCESS, 67/67 PASS** trong `01:12 min`
  (hoàn tất lúc `17:10:55` ngày `01/01/2027`, UTC+7), gồm **28 unit test**
  và **39 integration test**, 0 failure, 0 error, 0 skipped.
- JaCoCo package `product`: `593/713` dòng (`83.2%`), `261/426` nhánh (`61.3%`).


## Issue #9 — Inventory Foundation và Shared UI (01/01/2027)

### Phạm vi triển khai

- Batch06: truy vấn tồn kho, tìm kiếm, phân trang và danh sách cảnh báo.
- Phân quyền OWNER/MANAGER/STAFF đối với dữ liệu tồn kho.
- Tích hợp PRD thông qua InventoryProductLookup, tránh phụ thuộc vòng giữa các module.
- Kiểm chứng kiến trúc bằng ToolStoreArchitectureTest.
- Batch07: cải tiến Login, Home và Error 403 theo Design System v0.4.
- Tái sử dụng Shared UI Component hiện có.
- Chuẩn hóa Comment/Javadoc tiếng Việt.
- Giữ nguyên Business Rules và các chữ ký Method Contract tích hợp hiện có.

### Kiểm chứng local — PASS

- Java: 25.0.4.1.
- Maven: 3.9.16.
- Spring Boot: 4.1.1.
- Salespoint: 11.0.0.
- MySQL: 8.0.45.
- Database: toolstore_test.
- Transaction Isolation: READ_COMMITTED.
- Maven Goals: clean verify.
- Maven Profile: mysql-it.
- Unit và Architecture Test: 39/39 PASS.
- Integration Test: 47/47 PASS.
- Tổng cộng: **86/86 PASS**.
- Failure: 0.
- Error: 0.
- Skipped: 0.
- BUILD SUCCESS.
- JaCoCo Report và JAR Packaging: PASS.

### Browser QA

- Kiểm tra Login, Home và Error 403.
- Kiểm tra Inventory List, tìm kiếm, cảnh báo và chi tiết tồn kho.
- Kiểm tra giao diện và giới hạn quyền OWNER/MANAGER/STAFF.
- Phát hiện lỗi hiển thị Stock Badge tại PRD List/Detail.
  Đã chuyển thành viên phụ trách PRD xử lý trong PR #27.

### Pre-commit và giới hạn nghiệm thu

- Baseline trước Batch06/07: 737b179.
- Git Diff Check: PASS.
- Basic Secret Scan: PASS.
- 25 file source và test đã được kiểm tra danh sách Stage.
- Chưa kiểm chứng CI cho checkpoint mới.
- Chưa tích hợp PR #27 — Product Pricing.
- Chưa nghiệm thu tích hợp CART/SALE.
- Stock Threshold Management và Stock Receipt chưa hoàn thành.
- Cần đồng bộ tài liệu thiết kế với InventoryQueryService
  và InventoryProductLookup trước nghiệm thu cuối.
- Không tuyên bố hoàn thành toàn bộ Issue #9.

## Issue #8 — Quản lý giá sản phẩm PRD (01/01/2027)

- Nhánh `feat/prd-product-pricing`, baseline `develop`
  `7d96852b5ae60451f559ea1c2b12573db47a1719` (sau khi PR #25 và PR #26 đã merge).
  Đối chiếu UC-PRD-03, Business Rules v1.3, Method Contracts ACC/PRD v0.3
  (§5.3, §5.5, §6.3–6.4, §7.1–7.3), ODD v0.3 và UI/UX v0.4.
  Xem [ma trận truy vết](docs/PRD_PRODUCT_PRICING.md).
- `mvnw.cmd -Pmysql-it clean verify` trên Java Temurin 25.0.2, Maven 3.9.16
  và MySQL Community 8.0.45 cô lập, schema riêng `toolstore_test` tại
  `localhost:33306` với isolation `READ_COMMITTED` và `TestDatabaseGuard`.
  **BUILD SUCCESS, 75/75 PASS** trong `02:27 min` (hoàn tất lúc `19:08:24`
  ngày `01/01/2027`, UTC+7): gồm **33 unit test** và **42 integration test**,
  0 failure, 0 error, 0 skipped. Toàn bộ 67 ca regression Issue #5/#6/#7/M03
  giữ nguyên và đã chạy PASS.
- Bổ sung 5 unit test (`PriceChangeTest`, `PriceServiceTest`) và 3 integration
  test tổng hợp trên MySQL thật (`ProductPricingIT`) kiểm chứng: đặt lịch giá
  nguyên dương VND hiệu lực `00:00` ngày kế tiếp theo `Asia/Ho_Chi_Minh`, cập
  nhật nhiều lần trong ngày chọn revision cuối, từ chối giá trống/0/âm/thập
  phân/vượt `long` (`400`) giữ nguyên giá chờ hợp lệ cũ, giữ nguyên
  `Product.getPrice()`, đọc giá qua `ProductCatalogService.getSaleProduct(pid, asOf)`
  trước/đúng `00:00` và bảo toàn giá `confirmedAt` qua `00:00` dưới `lockProducts`,
  phân quyền OWNER/MANAGER vs STAFF (`403` và ẩn giá chờ), phiên mật khẩu tạm,
  CSRF, chặn tiêm tham số `effectiveAt`, khóa `ACC -> PRD` tuần tự hóa cập nhật
  đồng thời, và rollback `503` khi lỗi DB.
- JaCoCo package `product`: `756/880` dòng (`85.9%`), `295/464` nhánh (`63.6%`).
- Giữ nguyên chữ ký `ProductCatalogService`, `ProductSnapshot`,
  `recheckForWrite(ctx): void`, `TestDatabaseGuard`, `pom.xml`, CI và các
  phân hệ khác. Code review và tích hợp vào `develop` đang chờ.

### Review PR #27 — Ổn định kiểm thử qua `00:00`, chuẩn hóa Comment/Javadoc và sửa Stock Badge UI

- Bổ sung `@TestConfiguration` cô lập (`TestClock` cố định theo `Asia/Ho_Chi_Minh`)
  trong `ProductPricingIT`, thay toàn bộ mốc `Instant.now()` bằng `testClock.instant()`
  để tránh flake khi chạy qua `00:00`, đồng thời kiểm chứng chuyển giá trực tiếp
  qua HTTP tại `23:59:59.999+07:00` (cả MANAGER và STAFF: STAFF vẫn thấy giá cũ,
  không thấy giá chờ) và đúng `00:00:00.000+07:00` cho cả MANAGER và STAFF.
- Sửa lỗi hiển thị đồng thời 3 Stock Badge (`Bình thường`, `Tồn thấp`, `Hết hàng`)
  trong `templates/product/list.html` và `templates/product/detail.html` bằng cách
  chuyển điều kiện ra `<th:block th:switch>` bọc `<span th:replace>`, giữ nguyên
  Shared Badge Component; bổ sung ca kiểm thử 3 trạng thái `NORMAL`, `LOW`,
  `OUT_OF_STOCK` trên cả List và Detail trong `ProductCatalogIT`.
- Chuẩn hóa toàn bộ Comment/Javadoc trong phạm vi PR #27 sang tiếng Việt, giữ
  nguyên thuật ngữ kỹ thuật tiếng Anh; giữ nguyên `account.domain.AccountRoles`
  theo thống nhất để tránh trùng lặp khi tích hợp INV.
- Browser QA trên bản build mới (`http://127.0.0.1:8081`, MySQL 8.0.45 `toolstore_dev`
  cô lập): xác minh trực quan trên List và Detail rằng `SP-001` (`NORMAL`, 25) chỉ
  hiển thị 1 badge `Bình thường`, `SP-002` (`LOW`, 3) chỉ hiển thị 1 badge `Tồn thấp`,
  `SP-003` (`OUT_OF_STOCK`, 0) chỉ hiển thị 1 badge `Hết hàng`, và luồng modal
  **Cập nhật giá bán** (lỗi `0` trả HTTP `400` + hợp lệ `135000` ghi giá chờ
  `135.000 ₫` hiệu lực `00:00` ngày kế tiếp, giữ nguyên giá hiện hành `120.000 ₫`).
- Chạy lại `mvnw.cmd -Pmysql-it clean verify` (Java 25.0.2, MySQL 8.0.45 cô lập
  `toolstore_test`, `READ_COMMITTED`): **BUILD SUCCESS, 76/76 PASS** trong
  `01:29 min` (hoàn tất lúc `21:53:14` ngày `01/01/2027`, UTC+7), gồm **33 unit test**
  và **43 integration test**, 0 failure, 0 error, 0 skipped.
- JaCoCo package `product`: `756/880` dòng (`85.9%`), `295/464` nhánh (`63.6%`).

## Tich hop PR #27 vao INV - 01/01/2027

### Checkpoint

- INV baseline: `206aea2`.
- PRD Pricing: `fb67489`.
- Develop merge checkpoint: `9cf3cdb`.
- Đã giải quyết conflict VALIDATION.md, giữ evidence hai nhánh.
- Đồng bộ AccountRoles về package account.
- Bảo toàn InventoryProductLookup và PriceService.

### Kiểm thử tự động

- Maven: clean verify, profile mysql-it.
- Java 25.0.4.1, Maven 3.9.16.
- Spring Boot 4.1.1, MySQL 8.0.45.
- Unit và Architecture Test: 44/44 PASS.
- Integration Test: 51/51 PASS.
- Tổng cộng: 95/95 PASS.
- Failures: 0, Errors: 0, Skipped: 0.
- Architecture Test, JAR Packaging, JaCoCo: PASS.
- BUILD SUCCESS.

### Browser QA

- OWNER: Home, Sidebar, Product List, Product Detail và Inventory hiển thị đúng.
- OWNER: ghi nhận giá chờ 160.000 đ, giữ giá hiện hành 150.000 đ.
- Giá chờ có hiệu lực từ 00:00 ngày 02/01/2027.
- MANAGER: thấy giá hiện hành, giá chờ, nút cập nhật giá, ngưỡng và cảnh báo tồn kho.
- STAFF: chỉ thấy giá hiện hành, số lượng và trạng thái tồn kho.
- STAFF: không hiển thị giá chờ, nút cập nhật giá, ngưỡng, thời gian cập nhật và cảnh báo.
- Giao diện Error 403 hiển thị đúng Shared UI.
- Stock Badge OUT_OF_STOCK hiển thị đúng trên List và Detail.
- NORMAL và LOW đã được kiểm thử tự động.
- PRD và INV hiển thị nhất quán dữ liệu SP-001.

### Trạng thái bàn giao

- CI của INV baseline 206aea2: SUCCESS, run 53154885153.
- PR #27 đã merge vào develop.
- Remote CI của checkpoint tích hợp: chưa xác minh.
- Batch08 Stock Threshold Management: chưa triển khai.
- Issue #9 chưa đóng.
- Issue #10 Stock Receipt chưa hoàn thành.
- Chưa nghiệm thu tích hợp CART/SALE.

## Batch08 - Stock Threshold Management

- Ngày nghiệm thu: 01/01/2027.
- Baseline: 8c96d45.
- Phạm vi: UC-INV-04, INV-13, INV-14, INV-15.
- Method Contracts INV/ORD v0.3.
- Thứ tự khóa: Account, Product, Stock, Metadata.

### Kiểm thử tự động

- Java 25, Maven 3.9.16, MySQL 8.0.45.
- Full Regression trên STS: 99/99 PASS.
- Unit và Architecture Test: 44/44 PASS.
- Integration Test: 55/55 PASS.
- InventoryQueryIT: 6/6 PASS.
- Failures: 0; Errors: 0; Skipped: 0.
- BUILD SUCCESS: 54.881 giây.

### Browser QA

- OWNER cập nhật ngưỡng SP-001 từ 5 thành 10: PASS.
- Số lượng tồn giữ nguyên bằng 0: PASS.
- Trình duyệt từ chối ngưỡng âm -1: PASS.
- MANAGER cập nhật ngưỡng từ 10 về 5: PASS.
- STAFF không thấy chức năng thiết lập ngưỡng: PASS.
- Trạng thái OUT_OF_STOCK được giữ nguyên.
- Danh sách cảnh báo hiển thị đúng sản phẩm.

### Trạng thái bàn giao

- Batch08 đã qua kiểm thử cục bộ.
- Remote CI của Batch08 chưa được xác minh tại thời điểm ghi.
- Stock Receipt và Order Management chưa nghiệm thu.
- Chưa merge nhánh INV vào develop.

## Issue #10 - Stock Receipt - 01/01/2027

- Baseline: 9ff4e2e (PR #28).
- Phạm vi: UC-INV-02, UC-INV-03 và FR-06.
- Quản lý phiếu nhập nháp, thêm, sửa, xóa dòng sản phẩm.
- Xác nhận phiếu nhập và cập nhật tồn kho.
- Tra cứu lịch sử và chi tiết phiếu đã hoàn tất.
- Phân quyền OWNER, MANAGER và STAFF.
- Kiểm tra Rollback trên MySQL thực.
- Hotfix ProductIdentifier đã được kiểm thử lại.

### Kết quả kiểm thử

- Unit và Architecture Test: 44/44 PASS.
- Integration Test: 60/60 PASS.
- Tổng cộng: 104/104 PASS.
- Failures: 0; Errors: 0; Skipped: 0.
- InventoryQueryIT: 11/11 PASS.
- Maven clean verify: BUILD SUCCESS.
- MySQL 8.0.45, Java 25, Maven 3.9.16.
- JaCoCo: phân tích 92 classes.

### Kiểm thử trình duyệt

- OWNER: nhập hàng, kiểm tra tồn kho và lịch sử.
- SP-001: tồn kho từ 0 lên 25.
- SP-002: tồn kho từ 0 lên 15.
- Tổng lượng nhập: 40 đơn vị.
- Cảnh báo tồn kho giảm về 0.
- Lọc lịch sử theo sản phẩm hoạt động.
- MANAGER: truy cập phiếu nháp và chi tiết phiếu.
- STAFF: chỉ xem thông tin tồn kho được phép.
- STAFF truy cập lịch sử nhập hàng bị từ chối.

### Giới hạn nghiệm thu

- Chưa xác nhận CI của commit Stock Receipt.
- Chưa nghiệm thu tích hợp đầy đủ CART/SALE và ORD.
- Chưa kết luận hoàn tất EX03 sau giao dịch bán hàng.

## Issue #18 — Kiểm thử hồi quy ACC/PRD (02/01/2027)

- Nhánh `test/acc-prd-regression`, đã merge `origin/develop`
  `393b10d82634e939fe09c3bf75a5f6ed3f661cfb` (sau khi PR #23–#28 và PR #30
  Stock Receipt đã merge, giữ trọn toàn bộ evidence của Issue #10 ở trên).
  Xem [báo cáo truy vết hồi quy](docs/ACC_PRD_REGRESSION.md).
- Bổ sung bộ kiểm thử hồi quy liên phân hệ và ngoại lệ
  `src/test/java/vn/edu/qnu/toolstore/integration/AccPrdRegressionIT.java`
  (3 ca tổng hợp trên MySQL 8.0.45 thật), không chỉnh sửa mã production,
  Method Contracts, Business Rules, `pom.xml`, CI hay `TestDatabaseGuard`.
- Đã xử lý đủ 04 góp ý review PR #29:
  1. Cố định `Clock` (`FixedClockConfig` theo `Asia/Ho_Chi_Minh`) cho kiểm thử
     giá chờ chống lệ thuộc mốc `00:00`.
  2. Kiểm chứng Reset Password thu hồi phiên bằng một phiên `MANAGER` mới độc lập.
  3. Không bỏ qua lỗi `IOException` khi dọn tệp ảnh trong `@AfterEach` (vẫn bảo
     đảm dọn sạch dữ liệu DB trong `finally`).
  4. Dùng mã SKU fixture duy nhất cho mọi ca kiểm thử kể cả ca tải ảnh WEBP.
- `mvnw.cmd -Pmysql-it clean verify` trên Java Temurin 25.0.2, Maven 3.9.16
  và MySQL Community 8.0.45 cô lập (`toolstore_test`, `READ_COMMITTED`):
  **BUILD SUCCESS, 107/107 PASS** trong `01:21 min` (hoàn tất lúc `00:01:47`
  ngày `02/01/2027`, UTC+7): gồm **44 unit & architecture test** và
  **63 integration test**, 0 failure, 0 error, 0 skipped. Toàn bộ 104 ca trên
  `develop` `393b10d` giữ nguyên và đều PASS.
- `ToolStoreArchitectureTest`: PASS (xác nhận không phụ thuộc vòng và đúng
  ranh giới Spring Modulith).
- JaCoCo coverage (`92` lớp):
  - `account`: `702/744` dòng (`94.4%`), `235/304` nhánh (`77.3%`).
  - `product`: `743/865` dòng (`85.9%`), `294/458` nhánh (`64.2%`).
  - `inventory`: `601/646` dòng (`93.0%`), `188/238` nhánh (`79.0%`).
  - Toàn hệ thống hiện có: `2.053/2.262` dòng (`90.8%`), `717/1.000` nhánh (`71.7%`).
- Giới hạn nghiệm thu: phạm vi kiểm chứng là ACC, PRD và bảo toàn toàn bộ bộ
  kiểm thử INV hiện có trên `develop` `393b10d`. Các phân hệ CART/SALE
  (#11–#15, #20), ORD (#16–#17, #19) và System Integration Test (#21) chưa
  nằm trong phạm vi thực thi của Issue #18 và giữ trạng thái chờ tới khi tích
  hợp đầy đủ trên `develop`.

## Issue #16-17 - Order Management - 02/01/2027

### Phạm vi

- UC-ORD-01: Lịch sử bán hàng.
- UC-ORD-02: Chi tiết đơn hàng.
- UC-ORD-03: Tra cứu đơn hàng bằng mã.
- ORD-08: Giới hạn lượt tra cứu.
- Tích hợp dữ liệu đơn hàng từ SALE theo Named Interface.
- Phân quyền OWNER, MANAGER và STAFF.
- Không bổ sung thao tác sửa, huỷ hoặc xoá đơn hàng.

### Checkpoint và môi trường

- Branch: feat/order-management.
- Baseline HEAD: 71a090a.
- Develop tích hợp CART/SALE: 3bf5e5c (PR #32).
- Working tree đã áp dụng ORD-17C.
- Java 25, Maven 3.9.16, MySQL 8.0.45.
- Maven clean verify, profile mysql-it.

### Kết quả kiểm thử

- Unit và Architecture Test: 145/145 PASS.
- MySQL Integration Test: 124/124 PASS.
- Full Regression: 269/269 PASS.
- Failures: 0; Errors: 0; Skipped: 0.
- OrderQueryIT: 1/1 PASS.
- OrderLookupRateLimiterTest: 2/2 PASS.
- ToolStoreArchitectureTest: 1/1 PASS.
- CartSaleRouteIT: 2/2 PASS.
- SaleAccountHandoffIT: 20/20 PASS.
- Chrome QA: CASH và BANK_TRANSFER PASS.
- Maven BUILD SUCCESS trong 01 phút 22 giây.
- Hoàn thành: 14:08:21 ngày 02/01/2027.

### Code Coverage

JaCoCo phân tích 163 lớp:

- Instruction Coverage: 91.40%.
- Branch Coverage: 71.91%.
- Line Coverage: 91.32%.
- Complexity Coverage: 70.56%.
- Method Coverage: 94.59%.
- Class Coverage: 99.39%.

Các tỷ lệ trên thuộc toàn bộ ứng dụng tại checkpoint
kiểm thử, không phải độ bao phủ riêng module ORD.

### Kiểm thử tích hợp và chất lượng mã nguồn

- Kiểm chứng quyền xem lịch sử, tra cứu và chi tiết đơn.
- Kiểm chứng bảo toàn dữ liệu snapshot của đơn hàng.
- Kiểm chứng giới hạn lượt tra cứu và phân trang.
- Kiểm chứng luồng bán hàng tiền mặt và chuyển khoản.
- Kiểm chứng Fault Injection và Rollback qua bộ test SALE.
- Chuẩn hóa 17 file trong ORD-17C.
- Không tái hiện lỗi Windows Chrome Cleanup ở lần chạy cuối.
- Full Regression sau chuẩn hóa code: PASS.

### Trạng thái bàn giao

- Local Implementation: PASS.
- Local Full Regression: PASS.
- Local Browser QA: đã kiểm chứng.
- Remote CI và Pull Request ORD: chờ thực hiện.
- System Integration Acceptance: chờ thực hiện.
- Crash/Restart Recovery trên JVM thực: chờ kiểm chứng.
- Final Release Acceptance: chưa kết luận.

Tài liệu chi tiết: docs/ORD_ORDER_QUERY.md.

## SYS-21 - System Integration Acceptance

Ngày nghiệm thu: 02/01/2027.

### Checkpoint

- Issue: #21.
- Branch: `test/system-integration-acceptance`.
- Baseline: `6f6c27b406f56f60d2f5783f868a0d7c69699c05`.
- PR #34 đã merge vào develop.
- Develop CI: 269/269 PASS.

### Final Regression

| Nhóm kiểm thử | Tổng | PASS | Failures | Errors | Skipped |
|---|---:|---:|---:|---:|---:|
| Unit Test | 145 | 145 | 0 | 0 | 0 |
| Integration Test | 125 | 125 | 0 | 0 | 0 |
| Tổng cộng | 270 | 270 | 0 | 0 | 0 |

- Surefire: 37 suites.
- Failsafe: 21 suites.
- Maven clean verify, profile mysql-it: BUILD SUCCESS.
- Chrome E2E: CASH và BANK_TRANSFER PASS.
- Architecture Verification: PASS.

### Kiểm thử đồng thời INV và SALE

Test bổ sung:

`SaleAccountHandoffIT.concurrentReceiptAndSalePreserveStockAndCommittedRecords`

- Tồn kho ban đầu: 5.
- Nhập thêm: 10.
- Bán: 2.
- Tồn kho cuối: 13.
- Phiếu nhập và Checkout đều COMPLETED.
- Đúng một đơn hàng và một khoản thanh toán.
- Giỏ hàng được làm rỗng sau khi bán.
- Không thay đổi Production Code, Schema hoặc Dependency.

### Runtime và Persistence

- Executable JAR chạy độc lập trên Java 25 và MySQL.
- Hibernate Schema Validation thành công.
- Kiểm tra thủ công sau khi khởi động lại ứng dụng:
  ACC, PRD, INV, CART, SALE và ORD đều bảo toàn dữ liệu
  trong phạm vi dữ liệu demo đã đối chiếu.
- Không sử dụng Database kiểm thử để chạy demo.

### Evidence

- RegressionSummary.json.
- Surefire và Failsafe XML Reports.
- cart-sale-chrome.log.
- Concurrency Diff.
- Runtime Restart Evidence.
- SHA256 của JAR sau Final Regression:
  `7B132A719FE32F918CDB6F75F339B4A7DD9A383685B66F3B8C153FB456EE8510`.

### Giới hạn và trạng thái bàn giao

- Local System Integration Acceptance: PASS.
- Requirements Traceability: đã liên kết yêu cầu cấp hệ thống
  với các Test Class và Test Method tiêu biểu.
- Chưa xác nhận riêng lẻ toàn bộ 93 Business Rules
  và 148 Scenario chỉ từ kết quả Regression.
- Runtime Persistence là kiểm thử thủ công sau restart,
  không thay thế kiểm thử crash recovery toàn diện.
- Final Pull Request, Remote CI và Review: chờ thực hiện.
- Final Release Acceptance: chưa kết luận.

## Final Release v1.0.0 — 02/01/2027 (Asia/Ho_Chi_Minh)

### Release gate và baseline

- [PR #36](https://github.com/quannguyen240505-ai/ToolStore/pull/36): develop → main, Merge Commit thành công.
- Develop checkpoint: `b1ce69d48049f7fdeac958fd56c0ca94b35d610f`.
- Independent review: Bùi Minh Quốc (`buiminhquoc2004-collab`) APPROVED checkpoint trên lúc 16:52 (UTC+7).
- Main checkpoint đã nghiệm thu: `d7b90d9815974c8d15cb803898fb37d698902675`.
- [GitHub Compare](https://github.com/quannguyen240505-ai/ToolStore/compare/b1ce69d48049f7fdeac958fd56c0ca94b35d610f...d7b90d9815974c8d15cb803898fb37d698902675): 0 file khác biệt (so sánh develop với main sau merge), ahead 2, behind 0; không khẳng định đã đối chiếu trực tiếp tree SHA.
- Version v1.0.0 là nhãn bàn giao đồ án, POM giữ `0.0.1-SNAPSHOT`. Theo quyết định nhóm trưởng, không yêu cầu Git tag. Các cập nhật chỉ tài liệu sau release không thay thế checkpoint mã nguồn đã nghiệm thu.

### CI và kiểm thử

| Checkpoint | Workflow | Kết quả |
| --- | --- | --- |
| Develop | [53276921231](https://github.com/quannguyen240505-ai/ToolStore/actions/runs/53276921231) | SUCCESS |
| Release PR | [53280498746](https://github.com/quannguyen240505-ai/ToolStore/actions/runs/53280498746) | SUCCESS |
| Main | [53285241334](https://github.com/quannguyen240505-ai/ToolStore/actions/runs/53285241334) | SUCCESS |

Main CI job [165016991624](https://github.com/quannguyen240505-ai/ToolStore/actions/runs/53285241334/job/165016991624) checkout đúng `d7b90d9815974c8d15cb803898fb37d698902675`. Log tổng kết:

```text
Tests run: 145, Failures: 0, Errors: 0, Skipped: 0
CHROME QA PASS: hai luồng bán hàng thật, 4 dialog, tiền thiếu, chuyển khoản, giỏ rỗng
Tests run: 125, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

| Loại kiểm thử | Tổng | PASS | Failure | Error | Skipped |
| --- | ---: | ---: | ---: | ---: | ---: |
| Unit & Architecture | 145 | 145 | 0 | 0 | 0 |
| MySQL Integration | 125 | 125 | 0 | 0 | 0 |
| Tổng | 270 | 270 | 0 | 0 | 0 |

JDK 25, Maven Wrapper 3.9.16, MySQL native 8.0.45; cấu hình CI và profile `mysql-it` trong source. Job build thành công, bước xuất JAR và test/coverage evidence đều SUCCESS. Chrome E2E đã nằm trong phạm vi kiểm thử tích hợp, không cộng thêm vào tổng 270. Artifact `toolstore-jar` và `test-evidence` tại run Main CI là nguồn tải minh chứng (có thời hạn lưu). Chỉ sử dụng số liệu JaCoCo từ artifact đúng checkpoint khi lập báo cáo; không sao chép tỷ lệ ORD hoặc checkpoint trung gian thành coverage cuối.

### Kết luận và giới hạn

- Final Release code: PASS theo independent review, CI và so sánh file giữa checkpoint develop/main.
- Kiểm thử runtime/persistence sau restart đã được nhóm ghi nhận thủ công tại SYS-21; không phải kiểm thử crash recovery giữa transaction.
- 270 test PASS không chứng minh từng Scenario (148) hoặc Business Rule (93) đã được chạy độc lập. Traceability và mức evidence trực tiếp/gián tiếp/còn thiếu cần trình bày riêng trong 07. Testing và báo cáo.
- Không phát hành ra môi trường production hoặc triển khai thêm nghiệp vụ. Không thay đổi mã nghiệp vụ, cấu hình, dependency hay schema để cập nhật tài liệu.
