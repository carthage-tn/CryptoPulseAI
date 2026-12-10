# Crypto Pulse AI — تقرير الاختبار (Walk-forward)

تاريخ التدريب: 2026-12-10 22:55 UTC  
العملات: ADA, APT, ARB, ATOM, AVAX, BNB, BTC, DOGE, DOT, ETH, FIL, LINK, LTC, NEAR, OP, PEIPEI, PEPE, SAND, SHIB, SOL, SUI, TRX, UNI, XRP  
الطريقة: HistGradientBoosting (LightGBM-style GBDT), pooled coins, purged expanding walk-forward, 5 folds; 39 features incl. perpetual funding (coins with funding: ADA, APT, ARB, ATOM, AVAX, BNB, BTC, DOGE, DOT, ETH, FIL, LINK, LTC, NEAR, OP, PEPE, SAND, SHIB, SOL, SUI, TRX, UNI, XRP)

| المدة | الدقة | خط الأساس | يتفوّق؟ | عدد الاختبارات | تغطية المدى 80% |
|---|---|---|---|---|---|
| 1 ساعة | 48.8% | 48.7% | لا | 105336 | 80% |
| 3 ساعة | 46.3% | 46.4% | لا | 105312 | 81% |
| 6 ساعة | 44.6% | 45.3% | لا | 105288 | 81% |
| 12 ساعة | 42.2% | 43.5% | لا | 35088 | 81% |
| 24 ساعة | 39.8% | 42.3% | لا | 17520 | 80% |
| 72 ساعة | 39.2% | 41.2% | لا | 5808 | 80% |
| 168 ساعة | 39.7% | 38.1% | لا | 2472 | 78% |

«خط الأساس» = توقّع الصنف الأكثر تكراراً في بيانات التدريب دائماً. «يتفوّق» = الفرق أكبر من ضعف الخطأ المعياري مع احتساب تداخل الفترات.
