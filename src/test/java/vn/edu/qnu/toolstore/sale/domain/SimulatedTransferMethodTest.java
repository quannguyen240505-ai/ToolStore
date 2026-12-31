package vn.edu.qnu.toolstore.sale.domain;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import org.junit.jupiter.api.Test;
import org.salespointframework.payment.Cash;
import org.salespointframework.payment.PaymentMethod;
import static org.junit.jupiter.api.Assertions.*;

class SimulatedTransferMethodTest {

    @Test
    void nativeMarkerIsDistinctFromCashAndSerializable() throws Exception {
        PaymentMethod marker = new SimulatedTransferMethod();
        assertNotEquals(Cash.CASH, marker);
        assertEquals(new SimulatedTransferMethod(), marker);
        var buffer = new ByteArrayOutputStream();
        try (var out = new ObjectOutputStream(buffer)) {
            out.writeObject(marker);
        }
        try (var in = new ObjectInputStream(new ByteArrayInputStream(buffer.toByteArray()))) {
            assertEquals(marker, assertInstanceOf(SimulatedTransferMethod.class, in.readObject()));
        }
    }
}
