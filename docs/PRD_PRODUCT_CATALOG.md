# Issue #7 — Quản lý danh mục sản phẩm PRD

Baseline `develop` `bb32744c7ff1c448f74bedcfd237faf2ac66a606`. Nhánh `feat/prd-product-catalog`.

## Kế hoạch

1. Cung cấp giao kèo liên phân hệ tại root package `vn.edu.qnu.toolstore.product`: `ProductCatalogService`, `ProductSnapshot`, `ProductStatus`, `ProductNotFoundException` (không phụ thuộc `inventory`).
2. Triển khai mô hình `ToolProduct extends Product`, `ToolProductCatalog` + `ToolProductLock` (khóa `PESSIMISTIC_WRITE` theo `Comparator.comparing(ProductIdentifier::toString)`), `ProductImageStorage`, `ProductBrowseService` và `ProductAdminService`.
3. Tích hợp giao diện `/products` (danh sách, tìm kiếm cơ bản & nâng cao, chi tiết, thêm/sửa, ngừng/kích hoạt) trên Main Layout & Shared Components. Phạm vi cập nhật giá (`PriceChange`, `PriceService.schedulePrice`, `PriceController`) để riêng cho Issue #8.

## Ma trận truy vết

| Nghiệp vụ | Quy tắc và giao kèo | Acceptance Criteria liên quan | Ca kiểm thử |
| --- | --- | --- | --- |
| Giao kèo `ProductCatalogService` | ODD v0.3 §3.1–3.2, MC §5.2–5.4 | Ưu tiên tích hợp INV/CART/SALE, không phụ thuộc vòng | `getProduct`, `isActive`, `getSaleProduct(pid, asOf)`, `lockProducts(ids)` theo `Comparator.comparing(ProductIdentifier::toString)`, từ chối ngoài tx/rỗng/trùng/thiếu, khóa đồng thời MySQL |
| Danh sách, tìm kiếm & chi tiết | UC-PRD-01, FR-03, EX-04, PRD-03/07/10, INV-03, MC §5.1 | Hiển thị đúng quyền, lọc AND không phân biệt hoa thường | OWNER/MANAGER xem cả 2 trạng thái + ngưỡng; STAFF chỉ xem `ACTIVE` (kể cả tồn 0), không thấy ngưỡng/ảnh/chi tiết `INACTIVE` (404), tìm kiếm nâng cao AND |
| Thêm sản phẩm & khởi tạo tồn | UC-PRD-02, PRD-01–05/07, INV-01, MC §6.1 | SKU canonical duy nhất, ảnh bắt buộc, tồn 0/ngưỡng 5 nguyên tử | Tạo mới hợp lệ, trùng SKU (cả `INACTIVE`), giá âm/0/thập phân, ảnh giả mạo, rollback xóa sạch `ToolProduct` + ảnh mồ côi khi khởi tạo tồn lỗi |
| Sửa thông tin & trạng thái | UC-PRD-02, PRD-02/05–11, INV-15, MC §6.2 | Không đổi SKU/giá/tồn/ngưỡng, không xóa vật lý | Sửa thông tin giữ nguyên SKU/giá/tồn/ngưỡng, chặn tiêm `sku`, ngừng/kích hoạt giữ tồn/ngưỡng, thao tác lặp trả `409`, phân quyền STAFF bị chặn `403` |

## Ghi chú tích hợp INV (Issue #9)

- `ProductCatalogService` chỉ phụ thuộc `ToolProductCatalog`, hoàn toàn không phụ thuộc `inventory` (tránh phụ thuộc vòng PRD ↔ INV).
- Do `InventoryService` thuộc phạm vi Issue #9 của Quân chưa triển khai tại baseline `bb32744`, `ProductAdminService` và `ProductBrowseService` tạm dùng adapter nội bộ `ProductStockGateway` (`SalespointProductStockGateway`) gọi trực tiếp `UniqueInventory<UniqueInventoryItem>` và `InventoryMetadataRepository` (M03) để khởi tạo tồn 0 / ngưỡng 5 trong cùng transaction và đọc tồn khi hiển thị. Không sửa bất kỳ file nào trong package `vn.edu.qnu.toolstore.inventory`. Khi Issue #9 hoàn thành, chỉ cần đổi adapter này ủy quyền sang `InventoryService`.
