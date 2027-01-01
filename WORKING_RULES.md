# ToolStore — Quy tắc làm việc nhóm

**Phiên bản:** v1.1 — Cập nhật theo nền tảng hiện tại
**Ngày:** 30/12/2026
**Phạm vi:** Implementation, Integration, Testing, Code Review và Handover.
**Trạng thái:** Bản cập nhật để nhóm thống nhất; không thay thế tài liệu thiết kế hoặc quy tắc Git đã duyệt.

## 1. Mục đích

Thống nhất cách nhận việc, tổ chức source code, cấu hình môi trường, triển khai, kiểm thử, review và bàn giao giữa ba thành viên. Quy tắc này bổ sung cho quy tắc Git hiện hành; không thay thế Business Rules, Object Design, Method Contracts, Design System hoặc quy định bảo vệ branch.

Ưu tiên giải pháp đơn giản, đúng yêu cầu giảng viên, có thể giải thích và bảo trì. Không tự mở rộng phạm vi đồ án, thêm kiến trúc hoặc công nghệ chỉ để tăng độ phức tạp.

## 2. Phân công và trách nhiệm

| Thành viên | GitHub | Phạm vi |
|---|---|---|
| Quân | `quannguyen240505-ai` | INV — Tồn kho; ORD — Đơn hàng; Shared Foundation và điều phối tích hợp |
| Sáng | `Phanvansang2911` | ACC — Tài khoản; PRD — Sản phẩm |
| Quốc | `buiminhquoc2004-collab` | CART — Giỏ hàng; SALE — Bán hàng |

Mỗi người chịu trách nhiệm về code, Test, tài liệu kỹ thuật và lỗi phát sinh trong phạm vi phụ trách. Thay đổi liên phân hệ phải trao đổi với người sở hữu trước khi thực hiện. Shared Foundation do Quân điều phối; thay đổi ảnh hưởng toàn nhóm cần thống nhất.

Không làm thay toàn bộ Module của thành viên khác, không tự thay đổi phân công, không tích hợp dựa trên Method Contract chưa được chốt.

## 3. Nguồn thông tin chính thức

