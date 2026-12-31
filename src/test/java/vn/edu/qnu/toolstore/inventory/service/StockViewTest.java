package vn.edu.qnu.toolstore.inventory.service;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import vn.edu.qnu.toolstore.inventory.domain.StockStatus;

class StockViewTest {
    @Test
    void equivalentViewsHaveValueEquality() {
        var first = new StockView("SKU-001", "Hammer", 10, StockStatus.NORMAL, null, null);
        var second = new StockView("SKU-001", "Hammer", 10, StockStatus.NORMAL, null, null);
        assertEquals(first, second);
        assertEquals(first.hashCode(), second.hashCode());
    }
}
