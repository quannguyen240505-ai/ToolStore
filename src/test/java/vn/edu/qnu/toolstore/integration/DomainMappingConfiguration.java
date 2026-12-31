package vn.edu.qnu.toolstore.integration;

import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import vn.edu.qnu.toolstoremapping.MappingToolProduct;

// Explicitly includes the test-only entities and catalog, without adding them to the application JAR.
@TestConfiguration(proxyBeanMethods = false)
@EntityScan(basePackageClasses = MappingToolProduct.class)
@EnableJpaRepositories(basePackages = {"org.salespointframework", "vn.edu.qnu.toolstore",
        "vn.edu.qnu.toolstoremapping"})
public class DomainMappingConfiguration {
}
