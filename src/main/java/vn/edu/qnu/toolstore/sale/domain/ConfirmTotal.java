package vn.edu.qnu.toolstore.sale.domain;

import java.util.Objects;
import java.util.UUID;

/** Chỉ nhận định danh preview do server phát, không nhận giá/tổng từ client. */
public record ConfirmTotal(UUID previewId) {
    public ConfirmTotal { Objects.requireNonNull(previewId); }
}
