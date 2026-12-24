package com.music.spotui.ui.screens

/** Layout decisions for [WelcomeScreen] across portrait, phone landscape, tablet, and Android TV. */
internal data class WelcomeScreenMetrics(
    val splitHorizontal: Boolean,
    val compact: Boolean,
    val tightLandscape: Boolean,
    val contentHorizontalPaddingDp: Int,
    val contentVerticalPaddingDp: Int,
)

/** Rendering budget for [WelcomeScreen]'s background cover wall. */
internal data class CoverWallSpec(
    val columns: Int,
    val coversPerColumn: Int,
    val cycles: Int,
    val decodePx: Int,
    val animate: Boolean,
    val loadNetworkCovers: Boolean,
) {
    val totalTiles: Int get() = columns * coversPerColumn * cycles
}

/** Pure geometry and memory-budget helpers for [WelcomeScreen]. */
internal object WelcomeLayout {
    const val DEFAULT_COLUMNS = 4
    const val LITE_COLUMNS = 3
    const val COVERS_PER_COLUMN = 6
    const val SEAMLESS_CYCLES = 2
    const val DEFAULT_DECODE_PX = 192
    const val LITE_DECODE_PX = 128

    fun screenMetrics(widthDp: Float, heightDp: Float, isTv: Boolean): WelcomeScreenMetrics {
        val landscape = widthDp > heightDp
        val splitHorizontal = isTv || (landscape && (widthDp >= 520f || heightDp < 480f))
        val compact = heightDp < 600f
        val tightLandscape = splitHorizontal && !isTv && heightDp < 460f
        val horizontalPadding = when {
            isTv -> 48
            splitHorizontal && widthDp >= 760f -> 40
            splitHorizontal -> 20
            else -> 24
        }
        val verticalPadding = when {
            tightLandscape -> 12
            compact -> 16
            else -> 24
        }
        return WelcomeScreenMetrics(
            splitHorizontal = splitHorizontal,
            compact = compact,
            tightLandscape = tightLandscape,
            contentHorizontalPaddingDp = horizontalPadding,
            contentVerticalPaddingDp = verticalPadding,
        )
    }

    fun coverWallSpec(
        isLowRamOrLite: Boolean,
        reduceMotion: Boolean,
        isOnline: Boolean,
        dataSaverActive: Boolean,
    ): CoverWallSpec = CoverWallSpec(
        columns = if (isLowRamOrLite) LITE_COLUMNS else DEFAULT_COLUMNS,
        coversPerColumn = COVERS_PER_COLUMN,
        cycles = SEAMLESS_CYCLES,
        decodePx = if (isLowRamOrLite) LITE_DECODE_PX else DEFAULT_DECODE_PX,
        animate = !reduceMotion && !isLowRamOrLite,
        loadNetworkCovers = isOnline && !dataSaverActive,
    )

    /**
     * Vertical translation for a 2-cycle centered column so the loop wraps cleanly between
     * `-0.5 * cyclePx` and `+0.5 * cyclePx` without exposing either end of the column.
     */
    fun driftTranslationY(
        seconds: Float,
        speedPx: Float,
        cyclePx: Float,
        moveUp: Boolean,
    ): Float {
        if (cyclePx <= 0f || speedPx <= 0f) return 0f
        val raw = (seconds * speedPx) % cyclePx
        val shift = if (raw < 0f) raw + cyclePx else raw
        val halfCycle = cyclePx * 0.5f
        return if (moveUp) halfCycle - shift else shift - halfCycle
    }

