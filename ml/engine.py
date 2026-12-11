"""
Crypto Pulse AI — shared analysis engine (Python side).

Every formula here is mirrored line-for-line in
app/src/main/java/com/cryptopulse/ai/engine/*.kt
A parity test (ml/make_parity.py + Kotlin EngineParityTest) checks that both
sides give the same features and the same probabilities.

Rules that prevent look-ahead (data leakage):
  * A feature at candle i uses only candles 0..i (closed candles only).
  * A label at candle i uses close[i + h]; rows without that future are dropped.
"""
import math
import numpy as np

HORIZONS = [1, 3, 6, 12, 24, 72, 168]          # hours
CLASSES = ["down", "side", "up"]                # class index 0, 1, 2
MIN_CANDLES = 220                               # warm-up needed for EMA200 etc.

FEATURES = [
    "r1", "r3", "r6", "r12", "r24", "r72",
    "rsi14", "macd", "macd_sig", "macd_hist",
    "d_ema20", "d_ema50", "d_ema200", "ema20_slope5", "ema50_slope10",
    "bb_pctb", "bb_width", "atr14", "stoch14",
    "vol24", "vol72", "vol_ratio", "vratio20", "vtrend",
    "d_hi48", "d_lo48", "d_hi168", "d_lo168",
    "btc_r1", "btc_r6", "btc_r24", "btc_rsi", "corr72",
    "hour_sin", "hour_cos",
    "fund_last", "fund_avg3", "fund_chg", "has_fund",
    "r168", "vol168", "park24", "dow_sin", "dow_cos", "rel24",
]
FUND_MAX_AGE = 10 * 3600     # funding older than this (s) before the candle close counts as missing
NAN = float("nan")


# ---------------------------------------------------------------- indicators
def ema(x, p):
    a = 2.0 / (p + 1.0)
    out = [0.0] * len(x)
    if not x:
        return out
    e = x[0]
    out[0] = e
    for i in range(1, len(x)):
        e = e + a * (x[i] - e)
        out[i] = e
    return out


def sma_at(x, i, p):
    if i < p - 1:
        return NAN
    s = 0.0
    for j in range(i - p + 1, i + 1):
        s += x[j]
    return s / p


def std_at(x, i, p):
    """Population standard deviation of x[i-p+1..i] (two-pass)."""
    if i < p - 1:
        return NAN
    m = sma_at(x, i, p)
    s = 0.0
    for j in range(i - p + 1, i + 1):
        d = x[j] - m
        s += d * d
    return math.sqrt(s / p)


def rsi(c, p=14):
    n = len(c)
    out = [NAN] * n
    if n <= p:
        return out
    g = 0.0
    l = 0.0
    for i in range(1, p + 1):
        d = c[i] - c[i - 1]
        if d > 0:
            g += d
        else:
            l -= d
    ag = g / p
    al = l / p
    out[p] = _rsi_val(ag, al)
    for i in range(p + 1, n):
        d = c[i] - c[i - 1]
        gi = d if d > 0 else 0.0
        li = -d if d < 0 else 0.0
        ag = (ag * (p - 1) + gi) / p
        al = (al * (p - 1) + li) / p
        out[i] = _rsi_val(ag, al)
    return out


def _rsi_val(ag, al):
    if al == 0.0:
        return 50.0 if ag == 0.0 else 100.0
    return 100.0 - 100.0 / (1.0 + ag / al)


def atr(h, l, c, p=14):
    n = len(c)
    out = [NAN] * n
    if n < p:
        return out
    tr = [0.0] * n
    tr[0] = h[0] - l[0]
    for i in range(1, n):
        tr[i] = max(h[i] - l[i], abs(h[i] - c[i - 1]), abs(l[i] - c[i - 1]))
    s = 0.0
    for i in range(p):
        s += tr[i]
    a = s / p
    out[p - 1] = a
    for i in range(p, n):
        a = (a * (p - 1) + tr[i]) / p
        out[i] = a
    return out


def log_returns(c):
    out = [NAN] * len(c)
    for i in range(1, len(c)):
        out[i] = math.log(c[i] / c[i - 1])
    return out


