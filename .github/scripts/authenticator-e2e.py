"""Verify public demo import and reopening in a disposable Android emulator."""
import os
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
                      node.get("class", "").rsplit(".", 1)[-1], repr(shape),
                      "bounds=" + node.get("bounds",""),
                      "focusable=" + node.get("focusable",""),
                      "focused=" + node.get("focused",""),
                      "selected=" + node.get("selected",""))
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
    # Verify the owner's exact 240x320 complaint against the real detail modal.
    # Keep the original lifecycle tests at their prior emulator geometry afterward.
    default_size = screen_size
    adb("shell", "wm", "size", "240x320")
    adb("shell", "wm", "density", "160")
    screen_size = ("240", "320")
    # Configuration changes recreate the activity. Ensure no input is sent
    # to an old window during size/density transition: launch a fresh app at
    # the exact new geometry and await the actual native list focus.
    adb("shell", "am", "force-stop", PKG)
    adb("shell", "am", "start", "-W", "-n", PKG + "/.MainActivity")
    def detail_footer(tree):
        footer = match(tree, resource="dialog_softkey_bar")
        close = match(tree, text="Close", resource="button2")
        copy = match(tree, text="Copy", resource="button1")
        center = match(tree, text="OK", resource="dialog_soft_center")
        if footer is None or close is None or copy is None or center is None:
            return False
        coords = [BOUNDS.fullmatch(n.get("bounds", "")) for n in (footer, close, copy)]
        if not all(coords):
            return False
        (fl,ft,fr,fb),(cl,ct,cr,cb),(rl,rt,rr,rb) = [tuple(map(int, c.groups())) for c in coords]
        # 32dp at density 160, full available width, pinned above Android nav/status insets.
        return (fr-fl >= 230 and 30 <= fb-ft <= 34 and fb >= 264
                and fl <= cl < cr <= rl < rr <= fr
                and ct == rt == ft and cb == rb == fb
                and close.get("focusable") == "true" and copy.get("focusable") == "true")
    def focus_button(tree, resource):
        n = match(tree, resource=resource)
        return n is not None and n.get("focused") == "true"
    def focused_list(tree):
        return (stored(tree) and focus_button(tree,"totp_list")
                and bar("Options","Open","Add")(tree)
                and match(tree,resource="dialog_softkey_bar") is None)
    try:
        if re.findall(r"(\d+)x(\d+)",adb("shell","wm","size"))[-1] != screen_size:
            raise AssertionError("Compact emulator resolution was not applied")
        wait("real compact account list with native D-pad focus after cold entry", focused_list)
        time.sleep(2)
        for action in ("OK copy", "left close", "right copy"):
            wait("actual account-list focus before physical OK", focused_list)
            time.sleep(.75)
            key(OK)
            wait("actual account detail modal opened by physical OK",
                 lambda x: match(x,text="Close",resource="button2") is not None)
            wait("240x320 detail footer geometry and focusable native Close/Copy", detail_footer)
            wait("safe initial Close focus", lambda x: focus_button(x, "button2"))
            if action == "OK copy":
                key(22)  # physical D-pad right, not right softkey
                wait("Copy reachable by D-pad", lambda x: focus_button(x, "button1"))
                key(21)
                wait("Close reachable by D-pad", lambda x: focus_button(x, "button2"))
                key(22)
                wait("Copy focused again", lambda x: focus_button(x, "button1"))
                key(OK)
            elif action == "left close":
                key(LEFT)
            else:
                key(RIGHT)
            wait("modal action returned to actual focused account list", focused_list)
        print("Authenticator E2E: 240x320 full-width 32dp detail action strip, both directions, OK and physical softkeys")
        def edit_footer(tree):
            footer = match(tree,resource="softkey_bar")
            cancel = match(tree,text="Cancel",resource="soft_left")
            save = match(tree,text="Save",resource="soft_right")
            if footer is None or cancel is None or save is None or match(tree,text="Edit account",resource="add_header_title") is None:
                return False
            bounds = BOUNDS.fullmatch(footer.get("bounds",""))
            if bounds is None:
                return False
            l,t,r,b = map(int,bounds.groups())
            return (r-l >= 230 and 30 <= b-t <= 34 and b >= 264
                    and cancel.get("focusable") == "true" and save.get("focusable") == "true")
        for action in ("save", "cancel"):
            key(LEFT)
            tap(wait("edit account option",lambda x: match(x,text="Edit account")))
            wait("240x320 edit footer and actual edit form",edit_footer)
            # Navigate from the editor by physical Down, not a hidden mid-form Save.
            for attempt in range(8):
                if focus_button(root(),"soft_right"):
                    break
                key(DOWN)
                time.sleep(.3)
            wait("edit Save focused via D-pad",lambda x: focus_button(x,"soft_right"))
            if action == "cancel":
                key(21)
                wait("edit Cancel focused via D-pad",lambda x: focus_button(x,"soft_left"))
            key(OK)
            wait("edited existing synthetic account, no duplicate",lambda x: stored(x)
                 and len([n for n in x.iter("node") if n.get("text") == ACCOUNT
                          and n.get("resource-id","").endswith(":id/name")]) == 1
                 and match(x,resource="manual_form") is None)
        print("Authenticator E2E: compact edit Save and Cancel reached with D-pad and invoked by OK")
    finally:
        adb("shell", "wm", "size", "reset")
        adb("shell", "wm", "density", "reset")
        screen_size = default_size
    adb("shell", "am", "force-stop", PKG)
    adb("shell", "am", "start", "-W", "-n", PKG + "/.MainActivity")
    wait("account list at original geometry and focus", focused_list)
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
    # Real activity result and read-only content URI from a CI-only synthetic chooser.
    # The Android 11 system DocumentsUI opened and exposed the exact file in previous
    # runs, but automated row taps never returned; this tests app logic independently
    # from that external component. Nothing in the production APK is instrumented.
    chooser = "com.shomer.qa.qrpicker"
    doc_intent = ("-a", "android.intent.action.OPEN_DOCUMENT",
                  "-c", "android.intent.category.OPENABLE", "-t", "image/*")
    original = adb("shell", "cmd", "package", "resolve-activity", "--brief", *doc_intent)
    docs = original.splitlines()[-1].split("/", 1)[0]
    if docs not in ("com.android.documentsui", "com.google.android.documentsui"):
        raise AssertionError("Expected Android 11 system document chooser")
    adb("install", os.path.join(os.environ["RUNNER_TEMP"], "SyntheticQrPicker.apk"), timeout=60)
    # Disposable emulator only. Disable the competing system chooser solely for this
    # test, then restore it; never alter permissions/preferences on a real handset.
    adb("shell", "pm", "disable-user", "--user", "0", docs)
    try:
        resolved = adb("shell", "cmd", "package", "resolve-activity", "--brief", *doc_intent)
        if chooser not in resolved.splitlines()[-1]:
            raise AssertionError("Unexpected synthetic picker handler")
        key(RIGHT)
        wait("add methods", lambda x: match(x, resource="card_manual") is not None)
        tap(wait("use image", lambda x: match(x, resource="card_picture")))
        choose = wait("real ACTION_OPEN_DOCUMENT synthetic chooser",
                      lambda x: next((n for n in x.iter("node")
                                      if n.get("package") == chooser
                                      and n.get("class") == "android.widget.Button"
                                      and n.get("text", "").casefold() == "select synthetic qr image"
                                      and n.get("enabled") == "true"), None))
        if choose.get("focused") != "true":
            # The single dedicated fixture control must own OK before proceeding.
            # Switch from touch mode using D-pad, then wait for its actual focus.
            key(DOWN)
            wait("synthetic chooser button focus",
                 lambda x: any(n.get("package") == chooser and n.get("class") == "android.widget.Button"
                               and n.get("focused") == "true" for n in x.iter("node")))
        key(OK)
        wait("document picker returned QR image",
             lambda x: match(x,resource="add_status") is not None or match(x,resource="edit_name") is not None)
    finally:
        adb("shell", "pm", "enable", "--user", "0", docs)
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
    wait("Back / Save on the password screen", bar("Back", "OK", "Save"))
    time.sleep(1)
    adb("shell", "input", "text", password)
    key(DOWN)
    adb("shell", "input", "text", password)
    key(RIGHT)
    wait("password saved by the right soft key",
         lambda x: match(x, resource="row_password") is not None and any(
             n.get("resource-id", "").endswith(":id/sw_password") and n.get("checked") == "true" for n in x.iter("node")))
    for submit in (RIGHT, OK, "FOCUS_OK"):
        adb("shell", "am", "force-stop", PKG)
        adb("shell", "am", "start", "-W", "-n", PKG + "/.MainActivity")
        wait("Exit / Unlock on the lock screen", bar("Exit", "OK", "Unlock"))
        time.sleep(1)
        adb("shell", "input", "text", password)
        if submit == "FOCUS_OK":
            key(DOWN)
            wait("Unlock footer focused",lambda x: focus_button(x,"soft_right"))
            key(OK)
        else:
            key(submit)
        wait("unlocked list", stored)
    print("Authenticator E2E: password saved and unlocked with the right soft key; OK unlocks too")

if __name__ == "__main__":
    main()
