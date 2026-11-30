package net.seilent.funekit.kit.saver

import net.seilent.funekit.fx
import net.seilent.funekit.fxMul
import net.seilent.funekit.gen.Tok
import net.seilent.funekit.kit.motion.Curves
import net.seilent.funekit.kit.np.NP_OPAQUE
import net.seilent.funekit.kit.np.NpParts
import net.seilent.funekit.kit.np.NpWakeBand
import kotlin.math.asin
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

private const val TWO = 2L
private const val THREE = 3L

enum class SaverLeg { Content, Back, Rings, Next, Lines }

private fun msOf(t: Float): Long = ms(fx(t)).toLong()

internal val fadeMs = msOf(Tok.motion_saverFade)
private val ringsMs = msOf(Tok.motion_saverFadeRings)
private val pageLeadMs = msOf(Tok.motion_npT16PageLead)
internal val wakeMs = msOf(Tok.motion_npWake)
internal val lightLeadMs = msOf(Tok.motion_npWakeLight)
private val contentDelay = msOf(Tok.motion_npWakeContentDelay)
private val linesDelay = msOf(Tok.motion_npWakeLinesDelay)
private val backDelay = msOf(Tok.motion_npWakeBackDelay)
private val ringsDelay = msOf(Tok.motion_npWakeRingsDelay)
private val nextDelay = msOf(Tok.motion_npWakeNextDelay)
private val contentMs = msOf(Tok.motion_npWakeContent)
private val backMs = msOf(Tok.motion_npWakeBack)
private val legRingsMs = msOf(Tok.motion_npWakeRings)
private val nextMs = msOf(Tok.motion_npWakeNext)
private val zoom = fx(Tok.motion_saverZoom)
private val pageZoom = fx(Tok.motion_npT16PageZoom)
private val wakeZoom = fx(Tok.motion_npWakeScale)
private val titleZoom = fx(Tok.motion_npWakeTitleScale)

private fun ramp(e: Long, dur: Long): Int =
    if (dur > 0) NP_OPAQUE - (e * NP_OPAQUE / dur).coerceIn(0L, NP_OPAQUE.toLong()).toInt() else if (e > 0) 0 else NP_OPAQUE

fun t16Parts(e: Long): NpParts {
    val c = ramp(e, fadeMs)
    return NpParts(content = c, back = c, rings = ramp(e, ringsMs), status = 0, title = 0)
}

fun t16Scale(e: Long): Long {
    val k = if (fadeMs > 0) e.coerceIn(0L, fadeMs) * ONE / fadeMs else ONE
    return ONE + fxMul(zoom - ONE, k)
}

fun t16Page(e: Long): Long {
    val k = if (fadeMs > 0) (e + pageLeadMs).coerceIn(0L, fadeMs) * ONE / fadeMs else ONE
    return ONE + fxMul(pageZoom - ONE, k)
}

private fun easeOut(t: Long): Long = fxMul(t, TWO * ONE - t)

private fun smoothStep(t: Long): Long = fxMul(fxMul(t, t), THREE * ONE - TWO * t)

private fun cubicOut(t: Long): Long {
    val m = ONE - t
    return ONE - fxMul(fxMul(m, m), m)
}

fun wakeLeg(g: SaverLeg, e: Long): Int {
    val delay = when (g) {
        SaverLeg.Back -> backDelay
        SaverLeg.Rings -> ringsDelay
        SaverLeg.Next -> nextDelay
        SaverLeg.Lines -> linesDelay
        SaverLeg.Content -> contentDelay
    }
    val d = when (g) {
        SaverLeg.Back -> backMs
        SaverLeg.Rings -> legRingsMs
        SaverLeg.Next -> nextMs
        SaverLeg.Lines, SaverLeg.Content -> contentMs
    }
    val t = e - delay
    val k = if (t <= 0) 0L else if (d <= 0 || t >= d) ONE else t * ONE / d
    return alpha256(
        when (g) {
            SaverLeg.Back -> easeOut(k)
            SaverLeg.Rings -> smoothStep(k)
            SaverLeg.Next -> cubicOut(k)
            SaverLeg.Lines, SaverLeg.Content -> Curves.sine.fx(k)
        },
    )
}

