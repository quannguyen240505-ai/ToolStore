"""Kiểm thử Chrome thật trên route production, chỉ dùng dữ liệu fixture của toolstore_test.

Không cài thư viện mới: giao tiếp ChromeDriver đã có qua HTTP WebDriver chuẩn.
Chạy từ CartSaleRouteIT trên CI, hoặc bật TOOLSTORE_CHROME_QA=true tại máy có ChromeDriver.
"""
import base64
import json
import os
from pathlib import Path
import shutil
import socket
import subprocess
import sys
import tempfile
import time
from urllib.parse import urlencode
from urllib.error import HTTPError
from urllib.request import Request, build_opener, ProxyHandler

BASE, USER, PASSWORD, SKU, PID = sys.argv[1:]
OUT = Path("target/failsafe-reports")
OUT.mkdir(parents=True, exist_ok=True)
opener = build_opener(ProxyHandler({}))
driver_path = shutil.which("chromedriver")
if not driver_path and os.getenv("CHROMEWEBDRIVER"):
    driver_path = str(Path(os.environ["CHROMEWEBDRIVER"]) / "chromedriver")
if not driver_path or not Path(driver_path).is_file():
    raise RuntimeError("ChromeDriver chưa có trong môi trường Chrome QA; không bỏ qua phép kiểm thử.")

with socket.socket() as listener:
    listener.bind(("127.0.0.1", 0))
    port = listener.getsockname()[1]

