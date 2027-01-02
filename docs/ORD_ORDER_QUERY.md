# ORD — Lịch sử, tra cứu bằng mã và chi tiết đơn

Phạm vi: Issue #16–17 theo Method Contracts ORD 3.1–3.4, Design Class ORD v0.2, UI/UX INV & ORD v0.4. Không thay đổi quy trình ghi đơn của SALE hoặc mô hình dữ liệu.

| Contract | Implementation | Kiểm chứng |
|---|---|---|
| history(page) / UC-ORD-01 | Truy vấn ToolStoreOrder COMPLETED; lọc theo ID gốc với STAFF, sắp soldAt DESC + orderCode DESC, 10 đơn/trang | OrderQueryIT |
| detail(code) / UC-ORD-02 | Kiểm quyền ở Service; ghép OrderLine và OrderLineDetail theo ProductIdentifier; đọc PaymentInfo và snapshot tên | OrderQueryIT |
| lookupByCode(code) / UC-ORD-03 | Mã chính xác DH-[A-Z0-9]{8}, chỉ trả OrderSummaryView cho STAFF ngoài phạm vi; không đưa seller, dòng, thanh toán vào model | OrderQueryIT |
| tryAcquire(id) / ORD-08 | Map trong bộ nhớ, cửa sổ trượt 60 giây, tối đa 10 lượt, đồng bộ khi kiểm và ghi | OrderLookupRateLimiterTest, OrderQueryIT |

## Tích hợp

- ORD sử dụng AccountAccessService và read-only OrderQueryRepository; không phụ thuộc repository CART/SALE, không truy vấn giá hiện hành PRD.
- Named Interface `sale::order-read` chỉ gồm ToolStoreOrder, OrderLineDetail, PaymentInfo, PaymentKind; không mở toàn bộ nội bộ SALE. Không đổi Method Contract hoặc mapping entity.
- GET /orders, /orders/{code}, /orders/lookup. Spring Security và Service cùng kiểm quyền. HTTP 400 (trang/mã không hợp lệ), 403 (trái quyền), 404 (không có đơn), 429 (quá lượt), 503 (lỗi đọc). Cache-Control: no-store.
- soldAt giữ Instant, UI hiển thị Asia/Ho_Chi_Minh; tiền nguyên VND. Không sửa, huỷ hoặc xoá đơn từ ORD.
- Rate limiter dùng bộ nhớ tiến trình theo thiết kế; trạng thái mất khi restart, không chia sẻ giữa nhiều instance. Không tác động bán hàng.
- UI theo bố cục lịch sử / tra cứu / chi tiết v0.4; dùng chung App Shell, table, badge, alert, pagination và CSS tokens.

## Test Evidence

### Môi trường và checkpoint

- Ngày kiểm thử: 02/01/2027.
- Branch: feat/order-management.
- Baseline HEAD: 71a090a.
- Kiểm thử trên working tree đã áp dụng ORD-17C.
- Java 25, Maven 3.9.16, MySQL 8.0.45.
- Database kiểm thử: toolstore_test.
- Maven Goals: clean verify.
- Maven Profile: mysql-it.
- Chrome: 159.0.8154.113.
- Chrome QA được bật trong môi trường kiểm thử.

### Kết quả kiểm thử tự động

| Bộ kiểm thử | Kết quả |
|---|---:|
| Unit và Architecture Test | 145/145 PASS |
| MySQL Integration Test | 124/124 PASS |
| Full Regression | 269/269 PASS |
| ToolStoreArchitectureTest | 1/1 PASS |
| OrderQueryIT | 1/1 PASS |
| OrderLookupRateLimiterTest | 2/2 PASS |
| CartSaleRouteIT | 2/2 PASS |
| SaleAccountHandoffIT | 20/20 PASS |

- Failures: 0.
- Errors: 0.
- Skipped: 0.
- Maven Build: SUCCESS.
- Thời gian build: 01 phút 22 giây.
- Hoàn thành lúc 14:08:21 ngày 02/01/2027.

### JaCoCo Coverage

| Metric | Coverage |
|---|---:|
| Instruction | 91.40% |
| Branch | 71.91% |
| Line | 91.32% |
| Complexity | 70.56% |
| Method | 94.59% |
| Class | 99.39% |

JaCoCo phân tích 163 lớp. Đây là độ bao phủ của toàn bộ
ứng dụng tại checkpoint kiểm thử, không phải riêng ORD.

### Manual QA và Integration

- OWNER và MANAGER có thể tra cứu chi tiết đơn hàng.
- STAFF được xem lịch sử các đơn do mình thực hiện.
- STAFF tra cứu đơn ngoài phạm vi chỉ nhận bản tóm tắt.
- Truy cập trực tiếp chi tiết đơn ngoài phạm vi bị từ chối.
- Kiểm tra mã đơn không hợp lệ và không tồn tại.
- Kiểm tra giới hạn lượt tra cứu và khả năng phục hồi.
- Kiểm tra phân trang và trang không có dữ liệu.
- Kiểm chứng tên sản phẩm trong snapshot không thay đổi
  khi tên sản phẩm hiện hành trong Catalog thay đổi.
- Kiểm chứng tích hợp giữa CART, SALE, INV và ORD.
- Chrome QA xác nhận hai luồng CASH và BANK_TRANSFER.
- Kiểm tra bốn dialog, thanh toán thiếu tiền và giỏ rỗng
  sau khi giao dịch hoàn tất.
- Không tái hiện lỗi Chrome Cleanup trong lần chạy cuối.

### Code Quality

ORD-17C chuẩn hóa 17 file Java, Thymeleaf và CSS.

Giữ nguyên Business Rules, Method Contracts, Domain Mapping,
Database Schema, quyền truy cập và các assertion kiểm thử.

Full Regression sau khi chuẩn hóa code: 269/269 PASS.

### Giới hạn nghiệm thu

- OrderQueryIT gồm một test method kiểm chứng nhiều tình huống.
- Rate limiter sử dụng bộ nhớ tiến trình, không chia sẻ
  trạng thái giữa nhiều instance.
- Chưa nghiệm thu Crash/Restart Recovery trên JVM thực.
- Chưa kết luận toàn bộ Scenario và NFR đã được kiểm chứng.
- Chưa xác nhận Remote CI hoặc Pull Request của ORD.
- Kết quả này là nghiệm thu cục bộ, không thay thế
  System Integration và Final Release Acceptance.
