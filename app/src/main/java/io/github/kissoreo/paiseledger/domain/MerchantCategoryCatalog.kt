package io.github.kissoreo.paiseledger.domain

/** A deterministic word/brand match from the original offline merchant catalog. */
data class MerchantCategoryMatch(
    val categoryName: String,
    val matchedWord: String
)

/**
 * Original, built-in vocabulary for common Indian narrations. This is deliberately
 * not a copy of another app's rules and requires no network or per-shop maintenance.
 * Longer, more specific words win; conflicting equally specific evidence is Unsure.
 */
object MerchantCategoryCatalog {
    private data class Entry(val category: String, val words: List<String>)

    private val entries = listOf(
        // Hardware and electrical accessories.
        Entry("Hardware", listOf("hardware", "hardware store", "Havells", "Polycab", "Syska", "Delfino", "Anchor")),
        // Business-to-business trader and marketplace narrations.
        Entry("Traders", listOf("trader", "traders", "IndiaMART", "Justdial", "TradeIndia", "Udaan")),
        // General stores and retail chains.
        Entry("Stores", listOf("store", "stores", "DMart", "Avenue Supermarts", "Reliance Smart", "Reliance Retail", "Big Bazaar", "More Supermarket")),
        // Chemists and online medical shops.
        Entry("Medicals", listOf("medicals", "medical store", "Apollo Pharmacy", "Medplus", "PharmEasy", "Netmeds", "TATA 1mg", "1mg", "Wellness Forever")),
        // Cinema tickets and theatre chains.
        Entry("Cinemas", listOf("cinema", "cinemas", "PVR", "PVR Inox", "PVRINOX", "INOX", "Cinepolis", "Satyam Cinemas", "BookMyShow")),
        // Travel bookings and ticket narrations.
        Entry("Travels", listOf("travel", "travels", "IRCTC", "MakeMyTrip", "Cleartrip", "Yatra", "EaseMyTrip", "goibibo", "redBus")),
        // Society/building and bhavan maintenance narrations.
        Entry("Bhavan", listOf("bhavan", "society maintenance", "apartment maintenance", "building maintenance", "RWA")),
        // Additional common Indian merchant words and brands.
        Entry("Food", listOf("Swiggy", "Zomato", "Starbucks", "McDonald", "Dominos", "KFC", "Subway")),
        Entry("Fuel", listOf("Indian Oil", "Bharat Petroleum", "Hindustan Petroleum", "HP Petrol", "Shell")),
        Entry("Shopping", listOf("Amazon", "Flipkart", "Myntra", "Ajio")),
        Entry("Entertainment", listOf("Netflix", "Spotify", "ZEE5")),
        Entry("Electronics", listOf("Croma", "Vijay Sales", "Reliance Digital")),
        Entry("Clothing", listOf("Westside", "Central", "Libas", "W for Woman")),
        Entry("Jewellery", listOf("Tanishq", "Kalyan Jewellers", "Malabar Gold")),
        Entry("Education", listOf("Byju's", "Unacademy", "Coursera")),
        Entry("Rent", listOf("rent payment", "house rent")),
        Entry("Salary", listOf("salary credit", "salary payment"))
    )

    fun match(description: String): MerchantCategoryMatch? {
        val narration = StatementReferenceRules.removeReferences(description)
        val matches = entries.flatMap { entry ->
            entry.words.mapNotNull { word ->
                if (TextMatcher.containsWords(narration, word)) {
                    CatalogWord(entry.category, word)
                } else {
                    null
                }
            }
        }
        if (matches.isEmpty()) return null
        val longest = matches.maxOf { it.word.split(' ').size * 100 + it.word.length }
        val best = matches.filter { it.word.split(' ').size * 100 + it.word.length == longest }
        val categories = best.map { it.category }.distinct()
        if (categories.size != 1) return null
        val selected = best.maxByOrNull { it.word.length } ?: return null
        return MerchantCategoryMatch(selected.category, selected.word)
    }

    private data class CatalogWord(val category: String, val word: String)
}
