package vn.edu.qnu.toolstore.inventory.domain;

import jakarta.persistence.AttributeOverride;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;

@Entity
@Table(name = "stock_receipt")
public class StockReceipt {

    @Id
    private UUID id;

    @Column(unique = true)
    private String receiptCode;

    @Embedded
    @AttributeOverride(name = "userAccountId", column = @Column(name = "entered_by", nullable = false))
    private UserAccountIdentifier enteredBy;

    private LocalDateTime receivedAt;
    private String note;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ReceiptState state;

    @ElementCollection
    @CollectionTable(name = "stock_receipt_line", joinColumns = @JoinColumn(name = "receipt_id"),
            uniqueConstraints = @UniqueConstraint(columnNames = {"receipt_id", "product_id"}))
    private List<StockReceiptLine> lines = new ArrayList<>();

    protected StockReceipt() {
        // JPA
    }

    public StockReceipt(UserAccountIdentifier enteredBy) {
        this.id = UUID.randomUUID();
        this.enteredBy = Objects.requireNonNull(enteredBy);
        this.state = ReceiptState.DRAFT;
    }

    public UUID getId() {
        return id;
    }

    public String getReceiptCode() {
        return receiptCode;
    }

    public UserAccountIdentifier getEnteredBy() {
        return enteredBy;
    }

    public LocalDateTime getReceivedAt() {
        return receivedAt;
    }

    public String getNote() {
        return note;
    }

    public ReceiptState getState() {
        return state;
    }

    public List<StockReceiptLine> getLines() {
        return List.copyOf(lines);
    }

    public void addLine(ProductIdentifier productId, int quantity) {
        requireDraft();
        Objects.requireNonNull(productId);
        if (quantity <= 0) {
            throw new IllegalArgumentException("Receipt quantity must be positive");
        }
        var existing = lines.stream().filter(line -> line.getProductId().equals(productId)).findFirst();
        if (existing.isPresent()) {
            var line = existing.get();
            line.changeQuantity(Math.addExact(line.getQuantity(), quantity));
        } else {
            lines.add(new StockReceiptLine(productId, quantity));
        }
    }

    public void updateLine(ProductIdentifier productId, int quantity) {
        requireDraft();
        requireLine(productId).changeQuantity(quantity);
    }

    public void removeLine(ProductIdentifier productId) {
        requireDraft();
        lines.remove(requireLine(productId));
    }

    public void changeNote(String note) {
        requireDraft();
        this.note = note;
    }

    // Called only within the receiving transaction after acquiring the stock locks.
    public void recordStock(ProductIdentifier productId, StockChange change) {
        requireDraft();
        requireLine(productId).recordStock(change);
    }

    public void complete(String code, LocalDateTime time) {
        requireDraft();
        if (code == null || code.isBlank() || time == null || lines.isEmpty()
                || lines.stream().anyMatch(line -> !line.hasStockSnapshot())) {
            throw new IllegalStateException("Receipt requires a code, time and recorded lines");
        }
        receiptCode = code;
        receivedAt = time;
        state = ReceiptState.COMPLETED;
    }

    private StockReceiptLine requireLine(ProductIdentifier productId) {
        Objects.requireNonNull(productId);
        return lines.stream()
                .filter(line -> line.getProductId().equals(productId))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Receipt line does not exist"));
    }

    private void requireDraft() {
        if (state != ReceiptState.DRAFT) {
            throw new IllegalStateException("Completed receipts cannot be changed");
        }
    }
}
