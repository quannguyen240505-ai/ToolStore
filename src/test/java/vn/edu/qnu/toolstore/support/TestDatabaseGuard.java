package vn.edu.qnu.toolstore.support;

import java.sql.SQLException;
import javax.sql.DataSource;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;

// Test-only: verify the data source before Hibernate can change the schema.
@TestConfiguration(proxyBeanMethods = false)
public class TestDatabaseGuard {

    @Bean
    static BeanPostProcessor dedicatedTestDatabase(Environment environment) {
        requireTestSettings(environment.getProperty("spring.datasource.url"),
                environment.getProperty("spring.datasource.username"));

        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) {
                if (bean instanceof DataSource dataSource) {
                    verifyDatabase(dataSource);
                }
                return bean;
            }
        };
    }

    static void requireTestSettings(String url, String username) {
        if (url == null || !url.matches("jdbc:mysql://(?:localhost|127\\.0\\.0\\.1):(?:3306|33306)/toolstore_test")
                || !"toolstore_test".equals(username)) {
            throw new IllegalStateException("Integration tests require local toolstore_test and its dedicated user");
        }
    }

    private static void verifyDatabase(DataSource dataSource) {
        try (var connection = dataSource.getConnection();
                var statement = connection.createStatement();
                var result = statement.executeQuery("SELECT DATABASE(), CURRENT_USER()")) {
            requireTestSettings(connection.getMetaData().getURL(), "toolstore_test");
            if (!"MySQL".equals(connection.getMetaData().getDatabaseProductName())
                    || !result.next()
                    || !"toolstore_test".equals(result.getString(1))
                    || !"toolstore_test@localhost".equals(result.getString(2))) {
                throw new IllegalStateException("Integration tests refused an unexpected database or user");
            }
        } catch (SQLException exception) {
            // Avoid including credentials or connection settings in the error message.
            throw new IllegalStateException("Cannot verify the dedicated integration-test database", exception);
        }
    }
}
