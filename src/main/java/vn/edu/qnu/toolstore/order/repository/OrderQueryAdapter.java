package vn.edu.qnu.toolstore.order.repository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.salespointframework.order.OrderStatus;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;
import vn.edu.qnu.toolstore.sale.domain.ToolStoreOrder;

/** Lọc trạng thái và phạm vi theo ID tài khoản ngay trong truy vấn, trước phân trang. */
@Repository
class OrderQueryAdapter implements OrderQueryRepository {
    private static final String WHERE = " from ToolStoreOrder o where o.orderStatus = :status";
    private static final String SELLER = " and o.userAccountIdentifier = :seller";
    private static final String CODE = " and o.orderCode = :code";
    private static final String SORT = " order by o.soldAt desc, o.orderCode desc";
    private final EntityManager entityManager;

    OrderQueryAdapter(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Override
    public Page<ToolStoreOrder> findCompleted(Pageable page) {
        return list(null, page);
    }

    @Override
    public Page<ToolStoreOrder> findCompletedBySeller(UserAccountIdentifier id, Pageable page) {
        return list(Objects.requireNonNull(id), page);
    }

    private Page<ToolStoreOrder> list(UserAccountIdentifier seller, Pageable page) {
        var where = WHERE + (seller == null ? "" : SELLER);
        long count = bind(entityManager.createQuery("select count(o)" + where, Long.class), seller)
                .getSingleResult();
        if (page.getOffset() >= count) {
            return new PageImpl<>(List.of(), page, count);
        }
        var rows = bind(entityManager.createQuery("select o" + where + SORT, ToolStoreOrder.class), seller)
                .setFirstResult(Math.toIntExact(page.getOffset())).setMaxResults(page.getPageSize()).getResultList();
        return new PageImpl<>(rows, page, count);
    }

    @Override
    public Optional<ToolStoreOrder> findCompletedByCode(String code) {
        return byCode(code, null);
    }

    @Override
    public Optional<ToolStoreOrder> findCompletedByCodeAndSeller(String code, UserAccountIdentifier id) {
        return byCode(code, Objects.requireNonNull(id));
    }

    private Optional<ToolStoreOrder> byCode(String code, UserAccountIdentifier seller) {
        var rows = bind(entityManager.createQuery("select o" + WHERE + CODE + (seller == null ? "" : SELLER),
                ToolStoreOrder.class), seller).setParameter("code", code).getResultList();
        if (rows.size() > 1) {
            throw new IllegalStateException("Mã đơn không duy nhất");
        }
        return rows.stream().findFirst().filter(o -> code.equals(o.getOrderCode()));
    }

    private static <T> TypedQuery<T> bind(TypedQuery<T> query, UserAccountIdentifier seller) {
        query.setParameter("status", OrderStatus.COMPLETED);
        if (seller != null) {
            query.setParameter("seller", seller);
        }
        return query;
    }
}
