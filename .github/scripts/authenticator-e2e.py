"""Verify public demo import and reopening in a disposable Android emulator."""
import os
import hashlib
from pathlib import Path
import re
import subprocess
import time
import xml.etree.ElementTree as ET

PKG = "com.shomer.authenticator"
ACCOUNT = "ShomerCiExample"
# RFC 6238 public demo input. Never substitute or log a real account or seed.
FIXTURE = "otpauth://totp/" + ACCOUNT + "?secret=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"
DUMP = "/data/local/tmp/shomer-authenticator-e2e.xml"
BOUNDS = re.compile(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]")

def run(*args, timeout=25):
    result = subprocess.run(args, text=True, capture_output=True, timeout=timeout)
    if result.returncode:
        raise RuntimeError(f"adb step failed with status {result.returncode}")
    return result.stdout

def main():
    serials = re.findall(r"^(\S+)\s+device\s*$", run("adb", "devices"), re.M)
    if len(serials) != 1 or not re.fullmatch(r"emulator-\d+", serials[0]):
        raise RuntimeError("Expected exactly one disposable emulator")

    def adb(*args, timeout=25):
        return run("adb", "-s", serials[0], *args, timeout=timeout)

    def key(code):
        adb("shell", "input", "keyevent", str(code))

    adb("push", os.path.join(os.environ["RUNNER_TEMP"], "shomerdump", "shomerdump.jar"),
        "/data/local/tmp/shomerdump.jar")
    screen_size = re.findall(r"(\d+)x(\d+)", adb("shell", "wm", "size"))[-1]

    last_dump = [""]
    def root():
        # Remove the old dump first: when uiautomator cannot get an idle screen it writes
        # nothing, and reading the previous file would report a screen that is gone.
        adb("shell", "rm", "-f", DUMP)
        # Not "uiautomator dump": it waits for an idle second, and the code list redraws
        # every second, so it would write nothing (see ShomerDump.java).
        out = subprocess.run(
            ("adb", "-s", serials[0], "shell",
             "CLASSPATH=/data/local/tmp/shomerdump.jar:/system/framework/uiautomator.jar "
             "app_process /system/bin ShomerDump " + DUMP + " " + " ".join(screen_size) + " 2>&1"),
            text=True, capture_output=True, timeout=15).stdout
        if "dumped to" not in out:
            last_dump[0] = re.sub(r"[^\x20-\x7e]", "?", out.strip())[:200]
            raise RuntimeError("uiautomator dump failed")
        last_dump[0] = ""
        return ET.fromstring(adb("exec-out", "cat", DUMP, timeout=10))

    def wait(desc, predicate):
        budget = time.monotonic() + 35
        while time.monotonic() < budget:
            try:
                result = predicate(root())
                if result is not None and result is not False:
                    return result
            except (ET.ParseError, subprocess.TimeoutExpired, RuntimeError):
                pass
            time.sleep(0.5)
        # Avoid dumping the screen; the test is deliberately data-minimizing.
        # Only print the shape of what is shown: ids, classes, digits as 9, letters as a.
        try:
            for node in root().iter("node"):
                shape = re.sub(r"[0-9]", "9", re.sub(r"[^\W\d_]", "a", node.get("text", "")))[:40]
                print("screen:", node.get("resource-id", "").rsplit("/", 1)[-1],
                      node.get("class", "").rsplit(".", 1)[-1], repr(shape))
        except Exception:
            print("screen: not readable;", last_dump[0])
        raise AssertionError("Missing expected state: " + desc)

    def match(root, text=None, resource=None):
        return next((node for node in root.iter("node")
                     if (text is None or node.get("text") == text)
                     and (resource is None or node.get("resource-id", "").endswith(":id/" + resource))), None)

    def tap(node):
        m = BOUNDS.fullmatch(node.get("bounds", ""))
        if m is None:
            raise AssertionError("Expected tappable emulator bounds")
        l, t, r, b = map(int, m.groups())
        if l >= r or t >= b:
            raise AssertionError("Expected visible emulator bounds")
        adb("shell", "input", "tap", str((l + r) // 2), str((t + b) // 2))

    if adb("shell", "getprop", "ro.build.version.sdk").strip() != "30":
        raise RuntimeError("Expected Android 11")
    if "package:" in adb("shell", "pm", "list", "packages", PKG):
        raise RuntimeError("Use a clean emulator; do not reuse an existing vault")
    if not Path("TotpApp.apk").is_file():
        raise RuntimeError("Debug build did not produce TotpApp.apk")
    adb("install", "TotpApp.apk", timeout=60)
    key(82)
    adb("shell", "am", "start", "-W", "-n", PKG + "/.MainActivity")
    wait("empty vault", lambda x: match(x, text="No accounts yet") is not None)
    def open_fixture():
        adb("shell", "am", "start", "-W", "-a", "android.intent.action.VIEW",
            "-d", "'" + FIXTURE + "'", "-n", PKG + "/.MainActivity")
    def add_button(screen):
        if match(screen, text="Add authenticator account?") is None or not any(n.get("text","").startswith(ACCOUNT+"\n") for n in screen.iter("node")):
            return None
        return match(screen, text="Add", resource="button1")
    def stored(screen):
        code = match(screen, resource="code")
        return match(screen, text=ACCOUNT, resource="name") is not None and code is not None and bool(
            re.fullmatch(r"[0-9]{3}\s?[0-9]{3}", code.get("text", "")))
    open_fixture()
    wait("public-demo account confirmation", add_button)
    # The Flip 2 has no touchscreen: confirm with the right soft key, which fires "Add".
    # The dialog ignores soft keys until its window has focus; a press that lands on the
    # account list behind it opens "Add account" instead. The left soft key
    # cancels that menu, but on the list itself it opens it, so press it only
    # while the menu is still up. Print which window has focus at each step.
    def screen_state():
        try:
            screen = root()
        except (ET.ParseError, subprocess.TimeoutExpired, RuntimeError):
            return "unreadable"
        if match(screen, text="Add authenticator account?") is not None:
            return "import"
        if match(screen, resource="select_dialog_listview") is not None:
            return "menu"
        if stored(screen):
            return "stored"
        return "other"
    def settle(code, while_in, seconds):
        key(code)
        budget = time.monotonic() + seconds
        state = screen_state()
        while time.monotonic() < budget and state in while_in:
            time.sleep(0.5)
            state = screen_state()
        return state
    def focus():
        lines = adb("shell", "dumpsys", "window").splitlines()
        return [l.strip()[:120] for l in lines if "mCurrentFocus" in l or "mFocusedApp" in l][:2]
    time.sleep(3)
    state = screen_state()
    print("before the soft key:", state, focus())
    rights = 0
    for attempt in range(8):
        if state == "stored":
            break
        if state == "import" and rights < 2:
            rights += 1
            state = settle(2, ("import", "unreadable"), 10)  # KEYCODE_SOFT_RIGHT
            print("right soft key ->", state, focus(), last_dump[0])
        elif state == "menu":
            state = settle(1, ("menu", "unreadable"), 6)  # KEYCODE_SOFT_LEFT
            print("left soft key ->", state, focus())
        else:
            break
    if state != "stored":
        # Whatever is left on top, the vault itself must hold the account after a cold start.
        print("not shown on the list yet (" + state + "); cold-starting the app to look again")
        adb("shell", "am", "force-stop", PKG)
        adb("shell", "am", "start", "-W", "-n", PKG + "/.MainActivity")
    wait("demo account and six-digit code", stored)
    adb("shell", "am", "force-stop", PKG)
    adb("shell", "am", "start", "-W", "-n", PKG + "/.MainActivity")
    wait("same demo account after force-stop and reopen", stored)
    print("Authenticator E2E: confirmed demo account, rendered code, reopened vault")

    # Soft keys: Options left (Menu too), Add right; the password screen has Back left, Save / Unlock right.
    LEFT, RIGHT, MENU, DOWN, OK = 1, 2, 82, 20, 23
    def bar(left, center, right):
        def shown(screen):
            # A blank label may be missing from the dump. (An Element without children is falsy: compare with None.)
            nodes = [match(screen, resource="soft_" + side) for side in ("left", "center", "right")]
            return ["" if node is None else node.get("text", "") for node in nodes] == [left, center, right]
        return shown
    def menu_open(screen):
        return match(screen, resource="select_dialog_listview") is not None
    time.sleep(2)
    wait("Options / Open / Add on the list", bar("Options", "Open", "Add"))
    for opener in (LEFT, MENU):
        key(opener)
        wait("options menu", menu_open)
        time.sleep(1)
        key(LEFT)
        wait("menu closed by the left soft key", bar("Options", "Open", "Add"))
        time.sleep(1)
    key(RIGHT)
    wait("Add account on the right soft key", lambda x: match(x, resource="card_manual") is not None)
    time.sleep(1)
    key(LEFT)
    wait("back on the list", stored)
    print("Authenticator E2E: Options on the left soft key and Menu, Add on the right one")

    # Exercise built-in scanner activity and return using physical softkey.
    # Real optical scan/handset camera quality is not implied by this lifecycle test.
    adb("shell", "pm", "grant", PKG, "android.permission.CAMERA")
    key(RIGHT)
    tap(wait("scan camera method",lambda x:match(x,resource="card_camera")))
    wait("built-in scanner",lambda x:match(x,resource="scan_status") is not None)
    key(LEFT)
    wait("scanner returned to Add",lambda x:match(x,resource="card_manual") is not None)
    key(LEFT)
    wait("scanner returned to accounts",stored)
    # Decode an actual generated PNG using the system document picker and review/save with
    # the physical keypad. Only public RFC fixture input is in this file.
    fixture_path = os.path.join(os.environ["RUNNER_TEMP"], "SyntheticImageAccount.png")
    adb("shell", "mkdir", "-p", "/sdcard/Download")
    adb("push", fixture_path, "/sdcard/Download/SyntheticImageAccount.png")
    # This is a clean, disposable emulator. Assert the only Download file is
    # our generated fixture with exact bytes before testing the picker.
    names = adb("shell", "ls", "-A", "/sdcard/Download").splitlines()
    if names != ["SyntheticImageAccount.png"]:
        raise AssertionError("Download directory is not a fixture-only directory")
    if adb("shell", "sha256sum", "/sdcard/Download/SyntheticImageAccount.png").split()[0] != hashlib.sha256(Path(fixture_path).read_bytes()).hexdigest():
        raise AssertionError("Synthetic QR bytes changed in transfer")
    adb("shell", "am", "broadcast", "-a", "android.intent.action.MEDIA_SCANNER_SCAN_FILE",
        "-d", "file:///sdcard/Download/SyntheticImageAccount.png")
    key(RIGHT)
    wait("add methods", lambda x: match(x, resource="card_manual") is not None)
    tap(wait("use image", lambda x: match(x, resource="card_picture")))
    # DocumentsUI is an external ROM component; navigate its own drawer if Recents
    # does not show the synthetic file. The app itself uses physical Save below.
    def qr_file(screen):
        named = next((n for n in screen.iter("node") if "SyntheticImageAccount" in n.get("text","")), None)
        if named is None:
            return None
        parents = {child: parent for parent in screen.iter() for child in parent}
        item = named
        # Tap the clickable document row, not its icon/preview overlay.
        while item is not None:
            if item.get("resource-id","").endswith(":id/item_root"):
                return named  # title's bounds avoid the separate icon/preview button
            if item.get("clickable") == "true" and item.get("enabled") == "true":
                return item
            item = parents.get(item)
            if item is not None and item.get("resource-id","").endswith(":id/dir_list"):
                break
        return named
    deadline = time.monotonic()+30
    image_node = None
    list_requested = False
    while time.monotonic()<deadline:
        try:
            picker_tree=root(); image_node=qr_file(picker_tree)
            if image_node is not None: break
            # On the observed Android 11 Downloads image grid, the only
            # document thumbnail is a preview affordance, not its open row.
            # The visible DocumentsUI list-mode action exposes the filename.
            list_mode=match(picker_tree,resource="sub_menu_list")
            if list_mode is not None and not list_requested:
                tap(list_mode)
                list_requested=True
                time.sleep(1)
                continue
            download=match(picker_tree,text="Downloads")
            in_downloads = any(n.get("text")=="Downloads" and n.get("resource-id","").endswith(":id/breadcrumb_text") for n in picker_tree.iter("node"))
            if download is not None and not in_downloads:
                tap(download)
                list_requested=False
            elif match(picker_tree,resource="thumbnail") is None:
                drawer=next((n for n in picker_tree.iter("node") if n.get("content-desc") in ("Show roots","Open navigation drawer")),None)
                if drawer is not None and not any(n.get("text")=="Downloads" for n in picker_tree.iter("node")):
                    tap(drawer)
        except (ET.ParseError,RuntimeError,subprocess.TimeoutExpired):pass
        time.sleep(0.7)
    if image_node is None:
        image_node=wait("named synthetic QR in DocumentsUI list",qr_file)
    if image_node.get("enabled") != "true":
        raise AssertionError("Synthetic QR picker row disabled")
    tap(image_node)
    # The click is successful only when DocumentsUI actually returns.
    # Do not proceed to Save while the external picker is still visible.
    wait("document picker returned QR image",lambda x:match(x,resource="add_status") is not None or match(x,resource="edit_name") is not None)
    wait("reviewed QR parameters",lambda x:match(x,resource="btn_parameters") is not None and
         "SHA256" in match(x,resource="btn_parameters").get("text","") and "45s" in match(x,resource="btn_parameters").get("text",""))
    key(RIGHT)
    def image_account(x):
        names=list(x.iter("node"))
        return any(n.get("text")=="SyntheticImageAccount" and n.get("resource-id","").endswith(":id/name") for n in names) and any(
            n.get("resource-id","").endswith(":id/code") and re.fullmatch(r"[0-9]{4} [0-9]{4}",n.get("text","")) for n in names)
    wait("actual QR imported with eight digits",image_account)
    print("Authenticator E2E: picked real QR image, reviewed SHA-256/8/45, saved with softkey")
    # Test explicit dark/light/system choices on the real settings screen.
    key(LEFT)
    tap(wait("Settings",lambda x:match(x,text="Settings") if menu_open(x) else None))
    tap(wait("theme setting",lambda x:match(x,resource="btn_theme")))
    tap(wait("dark choice",lambda x:match(x,text="Shomer Dark")))
    wait("dark selection",lambda x:match(x,text="Theme: Shomer Dark") is not None)
    tap(wait("theme setting",lambda x:match(x,resource="btn_theme")))
    tap(wait("light choice",lambda x:match(x,text="Shomer Light")))
    wait("light selection",lambda x:match(x,text="Theme: Shomer Light") is not None)
    tap(wait("theme setting",lambda x:match(x,resource="btn_theme")))
    tap(wait("system choice",lambda x:match(x,text="Follow system")))
    wait("system selection",lambda x:match(x,text="Theme: Follow system") is not None)
    key(LEFT)
    wait("back from settings",stored)
    print("Authenticator E2E: explicit Shomer dark/light and follow system")

    password = "shomerci2468"  # throwaway value for this emulator only
    time.sleep(1)
    key(LEFT)
    tap(wait("Settings in the menu", lambda x: match(x, text="Settings") if menu_open(x) else None))
    tap(wait("password switch", lambda x: match(x, resource="row_password")))
    wait("Back / Save on the password screen", bar("Back", "", "Save"))
    time.sleep(1)
    adb("shell", "input", "text", password)
    key(DOWN)
    adb("shell", "input", "text", password)
    key(RIGHT)
    wait("password saved by the right soft key",
         lambda x: match(x, resource="row_password") is not None and any(
             n.get("resource-id", "").endswith(":id/sw_password") and n.get("checked") == "true" for n in x.iter("node")))
    for submit in (RIGHT, OK):
        adb("shell", "am", "force-stop", PKG)
        adb("shell", "am", "start", "-W", "-n", PKG + "/.MainActivity")
        wait("Exit / Unlock on the lock screen", bar("Exit", "", "Unlock"))
        time.sleep(1)
        adb("shell", "input", "text", password)
        key(submit)
        wait("unlocked list", stored)
    print("Authenticator E2E: password saved and unlocked with the right soft key; OK unlocks too")

if __name__ == "__main__":
    main()
