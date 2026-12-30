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
