"""Gate.io public Spot API v4 client (no API key needed). Standard library only."""
import json
import time
import urllib.request
import urllib.error

HOSTS = ["https://api.gateio.ws/api/v4", "https://api.gate.io/api/v4"]
UA = {"User-Agent": "CryptoPulseAI/1.0", "Accept": "application/json"}


class GateError(Exception):
    pass


def _get(path, params, retries=4):
    q = "&".join("%s=%s" % (k, v) for k, v in params.items())
    last = None
    for host in HOSTS:
        for a in range(retries):
            url = "%s%s?%s" % (host, path, q)
            try:
                req = urllib.request.Request(url, headers=UA)
                with urllib.request.urlopen(req, timeout=30) as r:
                    return json.loads(r.read().decode())
            except urllib.error.HTTPError as e:
                body = e.read().decode(errors="replace")[:300]
                last = "HTTP %d %s: %s" % (e.code, url, body)
                if e.code == 400:          # bad request: do not retry
                    raise GateError(last)
                time.sleep(1.5 * (a + 1))
            except Exception as e:  # network
                last = "%s: %s" % (url, e)
                time.sleep(1.5 * (a + 1))
    raise GateError(last)


def currency_pairs():
    return _get("/spot/currency_pairs", {})


def candles_1h(pair, max_points=10000):
    """
    Closed 1h candles, oldest first: list of (t, o, h, l, c, v_quote).
    Gate returns at most 1000 points per call; we page backwards with from/to.
    """
    now = int(time.time()) // 3600 * 3600
    to = now
    got = {}
    while len(got) < max_points:
        frm = to - 999 * 3600
        try:
            rows = _get("/spot/candlesticks", {"currency_pair": pair, "interval": "1h",
                                               "from": frm, "to": to})
        except GateError as e:
            if got and "400" in str(e):    # reached the history limit
                break
            raise
        if not rows:
            break
        added = 0
        for r in rows:
            # [t, quote_vol, close, high, low, open, base_vol, closed]
            closed = len(r) < 8 or str(r[7]).lower() == "true"
            if not closed:
                continue
            t = int(r[0])
            if t not in got:
                got[t] = (t, float(r[5]), float(r[3]), float(r[4]), float(r[2]), float(r[1]))
                added += 1
        if added == 0:
            break
        to = frm - 3600
        time.sleep(0.15)
    return [got[k] for k in sorted(got)]


def _funding_page(base, limit, to=None):
    """One page of funding settlements (unordered list of (t, r)); None if the coin has no perpetual."""
    for host in HOSTS:
        url = "%s/futures/usdt/funding_rate?contract=%s_USDT&limit=%d" % (host, base, limit)
        if to is not None:
            url += "&to=%d" % to
        for a in range(3):
            try:
                req = urllib.request.Request(url, headers=UA)
                with urllib.request.urlopen(req, timeout=30) as r:
                    rows = json.loads(r.read().decode())
                return [(int(x["t"]), float(x["r"])) for x in rows]
            except urllib.error.HTTPError as e:
                if 400 <= e.code < 500 and e.code != 429:
                    return None
                time.sleep(1.5 * (a + 1))
            except Exception:
                time.sleep(1.5 * (a + 1))
    return None


def funding_history(base, limit=1000, max_pages=8, page=_funding_page):
    """
    Perpetual funding settlements for BASE_USDT, ascending: list of (unix_time, rate).
    Pages backwards in time (`to` = oldest seen - 1) until no older settlements come back, so a
    server-side cap on `limit` cannot silently shorten the history. If `to` were ignored the same
    page repeats, nothing new arrives and the loop stops. Returns [] when the coin has no USDT
    perpetual (or every call fails): such coins are trained without funding (has_fund = 0).
    """
    got = {}
    to = None
    for _ in range(max_pages):
        rows = page(base, limit, to)
        if not rows:
            break
        before = len(got)
        for t, r in rows:
            got[t] = r
        if len(got) == before:
            break
        to = min(t for t, _ in rows) - 1
        time.sleep(0.15)
    return sorted(got.items())
