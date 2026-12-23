#!/usr/bin/env python3
"""Emit GitHub Actions ::error annotations that reconstruct the key fields of an
Apple .ips crash report (first line header + JSON body).

Used by the sim-smoke job so a device/simulator crash is self-describing even
when the job log cannot be fetched afterwards.
"""
import json
import sys

LIMIT = 3500
lines = []


def ann(title, body, limit=LIMIT):
    body = str(body)
    while body:
        lines.append("::error title=CRASH %s::%s" % (title, body[:limit]))
        body = body[limit:]


def main(path):
    with open(path, "r", errors="replace") as f:
        header = f.readline().strip()
        try:
            data = json.load(f)
        except Exception as e:  # noqa: BLE001 - report whatever went wrong
            data = None
            lines.append("::error title=CRASH parse::%s" % e)

    if data is None:
        with open(path, "r", errors="replace") as f:
            lines.append("::error title=CRASH raw::" + f.read()[:3500])
    else:
        imgs = data.get("usedImages", [])

        def fname(idx):
            if isinstance(idx, int) and 0 <= idx < len(imgs):
                return imgs[idx].get("name", "?")
            return "?"

        def frame_line(fr):
            sym = fr.get("symbol") or hex(fr.get("imageOffset", 0))
            return "%s: %s" % (fname(fr.get("imageIndex")), sym)

        ann("header", header[:700])
        ann("exception", json.dumps(data.get("exception", {})))
        ann("termination", json.dumps(data.get("termination", {})))
        ann("asi", json.dumps(data.get("asi", {})))

        leb = data.get("lastExceptionBacktrace")
        if leb:
            ann("lastExceptionBacktrace",
                "\n".join(frame_line(fr) for fr in leb[:16]))

        ft = data.get("faultingThread")
        ths = data.get("threads", [])
        if isinstance(ft, int) and 0 <= ft < len(ths):
            t = ths[ft]
            frames = "\n".join(frame_line(fr) for fr in t.get("frames", [])[:20])
            ann("faultingThread",
                "queue=%s\n%s" % (t.get("queue", "main"), frames))

        ann("timing", "procLaunch=%s captureTime=%s"
            % (data.get("procLaunch"), data.get("captureTime")))

    print("\n".join(lines))


if __name__ == "__main__":
    if len(sys.argv) != 2:
        print("usage: parse_crash.py <file.ips>", file=sys.stderr)
        sys.exit(2)
    main(sys.argv[1])