val legsMs: Long = max(max(max(contentDelay + contentMs, linesDelay + contentMs), max(backDelay + backMs, ringsDelay + legRingsMs)), nextDelay + nextMs)

val legsFirst: Long = min(min(min(contentDelay, linesDelay), min(backDelay, ringsDelay)), nextDelay)

fun litFor(content: Int): Long {
    if (content <= 0) return 0
    val y = min(content, NP_OPAQUE) / NP_OPAQUE.toDouble()
    return contentDelay + (contentMs * asin(y) / asin(1.0)).roundToLong()
}

fun wakeParts(e: Long): NpParts = NpParts(
    content = wakeLeg(SaverLeg.Content, e),
    back = wakeLeg(SaverLeg.Back, e),
    rings = wakeLeg(SaverLeg.Rings, e),
    status = if (e >= wakeMs) NP_OPAQUE else 0,
)

fun legOf(b: NpWakeBand): SaverLeg = when (b) {
    NpWakeBand.Top -> SaverLeg.Back
    NpWakeBand.Rings -> SaverLeg.Rings
    NpWakeBand.Next -> SaverLeg.Next
    NpWakeBand.Text -> SaverLeg.Lines
    NpWakeBand.Art, NpWakeBand.Times, NpWakeBand.Title -> SaverLeg.Content
}

class SaverZoom(
    val t0: Long,
    val stage: SaverStage,
    val zoomAt: Long,
    val from: NpParts = NpParts(),
    val fromScale: Long = ONE,
    val fromPage: Long = ONE,
    val fromAt: Long = -1,
) {
    private val held: Boolean get() = stage == SaverStage.In || stage == SaverStage.Hold
    private val out: Boolean get() = t0 >= 0 && stage == SaverStage.Out

    val back: Boolean get() = out || fromAt >= 0

    fun alpha(b: NpWakeBand, now: Long): Int {
        val g = legOf(b)
        if (held) return wakeLeg(g, now - zoomAt)
        if (stage == SaverStage.Out) {
            val up = if (fadeMs > 0) (now - t0) * NP_OPAQUE / fadeMs else NP_OPAQUE.toLong()
            val title = b == NpWakeBand.Title || b == NpWakeBand.Next
            val f = when {
                g == SaverLeg.Back -> from.back
                g == SaverLeg.Rings -> from.rings
                title -> from.title
                else -> from.content
            }
            return min(NP_OPAQUE.toLong(), f + max(up, 0L)).toInt()
        }
        return wakeLeg(g, now - t0)
    }

    fun scale(b: NpWakeBand, now: Long): Long {
        if (Tok.motion_npWakeZoom != "zoom") return ONE
        val title = b == NpWakeBand.Title || b == NpWakeBand.Next
        val page = !title && b != NpWakeBand.Art
        if (out) {
            val e = now - t0
            val k = if (e <= 0) 0L else if (fadeMs <= 0 || e >= fadeMs) ONE else e * ONE / fadeMs
            val s0 = if (page) fromPage else fromScale
            return s0 - fxMul(s0 - ONE, k)
        }
        val from = !title && fromAt >= 0
        val at = if (from) fromAt else zoomAt
        if (at < 0) return ONE
        val p = if (now <= at) 0L else if (now - at >= wakeMs) ONE else (now - at) * ONE / wakeMs
        val s0 = when {
            from && page -> fromPage
            from -> fromScale
            title -> titleZoom
            else -> wakeZoom
        }
        return s0 - fxMul(s0 - ONE, easeOut(p))
    }

    fun end(): Long {
        val z = max(wakeMs, legsMs)
        if (held) return max(zoomAt + z, if (fromAt >= 0) fromAt + wakeMs else -1)
        if (stage == SaverStage.Out) return t0 + fadeMs
        return t0 + z
    }
}
