# CART/SALE — kế hoạch kiểm chứng G1–G5

Phạm vi: MC-CART-01–03, MC-SALE-01–10 trong Method Contracts v0.5; UXF CART v0.2, SALE v0.4, Order Integration v0.5, Sequence SALE Confirm v0.1, State Machine CheckoutAttempt v0.4, Order v0.1; UI HTML v0.4 đã nghiệm thu. Giữ BR v1.3 và ODD v0.3. Bản kế hoạch không phải biên bản nghiệm thu; không thay đổi giao kèo hoặc thiết kế.

## Quy tắc môi trường và dữ liệu

- Dùng JDK 25, Maven Wrapper, MySQL 8.0.45, profile `mysql-it`; TestDatabaseGuard phải xác nhận `toolstore_test`, tài khoản TEST riêng. Không chạy vào DEV, không lấy mật khẩu từ source.
- Fixture riêng mỗi test: STAFF A/B, OWNER, sản phẩm P/Q, giỏ và lượt riêng, tồn xác định. Dùng giờ cố định trước/sau 00:00 Asia/Ho_Chi_Minh. Chỉ mô phỏng chuyển khoản nội bộ qua test fixture, không gọi hệ thống ngân hàng.
- Mỗi phép đo dùng transaction đọc độc lập sau commit/rollback; ghi mã test, SHA, trạng thái, số bản ghi, tổng VND và trước/sau tồn. Không ghi mật khẩu/session ID thật. Chạy `mvn -Pmysql-it clean verify`; khi tích hợp phải chạy toàn bộ regression và lấy CI tại đúng HEAD.

## Ma trận kiểm chứng

| Gate | Fixture và thao tác | Kết quả bắt buộc / evidence | Trạng thái trước INV |
|---|---|---|---|
| G1.1 Giá và snapshot | P giá 100.000 → 125.000 từ 00:00; Q giá 200.000 → 175.000; giỏ 1 P + 1 Q, xác nhận trước 00:00, giá đổi nhưng tổng giữ nguyên | Preview cũ không được dùng cho lượt mới; OPEN giữ giá, tổng/VND chính xác; kiểm từng ID/SKU/lượng/giá/version | CheckoutPricingIT, CheckoutAttemptTest; phần độc lập |
| G1.2 Native Order | Bán 2 P giá 120.000 + 1 Q giá 85.000; tiền mặt 400.000 và chuyển khoản đúng 325.000 ở hai fixture riêng; đổi tên sản phẩm/người bán và giá sau commit | Reload Order native, OrderLine, OrderLineDetail, payment, sellerNameSnapshot, mã DH, Accountancy; ORD hiển thị lịch sử bất biến | Chờ T2/INV/ORD |
| G2.1 Rollback mutation | Giỏ cũ và receipt; inject lỗi sau thay đổi giỏ và trước commit | Giỏ, version, receipt y nguyên; retry cùng requestId an toàn | CartMutationIT |
| G2.2 Rollback T2 | Một lượt PROCESSING; lần lượt inject lỗi giữa ghi Order, payOrder, completeOrder/listener, recordStockChange, clear giỏ, ghi result | Đọc từ transaction mới: Order/Accountancy/metadata không đổi, tồn không giảm, giỏ bảo toàn; chỉ FAILED sau khi biết rollback/chưa commit và không có đơn | SaleAccountHandoffIT kiểm rollback giỏ ở bước độc lập; toàn bộ T2 chờ INV |
| G3.1 Lặp confirm | Hai thread confirm cùng attempt, barrier trước khóa; đồng bộ bằng latch, không sleep tùy ý; tái đăng nhập sau mất ACK | Một OPEN→PROCESSING, đúng một bên tiếp nhận T2; request sau nhận PROCESSING hoặc cùng kết quả | SaleAccountHandoffIT, CheckoutAttemptPersistenceIT; chưa kiểm đơn/tồn |
| G3.2 Tranh tồn/khóa | Hai STAFF cùng mua sản phẩm tồn 1; nhập hàng hoặc dừng bán xen kẽ; hai giỏ P/Q theo thứ tự nhập ngược nhau | Tối đa một đơn đối với tồn 1; không âm; khóa tài khoản→giỏ/lượt→SP→tồn→metadata, lọc trùng và comparator ProductIdentifier::toString; không deadlock do đảo thứ tự; đo lại sau commit | Chờ INV |
| G3.3 Unique & lost ACK | T2 commit, mất phản hồi, gửi lại đúng attempt; tạo va chạm mã order/attempt có kiểm soát | Không thêm Order/Accountancy/giảm tồn, trả mã cũ; unique constraint rollback nếu va chạm | Active slot/receipt có IT; order chờ T2 |
| G4.1 Quyền và phiên | STAFF A/B, OWNER, phiên hết hạn/logout, wrong page, đổi tên/khóa/reset sau T1, callback lặp và chạy cạnh tranh | Không lộ giỏ/lượt trái chủ; OPEN→ENDED, PROCESSING không bị hủy; T2 lấy tên mới dưới khóa; securityVersion bị thu hồi từ chối | CheckoutAccountIT, SaleAccountHandoffIT, CartAccountIT |
| G4.2 Recovery | Ngắt trước T1 commit, sau T1 commit, giữa T2, sau T2 commit mất ACK; tham chiếu kết quả COMPLETED/FAILED/OPEN/ENDED | Chưa rõ kết quả giữ PROCESSING; không retry mù hoặc coi timeout là thất bại; đối chiếu Order unique và transaction; chỉ PROCESSING→FAILED có chứng cứ, kết quả cũ bất biến | Domain và rollback T1/T2 bước đầu có IT; recovery nguyên tử chờ T2 |
| G5.1 UI/UI foundation | 30 frame HTML/Figma v0.4; kiểm bảng, giá, warning, 4 dialog; desktop 1440×900 và cửa sổ nhỏ, focus/ESC, phân quyền, trạng thái rỗng/lỗi, cash/retry/transfer | Không lệch nghiệp vụ, không cắt chữ, thao tác hợp lệ, thông báo đủ; server không cho bypass; so sánh ảnh với HTML v0.4 | CartSaleViewIT render template/fixture; Chrome và production route cần kiểm tiếp |
| G5.2 NFR & Scenario | 51 Scenario SC-QOC, 7 NFR; phiên 30 phút; không timeout SALE và không mốc tải/p95 ngoài phạm vi | Regression trace từng Scenario/BR, tính nguyên tử, phân quyền, CSRF, không lộ dữ liệu; acceptance test trên hệ thống tích hợp | Chưa chốt toàn bộ G5 |

