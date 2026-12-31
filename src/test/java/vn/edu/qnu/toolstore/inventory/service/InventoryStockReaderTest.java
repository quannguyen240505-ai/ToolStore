package vn.edu.qnu.toolstore.inventory.service;

import static org.junit.jupiter.api.Assertions.*;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class InventoryStockReaderTest {
    @Test void acceptsZeroAndWholeUnits() {
        assertEquals(0, InventoryStockReader.checkedQuantity(BigDecimal.ZERO));
        assertEquals(10, InventoryStockReader.checkedQuantity(new BigDecimal("10.00")));
    }
    @Test void rejectsNegativeQuantity() {
        assertThrows(IllegalStateException.class, () -> InventoryStockReader.checkedQuantity(new BigDecimal("-1")));
    }
    @Test void rejectsFractionalQuantity() {
        assertThrows(IllegalStateException.class, () -> InventoryStockReader.checkedQuantity(new BigDecimal("1.5")));
    }
    @Test void rejectsOverflow() {
        assertThrows(IllegalStateException.class, () -> InventoryStockReader.checkedQuantity(new BigDecimal("2147483648")));
    }
}
