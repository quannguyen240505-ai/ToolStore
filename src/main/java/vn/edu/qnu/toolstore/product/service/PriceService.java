package vn.edu.qnu.toolstore.product.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Map;
import java.util.Objects;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.qnu.toolstore.account.AccountAccessService;
import vn.edu.qnu.toolstore.account.domain.AccountRoles;
import vn.edu.qnu.toolstore.config.StoreTimeConfiguration;
import vn.edu.qnu.toolstore.product.ProductNotFoundException;
import vn.edu.qnu.toolstore.product.domain.PriceChange;
import vn.edu.qnu.toolstore.product.domain.ToolProduct;
import vn.edu.qnu.toolstore.product.dto.PriceChangeView;
import vn.edu.qnu.toolstore.product.dto.PriceView;
import vn.edu.qnu.toolstore.product.repository.PriceChangeRepository;
import vn.edu.qnu.toolstore.product.repository.ToolProductCatalog;

/** Dịch vụ quản lý đặt lịch giá bán hiệu lực 00:00 ngày kế tiếp và truy xuất giá hiện hành theo thời điểm. */
@Service
public class PriceService {

    private static final BigDecimal MAX_VND = BigDecimal.valueOf(Long.MAX_VALUE);

    private final ToolProductCatalog catalog;
    private final PriceChangeRepository history;
    private final AccountAccessService access;
    private final Clock clock;
    private final ZoneId storeZone;

    @Autowired
    PriceService(ToolProductCatalog catalog, PriceChangeRepository history, AccountAccessService access, Clock clock) {
        this(catalog, history, access, clock, StoreTimeConfiguration.STORE_ZONE);
    }

    PriceService(ToolProductCatalog catalog, PriceChangeRepository history, AccountAccessService access, Clock clock,
            ZoneId storeZone) {
        this.catalog = catalog;
        this.history = history;
        this.access = access;
        this.clock = clock;
        this.storeZone = Objects.requireNonNull(storeZone, "storeZone must not be null");
    }

    @Transactional(readOnly = true)
    public PriceView quote(ProductIdentifier pid) {
        access.requireRole(AccountRoles.MANAGER);
        var product = requireProduct(pid);
        Instant now = Instant.now(clock);
        long currentPriceVnd = resolveForProduct(product, now);
        var pending = history.latestPending(pid, now).map(PriceService::toChangeView).orElse(null);
        return new PriceView(currentPriceVnd, pending);
    }

    @Transactional
    public PriceView schedulePrice(ProductIdentifier pid, BigDecimal price) {
        var actor = access.requireRole(AccountRoles.MANAGER);
        // Thứ tự khóa: Account (ACC) -> Product (PRD).
        access.recheckForWrite(actor);
        if (pid == null) {
            throw new ProductNotFoundException("Không tìm thấy sản phẩm.");
        }
        var product = catalog.lockById(pid).orElseThrow(() -> new ProductNotFoundException(pid));
        long priceVnd = validatePositiveVnd(price);

        Instant updatedAt = Instant.now(clock);
        Instant effectiveAt = nextLocalMidnight(updatedAt, storeZone);
        long nextRevision = history.lastRevision(pid) + 1;
        var saved = history.save(new PriceChange(pid, nextRevision, priceVnd, actor.id(), actor.fullName(),
                updatedAt, effectiveAt));

        long currentPriceVnd = resolveForProduct(product, updatedAt);
        return new PriceView(currentPriceVnd, toChangeView(saved));
    }

    @Transactional(readOnly = true)
    public long currentPriceVnd(ProductIdentifier pid) {
        return resolveAt(pid, Instant.now(clock));
    }

    @Transactional(readOnly = true)
    long resolveAt(ProductIdentifier pid, Instant at) {
        Objects.requireNonNull(at, "at must not be null");
        return resolveForProduct(requireProduct(pid), at);
    }

    long resolveForProduct(ToolProduct product, Instant at) {
        Objects.requireNonNull(product, "product must not be null");
        Objects.requireNonNull(at, "at must not be null");
        long resolved = history.latestEffective(product.getId(), at)
                .map(PriceChange::getPriceVnd)
                .orElseGet(product::initialPriceVnd);
        if (resolved <= 0) {
            throw new IllegalStateException("Resolved product price must be positive");
        }
        return resolved;
    }

    static Instant nextLocalMidnight(Instant at, ZoneId zone) {
        Objects.requireNonNull(at, "at must not be null");
        Objects.requireNonNull(zone, "zone must not be null");
        return at.atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant();
    }

    static long validatePositiveVnd(BigDecimal raw) {
        if (raw == null) {
            throw new ProductValidationException(Map.of("price", "Giá bán phải là số nguyên dương VND."));
        }
        if (raw.compareTo(BigDecimal.ZERO) <= 0) {
            throw new ProductValidationException(Map.of("price", "Giá bán phải là số nguyên dương VND."));
        }
        if (raw.compareTo(MAX_VND) > 0) {
            throw new ProductValidationException(Map.of("price", "Giá bán vượt phạm vi cho phép."));
        }
        try {
            var normalized = raw.stripTrailingZeros();
            if (normalized.scale() > 0) {
                throw new ProductValidationException(
                        Map.of("price", "Giá bán phải là số nguyên dương VND (không chứa phần thập phân)."));
            }
            return normalized.longValueExact();
        } catch (ArithmeticException ex) {
            throw new ProductValidationException(Map.of("price", "Giá bán vượt phạm vi cho phép."));
        }
    }

    private ToolProduct requireProduct(ProductIdentifier pid) {
        if (pid == null) {
            throw new IllegalArgumentException("Product identifier must not be null");
        }
        return catalog.findById(pid).orElseThrow(() -> new ProductNotFoundException(pid));
    }

    private static PriceChangeView toChangeView(PriceChange change) {
        return new PriceChangeView(change.getPriceVnd(), change.getUpdatedBy(), change.getUpdatedByName(),
                change.getUpdatedAt(), change.getEffectiveAt());
    }
}
