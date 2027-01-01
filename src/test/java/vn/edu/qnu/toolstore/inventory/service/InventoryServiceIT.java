package vn.edu.qnu.toolstore.inventory.service;

import static org.junit.jupiter.api.Assertions.*;

import jakarta.persistence.EntityManager;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import org.javamoney.moneta.Money;
import org.junit.jupiter.api.Test;
import org.salespointframework.catalog.Product;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.salespointframework.inventory.UniqueInventory;
import org.salespointframework.inventory.UniqueInventoryItem;
import org.salespointframework.quantity.Quantity;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.qnu.toolstore.product.domain.ToolProduct;
import vn.edu.qnu.toolstore.product.ProductStatus;
import java.util.Map;
import vn.edu.qnu.toolstore.inventory.repository.InventoryMetadataRepository;
import vn.edu.qnu.toolstore.support.TestDatabaseGuard;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
@ActiveProfiles("test")
@Import(TestDatabaseGuard.class)
class InventoryServiceIT {

    @Autowired InventoryService service;
    @Autowired UniqueInventory<UniqueInventoryItem> inventory;
    @Autowired InventoryMetadataRepository metadata;
    @Autowired EntityManager entityManager;

    @Test
    @Transactional
    void initializesZeroAndDefaultThresholdWithoutResettingExistingStock() {
        var product = createProduct();
        service.initializeStock(product);
        entityManager.flush();
        entityManager.clear();

        var pid = product.getId();
        assertEquals(0, quantity(pid));
        assertEquals(5, metadata.findById(pid).orElseThrow().getThreshold());

        // Fixture kiểm thử: mô phỏng tồn kho đã được nhập.
        var item = inventory.findByProductIdentifier(pid).orElseThrow();
        inventory.save(item.increaseQuantity(Quantity.of(3)));
        entityManager.flush();

        assertThrows(IllegalStateException.class, () -> service.initializeStock(product));
        assertEquals(3, quantity(pid));
        // Spring rollback Transaction kiểm thử sau khi thực hiện các assertion.
    }

    @Test
    @Transactional
    void locksStockInIdentifierOrderAndUpdatesOnlyMetadata() {
        var first = createProduct();
        var second = createProduct();
        service.initializeStock(first);
        service.initializeStock(second);

        var id = first.getId();
        var otherId = second.getId();
        var oldTime = LocalDateTime.of(2000, 1, 1, 0, 0);

        // Fixture kiểm thử: thiết lập tồn kho khác 0 và một mốc thời gian cũ đã biết.
        var item = inventory.findByProductIdentifier(id).orElseThrow();
        inventory.save(item.increaseQuantity(Quantity.of(3)));
        metadata.findById(id).orElseThrow().markUpdated(oldTime);
        entityManager.flush();
        entityManager.clear();

        var ordered = List.of(id, otherId).stream()
                .sorted(Comparator.comparing(ProductIdentifier::toString)).toList();

        // Hai sản phẩm được tạo trong Transaction này; không có thao tác ghi đồng thời
        // nào truy cập các fixture kiểm thử này. Trong ứng dụng, SALE khóa PRD trước.
        var available = service.lockForSale(ordered.reversed());
        assertEquals(ordered, List.copyOf(available.keySet()));
        assertEquals(3, available.get(id));
        assertEquals(0, available.get(otherId));

        // Mô phỏng bước cập nhật metadata sau listener mặc định của Salespoint.
        service.recordStockChange(id);
        entityManager.flush();
        entityManager.clear();

        assertEquals(3, quantity(id));
        assertEquals(0, quantity(otherId));
        assertTrue(metadata.findById(id).orElseThrow().getUpdatedAt().isAfter(oldTime));
        assertEquals(5, metadata.findById(id).orElseThrow().getThreshold());
    }

    @Test
    @Transactional
    void receivesStockAndExposesActualAvailability() {
        var product = createProduct();
        var id = product.getId();
        service.initializeStock(product);
        var oldTime = LocalDateTime.of(2000, 1, 1, 0, 0);
        metadata.findById(id).orElseThrow().markUpdated(oldTime);
        entityManager.flush();
        entityManager.clear();

        assertFalse(service.hasStock(id, 1));
        service.lockForReceipt(List.of(id));
        assertNotNull(service.receive(id, 6));
        entityManager.flush();
        entityManager.clear();

        assertEquals(6, quantity(id));
        assertTrue(service.hasStock(id, 6));
        assertFalse(service.hasStock(id, 7));
        assertEquals(5, metadata.findById(id).orElseThrow().getThreshold());
        assertTrue(metadata.findById(id).orElseThrow().getUpdatedAt().isAfter(oldTime));
        assertThrows(IllegalArgumentException.class, () -> service.hasStock(id, 0));
    }

    @Test
    void writeParticipantsRequireExistingTransaction() {
        var product = new Product("INV fixture", Money.of(10000, "VND"));
        var pid = product.getId();
        assertThrows(IllegalTransactionStateException.class, () -> service.initializeStock(product));
        assertThrows(IllegalTransactionStateException.class, () -> service.lockForSale(List.of(pid)));
        assertThrows(IllegalTransactionStateException.class, () -> service.recordStockChange(pid));
        assertThrows(IllegalTransactionStateException.class, () -> service.lockForReceipt(List.of(pid)));
        assertThrows(IllegalTransactionStateException.class, () -> service.receive(pid, 1));
    }

    private Product createProduct() {
        var product = new ToolProduct(
                "INV-" + UUID.randomUUID(),
                "Sản phẩm kiểm thử tồn kho",
                10000, "Kìm", "Cái", "Fixture", "fixture.png", null, null, null,
                Map.of(), ProductStatus.ACTIVE
        );

        entityManager.persist(product);
        entityManager.flush();

        return product;
    }

    private int quantity(ProductIdentifier pid) {
        return inventory.findByProductIdentifier(pid).orElseThrow()
                .getQuantity().getAmount().intValueExact();
    }
}

