package dev.caraalink.web

/**
 * The web pages a car-side split may show.
 *
 * Kept as an enum rather than a free URL string so the pane can never be pointed somewhere a caller
 * invented at runtime, and so every entry has a name and a mark for the dock's tiles and the bar.
 *
 * [loginUrl] is where the phone-side sign-in screen starts. It is a separate address from [url] on
 * purpose: the point of that screen is the form, and hunting for the account menu on a mobile site
 * is exactly the friction it exists to remove. TV has no account, so its login URL is its own page.
 */
enum class WebTarget(
    val url: String,
    val title: String,
    val iconRes: Int,
    val loginUrl: String,
    /**
     * Ask for the desktop page instead of the mobile one.
     *
     * Netflix is the only entry that needs it: a mobile user agent gets "open the Netflix app" and
     * nothing else, while its desktop player will at least try to start. Whether it plays then
     * depends on the device's Widevine, not on this flag.
     */
    val desktopSite: Boolean = false,
) {
    YOUTUBE(
        "https://m.youtube.com", "YouTube", dev.caraalink.R.drawable.ic_web_youtube,
        "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fm.youtube.com%2F",
    ),
    YOUTUBE_MUSIC(
        "https://music.youtube.com", "YouTube Music", dev.caraalink.R.drawable.ic_web_ytmusic,
        "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fmusic.youtube.com%2F",
    ),
}
