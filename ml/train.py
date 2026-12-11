"""
Crypto Pulse AI — training with purged walk-forward validation.

  python ml/train.py                 # real Gate.io data (run by GitHub Actions)
  python ml/train.py --synthetic     # pipeline self-test with fake prices (never shipped)

Outputs (real mode):
  app/src/main/assets/model.txt      tree model the app runs on the phone
  app/src/main/assets/metrics.json   honest out-of-sample results shown in the app
  ml/REPORT.md                       readable report
"""
import argparse
import datetime as dt
import json
import math
import os
import sys
import time

import numpy as np
from sklearn.ensemble import HistGradientBoostingClassifier

sys.path.insert(0, os.path.dirname(__file__))
import engine as E  # noqa: E402

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ASSETS = os.path.join(ROOT, "app", "src", "main", "assets")
FUND_COVER = {}   # coin -> share of its candle history that has funding data
FUNDING = {}      # coin -> ascending [(unix_time, funding_rate)], filled by load_real

# The app's home list + liquid coins, so one model learns general behaviour.
COINS = ["BTC", "ETH", "SOL", "SWEAT", "PEIPEI", "SAND", "LCAT", "WING",
         "XRP", "DOGE", "ADA", "BNB", "LINK", "AVAX", "DOT", "LTC", "TRX", "NEAR",
         "PEPE", "SHIB", "ARB", "OP", "SUI", "APT", "FIL", "ATOM", "UNI", "TON",
         "XLM", "BCH", "ETC", "ICP", "AAVE", "INJ", "ALGO", "HBAR", "RUNE", "GRT", "IMX", "MKR"]

PARAMS = dict(max_iter=150, learning_rate=0.05, max_leaf_nodes=15, min_samples_leaf=150,
              l2_regularization=1.0, early_stopping=False, random_state=7)
FOLDS = 5
CALIB_EDGES = [0.0, 0.40, 0.45, 0.50, 0.55, 0.60, 0.70, 1.0001]


def log(*a):
    print(time.strftime("%H:%M:%S"), *a, flush=True)


# ---------------------------------------------------------------- data
def load_real(cache_dir):
    import gate
    os.makedirs(cache_dir, exist_ok=True)
    tradable = set()
    try:
        for p in gate.currency_pairs():
            if p.get("quote") == "USDT" and p.get("trade_status") == "tradable":
                tradable.add(p.get("base"))
    except gate.GateError as e:
        log("currency_pairs failed:", e)
    series = {}
    for coin in COINS:
        if tradable and coin not in tradable:
            log("skip", coin, "(not tradable on Gate.io)")
            continue
        try:
            cds = gate.candles_1h(coin + "_USDT")
        except gate.GateError as e:
            log("skip", coin, e)
            continue
        if len(cds) < 1000:
            log("skip", coin, "only", len(cds), "candles")
            continue
        series[coin] = E.fill_gaps(cds)
        fh = gate.funding_history(coin)
        if len(fh) >= 3:
            FUNDING[coin] = fh
            cover = sum(1 for cd in series[coin] if cd[0] >= fh[0][0]) / len(series[coin])
            FUND_COVER[coin] = cover
            log(coin, "funding settlements:", len(fh), "from",
                dt.datetime.fromtimestamp(fh[0][0], dt.timezone.utc).date(),
                "= covers %.0f%% of its candle history" % (100 * cover))
        else:
            log(coin, "no funding history (no perpetual): trained without funding")
        log(coin, len(series[coin]), "candles",
            dt.datetime.fromtimestamp(series[coin][0][0], dt.timezone.utc).date(), "->",
            dt.datetime.fromtimestamp(series[coin][-1][0], dt.timezone.utc).date())
    if "BTC" not in series:
        raise SystemExit("BTC data is required (Gate.io not reachable?)")
    return series


def load_synthetic(n=3000, coins=6, seed=1, ar=0.0):
    rng = np.random.default_rng(seed)
    t0 = 1_700_000_000 // 3600 * 3600
    series = {}
    btc = None
    for k in range(coins):
        name = "BTC" if k == 0 else "C%d" % k
        r = rng.normal(0, 0.006 + 0.004 * k, n)
        for i in range(1, n):          # optional planted momentum (positive control)
            r[i] += ar * r[i - 1]
        if btc is not None:
            r = r + 0.5 * btc
        else:
            btc = r.copy()
        c = 100.0 * np.exp(np.cumsum(r))
        cds = []
        for i in range(n):
            o = c[i - 1] if i else c[0]
            hi = max(o, c[i]) * (1 + abs(rng.normal(0, 0.002)))
            lo = min(o, c[i]) * (1 - abs(rng.normal(0, 0.002)))
            cds.append((t0 + 3600 * i, float(o), float(hi), float(lo), float(c[i]), float(rng.uniform(1e5, 1e6))))
        series[name] = cds
    return series


