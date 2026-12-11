# Crypto Pulse AI — تقرير الاختبار (Walk-forward)

تاريخ التدريب: 2026-12-11 08:47 UTC  
العملات: ADA, APT, ARB, ATOM, AVAX, BNB, BTC, DOGE, DOT, ETH, FIL, LINK, LTC, NEAR, OP, PEIPEI, PEPE, SAND, SHIB, SOL, SUI, TRX, UNI, XRP  
الطريقة: HistGradientBoosting (LightGBM-style GBDT), pooled coins, purged expanding walk-forward, 5 folds; 39 features incl. perpetual funding (coins with funding: ADA, APT, ARB, ATOM, AVAX, BNB, BTC, DOGE, DOT, ETH, FIL, LINK, LTC, NEAR, OP, PEPE, SAND, SHIB, SOL, SUI, TRX, UNI, XRP; funding covers 64% of their history on average)

| المدة | الدقة | خط الأساس | يتفوّق؟ | عدد الاختبارات | تغطية المدى 80% |
|---|---|---|---|---|---|
| 1 ساعة | 48.8% | 48.7% | لا | 105336 | 80% |
| 3 ساعة | 46.3% | 46.3% | لا | 105312 | 81% |
| 6 ساعة | 44.5% | 45.3% | لا | 105288 | 81% |
| 12 ساعة | 42.9% | 44.4% | لا | 35088 | 82% |
| 24 ساعة | 41.9% | 42.9% | لا | 17520 | 81% |
| 72 ساعة | 39.6% | 41.8% | لا | 5808 | 80% |
| 168 ساعة | 39.0% | 40.9% | لا | 2472 | 77% |

«خط الأساس» = توقّع الصنف الأكثر تكراراً في بيانات التدريب دائماً. «يتفوّق» = الفرق أكبر من ضعف الخطأ المعياري مع احتساب تداخل الفترات.
