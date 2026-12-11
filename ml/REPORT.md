# Crypto Pulse AI — تقرير الاختبار (Walk-forward)

تاريخ التدريب: 2026-12-11 11:30 UTC  
العملات: AAVE, ADA, ALGO, APT, ARB, ATOM, AVAX, BCH, BNB, BTC, DOGE, DOT, ETC, ETH, FIL, GRT, HBAR, ICP, IMX, INJ, LINK, LTC, NEAR, OP, PEIPEI, PEPE, RUNE, SAND, SHIB, SOL, SUI, TRX, UNI, XLM, XRP  
الطريقة: HistGradientBoosting (LightGBM-style GBDT), pooled coins, purged expanding walk-forward, 5 folds; 39 features incl. perpetual funding (coins with funding: AAVE, ADA, ALGO, APT, ARB, ATOM, AVAX, BCH, BNB, BTC, DOGE, DOT, ETC, ETH, FIL, GRT, HBAR, ICP, IMX, INJ, LINK, LTC, NEAR, OP, PEPE, RUNE, SAND, SHIB, SOL, SUI, TRX, UNI, XLM, XRP; funding covers 64% of their history on average)

| المدة | الدقة | خط الأساس | يتفوّق؟ | عدد الاختبارات | تغطية المدى 80% |
|---|---|---|---|---|---|
| 1 ساعة | 47.5% | 47.4% | لا | 153615 | 80% |
| 3 ساعة | 45.6% | 45.7% | لا | 153580 | 81% |
| 6 ساعة | 44.2% | 44.9% | لا | 153545 | 81% |
| 12 ساعة | 42.1% | 44.2% | لا | 51170 | 82% |
| 24 ساعة | 41.2% | 42.9% | لا | 25550 | 81% |
| 72 ساعة | 41.0% | 41.5% | لا | 8470 | 81% |
| 168 ساعة | 44.3% | 39.2% | لا | 3605 | 78% |

«خط الأساس» = توقّع الصنف الأكثر تكراراً في بيانات التدريب دائماً. «يتفوّق» = الفرق أكبر من ضعف الخطأ المعياري مع احتساب تداخل الفترات.
