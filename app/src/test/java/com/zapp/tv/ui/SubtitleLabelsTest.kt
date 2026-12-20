package com.zapp.tv.ui

import com.zapp.tv.addons.ExternalSubtitle
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Add-on subtitles from one add-on in one language must each have a name of their own. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SubtitleLabelsTest {
    @Test
    fun filesSharingALanguageAndAddOnAreNumbered() {
        val subs = listOf(
            ExternalSubtitle("https://a/1.srt", "eng", "OpenSubtitles"),
            ExternalSubtitle("https://a/2.srt", "en", "OpenSubtitles"),
            ExternalSubtitle("https://a/3.srt", "spa", "OpenSubtitles"),
            ExternalSubtitle("https://a/4.srt", "eng", "OpenSubtitles"),
            ExternalSubtitle("https://b/1.srt", "eng", "Another"),
        )
        assertEquals(
            listOf("English · OpenSubtitles", "English · OpenSubtitles (2)", "Spanish · OpenSubtitles", "English · OpenSubtitles (3)", "English · Another"),
            uniqueSubtitleLabels(subs),
        )
    }

    @Test
    fun aSingleFileKeepsItsPlainName() {
        assertEquals(listOf("French · Add-on"), uniqueSubtitleLabels(listOf(ExternalSubtitle("https://a/1.srt", "fre", "Add-on"))))
    }
}