## Review Mapping Models to Code

- CART: `StaffCart`/ `CartLine` aggregate, `CartMutationReceipt` chống lặp, `CartProjection` chỉ dùng Cart tạm Salespoint tính delta; `CartService` mới có khóa giỏ ACC. `CartMutation` và `CartLineView` là nội bộ phục vụ các trách nhiệm trong thiết kế. `view/mutate/inspect` bao gồm INV và controller vẫn chờ.
- SALE: CheckoutAttempt giữ 1..* dòng bất biến, payment/result tùy chọn. State Machine khớp OPEN, PROCESSING, ENDED, COMPLETED, FAILED. CashStrategy và TransferStrategy cùng PaymentStrategy, không thêm Strategy Factory. CheckoutPricing tách bước đọc giá từ PRD; không thay thế kiểm tồn và điều kiện start. `prepare/start/confirm` orchestration chưa hoàn thiện.
- T1 `acceptForFinalization` commit độc lập, chỉ người tiếp nhận được context nội bộ. T2 `lockAcceptedCheckout` lấy tên dưới khóa ACC, khóa giỏ/lượt rồi revalidate; chưa ghi Order. `finalizeAccepted/markFailed` còn chờ tích hợp, không tự xây Order/Inventory mới hoặc gọi giảm tồn lần hai.
- Các lớp/phương thức hỗ trợ nội bộ hoặc ràng buộc mapping (ví dụ active_cart_id) không thay đổi interface liên phân hệ. Chỉ sửa UML khi nhóm chốt mapping thực tế; không đổi Analysis vì nghiệp vụ giữ nguyên.

## UI v0.4 — truy vết frame

Dùng chính HTML v0.4 đã được Quân nghiệm thu, không chỉnh bản Figma. `CartSaleViewIT` chỉ render fixture qua route đã xác thực trong test, mọi nút ghi bị khóa ở production đến khi có controller; không tuyên bố navigation/transaction đã hoàn tất.
- cart, cartAdded, cartRemoved, empty, searchEmpty, qtyError, issues, priceOnly, readError, saveError, afterSaleCart: template CART và dữ liệu fixture tương ứng; cart-frozen kiểm bổ sung PROCESSING.
- removeDialog, clearDialog, confirmTotal, cancelDialog: shared modal; kiểm markup/target; còn phải click/ESC/focus trên Chrome.
- payChoose, cashEmpty, cashShort, cashInvalid, cashValid, bank, bankOK: template checkout.
- bankFail, bankWrong, processing, saleFail, cashSuccess, bankSuccess: template result, ENDED không giả FAILED và giữ giỏ.
- session, denied: dùng shared ACC/Security; hiện kiểm quyền/phiên qua IT, chưa xác nhận ảnh điều hướng của route production CART/SALE.

Không đánh dấu G1–G5 PASS chỉ vì test fixture/UI pass. Chỉ nghiệm thu sau khi kiểm trên hệ thống thật, đầy đủ bằng chứng và review độc lập.
