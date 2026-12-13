package com.my.apk

object CountryLookup {

    data class CountryInfo(val name: String, val iso: String) {
        val flag: String get() = isoToFlag(iso)
        val nameWithIso: String get() = "$name-$iso"
        val displayLabel: String get() = "$flag $name-$iso"
    }

    private val UNKNOWN = CountryInfo("Unknown", "UN")

    fun isoToFlag(iso: String): String {
        val code = iso.trim().uppercase()
        if (code.length != 2 || code == "UN") return "🌐"
        val c1 = code[0]
        val c2 = code[1]
        if (c1 !in 'A'..'Z' || c2 !in 'A'..'Z') return "🌐"
        val cp1 = 0x1F1E6 + (c1 - 'A')
        val cp2 = 0x1F1E6 + (c2 - 'A')
        return String(Character.toChars(cp1)) + String(Character.toChars(cp2))
    }

    fun lookup(rangeOrNumber: String): CountryInfo {
        var cleaned = rangeOrNumber.trim()
        if (cleaned.startsWith("+")) cleaned = cleaned.substring(1)
        if (cleaned.startsWith("00") && cleaned.length > 4) cleaned = cleaned.substring(2)

        val digits = buildString {
            for (ch in cleaned) {
                if (ch.isDigit()) append(ch)
                else if (ch == 'X' || ch == 'x' || ch == '*') break
            }
        }
        if (digits.isEmpty()) return UNKNOWN

        val maxLen = minOf(digits.length, 7)
        for (len in maxLen downTo 1) {
            val prefix = digits.substring(0, len)
            PREFIX_MAP[prefix]?.let { return it }
        }
        return UNKNOWN
    }

    fun formatLabel(rangeOrNumber: String): String = lookup(rangeOrNumber).displayLabel

    fun isoToCountryLabel(iso: String): String {
        val code = iso.trim().uppercase()
        if (code.length != 2) return "🌐 Unknown"
        val flag = isoToFlag(code)
        val matchedName = PREFIX_MAP.values.firstOrNull { it.iso.equals(code, ignoreCase = true) }?.name
        val displayName = matchedName ?: java.util.Locale("", code).displayCountry.ifBlank { code }
        return "$flag $displayName ($code)"
    }

    /**
     * Strips the ITU-T E.164 calling code from a full international digit number.
     * E.g. "8801963648127" -> ("880" to "1963648127"), "261341234567" -> ("261" to "341234567").
     */
    fun stripCountryCode(rawNumber: String): Pair<String, String> {
        var digits = rawNumber.trim().trimStart('+')
        if (digits.startsWith("00") && digits.length > 4) digits = digits.substring(2)
        digits = digits.replace(Regex("\\D"), "")
        if (digits.isEmpty()) return "" to ""
        for (len in 1..minOf(3, digits.length - 1)) {
            val code = digits.substring(0, len)
            if (code in E164_CALLING_CODES) {
                return code to digits.substring(len)
            }
        }
        return "" to digits
    }

    private val E164_CALLING_CODES: Set<String> = hashSetOf(
        // 1-digit
        "1", "7",
        // 2-digit
        "20", "27",
        "30", "31", "32", "33", "34", "36", "39",
        "40", "41", "43", "44", "45", "46", "47", "48", "49",
        "51", "52", "53", "54", "55", "56", "57", "58",
        "60", "61", "62", "63", "64", "65", "66",
        "81", "82", "84", "86",
        "90", "91", "92", "93", "94", "95", "98",
        // 3-digit
        "211", "212", "213", "216", "218",
        "220", "221", "222", "223", "224", "225", "226", "227", "228", "229",
        "230", "231", "232", "233", "234", "235", "236", "237", "238", "239",
        "240", "241", "242", "243", "244", "245", "246", "247", "248", "249",
        "250", "251", "252", "253", "254", "255", "256", "257", "258",
        "260", "261", "262", "263", "264", "265", "266", "267", "268", "269",
        "290", "291", "297", "298", "299",
        "350", "351", "352", "353", "354", "355", "356", "357", "358", "359",
        "370", "371", "372", "373", "374", "375", "376", "377", "378", "379",
        "380", "381", "382", "383", "385", "386", "387", "389",
        "420", "421", "423",
        "500", "501", "502", "503", "504", "505", "506", "507", "508", "509",
        "590", "591", "592", "593", "594", "595", "596", "597", "598", "599",
        "670", "672", "673", "674", "675", "676", "677", "678", "679",
        "680", "681", "682", "683", "685", "686", "687", "688", "689",
        "690", "691", "692",
        "850", "852", "853", "855", "856", "880", "886",
        "960", "961", "962", "963", "964", "965", "966", "967", "968",
        "970", "971", "972", "973", "974", "975", "976", "977",
        "992", "993", "994", "995", "996", "998"
    )

