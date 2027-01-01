package vn.edu.qnu.toolstoremapping;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.money.MonetaryAmount;
import org.javamoney.moneta.Money;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.salespointframework.order.Order;
import org.salespointframework.order.OrderLine;
import org.salespointframework.quantity.Quantity;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;

@Entity
@DiscriminatorValue("M03_TOOL_STORE_ORDER")
public class MappingToolStoreOrder extends Order {

    @Column(unique = true, updatable = false)
    private String orderCode;

    @Column(unique = true, updatable = false)
    private UUID attemptId;

    private String sellerNameSnapshot;
    private Instant soldAt;

    @Embedded
    private MappingPaymentInfo paymentInfo;

    @ElementCollection
    @CollectionTable(name = "m03_order_line_detail", joinColumns = @JoinColumn(name = "order_id"),
            uniqueConstraints = @UniqueConstraint(columnNames = {"order_id", "product_id"}))
    private List<MappingOrderLineDetail> details = new ArrayList<>();

    protected MappingToolStoreOrder() {
    }

    public MappingToolStoreOrder(UserAccountIdentifier seller, String orderCode, UUID attemptId,
            String sellerNameSnapshot, Instant soldAt, MappingPaymentInfo paymentInfo) {
        super(seller);
        this.orderCode = orderCode;
        this.attemptId = attemptId;
        this.sellerNameSnapshot = sellerNameSnapshot;
        this.soldAt = soldAt;
        this.paymentInfo = paymentInfo;
    }

    public OrderLine addLockedLine(ProductIdentifier productId, String sku, String name, int quantity, long unitVnd) {
        if (quantity <= 0 || unitVnd <= 0
                || details.stream().anyMatch(detail -> detail.getProductId().equals(productId))) {
            throw new IllegalArgumentException("Invalid or duplicate locked order line");
        }
        Math.multiplyExact(unitVnd, quantity);
        var line = super.addOrderLine(new MappingLockedPriceProduct(productId, name, unitVnd), Quantity.of(quantity));
        details.add(new MappingOrderLineDetail(productId, sku, unitVnd));
        return line;
    }

    @Override
    public MonetaryAmount getTotal() {
        // Salespoint's empty Totalable is EUR, including empty charge lines.
        // Reduce the actual native lines with a VND identity instead.
        if (!getAllChargeLines().isEmpty()) {
            throw new IllegalStateException("Charges are outside ToolStore scope");
        }
        long totalVnd = 0;
        for (var line : getOrderLines()) {
            MonetaryAmount price = line.getPrice();
            if (!"VND".equals(price.getCurrency().getCurrencyCode())) {
                throw new IllegalStateException("Order line must use VND");
            }
            totalVnd = Math.addExact(totalVnd, price.getNumber().numberValueExact(Long.class));
        }
        return Money.of(totalVnd, "VND");
    }

    public String getOrderCode() {
        return orderCode;
    }

    public UUID getAttemptId() {
        return attemptId;
    }

    public MappingPaymentInfo getPaymentInfo() {
        return paymentInfo;
    }

    public List<MappingOrderLineDetail> details() {
        return List.copyOf(details);
    }
}
