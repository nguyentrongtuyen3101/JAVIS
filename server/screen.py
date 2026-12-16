#!/usr/bin/python3
"""Công cụ MCP cho Claude nhìn và điều khiển màn hình GNOME (Wayland): chụp, chuột, bàn phím.

Dùng API RemoteDesktop/ScreenCast của Mutter trong phiên đang đăng nhập. Không vượt được màn hình khoá.
Toạ độ trong mọi công cụ là toạ độ trên ảnh chụp trả về.
"""
import base64
import json
import os
import sys
import threading
import time

import gi

gi.require_version("Gst", "1.0")
from gi.repository import Gio, GLib, Gst  # noqa: E402

MAX_WIDTH = 1440
BUTTONS = {"left": 272, "right": 273, "middle": 274}
KEYS = {
    "enter": 0xFF0D, "return": 0xFF0D, "esc": 0xFF1B, "escape": 0xFF1B, "tab": 0xFF09, "space": 0x20,
    "backspace": 0xFF08, "delete": 0xFFFF, "insert": 0xFF63, "home": 0xFF50, "end": 0xFF57,
    "pageup": 0xFF55, "pagedown": 0xFF56, "left": 0xFF51, "up": 0xFF52, "right": 0xFF53, "down": 0xFF54,
    "ctrl": 0xFFE3, "shift": 0xFFE1, "alt": 0xFFE9, "super": 0xFFEB,
    "playpause": 0x1008FF14, "volumeup": 0x1008FF13, "volumedown": 0x1008FF11, "mute": 0x1008FF12,
    **{f"f{i}": 0xFFBD + i for i in range(1, 13)},
}
RD, SC = "org.gnome.Mutter.RemoteDesktop", "org.gnome.Mutter.ScreenCast"


