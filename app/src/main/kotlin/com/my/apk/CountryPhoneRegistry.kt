package com.my.apk

import kotlin.random.Random

internal data class CountryPhoneSpec(
    val name: String,
    val dialCode: String,
    val nationalLen: Int,
    val prefixes: List<String>
)

internal data class GeneratedCountryPhone(
    val countryName: String,
    val dialCode: String,
    val nationalNumber: String,
    val withPlus: String,
    val withoutPlus: String
)

internal object CountryPhoneRegistry {

    const val RANDOM_COUNTRY_KEY = "RANDOM"

    val ALL_COUNTRIES: List<CountryPhoneSpec> = listOf(
        CountryPhoneSpec("Afghanistan", "93", 9, listOf("70", "71", "72", "73", "74", "76", "77", "78", "79")),
        CountryPhoneSpec("Albania", "355", 9, listOf("67", "68", "69")),
        CountryPhoneSpec("Algeria", "213", 9, listOf("5", "6", "7")),
        CountryPhoneSpec("Andorra", "376", 6, listOf("3", "6")),
        CountryPhoneSpec("Angola", "244", 9, listOf("91", "92", "93", "94", "95")),
        CountryPhoneSpec("Antigua and Barbuda", "1", 10, listOf("26846", "26872", "26876", "26877", "26878")),
        CountryPhoneSpec("Argentina", "54", 10, listOf("911", "9351", "9341")),
        CountryPhoneSpec("Armenia", "374", 8, listOf("41", "43", "55", "77", "91", "93", "94", "95", "98", "99")),
        CountryPhoneSpec("Australia", "61", 9, listOf("40", "41", "42", "43", "44", "45", "46", "47", "48", "49")),
        CountryPhoneSpec("Austria", "43", 10, listOf("650", "660", "664", "676", "680", "699")),
        CountryPhoneSpec("Azerbaijan", "994", 9, listOf("50", "51", "55", "70", "77", "99")),
        CountryPhoneSpec("Bahamas", "1", 10, listOf("24235", "24242", "24255", "24282")),
        CountryPhoneSpec("Bahrain", "973", 8, listOf("32", "33", "34", "35", "36", "37", "38", "39")),
        CountryPhoneSpec("Bangladesh", "880", 10, listOf("13", "14", "15", "16", "17", "18", "19")),
        CountryPhoneSpec("Barbados", "1", 10, listOf("24623", "24624", "24625", "24682", "24683")),
        CountryPhoneSpec("Belarus", "375", 9, listOf("25", "29", "33", "44")),
        CountryPhoneSpec("Belgium", "32", 9, listOf("46", "47", "48", "49")),
        CountryPhoneSpec("Belize", "501", 7, listOf("60", "61", "62", "63", "65", "66", "67")),
        CountryPhoneSpec("Benin", "229", 8, listOf("51", "52", "53", "61", "62", "66", "67", "90", "91", "96", "97")),
        CountryPhoneSpec("Bhutan", "975", 8, listOf("16", "17", "77")),
        CountryPhoneSpec("Bolivia", "591", 8, listOf("6", "7")),
        CountryPhoneSpec("Bosnia and Herzegovina", "387", 8, listOf("60", "61", "62", "63", "64", "65", "66")),
        CountryPhoneSpec("Botswana", "267", 8, listOf("71", "72", "73", "74", "75", "76", "77")),
        CountryPhoneSpec("Brazil", "55", 11, listOf("119", "219", "319", "419", "519", "619", "719", "819")),
        CountryPhoneSpec("Brunei", "673", 7, listOf("71", "72", "81", "82", "86", "87", "88", "89")),
        CountryPhoneSpec("Bulgaria", "359", 9, listOf("87", "88", "89", "98")),
        CountryPhoneSpec("Burkina Faso", "226", 8, listOf("54", "55", "64", "65", "70", "71", "74", "75", "76", "77")),
        CountryPhoneSpec("Burundi", "257", 8, listOf("61", "62", "68", "69", "71", "72", "75", "76", "79")),
        CountryPhoneSpec("Cabo Verde", "238", 7, listOf("59", "91", "92", "93", "95", "97", "98", "99")),
        CountryPhoneSpec("Cambodia", "855", 8, listOf("10", "11", "12", "15", "16", "17", "69", "70", "77", "81", "85", "86", "87", "89", "92", "93", "95", "96")),
        CountryPhoneSpec("Cameroon", "237", 9, listOf("65", "66", "67", "68", "69")),
        CountryPhoneSpec("Canada", "1", 10, listOf("4165", "4372", "5146", "6047", "6138", "6473", "7784", "7809", "9053")),
        CountryPhoneSpec("Central African Republic", "236", 8, listOf("70", "72", "75", "77")),
        CountryPhoneSpec("Chad", "235", 8, listOf("60", "62", "63", "66", "68", "90", "91", "92", "93", "95", "99")),
        CountryPhoneSpec("Chile", "56", 9, listOf("9")),
        CountryPhoneSpec("China", "86", 11, listOf("135", "136", "137", "138", "139", "150", "151", "152", "158", "159", "186", "188")),
        CountryPhoneSpec("Colombia", "57", 10, listOf("300", "301", "310", "311", "312", "315", "316", "320", "321")),
        CountryPhoneSpec("Comoros", "269", 7, listOf("32", "33", "34", "36")),
        CountryPhoneSpec("Congo", "242", 9, listOf("04", "05", "06")),
        CountryPhoneSpec("Costa Rica", "506", 8, listOf("6", "7", "8")),
        CountryPhoneSpec("Croatia", "385", 9, listOf("91", "92", "95", "97", "98", "99")),
        CountryPhoneSpec("Cuba", "53", 8, listOf("5")),
        CountryPhoneSpec("Cyprus", "357", 8, listOf("95", "96", "97", "99")),
        CountryPhoneSpec("Czechia", "420", 9, listOf("601", "602", "603", "604", "605", "606", "607", "608", "72", "73", "77")),
        CountryPhoneSpec("Côte d’Ivoire", "225", 10, listOf("01", "05", "07")),
        CountryPhoneSpec("Democratic Republic of the Congo", "243", 9, listOf("81", "82", "84", "85", "89", "90", "97", "99")),
        CountryPhoneSpec("Denmark", "45", 8, listOf("2", "30", "31", "40", "41", "42", "50", "51", "52", "53", "60", "61")),
        CountryPhoneSpec("Djibouti", "253", 8, listOf("77")),
        CountryPhoneSpec("Dominica", "1", 10, listOf("76723", "76724", "76727", "76761")),
        CountryPhoneSpec("Dominican Republic", "1", 10, listOf("8095", "8097", "8294", "8297", "8494", "8498")),
        CountryPhoneSpec("Ecuador", "593", 9, listOf("96", "97", "98", "99")),
        CountryPhoneSpec("Egypt", "20", 10, listOf("10", "11", "12", "15")),
        CountryPhoneSpec("El Salvador", "503", 8, listOf("6", "7")),
        CountryPhoneSpec("Equatorial Guinea", "240", 9, listOf("222", "551")),
        CountryPhoneSpec("Eritrea", "291", 7, listOf("7")),
        CountryPhoneSpec("Estonia", "372", 8, listOf("51", "52", "53", "54", "55", "56", "58")),
        CountryPhoneSpec("Eswatini", "268", 8, listOf("76", "77", "78", "79")),
        CountryPhoneSpec("Ethiopia", "251", 9, listOf("91", "92", "93", "94", "96", "97")),
        CountryPhoneSpec("Fiji", "679", 7, listOf("7", "8", "9")),
        CountryPhoneSpec("Finland", "358", 9, listOf("40", "41", "44", "45", "46", "50")),
        CountryPhoneSpec("France", "33", 9, listOf("6", "7")),
        CountryPhoneSpec("Gabon", "241", 8, listOf("06", "07", "62", "65", "66", "74", "77")),
        CountryPhoneSpec("Gambia", "220", 7, listOf("2", "3", "5", "6", "7", "9")),
        CountryPhoneSpec("Georgia", "995", 9, listOf("514", "551", "555", "557", "558", "568", "571", "574", "577", "591", "593", "595", "597", "598", "599")),
        CountryPhoneSpec("Germany", "49", 10, listOf("151", "152", "157", "159", "160", "162", "163", "170", "171", "172", "173", "174", "175", "176", "177", "178", "179")),
        CountryPhoneSpec("Ghana", "233", 9, listOf("20", "23", "24", "26", "27", "50", "54", "55", "59")),
        CountryPhoneSpec("Greece", "30", 10, listOf("690", "693", "694", "695", "697", "698", "699")),
        CountryPhoneSpec("Grenada", "1", 10, listOf("47340", "47341", "47342", "47353")),
        CountryPhoneSpec("Guatemala", "502", 8, listOf("3", "4", "5")),
        CountryPhoneSpec("Guinea", "224", 9, listOf("61", "62", "65", "66")),
        CountryPhoneSpec("Guinea-Bissau", "245", 9, listOf("95", "96", "97")),
        CountryPhoneSpec("Guyana", "592", 7, listOf("60", "61", "62", "63", "64", "65", "66", "67", "68", "69")),
        CountryPhoneSpec("Haiti", "509", 8, listOf("31", "34", "36", "37", "38", "44", "46", "47", "48")),
        CountryPhoneSpec("Honduras", "504", 8, listOf("3", "8", "9")),
        CountryPhoneSpec("Hungary", "36", 9, listOf("20", "30", "31", "50", "70")),
        CountryPhoneSpec("Iceland", "354", 7, listOf("6", "7", "8")),
        CountryPhoneSpec("India", "91", 10, listOf("6", "7", "8", "9")),
        CountryPhoneSpec("Indonesia", "62", 10, listOf("811", "812", "813", "815", "816", "817", "818", "819", "821", "822", "852", "853", "856", "857", "858", "877", "878")),
        CountryPhoneSpec("Iran", "98", 10, listOf("912", "913", "915", "917", "919", "935", "936", "937", "938", "939")),
        CountryPhoneSpec("Iraq", "964", 10, listOf("75", "77", "78", "79")),
        CountryPhoneSpec("Ireland", "353", 9, listOf("83", "85", "86", "87", "89")),
        CountryPhoneSpec("Israel", "972", 9, listOf("50", "52", "53", "54", "55", "58")),
        CountryPhoneSpec("Italy", "39", 10, listOf("320", "328", "329", "330", "333", "335", "338", "339", "340", "347", "348", "349", "366", "380", "388", "389")),
        CountryPhoneSpec("Jamaica", "1", 10, listOf("8763", "8764", "8765", "8768")),
        CountryPhoneSpec("Japan", "81", 10, listOf("70", "80", "90")),
        CountryPhoneSpec("Jordan", "962", 9, listOf("77", "78", "79")),
        CountryPhoneSpec("Kazakhstan", "7", 10, listOf("701", "702", "705", "707", "747", "771", "775", "777", "778")),
        CountryPhoneSpec("Kenya", "254", 9, listOf("70", "71", "72", "74", "75", "79", "11")),
        CountryPhoneSpec("Kiribati", "686", 8, listOf("72", "73")),
        CountryPhoneSpec("Kuwait", "965", 8, listOf("5", "6", "9")),
        CountryPhoneSpec("Kyrgyzstan", "996", 9, listOf("50", "55", "70", "77", "99")),
        CountryPhoneSpec("Laos", "856", 10, listOf("202", "205", "207", "209")),
        CountryPhoneSpec("Latvia", "371", 8, listOf("2")),
        CountryPhoneSpec("Lebanon", "961", 8, listOf("70", "71", "76", "78", "79", "81")),
        CountryPhoneSpec("Lesotho", "266", 8, listOf("5", "6")),
        CountryPhoneSpec("Liberia", "231", 9, listOf("77", "88")),
        CountryPhoneSpec("Libya", "218", 9, listOf("91", "92", "94", "95")),
        CountryPhoneSpec("Liechtenstein", "423", 7, listOf("66", "73", "74", "77", "78", "79")),
        CountryPhoneSpec("Lithuania", "370", 8, listOf("6")),
        CountryPhoneSpec("Luxembourg", "352", 9, listOf("621", "661", "691")),
        CountryPhoneSpec("Madagascar", "261", 9, listOf("32", "33", "34", "38")),
        CountryPhoneSpec("Malawi", "265", 9, listOf("88", "98", "99")),
        CountryPhoneSpec("Malaysia", "60", 9, listOf("10", "11", "12", "13", "14", "16", "17", "18", "19")),
        CountryPhoneSpec("Maldives", "960", 7, listOf("7", "9")),
        CountryPhoneSpec("Mali", "223", 8, listOf("6", "7", "9")),
        CountryPhoneSpec("Malta", "356", 8, listOf("77", "79", "99")),
        CountryPhoneSpec("Marshall Islands", "692", 7, listOf("455", "456", "235")),
        CountryPhoneSpec("Mauritania", "222", 8, listOf("2", "3", "4")),
        CountryPhoneSpec("Mauritius", "230", 8, listOf("5")),
        CountryPhoneSpec("Mexico", "52", 10, listOf("55", "33", "81", "442", "656")),
        CountryPhoneSpec("Micronesia", "691", 7, listOf("320", "330", "350", "370")),
        CountryPhoneSpec("Moldova", "373", 8, listOf("60", "68", "69", "78", "79")),
        CountryPhoneSpec("Monaco", "377", 8, listOf("6")),
        CountryPhoneSpec("Mongolia", "976", 8, listOf("80", "85", "86", "88", "89", "91", "95", "99")),
        CountryPhoneSpec("Montenegro", "382", 8, listOf("67", "68", "69")),
        CountryPhoneSpec("Morocco", "212", 9, listOf("6", "7")),
        CountryPhoneSpec("Mozambique", "258", 9, listOf("82", "83", "84", "85", "86", "87")),
        CountryPhoneSpec("Myanmar", "95", 9, listOf("92", "94", "96", "97", "98", "99")),
        CountryPhoneSpec("Namibia", "264", 9, listOf("81", "85")),
        CountryPhoneSpec("Nauru", "674", 7, listOf("556", "557", "558")),
        CountryPhoneSpec("Nepal", "977", 10, listOf("980", "981", "982", "984", "985", "986")),
        CountryPhoneSpec("Netherlands", "31", 9, listOf("6")),
        CountryPhoneSpec("New Zealand", "64", 9, listOf("21", "22", "27", "29")),
        CountryPhoneSpec("Nicaragua", "505", 8, listOf("5", "7", "8")),
        CountryPhoneSpec("Niger", "227", 8, listOf("80", "88", "89", "90", "91", "92", "93", "94", "96", "97", "98", "99")),
        CountryPhoneSpec("Nigeria", "234", 10, listOf("703", "706", "802", "803", "805", "806", "809", "810", "813", "814", "816", "903")),
        CountryPhoneSpec("North Korea", "850", 9, listOf("191", "192", "193")),
        CountryPhoneSpec("North Macedonia", "389", 8, listOf("70", "71", "72", "75", "76", "77", "78")),
        CountryPhoneSpec("Norway", "47", 8, listOf("4", "9")),
        CountryPhoneSpec("Oman", "968", 8, listOf("7", "9")),
        CountryPhoneSpec("Pakistan", "92", 10, listOf("30", "31", "32", "33", "34")),
        CountryPhoneSpec("Palau", "680", 7, listOf("77", "88")),
        CountryPhoneSpec("Palestine", "970", 9, listOf("56", "59")),
        CountryPhoneSpec("Panama", "507", 8, listOf("6")),
        CountryPhoneSpec("Papua New Guinea", "675", 8, listOf("70", "71", "72", "73", "74", "75", "76", "79", "81")),
        CountryPhoneSpec("Paraguay", "595", 9, listOf("96", "97", "98", "99")),
        CountryPhoneSpec("Peru", "51", 9, listOf("9")),
        CountryPhoneSpec("Philippines", "63", 10, listOf("905", "906", "915", "916", "917", "918", "919", "920", "927", "928", "939", "945", "956", "977", "995")),
        CountryPhoneSpec("Poland", "48", 9, listOf("50", "51", "53", "57", "60", "66", "69", "72", "73", "78", "79", "88")),
        CountryPhoneSpec("Portugal", "351", 9, listOf("91", "92", "93", "96")),
        CountryPhoneSpec("Qatar", "974", 8, listOf("3", "5", "6", "7")),
        CountryPhoneSpec("Romania", "40", 9, listOf("72", "73", "74", "75", "76", "77", "78")),
        CountryPhoneSpec("Russia", "7", 10, listOf("903", "905", "910", "915", "916", "925", "926", "965", "985")),
        CountryPhoneSpec("Rwanda", "250", 9, listOf("72", "73", "78", "79")),
        CountryPhoneSpec("Saint Kitts and Nevis", "1", 10, listOf("86966", "86976")),
        CountryPhoneSpec("Saint Lucia", "1", 10, listOf("75848", "75871", "75872")),
        CountryPhoneSpec("Saint Vincent and the Grenadines", "1", 10, listOf("78443", "78445", "78449", "78452")),
        CountryPhoneSpec("Samoa", "685", 7, listOf("72", "75", "76", "77")),
        CountryPhoneSpec("San Marino", "378", 10, listOf("66")),
        CountryPhoneSpec("Sao Tome and Principe", "239", 7, listOf("98", "99")),
        CountryPhoneSpec("Saudi Arabia", "966", 9, listOf("50", "53", "54", "55", "56", "58", "59")),
        CountryPhoneSpec("Senegal", "221", 9, listOf("70", "76", "77", "78")),
        CountryPhoneSpec("Serbia", "381", 9, listOf("60", "61", "62", "63", "64", "65", "66", "69")),
        CountryPhoneSpec("Seychelles", "248", 7, listOf("25", "26", "27", "28")),
        CountryPhoneSpec("Sierra Leone", "232", 8, listOf("30", "33", "34", "76", "77", "78", "79", "88", "99")),
        CountryPhoneSpec("Singapore", "65", 8, listOf("8", "9")),
        CountryPhoneSpec("Slovakia", "421", 9, listOf("90", "91", "94")),
        CountryPhoneSpec("Slovenia", "386", 8, listOf("30", "31", "40", "41", "51", "70", "71")),
        CountryPhoneSpec("Solomon Islands", "677", 7, listOf("74", "75", "76", "77", "78", "84", "85")),
        CountryPhoneSpec("Somalia", "252", 9, listOf("61", "62", "63", "65", "66")),
        CountryPhoneSpec("South Africa", "27", 9, listOf("60", "61", "62", "63", "64", "65", "66", "67", "71", "72", "73", "74", "76", "78", "79", "81", "82", "83", "84")),
        CountryPhoneSpec("South Korea", "82", 10, listOf("10")),
        CountryPhoneSpec("South Sudan", "211", 9, listOf("91", "92", "95", "97", "98")),
        CountryPhoneSpec("Spain", "34", 9, listOf("6", "7")),
        CountryPhoneSpec("Sri Lanka", "94", 9, listOf("70", "71", "72", "75", "76", "77", "78")),
        CountryPhoneSpec("Sudan", "249", 9, listOf("90", "91", "92", "96", "99")),
        CountryPhoneSpec("Suriname", "597", 7, listOf("71", "72", "85", "86", "87", "88", "89")),
        CountryPhoneSpec("Sweden", "46", 9, listOf("70", "72", "73", "76", "79")),
        CountryPhoneSpec("Switzerland", "41", 9, listOf("76", "77", "78", "79")),
        CountryPhoneSpec("Syria", "963", 9, listOf("93", "94", "95", "96", "98", "99")),
        CountryPhoneSpec("Tajikistan", "992", 9, listOf("50", "55", "77", "88", "90", "91", "92", "93", "98")),
        CountryPhoneSpec("Tanzania", "255", 9, listOf("65", "67", "68", "71", "74", "75", "76", "78")),
        CountryPhoneSpec("Thailand", "66", 9, listOf("6", "8", "9")),
        CountryPhoneSpec("Timor-Leste", "670", 8, listOf("77", "78")),
        CountryPhoneSpec("Togo", "228", 8, listOf("70", "90", "91", "92", "93", "96", "97", "98", "99")),
        CountryPhoneSpec("Tonga", "676", 7, listOf("77", "78", "84", "86", "87", "88")),
        CountryPhoneSpec("Trinidad and Tobago", "1", 10, listOf("8683", "8684", "8687")),
        CountryPhoneSpec("Tunisia", "216", 8, listOf("2", "4", "5", "9")),
        CountryPhoneSpec("Turkey", "90", 10, listOf("50", "53", "54", "55")),
        CountryPhoneSpec("Turkmenistan", "993", 8, listOf("61", "62", "63", "64", "65", "66", "67", "68", "69")),
        CountryPhoneSpec("Tuvalu", "688", 7, listOf("70", "90")),
        CountryPhoneSpec("Uganda", "256", 9, listOf("70", "71", "72", "75", "76", "77", "78", "79")),
        CountryPhoneSpec("Ukraine", "380", 9, listOf("50", "63", "66", "67", "68", "73", "93", "95", "96", "97", "98", "99")),
        CountryPhoneSpec("United Arab Emirates", "971", 9, listOf("50", "52", "54", "55", "56", "58")),
        CountryPhoneSpec("United Kingdom", "44", 10, listOf("74", "75", "77", "78", "79")),
        CountryPhoneSpec("United States", "1", 10, listOf("2015", "2024", "2126", "2137", "3058", "3104", "3125", "4046", "4157", "5128", "6179", "6463", "7024", "7135", "7186", "8187", "9178")),
        CountryPhoneSpec("Uruguay", "598", 8, listOf("91", "92", "93", "94", "95", "96", "97", "98", "99")),
        CountryPhoneSpec("Uzbekistan", "998", 9, listOf("90", "91", "93", "94", "95", "97", "98", "99")),
        CountryPhoneSpec("Vanuatu", "678", 7, listOf("5", "7")),
        CountryPhoneSpec("Vatican City", "39", 10, listOf("06698")),
        CountryPhoneSpec("Venezuela", "58", 10, listOf("412", "414", "416", "424", "426")),
        CountryPhoneSpec("Vietnam", "84", 9, listOf("3", "5", "7", "8", "9")),
        CountryPhoneSpec("Yemen", "967", 9, listOf("70", "71", "73", "77")),
        CountryPhoneSpec("Zambia", "260", 9, listOf("76", "77", "95", "96", "97")),
        CountryPhoneSpec("Zimbabwe", "263", 9, listOf("71", "73", "77", "78"))
    )