def corr_at(a, b, i, p):
    """Pearson correlation of a[i-p+1..i] and b[i-p+1..i]; NaN if any NaN."""
    if i < p - 1:
        return NAN
    sa = sb = 0.0
    for j in range(i - p + 1, i + 1):
        if math.isnan(a[j]) or math.isnan(b[j]):
            return NAN
        sa += a[j]
        sb += b[j]
    ma = sa / p
    mb = sb / p
    cov = va = vb = 0.0
    for j in range(i - p + 1, i + 1):
        da = a[j] - ma
        db = b[j] - mb
        cov += da * db
        va += da * da
        vb += db * db
    if va == 0.0 or vb == 0.0:
        return 0.0
    return cov / math.sqrt(va * vb)


# --------------------------------------------------------------- gap filling
def fill_gaps(candles):
    """
    candles: list of (t, o, h, l, c, v) sorted by t, one per hour.
    Missing hours (no trades) become flat candles at the previous close with
    volume 0, so every series is a continuous hourly grid.
    """
    out = []
    for cd in candles:
        if out:
            prev = out[-1]
            t = prev[0] + 3600
            while t < cd[0]:
                pc = prev[4]
                out.append((t, pc, pc, pc, pc, 0.0))
                prev = out[-1]
                t += 3600
            if cd[0] <= prev[0]:
                continue
        out.append(tuple(cd))
    return out


