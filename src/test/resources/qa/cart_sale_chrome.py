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

# Ngân sách chỉ dành cho test harness, không ảnh hưởng timeout nghiệp vụ.
SCENARIO_SECONDS = 100
SESSION_TIMEOUT = 30
DIAGNOSTIC_TIMEOUT = 2
POLL_TIMEOUT = 2
CLEANUP_REQUEST_TIMEOUT = 2
REQUEST_TIMEOUT = 15
PROCESS_STOP_TIMEOUT = 5
PROFILE_CLEANUP_ATTEMPTS = 20
QA_ROUTES = {"/cart", "/sale/checkout", "/sale/cash", "/sale/transfer", "/sale/result"}
SAFE_WEBDRIVER_ERRORS = {
    "no such element", "stale element reference", "element click intercepted",
    "element not interactable", "invalid session id", "session not created", "timeout",
    "script timeout", "no such window", "javascript error", "unknown error",
}


def safe_error(value):
    code = value.get("error") if isinstance(value, dict) else None
    return code if isinstance(code, str) and code in SAFE_WEBDRIVER_ERRORS else "unknown error"


driver_url = "http://127.0.0.1:" + str(port)
scenario_deadline = time.monotonic() + SCENARIO_SECONDS
with (OUT / "cart-sale-chromedriver.log").open("w") as log:
    profile = tempfile.mkdtemp(prefix="toolstore-chrome-")
    process = None
    session = None
    last_snapshot = None

    def call(method, path, payload=None, timeout=REQUEST_TIMEOUT, *, within_scenario=True):
        if within_scenario:
            remaining = scenario_deadline - time.monotonic()
            if remaining <= 0:
                raise TimeoutError("Chrome QA hết ngân sách thực thi")
            timeout = min(timeout, remaining)
        data = None if payload is None else json.dumps(payload).encode()
        request = Request(driver_url + path, data=data, method=method, headers={"Content-Type": "application/json"})
        try:
            with opener.open(request, timeout=timeout) as response:
                body = json.load(response)
        except HTTPError as ex:
            # Chỉ ghi mã lỗi WebDriver; không in message, stacktrace, URL hoặc session ID.
            try:
                with ex:
                    error = safe_error(json.loads(ex.read(8192)).get("value"))
            except (OSError, ValueError, AttributeError):
                error = "unknown error"
            raise RuntimeError(f"WebDriver HTTP {ex.code}: {error}") from None
        value = body.get("value")
        if isinstance(value, dict) and value.get("error"):
            raise RuntimeError("WebDriver: " + safe_error(value))
        return value

    def wait(check, desc, seconds=8):
        deadline = min(time.monotonic() + seconds, scenario_deadline)
        while time.monotonic() < deadline:
            try:
                result = check()
                if result:
                    return result
            except (OSError, RuntimeError):
                pass
            time.sleep(0.1)
        raise AssertionError(desc)

    def command(method, path, payload=None, timeout=REQUEST_TIMEOUT, *, within_scenario=True):
        return call(method, "/session/" + session + path, payload, timeout,
                    within_scenario=within_scenario)

    def js(script, *args, timeout=REQUEST_TIMEOUT, within_scenario=True):
        return command("POST", "/execute/sync", {"script": script, "args": list(args)}, timeout,
                       within_scenario=within_scenario)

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
        wait(lambda: js("return document.__toolstoreQaBeforeSubmit !== true && "
                        "document.readyState === 'complete' && "
                        "(arguments[0] === null || location.pathname === arguments[0]);",
                        expected_path, timeout=POLL_TIMEOUT),
             "Document mới chưa sẵn sàng sau thao tác: " + (expected_path or "login"))

    def type_text(selector, value):
        e = "/element/" + element(selector)
        command("POST", e + "/clear", {})
        command("POST", e + "/value", {"text": value, "value": list(value)})

    def require_text(value):
        wait(lambda: js("return document.querySelector('main')?.innerText.includes(arguments[0]);",
                        value, timeout=POLL_TIMEOUT),
             "Không tìm thấy nội dung: " + value)

    def navigate(path):
        command("POST", "/url", {"url": BASE + path})

    def snapshot(name):
        global last_snapshot
        # Chỉ chụp các checkpoint nghiệp vụ fixture đã biết; không chụp login/password.
        if not js("return arguments[0].includes(location.pathname) && "
                  "!document.querySelector('input[type=password]');", sorted(QA_ROUTES)):
            raise AssertionError("Không được chụp ảnh ngoài route QA an toàn")
        assert js("return document.documentElement.scrollWidth <= document.documentElement.clientWidth + 2;"), "Nội dung tràn ngang: " + name
        image = command("GET", "/screenshot")
        (OUT / ("cart-sale-chrome-" + name + ".png")).write_bytes(base64.b64decode(image))
        last_snapshot = name
        print("CHROME QA SNAPSHOT", name, flush=True)

    def show_modal(selector):
        # Bootstrap thêm .show trước khi animation và focus trap hoàn tất.
        # Chỉ gửi thao tác bàn phím khi dialog thật sự sẵn sàng nhận focus.
        wait(lambda: js("const m = document.querySelector(arguments[0]); return !!m && "
                        "m.classList.contains('show') && m.getAttribute('aria-modal') === 'true' && "
                        "m.contains(document.activeElement);", selector, timeout=POLL_TIMEOUT),
             "Dialog chưa hiển thị hoặc chưa nhận focus: " + selector)

    def close_modal(selector):
        # ESC qua WebDriver, kiểm chứng modal đóng và trả focus.
        command("POST", "/actions", {"actions": [{"type": "key", "id": "keyboard",
                "actions": [{"type": "keyDown", "value": "\ue00c"}, {"type": "keyUp", "value": "\ue00c"}]}]})
        wait(lambda: js("return !document.querySelector(arguments[0] + '.show') && "
                        "!document.querySelector('.modal-backdrop');", selector, timeout=POLL_TIMEOUT),
             "Dialog không đóng khi nhấn ESC: " + selector)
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
                        "document.querySelector('form[action=\"/sale/prepare\"] button.ts-button--primary:not(:disabled)') !== null;", timeout=POLL_TIMEOUT),
             "Giỏ sau ADD chưa được lưu hoặc chưa thể thanh toán")

    def start_payment():
        click_and_wait_for_navigation("form[action='/sale/prepare'] button.ts-button--primary", "/cart")
        show_modal("#sale-total")
        snapshot("04-confirm-total")
        click_and_wait_for_navigation("#sale-total form[action='/sale/start'] button[type='submit']", "/sale/checkout")
        require_text("Chọn phương thức để nhập thông tin thanh toán.")
        snapshot("05-payment-choice")

    def collect_failure():
        # Không ghi URL, DOM, raw browser log, giá trị input, hoặc screenshot khi thất bại.
        # Một request duy nhất, chỉ lấy cấu trúc boolean và enum allowlist trên màn hình nghiệp vụ.
        evidence = {"lastSuccessfulSnapshot": last_snapshot, "browserSessionCreated": session is not None}
        if session:
            try:
                state = js(
                    "const route = location.pathname; "
                    "if (route === '/login' || document.querySelector('input[type=password]')) "
                    "return {screen: 'AUTH'}; "
                    "if (!arguments[0].includes(route)) return {screen: 'OTHER'}; "
                    "const cash = document.querySelector('#cash-given'); "
                    "const confirm = document.querySelector('#sale-confirm'); "
                    "return {screen: route, ready: document.readyState === 'complete', "
                    "cashPresent: !!cash, cashEnabled: !!cash && !cash.disabled && !cash.readOnly, "
                    "confirmPresent: !!confirm, confirmEnabled: !!confirm && !confirm.disabled, "
                    "modalOpen: !!document.querySelector('.modal.show')};",
                    sorted(QA_ROUTES), timeout=DIAGNOSTIC_TIMEOUT, within_scenario=False)
                screen = state.get("screen")
                evidence["screen"] = screen if screen in QA_ROUTES or screen in ("AUTH", "OTHER") else "OTHER"
                if evidence["screen"] in QA_ROUTES:
                    for key in ("ready", "cashPresent", "cashEnabled", "confirmPresent", "confirmEnabled", "modalOpen"):
                        evidence[key] = state.get(key) is True
            except Exception as error:
                evidence["diagnosticUnavailable"] = type(error).__name__
        (OUT / "cart-sale-chrome-failure.json").write_text(
            json.dumps(evidence, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        print("CHROME QA failure evidence: cart-sale-chrome-failure.json", flush=True)

    def stop_driver():
        if process is None or process.poll() is not None:
            return
        process.terminate()
        try:
            process.wait(timeout=PROCESS_STOP_TIMEOUT)
        except subprocess.TimeoutExpired:
            process.kill()
            process.wait(timeout=PROCESS_STOP_TIMEOUT)

    def remove_profile():
        # Chờ Windows giải phóng file; vẫn báo lỗi nếu không cleanup được.
        for attempt in range(PROFILE_CLEANUP_ATTEMPTS):
            try:
                shutil.rmtree(profile)
                return
            except FileNotFoundError:
                if not Path(profile).exists():
                    return
                raise
            except PermissionError as ex:
                if (os.name != "nt" or getattr(ex, "winerror", None) not in (32, 33)
                        or attempt == PROFILE_CLEANUP_ATTEMPTS - 1):
                    raise
                time.sleep(0.25)

    try:
        process = subprocess.Popen([driver_path, f"--port={port}", "--allowed-ips=127.0.0.1"],
                                   stdout=log, stderr=subprocess.STDOUT)
        wait(lambda: call("GET", "/status", timeout=POLL_TIMEOUT).get("ready"),
             "ChromeDriver không sẵn sàng", 12)
        options = {"args": ["--headless=new", "--window-size=1440,900", "--no-sandbox",
                            "--disable-dev-shm-usage", "--user-data-dir=" + profile]}
        binary = os.getenv("CHROME_BIN") or shutil.which("google-chrome") or shutil.which("chromium")
        if binary:
            options["binary"] = binary
        # CI có thể khởi động Chrome chậm; chỉ tăng thời gian tạo session, không retry giao dịch.
        created = call("POST", "/session", {"capabilities": {"alwaysMatch": {
            "browserName": "chrome", "goog:chromeOptions": options, "goog:loggingPrefs": {"browser": "ALL"}}}},
                       timeout=SESSION_TIMEOUT)
        session = created["sessionId"]
        print("CHROME QA browserVersion=" + str(created["capabilities"].get("browserVersion")), flush=True)
        command("POST", "/goog/cdp/execute", {"cmd": "Emulation.setDeviceMetricsOverride",
                "params": {"width": 1440, "height": 900, "deviceScaleFactor": 1, "mobile": False}})
        navigate("/login")
        type_text("input[name='username']", USER)
        type_text("input[name='password']", PASSWORD)
        click_and_wait_for_navigation("form[action='/login'] button[type='submit']")
        wait(lambda: js("return location.pathname !== '/login';", timeout=POLL_TIMEOUT), "Đăng nhập Chrome chưa thành công")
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
                        "return !!e && !e.disabled && !e.readOnly && e.getClientRects().length > 0;", timeout=POLL_TIMEOUT),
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
        assert not critical, "Chrome có " + str(len(critical)) + " lỗi console mức SEVERE"
        print("CHROME QA PASS: hai luồng bán hàng thật, 4 dialog, tiền thiếu, chuyển khoản, giỏ rỗng", flush=True)
    except Exception:
        # Giữ lỗi nghiệp vụ/test gốc; lỗi thu bằng chứng không được thay thế nó.
        try:
            collect_failure()
        except Exception as error:
            print("CHROME QA không thu được evidence:", type(error).__name__, flush=True)
        raise
    finally:
        failed = sys.exc_info()[0] is not None
        cleanup_errors = []
        actions = []
        if session:
            actions.append(("close session", lambda: command(
                "DELETE", "", timeout=CLEANUP_REQUEST_TIMEOUT, within_scenario=False)))
        actions.extend((("stop driver", stop_driver), ("remove profile", remove_profile)))
        for name, action in actions:
            try:
                action()
            except Exception as error:
                cleanup_errors.append(name)
                print("CHROME QA cleanup:", name, type(error).__name__, flush=True)
        # Cleanup lỗi vẫn làm test fail nếu chưa có lỗi gốc.
        if cleanup_errors and not failed:
            raise RuntimeError("Chrome QA cleanup thất bại: " + ", ".join(cleanup_errors))
