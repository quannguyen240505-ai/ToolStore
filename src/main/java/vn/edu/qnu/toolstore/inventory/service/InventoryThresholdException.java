package vn.edu.qnu.toolstore.inventory.service;

/** Lỗi nghiệp vụ khi thiết lập ngưỡng; không chứa thông tin nội bộ của Database. */
public final class InventoryThresholdException extends RuntimeException {

    public enum Reason {
        INVALID_VALUE, NOT_FOUND, INACTIVE
    }

    private final Reason reason;

    InventoryThresholdException(Reason reason) {
        super(switch (reason) {
            case INVALID_VALUE -> "Ngưỡng cảnh báo phải là số nguyên từ 0 đến 2147483647.";
            case NOT_FOUND -> "Không tìm thấy sản phẩm.";
            case INACTIVE -> "Không thể đổi ngưỡng của sản phẩm đã ngừng kinh doanh.";
        });
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
