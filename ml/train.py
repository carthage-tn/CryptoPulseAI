"""
Stock Pulse AI — training with purged walk-forward validation (daily bars).

  python ml/train.py                 # real Yahoo Finance data (run by GitHub Actions)
  python ml/train.py --synthetic     # pipeline self-test with fake prices (never shipped)

Predicts the performance of a stock relative to the market (SPY) over 21/63/126/252 trading days,
plus its own 80% price range. Outputs (real mode):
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
MARKET = "SPY"     # the market the stocks are compared against
DAY = 86400

# Liquid US large caps (NYSE + NASDAQ) across all sectors, so one model learns general behaviour.
TICKERS = [
    "AAPL", "MSFT", "NVDA", "GOOGL", "AMZN", "META", "AVGO", "ORCL", "CRM", "ADBE", "CSCO", "INTC", "AMD",
    "QCOM", "TXN", "IBM", "NOW", "INTU", "AMAT", "MU", "JPM", "BAC", "WFC", "C", "GS", "MS", "BLK", "SCHW",
    "AXP", "V", "MA", "PNC", "USB", "JNJ", "UNH", "PFE", "MRK", "ABBV", "LLY", "TMO", "ABT", "BMY", "AMGN",
    "GILD", "MDT", "CVS", "WMT", "COST", "HD", "LOW", "MCD", "SBUX", "NKE", "KO", "PEP", "PG", "TGT", "DIS",
    "NFLX", "BKNG", "F", "GM", "BA", "CAT", "DE", "GE", "HON", "UPS", "FDX", "LMT", "RTX", "MMM", "XOM", "CVX",
    "COP", "SLB", "OXY", "EOG", "NEE", "DUK", "SO", "T", "VZ", "CMCSA", "AMT", "PLD", "LIN", "APD", "SHW",
    "FCX", "NEM", "TSLA", "PYPL", "UBER", "MO", "PM", "CL", "KMB", "GIS", "ADP", "SPGI", "ICE", "CME", "ZTS",
]


# ---- regions: one model per market, each compared against ITS OWN market index ------------------
# "us" is the original model and keeps its file names (model.txt / metrics.json) so nothing changes there.
EUROPE = [
    "ASML.AS", "SAP.DE", "MC.PA", "SIE.DE", "OR.PA", "AIR.PA", "NESN.SW", "AZN.L", "SHEL.L", "HSBA.L", "TTE.PA",
    "SAN.PA", "BNP.PA", "ALV.DE", "DTE.DE", "BAS.DE", "BAYN.DE", "BMW.DE", "MBG.DE", "VOW3.DE", "ADS.DE", "IFX.DE",
    "MUV2.DE", "ENEL.MI", "ISP.MI", "UCG.MI", "ENI.MI", "IBE.MC", "SAN.MC", "BBVA.MC", "ITX.MC", "TEF.MC", "REP.MC",
    "ABI.BR", "INGA.AS", "PHIA.AS", "HEIA.AS", "AD.AS", "RMS.PA", "CS.PA", "DG.PA", "EL.PA", "KER.PA", "SU.PA",
    "GLE.PA", "ORA.PA", "RI.PA", "CAP.PA", "ROG.SW", "NOVN.SW", "UBSG.SW", "ZURN.SW", "ABBN.SW", "GSK.L", "BP.L",
    "ULVR.L", "DGE.L", "RIO.L", "BARC.L", "LLOY.L", "VOD.L", "BATS.L", "NOVO-B.CO", "VOLV-B.ST", "ERIC-B.ST",
]
GULF = [
    "2222.SR", "1120.SR", "1180.SR", "1150.SR", "1010.SR", "1050.SR", "1060.SR", "1140.SR", "1210.SR", "1211.SR",
    "2010.SR", "2020.SR", "2050.SR", "2060.SR", "2080.SR", "2082.SR", "2280.SR", "2290.SR", "2310.SR", "2330.SR",
    "2350.SR", "3010.SR", "3020.SR", "3030.SR", "3040.SR", "4002.SR", "4003.SR", "4013.SR", "4030.SR", "4050.SR",
    "4061.SR", "4190.SR", "4200.SR", "4240.SR", "5110.SR", "7010.SR", "7020.SR", "7030.SR", "8010.SR", "8210.SR",
]
ASIA = [
    "7203.T", "6758.T", "9984.T", "6861.T", "8306.T", "9432.T", "6501.T", "7974.T", "8035.T", "4063.T", "6098.T",
    "9983.T", "4502.T", "6367.T", "7267.T", "8058.T", "8031.T", "2914.T", "4519.T", "6902.T",
    "0700.HK", "9988.HK", "0005.HK", "0941.HK", "1299.HK", "0388.HK", "2318.HK", "0939.HK", "1398.HK", "3690.HK",
    "1810.HK", "0883.HK", "0857.HK", "0001.HK", "0016.HK",
    "RELIANCE.NS", "TCS.NS", "HDFCBANK.NS", "INFY.NS", "ICICIBANK.NS", "HINDUNILVR.NS", "ITC.NS", "SBIN.NS",
    "BHARTIARTL.NS", "KOTAKBANK.NS", "LT.NS", "AXISBANK.NS", "MARUTI.NS", "ASIANPAINT.NS", "TITAN.NS", "WIPRO.NS",
    "ONGC.NS", "NTPC.NS", "SUNPHARMA.NS",
    "005930.KS", "000660.KS", "035420.KS", "051910.KS", "005380.KS", "006400.KS", "035720.KS", "105560.KS",
]
AFRICA = [
    "NPN.JO", "SBK.JO", "FSR.JO", "MTN.JO", "SOL.JO", "AGL.JO", "CFR.JO", "SHP.JO", "BVT.JO", "IMP.JO", "GFI.JO",
    "ANG.JO", "SLM.JO", "VOD.JO", "REM.JO", "NED.JO", "ABG.JO", "DSY.JO", "APN.JO", "GLN.JO", "EXX.JO",
    "COMI.CA", "EAST.CA", "TMGH.CA", "SWDY.CA", "ORWE.CA", "HRHO.CA", "ETEL.CA", "ABUK.CA", "EFIH.CA",
]
# bench: ticker suffix -> market index ("" = default). Index symbols are Yahoo Finance symbols.
REGIONS = {
    "us": dict(tickers=TICKERS, bench={"": "SPY"}, min_symbols=30, model="model.txt", metrics="metrics.json"),
    "europe": dict(tickers=EUROPE, bench={"": "^STOXX50E"}, min_symbols=25, model="model_europe.txt", metrics="metrics_europe.json"),
    "gulf": dict(tickers=GULF, bench={"": "^TASI.SR"}, min_symbols=12, model="model_gulf.txt", metrics="metrics_gulf.json"),
    "asia": dict(tickers=ASIA, bench={".T": "^N225", ".HK": "^HSI", ".NS": "^NSEI", ".KS": "^KS11"},
                 min_symbols=25, model="model_asia.txt", metrics="metrics_asia.json"),
    "africa": dict(tickers=AFRICA, bench={".JO": "^J203.JO", ".CA": "^CASE30"},
                   min_symbols=10, model="model_africa.txt", metrics="metrics_africa.json"),
}


def bench_of(region, sym):
    """The market index a stock is compared against (longest matching suffix wins)."""
    b = REGIONS[region]["bench"]
    for suf in sorted((k for k in b if k), key=len, reverse=True):
        if sym.endswith(suf):
            return b[suf]
    return b[""] if "" in b else None


PARAMS = dict(max_iter=150, learning_rate=0.05, max_leaf_nodes=15, min_samples_leaf=150,
              l2_regularization=1.0, early_stopping=False, random_state=7)
FOLDS = 5
CALIB_EDGES = [0.0, 0.40, 0.45, 0.50, 0.55, 0.60, 0.70, 1.0001]


def log(*a):
    print(time.strftime("%H:%M:%S"), *a, flush=True)


# ---------------------------------------------------------------- data
def load_real(cache_dir, region="us"):
    import yahoo
    cfg = REGIONS[region]
    series = {}
    benches = sorted({bench_of(region, t) for t in cfg["tickers"] if bench_of(region, t)})
    for sym in benches + cfg["tickers"]:
        try:
            bars = yahoo.daily(sym)
        except yahoo.DataError as e:
            log("skip", sym, e)
            continue
        if len(bars) < (1000 if sym in benches else 1500):
            log("skip", sym, "only", len(bars), "bars",
                dt.datetime.fromtimestamp(bars[0][0], dt.timezone.utc).date() if bars else "-", "->",
                dt.datetime.fromtimestamp(bars[-1][0], dt.timezone.utc).date() if bars else "-")
            continue
        series[sym] = bars
        log(sym, len(bars), "bars",
            dt.datetime.fromtimestamp(bars[0][0], dt.timezone.utc).date(), "->",
            dt.datetime.fromtimestamp(bars[-1][0], dt.timezone.utc).date())
        time.sleep(0.3)
    # drop stocks whose market index could not be downloaded
    for t in cfg["tickers"]:
        if t in series and bench_of(region, t) not in series:
            log("drop", t, "(its index %s is missing)" % bench_of(region, t))
            del series[t]
    n_stocks = len([t for t in cfg["tickers"] if t in series])
    if n_stocks < cfg["min_symbols"]:
        raise SystemExit("[%s] only %d stocks downloaded (need %d): no model is trained for this region"
                         % (region, n_stocks, cfg["min_symbols"]))
    return series


def load_synthetic(n=6000, coins=9, seed=1, ar=0.0):
    """Daily fake prices. `ar` > 0 plants a slowly varying drift per stock (a real, learnable effect)."""
    rng = np.random.default_rng(seed)
    t0 = 1_300_000_000 // DAY * DAY + 52200
    series = {}
    mkt = None
    for k in range(coins):
        name = MARKET if k == 0 else "C%d" % k
        sd = 0.008 if k == 0 else 0.014 + 0.004 * k
        r = rng.normal(0, sd, n)
        if ar > 0 and k > 0:
            mu = 0.0
            drift = np.zeros(n)
            for i in range(n):
                mu = 0.98 * mu + rng.normal(0, 0.002 * ar / 0.35)
                drift[i] = mu
            r = r + drift
        if mkt is not None:
            r = r + 0.6 * mkt
        else:
            mkt = r.copy()
        c = 100.0 * np.exp(np.cumsum(r))
        cds = []
        for i in range(n):
            o = c[i - 1] if i else c[0]
            hi = max(o, c[i]) * (1 + abs(rng.normal(0, 0.003)))
            lo = min(o, c[i]) * (1 - abs(rng.normal(0, 0.003)))
            cds.append((t0 + DAY * i, float(o), float(hi), float(lo), float(c[i]), float(rng.uniform(1e6, 1e7))))
        series[name] = cds
    return series


# ------------------------------------------------------------- samples
def build_samples(series, region="us"):
    benches = {b for b in {bench_of(region, s_) for s_ in series} if b}
    mkts = {b: {cd[0] // DAY: cd[4] for cd in series[b]} for b in benches if b in series}
    per_h = {h: {"t": [], "coin": [], "X": [], "y": [], "z": [], "r": []} for h in E.HORIZONS}
    for sym, cds in series.items():
        if sym in benches or bench_of(region, sym) not in mkts:
            continue
        mkt = mkts[bench_of(region, sym)]
        t = [x[0] for x in cds]
        o = [x[1] for x in cds]
        hh = [x[2] for x in cds]
        ll = [x[3] for x in cds]
        c = [x[4] for x in cds]
        v = [x[5] for x in cds]
        rows = E.build_features(t, o, hh, ll, c, v, mkt)
        for h in E.HORIZONS:
            stride = max(1, h // 4)
            d = per_h[h]
            for i in range(E.MIN_CANDLES, len(c) - h, stride):
                f = rows[i]
                if not E.row_ok(f):
                    continue
                m0 = mkt.get(t[i] // DAY)
                m1 = mkt.get(t[i + h] // DAY)
                if m0 is None or m1 is None:
                    continue
                thr = E.threshold(f[19], h)
                d["t"].append(t[i])
                d["coin"].append(sym)
                d["X"].append(f)
                d["y"].append(E.label(c[i], c[i + h], m0, m1, thr))
                r = math.log(c[i + h] / c[i])
                d["r"].append(r)
                d["z"].append(r / (f[19] * math.sqrt(h)) if f[19] > 0 else 0.0)
        log("features", sym)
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
        tr = t + DAY * h * 1.5 < ta       # label known before the test window starts (1.5 calendar days per trading day)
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
    days = len(np.unique(o["t"] // DAY))
    n_eff = max(1.0, days * max(1, h // 4) / h)    # overlapping labels count as one per h days
    se = math.sqrt(max(acc * (1 - acc), 1e-9) / n_eff)
    dirm = pred != 1
    dir_hit = float((pred[dirm] == y[dirm]).mean()) if dirm.any() else None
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
        "days": h, "n": n, "ok": int((pred == y).sum()), "fail": int((pred != y).sum()),
        "accuracy": acc, "baseline": base, "logloss": ll,
        "beats_baseline": bool(acc - base > 2 * se), "se": se, "n_effective": n_eff,
        "direction_hit": dir_hit, "direction_n": int(dirm.sum()),
        "range80_coverage": cover,
        "class_share": [float((y == k).mean()) for k in range(3)],
        "calibration": calib, "coins": coins,
        "test_from": int(o["t"].min()), "test_to": int(o["t"].max()),
    }


# ----------------------------------------------------------------- main
def concat_samples(parts):
    out = {}
    for h in E.HORIZONS:
        out[h] = {k: np.concatenate([p[h][k] for p in parts]) for k in parts[0][h]}
    return out


def compare_europe(a):
    """Europe-only vs pooled (US + Europe) training, both scored on the SAME European test rows."""
    ser_eu = load_real(os.path.join(ROOT, "ml", "data"), "europe")
    smp_eu = build_samples(ser_eu, "europe")
    ser_us = load_real(os.path.join(ROOT, "ml", "data"), "us")
    smp_us = build_samples(ser_us, "us")
    pooled = concat_samples([smp_eu, smp_us])
    eu_names = set(t for t in REGIONS["europe"]["tickers"] if t in ser_eu)
    L = ["# مقارنة تدريب أوروبا: أوروبي فقط مقابل مشترك (أمريكا + أوروبا)", "",
         "كلاهما يُقاس على نفس الأسهم الأوروبية في فترات اختبار لم يرها النموذج (مقارنة بمؤشر أوروبا).", "",
         "| المدة | أوروبي: الدقة | أوروبي: الأساس | مشترك: الدقة | مشترك: الأساس | الأفضل |", "|---|---|---|---|---|---|"]
    for h in E.HORIZONS:
        o1 = walk_forward(smp_eu[h], h)
        o2 = walk_forward(pooled[h], h)
        if o1 is None or o2 is None:
            L.append("| %d | - | - | - | - | لا بيانات كافية |" % h)
            continue
        m = np.array([c in eu_names for c in o2["coin"]])
        o2 = {k: v[m] for k, v in o2.items()}
        s1, s2 = summarize(o1, h), summarize(o2, h)
        m1, m2 = s1["accuracy"] - s1["baseline"], s2["accuracy"] - s2["baseline"]
        best = "أوروبي فقط" if m1 > m2 + 0.005 else ("مشترك" if m2 > m1 + 0.005 else "متقاربان")
        L.append("| %d يوم | %.1f%% | %.1f%% | %.1f%% | %.1f%% | %s |" % (
            h, 100 * s1["accuracy"], 100 * s1["baseline"], 100 * s2["accuracy"], 100 * s2["baseline"], best))
    L += ["", "«الأساس» = تخمين الصنف الأكثر تكراراً دائماً. المعيار هو الفرق بين الدقة والأساس لا الدقة وحدها. "
          "عدد حالات الاختبار يختلف قليلاً بين الطريقتين لأن فترات الاختبار تتبع كل مجموعة تدريب."]
    path = os.path.join(ROOT, "ml", "COMPARE_EUROPE.md")
    open(path, "w").write("\n".join(L) + "\n")
    log("compare report written")
    print("\n".join(L))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--synthetic", action="store_true")
    ap.add_argument("--signal", type=float, default=0.0, help="synthetic only: planted AR(1) momentum")
    ap.add_argument("--out", default=ASSETS)
    ap.add_argument("--region", default="us", choices=sorted(REGIONS))
    ap.add_argument("--pool-us", action="store_true", help="train this region together with the US stocks")
    ap.add_argument("--compare-europe", action="store_true", help="only write ml/COMPARE_EUROPE.md")
    a = ap.parse_args()
    if a.compare_europe:
        compare_europe(a)
        return
    if a.synthetic and os.path.abspath(a.out) == os.path.abspath(ASSETS):
        raise SystemExit("refusing to write a synthetic model into the app")
    region = a.region
    cfg = REGIONS[region]

    if a.synthetic:
        series = load_synthetic(ar=a.signal)
        samples = build_samples(series, "us")
        market_name = MARKET
    else:
        series = load_real(os.path.join(ROOT, "ml", "data"), region)
        samples = build_samples(series, region)
        market_name = ", ".join(sorted(set(b for b in (bench_of(region, t) for t in series) if b)))
        if a.pool_us and region != "us":
            ser_us = load_real(os.path.join(ROOT, "ml", "data"), "us")
            samples = concat_samples([samples, build_samples(ser_us, "us")])
            series = dict(series)
            series.update({k: v for k, v in ser_us.items() if k not in series})
    bench_syms = {b for b in (bench_of(region, k) for k in series) if b}
    stocks = sorted(k for k in series if k not in bench_syms and not k.startswith("^") and k != MARKET)
    blocks, metrics = [], {"horizons": [], "coins_used": stocks, "synthetic": a.synthetic,
                           "trained": dt.datetime.now(dt.timezone.utc).strftime("%Y-%m-%d %H:%M UTC"),
                           "market": market_name, "region": region,
                           "method": "HistGradientBoosting (LightGBM-style GBDT), pooled stocks of region '%s', "
                                     "daily bars, label = performance vs %s over h trading days, "
                                     "purged expanding walk-forward, %d folds; %d price/market features (no fundamentals yet)"
                                     % (region + ("+us" if a.pool_us and region != "us" else ""), market_name, FOLDS, len(E.FEATURES))}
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
                       "val_beats": bool(s["beats_baseline"]) if s else False})
        if s:
            metrics["horizons"].append(s)
            log("h=%d ACC=%.3f BASE=%.3f beats=%s cover80=%.2f" % (h, s["accuracy"], s["baseline"],
                                                                     s["beats_baseline"], s["range80_coverage"]))
    os.makedirs(a.out, exist_ok=True)
    E.write_model(os.path.join(a.out, cfg["model"]), blocks, metrics)
    with open(os.path.join(a.out, cfg["metrics"]), "w") as fh:
        json.dump(metrics, fh, ensure_ascii=False, indent=1)
    if not a.synthetic:
        rep = "REPORT.md" if region == "us" else "REPORT_%s.md" % region
        write_report(metrics, os.path.join(ROOT, "ml", rep))
    log("done", region)


def write_report(m, path):
    L = ["# Stock Pulse AI — تقرير الاختبار (Walk-forward)", "",
         "تاريخ التدريب: %s  " % m["trained"], "الأسهم (%d): %s  " % (len(m["coins_used"]), ", ".join(m["coins_used"])),
         "الطريقة: %s" % m["method"], "",
         "| المدة | الدقة | خط الأساس | يتفوّق؟ | عدد الاختبارات | تغطية المدى 80% |", "|---|---|---|---|---|---|"]
    for s in m["horizons"]:
        L.append("| %d يوم تداول | %.1f%% | %.1f%% | %s | %d | %.0f%% |" % (
            s["days"], 100 * s["accuracy"], 100 * s["baseline"], "نعم" if s["beats_baseline"] else "لا",
            s["n"], 100 * s["range80_coverage"]))
    L += ["", "الصنف المتوقَّع هو أداء السهم مقابل السوق (SPY): يتفوّق / مماثل / يتأخر. "
          "«خط الأساس» = توقّع الصنف الأكثر تكراراً في بيانات التدريب دائماً. "
          "«يتفوّق» = الفرق أكبر من ضعف الخطأ المعياري مع احتساب تداخل الفترات."]
    open(path, "w").write("\n".join(L) + "\n")


if __name__ == "__main__":
    main()