class Screen:
    """Mở phiên điều khiển khi cần lần đầu và giữ tới khi tiến trình thoát."""

    def __init__(self):
        self.bus = Gio.bus_get_sync(Gio.BusType.SESSION)
        self.session = self.pipeline = None
        self.clipboard = b""
        self.clipboard_on = False

    def call(self, name, path, iface, method, args=None, reply=None):
        return self.bus.call_sync(name, path, iface, method, args, reply and GLib.VariantType(reply),
                                  Gio.DBusCallFlags.NONE, 5000, None)

    def rd(self, method, args=None, reply=None):
        return self.call(RD, self.session, RD + ".Session", method, args, reply)

    def check_unlocked(self):
        locked = self.call("org.gnome.ScreenSaver", "/org/gnome/ScreenSaver", "org.gnome.ScreenSaver",
                           "GetActive").unpack()[0]
        if locked:
            raise RuntimeError("Màn hình đang khoá. Người dùng phải tự mở khoá.")

    def open(self):
        self.check_unlocked()
        if self.session:
            return
        try:
            self.connect()
        except Exception:  # GNOME đôi khi không gửi hình ở lần đầu, nối lại một lần là được
            self.close()
            time.sleep(0.5)
            try:
                self.connect()
            except Exception:
                self.close()
                raise

    def close(self):
        if self.pipeline:
            self.pipeline.set_state(Gst.State.NULL)
        if self.session:
            try:
                self.rd("Stop")
            except GLib.Error:
                pass
        self.session = self.pipeline = None
        self.clipboard_on = False

    def connect(self):
        state = self.call("org.gnome.Mutter.DisplayConfig", "/org/gnome/Mutter/DisplayConfig",
                          "org.gnome.Mutter.DisplayConfig", "GetCurrentState").unpack()
        connector = next(m for m in state[2] if m[4])[5][0][0]  # màn hình chính

        self.session = self.call(RD, "/org/gnome/Mutter/RemoteDesktop", RD, "CreateSession").unpack()[0]
        sid = self.call(RD, self.session, "org.freedesktop.DBus.Properties", "Get",
                        GLib.Variant("(ss)", (RD + ".Session", "SessionId"))).unpack()[0]
        cast = self.call(SC, "/org/gnome/Mutter/ScreenCast", SC, "CreateSession", GLib.Variant(
            "(a{sv})", ({"remote-desktop-session-id": GLib.Variant("s", sid)},))).unpack()[0]
        self.stream = self.call(SC, cast, SC + ".Session", "RecordMonitor", GLib.Variant(
            "(sa{sv})", (connector, {"cursor-mode": GLib.Variant("u", 1)}))).unpack()[0]

        node, ready = [], threading.Event()
        self.bus.signal_subscribe(SC, SC + ".Stream", "PipeWireStreamAdded", self.stream, None, 0,
                                  lambda *a: (node.append(a[5].unpack()[0]), ready.set()))
        self.bus.signal_subscribe(RD, RD + ".Session", "SelectionTransfer", self.session, None, 0,
                                  self.on_selection_transfer)
        self.rd("Start")
        if not ready.wait(5):
            raise RuntimeError("Không lấy được hình màn hình từ GNOME.")

        self.pipeline = Gst.parse_launch(
            f"pipewiresrc path={node[0]} do-timestamp=true keepalive-time=200 ! videoconvert ! videoscale "
            f"! capsfilter name=size ! jpegenc quality=80 ! appsink name=out max-buffers=1 drop=true sync=false")
        self.out = self.pipeline.get_by_name("out")
        src = self.pipeline.get_by_name("size").get_static_pad("sink")
        self.real = None

        def on_caps(_pad, info):
            event = info.get_event()
            if event.type == Gst.EventType.CAPS:
                s = event.parse_caps().get_structure(0)
                self.real = (s.get_int("width")[1], s.get_int("height")[1])
            return Gst.PadProbeReturn.OK

        # Biết kích thước thật trước khi thu nhỏ: đo ở đầu vào của videoscale.
        scale = src.get_peer().get_parent_element()
        scale.get_static_pad("sink").add_probe(Gst.PadProbeType.EVENT_DOWNSTREAM, on_caps)
        mode = next(m for mon in state[1] if mon[0][0] == connector for m in mon[1] if m[6].get("is-current"))
        self.width = min(MAX_WIDTH, mode[1])
        self.height = round(mode[2] * self.width / mode[1])
        self.pipeline.get_by_name("size").set_property("caps", Gst.Caps.from_string(
            f"video/x-raw,width={self.width},height={self.height},pixel-aspect-ratio=1/1"))
        self.pipeline.set_state(Gst.State.PLAYING)
        # GNOME chỉ gửi hình khi màn hình thay đổi, nên nhích chuột qua lại để có khung đầu tiên.
        for i in range(20):
            if self.out.emit("try-pull-sample", 250 * Gst.MSECOND):
                return
            self.rd("NotifyPointerMotionRelative", GLib.Variant("(dd)", (1.0 if i % 2 == 0 else -1.0, 0.0)))
        raise RuntimeError("Không chụp được màn hình.")

    def shot(self):
        self.open()
        # Bỏ khung cũ đang chờ, rồi lấy khung kế tiếp (keepalive luôn gửi lại khung mới nhất).
        self.out.emit("try-pull-sample", 0)
        sample = self.out.emit("try-pull-sample", 2 * Gst.SECOND) or self.out.get_property("last-sample")
        buf = sample.get_buffer()
        return buf.extract_dup(0, buf.get_size())

    def move(self, x, y):
        self.open()
        if not (0 <= x < self.width and 0 <= y < self.height):
            raise ValueError(f"Toạ độ nằm ngoài ảnh {self.width}x{self.height}.")
        rw, rh = self.real or (self.width, self.height)
        self.rd("NotifyPointerMotionAbsolute",
                GLib.Variant("(sdd)", (self.stream, x * rw / self.width, y * rh / self.height)))
        time.sleep(0.05)

    def button(self, name, down):
        self.rd("NotifyPointerButton", GLib.Variant("(ib)", (BUTTONS[name], down)))
        time.sleep(0.03)

    def click(self, x, y, button="left", count=1):
        self.move(x, y)
        for _ in range(max(1, min(3, count))):
            self.button(button, True)
            self.button(button, False)

    def drag(self, x1, y1, x2, y2):
        self.move(x1, y1)
        self.button("left", True)
        try:
            for i in range(1, 11):
                self.move(x1 + (x2 - x1) * i / 10, y1 + (y2 - y1) * i / 10)
        finally:
            self.button("left", False)

    def scroll(self, x, y, steps):
        self.move(x, y)
        for _ in range(min(50, abs(steps))):
            self.rd("NotifyPointerAxisDiscrete", GLib.Variant("(ui)", (0, 1 if steps > 0 else -1)))
            time.sleep(0.02)

    def keys(self, combo):
        self.open()
        syms = []
        for k in combo.lower().replace(" ", "").split("+"):
            if k not in KEYS and not (len(k) == 1 and k.isascii()):
                raise ValueError(f"Không biết phím {k!r}.")
            syms.append(KEYS.get(k) or ord(k))
        try:
            for s in syms:
                self.rd("NotifyKeyboardKeysym", GLib.Variant("(ub)", (s, True)))
                time.sleep(0.02)
        finally:
            for s in reversed(syms):
                self.rd("NotifyKeyboardKeysym", GLib.Variant("(ub)", (s, False)))

    def type(self, text, enter=False, terminal=False):
        """Dán qua clipboard, để gõ được tiếng Việt và không bị bộ gõ Telex làm sai chữ."""
        self.open()
        self.clipboard = text.encode()
        types = {"mime-types": GLib.Variant("as", ["text/plain;charset=utf-8", "text/plain", "UTF8_STRING"])}
        if not self.clipboard_on:
            self.rd("EnableClipboard", GLib.Variant("(a{sv})", ({},)))
            self.clipboard_on = True
        self.rd("SetSelection", GLib.Variant("(a{sv})", (types,)))
        time.sleep(0.1)
        self.keys("ctrl+shift+v" if terminal else "ctrl+v")
        time.sleep(0.4)
        if enter:
            self.keys("enter")

    def on_selection_transfer(self, _bus, _sender, _path, _iface, _signal, params):
        _mime, serial = params.unpack()

        def write():
            ok = False
            try:
                res, fds = self.bus.call_with_unix_fd_list_sync(
                    RD, self.session, RD + ".Session", "SelectionWrite", GLib.Variant("(u)", (serial,)),
                    GLib.VariantType("(h)"), Gio.DBusCallFlags.NONE, 5000, None, None)
                with os.fdopen(fds.get(res.unpack()[0]), "wb") as f:
                    f.write(self.clipboard)
                ok = True
            finally:
                self.rd("SelectionWriteDone", GLib.Variant("(ub)", (serial, ok)))

        threading.Thread(target=write, daemon=True).start()


