package code.name.monkey.retromusic.util

import org.junit.Assert.assertEquals
import org.junit.Test

class ArtistSeparatorTest {

    @Test
    fun `split strips brackets from parenthesized ft credit`() {
        assertEquals(listOf("Artist", "Other"), ArtistSeparator.split("Artist (ft. Other)"))
    }

    @Test
    fun `split strips brackets from parenthesized feat credit`() {
        assertEquals(listOf("Artist", "Other"), ArtistSeparator.split("Artist (feat. Other)"))
    }

    @Test
    fun `split strips brackets from square bracketed feat credit`() {
        assertEquals(listOf("Artist", "Other"), ArtistSeparator.split("Artist [feat. Other]"))
    }

    @Test
    fun `split drops empty leading artist from bracketed credit`() {
        assertEquals(listOf("Other"), ArtistSeparator.split("(ft. Other)"))
    }

    @Test
    fun `split keeps unrelated brackets in artist name`() {
        assertEquals(listOf("Artist (Live)"), ArtistSeparator.split("Artist (Live)"))
    }

    @Test
    fun `split keeps slash inside artist name`() {
        assertEquals(listOf("AC/DC"), ArtistSeparator.split("AC/DC"))
    }

    @Test
    fun `split separates slash with surrounding whitespace`() {
        assertEquals(listOf("A", "B"), ArtistSeparator.split("A / B"))
    }
}
