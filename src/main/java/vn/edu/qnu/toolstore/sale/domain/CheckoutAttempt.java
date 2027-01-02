package vn.edu.qnu.toolstore.sale.domain;

import jakarta.persistence.AttributeOverride;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;

/** Aggregate của lượt thanh toán. Service chịu trách nhiệm kiểm quyền, phiên và thứ tự khóa. */
@Entity
@Table(name = "checkout_attempt", indexes = {
    @Index(name = "idx_checkout_session_state", columnList = "session_id,state")
})
public class CheckoutAttempt {

    @Id
    @Column(name = "attempt_id", nullable = false, updatable = false)
    private UUID attemptId;

    @Column(name = "cart_id", nullable = false, updatable = false)
    private UUID cartId;

    // Ràng buộc DB bổ sung: chỉ OPEN/PROCESSING giữ active_cart_id.
    // MySQL cho phép nhiều NULL trong unique index, nên các lượt lịch sử không xung đột.
    @Column(name = "active_cart_id", unique = true)
    private UUID activeCartId;

    @Embedded
    @AttributeOverride(name = "userAccountId",
            column = @Column(name = "owner_id", nullable = false, updatable = false))
    private UserAccountIdentifier ownerId;

    @Column(name = "accepted_security_version")
    private Long acceptedSecurityVersion;
    @Column(name = "session_id", nullable = false, updatable = false)
    private String sessionId;
    @Column(name = "page_id", nullable = false, updatable = false)
    private UUID pageId;
    @Column(name = "confirmed_at", nullable = false, updatable = false)
    private Instant confirmedAt;
    @Column(name = "confirmed_cart_version", nullable = false, updatable = false)
    private long confirmedCartVersion;
    @Column(name = "total_vnd", nullable = false, updatable = false)
    private long totalVnd;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private CheckoutState state;
    @Enumerated(EnumType.STRING)
    @Column(name = "selected_method")
    private PaymentKind selectedMethod;

    @ElementCollection
    @CollectionTable(name = "checkout_line", joinColumns = @JoinColumn(name = "attempt_id"),
            uniqueConstraints = @UniqueConstraint(columnNames = {"attempt_id", "product_id"}))
    private List<CheckoutLine> lines = new ArrayList<>();

    @Embedded
    private PaymentInfo payment;
    @Embedded
    private SaleResult result;

    protected CheckoutAttempt() {
        // JPA
    }

    public CheckoutAttempt(UUID cartId, UserAccountIdentifier ownerId, String sessionId,
            UUID pageId, Instant confirmedAt, long confirmedCartVersion, List<CheckoutLine> lines) {
        this.cartId = Objects.requireNonNull(cartId);
        this.ownerId = Objects.requireNonNull(ownerId);
        this.pageId = Objects.requireNonNull(pageId);
        this.confirmedAt = Objects.requireNonNull(confirmedAt);
        if (sessionId == null || sessionId.isBlank() || sessionId.length() > 255
                || confirmedCartVersion < 0 || lines == null || lines.isEmpty()) {
            throw new IllegalArgumentException("Snapshot lượt thanh toán không hợp lệ");
        }
        List<CheckoutLine> snapshot = List.copyOf(lines);
        var productIds = new HashSet<ProductIdentifier>();
        long total = 0;
        for (CheckoutLine line : snapshot) {
            if (!productIds.add(line.getProductId())) {
                throw new IllegalArgumentException("Snapshot có sản phẩm trùng");
            }
            total = Math.addExact(total, line.lineTotalVnd());
        }
        this.attemptId = UUID.randomUUID();
        this.activeCartId = cartId;
        this.sessionId = sessionId;
        this.confirmedCartVersion = confirmedCartVersion;
        this.lines.addAll(snapshot);
        this.totalVnd = total;
        this.state = CheckoutState.OPEN;
    }

    public UUID getAttemptId() { return attemptId; }
    public UUID getCartId() { return cartId; }
    public UserAccountIdentifier getOwnerId() { return ownerId; }
    public Long getAcceptedSecurityVersion() { return acceptedSecurityVersion; }
    public String getSessionId() { return sessionId; }
    public UUID getPageId() { return pageId; }
    public Instant getConfirmedAt() { return confirmedAt; }
    public long getConfirmedCartVersion() { return confirmedCartVersion; }
    public long getTotalVnd() { return totalVnd; }
    public CheckoutState getState() { return state; }
    public PaymentKind getSelectedMethod() { return selectedMethod; }
    public PaymentInfo getPayment() { return payment; }
    public SaleResult getResult() { return result; }
    public List<CheckoutLine> lines() { return List.copyOf(lines); }