XY = {"x": {"type": "integer"}, "y": {"type": "integer"}}


def tool(name, desc, props, required):
    return {"name": name, "description": desc,
            "inputSchema": {"type": "object", "properties": props, "required": required}}


TOOLS = [
    tool("look", "Chụp màn hình hiện tại.", {}, []),
    tool("click", "Bấm chuột tại x, y rồi trả về ảnh mới. count=2 là bấm đúp.",
         {**XY, "button": {"type": "string", "enum": list(BUTTONS)}, "count": {"type": "integer"}}, ["x", "y"]),
    tool("drag", "Kéo chuột trái từ x1, y1 tới x2, y2.",
         {k: {"type": "integer"} for k in ("x1", "y1", "x2", "y2")}, ["x1", "y1", "x2", "y2"]),
    tool("scroll", "Cuộn tại x, y. steps dương là xuống, âm là lên; 5 là khoảng nửa trang.",
         {**XY, "steps": {"type": "integer"}}, ["x", "y", "steps"]),
    tool("type", "Nhập chữ vào ô đang chọn (bấm vào ô trước). enter=true thì nhấn Enter sau đó. "
         "terminal=true khi cửa sổ là terminal.",
         {"text": {"type": "string"}, "enter": {"type": "boolean"}, "terminal": {"type": "boolean"}}, ["text"]),
    tool("keys", "Nhấn phím hoặc tổ hợp, ví dụ: enter, esc, ctrl+t, alt+tab, alt+f4, super, playpause.",
         {"combo": {"type": "string"}}, ["combo"]),
    tool("wait", "Chờ vài giây (tối đa 15) rồi chụp màn hình, dùng khi trang đang tải.",
         {"seconds": {"type": "number"}}, ["seconds"]),
]


def run_tool(screen, name, args):
    if name == "wait":
        time.sleep(max(0, min(15, args["seconds"])))
    elif name in ("click", "drag", "scroll", "type", "keys"):
        getattr(screen, name)(**args)
        time.sleep(0.8)  # chờ giao diện vẽ lại
    elif name != "look":
        raise ValueError(f"Không có công cụ {name}.")
    return {"content": [{"type": "image", "mimeType": "image/jpeg", "data": base64.b64encode(screen.shot()).decode()}]}


def main():
    Gst.init(None)
    threading.Thread(target=GLib.MainLoop().run, daemon=True).start()
    screen = Screen()
    for line in sys.stdin:
        msg = json.loads(line)
        if "id" not in msg:
            continue
        method, params, out = msg.get("method"), msg.get("params") or {}, {}
        if method == "initialize":
            out["result"] = {"protocolVersion": params.get("protocolVersion", "2025-06-18"),
                             "capabilities": {"tools": {}}, "serverInfo": {"name": "screen", "version": "1"}}
        elif method == "tools/list":
            out["result"] = {"tools": TOOLS}
        elif method == "tools/call":
            try:
                out["result"] = run_tool(screen, params["name"], params.get("arguments") or {})
            except Exception as e:  # báo lỗi cho Claude, không làm chết công cụ
                out["result"] = {"isError": True, "content": [{"type": "text", "text": f"{type(e).__name__}: {e}"}]}
        elif method == "ping":
            out["result"] = {}
        else:
            out["error"] = {"code": -32601, "message": "method not found"}
        print(json.dumps({"jsonrpc": "2.0", "id": msg["id"], **out}), flush=True)


if __name__ == "__main__":
    main()