driver_url = "http://127.0.0.1:" + str(port)
with (OUT / "cart-sale-chromedriver.log").open("w") as log, tempfile.TemporaryDirectory() as profile:
    process = subprocess.Popen([driver_path, f"--port={port}", "--allowed-ips=127.0.0.1"],
                               stdout=log, stderr=subprocess.STDOUT)
    session = None

    def call(method, path, payload=None, timeout=15):
        data = None if payload is None else json.dumps(payload).encode()
        request = Request(driver_url + path, data=data, method=method, headers={"Content-Type": "application/json"})
        try:
            with opener.open(request, timeout=timeout) as response:
                body = json.load(response)
        except HTTPError as ex:
            # Giữ thông tin stale/intercepted/not-found từ WebDriver để phân biệt lỗi UI với chờ trang.
            raise RuntimeError(f"WebDriver {ex.code}: {ex.read().decode(errors='replace')}") from ex
        value = body.get("value")
        if isinstance(value, dict) and value.get("error"):
            raise RuntimeError(value)
        return value

    def wait(check, desc, seconds=8):
        deadline = time.monotonic() + seconds
        while time.monotonic() < deadline:
            try:
                result = check()
                if result:
                    return result
            except (OSError, RuntimeError):
                pass
            time.sleep(0.1)
        raise AssertionError(desc)

    def command(method, path, payload=None):
        return call(method, "/session/" + session + path, payload)

    def js(script, *args):
        return command("POST", "/execute/sync", {"script": script, "args": list(args)})

    def element(selector):
        return command("POST", "/element", {"using": "css selector", "value": selector})["element-6066-11e4-a52e-4f735466cecf"]

    def click(selector):
        command("POST", "/element/" + element(selector) + "/click", {})

    def click_and_wait_for_navigation(selector, expected_path=None):
        # Route Thymeleaf trả document mới, kể cả POST trả về cùng URL.
        # Đánh dấu document cũ để không đọc nhầm DOM trước khi response render.
        # Chỉ click một lần; không gửi lại thao tác ghi nếu response chậm.
        js("document.__toolstoreQaBeforeSubmit = true;")
        click(selector)
        try:
            wait(lambda: js("return document.__toolstoreQaBeforeSubmit !== true && "
                            "document.readyState === 'complete' && "
                            "(arguments[0] === null || location.pathname === arguments[0]);",
                            expected_path),
                 "Document mới chưa sẵn sàng sau thao tác: " + selector)
        except AssertionError:
            print("CHROME QA path", js("return location.pathname + location.search;"), flush=True)
            print("CHROME QA body", js("return document.querySelector('main')?.innerText.slice(0, 1500);"), flush=True)
            raise

    def type_text(selector, value):
        e = "/element/" + element(selector)
        command("POST", e + "/clear", {})
        command("POST", e + "/value", {"text": value, "value": list(value)})

    def require_text(value):
        try:
            wait(lambda: js("return document.querySelector('main')?.innerText.includes(arguments[0]);", value),
                 "Không tìm thấy nội dung: " + value)
        except AssertionError:
            print("CHROME QA path", js("return location.pathname + location.search;"), flush=True)
            print("CHROME QA body", js("return document.body.innerText.slice(0, 1500);"), flush=True)
            raise

    def navigate(path):
        command("POST", "/url", {"url": BASE + path})

    def snapshot(name):
        # Chụp từ cùng viewport 1440x900 của Figma; chỉ lưu hình fixture, không chụp login.
        assert js("return document.documentElement.scrollWidth <= document.documentElement.clientWidth + 2;"), "Nội dung tràn ngang: " + name
        image = command("GET", "/screenshot")
        (OUT / ("cart-sale-chrome-" + name + ".png")).write_bytes(base64.b64decode(image))
        print("CHROME QA SNAPSHOT", name, flush=True)

    def show_modal(selector):
        # Bootstrap thêm .show trước khi animation và focus trap hoàn tất.
        # Chỉ gửi thao tác bàn phím khi dialog thật sự sẵn sàng nhận focus.
        wait(lambda: js("const m = document.querySelector(arguments[0]); return !!m && "
                        "m.classList.contains('show') && m.getAttribute('aria-modal') === 'true' && "
                        "m.contains(document.activeElement);", selector),
             "Dialog chưa hiển thị hoặc chưa nhận focus: " + selector)

    def close_modal(selector):
        # ESC qua WebDriver, kiểm chứng modal đóng và trả focus.
        command("POST", "/actions", {"actions": [{"type": "key", "id": "keyboard",
                "actions": [{"type": "keyDown", "value": "\ue00c"}, {"type": "keyUp", "value": "\ue00c"}]}]})
        try:
            wait(lambda: js("return !document.querySelector(arguments[0] + '.show') && "
                            "!document.querySelector('.modal-backdrop');", selector),
                 "Dialog không đóng khi nhấn ESC: " + selector)
        except AssertionError:
            print("CHROME QA dialog focus", js("return document.activeElement?.outerHTML.slice(0,300);"), flush=True)
            raise
        assert js("return !document.querySelector(arguments[0]).contains(document.activeElement);", selector), "Focus vẫn nằm trong dialog đã đóng"

    def find_and_add():
        navigate("/cart?" + urlencode({"keyword": SKU}))
        require_text(SKU)
        click_and_wait_for_navigation("form[action='/cart/mutate']:has(input[name='action'][value='ADD']):has(input[name='productId'][value='" + PID + "']) button", "/cart")
        require_text("Giỏ hàng (1)")
        require_text("Đã lưu thay đổi giỏ hàng.")
        require_text("125.000 ₫")
        # Không chỉ dựa vào giá của dòng danh mục còn trong DOM cũ.
        wait(lambda: js("return location.pathname === '/cart' && document.readyState === 'complete' && "
                        "document.querySelector('form[action=\"/cart/mutate\"]:has(input[value=\"SET\"]) input[name=quantity]')?.value === '1' && "
                        "document.querySelector('form[action=\"/sale/prepare\"] button.ts-button--primary:not(:disabled)') !== null;"),
             "Giỏ sau ADD chưa được lưu hoặc chưa thể thanh toán")

    def start_payment():
        click_and_wait_for_navigation("form[action='/sale/prepare'] button.ts-button--primary", "/cart")
        show_modal("#sale-total")
        snapshot("04-confirm-total")
        click_and_wait_for_navigation("#sale-total form[action='/sale/start'] button[type='submit']", "/sale/checkout")
        require_text("Chọn phương thức để nhập thông tin thanh toán.")
        snapshot("05-payment-choice")

    try:
        wait(lambda: call("GET", "/status").get("ready"), "ChromeDriver không sẵn sàng", 12)
        options = {"args": ["--headless=new", "--window-size=1440,900", "--no-sandbox",
                            "--disable-dev-shm-usage", "--user-data-dir=" + profile]}
        binary = os.getenv("CHROME_BIN") or shutil.which("google-chrome") or shutil.which("chromium")
        if binary:
            options["binary"] = binary
        # CI có thể khởi động Chrome chậm; chỉ tăng thời gian tạo session, không retry giao dịch.
        created = call("POST", "/session", {"capabilities": {"alwaysMatch": {
            "browserName": "chrome", "goog:chromeOptions": options, "goog:loggingPrefs": {"browser": "ALL"}}}},
                       timeout=30)
        session = created["sessionId"]
        print("CHROME QA browserVersion=" + str(created["capabilities"].get("browserVersion")), flush=True)
        command("POST", "/goog/cdp/execute", {"cmd": "Emulation.setDeviceMetricsOverride",
                "params": {"width": 1440, "height": 900, "deviceScaleFactor": 1, "mobile": False}})
        navigate("/login")
        type_text("input[name='username']", USER)
        type_text("input[name='password']", PASSWORD)
        click_and_wait_for_navigation("form[action='/login'] button[type='submit']")
        wait(lambda: js("return location.pathname !== '/login';"), "Đăng nhập Chrome chưa thành công")
        navigate("/cart?" + urlencode({"keyword": SKU}))
        require_text("Giỏ hàng đang trống")
        snapshot("00-empty-cart")
        find_and_add()
        snapshot("01-cart")
        click("button[data-bs-target='#cart-remove-0']")
        show_modal("#cart-remove-0")
        snapshot("02-remove-dialog")
        close_modal("#cart-remove-0")
        click("button[data-bs-target='#cart-clear']")
        show_modal("#cart-clear")
        snapshot("03-clear-dialog")
        close_modal("#cart-clear")

        start_payment()
        click_and_wait_for_navigation("form[action='/sale/method']:has(input[value='CASH']) button", "/sale/checkout")
        wait(lambda: js("const e = document.querySelector('#cash-given'); "
                        "return !!e && !e.disabled && !e.readOnly && e.getClientRects().length > 0;"),
             "Ô nhập tiền mặt chưa thể tương tác")
        type_text("#cash-given", "100000")
        click_and_wait_for_navigation("form[action='/sale/cash'] button", "/sale/cash")
        require_text("Còn thiếu 25.000 ₫")
        assert js("return document.getElementById('sale-confirm').disabled;")
        snapshot("06-cash-short")
        type_text("#cash-given", "150000")
        click_and_wait_for_navigation("form[action='/sale/cash'] button", "/sale/cash")
        require_text("25.000 ₫")
        assert not js("return document.getElementById('sale-confirm').disabled;")
        snapshot("07-cash-valid")
        click("button[data-bs-target='#sale-end']")
        show_modal("#sale-end")
        snapshot("08-end-dialog")
        close_modal("#sale-end")
        click_and_wait_for_navigation("#sale-confirm", "/sale/result")
        require_text("Bán hàng thành công")
        require_text("Phương thức: Tiền mặt")
        snapshot("09-cash-success")
        click_and_wait_for_navigation("main a[href='/cart']", "/cart")
        require_text("Giỏ hàng đang trống")
        require_text("Giỏ hàng (0)")
        snapshot("09b-after-cash")
        find_and_add()
        snapshot("09c-second-cart")
        start_payment()
        click_and_wait_for_navigation("form[action='/sale/method']:has(input[value='BANK_TRANSFER']) button", "/sale/checkout")
        require_text("không kết nối ngân hàng thật")
        snapshot("10-transfer")
        click_and_wait_for_navigation("form[action='/sale/transfer'] button", "/sale/transfer")
        require_text("Giao dịch mô phỏng thành công")
        snapshot("11-transfer-verified")
        click_and_wait_for_navigation("#sale-confirm", "/sale/result")
        require_text("Bán hàng thành công")
        require_text("Phương thức: Chuyển khoản mô phỏng")
        snapshot("12-transfer-success")
        click_and_wait_for_navigation("main a[href='/cart']", "/cart")
        require_text("Giỏ hàng đang trống")
        snapshot("13-after-sale")
        errors = command("POST", "/log", {"type": "browser"})
        critical = [e["message"] for e in errors if e.get("level") == "SEVERE" and "favicon" not in e.get("message", "")]
        assert not critical, critical
        print("CHROME QA PASS: hai luồng bán hàng thật, 4 dialog, tiền thiếu, chuyển khoản, giỏ rỗng", flush=True)
    except Exception:
        # Thu bằng chứng trước khi đóng browser; không lưu token hoặc giá trị form.
        # Không chụp màn hình đăng nhập, không làm mất exception gốc nếu thu evidence lỗi.
        if session:
            try:
                path = js("return location.pathname;")
                print("CHROME QA failure path", path, flush=True)
                dom = js("const copy = document.documentElement.cloneNode(true); "
                         "copy.querySelectorAll('input,textarea,script').forEach(e => { "
                         "e.removeAttribute('value'); if (e.tagName !== 'INPUT') e.textContent = ''; }); "
                         "copy.querySelectorAll('meta,link').forEach(e => e.remove()); "
                         "return copy.outerHTML;")
                (OUT / "cart-sale-chrome-failure.html").write_text(dom, encoding="utf-8")
                if path != "/login" and not js("return !!document.querySelector('input[type=password]');"):
                    image = command("GET", "/screenshot")
                    (OUT / "cart-sale-chrome-failure.png").write_bytes(base64.b64decode(image))
            except Exception as evidence_error:
                print("CHROME QA không thu đủ evidence:", type(evidence_error).__name__, flush=True)
        else:
            print("CHROME QA chưa tạo được browser session; kiểm tra cart-sale-chromedriver.log", flush=True)
        raise
    finally:
        try:
            if session:
                command("DELETE", "")
        finally:
            # Dừng ChromeDriver và chờ tiến trình kết thúc.
            if process.poll() is None:
                process.terminate()
                try:
                    process.wait(timeout=5)
                except subprocess.TimeoutExpired:
                    process.kill()
                    process.wait(timeout=5)

            # Chờ Windows giải phóng file trong Chrome Profile.
            # Không bỏ qua lỗi cleanup nếu hết số lần thử.
            for attempt in range(20):
                try:
                    shutil.rmtree(profile)
                    break
                except FileNotFoundError:
                    if not Path(profile).exists():
                        break
                    raise
                except PermissionError as ex:
                    if (
                        os.name != "nt"
                        or getattr(ex, "winerror", None) not in (32, 33)
                        or attempt == 19
                    ):
                        raise
                    time.sleep(0.25)
