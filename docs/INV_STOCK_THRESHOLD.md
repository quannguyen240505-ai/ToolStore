# INV — Thiết lập ngưỡng cảnh báo (Batch08)

Baseline: `8c96d459c30eaaf30b5571249c7905910eadfb55` — feat/inventory-management.
Phạm vi: Issue #9, UC-INV-04; phối hợp UC-INV-01 và UC-INV-05.

## Căn cứ thiết kế

- Refined Use Cases Quân, UC-INV-04 (Main Flow 1–5, A01–A02, E01–E04).
- Method Contracts INV/ORD v0.3, mục 2.5 và thứ tự khóa mục 2.10.
- Business Rules v1.3: INV-03, INV-13–15.
- Sequence INV04: ACC → PRD → inventory item → metadata, trong cùng Transaction ghi.
- UI/UX v0.4: dùng lại danh sách tồn, Dialog chi tiết và Dialog thiết lập ngưỡng đã có.

## Implementation

- `InventoryService.changeThreshold(pid, value): void` kiểm quyền và gọi
  `recheckForWrite(ctx)`. PRD triển khai `InventoryProductLookup.lockProduct` để
  khóa và đọc trạng thái mới nhất; giữ hướng phụ thuộc PRD → INV, không công khai Repository.
- Khóa tồn Salespoint rồi metadata, dùng Dirty Checking để cập nhật ngưỡng và
  thời điểm. Không thay đổi quantity, không tạo phiếu nhập, không tạo đơn.
- Tồn 0 luôn là OUT_OF_STOCK; tồn dương ≤ ngưỡng là LOW; các trường hợp còn
  lại là NORMAL. Không lưu thêm cột trạng thái; truy vấn đánh giá từ tồn và ngưỡng đã commit.
- POST /inventory/{id}/threshold: chỉ OWNER/MANAGER, CSRF bắt buộc.
  Kiểm tra một trường value, miền int không âm; từ chối trường ngoài phạm vi.
  Thành công dùng PRG với Flash Message; lỗi 400 cho phép mở lại Dialog,
  404 nếu không có sản phẩm, 409 nếu ngừng kinh doanh, 503 nếu lỗi dữ liệu/Transaction.
- STAFF không có URL, form hoặc quyền đổi ngưỡng. Sản phẩm ngừng kinh doanh
  vẫn giữ ngưỡng cũ, không xuất hiện trong danh sách cảnh báo.

## Truy vết kiểm thử

| Yêu cầu | Kiểm thử dự kiến trong InventoryQueryIT |
|---|---|
| INV-13, UC-INV-04 Main/A02 | updatesThresholdForManagerAndOwnerWithoutChangingQuantity |
| INV-13–15, E01–E03 | rejectsInvalidThresholdAndUnauthorizedWrites |
| E04 — rollback ngưỡng và thời điểm | rollsBackThresholdAndTimestampWhenDatabaseRejectsUpdate |
| E04 — metadata thiếu | refusesThresholdUpdateWhenStockMetadataIsMissing |

Architecture Test hiện có tiếp tục kiểm tra dependency giữa các Module.
Chưa chạy Java 25/MySQL regression hoặc Browser QA cho Batch08; không ghi nhận
PASS trước khi có bằng chứng. Không thay đổi cấu hình Database, CI hoặc dependency.
