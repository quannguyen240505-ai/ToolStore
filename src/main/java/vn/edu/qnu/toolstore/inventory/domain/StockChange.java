package vn.edu.qnu.toolstore.inventory.domain;

public record StockChange(int quantityBefore, int quantityAfter) {

    public StockChange {
        if (quantityBefore < 0 || quantityAfter <= quantityBefore) {
            throw new IllegalArgumentException("Stock receipt must increase a non-negative quantity");
        }
    }
}
