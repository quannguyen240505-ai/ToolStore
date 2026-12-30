package vn.edu.qnu.toolstore;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.salespointframework.catalog.Catalog;
import org.salespointframework.inventory.UniqueInventory;
import org.salespointframework.order.OrderManagement;
import org.salespointframework.useraccount.UserAccountManagement;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import vn.edu.qnu.toolstore.support.TestDatabaseGuard;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        useMainMethod = SpringBootTest.UseMainMethod.ALWAYS)
@ActiveProfiles("test")
@Import(TestDatabaseGuard.class)
class ToolStoreFoundationIT {

    @Autowired ApplicationContext context;
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;
    @LocalServerPort int port;

    @Test
    void salespointBeansAreAvailable() {
        assertNotNull(context.getBean(UserAccountManagement.class));
        assertTrue(context.getBeanNamesForType(Catalog.class).length > 0);
        assertTrue(context.getBeanNamesForType(UniqueInventory.class).length > 0);
        assertNotNull(context.getBean(OrderManagement.class));
        assertNotNull(context.getBean("toolStoreClock", Clock.class));
    }

    @Test
    void connectsToRealMysql8045AndDedicatedSchema() throws Exception {
        try (var connection = dataSource.getConnection()) {
            var metadata = connection.getMetaData();
            assertEquals("MySQL", metadata.getDatabaseProductName());
            assertEquals(8, metadata.getDatabaseMajorVersion());
            assertEquals(0, metadata.getDatabaseMinorVersion());
            assertTrue(metadata.getDatabaseProductVersion().matches("8\\.0\\.45(?:[-+].*)?"));
        }
        assertEquals("toolstore_test", jdbc.queryForObject("SELECT DATABASE()", String.class));
        assertEquals(1, jdbc.queryForObject("SELECT 1", Integer.class));
    }

    @Test
    void frameworkRepositoriesCanReadMysql() {
        Catalog<?> catalog = context.getBean(Catalog.class);
        UniqueInventory<?> inventory = context.getBean(UniqueInventory.class);
        assertNotNull(catalog.findAll());
        assertNotNull(inventory.findAll());
    }

    @Test
    void frameworkProvidesPasswordHashing() {
        var encoder = context.getBean(PasswordEncoder.class);
        var input = "fixture-only-123";
        var encoded = encoder.encode(input);
        assertNotEquals(input, encoded);
        assertTrue(encoder.matches(input, encoded));
        assertFalse(encoder.matches("different", encoded));
    }

    @Test
    void rootWorksAndBusinessRoutesFailClosed() throws Exception {
        var client = HttpClient.newHttpClient();
        var root = client.send(HttpRequest.newBuilder(uri("/")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, root.statusCode());
        assertTrue(root.body().contains("ToolStore"));
        assertTrue(root.body().contains("ts-shell"));
        assertTrue(root.body().contains("ts-nav__item"));
        assertTrue(root.body().contains("aria-disabled=\"true\""));
        assertTrue(root.body().contains("ts-input"));
        assertTrue(root.body().contains("ts-empty"));
        assertTrue(root.body().contains("ts-brand__mark"));
        assertTrue(root.body().contains("ts-icon"));
        assertTrue(root.body().contains("ts-search"));
        assertTrue(root.body().contains("ts-pagination"));
        assertTrue(root.body().contains("sample-modal"));
        var script = client.send(HttpRequest.newBuilder(
                        uri("/webjars/bootstrap/5.3.8/js/bootstrap.bundle.min.js")).GET().build(),
                HttpResponse.BodyHandlers.discarding());
        assertEquals(200, script.statusCode());
        for (String path : new String[]{"/css/app.css", "/css/core/tokens.css", "/css/core/base.css",
                "/css/layouts/shell.css", "/css/components/components.css", "/css/foundation.css"}) {
            var stylesheet = client.send(HttpRequest.newBuilder(uri(path)).GET().build(),
                    HttpResponse.BodyHandlers.discarding());
            assertEquals(200, stylesheet.statusCode(), path);
        }
        var asset = client.send(HttpRequest.newBuilder(
                        uri("/webjars/bootstrap/5.3.8/css/bootstrap.min.css")).GET().build(),
                HttpResponse.BodyHandlers.discarding());
        assertEquals(200, asset.statusCode());
        for (String path : new String[]{"/account", "/products", "/inventory", "/cart", "/sale", "/orders"}) {
            var response = client.send(HttpRequest.newBuilder(uri(path)).GET().build(),
                    HttpResponse.BodyHandlers.discarding());
            assertEquals(403, response.statusCode(), path);
        }
        var post = client.send(HttpRequest.newBuilder(uri("/"))
                .POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.discarding());
        assertEquals(403, post.statusCode());
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }
}
