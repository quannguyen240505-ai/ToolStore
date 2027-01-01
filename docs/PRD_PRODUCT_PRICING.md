# Issue #8 — Quản lý giá sản phẩm PRD

Baseline `develop` `7d96852b5ae60451f559ea1c2b12573db47a1719` (sau khi PR #25 và PR #26 đã merge). Nhánh `feat/prd-product-pricing`.

## Kế hoạch

1. Triển khai thực thể lịch sử giá bất biến `PriceChange` (bảng `price_change`, unique `(product_id, revision)`) và repository `PriceChangeRepository` (`latestEffective`, `latestPending`, `lastRevision`).
2. Triển khai `PriceService` (`quote`, `schedulePrice`, `currentPriceVnd`, package-private `resolveAt`) theo múi giờ cửa hàng `Asia/Ho_Chi_Minh`, khóa `ACC -> PRD` và không phụ thuộc `inventory`.
3. Nối `ProductCatalogServiceImpl.getSaleProduct(pid, asOf)` với `PriceService` để mọi phân hệ đọc giá bán hiện hành tại thời điểm `asOf` (không thay đổi chữ ký `ProductCatalogService` và không cập nhật `Product.getPrice()`).
4. Triển khai `PriceController` (`GET/POST /products/{id}/price`), phân quyền `OWNER`/`MANAGER` trong `SecurityConfig` và giao diện cập nhật giá bán + hiển thị giá chờ áp dụng trên `product/detail.html` theo UI/UX v0.4.

## Ma trận truy vết

| Nghiệp vụ | Quy tắc và giao kèo | Acceptance Criteria liên quan | Ca kiểm thử |
| --- | --- | --- | --- |
| Cập nhật giá hiệu lực `00:00` ngày kế tiếp | UC-PRD-03 Main, PRD-03/05, MC §6.3, §7.1–7.2 | Giá nguyên dương VND, hiệu lực `00:00` ngày kế tiếp theo `Asia/Ho_Chi_Minh`, lưu người/thời điểm cập nhật và hiệu lực | `PriceChangeTest`, `PriceServiceTest`, `ProductPricingIT`: đặt lịch lần 1 giữ nguyên giá hiện hành và `Product.getPrice()`, đổi giá đúng tại `00:00` |
| Cập nhật nhiều lần cùng ngày & giá không hợp lệ | UC-PRD-03 A01/E03, PRD-03, MC §7.1 | Mức hợp lệ cuối ngày thắng; giá trống/0/âm/thập phân/vượt `long` trả `400`, giữ nguyên giá chờ hợp lệ cũ | `PriceServiceTest`, `ProductPricingIT`: revision 2 thay revision 1 cùng `effectiveAt`; giá sai trả `400` không tạo bản ghi mới và giữ nguyên giá chờ cũ |
| Quy tắc sử dụng giá trong CART/SALE | UC-PRD-03 A03–A04, PRD-03/11, CART-09, SALE-06/07, MC §5.3, §7.3 | `getSaleProduct(pid, asOf)` trả giá tại `asOf`, giữ giá theo `confirmedAt` qua `00:00`, bảo toàn lịch sử nhiều ngày | `PriceServiceTest`, `ProductPricingIT`: trước `00:00` 1ms giữ giá cũ, tại `00:00` dùng giá mới, T2 dưới `lockProducts` với `confirmedAt` trước `00:00` giữ đúng giá đã xác nhận |
| Phân quyền, bảo mật, đồng thời & rollback | UC-PRD-03 E01/E02/E04, PRD-05, ACC-09/15, MC §5.5, §7.1 | Chỉ OWNER/MANAGER; STAFF bị chặn `403` và không thấy giá chờ; khóa `ACC -> PRD`; lỗi DB rollback | `ProductPricingIT`: STAFF `403`, phiên mật khẩu tạm redirect `/account/password`, thiếu CSRF `403`, tiêm `effectiveAt` `400`, sản phẩm không tồn tại `404`, 2 quản lý cập nhật đồng thời tuần tự `rev 1`/`rev 2`, lỗi DB trả `503` rollback giữ giá chờ cũ, tài khoản bị khóa bị từ chối |