    fun findByName(name: String?): CountryPhoneSpec? {
        if (name.isNullOrBlank() || name.equals(RANDOM_COUNTRY_KEY, ignoreCase = true)) return null
        return ALL_COUNTRIES.firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }
    }

    fun formatDisplayLabel(selectedKey: String?): String {
        if (selectedKey.isNullOrBlank() || selectedKey.equals(RANDOM_COUNTRY_KEY, ignoreCase = true)) {
            return AppLanguageManager.trMeta(
                "🎲 Random Country (All ${ALL_COUNTRIES.size})",
                "🎲 র‍্যান্ডম দেশ (সব ${ALL_COUNTRIES.size}টি)"
            )
        }
        val spec = findByName(selectedKey) ?: return "🇧🇩 Bangladesh (+880)"
        return "🌍 ${spec.name} (+${spec.dialCode})"
    }

    fun generateRandomPhone(selectedKey: String?): GeneratedCountryPhone {
        val spec = if (selectedKey.isNullOrBlank() || selectedKey.equals(RANDOM_COUNTRY_KEY, ignoreCase = true)) {
            ALL_COUNTRIES[Random.nextInt(ALL_COUNTRIES.size)]
        } else {
            findByName(selectedKey) ?: ALL_COUNTRIES.first { it.name == "Bangladesh" }
        }
        val prefix = spec.prefixes[Random.nextInt(spec.prefixes.size)]
        val remaining = (spec.nationalLen - prefix.length).coerceAtLeast(1)
        val sb = StringBuilder(prefix)
        for (i in 0 until remaining) {
            sb.append(Random.nextInt(10))
        }
        val national = sb.toString()
        val withPlus = "+${spec.dialCode}$national"
        val withoutPlus = "${spec.dialCode}$national"
        return GeneratedCountryPhone(
            countryName = spec.name,
            dialCode = spec.dialCode,
            nationalNumber = national,
            withPlus = withPlus,
            withoutPlus = withoutPlus
        )
    }
}
