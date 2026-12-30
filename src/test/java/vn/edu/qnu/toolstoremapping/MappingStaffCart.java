package vn.edu.qnu.toolstoremapping;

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
import jakarta.persistence.Version;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;

@Entity
@Table(name = "m03_staff_cart")
public class MappingStaffCart {

    @Id
    private UUID cartId = UUID.randomUUID();

    @Embedded
    @AttributeOverride(name = "userAccountId", column = @Column(name = "owner_id", nullable = false, unique = true))
    private UserAccountIdentifier ownerId;

    @Version
    private long version;

    @ElementCollection
    @CollectionTable(name = "m03_cart_line", joinColumns = @JoinColumn(name = "cart_id"),
            uniqueConstraints = @UniqueConstraint(columnNames = {"cart_id", "product_id"}))
    private List<MappingCartLine> lines = new ArrayList<>();

    protected MappingStaffCart() {
    }

    public MappingStaffCart(UserAccountIdentifier ownerId, MappingCartLine line) {
        this.ownerId = ownerId;
        this.lines.add(line);
    }

    public UUID getCartId() {
        return cartId;
    }

    public List<MappingCartLine> getLines() {
        return List.copyOf(lines);
    }

    public void clear() {
        lines.clear();
    }
}
