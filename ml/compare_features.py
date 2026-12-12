"""Does adding market-wide (VIX, interest rate) and company (fundamentals) inputs help?

Same walk-forward test as the real model: train on the past, score on later periods the model never saw.
All variants are scored on EXACTLY the same rows. Fundamentals are point-in-time: a number is used only
from the date the company filed it with the SEC. Writes ml/COMPARE_FEATURES.md. Never touches the app's model.
"""
import bisect
import datetime as dt
import json
import math
import os
import sys
import time
import urllib.request

import numpy as np

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import engine as E
import train as T

DAY = 86400
SEC_UA = {"User-Agent": "StockPulseAI research carthage-tn@users.noreply.github.com", "Accept-Encoding": "identity"}
NAN = float("nan")

MACRO_NAMES = ["vix", "vix_chg21", "rate10y", "rate_chg63"]
FUND_NAMES = ["net_margin", "debt_to_equity", "pe", "rev_growth"]

TAGS = {
    "rev": ["Revenues", "RevenueFromContractWithCustomerExcludingAssessedTax", "SalesRevenueNet",
            "RevenueFromContractWithCustomerIncludingAssessedTax"],
    "ni": ["NetIncomeLoss"],
    "eps": ["EarningsPerShareDiluted", "EarningsPerShareBasic"],
    "eq": ["StockholdersEquity"],
    "liab": ["Liabilities"],
    "lse": ["LiabilitiesAndStockholdersEquity"],
}


def log(*a):
    T.log(*a)


# ------------------------------------------------------------------ macro (VIX, 10-year rate)
class Daily:
    """Value of a daily series as of a day (last known close on or before it)."""
    def __init__(self, bars):
        self.d = [b[0] // DAY for b in bars]
        self.v = [b[4] for b in bars]

    def at(self, day, back=0):
        i = bisect.bisect_right(self.d, day) - 1 - back
        return self.v[i] if 0 <= i < len(self.v) else NAN


def macro_features(t, vix, rate):
    out = np.full((len(t), 4), NAN)
    for j, ts in enumerate(t):
        day = int(ts) // DAY
        v, v21 = vix.at(day), vix.at(day, 21)
        r, r63 = rate.at(day), rate.at(day, 63)
        out[j, 0] = v
        out[j, 1] = (v / v21 - 1.0) if v21 and v21 == v21 and v21 > 0 else NAN
        out[j, 2] = r
        out[j, 3] = (r - r63) if r63 == r63 else NAN
    return out


# ------------------------------------------------------------------ fundamentals (SEC, point in time)
def _get_json(url):
    for a in range(3):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers=SEC_UA), timeout=40) as r:
                return json.loads(r.read().decode("utf-8", "replace"))
        except Exception as e:
            last = e
            time.sleep(2 * (a + 1))
    raise RuntimeError("%s: %s" % (url, last))


def parse_annual(facts):
    """-> {metric: [(end_day, filed_day, value)] sorted by end}, annual (10-K) values, first filing wins."""
    gaap = (facts.get("facts") or {}).get("us-gaap") or {}
    out = {}
    for m, names in TAGS.items():
        by_end = {}
        for name in names:
            node = gaap.get(name)
            if not node:
                continue
            for unit, rows in (node.get("units") or {}).items():
                if unit not in ("USD", "USD/shares"):
                    continue
                for r in rows:
                    if r.get("fp") != "FY" or not str(r.get("form", "")).startswith("10-K"):
                        continue
                    try:
                        end = dt.date.fromisoformat(r["end"]).toordinal()
                        filed = dt.date.fromisoformat(r["filed"]).toordinal()
                        val = float(r["val"])
                    except (KeyError, ValueError, TypeError):
                        continue
                    if m in ("rev", "ni") and "start" in r:
                        try:     # keep only full-year durations
                            span = end - dt.date.fromisoformat(r["start"]).toordinal()
                            if not 340 <= span <= 380:
                                continue
                        except ValueError:
                            continue
                    old = by_end.get(end)
                    if old is None or filed < old[0]:
                        by_end[end] = (filed, val)
        out[m] = sorted((e, f, v) for e, (f, v) in by_end.items())
    return out


EPOCH_ORD = dt.date(1970, 1, 1).toordinal()


def _asof(rows, day_ord):
    """latest annual row filed on or before day_ord -> (end, val), and the row about one year earlier."""
    cur = None
    for e, f, v in rows:
        if f <= day_ord and (cur is None or e > cur[0]):
            cur = (e, v)
    if cur is None:
        return None, None
    prev = None
    for e, f, v in rows:
        if f <= day_ord and 300 <= cur[0] - e <= 430:
            prev = (e, v)
    return cur, prev


def fund_features(ann, t, prices):
    """prices: {day: close}. One row of 4 features per timestamp."""
    out = np.full((len(t), 4), NAN)
    for j, ts in enumerate(t):
        day = int(ts) // DAY
        d_ord = day + EPOCH_ORD
        rev, rev0 = _asof(ann.get("rev", []), d_ord)
        ni, _ = _asof(ann.get("ni", []), d_ord)
        eps, _ = _asof(ann.get("eps", []), d_ord)
        eq, _ = _asof(ann.get("eq", []), d_ord)
        li, _ = _asof(ann.get("liab", []), d_ord)
        if li is None:
            lse, _ = _asof(ann.get("lse", []), d_ord)
            if lse is not None and eq is not None:
                li = (lse[0], lse[1] - eq[1])
        if rev and ni and rev[1] > 0:
            out[j, 0] = ni[1] / rev[1]
        if li and eq and eq[1] > 0:
            out[j, 1] = li[1] / eq[1]
        px = prices.get(day)
        if px and eps and eps[1] > 0:
            out[j, 2] = px / eps[1]
        if rev and rev0 and rev0[1] > 0:
            out[j, 3] = rev[1] / rev0[1] - 1.0
    return out


