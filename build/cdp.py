#!/usr/bin/env python3
"""Minimal CDP driver for the Amazon WebView on the attached device."""
import json
import sys
import urllib.request

import websocket


def targets():
    with urllib.request.urlopen("http://localhost:9222/json") as r:
        return json.load(r)


def pick(fragment=None):
    ts = [t for t in targets() if t.get("type") == "page"]
    if fragment:
        for t in ts:
            if fragment in (t.get("url") or ""):
                return t
    return ts[0] if ts else None


def eval_js(expr, fragment=None, timeout=15):
    t = pick(fragment)
    if not t:
        raise SystemExit("no page target")
    ws = websocket.create_connection(
        t["webSocketDebuggerUrl"], timeout=timeout, suppress_origin=True)
    try:
        ws.send(json.dumps({
            "id": 1,
            "method": "Runtime.evaluate",
            "params": {"expression": expr, "returnByValue": True, "awaitPromise": True},
        }))
        while True:
            msg = json.loads(ws.recv())
            if msg.get("id") == 1:
                return msg
    finally:
        ws.close()


if __name__ == "__main__":
    if sys.argv[1] == "list":
        for t in targets():
            if t.get("type") == "page":
                print(t["url"][:120], "|", t["id"])
    else:
        args = [a for a in sys.argv[1:] if not a.startswith("http")]
        if len(sys.argv) > 2 and sys.argv[1].startswith("http"):
            frag = sys.argv[1]
        else:
            frag = None
        expr = args[0] if args else ""
        if expr.startswith("@"):
            expr = open(expr[1:]).read()
        print(json.dumps(eval_js(expr, frag), indent=1)[:4000])
