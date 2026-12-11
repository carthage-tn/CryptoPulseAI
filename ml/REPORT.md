# Crypto Pulse AI — تقرير الاختبار (Walk-forward)

تاريخ التدريب: 2026-12-11 14:15 UTC  
العملات: AAVE, ADA, ALGO, APT, ARB, ATOM, AVAX, BCH, BNB, BTC, DOGE, DOT, ETC, ETH, FIL, GRT, HBAR, ICP, IMX, INJ, LINK, LTC, NEAR, OP, PEIPEI, PEPE, RUNE, SAND, SHIB, SOL, SUI, TRX, UNI, XLM, XRP  
الطريقة: HistGradientBoosting (LightGBM-style GBDT), pooled coins, purged expanding walk-forward, 5 folds; 45 features incl. perpetual funding (coins with funding: AAVE, ADA, ALGO, APT, ARB, ATOM, AVAX, BCH, BNB, BTC, DOGE, DOT, ETC, ETH, FIL, GRT, HBAR, ICP, IMX, INJ, LINK, LTC, NEAR, OP, PEPE, RUNE, SAND, SHIB, SOL, SUI, TRX, UNI, XLM, XRP; funding covers 64% of their history on average)

| المدة | الدقة | خط الأساس | يتفوّق؟ | عدد الاختبارات | تغطية المدى 80% |
|---|---|---|---|---|---|
| 1 ساعة | 47.6% | 47.4% | لا | 153615 | 80% |
| 3 ساعة | 45.9% | 45.7% | لا | 153580 | 81% |
| 6 ساعة | 44.7% | 44.9% | لا | 153545 | 81% |
| 12 ساعة | 42.9% | 44.2% | لا | 51170 | 82% |
| 24 ساعة | 42.0% | 43.0% | لا | 25550 | 81% |
| 72 ساعة | 42.4% | 41.4% | لا | 8470 | 80% |
| 168 ساعة | 40.3% | 39.7% | لا | 3605 | 78% |

«خط الأساس» = توقّع الصنف الأكثر تكراراً في بيانات التدريب دائماً. «يتفوّق» = الفرق أكبر من ضعف الخطأ المعياري مع احتساب تداخل الفترات.