# ------------------------------------------------------------------ features
def build_features(t, o, h, l, c, v, btc_close_by_t, fund=None):
    """
    t: list[int] open time (unix seconds, UTC) of closed 1h candles, ascending.
    btc_close_by_t: dict {t: BTC close}. For BTC itself pass its own closes.
    fund: ascending list of (unix_time, funding_rate) from Gate futures, or None when the coin
    has no perpetual. Only settlements at or before the candle close are used (no look-ahead).
    The 4 funding features are never NaN: no/old data -> zeros with has_fund = 0.
    Returns list of rows (list[float]); a row may contain NaN during warm-up.
    """
    n = len(c)
    r = log_returns(c)
    e20, e50, e200 = ema(c, 20), ema(c, 50), ema(c, 200)
    e12, e26 = ema(c, 12), ema(c, 26)
    macd = [e12[i] - e26[i] for i in range(n)]
    sig = ema(macd, 9)
    rs = rsi(c, 14)
    at = atr(h, l, c, 14)

    bc = [btc_close_by_t.get(ti, NAN) for ti in t]
    br = [NAN] * n
    for i in range(1, n):
        if not (math.isnan(bc[i]) or math.isnan(bc[i - 1])):
            br[i] = math.log(bc[i] / bc[i - 1])
    # BTC RSI on the BTC closes aligned to this coin (computed on the BTC
    # series only where it is continuous from the start of the window).
    b_rsi = _rsi_aligned(bc)

    fund = fund or []
    fts = [x[0] for x in fund]
    fsc = [x[1] * 1e4 for x in fund]          # basis points per settlement
    fp = 0

    rows = []
    for i in range(n):
        f = [NAN] * len(FEATURES)

        def lr(k):
            return math.log(c[i] / c[i - k]) if i >= k else NAN

        def blr(k):
            if i < k or math.isnan(bc[i]) or math.isnan(bc[i - k]):
                return NAN
            return math.log(bc[i] / bc[i - k])

        f[0], f[1], f[2], f[3], f[4], f[5] = lr(1), lr(3), lr(6), lr(12), lr(24), lr(72)
        f[6] = rs[i]
        f[7] = macd[i] / c[i]
        f[8] = sig[i] / c[i]
        f[9] = (macd[i] - sig[i]) / c[i]
        f[10] = c[i] / e20[i] - 1.0
        f[11] = c[i] / e50[i] - 1.0
        f[12] = c[i] / e200[i] - 1.0
        f[13] = e20[i] / e20[i - 5] - 1.0 if i >= 5 else NAN
        f[14] = e50[i] / e50[i - 10] - 1.0 if i >= 10 else NAN

        m = sma_at(c, i, 20)
        sd = std_at(c, i, 20)
        if not math.isnan(m):
            up = m + 2.0 * sd
            lo = m - 2.0 * sd
            f[15] = 0.5 if up == lo else (c[i] - lo) / (up - lo)
            f[16] = (up - lo) / m
        f[17] = at[i] / c[i]
        if i >= 13:
            hh = max(h[i - 13:i + 1])
            ll = min(l[i - 13:i + 1])
            f[18] = 0.5 if hh == ll else (c[i] - ll) / (hh - ll)

        v24 = std_at(r, i, 24) if i >= 24 else NAN
        v72 = std_at(r, i, 72) if i >= 72 else NAN
        f[19] = v24
        f[20] = v72
        f[21] = v24 / v72 if (not math.isnan(v24) and not math.isnan(v72) and v72 > 0) else NAN
        mv20 = sma_at(v, i, 20)
        mv5 = sma_at(v, i, 5)
        if not math.isnan(mv20):
            f[22] = math.log((v[i] + 1.0) / (mv20 + 1.0))
            f[23] = math.log((mv5 + 1.0) / (mv20 + 1.0))
        if i >= 47:
            f[24] = c[i] / max(h[i - 47:i + 1]) - 1.0
            f[25] = c[i] / min(l[i - 47:i + 1]) - 1.0
        if i >= 167:
            f[26] = c[i] / max(h[i - 167:i + 1]) - 1.0
            f[27] = c[i] / min(l[i - 167:i + 1]) - 1.0

        f[28], f[29], f[30] = blr(1), blr(6), blr(24)
        f[31] = b_rsi[i]
        f[32] = corr_at(r, br, i, 72) if i >= 72 else NAN
        hour = (t[i] // 3600) % 24
        f[33] = math.sin(2.0 * math.pi * hour / 24.0)
        f[34] = math.cos(2.0 * math.pi * hour / 24.0)

        close_t = t[i] + 3600
        while fp < len(fts) and fts[fp] <= close_t:
            fp += 1
        if fp >= 3 and close_t - fts[fp - 1] <= FUND_MAX_AGE:
            f[35] = fsc[fp - 1]
            f[36] = (fsc[fp - 3] + fsc[fp - 2] + fsc[fp - 1]) / 3.0
            f[37] = fsc[fp - 1] - fsc[fp - 2]
            f[38] = 1.0
        else:
            f[35] = f[36] = f[37] = 0.0
            f[38] = 0.0

        f[39] = lr(168)
        f[40] = std_at(r, i, 168) if i >= 168 else NAN
        if i >= 23:
            sp = 0.0
            for j in range(i - 23, i + 1):
                x = math.log(h[j] / l[j])
                sp += x * x
            f[41] = math.sqrt(sp / 24.0 / (4.0 * math.log(2.0)))
        dow = ((t[i] // 86400) + 3) % 7
        f[42] = math.sin(2.0 * math.pi * dow / 7.0)
        f[43] = math.cos(2.0 * math.pi * dow / 7.0)
        f[44] = f[4] - f[30]
        rows.append(f)
    return rows


def _rsi_aligned(bc):
    """RSI(14) over the BTC series; restarts after any gap (NaN)."""
    n = len(bc)
    out = [NAN] * n
    start = 0
    while start < n:
        while start < n and math.isnan(bc[start]):
            start += 1
        end = start
        while end < n and not math.isnan(bc[end]):
            end += 1
        seg = rsi(bc[start:end], 14)
        out[start:end] = seg
        start = end
    return out


def row_ok(f):
    return all(not math.isnan(x) and not math.isinf(x) for x in f)


# -------------------------------------------------------------------- labels
def threshold(vol24, h):
    """Move that counts as 'up' or 'down' over h hours (log-return units)."""
    return max(0.002, 0.5 * vol24 * math.sqrt(h))


def label(c_now, c_future, thr):
    r = math.log(c_future / c_now)
    if r > thr:
        return 2
    if r < -thr:
        return 0
    return 1


# ------------------------------------------------------------- tree model IO
def softmax(z):
    m = max(z)
    e = [math.exp(x - m) for x in z]
    s = sum(e)
    return [x / s for x in e]


class TreeModel:
    """Gradient-boosted trees for one horizon, in the exported text form."""

    def __init__(self, baseline, trees):
        self.baseline = baseline        # [k]
        self.trees = trees              # list of (class_idx, nodes)

    def raw(self, x):
        z = list(self.baseline)
        for k, nodes in self.trees:
            i = 0
            while True:
                nd = nodes[i]
                if nd[0]:                       # leaf
                    z[k] += nd[6]
                    break
                v = x[nd[1]]
                if math.isnan(v):
                    i = nd[4] if nd[3] else nd[5]
                elif v <= nd[2]:
                    i = nd[4]
                else:
                    i = nd[5]
        return z

    def proba(self, x):
        return softmax(self.raw(x))


def tree_model_from_sklearn(clf):
    base = [float(b) for b in clf._baseline_prediction[0]]
    trees = []
    for it in clf._predictors:
        for k, pred in enumerate(it):
            nodes = []
            for nd in pred.nodes:
                nodes.append((bool(nd["is_leaf"]), int(nd["feature_idx"]), float(nd["num_threshold"]),
                              bool(nd["missing_go_to_left"]), int(nd["left"]), int(nd["right"]),
                              float(nd["value"])))
            trees.append((k, nodes))
    return TreeModel(base, trees)


def fmt(x):
    return repr(float(x))


def write_model(path, horizon_blocks, meta):
    """
    horizon_blocks: list of dicts {h, model: TreeModel, class_means[3],
                    q_lo, q_hi, calib_edges[], calib_acc[], calib_n[]}
    """
    out = ["CPAI-MODEL 1", "trained " + meta.get("trained", ""),
           "features %d %s" % (len(FEATURES), " ".join(FEATURES)),
           "horizons %d" % len(horizon_blocks)]
    for b in horizon_blocks:
        m = b["model"]
        out.append("horizon %d" % b["h"])
        out.append("baseline " + " ".join(fmt(x) for x in m.baseline))
        out.append("classmeans " + " ".join(fmt(x) for x in b["class_means"]))
        out.append("range %s %s" % (fmt(b["q_lo"]), fmt(b["q_hi"])))
        out.append("calib %d %s %s %s" % (len(b["calib_acc"]),
                                          " ".join(fmt(x) for x in b["calib_edges"]),
                                          " ".join(fmt(x) for x in b["calib_acc"]),
                                          " ".join(str(int(x)) for x in b["calib_n"])))
        out.append("valacc %s %s %d" % (fmt(b["val_acc"]), fmt(b["val_base"]), 1 if b.get("val_beats", True) else 0))
        out.append("trees %d" % len(m.trees))
        for k, nodes in m.trees:
            out.append("tree %d %d" % (k, len(nodes)))
            for nd in nodes:
                out.append("%d %d %s %d %d %d %s" % (1 if nd[0] else 0, nd[1], fmt(nd[2]),
                                                     1 if nd[3] else 0, nd[4], nd[5], fmt(nd[6])))
    with open(path, "w") as fh:
        fh.write("\n".join(out) + "\n")


def read_model(path):
    lines = open(path).read().split("\n")
    pos = 0

    def nxt():
        nonlocal pos
        s = lines[pos]
        pos += 1
        return s.split()

    assert nxt()[0] == "CPAI-MODEL"
    nxt()
    feats = nxt()
    assert feats[2:] == FEATURES, "feature list mismatch"
    nh = int(nxt()[1])
    res = {}
    for _ in range(nh):
        h = int(nxt()[1])
        base = [float(x) for x in nxt()[1:]]
        cm = [float(x) for x in nxt()[1:]]
        rg = [float(x) for x in nxt()[1:]]
        cal = nxt()
        nxt()  # valacc
        nt = int(nxt()[1])
        trees = []
        for _ in range(nt):
            _, k, nn = nxt()
            nodes = []
            for _ in range(int(nn)):
                a = nxt()
                nodes.append((a[0] == "1", int(a[1]), float(a[2]), a[3] == "1", int(a[4]), int(a[5]), float(a[6])))
            trees.append((int(k), nodes))
        res[h] = {"model": TreeModel(base, trees), "class_means": cm, "range": rg, "calib": cal}
    return res
