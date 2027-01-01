package vn.edu.qnu.toolstore.cart.support;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.net.CookieManager;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.regex.Pattern;

/** HTTP fixture dùng phiên đăng nhập ACC thật; không đăng ký controller trong production. */
public final class CartSaleBrowser implements AutoCloseable {

    private static final Pattern CSRF = Pattern.compile("name=\"_csrf\" value=\"([^\"]+)\"");
    private final URI base;
    private final CookieManager cookies = new CookieManager();
    private final HttpClient client = HttpClient.newBuilder().cookieHandler(cookies)
            .connectTimeout(Duration.ofSeconds(10)).build();

    public CartSaleBrowser(int port) {
        base = URI.create("http://127.0.0.1:" + port);
    }

    public void login(String username, String password) throws IOException, InterruptedException {
        var response = post("/login", "username=" + encode(username) + "&password=" + encode(password),
                csrf(get("/login")));
        assertEquals(302, response.statusCode());
        assertEquals("/", URI.create(response.headers().firstValue("Location").orElseThrow()).getPath());
    }

    public HttpResponse<String> get(String path) throws IOException, InterruptedException {
        return client.send(request(path).GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    public HttpResponse<String> probe(String header, String value) throws IOException, InterruptedException {
        return client.send(request("/account/password").header(header, value).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }

    /** Gửi form thật với CSRF token lấy từ trang GET tương ứng. */
    public HttpResponse<String> postForm(String path, Map<String, String> fields)
            throws IOException, InterruptedException {
        return postForm(path, fields, csrf(get(path)));
    }

    /** Chuẩn bị token một lần trước khi gửi các POST đồng thời trong cùng phiên. */
    public String formToken(String path) throws IOException, InterruptedException {
        return csrf(get(path));
    }

    public HttpResponse<String> postForm(String path, Map<String, String> fields, String token)
            throws IOException, InterruptedException {
        String form = fields.entrySet().stream()
                .map(entry -> encode(entry.getKey()) + "=" + encode(entry.getValue()))
                .collect(Collectors.joining("&"));
        return post(path, form, token);
    }

    public void logout() throws IOException, InterruptedException {
        var result = post("/logout", "", csrf(get("/account/password")));
        assertEquals(302, result.statusCode());
        var redirect = URI.create(result.headers().firstValue("Location").orElseThrow());
        assertEquals("/login", redirect.getPath());
        assertEquals("logout", redirect.getQuery());
    }

    public String sessionId() {
        return cookies.getCookieStore().getCookies().stream()
                .filter(cookie -> cookie.getName().equals("JSESSIONID"))
                .findFirst().orElseThrow().getValue();
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(base.resolve(path)).timeout(Duration.ofSeconds(30));
    }

    private HttpResponse<String> post(String path, String form, String token)
            throws IOException, InterruptedException {
        return client.send(request(path).header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form + "&_csrf=" + encode(token))).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private static String csrf(HttpResponse<String> page) {
        assertEquals(200, page.statusCode());
        var matcher = CSRF.matcher(page.body());
        assertTrue(matcher.find(), "Form phải có CSRF token");
        return matcher.group(1);
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    @Override
    public void close() {
        client.close();
    }
}

