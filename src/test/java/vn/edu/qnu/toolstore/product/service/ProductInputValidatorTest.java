package vn.edu.qnu.toolstore.product.service;

import java.math.BigDecimal;
import java.util.Base64;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import vn.edu.qnu.toolstore.product.ProductStatus;
import vn.edu.qnu.toolstore.product.domain.ToolProduct;
import vn.edu.qnu.toolstore.product.dto.NewProductCommand;
import vn.edu.qnu.toolstore.product.dto.ProductFilter;

import static org.junit.jupiter.api.Assertions.*;

class ProductInputValidatorTest {

    private static final byte[] PNG_BYTES = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==");

    private final ProductInputValidator validator = new ProductInputValidator();

    @Test
    void canonicalizesSkuAndValidatesPositiveIntegerVnd() {
        var image = new MockMultipartFile("image", "tool.png", "image/png", PNG_BYTES);
        var valid = validator.validateCreate(new NewProductCommand("  sp-002 ", " Kìm điện ", " Kìm ", " Cái ",
                " Cắt dây ", image, "  ", " Mô tả ", " 8 inch ", Map.of(" Vật liệu ", " Cr-V "),
                ProductStatus.ACTIVE, new BigDecimal("120000.00")));

        assertEquals("SP-002", valid.sku());
        assertEquals("Kìm điện", valid.name());
        assertNull(valid.brand());
        assertEquals(120_000L, valid.initialPriceVnd());
        assertEquals(Map.of("Vật liệu", "Cr-V"), valid.specifications());
    }

    @Test
    void rejectsMissingFieldsInvalidSkuNonIntegerPriceAndMissingImage() {
        var error = assertThrows(ProductValidationException.class, () -> validator.validateCreate(
                new NewProductCommand("bad sku!", " ", "", "", null, null, null, null, null,
                        Map.of("key", ""), null, new BigDecimal("12.5"))));

        assertTrue(error.errors().keySet().containsAll(
                java.util.Set.of("sku", "name", "toolType", "unit", "usage", "initialPrice", "status", "image",
                        "specifications")));

        var zeroError = assertThrows(ProductValidationException.class, () -> validator.validateCreate(
                new NewProductCommand("SP-009", "Búa", "Búa", "Cái", "Đóng",
                        new MockMultipartFile("image", "a.png", "image/png", PNG_BYTES),
                        null, null, null, Map.of(), ProductStatus.ACTIVE, BigDecimal.ZERO)));
        assertEquals(java.util.Set.of("initialPrice"), zeroError.errors().keySet());
    }

    @Test
    void filtersByKeywordAndCombinesAdvancedCriteriaWithAnd() {
        var pliers = new ToolProduct("SP-002", "Kìm điện 8 inch", 120_000L, "Kìm", "Cái",
                "Kẹp và cắt dây điện", "a.png", null, null, "8 inch",
                Map.of("Vật liệu", "Thép Cr-V"), ProductStatus.ACTIVE);
        var noDim = new ToolProduct("SP-003", "Tua vít 2 đầu", 45_000L, "Tua vít", "Cái",
                "Vặn vít", "b.png", null, null, null, Map.of(), ProductStatus.ACTIVE);

        assertTrue(ProductBrowseService.matchesFilter(pliers, new ProductFilter("sp-002", null, null, null, Map.of())));
        assertTrue(ProductBrowseService.matchesFilter(pliers, new ProductFilter("kìm", "KÌM", "dây điện", "8 INCH",
                Map.of("", "cr-v"))));
        assertFalse(ProductBrowseService.matchesFilter(pliers, new ProductFilter(null, "Kìm", "dây điện", "10 inch",
                Map.of())));
        assertFalse(ProductBrowseService.matchesFilter(noDim, new ProductFilter(null, null, null, "8 inch", Map.of())));
        assertFalse(ProductBrowseService.matchesFilter(noDim, new ProductFilter(null, null, null, null,
                Map.of("", "cr-v"))));
    }
}
