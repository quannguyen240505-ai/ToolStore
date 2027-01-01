package vn.edu.qnu.toolstore.cart.domain;

import org.springframework.modulith.NamedInterface;
import jakarta.persistence.AttributeOverride;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;

@Entity
@Table(name = "staff_cart")
@NamedInterface(name = "domain", propagate = false)
public class StaffCart {

    @Id
    @Column(name = "cart_id", updatable = false, nullable = false)
    private UUID cartId;

    @Embedded
    @AttributeOverride(name = "userAccountId",
            column = @Column(name = "owner_id", nullable = false, unique = true, updatable = false))
    private UserAccountIdentifier ownerId;

    // Phiên bản nghiệp vụ, tăng đúng một lần cho mỗi mutation được chấp nhận.
    // Service phải khóa giỏ khi ghi; không dùng @Version để tránh phụ thuộc dirty checking.
    @Column(nullable = false)
    private long version;

    @ElementCollection
    @CollectionTable(name = "cart_line", joinColumns = @JoinColumn(name = "cart_id"),
            uniqueConstraints = @UniqueConstraint(columnNames = {"cart_id", "product_id"}))
    private List<CartLine> lines = new ArrayList<>();

    protected StaffCart() {
        // JPA
    }

    public StaffCart(UserAccountIdentifier ownerId) {
        this.cartId = UUID.randomUUID();
        this.ownerId = Objects.requireNonNull(ownerId);
    }

    public UUID getCartId() {
        return cartId;
    }

    public UserAccountIdentifier getOwnerId() {
        return ownerId;
    }

    public long getVersion() {
        return version;
    }

    public List<CartLine> lines() {
        return List.copyOf(lines);
    }

    // Nhận số lượng đích đã được kiểm tra và phân giải, không cộng thêm lượng lần nữa.
    public void put(CartLine line) {
        Objects.requireNonNull(line);
        long nextVersion = Math.incrementExact(version);
        int index = indexOf(line.getProductId());
        if (index < 0) {
            lines.add(line);
        } else {
            lines.set(index, line);
        }
        version = nextVersion;
    }

    public void remove(ProductIdentifier productId) {
        int index = indexOf(productId);
        if (index < 0) {
            throw new IllegalArgumentException("Sản phẩm không có trong giỏ");
        }
        long nextVersion = Math.incrementExact(version);
        lines.remove(index);
        version = nextVersion;
    }

    public void clear() {
        long nextVersion = Math.incrementExact(version);
        lines.clear();
        version = nextVersion;
    }

    private int indexOf(ProductIdentifier productId) {
        Objects.requireNonNull(productId);
        for (int i = 0; i < lines.size(); i++) {
            if (productId.equals(lines.get(i).getProductId())) {
                return i;
            }
        }
        return -1;
    }
}

