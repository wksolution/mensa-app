package com.lkaesberg.mensaapp

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.ui.graphics.vector.ImageVector
import com.lkaesberg.mensaapp.data.Locale
import com.lkaesberg.mensaapp.photo.photoCaptureSupported
import com.russhwolf.settings.Settings

/**
 * The biggest changes of a bigger update, shown once as an overview when the
 * app is opened after it.
 *
 * To announce an update: add an [Announcement] with the next [Announcement.id]
 * at the top of [WhatsNew.announcements], with its few biggest changes. Everyone
 * who already uses the app sees it on their next start, once. New users don't:
 * finishing the onboarding marks every announcement as seen.
 */
class Announcement(
    val id: Int,
    val highlights: List<Highlight>,
    /** False skips the whole announcement here, e.g. one only for iPhone. */
    val available: Boolean = true,
)

class Highlight(
    val icon: ImageVector,
    private val de: Pair<String, String>,   // title to text
    private val en: Pair<String, String>,
    /** False leaves it out where it can't be used, e.g. the camera on the web. */
    val available: Boolean = true,
) {
    fun title(locale: Locale): String = (if (locale == Locale.De) de else en).first
    fun text(locale: Locale): String = (if (locale == Locale.De) de else en).second
}

object WhatsNew {
    private const val SEEN_KEY = "whats_new_seen"

    private val camera = Highlight(
        icon = Icons.Filled.PhotoCamera,
        de = "Fotografiere dein Essen" to
            "Öffne ein Gericht von heute und tippe oben auf die Kamera. Dein Foto sehen dann alle in der App. Das geht auch bei Beilagen und Desserts.",
        en = "Photograph your food" to
            "Open one of today's dishes and tap the camera at the top. Everyone in the app then sees your photo. Works for sides and desserts too.",
        available = photoCaptureSupported,
    )

