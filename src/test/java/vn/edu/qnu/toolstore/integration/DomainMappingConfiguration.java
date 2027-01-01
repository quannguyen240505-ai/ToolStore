package vn.edu.qnu.toolstore.integration;

import java.sql.SQLException;
import java.util.ArrayList;
import javax.sql.DataSource;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import vn.edu.qnu.toolstoremapping.MappingToolProduct;

// Explicitly includes the test-only entities and catalog, without adding them to the application JAR.
@TestConfiguration(proxyBeanMethods = false)
@EntityScan(basePackageClasses = MappingToolProduct.class)
@EnableJpaRepositories(basePackages = {"org.salespointframework", "vn.edu.qnu.toolstore",
        "vn.edu.qnu.toolstoremapping"})
public class DomainMappingConfiguration {

    /**
     * When earlier tests initialize the production {@code product} table with {@code ToolProduct},
     * Hibernate 7 creates a MySQL CHECK constraint on {@code dtype} that excludes the test-only
     * {@code M03_TOOL_PRODUCT} discriminator. Drop only that stale test-schema dtype check before
     * {@code SalespointDomainMappingIT} runs.
     */
    @Bean
    static BeanPostProcessor relaxProductDiscriminatorCheckForMappingFixtures() {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) {
                if (bean instanceof DataSource dataSource) {
                    dropProductDtypeCheckConstraints(dataSource);
                }
                return bean;
            }
        };
    }

    private static void dropProductDtypeCheckConstraints(DataSource dataSource) {
        try (var connection = dataSource.getConnection();
                var statement = connection.createStatement()) {
            try (var identity = statement.executeQuery("SELECT DATABASE(), CURRENT_USER()")) {
                if (!identity.next()
                        || !"toolstore_test".equals(identity.getString(1))
                        || !"toolstore_test@localhost".equals(identity.getString(2))) {
                    throw new IllegalStateException("Refused DDL outside dedicated toolstore_test schema");
                }
            }
            var checks = new ArrayList<String>();
            try (var rs = statement.executeQuery("""
                    SELECT tc.CONSTRAINT_NAME
                    FROM information_schema.TABLE_CONSTRAINTS tc
                    JOIN information_schema.CHECK_CONSTRAINTS cc
                      ON tc.CONSTRAINT_SCHEMA = cc.CONSTRAINT_SCHEMA
                     AND tc.CONSTRAINT_NAME = cc.CONSTRAINT_NAME
                    WHERE tc.CONSTRAINT_SCHEMA = 'toolstore_test'
                      AND tc.TABLE_NAME = 'product'
                      AND tc.CONSTRAINT_TYPE = 'CHECK'
                      AND cc.CHECK_CLAUSE LIKE '%dtype%'
                    """)) {
                while (rs.next()) {
                    checks.add(rs.getString(1));
                }
            }
            for (var name : checks) {
                if (name.matches("[A-Za-z0-9_]+")) {
                    statement.execute("ALTER TABLE product DROP CHECK " + name);
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Cannot relax product dtype check for M03 mapping fixtures", ex);
        }
    }
}
