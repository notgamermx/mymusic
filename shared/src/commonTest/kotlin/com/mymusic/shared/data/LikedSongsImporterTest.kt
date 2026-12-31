package com.mymusic.shared.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LikedSongsImporterTest {
    @Test
    fun parsesJsonAndDelimitedFormats() {
        val api = AudiusApi()
        try {
            val importer = LikedSongsImporter(api)

            val jsonRes = importer.parseInput("""[{"title": "Midnight", "artist": "Aura"}]""")
            assertTrue(jsonRes.isSuccess)
            assertEquals(listOf(ImportedTrackQuery("Midnight", "Aura")), jsonRes.getOrThrow())

            val lineRes = importer.parseInput("Daft Punk - Harder Better Faster Stronger\n# comment\nTitle,Artist,Album\nOne More Time,Daft Punk,Discovery")
            assertTrue(lineRes.isSuccess)
            assertEquals(
                listOf(
                    ImportedTrackQuery("Harder Better Faster Stronger", "Daft Punk"),
                    ImportedTrackQuery("One More Time", "Daft Punk", "Discovery")
                ),
                lineRes.getOrThrow()
            )

            assertTrue(importer.parseInput("   ").isFailure)
        } finally {
            api.close()
        }
    }
}
