# Issue #18 — Kiểm thử hồi quy ACC/PRD

Baseline `develop` `9ff4e2e929041d8278e411a85f1a8f9f00c164e5` (sau khi PR #23–#28 đã merge, gồm ACC, PRD và INV Foundation). Nhánh `test/acc-prd-regression`.

## Phạm vi kiểm thử hồi quy

- **Xác thực và phân quyền (FR-01, FR-02; UC-ACC-01..03; ACC-01..15):**
  `AccountRolesTest` (2), `AccountSessionIT` (11), `AccPrdRegressionIT`.
- **Quản lý tài khoản và vòng đời phiên (FR-01, FR-02; UC-ACC-04..05; ACC-01..15):**
  `AccountInputValidatorTest` (3), `AccountAdministrationIT` (8), `AccPrdRegressionIT`.
- **Danh mục sản phẩm, tìm kiếm nâng cao và quản lý giá (FR-03, FR-04, EX-04; UC-PRD-01..03; PRD-01..11):**
  `ToolProductTest` (2), `ProductInputValidatorTest` (3), `ProductImageStorageTest` (4), `PriceChangeTest` (2), `PriceServiceTest` (3), `ProductCatalogIT` (4), `ProductPricingIT` (3), `AccPrdRegressionIT`.
- **Tích hợp liên phân hệ ACC–PRD–INV và trường hợp ngoại lệ (`AccPrdRegressionIT` — 3 ca tổng hợp mới):**
  1. `synchronizesProductLifecycleWithInventoryAlertsThresholdAndStaffVisibility`: tạo sản phẩm qua PRD khởi tạo tồn `0`/ngưỡng `5` qua `InventoryStockAccess`, hiển thị cảnh báo `Hết hàng` trên INV cho MANAGER, giới hạn STAFF (`403` `view=alert`), đồng bộ trạng thái `Bình thường` / `Tồn thấp` giữa PRD và INV khi đổi tồn và đổi ngưỡng (`POST /inventory/{id}/threshold`), ngừng kinh doanh ẩn khỏi STAFF ở cả PRD/INV và chặn đổi ngưỡng (`409 Conflict`, INV-15), kích hoạt lại tự đánh giá lại cảnh báo theo tồn/ngưỡng hiện hành.
  2. `enforcesRoleDowngradeAndPasswordResetRestrictionsAcrossAccPrdAndInv`: hạ vai trò `MANAGER -> STAFF` thu hồi phiên cũ xuyên toàn bộ route PRD/INV (`302 /login?expired`), đăng nhập lại với quyền STAFF bị chặn `403` mọi thao tác quản trị; nâng lại `MANAGER` và đặt lại mật khẩu thu hồi phiên cũ, bắt buộc đổi mật khẩu tạm (`302 /account/password?restricted`) trên mọi route PRD/INV cho tới khi đổi xong.
  3. `preservesPendingPriceOnProductEditAndHandlesSearchAndUploadExceptions`: sửa thông tin sản phẩm bảo toàn SKU, giá hiện hành và giá chờ `PriceChange` (MC §6.2); lọc nâng cao `EX-04` loại sản phẩm thiếu thuộc tính tùy chọn (`dimension`/`specifications`); trạng thái lọc không hợp lệ trả `400`; tải ảnh WEBP trả `400` không để lại tệp mồ côi; ảnh trả header `Cache-Control: no-store`.

## Kết quả thực thi trên MySQL 8.0.45 thật

- Lệnh: `mvnw.cmd -Pmysql-it clean verify` (Java Temurin 25.0.2, Maven 3.9.16, MySQL 8.0.45 cô lập `toolstore_test`, `READ_COMMITTED`, `TestDatabaseGuard`).
- **BUILD SUCCESS — 102/102 PASS** (`44` Unit & Architecture Test + `58` MySQL Integration Test, `0` Failure, `0` Error, `0` Skipped) trong `01:15 min`.
- `ToolStoreArchitectureTest`: **PASS** (không phụ thuộc vòng, đúng ranh giới module).
- JaCoCo coverage:
  - `account`: `696/738` dòng (`94.3%`), `235/304` nhánh (`77.3%`).
  - `product`: `742/863` dòng (`86.0%`), `294/458` nhánh (`64.2%`).
  - Toàn hệ thống hiện có (`89` lớp): `1.825/2.023` dòng (`90.2%`), `669/932` nhánh (`71.8%`).

## Giới hạn phạm vi và bộ tài liệu kiểm thử chung

- Kết quả trên chỉ xác nhận phạm vi **ACC, PRD và tích hợp ACC–PRD–INV Foundation** tại baseline `9ff4e2e`. Các phân hệ **INV Stock Receipt (#10)**, **CART/SALE (#11–#15, #20)**, **ORD (#16–#17, #19)** và **System Integration Test (#21)** chưa nằm trong phạm vi thực thi của Issue #18 và giữ trạng thái chờ.
- Bộ tài liệu kiểm thử chung trong thư mục `07. Testing` trên Google Drive gồm: `ToolStore_TestPlan_v1.0.docx`, `ToolStore_TestCases_v1.0.xlsx`, `ToolStore_TestEvidence_ACC_PRD_v1.0.docx` và `ToolStore_TestSummaryReport_v0.1.docx`.
