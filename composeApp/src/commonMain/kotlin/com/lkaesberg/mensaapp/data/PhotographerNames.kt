package com.lkaesberg.mensaapp.data

/**
 * Anonymous photographer names like "Hungriger Knödel". The server knows a
 * photographer only as a number made from their install's id
 * (photographer_seed in the photo_info / photo_leaderboard RPCs); this turns
 * it into a name in the reader's language. The lists line up word for word,
 * so the same photographer is "Hungry Dumpling" in English. All German nouns
 * are masculine, so the adjectives are in the matching form.
 *
 * Changing the lists or their order renames everybody: only append, and
 * always to both languages at once.
 */
object PhotographerNames {
    private val adjectivesDe = listOf(
        "Hungriger", "Flinker", "Knuspriger", "Mutiger", "Fröhlicher", "Neugieriger", "Gemütlicher", "Schlauer",
        "Wilder", "Leiser", "Eiliger", "Verschlafener", "Pfiffiger", "Würziger", "Goldener", "Lässiger",
        "Tapferer", "Heiterer", "Kecker", "Munterer", "Kühner", "Feiner", "Flauschiger", "Hellwacher",
        "Treuer", "Wackerer", "Sonniger", "Kleiner", "Großer", "Pünktlicher", "Gelassener", "Satter",
    )
    private val adjectivesEn = listOf(
        "Hungry", "Swift", "Crispy", "Brave", "Cheerful", "Curious", "Cozy", "Clever",
        "Wild", "Quiet", "Hasty", "Sleepy", "Nifty", "Spicy", "Golden", "Laid-back",
        "Valiant", "Jolly", "Cheeky", "Lively", "Bold", "Fancy", "Fluffy", "Wide-awake",
        "Loyal", "Plucky", "Sunny", "Little", "Big", "Punctual", "Calm", "Well-fed",
    )
    private val nounsDe = listOf(
        "Knödel", "Pfannkuchen", "Hamster", "Igel", "Dachs", "Fuchs", "Uhu", "Biber",
        "Waschbär", "Pinguin", "Löffel", "Feinschmecker", "Koch", "Kürbis", "Spargel", "Brokkoli",
        "Keks", "Pudding", "Krapfen", "Toast", "Muffin", "Apfel", "Pfeffer", "Kakao",
        "Espresso", "Burger", "Strudel", "Eintopf", "Tofu", "Lachs", "Spatz", "Otter",
    )
    private val nounsEn = listOf(
        "Dumpling", "Pancake", "Hamster", "Hedgehog", "Badger", "Fox", "Owl", "Beaver",
        "Raccoon", "Penguin", "Spoon", "Foodie", "Chef", "Pumpkin", "Asparagus", "Broccoli",
        "Cookie", "Pudding", "Doughnut", "Toast", "Muffin", "Apple", "Pepper", "Cocoa",
        "Espresso", "Burger", "Strudel", "Stew", "Tofu", "Salmon", "Sparrow", "Otter",
    )

    /**
     * The picture for each noun, in the same order: the avatar next to the
     * name. Asparagus and tofu have no emoji of their own, so they get a
     * sprout and chopsticks.
     */
    private val nounEmoji = listOf(
        "🥟", "🥞", "🐹", "🦔", "🦡", "🦊", "🦉", "🦫",
        "🦝", "🐧", "🥄", "😋", "🧑‍🍳", "🎃", "🌱", "🥦",
        "🍪", "🍮", "🍩", "🍞", "🧁", "🍎", "🌶️", "🍫",
        "☕", "🍔", "🥧", "🍲", "🥢", "🐟", "🐦", "🦦",
    )

    /** How many avatar background colours there are (see [avatarColor]). */
    const val AVATAR_COLORS = 8

    /** How many different names there are. */
    val count: Int get() = adjectivesDe.size * nounsDe.size

    /** The name for the photographer number [seed] from the server. */
    fun name(seed: Int, locale: Locale): String {
        val n = seed.toLong() and 0xFFFFFFFFL
        val adjective = (n % adjectivesDe.size).toInt()
        val noun = nounIndex(seed)
        return when (locale) {
            Locale.De -> "${adjectivesDe[adjective]} ${nounsDe[noun]}"
            Locale.En -> "${adjectivesEn[adjective]} ${nounsEn[noun]}"
        }
    }

    /** The emoji that goes with the photographer's noun ("Kecker Uhu" → 🦉). */
    fun emoji(seed: Int): String = nounEmoji[nounIndex(seed)]

    /**
     * Which of the [AVATAR_COLORS] backgrounds the photographer gets. Taken
     * from bits the name doesn't use, so two owls usually differ in colour.
     */
    fun avatarColor(seed: Int): Int {
        val n = seed.toLong() and 0xFFFFFFFFL
        return ((n / (adjectivesDe.size * nounsDe.size)) % AVATAR_COLORS).toInt()
    }

    private fun nounIndex(seed: Int): Int {
        val n = seed.toLong() and 0xFFFFFFFFL
        return ((n / adjectivesDe.size) % nounsDe.size).toInt()
    }

    internal fun listsLineUp(): Boolean =
        adjectivesDe.size == adjectivesEn.size && nounsDe.size == nounsEn.size &&
            nounEmoji.size == nounsDe.size && nounEmoji.toSet().size == nounEmoji.size &&
            adjectivesDe.toSet().size == adjectivesDe.size && nounsDe.toSet().size == nounsDe.size
}
