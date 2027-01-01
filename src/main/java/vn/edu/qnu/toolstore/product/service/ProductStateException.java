package vn.edu.qnu.toolstore.product.service;

public final class ProductStateException extends RuntimeException {

    private final boolean targetMissing;

    public ProductStateException(String message, boolean targetMissing) {
        super(message);
        this.targetMissing = targetMissing;
    }

    public boolean targetMissing() {
        return targetMissing;
    }
}