def load_facts(tickers):
    try:
        cmap = _get_json("https://www.sec.gov/files/company_tickers.json")
    except Exception as e:
        log("SEC ticker list failed:", e)
        return {}
    cik = {v["ticker"].upper(): int(v["cik_str"]) for v in cmap.values()}
    res = {}
    for s in tickers:
        c = cik.get(s.upper().replace("-", "."))
        if c is None:
            c = cik.get(s.upper())
        if c is None:
            log("no CIK for", s)
            continue
        try:
            res[s] = parse_annual(_get_json("https://data.sec.gov/api/xbrl/companyfacts/CIK%010d.json" % c))
            log("fundamentals", s, {k: len(v) for k, v in res[s].items()})
        except Exception as e:
            log("fundamentals failed", s, e)
        time.sleep(0.2)
    return res


# ------------------------------------------------------------------ experiment
def run(series, smp, vix, rate, facts):
    prices = {s: {b[0] // DAY: b[4] for b in bars} for s, bars in series.items()}
    L = ["# هل تفيد VIX والفائدة والأساسيات النموذج؟", "",
         "نفس اختبار النموذج الحقيقي: تدريب على الماضي ثم قياس على فترات لم يرها. كل النسخ تُقاس على **نفس الصفوف**.",
         "الأساسيات «نقطة في الزمن»: لا يُستعمل رقم قبل تاريخ إيداعه لدى SEC (أسهم أمريكية فقط).", "",
         "المعيار: الفرق بين الدقة وتخمين الصنف الأكثر تكراراً، و«الخطأ اللوغاريتمي» (أقل = أفضل). "
         "نقول «يفيد» فقط إذا زادت الدقة عن النسخة الأساسية بأكثر من ضعف الخطأ المعياري **و** نقص الخطأ اللوغاريتمي.", "",
         "| المدة | النسخة | الدقة | الأساس | الدقة−الأساس | الخطأ اللوغاريتمي | الحكم |", "|---|---|---|---|---|---|---|"]
    verdicts = []
    for h in E.HORIZONS:
        d = smp[h]
        n = len(d["t"])
        mac = macro_features(d["t"], vix, rate) if vix is not None else np.full((n, 4), NAN)
        fund = np.full((n, 4), NAN)
        coins = d["coin"]
        for c in np.unique(coins):
            m = coins == c
            if c in facts:
                fund[m] = fund_features(facts[c], d["t"][m], prices.get(str(c), {}))
        variants = [("الأساسية (38 مؤشراً)", d["X"])]
        if vix is not None:
            variants.append(("+ VIX والفائدة", np.hstack([d["X"], mac])))
        if facts:
            variants.append(("+ الأساسيات", np.hstack([d["X"], fund])))
        if vix is not None and facts:
            variants.append(("+ الكل", np.hstack([d["X"], mac, fund])))
        base_s = None
        for name, X in variants:
            dd = dict(d)
            dd["X"] = X
            o = T.walk_forward(dd, h)
            if o is None:
                L.append("| %d يوم | %s | - | - | - | - | لا بيانات كافية |" % (h, name))
                continue
            s = T.summarize(o, h)
            if base_s is None:
                base_s = s
                verdict = "مرجع"
            else:
                gain = s["accuracy"] - base_s["accuracy"]
                better = gain > 2 * s["se"] and s["logloss"] < base_s["logloss"]
                verdict = "يفيد" if better else ("لا يفيد" if gain <= 0 or s["logloss"] >= base_s["logloss"] else "فرق غير مؤكد")
                verdicts.append((h, name, verdict))
            L.append("| %d يوم | %s | %.1f%% | %.1f%% | %+.1f | %.4f | %s |" % (
                h, name, 100 * s["accuracy"], 100 * s["baseline"], 100 * (s["accuracy"] - s["baseline"]),
                s["logloss"], verdict))
    helped = [v for v in verdicts if v[2] == "يفيد"]
    L += ["", "## الخلاصة",
          ("أفادت: " + "، ".join("%s عند %d يوم" % (n, h) for h, n, _ in helped) + ". "
           "تحتاج إلى تأكيد قبل إدخالها في النموذج الحقيقي.") if helped else
          "لم تُثبت أي إضافة فائدة واضحة. لذلك لا نغيّر النموذج الحالي."]
    path = os.path.join(T.ROOT, "ml", "COMPARE_FEATURES.md")
    open(path, "w").write("\n".join(L) + "\n")
    print("\n".join(L))
    log("report written")


def main():
    import yahoo
    series = T.load_real(os.path.join(T.ROOT, "ml", "data"), "us")
    smp = T.build_samples(series, "us")
    try:
        vix = Daily(yahoo.daily("^VIX"))
        rate = Daily(yahoo.daily("^TNX"))
        log("macro ok")
    except Exception as e:
        log("macro failed:", e)
        vix = rate = None
    facts = load_facts([s for s in T.TICKERS if s in series and s != T.MARKET])
    log("fundamentals for", len(facts), "stocks")
    run(series, smp, vix, rate, facts)


if __name__ == "__main__":
    main()