    val announcements: List<Announcement> = listOf(
        Announcement(
            id = 5, // photo likes, avatars with level rings and the crown, favourite reminders (now on iPhone too), connecting devices
            highlights = listOf(
                Highlight(
                    icon = Icons.Filled.Favorite,
                    de = "Likes für Fotos" to
                        "Tippe unter einem Foto auf das Herz. Das beliebteste Foto eines Gerichts steht vorne, und die Foto-Rangliste zählt jetzt auch Likes.",
                    en = "Like photos" to
                        "Tap the heart below a photo. A dish's most-liked photo comes first, and the photo leaderboard now counts likes too.",
                ),
                Highlight(
                    icon = Icons.Filled.EmojiEvents,
                    de = "Ringe und Krone" to
                        "Dein Fotografen-Name hat jetzt ein Bild. Ab 15, 50 und 150 Fotos bekommt es einen Ring in Bronze, Silber und Gold, und wessen Fotos in der Woche am häufigsten gesehen wurden, trägt die Krone.",
                    en = "Rings and a crown" to
                        "Your photographer name now has a picture. At 15, 50 and 150 photos it gets a bronze, silver and gold ring, and whoever's photos were seen most that week wears the crown.",
                    available = photoCaptureSupported,
                ),
                Highlight(
                    icon = Icons.Filled.NotificationsActive,
                    de = "Favoriten-Erinnerung" to
                        "Schalte sie in den Einstellungen ein: Am Tag, an dem ein Lieblingsgericht auf dem Plan steht, meldet sich die App mit Mensa und Preis.",
                    en = "Favorite reminder" to
                        "Turn it on in Settings: on the day a favorite dish is on the menu, the app tells you where and for how much.",
                    available = !getPlatform().isWeb,
                ),
                Highlight(
                    icon = Icons.Filled.Devices,
                    de = "Geräte verbinden" to
                        "Neues Handy oder auch im Web? In den Einstellungen unter „Geräte verbinden“ zeigt ein Gerät einen Code, das andere gibt ihn ein. Danach sind Fotos, Likes, Bewertungen und Favoriten auf beiden dieselben.",
                    en = "Connect devices" to
                        "New phone, or the web too? In Settings under “Connect devices”, one device shows a code and the other enters it. After that, photos, likes, ratings and favorites are the same on both.",
                ),
            ),
        ),
        Announcement(
            id = 4, // the usual day per canteen instead of the three raw numbers; deleting your own photo; views and leaderboard
            highlights = listOf(
                Highlight(
                    icon = Icons.Filled.BarChart,
                    de = "Wann ist es voll?" to
                        "Tippe oben auf den Namen deiner Mensa: Dort siehst du für jeden Wochentag, wann es meist am vollsten ist, und ob gerade mehr oder weniger los ist als sonst.",
                    en = "When is it busy?" to
                        "Tap your canteen's name at the top to see, for each weekday, when it's usually busiest and whether it's busier or quieter than usual right now.",
                ),
                Highlight(
                    icon = Icons.Filled.Delete,
                    de = "Eigene Fotos löschen" to
                        "Unter deinen eigenen Fotos steht jetzt „Löschen“. Damit nimmst du ein Foto für alle wieder heraus.",
                    en = "Delete your own photos" to
                        "Your own photos now have “Delete” below them, which takes a photo down for everyone.",
                    available = photoCaptureSupported,
                ),
                Highlight(
                    icon = Icons.Filled.EmojiEvents,
                    de = "Wer sieht deine Fotos?" to
                        "Unter deinen Fotos steht jetzt, wie viele Leute sie gesehen haben, unter einem zufälligen Namen. Im Menü findest du die Foto-Rangliste.",
                    en = "Who sees your photos?" to
                        "Your photos now show how many people saw them, under a random name. The photo leaderboard is in the menu.",
                    available = photoCaptureSupported,
                ),
            ),
        ),
        Announcement(
            id = 3, // the tidied feed: lunch/afternoon switch, one-line sides, earlier days
            highlights = listOf(
                Highlight(
                    icon = Icons.Filled.Schedule,
                    de = "Mittag oder Nachmittag" to
                        "Über der Liste wählst du jetzt, welches Angebot du siehst. Ab 14:30 Uhr öffnet die App mit dem Nachmittag.",
                    en = "Lunch or afternoon" to
                        "Above the list you now pick which service you see. From 2:30 pm the app opens on the afternoon.",
                ),
                Highlight(
                    icon = Icons.Filled.ViewAgenda,
                    de = "Aufgeräumte Gerichte" to
                        "Der Preis steht oben rechts, die Beilagen in einer Zeile. So siehst du auf einen Blick, was es gibt.",
                    en = "Tidier dishes" to
                        "The price is at the top right, the sides in one line. You see at a glance what's on.",
                ),
                Highlight(
                    icon = Icons.Filled.History,
                    de = "Frühere Tage" to
                        "Wische die Tage oben nach rechts und sieh nach, was es in den letzten zwei Wochen gab.",
                    en = "Earlier days" to
                        "Swipe the days at the top to the right to see what was served in the last two weeks.",
                ),
            ),
        ),
        Announcement(
            // The camera came to iPhone after announcement 1, which iPhone users saw without it.
            id = 2,
            highlights = listOf(camera),
            available = getPlatform().isIos,
        ),
        Announcement(
            id = 1, // the release after v1.3.7: guest photos, ratings and side pictures from 1.3.x
            highlights = listOf(
                camera,
                Highlight(
                    icon = Icons.Filled.Star,
                    de = "Bewerte Gerichte" to
                        "Gib einem Gericht auf seiner Seite 1 bis 5 Sterne, sobald es serviert wurde.",
                    en = "Rate dishes" to
                        "Give a dish 1 to 5 stars on its page once it has been served.",
                ),
                Highlight(
                    icon = Icons.Filled.Restaurant,
                    de = "Bilder für Beilagen" to
                        "Beilagen haben jetzt Bilder. Auf der Seite eines Gerichts öffnest du eine Beilage mit einem Tipp.",
                    en = "Pictures for sides" to
                        "Sides now have pictures. On a dish's page, tap a side to open it.",
                ),
            ),
        ),
    )

    /**
     * What a guest who last saw announcement [seenId] hasn't seen yet, newest
     * first, so someone skipping several updates gets all of them at once.
     * Nothing before the onboarding is done: a new user has nothing to catch up on.
     * A highlight that several of those announcements repeat shows once.
     */
    fun unseen(seenId: Int, onboarded: Boolean, all: List<Announcement> = announcements): List<Highlight> =
        if (!onboarded) emptyList()
        else all.filter { it.id > seenId && it.available }.sortedByDescending { it.id }
            .flatMap { it.highlights }.filter { it.available }.distinct()

    fun pending(settings: Settings): List<Highlight> =
        unseen(settings.getInt(SEEN_KEY, 0), settings.getBoolean("onboarded", false))

    fun markSeen(settings: Settings) {
        settings.putInt(SEEN_KEY, announcements.maxOfOrNull { it.id } ?: 0)
    }
}