| Công cụ | Mục đích |
|---|---|
| [Google Drive](https://drive.google.com/drive/folders/1ndf9cIfjgdaKua_u5C4RBnYFPlbl-yLS?usp=drive_link) | Báo cáo, UML, Object Design, Method Contracts và minh chứng |
| [Folder 09 — References](https://drive.google.com/drive/folders/1zuEW3KHBmBtfqoLE4tWDsmaiE9gvLgiO) | Giáo trình và tài liệu tham khảo |
| [Figma](https://www.figma.com/design/QNzukT9fEkNE81kRVkaPPP/ToolStore-%E2%80%93-UI-UX-Design?node-id=2-3) | UI/UX, màn hình và Design System đã thống nhất |
| [GitHub Repository](https://github.com/quannguyen240505-ai/ToolStore) | Source code, Test, CI, Issue, PR và tài liệu kỹ thuật gắn với code |
| [Development Board](https://github.com/users/quannguyen240505-ai/projects/1) | Tiến độ Implementation; không dùng để theo dõi toàn bộ công việc thiết kế và báo cáo |

Căn cứ chính: bản mô tả đồ án của giảng viên, giáo trình Bruegge & Dutoit (đến Chapter 11 — Testing), tài liệu phân tích thiết kế và các quyết định nhóm đã chốt. Khi tài liệu mâu thuẫn hoặc thiếu thông tin, trao đổi để xác định phiên bản trước khi code; không tự suy diễn thành yêu cầu mới.

Tài liệu nhóm viết tiếng Việt, giữ thuật ngữ kỹ thuật tiếng Anh. Java identifiers, tên Branch và Conventional Commit sử dụng tiếng Anh.

## 4. Quy trình thực hiện một Issue

1. Đọc Issue, Acceptance Criteria, Use Case, Business Rules, Method Contracts và các phụ thuộc. Nếu chưa có Issue, tạo Issue hoặc trao đổi để bổ sung; không tạo trùng.
2. Kiểm tra Assignee, Module Label, Priority và Milestone phù hợp. Chuyển Issue sang **In Progress** khi thực sự bắt đầu.
3. Đồng bộ baseline đã thống nhất, kiểm tra Working Tree và tạo Branch theo quy tắc Git hiện hành. Không tự đổi baseline hoặc làm việc trực tiếp trên main/develop.
4. Triển khai đúng phạm vi; viết Test cho luồng thành công, lỗi nghiệp vụ, quyền truy cập, Rollback, Concurrency hoặc Idempotency nếu liên quan.
5. Đọc lại code và Diff; chạy Build/Test; cập nhật tài liệu kỹ thuật cần thiết; Commit và Push theo quy tắc Git.
6. Tạo PR về develop, liên kết Issue, ghi rõ phạm vi, kết quả kiểm thử, phụ thuộc và giới hạn. Chuyển Issue sang **In Review** khi sẵn sàng review.
7. Nếu có Finding, chuyển về In Progress khi bắt đầu sửa, bổ sung Regression Test phù hợp và yêu cầu Review lại.
8. Chỉ đóng Issue và xác nhận Done khi Acceptance Criteria đạt, CI bắt buộc PASS, Review độc lập hoàn tất và PR đã Merge theo Branch Protection. Kiểm tra lại Board sau Merge.

### 4.1. Git và Code Review

- main là nhánh ổn định; develop là nhánh tích hợp.
- Tạo Branch theo chức năng, ví dụ feat/stock-receipt; không gom tất cả công việc cá nhân vào một Branch.
- Dùng Conventional Commits theo quy tắc Git của nhóm: type(scope): description.
- PR Feature hướng tới develop; không tự Merge PR của mình khi chưa đạt điều kiện bảo vệ Branch.
- Thành viên khác Review độc lập: Quân Review công việc của thành viên; Quốc hoặc Sáng Review công việc của Quân.
- CI bắt buộc PASS, giải quyết Finding, cập nhật baseline khi cần và không bỏ qua Branch Protection.
- Không force-push, xóa Branch đang được bảo vệ hoặc thay đổi lịch sử gây ảnh hưởng thành viên khác.
- Cách Merge và chiến lược phát hành tuân theo quy tắc Git đã thống nhất, không tự đặt quy tắc mới trong tài liệu này.
- Không mặc định PR vào develop sẽ tự đóng Issue; xác minh Issue và Board sau khi Merge.

## 5. Quản lý Development Board

Duy trì bốn trạng thái, chỉ theo dõi tiến độ Code/Implementation.

| Status | Ý nghĩa |
|---|---|
| Todo | Chưa bắt đầu hoặc đang chờ phụ thuộc |
| In Progress | Đang triển khai hoặc xử lý Finding |
| In Review | Đã sẵn sàng Review, chưa nghiệm thu cuối |
| Done | Đã nghiệm thu và tích hợp |

Priority:

- High: Blocker, nền tảng hoặc nghiệp vụ quan trọng.
- Medium: Chức năng thông thường.
- Low: Cải tiến không chặn tiến độ.

Không tự nâng toàn bộ công việc lên High.

Labels: module:acc, module:prd, module:inv, module:ord, module:cart, module:sale, module:shared; bổ sung bug, enhancement hoặc label hiện có khi phù hợp.

Milestones:

1. Iteration 1 — Tài khoản và sản phẩm.
2. Iteration 2 — Tồn kho và giỏ hàng.
3. Iteration 3 — Thanh toán và đơn hàng.
4. Iteration 4 — Mở rộng và nghiệm thu.

Các Workflow đang dùng gồm Auto-add to project, Item added to project, Item closed và Item reopened. Luôn kiểm tra trạng thái thực tế. Không đóng Issue để làm đẹp Board hoặc tạo Issue trùng lặp.

## 6. Quy tắc kỹ thuật và tích hợp

### 6.1. Toolchain và môi trường phát triển

| Thành phần | Baseline hiện tại |
|---|---|
| Java | JDK 25; giữ major version đã thống nhất |
| Maven | 3.9.16; Maven Wrapper của dự án là mốc tham chiếu |
| Spring Boot | 4.1.1 |
| Salespoint | 11.0.0 |
| MySQL | **8.0.45**, thống nhất giữa local và CI |
| MySQL Connector/J | 9.7.0 theo POM hiện tại |
| Frontend | Spring MVC, Thymeleaf, Bootstrap 5.3.8 WebJar |
| Kiến trúc | Modular Monolith |
| IDE | Spring Tool Suite (STS) được khuyến nghị |
| Quản lý phiên bản | Git và GitHub |
| Kiểm thử | JUnit, Spring Boot Test, Maven Surefire/Failsafe, JaCoCo; Robot Framework ở giai đoạn Acceptance Test |

Không tự nâng hoặc hạ phiên bản, thêm framework, chuyển sang Microservices, Angular/React, Docker, H2, Mockito hoặc Testcontainers. Không ảnh hưởng đến JDK/MySQL hoặc cấu hình của dự án khác trên máy thành viên.

STS là môi trường chính để đọc, sửa, Debug và chạy code/Test. PowerShell hoặc Terminal dùng khi cần thao tác Git, GitHub CLI, script và kiểm tra kỹ thuật. Workspace STS có thể tách riêng khỏi Repository; không clone lại nếu đã có Repository local.

### 6.2. Tổ chức source code

- Production Code: src/main/java, package gốc vn.edu.qnu.toolstore.
- Tài nguyên ứng dụng: src/main/resources.
- Test Code: src/test/java.
- Tài nguyên riêng của Test: src/test/resources.
- Tổ chức theo trách nhiệm của Module ACC, PRD, INV, ORD, CART, SALE, config và shared.
- Bên trong Module, phân chia Domain, Repository, Service và Web/Controller khi có trách nhiệm thực tế. Không tạo hàng loạt Package, interface hoặc Class trống.
- Constructor Injection; tuân thủ SOLID, DRY, KISS, YAGNI. Không tạo abstraction chỉ để áp dụng Pattern.
- Java identifiers bằng tiếng Anh; DTO dùng Request/Response phù hợp trách nhiệm; Database riêng sử dụng snake_case; CSS và HTML theo quy ước đã thống nhất.
- Không copy Fixture hoặc Spike nguyên trạng vào Production.

### 6.3. Cấu hình YAML và Database

Cấu hình ứng dụng đã được chuẩn hóa:

| File | Trách nhiệm |
|---|---|
| src/main/resources/application.yml | Cấu hình ứng dụng, MySQL DEV, JPA, Session, Thymeleaf và Salespoint |
| src/test/resources/application-test.yml | Cấu hình riêng cho Integration Test |
| STS Run Configurations | Biến môi trường local dành cho Development và Integration Test |
| GitHub Actions | Cấu hình môi trường CI |

Không duy trì song song file application.properties và application.yml có Property trùng nhau. Không hardcode mật khẩu; không commit Launch Configuration chứa secret.

| Môi trường | Schema | Tài khoản | Biến môi trường |
|---|---|---|---|
| Development | toolstore_dev | toolstore_dev | TOOLSTORE_DB_URL, TOOLSTORE_DB_USERNAME, TOOLSTORE_DB_PASSWORD |
| Integration Test | toolstore_test | toolstore_test | TOOLSTORE_TEST_DB_URL, TOOLSTORE_TEST_DB_USERNAME, TOOLSTORE_TEST_DB_PASSWORD |

Mỗi thành viên dùng Database local riêng. DEV và TEST phải tách schema, tài khoản và quyền. Không chạy Integration Test vào DEV hoặc Database dùng chung. Duy trì TestDatabaseGuard để kiểm chứng Database và tài khoản trước khi Hibernate thực hiện DDL. Không vô hiệu Guard hoặc thay đổi cấu hình chỉ để vượt qua lỗi kiểm thử.

Giữ mặc định bind 127.0.0.1, HTTP Port 8081, Session timeout 30 phút, HttpOnly, SameSite và các thiết lập Security hiện hành. READ_COMMITTED là Transaction Isolation đã thống nhất. Không tự đổi sang isolation khác. ddl-auto update đang dùng cho DEV/TEST; không mặc định phù hợp cho môi trường phát hành. Không commit local-data, dữ liệu thực, backup Database hoặc build output.

### 6.4. Nghiệp vụ và tích hợp

- Tuân thủ kiến trúc, Transaction Boundary, thứ tự khóa và Method Contracts đã duyệt. Không tạo cơ chế tồn kho song song với Salespoint; không trừ tồn kho hai lần khi hoàn tất đơn.
- Không tự sửa Contract liên phân hệ, Schema dùng chung, cấu hình Security, CI hoặc Shared UI mà chưa thống nhất với người phụ trách.
- Giữ quyết định ACC: AccountAccessService.recheckForWrite(ctx): void; endOpenForSession chỉ kết thúc OPEN, không hủy PROCESSING đã tiếp nhận.
- AccountContext handoff trong T2, lấy fullName hiện hành dưới khóa tài khoản và comparator định danh phải được đối chiếu, thống nhất trước khi triển khai liên phân hệ. Không tự mở rộng Contract để giải quyết tích hợp.
- Số tiền VNĐ không dùng float/double; thời gian dùng Clock chung và đúng quy ước dự án.
- Server là nguồn quyết định quyền truy cập, số lượng, giá, tổng tiền, trạng thái và Transaction. Không chỉ dựa vào kiểm tra phía giao diện.
- Fixture dùng để kiểm chứng Mapping không phải Implementation Production. Không đưa Fixture test vào mã Production hoặc tuyên bố nghiệp vụ hoàn thành chỉ dựa trên Fixture.

### 6.5. Shared UI Foundation và Design System

- Tuân thủ Design System v0.4 và UI/UX đã thống nhất trên Figma; không tự thiết kế lại màn hình.
- Dùng Thymeleaf Layout và Fragment tái sử dụng; không lặp lại Header, Sidebar, Button, Form hoặc các Component đã có.
- Đối chiếu docs/SHARED_UI_GUIDE.md. CSS tổ chức theo Design Tokens, Base, Layout, Component và Module khi cần.
- Dùng Bootstrap WebJar hiện có; không thêm CDN hoặc thư viện UI khi chưa thống nhất.
- Dữ liệu người dùng hiển thị qua cơ chế escape của template; không dùng HTML không được kiểm soát. Label, Focus, trạng thái lỗi/disabled và điều hướng cần rõ ràng.
- Không coi việc ẩn Sidebar hoặc Button là thay thế kiểm tra quyền ở Server. CSRF và Authentication/Authorization phải được giữ nguyên.
- Trang Nền tảng ứng dụng tại / là trang kiểm chứng Shared Component, không phải Dashboard nghiệp vụ. Search, Pagination và Dialog mẫu không chứng minh chức năng nghiệp vụ đã triển khai.
- Auth Layout, Role Navigation, Font/Asset chính thức, Breadcrumb nhiều cấp và các trường hợp nghiệp vụ phải được đối chiếu thêm theo màn hình thực tế.

## 7. Kiểm thử và Definition of Done

### 7.1. Quy ước tổ chức Test

Áp dụng nguyên tắc trong Martin P. Robillard, Introduction to Software Design with Java, Third Edition, Springer, 2026, Chapter 5 — Unit Testing, Section 5.3 — Organizing Test Code, trang 102–103, Figure 5.2. Section 5.7 (trang 113) giải thích liên hệ với phạm vi Package và Encapsulation.

- Đặt Production Code và Test Code ở hai Source Folder riêng.
- Package của Unit Test phản chiếu Package của Production Code tương ứng.
- Unit Test Class thông thường mang tên Production Class và thêm hậu tố Test.
- Integration Test dùng hậu tố IT; Integration Test riêng một Module đặt gần Package tương ứng, Test liên phân hệ đặt trong integration.
- Test Utility và Fixture chỉ phục vụ Test, có Package hỗ trợ phù hợp và không đưa vào Production.
- Không bắt buộc tạo một Test Class riêng cho mỗi Class nếu không có hành vi độc lập cần kiểm chứng; ưu tiên kiểm thử hành vi có ý nghĩa.
- Tên Test Method phản ánh hành vi và điều kiện kiểm thử. Dùng Arrange–Act–Assert hoặc cấu trúc tương đương rõ ràng; tránh Test phụ thuộc thứ tự, dữ liệu thật hoặc Fixture dùng chung không kiểm soát.
- Không giảm Assertion, tắt Test hoặc bỏ qua lỗi để đạt PASS.

Ví dụ cách tổ chức:

```text
src/main/java/vn/edu/qnu/toolstore/inventory/domain/
    InventoryMetadata.java
    StockReceipt.java

src/test/java/vn/edu/qnu/toolstore/inventory/domain/
    InventoryMetadataTest.java
    StockReceiptTest.java

src/test/java/vn/edu/qnu/toolstore/integration/
    SalespointDomainMappingIT.java

src/test/java/vn/edu/qnu/toolstore/support/
    TestDatabaseGuard.java
    TestDatabaseGuardTest.java
```

Đây là quy ước tổ chức Unit Test, không phải yêu cầu gom toàn bộ Unit/Integration Test vào một Package hoặc viết Test cho mọi Class bất kể trách nhiệm.

### 7.2. Phạm vi kiểm thử

| Loại | Mục đích | Công cụ |
|---|---|---|
| Unit Test | Hành vi Domain, Validation, Business Rule | JUnit |
| Integration Test | Repository, Transaction, MySQL, tích hợp Salespoint | Spring Boot Test, MySQL thật |
| HTTP Integration Test | Route, Request/Response, Validation, Permission | Spring Boot Test và HTTP Client |
| Acceptance Test | Kiểm chứng luồng theo Scenario/Use Case | Robot Framework, project riêng |

Test Case căn cứ FR, BR, Use Case, Scenario, Method Contract và yêu cầu giảng viên. Đối với nghiệp vụ bán hàng cần kiểm chứng tối thiểu tính tổng tiền, số lượng hợp lệ, thiếu tồn, giảm tồn đúng một lần khi thành công, thất bại không giảm tồn và quyền truy cập. Bổ sung các trường hợp Rollback, Concurrency, Idempotency và lỗi nghiệp vụ phù hợp với phạm vi từng Issue.

Không tạo thêm công nghệ kiểm thử ngoài baseline đã thống nhất. Coverage là thông tin hỗ trợ, không thay thế Acceptance Criteria hoặc minh chứng nghiệp vụ.

### 7.3. Chạy kiểm thử

Có thể dùng Maven Wrapper, Maven CLI hoặc Maven Build trong STS với cùng toolchain.

```powershell
mvn clean verify
mvn -Pmysql-it clean verify
```

Chỉ chạy Integration Test sau khi xác minh Database Test an toàn. Trong STS, cấu hình Maven Build riêng cho ToolStore với Goals clean verify, Profile mysql-it, JDK 25 và ba biến TOOLSTORE_TEST_DB_*; mật khẩu chỉ ở local. Không cấu hình nhầm TOOLSTORE_DB_* hoặc chạy Test vào DEV.

GitHub Actions phải kiểm chứng checkpoint hiện tại trên MySQL 8.0.45. Không dùng kết quả Test của Commit cũ để kết luận Commit mới đã PASS.

### 7.4. Definition of Done

- [ ] Đúng phạm vi Issue và Acceptance Criteria.
- [ ] Business Rules, Method Contracts và UI đã duyệt được giữ nguyên.
- [ ] Code tổ chức đúng trách nhiệm, không tạo abstraction dư thừa.
- [ ] Unit Test và Regression Test liên quan PASS.
- [ ] Integration Test và kiểm thử liên phân hệ PASS nếu áp dụng.
- [ ] Kiểm tra quyền truy cập, Validation, Rollback, Concurrency và Idempotency nếu liên quan.
- [ ] Không có secret, thay đổi ngoài phạm vi hoặc lỗi chưa được báo cáo.
- [ ] Tài liệu kỹ thuật hoặc minh chứng kiểm thử được cập nhật đúng phạm vi.
- [ ] CI bắt buộc PASS; ghi rõ số Test chạy, Failure, Error, Skipped và môi trường.
- [ ] Review độc lập hoàn tất; Finding được xử lý.
- [ ] PR Merge đúng quy trình; Issue và Board cập nhật chính xác.

Không báo PASS cho Test chưa chạy. CI PASS ở một checkpoint không chứng minh checkpoint khác hoặc toàn bộ nghiệp vụ đã PASS. Không đánh dấu Done chỉ vì Build thành công hoặc Prototype hiển thị đúng.

## 8. Trao đổi và bàn giao

Cập nhật khi hoàn thành checkpoint, gặp Blocker, thay đổi Contract hoặc cần tích hợp. Không bắt buộc báo cáo dài mỗi ngày nếu không có thay đổi đáng kể.

Mẫu báo cáo:

```text
Thành viên / Module:
Issue / Branch / Commit SHA:
Đã hoàn thành:
Kiểm thử thực tế:
PR / CI / Evidence:
Blocker hoặc phụ thuộc:
Công việc tiếp theo:
```

Nếu có lỗi liên phân hệ, mô tả cách tái hiện, expected/actual, checkpoint và người phụ trách. Không tự sửa toàn bộ Module người khác để giải quyết nhanh.

Khi bàn giao Shared UI hoặc Contract, chỉ rõ file cần tham chiếu, hướng sử dụng, kết quả kiểm thử và giới hạn. Thành viên khác được bắt đầu từ baseline đã tích hợp, không copy các mẫu thử vào code nghiệp vụ mà không xem lại thiết kế.

## 9. Sử dụng AI hỗ trợ lập trình

Cung cấp cho AI quy tắc Git, file này, Issue, baseline, tài liệu thiết kế và Contract đúng phiên bản. Yêu cầu AI kiểm tra source hiện tại trước khi sửa; không tự đổi kiến trúc, mở rộng phạm vi, xóa Test, bỏ qua Security hoặc làm yếu Assertion để đạt PASS.

Không cung cấp password, token hoặc secret. Thành viên phải đọc Diff, xác minh Test, hiểu code và chịu trách nhiệm về code do AI hỗ trợ. AI không được tự Merge, giả định quyền GitHub/Drive hoặc tác động Database dùng chung.

AI hỗ trợ đọc, giải thích, đề xuất, tạo Patch và kiểm tra theo quyền truy cập thực tế. Không tuyên bố đã Push, Merge, chạy Test hoặc đọc tài liệu nếu chưa thực hiện. Áp dụng Patch trên đúng Branch/checkpoint, kiểm tra Diff và chạy Test tại máy trước khi Commit.

## 10. Checkpoint chuyển tiếp hiện tại (30/12/2026)

- M01–M03 đã tích hợp vào develop. PR #1 đã Merge, Merge Commit: 7bfa993c4503cc460c364db3763b1152e720d786.
- Issue #2 và #3 đã hoàn tất theo checkpoint M03; Shared UI Foundation được theo dõi tại Issue #4.
- Quân đang triển khai trên Branch feat/ui-foundation: Design Tokens, Main/Auth Layout, Header, Sidebar, Button, Input, Badge, Alert, Table CSS, Empty State, Search, Pagination và Dialog.
- Đã đồng bộ phần nền tảng theo HTML Prototype INV/ORD v0.4; logo/icon lấy từ Prototype. Font Inter local, Avatar thực tế, Breadcrumb nhiều cấp, các trạng thái Role và màn hình nghiệp vụ vẫn cần đối chiếu khi tích hợp.
- ToolStore đã khởi động trên STS với MySQL 8.0.45; cổng mặc định 8081. Trang / đã Render và Dialog mẫu hiển thị.
- Cấu hình đã chuyển sang application.yml và application-test.yml. Log Maven từ STS ngày 30/12/2026 lúc 14:16:35 (UTC+7): BUILD SUCCESS, 14 Unit Test + 17 Integration Test = 31/31 PASS, 0 Failure, 0 Error, 0 Skipped, 19.348 giây.
- Đây là Regression Test của nền tảng tại máy Quân, không phải kiểm thử đầy đủ mọi nghiệp vụ hay toàn bộ các Scenario của đồ án.
- Issue #4 vẫn chưa nghiệm thu cuối. Cần kiểm tra Diff/secret, cập nhật tài liệu kỹ thuật, tạo PR, CI PASS và Review độc lập trước khi Merge vào develop.
- Sau khi Shared UI Foundation đã tích hợp, các thành viên triển khai theo phân công, Iteration và phụ thuộc ACC/PRD → INV/CART → SALE/ORD; không thay đổi phân công hay bắt đầu liên phân hệ dựa trên Contract chưa được chốt.

Checkpoint trên là mốc tham khảo, không phải trạng thái cố định. GitHub Repository và Development Board là nơi cập nhật tiến độ Implementation thực tế.

## 11. Hiệu lực, thay đổi và tài liệu tham khảo

Bản v1.1 cập nhật bản v1.0 ngày 29/12/2026 sau khi nhóm thống nhất MySQL 8.0.45, chuyển YAML và có kết quả kiểm thử Shared UI Foundation. Bản này dùng để nhóm xác nhận; không mặc nhiên chứng minh mọi nội dung đã được cả ba thành viên phê duyệt.

Khi cần thay đổi, trao đổi nhóm, ghi lý do, cập nhật phiên bản tài liệu. Không áp dụng hồi tố để thay đổi thiết kế đã duyệt. Nếu mâu thuẫn với quy tắc Git, Method Contracts hoặc yêu cầu giảng viên, cần chốt lại trước khi áp dụng. Không duy trì nhiều bản quy tắc đang hoạt động song song.

### Tài liệu tham khảo

1. Bernd Bruegge, Allen H. Dutoit. Object-Oriented Software Engineering Using UML, Patterns, and Java, 3rd Edition, Pearson, 2010. Chapter 11 — Testing. Giáo trình chính theo yêu cầu giảng viên.
2. Martin P. Robillard. Introduction to Software Design with Java, 3rd Edition, Springer, 2026. Chapter 5 — Unit Testing; Section 5.3 — Organizing Test Code, trang 102–103, Figure 5.2; Section 5.7 — Encapsulation and Unit Testing, trang 113.
3. Tài liệu mô tả đồ án, Object Design, Method Contracts và Design System v0.4 của nhóm ToolStore.
4. [Salespoint Reference Documentation](https://st.inf.tu-dresden.de/SalesPoint/salespoint-reference.html).

### Lịch sử cập nhật

| Phiên bản | Ngày | Nội dung |
|---|---|---|
| v1.0 | 29/12/2026 | Quy tắc làm việc nhóm, GitHub Projects, Workflow, Testing, Review và Handover |
| v1.1 | 30/12/2026 | Cập nhật MySQL 8.0.45, STS, YAML, tổ chức Test theo Robillard, Shared UI Foundation, kết quả Local Regression và checkpoint M03/Issue #4 |

## Bổ sung quy ước ngôn ngữ mã nguồn (01/01/2027)

- Giữ tiếng Anh cho tên package, Class, Interface, Method, Variable, Constant, Annotation và tên phương thức kiểm thử.
- Viết Javadoc, Comment và ghi chú kỹ thuật bằng tiếng Việt có dấu, sử dụng UTF-8; giữ nguyên thuật ngữ chuyên ngành tiếng Anh như Transaction, Lock, Repository, Method Contracts và Business Rules khi phù hợp.
- Ghi chú tập trung vào trách nhiệm, điều kiện trước/sau, ranh giới quyền, thứ tự khóa, ranh giới Transaction và lý do thiết kế. Không ghi chú chỉ để lặp lại mã nguồn.
- Không dịch hoặc thay đổi kiểu dữ liệu, tên định danh, Annotation, cấu hình, chuỗi kỹ thuật hay logic nghiệp vụ trong đợt chuẩn hóa ghi chú.
- Không sửa hàng loạt phân hệ của thành viên khác đang triển khai; trao đổi trước để tránh merge conflict.
- Quy ước bổ sung này được đưa ra để nhóm xác nhận; không thay thế các Method Contracts hoặc Business Rules đã thống nhất.
