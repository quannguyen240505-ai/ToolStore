# Issue #18 — Kiểm thử hồi quy ACC/PRD

Baseline `develop` `393b10d82634e939fe09c3bf75a5f6ed3f661cfb` (sau khi PR #23–#28 và PR #30 Stock Receipt đã merge). Nhánh `test/acc-prd-regression`.

## Phạm vi kiểm thử hồi quy

- **Xác thực và phân quyền (FR-01, FR-02; UC-ACC-01..03; ACC-01..15):**
  `AccountRolesTest` (2), `AccountSessionIT` (11), `AccPrdRegressionIT`.
- **Quản lý tài khoản và vòng đời phiên (FR-01, FR-02; UC-ACC-04..05; ACC-01..15):**
  `AccountInputValidatorTest` (3), `AccountAdministrationIT` (8), `AccPrdRegressionIT`.
- **Danh mục sản phẩm, tìm kiếm nâng cao và quản lý giá (FR-03, FR-04, EX-04; UC-PRD-01..03; PRD-01..11):**
  `ToolProductTest` (2), `ProductInputValidatorTest` (3), `ProductImageStorageTest` (4), `PriceChangeTest` (2), `PriceServiceTest` (3), `ProductCatalogIT` (4), `ProductPricingIT` (3), `AccPrdRegressionIT`.
- **Tích hợp liên phân hệ ACC–PRD–INV và trường hợp ngoại lệ (`AccPrdRegressionIT` — 3 ca tổng hợp mới):**
  1. `synchronizesProductLifecycleWithInventoryAlertsThresholdAndStaffVisibility`: tạo sản phẩm qua PRD khởi tạo tồn `0`/ngưỡng `5` qua `InventoryStockAccess`, hiển thị cảnh báo `Hết hàng` trên INV cho MANAGER, giới hạn STAFF (`403` `view=alert`), đồng bộ trạng thái `Bình thường` / `Tồn thấp` giữa PRD và INV khi đổi tồn và đổi ngưỡng (`POST /inventory/{id}/threshold`), ngừng kinh doanh ẩn khỏi STAFF ở cả PRD/INV và chặn đổi ngưỡng (`409 Conflict`, INV-15), kích hoạt lại tự đánh giá lại cảnh báo theo tồn/ngưỡng hiện hành.
  2. `enforcesRoleDowngradeAndPasswordResetRestrictionsAcrossAccPrdAndInv`: hạ vai trò `MANAGER -> STAFF` thu hồi phiên cũ xuyên toàn bộ route PRD/INV (`302 /login?expired`), đăng nhập lại với quyền STAFF bị chặn `403` mọi thao tác quản trị; nâng lại `MANAGER`, mở phiên `MANAGER` mới hợp lệ rồi đặt lại mật khẩu để kiểm chứng trực tiếp Reset Password thu hồi phiên đang hoạt động và bắt buộc đổi mật khẩu tạm (`302 /account/password?restricted`) trên mọi route PRD/INV cho tới khi đổi xong.
  3. `preservesPendingPriceOnProductEditAndHandlesSearchAndUploadExceptions`: dùng `FixedClockConfig` cố định theo múi giờ cửa hàng, sửa thông tin sản phẩm bảo toàn SKU, giá hiện hành và giá chờ `PriceChange` (MC §6.2); lọc nâng cao `EX-04` loại sản phẩm thiếu thuộc tính tùy chọn (`dimension`/`specifications`); trạng thái lọc không hợp lệ trả `400`; tải ảnh WEBP với mã SKU fixture duy nhất trả `400` không để lại tệp mồ côi; ảnh trả header `Cache-Control: no-store`; `@AfterEach` không bỏ qua lỗi dọn tệp ảnh.

## Kết quả thực thi trên MySQL 8.0.45 thật

- Lệnh: `mvnw.cmd -Pmysql-it clean verify` (Java Temurin 25.0.2, Maven 3.9.16, MySQL 8.0.45 cô lập `toolstore_test`, `READ_COMMITTED`, `TestDatabaseGuard`).
- **BUILD SUCCESS — 107/107 PASS** (`44` Unit & Architecture Test + `63` MySQL Integration Test, `0` Failure, `0` Error, `0` Skipped) trong `01:21 min` (hoàn tất lúc `00:01:47` ngày `02/01/2027`, UTC+7).
- `ToolStoreArchitectureTest`: **PASS** (không phụ thuộc vòng, đúng ranh giới module).
- JaCoCo coverage (`92` lớp):
  - `account`: `702/744` dòng (`94.4%`), `235/304` nhánh (`77.3%`).
  - `product`: `743/865` dòng (`85.9%`), `294/458` nhánh (`64.2%`).
  - `inventory`: `601/646` dòng (`93.0%`), `188/238` nhánh (`79.0%`).
  - Toàn hệ thống hiện có (`92` lớp): `2.053/2.262` dòng (`90.8%`), `717/1.000` nhánh (`71.7%`).

## Giới hạn phạm vi và bộ tài liệu kiểm thử chung

- Kết quả trên xác nhận phạm vi **ACC, PRD và bảo toàn toàn bộ bộ kiểm thử INV** trên `develop` `393b10d`. Các phân hệ **CART/SALE (#11–#15, #20)**, **ORD (#16–#17, #19)** và **System Integration Test (#21)** chưa nằm trong phạm vi thực thi của Issue #18 và giữ trạng thái chờ.
- Bộ tài liệu kiểm thử chung trong thư mục `07. Testing` trên Google Drive gồm: `ToolStore_TestPlan_v1.0.docx`, `ToolStore_TestCases_v1.0.xlsx`, `ToolStore_TestEvidence_ACC_PRD_v1.0.docx` và `ToolStore_TestSummaryReport_v0.1.docx`.