    /**
     * Cover art of well-known albums for the welcome wall, from Apple's public artwork CDN
     * and Spotify's image CDN. Loaded through Glide; a drawn DemoTile shows while loading or offline.
     */
    val covers: List<String> = listOf(
        "Music122/v4/67/b5/01/67b501d5-362e-797e-7dbd-942b9e273084/22UM1IM24801.rgb.jpg", // Taylor Swift, Midnights
        "Music125/v4/2b/b9/fe/2bb9fef5-d7f3-8345-25a9-db0e79fde4e4/20UMGIM11048.rgb.jpg", // The Weeknd, After Hours
        "Music211/v4/92/9f/69/929f69f1-9977-3a44-d674-11f70c852d1b/24UMGIM36186.rgb.jpg", // Billie Eilish, Hit Me Hard and Soft
        "Music221/v4/54/28/14/54281424-eece-0935-299d-fdd2ab403f92/24UM1IM28978.rgb.jpg", // Kendrick Lamar, GNX
        "Music122/v4/62/93/13/6293132e-20ff-67ab-3d1f-96bb6797a6ba/196589564955.jpg", // SZA, SOS
        "Music126/v4/2a/19/fb/2a19fb85-2f70-9e44-f2a9-82abe679b88e/886449990061.jpg", // Harry Styles, Harry's House
        "Music116/v4/9e/0d/17/9e0d17e0-c068-fbd9-fd85-610cc87c86aa/23UMGIM71511.rgb.jpg", // Olivia Rodrigo, GUTS
        "Music126/v4/7d/4f/94/7d4f9468-56e1-3a2d-7186-c8088170ef58/196871341899.jpg", // Travis Scott, UTOPIA
        "Music221/v4/a1/1c/ca/a11ccab6-7d4c-e041-d028-998bcebeb709/24UMGIM61704.rgb.jpg", // Sabrina Carpenter, Short n' Sweet
        "Music112/v4/2e/88/88/2e8888ad-a0cf-eece-70a7-1ff81377a3ab/24UMGIM00198.rgb.jpg", // Ariana Grande, eternal sunshine
        "Music221/v4/b6/ef/ee/b6efeefa-fc99-37d1-ad21-0d769b2a4958/196872796971.jpg", // Tyler, The Creator, CHROMAKOPIA
        "Music211/v4/69/9c/b5/699cb5d6-115c-ff73-9d26-e57ea4350d72/887828031795.png", // Arctic Monkeys, AM
        "Music115/v4/e8/43/5f/e8435ffa-b6b9-b171-40ab-4ff3959ab661/886443919266.jpg", // Daft Punk, Random Access Memories
        "Music126/v4/9c/da/90/9cda90c9-df1a-078b-319c-bdf2801e8d1f/16UMGIM03373.rgb.jpg", // Rihanna, ANTI
        "Music128/v4/39/25/2d/39252d65-2d50-b991-0962-f7a98a761271/00602517483507.rgb.jpg", // Kanye West, Graduation
        "Music112/v4/fe/ba/43/feba43be-99e8-ad8c-9fad-1bfdea7a4e98/196589344267.jpg", // Beyonce, RENAISSANCE
        "Music126/v4/42/a0/c5/42a0c5e6-6b98-f1f9-7d6b-6d6c61aba562/23UMGIM84225.rgb.jpg", // Chappell Roan, Midwest Princess
        "Music211/v4/59/10/66/591066ea-3c85-3dfe-ef82-ffdbbcdfc8b9/12UMGIM00033.rgb.jpg", // Lana Del Rey, Born To Die
        "Music116/v4/4f/4b/ee/4f4bee71-d197-67ab-2a42-913dc416df0d/886449138869.jpg", // Doja Cat, Planet Her
        "Music115/v4/95/f5/87/95f587f7-21c3-d5f9-d81a-4350f9caa020/16UMGIM27643.rgb.jpg", // Drake, Views
        "Music115/v4/6c/13/27/6c13279a-399b-2631-3cb2-6233a91d7a53/19UMGIM78325.rgb.jpg", // Post Malone, Hollywood's Bleeding
        "Music125/v4/e3/47/a0/e347a0cc-87ce-5d05-d560-176c7d48f66e/075679904119.jpg", // Bruno Mars, 24K Magic
        "Music128/v4/ea/ac/03/eaac03e5-8e9d-847e-d5b9-af7dee6a970b/00606949063221.rgb.jpg", // Eminem, The Marshall Mathers LP
        "Music115/v4/5d/4d/f9/5d4df96a-e95e-2fe9-404a-5d570513762d/20UMGIM15390.rgb.jpg", // Lady Gaga, Chromatica
        "Music113/v4/7b/73/1f/7b731f7c-6d49-7368-50f4-3e907bdf89ea/0.jpg", // Akim Apachev, Gulyaipole
    ).map { "https://is1-ssl.mzstatic.com/image/thumb/$it/300x300bb.jpg" } +
        // Separatist (Spotify track 2AbA0a53nHOdeLsYveGrap), 300 px from Spotify's image CDN.
        "https://image-cdn-ak.spotifycdn.com/image/ab67616d00001e027eb2f4f27d2ccb4f950d7a19"
}
