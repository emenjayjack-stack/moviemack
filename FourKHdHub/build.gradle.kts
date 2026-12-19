// Use an integer for version numbers. Bump this when you ship a new build.
version = 1

cloudstream {
    description = "4KHDHub (4khdhub.lol) movies and web series with HubCloud/HubDrive download links."
    authors = listOf("ollie")

    /**
     * Status int:
     * 0: Down, 1: Ok, 2: Slow, 3: Beta only
     */
    status = 1

    tvTypes = listOf("Movie", "TvSeries")
    requiresResources = false
    language = "en"
    iconUrl = "https://4khdhub.lol/images/4KHDHUB-Bright-Logo.png"

    // Artifacts live on the main branch so the new repo needs no Actions/builds branch.
    buildBranch = "main"
}
