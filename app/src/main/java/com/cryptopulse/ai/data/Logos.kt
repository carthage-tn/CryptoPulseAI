package com.cryptopulse.ai.data

/**
 * Company logos come from Google's public favicon service, keyed by the company's website.
 * Yahoo Finance offers no logos. Stocks missing here (for example from search) get a letter circle.
 */
object Logos {
    private val domains = mapOf(
        // NYSE
        "JPM" to "jpmorganchase.com", "V" to "visa.com", "WMT" to "walmart.com", "JNJ" to "jnj.com", "PG" to "pg.com",
        "XOM" to "exxonmobil.com", "HD" to "homedepot.com", "BAC" to "bankofamerica.com", "KO" to "coca-colacompany.com",
        "DIS" to "disney.com", "CVX" to "chevron.com", "MCD" to "mcdonalds.com", "NKE" to "nike.com", "CAT" to "caterpillar.com",
        "GS" to "goldmansachs.com", "BA" to "boeing.com", "IBM" to "ibm.com", "T" to "att.com", "PFE" to "pfizer.com",
        "UNH" to "unitedhealthgroup.com",
        // NASDAQ
        "AAPL" to "apple.com", "MSFT" to "microsoft.com", "NVDA" to "nvidia.com", "AMZN" to "amazon.com", "GOOGL" to "google.com",
        "GOOG" to "google.com", "META" to "meta.com", "TSLA" to "tesla.com", "AVGO" to "broadcom.com", "COST" to "costco.com",
        "NFLX" to "netflix.com", "AMD" to "amd.com", "ADBE" to "adobe.com", "PEP" to "pepsico.com", "CSCO" to "cisco.com",
        "INTC" to "intel.com", "QCOM" to "qualcomm.com",
        // other popular US names
        "ORCL" to "oracle.com", "CRM" to "salesforce.com", "SBUX" to "starbucks.com", "UBER" to "uber.com", "PYPL" to "paypal.com",
        "SNAP" to "snap.com", "SHOP" to "shopify.com", "BABA" to "alibaba.com", "TSM" to "tsmc.com", "LLY" to "lilly.com",
        "WFC" to "wellsfargo.com", "C" to "citigroup.com", "MA" to "mastercard.com", "GE" to "ge.com", "F" to "ford.com",
        "GM" to "gm.com", "ABNB" to "airbnb.com", "PLTR" to "palantir.com", "SPOT" to "spotify.com", "COIN" to "coinbase.com",
        "ANT" to "anthropic.com", "SPCX" to "spacex.com", "MU" to "micron.com", "NOW" to "servicenow.com", "INTU" to "intuit.com",
        "TXN" to "ti.com", "MRK" to "merck.com", "ABBV" to "abbvie.com", "ABT" to "abbott.com", "TMO" to "thermofisher.com",
        "LOW" to "lowes.com", "TGT" to "target.com", "BKNG" to "booking.com", "HON" to "honeywell.com", "UPS" to "ups.com",
        "LMT" to "lockheedmartin.com", "RTX" to "rtx.com", "MMM" to "3m.com", "VZ" to "verizon.com", "CMCSA" to "comcast.com",
        // Europe
        "ASML.AS" to "asml.com", "SAP.DE" to "sap.com", "MC.PA" to "lvmh.com", "SIE.DE" to "siemens.com", "OR.PA" to "loreal.com",
        "AIR.PA" to "airbus.com", "NESN.SW" to "nestle.com", "AZN.L" to "astrazeneca.com", "SHEL.L" to "shell.com",
        "HSBA.L" to "hsbc.com", "TTE.PA" to "totalenergies.com", "BMW.DE" to "bmw.com", "MBG.DE" to "mercedes-benz.com",
        "VOW3.DE" to "volkswagen.de", "ADS.DE" to "adidas.com", "ALV.DE" to "allianz.com", "SAN.PA" to "sanofi.com",
        "BNP.PA" to "bnpparibas.com", "RMS.PA" to "hermes.com", "KER.PA" to "kering.com", "NOVN.SW" to "novartis.com",
        "ROG.SW" to "roche.com", "UBSG.SW" to "ubs.com", "BP.L" to "bp.com", "GSK.L" to "gsk.com", "ULVR.L" to "unilever.com",
        "NOVO-B.CO" to "novonordisk.com", "ERIC-B.ST" to "ericsson.com", "VOLV-B.ST" to "volvogroup.com",
        // Gulf
        "2222.SR" to "aramco.com", "1120.SR" to "alrajhibank.com.sa", "2010.SR" to "sabic.com", "7010.SR" to "stc.com.sa",
        "1180.SR" to "alahli.com", "2280.SR" to "almarai.com",
        // Asia
        "7203.T" to "toyota-global.com", "6758.T" to "sony.com", "9984.T" to "group.softbank", "0700.HK" to "tencent.com",
        "9988.HK" to "alibabagroup.com", "RELIANCE.NS" to "ril.com", "TCS.NS" to "tcs.com", "005930.KS" to "samsung.com",
        "INFY.NS" to "infosys.com", "000660.KS" to "skhynix.com",
        // Africa
        "NPN.JO" to "naspers.com", "SBK.JO" to "standardbank.com", "MTN.JO" to "mtn.com", "AGL.JO" to "angloamerican.com",
        "FSR.JO" to "firstrand.co.za", "COMI.CA" to "cibeg.com",
    )

    /** Image address for [symbol], or null when we do not know the company's website. */
    fun url(symbol: String): String? {
        val d = domains[symbol.uppercase()] ?: return null
        return "https://t3.gstatic.com/faviconV2?client=SOCIAL&type=FAVICON&fallback_opts=TYPE,SIZE,URL&url=https://$d&size=128"
    }
}
