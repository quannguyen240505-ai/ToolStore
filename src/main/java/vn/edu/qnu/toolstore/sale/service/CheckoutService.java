package vn.edu.qnu.toolstore.sale.service;

import java.util.Comparator;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import vn.edu.qnu.toolstore.account.AccountAccessService;
import vn.edu.qnu.toolstore.account.AccountContext;
import vn.edu.qnu.toolstore.account.domain.AccountRoles;
import vn.edu.qnu.toolstore.cart.repository.StaffCartRepository;
import vn.edu.qnu.toolstore.sale.domain.CheckoutAttempt;
import vn.edu.qnu.toolstore.sale.domain.CheckoutPage;
import vn.edu.qnu.toolstore.sale.domain.CheckoutState;
import vn.edu.qnu.toolstore.sale.domain.SaleResult;
import vn.edu.qnu.toolstore.sale.domain.CheckoutView;
import vn.edu.qnu.toolstore.sale.domain.PaymentCommand;
import vn.edu.qnu.toolstore.sale.domain.PaymentDecision;
import vn.edu.qnu.toolstore.sale.service.payment.CashStrategy;
import vn.edu.qnu.toolstore.sale.service.payment.TransferStrategy;
import vn.edu.qnu.toolstore.sale.service.payment.TransferSimulator;
import vn.edu.qnu.toolstore.sale.repository.CheckoutAttemptRepository;

@Service
public class CheckoutService {

    private static final Comparator<UUID> ID_ORDER = Comparator.comparing(UUID::toString);

    private final AccountAccessService access;
    private final StaffCartRepository carts;
    private final CheckoutAttemptRepository attempts;
    private final ObjectProvider<TransferSimulator> transferSimulators;

    CheckoutService(AccountAccessService access, StaffCartRepository carts, CheckoutAttemptRepository attempts,
            ObjectProvider<TransferSimulator> transferSimulators) {
        this.access = access;
        this.carts = carts;
        this.attempts = attempts;
        this.transferSimulators = transferSimulators;
    }

    // MC-SALE-07: tra cứu bằng phiên hiện hành, không khôi phục page/phiên cũ.
    // Không lộ sự tồn tại của lượt nếu request không đúng chủ.
    @Transactional(readOnly = true)
    public SaleResult result(AccountContext ctx, UUID id) {
        var current = access.requireRole(AccountRoles.STAFF);
        if (ctx == null || !current.id().equals(ctx.id())
                || !current.role().equals(ctx.role())
                || current.securityVersion() != ctx.securityVersion() || ctx.mustChangePassword()) {
            throw new AccessDeniedException("Không có quyền tra cứu lượt thanh toán");
        }
        var attempt = attempts.findById(Objects.requireNonNull(id))
                .filter(candidate -> current.id().equals(candidate.getOwnerId()))
                .orElseThrow(() -> new AccessDeniedException("Không có quyền tra cứu lượt thanh toán"));

        return switch (attempt.getState()) {
            case COMPLETED, FAILED -> Objects.requireNonNull(attempt.getResult(), "Thiếu kết quả đã lưu");
            case OPEN, PROCESSING, ENDED -> SaleResult.status(attempt.getAttemptId(), attempt.getState());
        };
    }

    /** MC-SALE-03: cập nhật trên snapshot OPEN, chỉ lựa chọn strategy ở server. */
    @Transactional
    public CheckoutView payment(AccountContext ctx, CheckoutPage page, PaymentCommand cmd) {
        Objects.requireNonNull(cmd);
        var attempt = lockPageAttempt(ctx, page, cmd.attemptId());
        PaymentDecision decision = null;
        if (cmd.method() != null) {
            attempt.selectMethod(cmd.method());
        } else {
            var method = attempt.getSelectedMethod();
            if (method == null) {
                throw new IllegalStateException("Chưa chọn phương thức thanh toán");
            }
            decision = switch (method) {
                case CASH -> new CashStrategy().evaluate(attempt.getTotalVnd(), cmd.input());
                case BANK_TRANSFER -> {
                    // Chưa có quy tắc triển khai simulator thì từ chối kỹ thuật, không giả kết quả.
                    var simulator = transferSimulators.getIfAvailable();
                    if (simulator == null) {
                        throw new IllegalStateException("Chưa cấu hình mô phỏng chuyển khoản");
                    }
                    yield new TransferStrategy(simulator).evaluate(attempt.getTotalVnd(), cmd.input());
                }
            };
            attempt.apply(decision);
        }
        attempts.save(attempt);
        return new CheckoutView(attempt.getAttemptId(), attempt.getState(), attempt.getConfirmedAt(),
                attempt.lines(), attempt.getTotalVnd(), attempt.getSelectedMethod(), attempt.getPayment(),
                decision == null ? null : decision.reason(), decision == null ? null : decision.shortfallVnd());
    }

