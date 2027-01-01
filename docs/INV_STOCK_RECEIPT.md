# INV — Nhập hàng và lịch sử nhập hàng

Baseline Issue #9: `33ab9285b64f81212d56a530cdd96d6cffbc9ed1`.

## Truy vết thiết kế

Căn cứ Refined Use Cases UC-INV-02, UC-INV-03; Business Rules INV-02, 04–07, 10–12, 15–20 và mục 4.1; Method Contracts INV mục 2.1, 2.2, 2.4, 2.8–2.10.

| Yêu cầu | Hiện thực |
| --- | --- |
| UC-INV-02 A01–A04, INV-04–05, 16–18 | StockReceiptService.createDraft/addLine/updateLine/removeLine/changeNote/cancel; phiếu DRAFT, chọn sản phẩm đang kinh doanh, cộng dồn, lưu ghi chú; Dialog xác nhận số dòng/tổng lượng. |
| UC-INV-02 E01–E05, INV-02, 10–11, 19 | SecurityConfig + AccountAccessService; xác nhận trong một Transaction, khóa lại dữ liệu, rollback toàn bộ khi lỗi. |
| INV-06, INV-12, INV-20 | StockReceipt.complete, recordStock, confirm idempotent; giữ mã, người nhập, thời điểm, tồn trước/sau; không sửa/xóa phiếu COMPLETED. |
| UC-INV-03, mục 4.1 | findCompleted, getReceipt; danh sách/chi tiết chỉ đọc, lọc cả sản phẩm đã ngừng kinh doanh; 404 khác 503. |
| INV-15, EX-03 | InventoryService.receive cập nhật metadata; trạng thái tồn tính từ số lượng Salespoint và ngưỡng hiện có. |

## Transaction và ranh giới Module

- `confirm(id)` đọc trạng thái trước: nếu COMPLETED thì trả kết quả đã ghi, không khóa sản phẩm hay tăng tồn.
- Với DRAFT: ACC recheckForWrite → Receipt lock → PRD lock tất cả pid theo ProductIdentifier.toString() → inventory item lock tất cả → metadata lock tất cả → receive → snapshot → complete → commit.
- Dùng InventoryProductLookup.lockProduct (adapter PRD đã có ở Issue #9) theo cùng Comparator của ProductCatalogService.lockProducts; không tham chiếu trực tiếp PRD từ INV và không tạo dependency cycle.
- Lỗi nghiệp vụ giữ phiếu nháp; khi lỗi hệ thống, không mặc định thành công hoặc thất bại nếu kết quả commit chưa rõ, hướng người dùng tải lại đúng phiếu.
- Không đổi interface InventoryStockAccess, ProductCatalogService, CART hoặc SALE; không cập nhật số lượng ngoài receive.

## Quyết định hiện thực

- Mã phiếu PN- + UUID viết hoa; duy nhất bằng ràng buộc hiện có, không giả định dãy số liên tục.
- Ghi tên người xác nhận và SKU/tên sản phẩm lúc xác nhận để lịch sử đối chiếu không đổi khi Catalog cập nhật. Các cột nullable mới `entered_by_name`, `sku_snapshot`, `name_snapshot` tương thích bản ghi fixture cũ; Hibernate ddl-auto=update theo cấu hình hiện có. Không thêm bảng hay đổi schema thủ công.
- OWNER/MANAGER có thể tiếp tục phiếu nháp; không thêm quy tắc sở hữu nháp vì đặc tả không yêu cầu.
- Ghi chú tối đa 255 ký tự theo cột hiện có. Lưu sửa số lượng/ghi chú trước khi mở Dialog xác nhận.
- Dùng Shared UI, Bootstrap, Thymeleaf; bật link lịch sử, link từ chi tiết tồn và nút nhập hàng. Không mở thêm chức năng cho STAFF.

## Kiểm chứng chờ STS

InventoryQueryIT bổ sung 5 ca HTTP: phiếu nhiều dòng và lịch sử bất biến; dữ liệu sai/hủy; rollback khi dòng sau vượt giới hạn; rollback khi DB từ chối hoàn tất; hai xác nhận song song. Chạy `-Pmysql-it clean verify` với Java 25 và MySQL test. Sau đó kiểm tra Chrome OWNER/MANAGER/STAFF, Dialog quay lại, xác nhận và lịch sử theo sản phẩm. Chỉ ghi PASS vào VALIDATION.md sau khi có kết quả thực tế. Không tuyên bố đã chạy Maven hoặc Browser QA trên môi trường tạo patch.