    public void selectMethod(PaymentKind kind) {
        requireState(CheckoutState.OPEN);
        Objects.requireNonNull(kind);
        if (selectedMethod != kind) {
            selectedMethod = kind;
            payment = null;
        }
    }

    public void apply(PaymentDecision decision) {
        requireState(CheckoutState.OPEN);
        Objects.requireNonNull(decision);
        if (selectedMethod == null) {
            throw new IllegalStateException("Chưa chọn phương thức thanh toán");
        }
        switch (decision.kind()) {
            case ACCEPTED -> {
                if (decision.info().getMethod() != selectedMethod || !decision.info().matchesTotal(totalVnd)) {
                    throw new IllegalArgumentException("Thông tin thanh toán không khớp snapshot");
                }
                payment = decision.info();
            }
            case RETRY -> {
                if (selectedMethod != PaymentKind.CASH
                        || (decision.shortfallVnd() != null && decision.shortfallVnd() > totalVnd)) {
                    throw new IllegalArgumentException("Chỉ tiền mặt được nhập lại trong cùng lượt");
                }
                payment = null;
            }
            case END -> {
                if (selectedMethod != PaymentKind.BANK_TRANSFER) {
                    throw new IllegalArgumentException("Kết quả mô phỏng không hợp lệ");
                }
                end();
            }
        }
    }

    /** MC-SALE-06: chỉ gọi dưới khóa lượt, sau khi service kiểm quyền và version trong T1. */
    public void accept(long securityVersion) {
        requireState(CheckoutState.OPEN);
        if (securityVersion < 0 || payment == null || selectedMethod != payment.getMethod()
                || !payment.matchesTotal(totalVnd)) {
            throw new IllegalStateException("Lượt thanh toán chưa đủ điều kiện tiếp nhận");
        }
        acceptedSecurityVersion = securityVersion;
        state = CheckoutState.PROCESSING;
    }

    /** MC-SALE-08: kiểm lại các bất biến của T1 dưới khóa lượt ở T2. */
    public void verifyAcceptedForFinalization(long currentCartVersion, long securityVersion) {
        requireState(CheckoutState.PROCESSING);
        if (acceptedSecurityVersion == null || acceptedSecurityVersion != securityVersion
                || confirmedCartVersion != currentCartVersion || payment == null
                || selectedMethod != payment.getMethod() || !payment.matchesTotal(totalVnd)) {
            throw new IllegalStateException("Lượt đã tiếp nhận không khớp dữ liệu ghi nhận");
        }
    }

    /** Callback hết phiên chỉ được gọi cho OPEN sau khi đọc lại state dưới khóa. */
    public void end() {
        requireState(CheckoutState.OPEN);
        selectedMethod = null;
        payment = null;
        state = CheckoutState.ENDED;
        activeCartId = null;
    }

    public void complete(SaleResult completed) {
        requireState(CheckoutState.PROCESSING);
        Objects.requireNonNull(completed);
        if (completed.getState() != CheckoutState.COMPLETED
                || !attemptId.equals(completed.getAttemptId())) {
            throw new IllegalArgumentException("Kết quả hoàn tất không thuộc lượt thanh toán");
        }
        result = completed;
        state = CheckoutState.COMPLETED;
        activeCartId = null;
    }

    /**
     * MC-SALE-09: caller phải có bằng chứng T2 chưa commit hoặc đã rollback,
     * và kiểm tra không có đơn hoàn tất. Không suy luận thất bại từ timeout.
     */
    public void fail(String reason) {
        requireState(CheckoutState.PROCESSING);
        result = SaleResult.failed(attemptId, reason);
        state = CheckoutState.FAILED;
        activeCartId = null;
    }

    private void requireState(CheckoutState required) {
        if (state != required) {
            throw new IllegalStateException("Thao tác không hợp lệ ở trạng thái " + state);
        }
    }
}
