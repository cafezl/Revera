package com.music.spotui.data.offline

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class SafDownloadDirTest {

    @Test
    fun formatsExternalStorageAndSdCardTreeUris() {
        assertEquals(
            "Internal storage / Music/Revera",
            SafDownloadDir.formatTreeLabel("content://com.android.externalstorage.documents/tree/primary%3AMusic%2FRevera"),
        )
        assertEquals(
            "Internal storage",
            SafDownloadDir.formatTreeLabel("content://com.android.externalstorage.documents/tree/primary%3A"),
        )
        assertEquals(
            "SD card (1A2B-3C4D) / Music/Lossless Mix",
            SafDownloadDir.formatTreeLabel("content://com.android.externalstorage.documents/tree/1A2B-3C4D%3AMusic%2FLossless%20Mix"),
        )
        assertEquals(
            "SD card (9016-4EF8)",
            SafDownloadDir.formatTreeLabel("content://com.android.externalstorage.documents/tree/9016-4EF8%3A"),
        )
        assertEquals(
            "Documents / Audio",
            SafDownloadDir.formatTreeLabel("content://com.android.externalstorage.documents/tree/home%3AAudio"),
        )
    }

    @Test
    fun formatsDownloadsAndGenericProviderUris() {
        assertEquals(
            "Internal storage / Download/Revera",
            SafDownloadDir.formatTreeLabel("content://com.android.providers.downloads.documents/tree/raw%3A%2Fstorage%2Femulated%2F0%2FDownload%2FRevera"),
        )
        assertEquals(
            "Downloads",
            SafDownloadDir.formatTreeLabel("content://com.android.providers.downloads.documents/tree/downloads"),
        )
        assertEquals(
            "nas / FLAC",
            SafDownloadDir.formatTreeLabel("content://org.example.provider/tree/nas%3AFLAC"),
        )
        assertEquals("", SafDownloadDir.formatTreeLabel("   "))
    }

    @Test
    fun derivesLrcSidecarName() {
        assertEquals(
            "Artist - Track [abc123].lrc",
            SafDownloadDir.lrcSidecarName("Artist - Track [abc123].flac"),
        )
        assertEquals(
            "Daft Punk - R.A.M. [xyz].lrc",
            SafDownloadDir.lrcSidecarName("Daft Punk - R.A.M. [xyz].flac"),
        )
        assertEquals("plain.lrc", SafDownloadDir.lrcSidecarName("plain"))
    }

    @Test
    fun offlineTrackSerializationMigratesLegacyAndPreservesSafFields() {
        val legacyJson = JSONObject()
            .put("id", "track1")
            .put("title", "Song")
            .put("artist", "Artist")
            .put("file", "track1.flac")
            .put("cover", "track1.jpg")
            .put("public", true)

        val legacy = OfflineTrack.fromJson(legacyJson)
        assertFalse(legacy.isSaf)
        assertNull(legacy.contentUri)
        assertNull(legacy.treeUri)
        val reserializedLegacy = legacy.toJson()
        assertFalse(reserializedLegacy.has("contentUri"))
        assertFalse(reserializedLegacy.has("treeUri"))

        val treeUri = "content://com.android.externalstorage.documents/tree/1A2B-3C4D%3AMusic"
        val docUri = "$treeUri/document/1A2B-3C4D%3AMusic%2FArtist%20-%20Song%20%5Btrack1%5D.flac"
        val safTrack = legacy.copy(
            file = "Artist - Song [track1].flac",
            contentUri = docUri,
            treeUri = treeUri,
        )
        assertTrue(safTrack.isSaf)
        val roundTrip = OfflineTrack.fromJson(safTrack.toJson())
        assertTrue(roundTrip.isSaf)
        assertEquals(docUri, roundTrip.contentUri)
        assertEquals(treeUri, roundTrip.treeUri)
        assertEquals("Artist - Song [track1].flac", roundTrip.file)
        assertTrue(roundTrip.public)
    }

    @Test
    fun resolvesPrivateLegacyPublicAndSafLocations() {
        val root = Files.createTempDirectory("revera-resolve").toFile()
        try {
            val privateDir = File(root, "private").apply { mkdirs() }
            val reveraDir = File(root, "Download/Revera").apply { mkdirs() }
            val orpheonDir = File(root, "Download/Orpheon").apply { mkdirs() }
            val musicOrpheonDir = File(root, "Music/Orpheon").apply { mkdirs() }

            val baseTrack = OfflineTrack(
                trackId = "t1", title = "T", artist = "A", album = "Al", albumId = "al1",
                durationMs = 180_000L, coverUrl = "", file = "t1.flac", cover = "",
                source = "src", verified = true, bytes = 100L, addedAt = 1L,
            )

            // Private track always resolves to privateDir.
            val privateLoc = OfflineStore.resolveLocation(baseTrack, privateDir, reveraDir, orpheonDir, musicOrpheonDir)
            assertEquals(OfflineStore.AudioLocation.LocalFile(File(privateDir, "t1.flac")), privateLoc)

            // Legacy public fallback order: Download/Revera -> Download/Orpheon -> Music/Orpheon.
            val publicTrack = baseTrack.copy(file = "A - T [t1].flac", public = true)
            val fallbackMusic = OfflineStore.resolveLocation(publicTrack, privateDir, reveraDir, orpheonDir, musicOrpheonDir)
            assertEquals(OfflineStore.AudioLocation.LocalFile(File(musicOrpheonDir, publicTrack.file)), fallbackMusic)

            File(orpheonDir, publicTrack.file).writeText("orpheon")
            val foundOrpheon = OfflineStore.resolveLocation(publicTrack, privateDir, reveraDir, orpheonDir, musicOrpheonDir)
            assertEquals(OfflineStore.AudioLocation.LocalFile(File(orpheonDir, publicTrack.file)), foundOrpheon)

            File(reveraDir, publicTrack.file).writeText("revera")
            val foundRevera = OfflineStore.resolveLocation(publicTrack, privateDir, reveraDir, orpheonDir, musicOrpheonDir)
            assertEquals(OfflineStore.AudioLocation.LocalFile(File(reveraDir, publicTrack.file)), foundRevera)

            // SAF track takes precedence over file directories.
            val safUri = "content://com.android.externalstorage.documents/tree/1A2B-3C4D%3AMusic/document/1A2B-3C4D%3AMusic%2FA%20-%20T%20%5Bt1%5D.flac"
            val safTree = "content://com.android.externalstorage.documents/tree/1A2B-3C4D%3AMusic"
            val safTrack = publicTrack.copy(contentUri = safUri, treeUri = safTree)
            val foundSaf = OfflineStore.resolveLocation(safTrack, privateDir, reveraDir, orpheonDir, musicOrpheonDir)
            assertEquals(OfflineStore.AudioLocation.Saf(safUri, safTree), foundSaf)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun loadPreservesSafEntriesAndExcludesThemFromPrivateEncryptionList() {
        val root = Files.createTempDirectory("revera-saf-index").toFile()
        try {
            File(root, "audio").mkdirs()
            File(root, "covers").mkdirs()
            File(root, "audio/priv.flac").writeText("audio")
            File(root, "covers/priv.jpg").writeText("cover")
            File(root, "covers/saf1.jpg").writeText("cover")

            val tree = "content://com.android.externalstorage.documents/tree/1A2B-3C4D%3AMusic"
            val doc = "$tree/document/1A2B-3C4D%3AMusic%2FArtist%20-%20Song%20%5Bsaf1%5D.flac"
            val index = JSONArray()
                .put(JSONObject().put("id", "priv").put("file", "priv.flac").put("cover", "priv.jpg"))
                .put(
                    JSONObject()
                        .put("id", "saf1")
                        .put("file", "Artist - Song [saf1].flac")
                        .put("cover", "saf1.jpg")
                        .put("public", true)
                        .put("contentUri", doc)
                        .put("treeUri", tree)
                )
            File(root, "index.json").writeText(index.toString())

            val encryptCandidates = OfflineStore.load(root)
            assertEquals(setOf("priv", "saf1"), OfflineStore.tracks.keys.toSet())
            assertTrue(OfflineStore.tracks["saf1"]?.isSaf == true)
            assertTrue(File(root, "covers/saf1.jpg").exists())
            assertEquals(listOf(File(root, "audio/priv.flac")), encryptCandidates)
            assertTrue(OfflineStore.usesTreeUri(tree))
            assertFalse(OfflineStore.usesTreeUri("content://other"))
        } finally {
            root.deleteRecursively()
        }
    }
}
