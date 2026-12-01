package net.seilent.funekit.screens.music.artist

import android.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.runBlocking
import net.seilent.funekit.api.Listing
import net.seilent.funekit.api.Row
import net.seilent.funekit.fake.FakeSet
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.Edges
import net.seilent.funekit.kit.Ink
import net.seilent.funekit.kit.art.ArtKey
import net.seilent.funekit.kit.tileGlowOf
import net.seilent.funekit.screens.music.sheet.HubRegions
import net.seilent.funekit.screens.music.sheet.MusicScenes
import net.seilent.funekit.sheet.Kind
import net.seilent.funekit.sheet.Region
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class ArtistBoxedTest {
    private val sc = MusicScenes(FakeSet.Demo)
    private val s = sc.pageScale(sc.a105)

    private fun loaded(): ArtistModel = runBlocking {
        val v = sc.fake.library.view()
        val n = v.page(Listing.Artists, 0, 0).total
        val id = v.page(Listing.Artists, 0, n).rows.first {
            v.page(Listing.ArtistAlbums(it.id), 0, 0).total > 2 && v.page(Listing.ArtistAlbums(it.id), 0, ART_ROWS).rows.all { r -> r.art != null }
        }.id
        val m = ArtistModel(0L, id)
        m.geometry(ArtistGeo(s))
        m.load(v)
        for (p in m.panes) {
            p.track.count(p.count, 0)
            if (p.count > 0) m.show(v, p.pivot, 0, p.count - 1)
        }
        m
    }

    private fun covered(m: ArtistModel, r: Int = 0): Row = requireNotNull(m.panes[ARTIST_ALBUMS].row(r)?.takeIf { it.art != null }) { "premise: album row $r has a ref" }

    private fun draw(m: ArtistModel): ArtistDraw {
        val chrome = artistChrome(sc.measurer, sc.fonts, s, sc.density, null)
        return artistDraw(m, s, sc.measurer, sc.fonts, sc.density, null, chrome, Ink.white, true)
    }

    private fun regions(m: ArtistModel, d: ArtistDraw): List<Region> {
        val r = sc.regions(sc.a105, s)
        sc.draw(sc.a105) { with(d) { albumRow(0, m.look(ARTIST_ALBUMS, 0, REST, false), HubRegions(r), "row") } }
        return r.regions
    }

    @Test
    fun aRowWithNoRefIsBoxed() {
        val m = loaded()
        val side = requireNotNull(m.geo).side
        assertEquals(true, m.boxed(null, side))
        assertEquals(true, m.boxed(covered(m).copy(art = null)))
    }

    @Test
    fun aRefStillLoadingHasNoAnswer() {
        val m = loaded()
        val row = covered(m)
        assertNull(m.boxed(row.art, requireNotNull(m.geo).side))
        assertNull(m.boxed(row))
    }

    @Test
    fun aRefWhoseLoadAnsweredNullIsBoxedAndAPictureIsNot() {
        val m = loaded()
        val side = requireNotNull(m.geo).side
        val row = covered(m)
        val k = ArtKey.Cover(requireNotNull(row.art), side)
        m.art[k] = null
        assertEquals(true, m.boxed(row.art, side))
        assertEquals(true, m.boxed(row))
        m.art[k] = ImageBitmap(side, side)
        assertEquals(false, m.boxed(row.art, side))
        assertEquals(false, m.boxed(row))
    }

    @Test
    fun aModelWithNoGeometryAnswersOnlyANullRef() {
        val artist = loaded()
        val row = covered(artist)
        val m = ArtistModel(0L, artist.id)
        assertNull("premise: no geometry", m.geo)
        assertEquals(true, m.boxed(row.copy(art = null)))
        assertNull(m.boxed(row))
    }

    @Test
    fun theAlbumRowPaintsTheBoxByTheModelsRule() {
        val m = loaded()
        val d = draw(m)
        val k = ArtKey.Cover(requireNotNull(covered(m).art), d.geo.side)
        m.art[k] = null
        val boxed = regions(m, d).map { it.name }
        assertTrue("a covered row whose load answered null draws the box, $boxed", "row.box0" in boxed && "row.line0" in boxed)
        assertFalse("a boxed row draws no plain tile, $boxed", "row.art" in boxed)
        m.art.remove(k)
        val loading = regions(m, d)
        assertEquals("a row still loading draws the plain tile", Kind.Tile, loading.firstOrNull { it.name == "row.art" }?.kind)
        assertTrue("a row still loading draws no box, ${loading.map { it.name }}", loading.none { it.name.startsWith("row.box") })
    }

    @Test
    fun aPressedRowWhoseLoadAnsweredNullGlowsAsABox() {
        val m = loaded()
        val pn = m.panes[ARTIST_ALBUMS]
        val d = draw(m)
        val g = d.geo
        val row = covered(m, 1)
        m.art[ArtKey.Cover(requireNotNull(row.art), g.side)] = null
        assertEquals("premise: the pressed row is drawn boxed", true, m.boxed(row.art, g.side))
        val at = REST + Tok.motion_pressGlow.toLong()
        fun shot() = sc.draw(sc.a105) { with(d) { content(ARTIST_ALBUMS, at, false, false, null, "artist") } }
        val idle = shot()
        pn.press.down(1, REST)
        val look = m.look(ARTIST_ALBUMS, 1, at, false)
        assertTrue("premise: the tile is pressed with its ring up", look.ring > 0f && look.lit > 0f)
        val lit = shot()
        val top = g.rowTop(pn.track, 1)
        val mid = top + g.side / 2
        assertTrue("premise: the pressed tile's middle shows", mid < g.bottom)
        val tile = Edges(g.artX, top, g.artX + g.side, top + g.side)
        val box = tileGlowOf(tile, true, look.lit, s)
        val plain = tileGlowOf(tile, false, look.lit, s)
        assertTrue("premise: the box form keeps its glow inside the tile up to its hole inset ${box.hole}, the plain form none", box.hole > TILE_IN && plain.hole == 0 && plain.src == 0)
        val x = g.artX + TILE_IN
        assertTrue("the boxed tile glows inside its edge (funeOS player/ui/detail.cpp ArtistPage::draw_album_row :619-627, v0.4.5)", Color.red(lit.getPixel(x, mid)) > Color.red(idle.getPixel(x, mid)))
    }

    companion object {
        private const val REST = 10_000L
        private const val ART_ROWS = 2
        private const val TILE_IN = 1
    }
}
