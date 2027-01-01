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

## Cập nhật kiểm chứng — 02/01/2027

Checkpoint đã có minh chứng: `d14c7b4` (develop `4a9dfe4`), CI
[53205761216](https://github.com/quannguyen240505-ai/ToolStore/actions/runs/53205761216).
JDK 25, MySQL 8.0.45; 136 Unit + 108 Integration = 244/244 PASS, 0 skipped,
BUILD SUCCESS. M03 13/13, Architecture Test và NamedInterface PASS. Không thay
Business Rules/Method Contracts, không xóa constraint, không tự giảm tồn.

| Gate | Minh chứng thực tế tại d14c7b4 | Còn phải kiểm |
|---|---|---|
| G1 | CheckoutPricingIT, CheckoutAttemptTest, M03, SaleAccountHandoffIT: native Order, snapshot, giá giữ, VND, lịch sử và replay | Kiểm hiển thị ORD của Quân sau tích hợp; đối chiếu đủ các Scenario |
| G2 | CartMutationIT, M03, SaleAccountHandoffIT: rollback và giữ giỏ/tồn/đơn | Fault injection từng điểm T2 theo ma trận; không suy diễn từ một rollback sang mọi điểm |
| G3 | CheckoutAttemptPersistenceIT, SaleAccountHandoffIT, M03: một lần tiếp nhận, replay mã cũ, khóa tồn, chống trùng | Hai STAFF tranh tồn cuối và nhập hàng xen kẽ trên candidate chung; kiểm đủ thứ tự khóa |
| G4 | CartAccountIT, CheckoutAccountIT, SaleAccountHandoffIT: chủ lượt, session, securityVersion, lấy tên dưới khóa; PROCESSING không tự phục hồi | Recovery khi tiến trình bị dừng thật; CSRF, quyền và phiên qua các route production |
| G5 | CartSaleViewIT: HTML fixture 26 trạng thái render bằng Thymeleaf, kiểm text/markup và các route đang bị từ chối | Browser thực tế, data rỗng/lỗi, overlay, thao tác với CSDL, 51 Scenario và 7 NFR trên hệ thống tích hợp |

### Candidate web — điều kiện tích hợp

- CartController chỉ bọc CartService.view/mutate; form gửi requestId/version/action/productId/quantity.
- SaleController bọc prepare/start/payment/confirm/result/end; pageId server cấp và so khớp phiên HTTP; tiền mặt
  kiểm tại server, không nhận tổng tiền hoặc kết quả chuyển khoản từ client. Preview mới được hiển thị trước start.
  ResultDetails là phương thức đọc nội bộ SALE, không phải giao kèo liên phân hệ mới.
- Các form tái sử dụng layout, modal và token CSRF của Spring; trạng thái fixture vẫn không được ghi dữ liệu.
- **Chưa mở route production:** SecurityConfig của ACC đang denyAll cho CART/SALE. Sáng/Quân cần xác nhận
  GET /cart, /sale/checkout, /sale/result và POST /cart/mutate, /sale/prepare, /sale/start, /sale/method,
  /sale/cash, /sale/transfer, /sale/confirm, /sale/end chỉ STAFF; giữ CSRF, SessionGuard và denyAll mặc định.
- Truy vấn danh sách candidate dùng identity từ InventoryProductLookup hiện hữu, chỉ read-only, giá và trạng thái
  từ ProductCatalogService, tồn từ InventoryStockAccess không metadata. Đây là đề xuất tích hợp chờ xác nhận của
  PRD/INV vì giao kèo lookup ban đầu dành cho INV. Không mở NamedInterface PRD hoặc sửa Shared Foundation.
- TransferSimulator chưa có quy tắc production được nhóm xác nhận; không tự sinh kết quả thành công.
- UX cash dùng nút xác nhận số tiền server (không tính tiền ở client để quyết định giao dịch). Cần đối chiếu
  trải nghiệm với Quân khi mở route thật; không thay 30 frame Figma đã duyệt.
- Không kết luận nghiệm thu G1–G5 toàn bộ từ candidate hoặc HTML fixture. Evidence phải ghi SHA và môi trường;
  phần ORD, browser thật, lỗi runtime và review độc lập còn chờ.

### Rà soát SC-QOC-01–51 (Scenario Quoc v0.5, Refined Use Cases Quoc v0.4)

Bảng dưới chỉ là truy vết các phép kiểm hiện có và phần cần chạy thêm; “có test” không tương đương
nghiệm thu kịch bản end-to-end.

| SC-QOC | Trách nhiệm / test hiện có | Phần cần xác nhận thêm |
|---|---|---|
| 01, 02, 03, 04, 05, 16 | MC-CART-01–03; StaffCartTest, CartMutationTest, CartProjectionTest, CartCommandTest | Add/set/remove/âm/tổng/cộng dồn qua form thật |
| 06, 07, 38 | MC-SALE-03/04; CashStrategyTest, PaymentStrategyPersistenceIT | Nhập đủ, thiếu, sai định dạng và nhập lại trên UI |
| 08, 09, 26, 49 | MC-SALE-03/04; TransferStrategyTest, PaymentStrategyFlowTest, PaymentStrategyPersistenceIT | Bean simulator được nhóm chốt; HTTP và kết quả ENDED |
| 10, 11, 14, 51 | MC-SALE-08/09; SaleAccountHandoffIT, SaleStockGuardTest, M03 | T2 đa dòng, fault injection từng điểm và rollback trên candidate tích hợp |
| 12, 46, 47, 48 | MC-SALE-06/07/09; CheckoutAttemptPersistenceIT, CheckoutAttemptTest, SaleAccountHandoffIT | Replay browser, mất phản hồi thật, xác minh mã đơn cũ |
| 13, 28 | MC-SALE-08; SaleAccountHandoffIT, M03 | ORD hiển thị dữ liệu lịch sử sau đổi giá/tên/ngừng bán |
| 15, 23, 24, 43, 45 | MC-CART-01/02, MC-SALE-05/06/07; CartAccountIT, CheckoutAccountIT, SaleAccountHandoffIT | HTTP phân quyền, phiên hết hạn, CSRF của route thật |
| 17, 18, 19, 29, 30, 31 | MC-CART-02/03; CartMutationTest, CartInspectionContractTest, CartInspectionTest, CartCommandTest | Cảnh báo vượt tồn, ngừng bán, 0/thập phân trên form |
| 20, 27, 32, 33, 34, 39 | MC-CART-03, MC-SALE-01–04; CheckoutPricingIT, PaymentStrategyFlowTest, CheckoutAttemptTest | Thực hiện lại đầy đủ các luồng liên ngày, giữ giá khi retry |
| 21, 22 | MC-CART-02/03, MC-SALE-02; CartInspectionContractTest, StaffCartTest, CartMutationTest | Giỏ rỗng và dialog làm trống |
| 25 | MC-SALE-08, SaleStockGuardTest và khóa tồn native M03 | Hai STAFF khác nhau tranh sản phẩm cuối trên MySQL; chưa nghiệm thu scenario hoàn chỉnh |
| 35, 36 | MC-CART-02/03; CartInspectionTest, CartInspectionContractTest, CartMutationIT | Hiển thị đủ tất cả cảnh báo và lỗi lưu trên HTTP |
| 37, 42, 44 | MC-SALE-05/06; CheckoutAccountIT, CheckoutAttemptTest, CheckoutService.prepare | Xác nhận kết thúc lượt qua dialog; đóng browser là best-effort, không tự hủy PROCESSING |
| 40, 41 | MC-SALE-03; CheckoutAttemptTest, CheckoutAccountIT, PaymentStrategyFlowTest | Đổi phương thức cả hai chiều, không giữ field cũ |
| 50 | MC-SALE-06/08; CheckoutAttemptTest, SaleAccountHandoffIT | Không tiếp nhận nếu payment/snapshot không hợp lệ; kiểm tamper HTTP |

Đối chiếu UML: StaffCart/CartLine, CheckoutAttempt/CheckoutLine, Strategy, Order Integration và
Design Sequence Confirm T1–T2 vẫn giữ; Web Controller chỉ chuyển request thành command, không thay
Domain Model, không đổi thứ tự khóa hay đưa AccountContext từ client vào T2.
BR v1.3 được đối chiếu qua các BR-ID trong Refined Use Cases v0.4 và MC v0.5 đang lưu tại workspace;
chưa lấy được file BR v1.3 gốc trên Drive ở phiên này, nên không tuyên bố kiểm từng dòng BR gốc.

### Evidence candidate MVC — 02/01/2027

- Nhánh `feat/cart-sale-web`, checkpoint code `f1b840877bb18a6a693d5276b5229249623757ce`, dựa trên `d14c7b4`.
- [CI 53215007051](https://github.com/quannguyen240505-ai/ToolStore/actions/runs/53215007051):
  141 Unit + 108 MySQL IT = **249/249 PASS**, 0 failure, error, skipped; BUILD SUCCESS.
- CartControllerTest (3), SaleControllerTest (2), CartSaleViewIT (1; thêm các fixture form live),
  ToolStoreArchitectureTest (1), CartSaleBoundaryTest (1) đều PASS. View fixture kiểm action, CSRF,
  requestId, không có giá/tổng/owner/securityVersion gửi từ form. SecurityConfig thật vẫn chặn /cart và
  /sale/checkout; test cố ý xác nhận 403, không giả lập bypass route.
- Đã đối chiếu 30 ảnh PNG xuất từ Figma UI v0.4 (1440 x 900, 4 dialog); kiểm bố cục và trạng thái bằng
  ảnh tham chiếu, nguyên mẫu HTML và template. Không chỉnh file Figma. Template mới thêm nút Tìm, Lưu,
  Kiểm tra tiền mặt để gửi form server; cần xác nhận độ khớp tương tác và bố cục trước review cuối.
- Thử chạy Chromium tại môi trường hiện tại nhưng launcher không có binary thực thi; chưa kiểm chứng
  E2E trên Chrome ở checkpoint này. Không coi ảnh Figma/fixture là ảnh browser của production.
- Candidate không thay nhánh SALE atomic đang được Quân dùng để tích hợp. Chưa tạo PR, chưa merge,
  chưa chuyển Done. Chờ xác nhận ACC/PRD/INV về whitelist, lookup; chờ quy tắc simulator và kiểm chứng ORD.

## Cập nhật kiểm chứng G2/G3/G4 — 02/01/2027

### Evidence thực tế lần 1

Checkpoint `44de08b99d5fd02824211f4c3afae97f8b1fb173`, [CI 53216120175](https://github.com/quannguyen240505-ai/ToolStore/actions/runs/53216120175):
141 Unit + 117 MySQL Integration = **258/258 PASS**, 0 failure/error/skipped, BUILD SUCCESS.
SaleAccountHandoffIT 19/19, TestDatabaseGuardTest 2/2, Architecture Test và CartSaleBoundaryTest đều PASS.
Không thay code production hoặc test cũ để ép PASS.

| Gate | Evidence SaleAccountHandoffIT | Phạm vi |
|---|---|---|
| G2 | fault AFTER_ORDER_PERSIST, AFTER_PAYMENT, AFTER_COMPLETE, AFTER_METADATA, AFTER_CART, AFTER_RESULT | Qua CheckoutService.confirm và SaleConfirmation thực, flush trước fault, đọc độc lập Order/Accountancy/tồn/metadata/giỏ/lượt; FAILED chỉ sau rollback, replay không ghi lại |
| G3 | twoStaffCompeteForLastStockOnlyOneOrderCommits | Hai STAFF/phiên/giỏ thật; cạnh tranh 2 sản phẩm cuối, đúng 1 đơn và 1 payment entry, tồn 0, giữ giỏ bên thất bại; test cũ vẫn kiểm T1 lặp |
| G4 | processingWithoutKnownOutcomeRemainsProcessingAcrossNewSession; committedResultCanBeRecoveredWithoutRepeatingSaleAfterSessionEnds | T1 đã nhận hoặc T2 đã commit, logout/đăng nhập lại, truy vấn thật theo chủ, không replay T2 và không đổi tồn; mô phỏng bỏ phản hồi, không giả là đã kill/restart JVM |

### Củng cố cùng đợt kiểm chứng

- G2 dùng giỏ hai sản phẩm cho cả sáu fault; xác minh từng dòng, tồn, timestamp metadata và version.
- G3 đếm chính xác hai T2 gặp nhau tại barrier trước khóa sản phẩm, không dùng sleep hay suy đoán cạnh tranh.
- G4 thêm markFailedRejectsOpenAndEndedWithoutWritingAnything (MC-SALE-09) trên MySQL.
- Advisor/interceptor chỉ tồn tại ở ApplicationContext test và dùng ACC/session/CSRF thật của route probe, không sửa SecurityConfig, không thêm framework, không mở endpoint production. Chỉ kích hoạt fault theo ThreadLocal của test. Không chạy vào DEV, không sửa/xóa constraint.
- Kết quả cho bản củng cố phải đọc CI tại HEAD tương ứng, không dùng số 258 của checkpoint cũ để nghiệm thu HEAD mới.

### Rà soát Mapping Models to Code / OOSD

| Thiết kế | Đối chiếu code | Kết luận |
|---|---|---|
| CART v0.2 | StaffCart sở hữu CartLine và version, list trả bản sao; CartMutationReceipt chống lặp; CartProjection dùng Salespoint Cart tạm; CartService điều phối quyền và transaction | Giữ trách nhiệm; bổ sung CartMutation, CartInspection và CartCheckoutGuard trong bản UML as-built khi tích hợp |
| SALE v0.4 và CheckoutAttempt State Machine v0.4 | Các trạng thái OPEN, PROCESSING, ENDED, COMPLETED, FAILED; PaymentStrategy, CashStrategy, TransferStrategy; Snapshot dùng long VND, Clock | Giữ; không thêm strategy factory hay mở setter; quy tắc TransferSimulator production chờ nhóm |
| Design Sequence Confirm v0.1 và MC-SALE-06/08/09 | SaleConfirmation điều phối T1 qua CheckoutService, T2 TransactionTemplate riêng; SaleFinalizer và SaleStockGuard khóa ACC → cart/attempt → product → stock → metadata | Giữ ranh giới; không sửa kiến trúc hoặc mở access modifier chỉ vì UML |
| Order Integration v0.5 và Order State Machine v0.1 | ToolStoreOrder extends native Order; native OrderLine + OrderLineDetail; payOrder/completeOrder + native listener; discriminator M03 giữ schema, không gọi cancelOrder | Giữ; các ca rollback xác nhận không ghi đơn thất bại |
| Ký pháp/kiểu trả về trong UML | StaffCartRepository.lockByOwner thực tế Optional; CartService.inspect nhận thêm Instant; InventoryStockAccess thay tên InventoryService trong sơ đồ tham chiếu; getLineDetails() thay details(); LockedPriceProduct(CheckoutLine,String); SaleFinalizer thực tế package-private cho phương thức T2; Controller MVC trả view/redirect String | Các khác biệt implementation-level cần đồng bộ khi Quân tích hợp Design Class Diagram, không phải thay đổi Business Rules. Không tự sửa giao kèo chung. |
| Chất lượng code | Constructor injection, package theo trách nhiệm, domain đóng gói field, comment/Javadoc tiếng Việt giải thích khóa/transaction, không thêm thư viện, không ghi trực tiếp repository từ controller | Giữ các phần đạt, không refactor cơ học; cần review độc lập và kiểm UI thật trước Done. |

Đối chiếu theo UMLet trong bộ hồ sơ Object Design đã có và MC v0.5 mục 6–8. Business Rules v1.3 được truy qua BR-ID trong MC/Refined Use Cases; file BR gốc chưa truy xuất được ở phiên kiểm chứng này. Không xác nhận 51 Scenario E2E từ test fixture. Còn mở: tranh chấp nhập hàng/dừng bán xen kẽ, va chạm mã order có chủ đích, crash/restart tiến trình thật và ORD lịch sử, browser production, các route/lookup/simulator chờ chốt. Chưa PR, chưa merge, chưa Done.

