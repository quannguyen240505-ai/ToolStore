package vn.edu.qnu.toolstore;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;

class ToolStoreArchitectureTest {

    /**
     * Kiểm tra ranh giới Module và phát hiện
     * các phụ thuộc vòng trong kiến trúc ToolStore.
     */
    @Test
    void verifiesApplicationModuleBoundaries() {
        ApplicationModules.of(ToolStoreApplication.class).verify();
    }
}