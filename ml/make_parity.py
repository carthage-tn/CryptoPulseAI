"""
Writes app/src/test/resources/parity/*: candles (with gaps), a small test model,
and the features + probabilities Python computes. The Kotlin unit test
EngineParityTest must reproduce them, proving the phone runs the same math.
"""
import os
import sys

import numpy as np
from sklearn.ensemble import HistGradientBoostingClassifier

sys.path.insert(0, os.path.dirname(__file__))
import engine as E  # noqa: E402
import train as T  # noqa: E402

OUT = os.path.join(T.ROOT, "app", "src", "test", "resources", "parity")


def main():
    os.makedirs(OUT, exist_ok=True)
    s = T.load_synthetic(n=900, coins=2, seed=42, ar=0.2)
    btc, coin = s["BTC"], s["C1"]
    rng = np.random.default_rng(3)
    drop = set(rng.choice(np.arange(300, 880), 12, replace=False).tolist())   # create gaps
    coin_raw = [cd for i, cd in enumerate(coin) if i not in drop]
    btc_raw = [cd for i, cd in enumerate(btc) if i not in (500, 501)]
    with open(os.path.join(OUT, "candles.csv"), "w") as fh:
        for name, cds in (("BTC", btc_raw), ("COIN", coin_raw)):
            for cd in cds:
                fh.write("%s,%d,%s,%s,%s,%s,%s\n" % ((name, cd[0]) + tuple(repr(float(x)) for x in cd[1:])))
    coin_f = E.fill_gaps(coin_raw)
    btc_f = E.fill_gaps(btc_raw)
    btc_map = {cd[0]: cd[4] for cd in btc_f}
    cols = list(zip(*coin_f))
    # funding settlements every 8h, starting mid-way (so has_fund flips 0 -> 1), with one 20h hole
    frng = np.random.default_rng(11)
    f0 = coin_f[300][0] // 28800 * 28800
    fund = []
    for k in range(0, (coin_f[-1][0] - f0) // 28800 + 2):
        ts = f0 + 28800 * k
        if 60 <= k <= 62:
            continue
        fund.append((int(ts), float(frng.normal(0.0001, 0.0002))))
    with open(os.path.join(OUT, "funding.csv"), "w") as fh:
        for ts, r in fund:
            fh.write("%d,%s\n" % (ts, repr(r)))
    rows = E.build_features(list(cols[0]), list(cols[1]), list(cols[2]), list(cols[3]),
                            list(cols[4]), list(cols[5]), btc_map, fund)
    with open(os.path.join(OUT, "features.csv"), "w") as fh:
        fh.write("%d\n" % len(rows))
        for f in rows:
            fh.write(",".join(repr(float(x)) for x in f) + "\n")

    # small model trained on these features (only to test evaluation)
    blocks = []
    X = np.array([f for f in rows if E.row_ok(f)])
    for h in E.HORIZONS:
        y = np.array([i % 3 for i in range(len(X))])
        y = np.where(X[:, 0] > 0.004, 2, np.where(X[:, 0] < -0.004, 0, y))
        clf = HistGradientBoostingClassifier(max_iter=12, max_leaf_nodes=7, early_stopping=False,
                                             random_state=h).fit(X, y)
        tm = E.tree_model_from_sklearn(clf)
        blocks.append({"h": h, "model": tm, "class_means": [-1.1, 0.02, 1.05], "q_lo": -1.3, "q_hi": 1.25,
                       "calib_edges": T.CALIB_EDGES, "calib_acc": [0.3, 0.35, 0.4, 0.45, 0.5, 0.55, -1],
                       "calib_n": [10, 50, 60, 70, 80, 90, 0], "val_acc": 0.41, "val_base": 0.38})
    E.write_model(os.path.join(OUT, "model.txt"), blocks, {"trained": "parity"})
    m = E.read_model(os.path.join(OUT, "model.txt"))
    with open(os.path.join(OUT, "proba.csv"), "w") as fh:
        for i in range(len(rows) - 40, len(rows)):
            if not E.row_ok(rows[i]):
                continue
            for h in E.HORIZONS:
                p = m[h]["model"].proba(rows[i])
                fh.write("%d,%d,%s\n" % (i, h, ",".join(repr(x) for x in p)))
    print("parity files written:", len(rows), "rows")


if __name__ == "__main__":
    main()
