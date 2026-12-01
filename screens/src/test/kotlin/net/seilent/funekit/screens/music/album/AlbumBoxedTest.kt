package net.seilent.funekit.screens.music.album

import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.runBlocking
import net.seilent.funekit.api.Listing
import net.seilent.funekit.api.Row
import net.seilent.funekit.fake.FakeSet
import net.seilent.funekit.kit.art.Art
import net.seilent.funekit.kit.art.ArtKey
import net.seilent.funekit.screens.music.sheet.MusicScenes
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class AlbumBoxedTest {
    private val sc = MusicScenes(FakeSet.Main)
    private val s = sc.pageScale(sc.a105)
    private val art = Art(MusicScenes.ART_BYTES)

    private fun head(title: String): Row = runBlocking {
        val v = sc.fake.library.view()
        v.page(Listing.Albums, 0, v.page(Listing.Albums, 0, 0).total).rows.first { it.title == title }
    }

    private fun model(head: Row?): AlbumModel {
        val m = AlbumModel(0L, head?.id ?: 0L)
        m.head = head
        m.geometry(AlbumGeo(s))
        return m
    }

    @Test
    fun anAlbumPageDrawsOnlyItsHeadsPicture() {
        val a = head(COBALT)
        val m = model(a)
        val g = requireNotNull(m.geo)
        val img = ImageBitmap(g.large, g.large)
        m.art[ArtKey.Cover(requireNotNull(a.art), g.large)] = img
        assertSame(img, m.image(g.large))
        m.head = a.copy()
        assertSame("a copy of the head keeps its picture", img, m.image(g.large))
        m.head = head(AMBER)
        assertNull("another head's picture is not drawn", m.image(g.large))
        m.head = a.copy(art = null)
        assertNull("a head with no ref draws no picture", m.image(g.large))
    }

    @Test
    fun aHeadWithAnotherPictureLoadsIt() = runBlocking {
        val a = head(COBALT)
        val b = head(AMBER)
        val m = model(a)
        val g = requireNotNull(m.geo)
        val v = sc.fake.library.view()
        m.loadArt(v, art, a.art, g.large)
        assertTrue("premise: the first head's load is kept", ArtKey.Cover(requireNotNull(a.art), g.large) in m.art)
        m.head = b
        m.loadArt(v, art, b.art, g.large)
        assertTrue("the new head's load is kept beside the old one", ArtKey.Cover(requireNotNull(b.art), g.large) in m.art)
    }

    companion object {
        private const val COBALT = "Cobalt Rooms"
        private const val AMBER = "Amber Field"
    }
}