    /** MC-SALE-05: chủ động kết thúc OPEN, không thay đổi giỏ hay lượt đã tiếp nhận. */
    @Transactional
    public void end(AccountContext ctx, CheckoutPage page, UUID id) {
        var attempt = lockPageAttempt(ctx, page, id);
        attempt.end();
        attempts.save(attempt);
    }

    // Dùng context mới từ phiên hiện hành, tuyệt đối không dùng context T2 cho thao tác HTTP.
    private CheckoutAttempt lockPageAttempt(AccountContext ctx, CheckoutPage page, UUID id) {
        var current = access.requireRole(AccountRoles.STAFF);
        if (ctx == null || page == null || !current.id().equals(ctx.id())
                || !current.role().equals(ctx.role()) || current.securityVersion() != ctx.securityVersion()
                || ctx.mustChangePassword() || !page.sessionId().equals(currentSessionId())) {
            throw new AccessDeniedException("Không có quyền thao tác lượt thanh toán");
        }

        access.recheckForWrite(current);
        var candidate = attempts.findById(Objects.requireNonNull(id))
                .filter(value -> current.id().equals(value.getOwnerId()))
                .orElseThrow(() -> new AccessDeniedException("Không có quyền thao tác lượt thanh toán"));
        var cartId = candidate.getCartId();
        carts.lockByOwner(current.id()).filter(value -> cartId.equals(value.getCartId()))
                .orElseThrow(() -> new IllegalStateException("Không tìm thấy giỏ của lượt thanh toán"));
        var attempt = attempts.lockById(id);
        if (!current.id().equals(attempt.getOwnerId()) || !cartId.equals(attempt.getCartId())
                || !page.sessionId().equals(attempt.getSessionId())
                || !page.pageId().equals(attempt.getPageId())) {
            throw new AccessDeniedException("Không có quyền thao tác lượt thanh toán");
        }
        if (attempt.getState() != CheckoutState.OPEN) {
            throw new IllegalStateException("Lượt thanh toán không còn mở");
        }
        return attempt;
    }

    private static String currentSessionId() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            var session = attributes.getRequest().getSession(false);
            if (session != null) {
                return session.getId();
            }
        }
        throw new AccessDeniedException("Phiên đăng nhập không hợp lệ");
    }

    // MC-SALE-05: nhận session ID từ SessionEndedEvent tin cậy, không phải từ request.
    // Không lấy khóa ACC sau khóa giỏ. Transaction riêng, khóa hết giỏ trước hết lượt.
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void endOpenForSession(String sessionId) {
        if (sessionId == null || sessionId.isBlank()) {
            throw new IllegalArgumentException("Thiếu định danh phiên đã kết thúc");
        }
        var candidates = attempts.findOpenBySessionId(sessionId).stream()
                .map(attempt -> new OpenCandidate(attempt.getAttemptId(), attempt.getCartId(), attempt.getOwnerId()))
                .sorted(Comparator.comparing(OpenCandidate::attemptId, ID_ORDER))
                .toList();

        var ownersByCart = new TreeMap<UUID, UserAccountIdentifier>(ID_ORDER);
        for (var candidate : candidates) {
            var previous = ownersByCart.putIfAbsent(candidate.cartId(), candidate.ownerId());
            if (previous != null && !previous.equals(candidate.ownerId())) {
                throw new IllegalStateException("Chủ giỏ không nhất quán");
            }
        }
        ownersByCart.forEach((cartId, ownerId) -> carts.lockByOwner(ownerId)
                .filter(cart -> cartId.equals(cart.getCartId()))
                .orElseThrow(() -> new IllegalStateException("Không tìm thấy giỏ của lượt thanh toán")));

        for (var candidate : candidates) {
            var attempt = attempts.lockById(candidate.attemptId());
            if (!candidate.cartId().equals(attempt.getCartId())
                    || !candidate.ownerId().equals(attempt.getOwnerId())) {
                throw new IllegalStateException("Lượt thanh toán không nhất quán với giỏ");
            }
            // Sau khi khóa phải đọc lại: T1 có thể đã chuyển OPEN thành PROCESSING.
            if (attempt.getState() == CheckoutState.OPEN && sessionId.equals(attempt.getSessionId())) {
                attempt.end();
                attempts.save(attempt);
            }
        }
    }

    private record OpenCandidate(UUID attemptId, UUID cartId, UserAccountIdentifier ownerId) {
    }
}
