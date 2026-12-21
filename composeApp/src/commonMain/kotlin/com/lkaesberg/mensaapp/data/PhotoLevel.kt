package com.lkaesberg.mensaapp.data

/**
 * A photographer's level, from how many approved photos they posted in
 * total. Drawn as a ring around their avatar. The bars are meant to take
 * time: posting every weekday, bronze comes after about three weeks, silver
 * after about two months and gold after about a semester.
 */
enum class PhotoLevel(val from: Int) {
    None(0), Bronze(15), Silver(50), Gold(150);

    /** The level after this one, null at the top. */
    val next: PhotoLevel? get() = entries.getOrNull(ordinal + 1)

    companion object {
        /** The level for [photos] in total; null (hidden from the leaderboard) is no level. */
        fun of(photos: Int?): PhotoLevel =
            if (photos == null) None else entries.last { photos >= it.from }
    }
}
