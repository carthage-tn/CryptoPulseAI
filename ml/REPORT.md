# Stock Pulse AI — تقرير الاختبار (Walk-forward)

تاريخ التدريب: 2026-12-11 17:07 UTC  
الأسهم (105): AAPL, ABBV, ABT, ADBE, ADP, AMAT, AMD, AMGN, AMT, AMZN, APD, AVGO, AXP, BA, BAC, BKNG, BLK, BMY, C, CAT, CL, CMCSA, CME, COP, COST, CRM, CSCO, CVS, CVX, DE, DIS, DUK, EOG, F, FCX, FDX, GE, GILD, GIS, GM, GOOGL, GS, HD, HON, IBM, ICE, INTC, INTU, JNJ, JPM, KMB, KO, LIN, LLY, LMT, LOW, MA, MCD, MDT, META, MMM, MO, MRK, MS, MSFT, MU, NEE, NEM, NFLX, NKE, NOW, NVDA, ORCL, OXY, PEP, PFE, PG, PLD, PM, PNC, PYPL, QCOM, RTX, SBUX, SCHW, SHW, SLB, SO, SPGI, SPY, T, TGT, TMO, TSLA, TXN, UBER, UNH, UPS, USB, V, VZ, WFC, WMT, XOM, ZTS  
الطريقة: HistGradientBoosting (LightGBM-style GBDT), pooled US large caps (NYSE+NASDAQ), daily bars, label = performance vs SPY over h trading days, purged expanding walk-forward, 5 folds; 38 price/market features (no fundamentals yet)

| المدة | الدقة | خط الأساس | يتفوّق؟ | عدد الاختبارات | تغطية المدى 80% |
|---|---|---|---|---|---|
| 21 يوم تداول | 45.6% | 44.4% | لا | 85320 | 78% |
| 63 يوم تداول | 44.2% | 43.0% | لا | 28289 | 78% |
| 126 يوم تداول | 44.0% | 43.1% | لا | 13564 | 78% |
| 252 يوم تداول | 44.6% | 45.3% | لا | 6592 | 80% |

الصنف المتوقَّع هو أداء السهم مقابل السوق (SPY): يتفوّق / مماثل / يتأخر. «خط الأساس» = توقّع الصنف الأكثر تكراراً في بيانات التدريب دائماً. «يتفوّق» = الفرق أكبر من ضعف الخطأ المعياري مع احتساب تداخل الفترات.
