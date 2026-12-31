# Issue #6 — Quản lý tài khoản và phân quyền ACC

Baseline develop `aa3d07666393d482c71c2d2da918ec0a59dedb1f`. Nhánh `feat/acc-account-management`.

## Kế hoạch

1. Mở rộng AccountManagementService với các giao kèo quản trị và khởi tạo OWNER. Kiểm tra vai trò khi đọc, khóa các hồ sơ theo thứ tự định danh khi ghi và kiểm lại quyền của actor trong transaction.
2. Tích hợp danh sách và hộp thoại quản trị bằng Main Layout và Shared Components. Mật khẩu tạm chỉ xuất hiện trong phản hồi thành công dành cho OWNER, với `Cache-Control: no-store`.
3. Kiểm chứng validation, quyền, vòng đời phiên và rollback trên MySQL 8.0.45. Chạy lại 44 ca Issue #5 rồi kiểm tra HTTP/UI trong môi trường DEV riêng.

## Ma trận truy vết

| Nghiệp vụ | Quy tắc và giao kèo | Acceptance Criteria liên quan | Ca kiểm thử |
| --- | --- | --- | --- |
| Danh sách, truy cập theo vai trò | UC-ACC-04, ACC-03–05, §2.2, §3.3 | Quản trị đúng phạm vi, kiểm quyền phía server | OWNER xem MANAGER/STAFF hoạt động và khóa. MANAGER, STAFF, khách và phiên giới hạn không đọc hoặc ghi được |
| Tạo và sửa liên hệ | UC-ACC-04, ACC-01–06, ACC-13–15, §3.1–3.2, §4.4 | Quản trị, validation, transaction và toàn vẹn dữ liệu | Tạo và sửa đúng trường, email/SĐT trùng kể cả đích khóa, không sửa username/role qua form liên hệ, rollback khi ghi profile lỗi |
| Khóa, mở khóa và đổi vai trò | UC-ACC-04, ACC-04/09/10, §2.4–2.5, §4.1–4.2 | Giữ giao kèo kiểm lại quyền và hiệu lực phiên | Từ chối đích ngoài phạm vi, thao tác lặp không tăng version, phiên cũ bị vô hiệu, mở khóa không phục hồi phiên |
| Đặt lại mật khẩu | UC-ACC-05, ACC-06/08/12/14–15, §4.3 | Phiên cũ bị thu hồi, bàn giao mật khẩu tạm một lần | Reset tài khoản hoạt động/khóa, kiểm tra CSRF, mật khẩu cũ hết hiệu lực, giữ trạng thái/role, bắt buộc đổi tạm |
| Khởi tạo OWNER | ACC-03/06/12, §3.4 | Duy nhất một OWNER, tạo an toàn | Khởi tạo từ cấu hình, chạy lại không tạo thêm OWNER, dữ liệu và hash nhất quán |
| Tích hợp | ODD v0.3 §3.3–3.4, Issue #15 | Giữ `recheckForWrite(ctx): void` và giao kèo ACC/SALE | 44 ca regression Issue #5, kiểm tra sự kiện sau khi phiên đã bị vô hiệu và ngoài transaction ACC |

## Quy tắc đã thống nhất và ghi chú review

- **Chuẩn hóa Email/SĐT (Quân đã xác nhận đồng ý):** Email được loại khoảng trắng hai đầu và chuyển chữ thường bằng `Locale.ROOT`. Số điện thoại Việt Nam lưu 10 chữ số bắt đầu bằng `0`, đầu `+84` được chuẩn hóa về `0`. Áp dụng thống nhất khi tạo, sửa tài khoản và khởi tạo OWNER.
- **Sửa tối thiểu Shared UI `nav-item.html` (Quân đã xác nhận đồng ý):** Đổi hai biểu thức `links[key]` thành `links.get(key)` để tra cứu động khóa menu từ bản đồ `links`, giữ nguyên cấu trúc giao diện và kiểm tra quyền hiện tại.
- **Xử lý lỗi truy vấn sau commit trong `showCredential()`:** Nếu tạo tài khoản hoặc đặt lại mật khẩu đã commit nhưng truy vấn nạp lại danh sách thất bại, controller vẫn trả HTTP `200` cùng `Cache-Control: no-store` qua `admin-credential-fallback.html` để xác nhận thao tác đã thành công và bàn giao mật khẩu tạm một lần, tránh hiển thị lỗi 503 gây hiểu nhầm.
- **Đối chiếu UI:** Đối chiếu source plugin Completion/Rearrange v0.4 (chưa xác minh trực tiếp canvas Figma vì giới hạn lượt đọc MCP).
- **Khởi tạo OWNER:** Chỉ nhận cấu hình khởi động (`TOOLSTORE_OWNER_*`). Môi trường đang chạy có thể bỏ cấu hình sau khi đã khởi tạo.
