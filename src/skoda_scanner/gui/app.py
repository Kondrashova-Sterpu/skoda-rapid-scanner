"""Tkinter MVP UI — connect, ECU list, DTC, live params."""

from __future__ import annotations

import sys
import threading
import tkinter as tk
from tkinter import messagebox, ttk

from skoda_scanner.session import DiagnosticSession


class ScannerApp(tk.Tk):
    def __init__(self) -> None:
        super().__init__()
        self.title("Skoda Rapid Scanner — Scanmatik J2534 MVP")
        self.geometry("780x560")
        self.minsize(640, 480)
        self.session = DiagnosticSession()
        self._build()
        self.protocol("WM_DELETE_WINDOW", self._on_close)

    def _build(self) -> None:
        top = ttk.Frame(self, padding=8)
        top.pack(fill=tk.X)

        ttk.Button(top, text="Mock connect", command=self._connect_mock).pack(
            side=tk.LEFT, padx=2
        )
        ttk.Button(top, text="J2534 connect", command=self._connect_j2534).pack(
            side=tk.LEFT, padx=2
        )
        ttk.Button(top, text="Disconnect", command=self._disconnect).pack(
            side=tk.LEFT, padx=2
        )
        ttk.Button(top, text="List devices", command=self._list_devices).pack(
            side=tk.LEFT, padx=2
        )

        self.status = tk.StringVar(value="Disconnected — use Mock without hardware")
        ttk.Label(top, textvariable=self.status).pack(side=tk.LEFT, padx=12)

        actions = ttk.Frame(self, padding=8)
        actions.pack(fill=tk.X)
        for text, cmd in [
            ("List ECUs", self._list_ecus),
            ("Read VIN", self._read_vin),
            ("Read OBD DTCs", self._read_obd_dtcs),
            ("Clear OBD DTCs", self._clear_obd_dtcs),
            ("Read UDS DTCs", self._read_uds_dtcs),
            ("Clear UDS DTCs", self._clear_uds_dtcs),
            ("Live params", self._live_params),
        ]:
            ttk.Button(actions, text=text, command=cmd).pack(side=tk.LEFT, padx=2)

        mid = ttk.Frame(self, padding=8)
        mid.pack(fill=tk.BOTH, expand=True)
        self.log = tk.Text(mid, wrap=tk.WORD, height=24)
        scroll = ttk.Scrollbar(mid, command=self.log.yview)
        self.log.configure(yscrollcommand=scroll.set)
        self.log.pack(side=tk.LEFT, fill=tk.BOTH, expand=True)
        scroll.pack(side=tk.RIGHT, fill=tk.Y)

        note = (
            "Scope: read/clear DTC + live OBD. No coding/flashing.\n"
            "Windows: install Scanmatik J2534 from scanmatik.ru; use 32-bit Python "
            "to load smj2534.dll (or run Mock for UI tests)."
        )
        ttk.Label(self, text=note, padding=8, justify=tk.LEFT).pack(fill=tk.X)

    def _append(self, text: str) -> None:
        self.log.insert(tk.END, text + "\n")
        self.log.see(tk.END)

    def _run_bg(self, title: str, fn) -> None:
        def worker() -> None:
            try:
                result = fn()
                self.after(0, lambda: self._append(f"[{title}] {result}"))
            except Exception as exc:  # noqa: BLE001
                self.after(0, lambda: self._append(f"[{title}] ERROR: {exc}"))

        threading.Thread(target=worker, daemon=True).start()

    def _require_connected(self) -> bool:
        if not self.session.connected:
            messagebox.showwarning("Not connected", "Connect (Mock or J2534) first.")
            return False
        return True

    def _connect_mock(self) -> None:
        info = self.session.connect_mock()
        self.status.set(f"Connected: {info.device_name} ({info.mode})")
        self._append("Mock transport ready.")

    def _connect_j2534(self) -> None:
        def work():
            info = self.session.connect_j2534()
            return f"{info.device_name} @ {info.dll_path}"

        def after_ok(msg: str) -> None:
            self.status.set(f"Connected: {msg}")
            self._append(f"J2534 connected: {msg}")

        def worker() -> None:
            try:
                msg = work()
                self.after(0, lambda: after_ok(msg))
            except Exception as exc:  # noqa: BLE001
                self.after(
                    0,
                    lambda: (
                        self._append(f"J2534 connect ERROR: {exc}"),
                        messagebox.showerror("J2534", str(exc)),
                    ),
                )

        threading.Thread(target=worker, daemon=True).start()

    def _disconnect(self) -> None:
        self.session.disconnect()
        self.status.set("Disconnected")
        self._append("Disconnected.")

    def _list_devices(self) -> None:
        devices = self.session.list_devices()
        if not devices:
            self._append("No J2534 devices (registry empty / not Windows).")
            return
        for d in devices:
            mark = " [Scanmatik]" if d.is_scanmatik else ""
            self._append(f"Device:{mark} {d.vendor} / {d.name} -> {d.function_library}")

    def _list_ecus(self) -> None:
        if not self._require_connected():
            return

        def work():
            found = self.session.list_ecus()
            if not found:
                return "no ECUs answered probe"
            lines = [f"{e.name} tx=0x{e.tx_id:03X} rx=0x{e.rx_id:03X}" for e in found]
            return "; ".join(lines)

        self._run_bg("ECUs", work)

    def _read_vin(self) -> None:
        if not self._require_connected():
            return
        self._run_bg("VIN", lambda: self.session.read_vin())

    def _read_obd_dtcs(self) -> None:
        if not self._require_connected():
            return

        def work():
            dtcs = self.session.read_obd_dtcs()
            return ", ".join(d.code for d in dtcs) or "(none)"

        self._run_bg("OBD DTC", work)

    def _clear_obd_dtcs(self) -> None:
        if not self._require_connected():
            return
        if not messagebox.askyesno("Clear DTCs", "Clear OBD stored DTCs?"):
            return
        self._run_bg("Clear OBD", lambda: (self.session.clear_obd_dtcs(), "ok")[1])

    def _read_uds_dtcs(self) -> None:
        if not self._require_connected():
            return

        def work():
            dtcs = self.session.read_uds_dtcs()
            return ", ".join(f"{d.code}(st={d.status:02X})" for d in dtcs) or "(none)"

        self._run_bg("UDS DTC", work)

    def _clear_uds_dtcs(self) -> None:
        if not self._require_connected():
            return
        if not messagebox.askyesno("Clear DTCs", "Clear UDS DTCs (0x14)?"):
            return
        self._run_bg("Clear UDS", lambda: (self.session.clear_uds_dtcs(), "ok")[1])

    def _live_params(self) -> None:
        if not self._require_connected():
            return

        def work():
            params = self.session.read_live()
            return " | ".join(f"{p.name}={p.value:.1f}{p.unit}" for p in params)

        self._run_bg("Live", work)

    def _on_close(self) -> None:
        self.session.disconnect()
        self.destroy()


def main() -> None:
    if sys.platform != "win32":
        print(
            "Note: J2534 DLL load is Windows-only. Mock mode works everywhere.",
            file=sys.stderr,
        )
    app = ScannerApp()
    app.mainloop()


if __name__ == "__main__":
    main()