# ------------------------------------------------------------- samples
def build_samples(series):
    btc_map = {cd[0]: cd[4] for cd in series["BTC"]}
    per_h = {h: {"t": [], "coin": [], "X": [], "y": [], "z": [], "r": []} for h in E.HORIZONS}
    for coin, cds in series.items():
        t = [x[0] for x in cds]
        o = [x[1] for x in cds]
        hh = [x[2] for x in cds]
        ll = [x[3] for x in cds]
        c = [x[4] for x in cds]
        v = [x[5] for x in cds]
        rows = E.build_features(t, o, hh, ll, c, v, btc_map, FUNDING.get(coin))
        for h in E.HORIZONS:
            stride = max(1, h // 4)
            d = per_h[h]
            for i in range(E.MIN_CANDLES, len(c) - h, stride):
                f = rows[i]
                if not E.row_ok(f) or t[i + h] != t[i] + 3600 * h:
                    continue
                thr = E.threshold(f[19], h)
                d["t"].append(t[i])
                d["coin"].append(coin)
                d["X"].append(f)
                d["y"].append(E.label(c[i], c[i + h], thr))
                r = math.log(c[i + h] / c[i])
                d["r"].append(r)
                d["z"].append(r / (f[19] * math.sqrt(h)) if f[19] > 0 else 0.0)
        log("features", coin)
    out = {}
    for h, d in per_h.items():
        out[h] = {k: np.asarray(v) for k, v in d.items()}
        out[h]["X"] = np.asarray(d["X"], dtype=np.float64)
    return out


# --------------------------------------------------------- walk-forward
def fit(X, y):
    clf = HistGradientBoostingClassifier(**PARAMS)
    clf.fit(X, y)
    return clf


def walk_forward(d, h):
    t = d["t"]
    tmin, tmax = t.min(), t.max()
    start = tmin + 0.5 * (tmax - tmin)
    edges = np.linspace(start, tmax + 1, FOLDS + 1)
    oos = {"p": [], "y": [], "z": [], "r": [], "coin": [], "t": [], "base": [], "qlo": [], "qhi": []}
    for k in range(FOLDS):
        ta, tb = edges[k], edges[k + 1]
        tr = t + 3600 * h < ta            # label known before the test window starts
        te = (t >= ta) & (t < tb)
        if tr.sum() < 2000 or te.sum() < 50:
            continue
        ytr = d["y"][tr]
        if len(np.unique(ytr)) < 3:
            continue
        clf = fit(d["X"][tr], ytr)
        p = clf.predict_proba(d["X"][te])
        maj = np.bincount(ytr, minlength=3).argmax()
        qlo, qhi = np.quantile(d["z"][tr], [0.1, 0.9])
        oos["p"].append(p)
        oos["y"].append(d["y"][te])
        oos["z"].append(d["z"][te])
        oos["r"].append(d["r"][te])
        oos["coin"].append(d["coin"][te])
        oos["t"].append(t[te])
        oos["base"].append(np.full(te.sum(), maj))
        oos["qlo"].append(np.full(te.sum(), qlo))
        oos["qhi"].append(np.full(te.sum(), qhi))
        log("h=%d fold %d train=%d test=%d acc=%.3f base=%.3f" % (
            h, k, tr.sum(), te.sum(), (p.argmax(1) == d["y"][te]).mean(), (maj == d["y"][te]).mean()))
    if not oos["p"]:
        return None
    return {k: np.concatenate(v) for k, v in oos.items()}


def summarize(o, h):
    p, y = o["p"], o["y"]
    pred = p.argmax(1)
    n = len(y)
    acc = float((pred == y).mean())
    base = float((o["base"] == y).mean())
    eps = 1e-12
    ll = float(-np.mean(np.log(p[np.arange(n), y] + eps)))
    hours = len(np.unique(o["t"]))
    n_eff = max(1.0, hours * max(1, h // 4) / h)   # overlapping labels count as one per h hours
    se = math.sqrt(max(acc * (1 - acc), 1e-9) / n_eff)
    dirm = pred != 1
    dir_hit = float(((pred[dirm] == 2) & (o["r"][dirm] > 0) | (pred[dirm] == 0) & (o["r"][dirm] < 0)).mean()) if dirm.any() else None
    cover = float(((o["z"] >= o["qlo"]) & (o["z"] <= o["qhi"])).mean())
    calib = []
    top = p.max(1)
    for a, b in zip(CALIB_EDGES[:-1], CALIB_EDGES[1:]):
        m = (top >= a) & (top < b)
        calib.append({"from": a, "to": min(b, 1.0), "n": int(m.sum()),
                      "acc": float((pred[m] == y[m]).mean()) if m.any() else None})
    coins = {}
    for c in np.unique(o["coin"]):
        m = o["coin"] == c
        coins[str(c)] = {"n": int(m.sum()), "ok": int((pred[m] == y[m]).sum()),
                         "acc": float((pred[m] == y[m]).mean()),
                         "base": float((o["base"][m] == y[m]).mean())}
    return {
        "hours": h, "n": n, "ok": int((pred == y).sum()), "fail": int((pred != y).sum()),
        "accuracy": acc, "baseline": base, "logloss": ll,
        "beats_baseline": bool(acc - base > 2 * se), "se": se, "n_effective": n_eff,
        "direction_hit": dir_hit, "direction_n": int(dirm.sum()),
        "range80_coverage": cover,
        "class_share": [float((y == k).mean()) for k in range(3)],
        "calibration": calib, "coins": coins,
        "test_from": int(o["t"].min()), "test_to": int(o["t"].max()),
    }


# ----------------------------------------------------------------- main
def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--synthetic", action="store_true")
    ap.add_argument("--signal", type=float, default=0.0, help="synthetic only: planted AR(1) momentum")
    ap.add_argument("--out", default=ASSETS)
    a = ap.parse_args()
    if a.synthetic and os.path.abspath(a.out) == os.path.abspath(ASSETS):
        raise SystemExit("refusing to write a synthetic model into the app")

    series = load_synthetic(ar=a.signal) if a.synthetic else load_real(os.path.join(ROOT, "ml", "data"))
    samples = build_samples(series)
    blocks, metrics = [], {"horizons": [], "coins_used": sorted(series), "synthetic": a.synthetic,
                           "trained": dt.datetime.now(dt.timezone.utc).strftime("%Y-%m-%d %H:%M UTC"),
                           "method": "HistGradientBoosting (LightGBM-style GBDT), pooled coins, "
                                     "purged expanding walk-forward, %d folds; %d features incl. perpetual funding (coins with funding: %s; funding covers %.0f%% of their history on average)"
                                     % (FOLDS, len(E.FEATURES), ", ".join(sorted(FUNDING)) or "none",
                                        100 * sum(FUND_COVER.values()) / max(1, len(FUND_COVER)))}
    for h in E.HORIZONS:
        d = samples[h]
        log("horizon", h, "samples", len(d["y"]))
        o = walk_forward(d, h)
        s = summarize(o, h) if o is not None else None
        clf = fit(d["X"], d["y"])
        tm = E.tree_model_from_sklearn(clf)
        # self-check: our exported evaluator must equal scikit-learn exactly
        idx = np.linspace(0, len(d["y"]) - 1, min(2000, len(d["y"]))).astype(int)
        ref = clf.predict_proba(d["X"][idx])
        mine = np.array([tm.proba(list(x)) for x in d["X"][idx]])
        err = float(np.abs(ref - mine).max())
        if err > 1e-9:
            raise SystemExit("exported model differs from scikit-learn (%.3g)" % err)
        cm = [float(d["z"][d["y"] == k].mean()) if (d["y"] == k).any() else 0.0 for k in range(3)]
        qlo, qhi = np.quantile(d["z"], [0.1, 0.9])
        cal = s["calibration"] if s else [{"acc": None, "n": 0}] * (len(CALIB_EDGES) - 1)
        blocks.append({"h": h, "model": tm, "class_means": cm, "q_lo": float(qlo), "q_hi": float(qhi),
                       "calib_edges": CALIB_EDGES, "calib_acc": [c["acc"] if c["acc"] is not None else -1 for c in cal],
                       "calib_n": [c["n"] for c in cal],
                       "val_acc": s["accuracy"] if s else -1, "val_base": s["baseline"] if s else -1,
                       "val_beats": bool(s["beats_baseline"]) if s else True})
        if s:
            metrics["horizons"].append(s)
            log("h=%d ACC=%.3f BASE=%.3f beats=%s cover80=%.2f" % (h, s["accuracy"], s["baseline"],
                                                                     s["beats_baseline"], s["range80_coverage"]))
    os.makedirs(a.out, exist_ok=True)
    E.write_model(os.path.join(a.out, "model.txt"), blocks, metrics)
    with open(os.path.join(a.out, "metrics.json"), "w") as fh:
        json.dump(metrics, fh, ensure_ascii=False, indent=1)
    if not a.synthetic:
        write_report(metrics, os.path.join(ROOT, "ml", "REPORT.md"))
    log("done")


def write_report(m, path):
    L = ["# Crypto Pulse AI — تقرير الاختبار (Walk-forward)", "",
         "تاريخ التدريب: %s  " % m["trained"], "العملات: %s  " % ", ".join(m["coins_used"]),
         "الطريقة: %s" % m["method"], "",
         "| المدة | الدقة | خط الأساس | يتفوّق؟ | عدد الاختبارات | تغطية المدى 80% |", "|---|---|---|---|---|---|"]
    for s in m["horizons"]:
        L.append("| %d ساعة | %.1f%% | %.1f%% | %s | %d | %.0f%% |" % (
            s["hours"], 100 * s["accuracy"], 100 * s["baseline"], "نعم" if s["beats_baseline"] else "لا",
            s["n"], 100 * s["range80_coverage"]))
    L += ["", "«خط الأساس» = توقّع الصنف الأكثر تكراراً في بيانات التدريب دائماً. "
          "«يتفوّق» = الفرق أكبر من ضعف الخطأ المعياري مع احتساب تداخل الفترات."]
    open(path, "w").write("\n".join(L) + "\n")


if __name__ == "__main__":
    main()
