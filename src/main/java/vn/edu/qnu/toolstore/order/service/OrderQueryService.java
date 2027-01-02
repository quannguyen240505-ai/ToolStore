package vn.edu.qnu.toolstore.order.service;

import java.util.ArrayList;
import java.util.HashMap;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.qnu.toolstore.account.AccountAccessService;
import vn.edu.qnu.toolstore.account.AccountRoles;
import vn.edu.qnu.toolstore.order.dto.OrderDetailView;
import vn.edu.qnu.toolstore.order.dto.OrderHistoryItem;
import vn.edu.qnu.toolstore.order.dto.OrderLineView;
import vn.edu.qnu.toolstore.order.dto.OrderSummaryView;
import vn.edu.qnu.toolstore.order.repository.OrderQueryRepository;
import vn.edu.qnu.toolstore.sale.domain.OrderLineDetail;
import vn.edu.qnu.toolstore.sale.domain.ToolStoreOrder;

@Service
@Transactional(readOnly = true)
public class OrderQueryService {
    private static final int PAGE_SIZE = 10;
    private final AccountAccessService access;
    private final OrderQueryRepository orders;
    private final OrderLookupRateLimiter limiter;

    public OrderQueryService(AccountAccessService access, OrderQueryRepository orders, OrderLookupRateLimiter limiter) {
        this.access = access;
        this.orders = orders;
        this.limiter = limiter;
    }

    /** Tra cứu đơn hoàn tất trong phạm vi tài khoản, phân trang từ 1. */
    public Page<OrderHistoryItem> history(int page) {
        var account = access.requireRole(AccountRoles.MANAGER, AccountRoles.STAFF);
        if (page < 1) {
            throw new OrderQueryException(OrderQueryException.Reason.INVALID_PAGE, "Số trang phải từ 1 trở lên.");
        }
        var pageable = PageRequest.of(page - 1, PAGE_SIZE);
        var result = AccountRoles.STAFF.equals(account.role())
                ? orders.findCompletedBySeller(account.id(), pageable) : orders.findCompleted(pageable);
        return result.map(OrderQueryService::historyItem);
    }

    /** Chỉ trả chi tiết khi tài khoản có quyền xem đơn. */
    public OrderDetailView detail(String code) {
        var account = access.requireRole(AccountRoles.MANAGER, AccountRoles.STAFF);
        validateCode(code);
        if (AccountRoles.STAFF.equals(account.role())) {
            var own = orders.findCompletedByCodeAndSeller(code, account.id());
            if (own.isPresent()) {
                return full(own.get());
            }
            if (orders.findCompletedByCode(code).isPresent()) {
                throw new AccessDeniedException("Đơn ngoài phạm vi quyền.");
            }
            throw notFound();
        }
        return full(orders.findCompletedByCode(code).orElseThrow(OrderQueryService::notFound));
    }

    /** Tra cứu chính xác mã đơn; STAFF ngoài phạm vi chỉ nhận bản tóm tắt. */
    public OrderSummaryView lookupByCode(String code) {
        var account = access.requireRole(AccountRoles.MANAGER, AccountRoles.STAFF);
        // Tính cả mã sai định dạng hoặc không tồn tại; không ảnh hưởng SALE/CART.
        if (!limiter.tryAcquire(account.id())) {
            throw new OrderQueryException(OrderQueryException.Reason.RATE_LIMIT,
                    "Đã đạt giới hạn 10 lượt trong 60 giây. Vui lòng thử lại sau.");
        }
        validateCode(code);
        var order = orders.findCompletedByCode(code).orElseThrow(OrderQueryService::notFound);
        if (AccountRoles.STAFF.equals(account.role()) && !account.id().equals(order.getUserAccountIdentifier())) {
            return new OrderSummaryView(order.getOrderCode(), order.getSoldAt(), order.getOrderStatus(), total(order));
        }
        return full(order);
    }

    private static void validateCode(String code) {
        if (code == null || !code.matches("DH-[A-Z0-9]{8}")) {
            throw new OrderQueryException(OrderQueryException.Reason.INVALID_CODE,
                    "Mã đơn phải gồm DH- và 8 ký tự chữ in hoa hoặc chữ số.");
        }
    }

    private static OrderQueryException notFound() {
        return new OrderQueryException(OrderQueryException.Reason.NOT_FOUND, "Không tìm thấy đơn hàng phù hợp.");
    }

    private static long total(ToolStoreOrder order) {
        return order.getTotal().getNumber().longValueExact();
    }

    private static OrderHistoryItem historyItem(ToolStoreOrder order) {
        return new OrderHistoryItem(order.getOrderCode(), order.getSoldAt(), order.getOrderStatus(),
                total(order), order.getSellerNameSnapshot());
    }

    /** Ghép theo ProductIdentifier; không truy vấn lại Product Catalog. */
    private static OrderDetailView full(ToolStoreOrder order) {
        var details = new HashMap<ProductIdentifier, OrderLineDetail>();
        for (var detail : order.getLineDetails()) {
            if (details.put(detail.getProductId(), detail) != null) {
                throw inconsistent();
            }
        }
        var lines = new ArrayList<OrderLineView>();
        long sum = 0;
        for (var line : order.getOrderLines()) {
            var detail = details.remove(line.getProductIdentifier());
            if (detail == null) {
                throw inconsistent();
            }
            int quantity = line.getQuantity().getAmount().intValueExact();
            long subtotal = line.getPrice().getNumber().longValueExact();
            if (quantity <= 0 || detail.getUnitPriceVnd() <= 0
                    || Math.multiplyExact(quantity, detail.getUnitPriceVnd()) != subtotal) {
                throw inconsistent();
            }
            sum = Math.addExact(sum, subtotal);
            lines.add(new OrderLineView(detail.getSku(), line.getProductName(), detail.getUnitPriceVnd(), quantity, subtotal));
        }
        var payment = order.getPaymentInfo();
        if (lines.isEmpty() || !details.isEmpty() || sum != total(order) || payment == null) {
            throw inconsistent();
        }
        return new OrderDetailView(order.getOrderCode(), order.getSoldAt(), order.getOrderStatus(), sum,
                order.getSellerNameSnapshot(), lines, payment.getMethod(), payment.getCashGivenVnd(),
                payment.getChangeVnd(), payment.getTransferCode());
    }

    private static IllegalStateException inconsistent() {
        return new IllegalStateException("Snapshot đơn hàng không nhất quán.");
    }
}