    private val PREFIX_MAP: Map<String, CountryInfo> = hashMapOf(
        // ── Zone 1: NANP (4-digit specific territories & Canada) ──
        "1242" to CountryInfo("Bahamas", "BS"),
        "1246" to CountryInfo("Barbados", "BB"),
        "1264" to CountryInfo("Anguilla", "AI"),
        "1268" to CountryInfo("Antigua and Barbuda", "AG"),
        "1284" to CountryInfo("British Virgin Islands", "VG"),
        "1340" to CountryInfo("US Virgin Islands", "VI"),
        "1345" to CountryInfo("Cayman Islands", "KY"),
        "1441" to CountryInfo("Bermuda", "BM"),
        "1473" to CountryInfo("Grenada", "GD"),
        "1649" to CountryInfo("Turks and Caicos", "TC"),
        "1658" to CountryInfo("Jamaica", "JM"),
        "1664" to CountryInfo("Montserrat", "MS"),
        "1670" to CountryInfo("Northern Mariana Islands", "MP"),
        "1671" to CountryInfo("Guam", "GU"),
        "1684" to CountryInfo("American Samoa", "AS"),
        "1721" to CountryInfo("Sint Maarten", "SX"),
        "1758" to CountryInfo("Saint Lucia", "LC"),
        "1767" to CountryInfo("Dominica", "DM"),
        "1784" to CountryInfo("Saint Vincent", "VC"),
        "1787" to CountryInfo("Puerto Rico", "PR"),
        "1809" to CountryInfo("Dominican Republic", "DO"),
        "1829" to CountryInfo("Dominican Republic", "DO"),
        "1849" to CountryInfo("Dominican Republic", "DO"),
        "1868" to CountryInfo("Trinidad and Tobago", "TT"),
        "1869" to CountryInfo("Saint Kitts and Nevis", "KN"),
        "1876" to CountryInfo("Jamaica", "JM"),
        "1939" to CountryInfo("Puerto Rico", "PR"),

        // Canada NPAs
        "1204" to CountryInfo("Canada", "CA"),
        "1226" to CountryInfo("Canada", "CA"),
        "1236" to CountryInfo("Canada", "CA"),
        "1249" to CountryInfo("Canada", "CA"),
        "1250" to CountryInfo("Canada", "CA"),
        "1263" to CountryInfo("Canada", "CA"),
        "1289" to CountryInfo("Canada", "CA"),
        "1306" to CountryInfo("Canada", "CA"),
        "1343" to CountryInfo("Canada", "CA"),
        "1354" to CountryInfo("Canada", "CA"),
        "1365" to CountryInfo("Canada", "CA"),
        "1367" to CountryInfo("Canada", "CA"),
        "1368" to CountryInfo("Canada", "CA"),
        "1403" to CountryInfo("Canada", "CA"),
        "1416" to CountryInfo("Canada", "CA"),
        "1418" to CountryInfo("Canada", "CA"),
        "1428" to CountryInfo("Canada", "CA"),
        "1431" to CountryInfo("Canada", "CA"),
        "1437" to CountryInfo("Canada", "CA"),
        "1438" to CountryInfo("Canada", "CA"),
        "1450" to CountryInfo("Canada", "CA"),
        "1468" to CountryInfo("Canada", "CA"),
        "1474" to CountryInfo("Canada", "CA"),
        "1506" to CountryInfo("Canada", "CA"),
        "1514" to CountryInfo("Canada", "CA"),
        "1519" to CountryInfo("Canada", "CA"),
        "1548" to CountryInfo("Canada", "CA"),
        "1579" to CountryInfo("Canada", "CA"),
        "1581" to CountryInfo("Canada", "CA"),
        "1584" to CountryInfo("Canada", "CA"),
        "1587" to CountryInfo("Canada", "CA"),
        "1604" to CountryInfo("Canada", "CA"),
        "1613" to CountryInfo("Canada", "CA"),
        "1639" to CountryInfo("Canada", "CA"),
        "1647" to CountryInfo("Canada", "CA"),
        "1672" to CountryInfo("Canada", "CA"),
        "1683" to CountryInfo("Canada", "CA"),
        "1705" to CountryInfo("Canada", "CA"),
        "1709" to CountryInfo("Canada", "CA"),
        "1742" to CountryInfo("Canada", "CA"),
        "1753" to CountryInfo("Canada", "CA"),
        "1778" to CountryInfo("Canada", "CA"),
        "1780" to CountryInfo("Canada", "CA"),
        "1782" to CountryInfo("Canada", "CA"),
        "1807" to CountryInfo("Canada", "CA"),
        "1819" to CountryInfo("Canada", "CA"),
        "1825" to CountryInfo("Canada", "CA"),
        "1867" to CountryInfo("Canada", "CA"),
        "1873" to CountryInfo("Canada", "CA"),
        "1879" to CountryInfo("Canada", "CA"),
        "1902" to CountryInfo("Canada", "CA"),
        "1905" to CountryInfo("Canada", "CA"),
        "1942" to CountryInfo("Canada", "CA"),
        "1" to CountryInfo("United States", "US"),

        // ── Zone 2: Africa & Indian/Atlantic Islands ──
        "20" to CountryInfo("Egypt", "EG"),
        "211" to CountryInfo("South Sudan", "SS"),
        "212" to CountryInfo("Morocco", "MA"),
        "213" to CountryInfo("Algeria", "DZ"),
        "216" to CountryInfo("Tunisia", "TN"),
        "218" to CountryInfo("Libya", "LY"),
        "220" to CountryInfo("Gambia", "GM"),
        "221" to CountryInfo("Senegal", "SN"),
        "222" to CountryInfo("Mauritania", "MR"),
        "223" to CountryInfo("Mali", "ML"),
        "224" to CountryInfo("Guinea", "GN"),
        "225" to CountryInfo("Ivory Coast", "CI"),
        "226" to CountryInfo("Burkina Faso", "BF"),
        "227" to CountryInfo("Niger", "NE"),
        "228" to CountryInfo("Togo", "TG"),
        "229" to CountryInfo("Benin", "BJ"),
        "230" to CountryInfo("Mauritius", "MU"),
        "231" to CountryInfo("Liberia", "LR"),
        "232" to CountryInfo("Sierra Leone", "SL"),
        "233" to CountryInfo("Ghana", "GH"),
        "234" to CountryInfo("Nigeria", "NG"),
        "235" to CountryInfo("Chad", "TD"),
        "236" to CountryInfo("Central African Republic", "CF"),
        "237" to CountryInfo("Cameroon", "CM"),
        "238" to CountryInfo("Cape Verde", "CV"),
        "239" to CountryInfo("Sao Tome and Principe", "ST"),
        "240" to CountryInfo("Equatorial Guinea", "GQ"),
        "241" to CountryInfo("Gabon", "GA"),
        "242" to CountryInfo("Republic of the Congo", "CG"),
        "243" to CountryInfo("DR Congo", "CD"),
        "244" to CountryInfo("Angola", "AO"),
        "245" to CountryInfo("Guinea-Bissau", "GW"),
        "246" to CountryInfo("Diego Garcia", "IO"),
        "247" to CountryInfo("Ascension Island", "AC"),
        "248" to CountryInfo("Seychelles", "SC"),
        "249" to CountryInfo("Sudan", "SD"),
        "250" to CountryInfo("Rwanda", "RW"),
        "251" to CountryInfo("Ethiopia", "ET"),
        "252" to CountryInfo("Somalia", "SO"),
        "253" to CountryInfo("Djibouti", "DJ"),
        "254" to CountryInfo("Kenya", "KE"),
        "255" to CountryInfo("Tanzania", "TZ"),
        "256" to CountryInfo("Uganda", "UG"),
        "257" to CountryInfo("Burundi", "BI"),
        "258" to CountryInfo("Mozambique", "MZ"),
        "260" to CountryInfo("Zambia", "ZM"),
        "261" to CountryInfo("Madagascar", "MG"),
        "262269" to CountryInfo("Mayotte", "YT"),
        "262639" to CountryInfo("Mayotte", "YT"),
        "262" to CountryInfo("Reunion", "RE"),
        "263" to CountryInfo("Zimbabwe", "ZW"),
        "264" to CountryInfo("Namibia", "NA"),
        "265" to CountryInfo("Malawi", "MW"),
        "266" to CountryInfo("Lesotho", "LS"),
        "267" to CountryInfo("Botswana", "BW"),
        "268" to CountryInfo("Eswatini", "SZ"),
        "269" to CountryInfo("Comoros", "KM"),
        "27" to CountryInfo("South Africa", "ZA"),
        "2908" to CountryInfo("Tristan da Cunha", "TA"),
        "290" to CountryInfo("Saint Helena", "SH"),
        "291" to CountryInfo("Eritrea", "ER"),
        "297" to CountryInfo("Aruba", "AW"),
        "298" to CountryInfo("Faroe Islands", "FO"),
        "299" to CountryInfo("Greenland", "GL"),

        // ── Zone 3 & 4: Europe ──
        "30" to CountryInfo("Greece", "GR"),
        "31" to CountryInfo("Netherlands", "NL"),
        "32" to CountryInfo("Belgium", "BE"),
        "33" to CountryInfo("France", "FR"),
        "34" to CountryInfo("Spain", "ES"),
        "350" to CountryInfo("Gibraltar", "GI"),
        "351" to CountryInfo("Portugal", "PT"),
        "352" to CountryInfo("Luxembourg", "LU"),
        "353" to CountryInfo("Ireland", "IE"),
        "354" to CountryInfo("Iceland", "IS"),
        "355" to CountryInfo("Albania", "AL"),
        "356" to CountryInfo("Malta", "MT"),
        "357" to CountryInfo("Cyprus", "CY"),
        "35818" to CountryInfo("Aland Islands", "AX"),
        "358" to CountryInfo("Finland", "FI"),
        "359" to CountryInfo("Bulgaria", "BG"),
        "36" to CountryInfo("Hungary", "HU"),
        "370" to CountryInfo("Lithuania", "LT"),
        "371" to CountryInfo("Latvia", "LV"),
        "372" to CountryInfo("Estonia", "EE"),
        "373" to CountryInfo("Moldova", "MD"),
        "374" to CountryInfo("Armenia", "AM"),
        "375" to CountryInfo("Belarus", "BY"),
        "376" to CountryInfo("Andorra", "AD"),
        "377" to CountryInfo("Monaco", "MC"),
        "378" to CountryInfo("San Marino", "SM"),
        "379" to CountryInfo("Vatican City", "VA"),
        "380" to CountryInfo("Ukraine", "UA"),
        "381" to CountryInfo("Serbia", "RS"),
        "382" to CountryInfo("Montenegro", "ME"),
        "383" to CountryInfo("Kosovo", "XK"),
        "385" to CountryInfo("Croatia", "HR"),
        "386" to CountryInfo("Slovenia", "SI"),
        "387" to CountryInfo("Bosnia and Herzegovina", "BA"),
        "389" to CountryInfo("North Macedonia", "MK"),
        "3906698" to CountryInfo("Vatican City", "VA"),
        "39" to CountryInfo("Italy", "IT"),
        "40" to CountryInfo("Romania", "RO"),
        "41" to CountryInfo("Switzerland", "CH"),
        "420" to CountryInfo("Czechia", "CZ"),
        "421" to CountryInfo("Slovakia", "SK"),
        "423" to CountryInfo("Liechtenstein", "LI"),
        "43" to CountryInfo("Austria", "AT"),
        "441481" to CountryInfo("Guernsey", "GG"),
        "447781" to CountryInfo("Guernsey", "GG"),
        "447839" to CountryInfo("Guernsey", "GG"),
        "447911" to CountryInfo("Guernsey", "GG"),
        "441534" to CountryInfo("Jersey", "JE"),
        "447700" to CountryInfo("Jersey", "JE"),
        "447797" to CountryInfo("Jersey", "JE"),
        "447829" to CountryInfo("Jersey", "JE"),
        "447937" to CountryInfo("Jersey", "JE"),
        "441624" to CountryInfo("Isle of Man", "IM"),
        "447524" to CountryInfo("Isle of Man", "IM"),
        "447624" to CountryInfo("Isle of Man", "IM"),
        "447924" to CountryInfo("Isle of Man", "IM"),
        "44" to CountryInfo("United Kingdom", "GB"),
        "45" to CountryInfo("Denmark", "DK"),
        "46" to CountryInfo("Sweden", "SE"),
        "4779" to CountryInfo("Svalbard", "SJ"),
        "47" to CountryInfo("Norway", "NO"),
        "48" to CountryInfo("Poland", "PL"),
        "49" to CountryInfo("Germany", "DE"),

        // ── Zone 5: Latin America & Caribbean ──
        "500" to CountryInfo("Falkland Islands", "FK"),
        "501" to CountryInfo("Belize", "BZ"),
        "502" to CountryInfo("Guatemala", "GT"),
        "503" to CountryInfo("El Salvador", "SV"),
        "504" to CountryInfo("Honduras", "HN"),
        "505" to CountryInfo("Nicaragua", "NI"),
        "506" to CountryInfo("Costa Rica", "CR"),
        "507" to CountryInfo("Panama", "PA"),
        "508" to CountryInfo("Saint Pierre and Miquelon", "PM"),
        "509" to CountryInfo("Haiti", "HT"),
        "51" to CountryInfo("Peru", "PE"),
        "52" to CountryInfo("Mexico", "MX"),
        "53" to CountryInfo("Cuba", "CU"),
        "54" to CountryInfo("Argentina", "AR"),
        "55" to CountryInfo("Brazil", "BR"),
        "56" to CountryInfo("Chile", "CL"),
        "57" to CountryInfo("Colombia", "CO"),
        "58" to CountryInfo("Venezuela", "VE"),
        "590" to CountryInfo("Guadeloupe", "GP"),
        "591" to CountryInfo("Bolivia", "BO"),
        "592" to CountryInfo("Guyana", "GY"),
        "593" to CountryInfo("Ecuador", "EC"),
        "594" to CountryInfo("French Guiana", "GF"),
        "595" to CountryInfo("Paraguay", "PY"),
        "596" to CountryInfo("Martinique", "MQ"),
        "597" to CountryInfo("Suriname", "SR"),
        "598" to CountryInfo("Uruguay", "UY"),
        "5993" to CountryInfo("Caribbean Netherlands", "BQ"),
        "5994" to CountryInfo("Caribbean Netherlands", "BQ"),
        "5997" to CountryInfo("Caribbean Netherlands", "BQ"),
        "5999" to CountryInfo("Curacao", "CW"),
        "599" to CountryInfo("Curacao", "CW"),

        // ── Zone 6: Southeast Asia & Oceania ──
        "60" to CountryInfo("Malaysia", "MY"),
        "6189162" to CountryInfo("Cocos Islands", "CC"),
        "6189164" to CountryInfo("Christmas Island", "CX"),
        "61" to CountryInfo("Australia", "AU"),
        "62" to CountryInfo("Indonesia", "ID"),
        "63" to CountryInfo("Philippines", "PH"),
        "64" to CountryInfo("New Zealand", "NZ"),
        "65" to CountryInfo("Singapore", "SG"),
        "66" to CountryInfo("Thailand", "TH"),
        "670" to CountryInfo("Timor-Leste", "TL"),
        "6721" to CountryInfo("Antarctica", "AQ"),
        "6723" to CountryInfo("Norfolk Island", "NF"),
        "672" to CountryInfo("Norfolk Island", "NF"),
        "673" to CountryInfo("Brunei", "BN"),
        "674" to CountryInfo("Nauru", "NR"),
        "675" to CountryInfo("Papua New Guinea", "PG"),
        "676" to CountryInfo("Tonga", "TO"),
        "677" to CountryInfo("Solomon Islands", "SB"),
        "678" to CountryInfo("Vanuatu", "VU"),
        "679" to CountryInfo("Fiji", "FJ"),
        "680" to CountryInfo("Palau", "PW"),
        "681" to CountryInfo("Wallis and Futuna", "WF"),
        "682" to CountryInfo("Cook Islands", "CK"),
        "683" to CountryInfo("Niue", "NU"),
        "685" to CountryInfo("Samoa", "WS"),
        "686" to CountryInfo("Kiribati", "KI"),
        "687" to CountryInfo("New Caledonia", "NC"),
        "688" to CountryInfo("Tuvalu", "TV"),
        "689" to CountryInfo("French Polynesia", "PF"),
        "690" to CountryInfo("Tokelau", "TK"),
        "691" to CountryInfo("Micronesia", "FM"),
        "692" to CountryInfo("Marshall Islands", "MH"),

        // ── Zone 7: Russia & Kazakhstan ──
        "700" to CountryInfo("Kazakhstan", "KZ"),
        "701" to CountryInfo("Kazakhstan", "KZ"),
        "702" to CountryInfo("Kazakhstan", "KZ"),
        "705" to CountryInfo("Kazakhstan", "KZ"),
        "706" to CountryInfo("Kazakhstan", "KZ"),
        "707" to CountryInfo("Kazakhstan", "KZ"),
        "708" to CountryInfo("Kazakhstan", "KZ"),
        "76" to CountryInfo("Kazakhstan", "KZ"),
        "77" to CountryInfo("Kazakhstan", "KZ"),
        "7" to CountryInfo("Russia", "RU"),

        // ── Zone 8: East Asia ──
        "81" to CountryInfo("Japan", "JP"),
        "82" to CountryInfo("South Korea", "KR"),
        "84" to CountryInfo("Vietnam", "VN"),
        "850" to CountryInfo("North Korea", "KP"),
        "852" to CountryInfo("Hong Kong", "HK"),
        "853" to CountryInfo("Macau", "MO"),
        "855" to CountryInfo("Cambodia", "KH"),
        "856" to CountryInfo("Laos", "LA"),
        "86" to CountryInfo("China", "CN"),
        "880" to CountryInfo("Bangladesh", "BD"),
        "886" to CountryInfo("Taiwan", "TW"),

        // ── Zone 9: South, Central & West Asia / Middle East ──
        "90" to CountryInfo("Turkey", "TR"),
        "91" to CountryInfo("India", "IN"),
        "92" to CountryInfo("Pakistan", "PK"),
        "93" to CountryInfo("Afghanistan", "AF"),
        "94" to CountryInfo("Sri Lanka", "LK"),
        "95" to CountryInfo("Myanmar", "MM"),
        "960" to CountryInfo("Maldives", "MV"),
        "961" to CountryInfo("Lebanon", "LB"),
        "962" to CountryInfo("Jordan", "JO"),
        "963" to CountryInfo("Syria", "SY"),
        "964" to CountryInfo("Iraq", "IQ"),
        "965" to CountryInfo("Kuwait", "KW"),
        "966" to CountryInfo("Saudi Arabia", "SA"),
        "967" to CountryInfo("Yemen", "YE"),
        "968" to CountryInfo("Oman", "OM"),
        "970" to CountryInfo("Palestine", "PS"),
        "971" to CountryInfo("United Arab Emirates", "AE"),
        "972" to CountryInfo("Israel", "IL"),
        "973" to CountryInfo("Bahrain", "BH"),
        "974" to CountryInfo("Qatar", "QA"),
        "975" to CountryInfo("Bhutan", "BT"),
        "976" to CountryInfo("Mongolia", "MN"),
        "977" to CountryInfo("Nepal", "NP"),
        "98" to CountryInfo("Iran", "IR"),
        "992" to CountryInfo("Tajikistan", "TJ"),
        "993" to CountryInfo("Turkmenistan", "TM"),
        "994" to CountryInfo("Azerbaijan", "AZ"),
        "995" to CountryInfo("Georgia", "GE"),
        "996" to CountryInfo("Kyrgyzstan", "KG"),
        "998" to CountryInfo("Uzbekistan", "UZ")
    )
}
