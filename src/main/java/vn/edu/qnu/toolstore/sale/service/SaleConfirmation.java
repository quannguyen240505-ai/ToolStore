package vn.edu.qnu.toolstore.sale.service;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.edu.qnu.toolstore.account.AccountContext;
import vn.edu.qnu.toolstore.sale.domain.CheckoutPage;
import vn.edu.qnu.toolstore.sale.domain.CheckoutState;
import vn.edu.qnu.toolstore.sale.domain.SaleResult;

/** Điều phối T1 và T2 qua hai transaction độc lập; không replay khi commit chưa rõ. */
@Service
class SaleConfirmation {
    private static final Logger LOG = LoggerFactory.getLogger(SaleConfirmation.class);
    private final CheckoutService checkout;
    private final SaleFinalizer finalizer;
    private final TransactionTemplate t2;

    SaleConfirmation(CheckoutService checkout, SaleFinalizer finalizer, PlatformTransactionManager manager) {
        this.checkout = checkout;
        this.finalizer = finalizer;
        this.t2 = new TransactionTemplate(manager);
        t2.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    SaleResult confirm(AccountContext ctx, CheckoutPage page, UUID id) {
        var accepted = checkout.acceptForFinalization(ctx, page, id);
        if (accepted.acceptedContext() == null) return accepted.result();
        var completion = new AtomicInteger(TransactionSynchronization.STATUS_UNKNOWN);
        try {
            return t2.execute(status -> {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override public void afterCompletion(int status) { completion.set(status); }
                });
                return finalizer.finalizeAccepted(id, accepted.acceptedContext());
            });
        } catch (RuntimeException failure) {
            LOG.error("Không hoàn tất T2 của lượt {}", id, failure);
            if (completion.get() == TransactionSynchronization.STATUS_ROLLED_BACK) {
                try {
                    return finalizer.markFailed(id, "Không thể hoàn tất bán hàng. Giỏ hàng được giữ nguyên.");
                } catch (RuntimeException recordingFailure) {
                    LOG.error("Chưa ghi được kết quả thất bại của lượt {}", id, recordingFailure);
                }
            }
            // Sau mất kết nối, lỗi commit hoặc không ghi được FAILED, tra cứu lại; không tự chạy T2.
            return SaleResult.status(id, CheckoutState.PROCESSING);
        }
    }
}
