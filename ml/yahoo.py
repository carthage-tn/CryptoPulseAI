"""Daily stock prices from Yahoo Finance's public chart endpoint (no key), with Stooq as a fallback.
Standard library only. Prices are split- and dividend-adjusted (O/H/L scaled by adjclose/close)."""
import csv
import io
import json
import time
import urllib.error
import urllib.parse
import urllib.request

HOSTS = ["https://query1.finance.yahoo.com", "https://query2.finance.yahoo.com"]
UA = {"User-Agent": "Mozilla/5.0 (X11; Linux x86_64) StockPulseAI/1.0", "Accept": "application/json,text/csv,*/*"}


class DataError(Exception):
    pass


def _get(url, retries=3):
    last = None
    for a in range(retries):
        try:
            req = urllib.request.Request(url, headers=UA)
            with urllib.request.urlopen(req, timeout=30) as r:
                return r.read().decode("utf-8", "replace")
        except urllib.error.HTTPError as e:
            last = "HTTP %d %s" % (e.code, url)
            if e.code == 404:
                break
            time.sleep(2.0 * (a + 1))
        except Exception as e:  # network
            last = "%s: %s" % (url, e)
            time.sleep(2.0 * (a + 1))
    raise DataError(last)


def parse_chart(text):
    """Parses a Yahoo v8 chart response into [(t, o, h, l, c, v)] ascending, adjusted."""
    j = json.loads(text)
    res = (j.get("chart") or {}).get("result")
    if not res:
        raise DataError("no result")
    r0 = res[0]
    ts = r0.get("timestamp") or []
    ind = r0.get("indicators") or {}
    q = (ind.get("quote") or [{}])[0]
    adj = ((ind.get("adjclose") or [{}])[0]).get("adjclose")
    out = []
    seen = set()
    for i, t in enumerate(ts):
        try:
            o, h, l, c, v = q["open"][i], q["high"][i], q["low"][i], q["close"][i], q["volume"][i]
        except (KeyError, IndexError, TypeError):
            continue
        if o is None or h is None or l is None or c is None or c <= 0:
            continue
        a = adj[i] if adj and i < len(adj) and adj[i] is not None else c
        f = a / c
        day = t // 86400
        if day in seen:
            continue
        seen.add(day)
        out.append((int(t), o * f, h * f, l * f, a, float(v or 0.0)))
    out.sort(key=lambda x: x[0])
    return out


def _stooq(symbol):
    code = symbol.lower().replace("^", "").replace(".", "-") + ".us"
    text = _get("https://stooq.com/q/d/l/?s=%s&i=d" % code)
    rows = list(csv.DictReader(io.StringIO(text)))
    out = []
    for r in rows:
        try:
            import datetime as dt
            t = int(dt.datetime.strptime(r["Date"], "%Y-%m-%d").replace(tzinfo=dt.timezone.utc).timestamp()) + 52200
            out.append((t, float(r["Open"]), float(r["High"]), float(r["Low"]), float(r["Close"]), float(r.get("Volume") or 0)))
        except Exception:
            continue
    if not out:
        raise DataError("stooq empty for " + symbol)
    return out


def _check_daily(symbol, bars):
    """Rejects coarse (weekly/monthly) data that Yahoo sometimes returns for long ranges."""
    if len(bars) >= 10:
        gaps = sorted(bars[i + 1][0] - bars[i][0] for i in range(len(bars) - 1))
        if gaps[len(gaps) // 2] > 4 * 86400:
            raise DataError("%s: data is not daily (median gap %.1f days)" % (symbol, gaps[len(gaps) // 2] / 86400.0))


def daily(symbol):
    """All available daily bars for `symbol`, oldest first. The last bar is dropped if it is today's
    (possibly unfinished) bar."""
    q = "/v8/finance/chart/%s?period1=315532800&period2=%d&interval=1d&includeAdjustedClose=true" % (urllib.parse.quote(symbol, safe=""), int(time.time()) + 86400)
    err = None
    for host in HOSTS:
        try:
            bars = parse_chart(_get(host + q))
            _check_daily(symbol, bars)
            break
        except (DataError, ValueError) as e:
            err = e
    else:
        try:
            bars = _stooq(symbol)
        except DataError as e2:
            raise DataError("%s: yahoo failed (%s); stooq failed (%s)" % (symbol, err, e2))
    today = int(time.time()) // 86400
    if bars and bars[-1][0] // 86400 >= today:
        bars = bars[:-1]
    return bars
