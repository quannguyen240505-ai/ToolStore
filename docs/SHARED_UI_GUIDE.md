# Hướng dẫn Shared UI Foundation

Phạm vi hiện tại: Design System v0.4, Main Layout, Auth Layout, Sidebar theo vai trò, Header, Button, Input, Badge, Alert, Empty State Search, Pagination, Modal và CSS cho Table. Trang GET / chỉ minh họa giao diện, không có chức năng nghiệp vụ. Không mở thêm URL hoặc thay đổi Spring Security.

## Sử dụng

- static/css/app.css tập hợp Design Tokens, Base, Layout và Component. Không sao chép CSS nền tảng sang từng phân hệ.
- layouts/main :: layout(title, role, active, userName, links, preview, accountActions, content) nhận role dạng chuỗi từ AccountContext đã xác thực (OWNER, MANAGER, STAFF), active là key đang chọn, links là Map do Controller cung cấp, preview là boolean. Các key là cart, products, inventory, receipts, orders, account. Chỉ cung cấp link trang thực sự đã triển khai, trỏ đường dẫn nội bộ. Khi chưa có link, mục ở trạng thái không khả dụng.
- accountActions là fragment chứa thao tác tài khoản thật; khi chưa triển khai truyền fragment rỗng. Đăng xuất phải dùng POST với CSRF theo hợp đồng ACC, không dùng GET. Sidebar không thay thế kiểm tra phân quyền ở server.
- layouts/auth :: layout(title, content) dành cho màn hình đăng nhập; không giả lập Authentication.
- Xem foundation.html để tham khảo cú pháp. Các nút ở trang này chỉ là mẫu; không xử lý dữ liệu, không gửi form.

| Fragment | Tham số |
| --- | --- |
| button :: button | label, variant (primary / secondary / outline / danger), type (button / submit), disabled |
| input :: field | id, label, name, type, value, placeholder, error, required, disabled |
| badge :: badge | label, variant (success / warning / danger / neutral) |
| alert :: alert | message, variant (success / warning / danger) |
| empty-state :: empty | title, message |
| icon :: icon | name (danh sách SVG lấy từ HTML Prototype) |
| search :: search | id, name, label, placeholder, value |
| pagination :: pagination | current, total, previousUrl, nextUrl |
| modal :: modal | id, title, message, actions (fragment nút hoặc form) |

Dùng th:text để hiển thị dữ liệu, th:field cho form có binding phức tạp; không dùng th:utext cho dữ liệu người dùng. Không đưa mật khẩu vào value. URL, quyền, số tiền và tồn kho do server quyết định. ID phải duy nhất trong một trang. Không tự thêm thư viện hoặc CDN.

## Kiểm chứng

Chạy mvn -Pmysql-it clean verify với MySQL 8.0.45 và database toolstore_test đã cấu hình. Sau đó chạy mvn spring-boot:run với cấu hình database dev, mở http://localhost:8081/, kiểm tra bố cục, trạng thái disable, focus khi dùng Tab và độ co giãn cửa sổ. Các URL nghiệp vụ vẫn phải bị chặn.

## Phần tiếp theo

Dialog dùng Bootstrap WebJar, nút mẫu chỉ đóng Dialog, không gọi nghiệp vụ. Search là trường nhập trong form do phân hệ định nghĩa. Pagination nhận link nội bộ do Controller tạo, trang không khả dụng truyền null; chưa xử lý truy vấn hay phân trang trong UI.
Brand và icon dùng đường nét từ HTML Prototype INV/ORD v0.4. Avatar dùng biểu tượng chung, Header hiện tại chỉ có mục breadcrumb cuối; bổ sung breadcrumb nhiều cấp khi có các màn hình thật. Font ưu tiên Inter, fallback Segoe UI/Arial khi chưa có font Inter local. Các trang lỗi và Auth Layout cần đối chiếu khi ACC triển khai. Không tự mở thêm URL nghiệp vụ.
