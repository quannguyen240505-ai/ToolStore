package vn.edu.qnu.toolstore.inventory.service;

/** Lỗi nghiệp vụ an toàn để hiển thị cho người dùng. */
public final class ReceiptException extends RuntimeException {

    private final boolean missing;

    public ReceiptException(String message) {
        this(message, false);
    }

    private ReceiptException(String message, boolean missing) {
        super(message);
        this.missing = missing;
    }

    static ReceiptException notFound() {
        return new ReceiptException("Không tìm thấy phiếu nhập.", true);
    }

    public boolean isMissing() { return missing; }
}
