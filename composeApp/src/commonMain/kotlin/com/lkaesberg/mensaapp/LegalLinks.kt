package com.lkaesberg.mensaapp

import com.lkaesberg.mensaapp.data.Locale

/**
 * Where to write about a photo, a deletion or anything else, also for people
 * who don't use the app. The same address is on the legal pages (docs/).
 */
const val CONTACT_EMAIL = "sral1248@gmail.com"

/** The imprint (docs/impressum.html, published with the web app). */
const val IMPRINT_URL = "https://mensa.larskaesberg.de/impressum.html"

/**
 * The privacy policy in the app's language, at [anchor] if given.
 *
 * It is docs/datenschutz.html (German) and docs/privacy.html (English), but the
 * link goes through the imprint, which forwards these anchors: until 2026-12
 * impressum.html itself was the privacy policy, so this address shows a privacy
 * policy whichever version of the site is live, and the links in older app
 * versions keep working.
 */
fun privacyPolicyUrl(locale: Locale, anchor: String? = null): String =
    IMPRINT_URL + "#" + (anchor ?: if (locale == Locale.En) "privacy" else "datenschutz")
