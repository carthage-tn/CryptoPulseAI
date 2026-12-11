"""
Stock Pulse AI — shared analysis engine (Python side), DAILY bars.

Every formula here is mirrored line-for-line in
app/src/main/java/com/cryptopulse/ai/engine/*.kt
A parity test (ml/make_parity.py + Kotlin EngineParityTest) checks that both
sides give the same features and the same probabilities.

Rules that prevent look-ahead (data leakage):
  * A feature at bar i uses only bars 0..i (closed daily bars only).
  * A label at bar i uses close[i + h]; rows without that future are dropped.
What is predicted: performance of the stock RELATIVE to the market (SPY) over h trading days,
plus the stock's own 80% price range.
"""
import math
import numpy as np

HORIZONS = [21, 63, 126, 252]                   # trading days: ~1, 3, 6, 12 months
CLASSES = ["down", "side", "up"]                # class index 0 (lags market), 1 (in line), 2 (beats market)
MIN_CANDLES = 300                               # warm-up (252-day features + EMA200 settling)

FEATURES = [
    "r1", "r5", "r21", "r63", "r126", "r252",
    "rsi14", "macd", "macd_sig", "macd_hist",
    "d_ema20", "d_ema50", "d_ema200", "ema20_slope5", "ema50_slope10",
    "bb_pctb", "bb_width", "atr14", "stoch14",
    "vol21", "vol63", "vol_ratio", "vratio20", "vtrend",
    "d_hi252", "d_lo252", "d_hi63", "d_lo63",
    "mkt_r5", "mkt_r21", "mkt_r63", "mkt_rsi", "corr63",
    "season_sin", "season_cos",
    "rel21", "rel63", "rel126",
]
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


# ------------------------------------------------------------------ features
def build_features(t, o, h, l, c, v, mkt_close_by_day):
    """
    t: list[int] open time (unix seconds, UTC) of closed DAILY bars, ascending.
    mkt_close_by_day: dict {t // 86400: market (SPY) adjusted close}.
    Returns list of rows (list[float]); a row may contain NaN during warm-up or when the market
    has no bar on that day.
    """
    n = len(c)
    r = log_returns(c)
    e20, e50, e200 = ema(c, 20), ema(c, 50), ema(c, 200)
    e12, e26 = ema(c, 12), ema(c, 26)
    macd = [e12[i] - e26[i] for i in range(n)]
    sig = ema(macd, 9)
    rs = rsi(c, 14)
    at = atr(h, l, c, 14)

    bc = [mkt_close_by_day.get(ti // 86400, NAN) for ti in t]
    br = [NAN] * n
    for i in range(1, n):
        if not (math.isnan(bc[i]) or math.isnan(bc[i - 1])):
            br[i] = math.log(bc[i] / bc[i - 1])
    b_rsi = _rsi_aligned(bc)

    rows = []
    for i in range(n):
        f = [NAN] * len(FEATURES)

        def lr(k):
            return math.log(c[i] / c[i - k]) if i >= k else NAN

        def blr(k):
            if i < k or math.isnan(bc[i]) or math.isnan(bc[i - k]):
                return NAN
            return math.log(bc[i] / bc[i - k])

        f[0], f[1], f[2], f[3], f[4], f[5] = lr(1), lr(5), lr(21), lr(63), lr(126), lr(252)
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

        v21 = std_at(r, i, 21) if i >= 21 else NAN
        v63 = std_at(r, i, 63) if i >= 63 else NAN
        f[19] = v21
        f[20] = v63
        f[21] = v21 / v63 if (not math.isnan(v21) and not math.isnan(v63) and v63 > 0) else NAN
        mv20 = sma_at(v, i, 20)
        mv5 = sma_at(v, i, 5)
        if not math.isnan(mv20):
            f[22] = math.log((v[i] + 1.0) / (mv20 + 1.0))
            f[23] = math.log((mv5 + 1.0) / (mv20 + 1.0))
        if i >= 251:
            f[24] = c[i] / max(h[i - 251:i + 1]) - 1.0
            f[25] = c[i] / min(l[i - 251:i + 1]) - 1.0
        if i >= 62:
            f[26] = c[i] / max(h[i - 62:i + 1]) - 1.0
            f[27] = c[i] / min(l[i - 62:i + 1]) - 1.0

        f[28], f[29], f[30] = blr(5), blr(21), blr(63)
        f[31] = b_rsi[i]
        f[32] = corr_at(r, br, i, 63) if i >= 63 else NAN
        phase = ((t[i] / 86400.0) % 365.2425) / 365.2425
        f[33] = math.sin(2.0 * math.pi * phase)
        f[34] = math.cos(2.0 * math.pi * phase)
        f[35] = f[2] - f[29]
        f[36] = f[3] - f[30]
        f[37] = f[4] - blr(126)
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
def threshold(vol21, h):
    """Excess move (log-return, stock minus market) that counts as out/under-performing over h days."""
    return max(0.01, 0.5 * vol21 * math.sqrt(h))


def label(c_now, c_future, m_now, m_future, thr):
    """2 = beats the market by more than thr, 0 = lags it by more than thr, 1 = in line."""
    r = math.log(c_future / c_now) - math.log(m_future / m_now)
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
