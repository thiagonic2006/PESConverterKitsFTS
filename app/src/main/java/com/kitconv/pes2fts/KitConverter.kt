package com.kitconv.pes2fts

import android.graphics.*
import kotlin.math.abs
import kotlin.math.ceil

/**
 * PES 2021 kit (2048x2048) -> FTS 15 kit, written at 512, 1024 and 2048 px.
 * Same algorithm as tools/convert.py.
 *
 * Slots 6, 7, 8 (club badge, league badge, kit logo) are left empty on purpose.
 * Slots 9 / 10 (shirt / shorts number colour, the two little squares on the right side of the template)
 * are painted with [withNumbers].
 */
object KitConverter {
    val SIZES = intArrayOf(512, 1024, 2048)
    private const val TEMPLATE_SIZE = 490          // the FTS template is drawn on a 490 px grid

    /** A cleaned, rotated piece of the PES kit and its destination box (490 grid). */
    class Piece(val bmp: Bitmap, val dst: IntArray)

    // PES source box (x0,y0,x1,y1 @2048px), FTS dest box (@490 grid), rotation degrees (counter-clockwise),
    // kind: 1/2 = long sleeve R/L, 3/4 = short sleeve R/L, 5/6 = shorts R/L
    private class Slot(val src: IntArray, val dst: IntArray, val rot: Int, val kind: Int = 0)

    private val slots = listOf(
        Slot(intArrayOf(704, 40, 1350, 994), intArrayOf(175, 0, 322, 187), 0),          // body upper (back + black band)
        Slot(intArrayOf(704, 994, 1350, 1869), intArrayOf(156, 186, 335, 363), 0),      // body chest (front, wider)
        Slot(intArrayOf(672, 1916, 1376, 1990), intArrayOf(322, 0, 335, 111), 90),      // collar (skips the grey band above it)
        Slot(intArrayOf(0, 118, 696, 666), intArrayOf(4, 4, 153, 121), 0, 1),           // long sleeve R
        Slot(intArrayOf(1352, 118, 2048, 666), intArrayOf(343, 5, 488, 119), 0, 2),     // long sleeve L
        Slot(intArrayOf(458, 678, 760, 1230), intArrayOf(72, 114, 166, 257), 0, 3),     // short sleeve R
        Slot(intArrayOf(1290, 678, 1590, 1230), intArrayOf(326, 114, 421, 257), 0, 4),  // short sleeve L
        Slot(intArrayOf(0, 630, 384, 1172), intArrayOf(9, 261, 151, 360), -90),         // socks R
        Slot(intArrayOf(1664, 630, 2048, 1172), intArrayOf(341, 261, 482, 360), 90),    // socks L
        Slot(intArrayOf(40, 1175, 650, 1920), intArrayOf(2, 366, 216, 488), 90, 5),     // shorts R
        Slot(intArrayOf(1398, 1175, 2008, 1920), intArrayOf(277, 368, 488, 488), -90, 6) // shorts L
    )

    // 9 = shirt number colour, 10 = shorts number colour (x0, y0, x1, y1 in the 490 grid)
    private val NUMBER_SHIRT = intArrayOf(451, 242, 463, 254)
    private val NUMBER_SHORTS = intArrayOf(464, 242, 476, 254)
    // areas that stay empty: 6 club badge, 7 league badge, 8 kit logo, and the 9/10 area (painted by withNumbers)
    private val EMPTY_SLOTS = listOf(
        intArrayOf(10, 135, 60, 190), intArrayOf(10, 198, 60, 250),
        intArrayOf(432, 138, 482, 186), intArrayOf(446, 238, 486, 258)
    )

    // Outline of the PES long sleeve (right sleeve, 2048 px); the left sleeve is its mirror.
    private val SLEEVE_POLY_R = intArrayOf(14,222, 604,154, 640,118, 665,125, 678,136, 688,159, 696,201,
        696,527, 688,588, 678,625, 672,652, 640,666, 604,630, 14,563)
    private val SHORT_POLY_R = intArrayOf(458,737, 668,713, 703,677, 731,691, 747,717, 760,762, 760,1089,
        747,1166, 739,1206, 703,1227, 668,1190, 458,1168)
    // Real sewn area of the PES shorts (outside it: dotted margin / shading)
    private val SHORTS_POLY_R = intArrayOf(66,1254, 650,1254, 650,1886, 66,1886)

    /** Square 2048x2048 texture from whatever PNG was picked (ignores a footer bar, rescales if needed). */
    fun loadPes(pes: Bitmap): Bitmap {
        val side = minOf(pes.width, pes.height)
        val sq = if (pes.width != pes.height) Bitmap.createBitmap(pes, 0, 0, side, side) else pes
        return if (sq.width != 2048) smoothScale(sq, 2048, 2048) else sq
    }

    /** Cuts, cleans and rotates every piece once (independent of the output size). */
    fun buildPieces(pes: Bitmap): List<Piece> = slots.map { s ->
        var piece = bleedFix(Bitmap.createBitmap(pes, s.src[0], s.src[1], s.src[2] - s.src[0], s.src[3] - s.src[1]))
        when (s.kind) {
            1, 2 -> piece = completePiece(piece, s.src[0], s.src[1], SLEEVE_POLY_R, s.kind == 2, 0)
            3, 4 -> piece = completePiece(piece, s.src[0], s.src[1], SHORT_POLY_R, s.kind == 4, 18)
            5, 6 -> piece = completePiece(piece, s.src[0], s.src[1], SHORTS_POLY_R, s.kind == 6, 0)
        }
        if (s.rot != 0) {
            val m = Matrix().apply { postRotate(-s.rot.toFloat()) } // PIL rotate = counter-clockwise
            piece = Bitmap.createBitmap(piece, 0, 0, piece.width, piece.height, m, true)
        }
        Piece(piece, s.dst)
    }

    /** Black numbers on light areas, white on dark ones: (shirt colour, shorts colour). */
    fun autoNumberColors(pes: Bitmap): Pair<Int, Int> {
        val shirt = if (meanLuma(pes, 760, 1100, 1300, 1800) > 115) Color.BLACK else Color.WHITE
        val shorts = if (meanLuma(pes, 120, 1300, 600, 1850) > 115) Color.BLACK else Color.WHITE
        return Pair(shirt, shorts)
    }

    private fun meanLuma(pes: Bitmap, x0: Int, y0: Int, x1: Int, y1: Int): Double {
        val w = x1 - x0; val h = y1 - y0
        val px = IntArray(w * h); pes.getPixels(px, 0, w, x0, y0, w, h)
        var r = 0L; var g = 0L; var b = 0L
        for (c in px) { r += Color.red(c); g += Color.green(c); b += Color.blue(c) }
        val n = (w * h).toDouble()
        return 0.2126 * r / n + 0.7152 * g / n + 0.0722 * b / n
    }

    /** Builds the kit at [size] px (512 / 1024 / 2048) on the template, with a transparent background. No numbers yet. */
    fun compose(pieces: List<Piece>, template: Bitmap, size: Int): Bitmap {
        val k = size.toFloat() / TEMPLATE_SIZE          // compose directly at the final size: one resample only
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        for (p in pieces) {
            val x0 = Math.round(p.dst[0] * k); val y0 = Math.round(p.dst[1] * k)
            val x1 = Math.round(p.dst[2] * k); val y1 = Math.round(p.dst[3] * k)
            val scaled = smoothScale(p.bmp, x1 - x0, y1 - y0)
            c.drawBitmap(scaled, x0.toFloat(), y0.toFloat(), null)
            if (scaled !== p.bmp) scaled.recycle()
        }
        val a = IntArray(size * size); bmp.getPixels(a, 0, size, 0, 0, size, size)
        val tplScaled = Bitmap.createScaledBitmap(template, size, size, true)
        val t = IntArray(size * size); tplScaled.getPixels(t, 0, size, 0, 0, size, size)
        if (tplScaled !== template) tplScaled.recycle()
        // keep only what lies inside the template pieces (its white background -> transparent)
        val keep = BooleanArray(size * size) { 765 - (Color.red(t[it]) + Color.green(t[it]) + Color.blue(t[it])) > 100 }
        for (i in a.indices) if (!keep[i]) a[i] = 0
        fillGaps(a, keep, size, maxOf(3, ceil(2.0 * k).toInt()))
        for (r in EMPTY_SLOTS)
            for (y in Math.round(r[1] * k) until Math.round(r[3] * k))
                for (x in Math.round(r[0] * k) until Math.round(r[2] * k)) a[y * size + x] = 0
        bmp.setPixels(a, 0, size, 0, 0, size, size)
        return bmp
    }

    /** Copy of [base] with slots 9 / 10 painted: [shirt] = number colour of the shirt, [shorts] = of the shorts. */
    fun withNumbers(base: Bitmap, shirt: Int, shorts: Int): Bitmap {
        val out = base.copy(Bitmap.Config.ARGB_8888, true)
        val k = out.width.toFloat() / TEMPLATE_SIZE
        val c = Canvas(out)
        val p = Paint().apply { style = Paint.Style.FILL; isAntiAlias = false }
        for ((box, col) in listOf(Pair(NUMBER_SHIRT, shirt), Pair(NUMBER_SHORTS, shorts))) {
            p.color = col or 0xFF000000.toInt()
            c.drawRect(Math.round(box[0] * k).toFloat(), Math.round(box[1] * k).toFloat(),
                Math.round(box[2] * k).toFloat(), Math.round(box[3] * k).toFloat(), p)
        }
        return out
    }

    /** Down/up-scales to exactly w x h; big reductions go through repeated halvings (no aliasing of thin stripes). */
    private fun smoothScale(src: Bitmap, w: Int, h: Int): Bitmap {
        var cur = src
        while (cur.width > w * 2 || cur.height > h * 2) {
            val next = Bitmap.createScaledBitmap(cur, maxOf(w, cur.width / 2), maxOf(h, cur.height / 2), true)
            if (cur !== src) cur.recycle()
            cur = next
        }
        if (cur.width == w && cur.height == h) return cur
        val out = Bitmap.createScaledBitmap(cur, w, h, true)
        if (cur !== src && cur !== out) cur.recycle()
        return out
    }

    /** Small gaps left by rounding the slot boxes: copy the nearest opaque pixel (one pixel per pass). */
    private fun fillGaps(a: IntArray, keep: BooleanArray, size: Int, passes: Int) {
        var holes = IntArray(1024); var n = 0
        for (i in a.indices) if (keep[i] && Color.alpha(a[i]) == 0) {
            if (n == holes.size) holes = holes.copyOf(n * 2)
            holes[n++] = i
        }
        for (pass in 0 until passes) {
            if (n == 0) return
            val newVal = IntArray(n); val ok = BooleanArray(n)
            for (j in 0 until n) {
                val i = holes[j]; val x = i % size; val y = i / size
                loop@ for (dy in -1..1) for (dx in -1..1) {
                    val xx = x + dx; val yy = y + dy
                    if (xx < 0 || yy < 0 || xx >= size || yy >= size) continue
                    val v = a[yy * size + xx]
                    if (Color.alpha(v) != 0) { newVal[j] = v; ok[j] = true; break@loop }
                }
            }
            var m = 0
            for (j in 0 until n) { if (ok[j]) a[holes[j]] = newVal[j] else holes[m++] = holes[j] }
            n = m
        }
    }

    /** Replaces ONLY the exact template-background colour that touches the crop border (never kit colours). */
    private fun bleedFix(src: Bitmap): Bitmap {
        val w = src.width; val h = src.height
        val px = IntArray(w * h); src.getPixels(px, 0, w, 0, 0, w, h)
        val cand = BooleanArray(w * h) { near(px[it]) }
        val isBg = BooleanArray(w * h)
        val stack = IntArray(w * h); var sp = 0
        fun push(i: Int) { if (cand[i] && !isBg[i]) { isBg[i] = true; stack[sp++] = i } }
        for (x in 0 until w) { push(x); push((h - 1) * w + x) }
        for (y in 0 until h) { push(y * w); push(y * w + w - 1) }
        while (sp > 0) {
            val i = stack[--sp]; val x = i % w; val y = i / w
            if (x > 0) push(i - 1); if (x < w - 1) push(i + 1); if (y > 0) push(i - w); if (y < h - 1) push(i + w)
        }
        if (isBg.none { it }) return src
        repeat(2) { // anti-aliased edge pixels
            val prev = isBg.copyOf()
            for (y in 0 until h) for (x in 0 until w) if (!prev[y * w + x]) {
                if ((x > 0 && prev[y * w + x - 1]) || (x < w - 1 && prev[y * w + x + 1]) ||
                    (y > 0 && prev[(y - 1) * w + x]) || (y < h - 1 && prev[(y + 1) * w + x])) isBg[y * w + x] = true
            }
        }
        for (y in 0 until h) fillLine(px, isBg, y * w, 1, w)
        for (x in 0 until w) fillLine(px, isBg, x, w, h)
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    /** Anything outside the real piece shape (or in its outer [inset] px) is PES background/shading: replace it by
     *  extending the piece's own colours outwards (vertically first, so vertical bars stay straight). */
    private fun completePiece(src: Bitmap, x0: Int, y0: Int, poly: IntArray, mirror: Boolean, inset: Int): Bitmap {
        val w = src.width; val h = src.height
        val maskBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val path = Path()
        for (i in poly.indices step 2) {
            val x = ((if (mirror) 2048 - poly[i] else poly[i]) - x0).toFloat()
            val y = (poly[i + 1] - y0).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        Canvas(maskBmp).drawPath(path, Paint().apply { color = Color.WHITE; isAntiAlias = false })
        val m = IntArray(w * h); maskBmp.getPixels(m, 0, w, 0, 0, w, h)
        maskBmp.recycle()
        var inside = BooleanArray(w * h) { Color.alpha(m[it]) != 0 }
        if (inset > 0) inside = erode(inside, w, h, inset)   // also erodes from the crop border
        val outside = BooleanArray(w * h) { !inside[it] }
        val px = IntArray(w * h); src.getPixels(px, 0, w, 0, 0, w, h)
        for (x in 0 until w) fillLine(px, outside, x, w, h)   // vertical first
        for (y in 0 until h) fillLine(px, outside, y * w, 1, w)
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun fillLine(px: IntArray, bg: BooleanArray, start: Int, step: Int, n: Int) {
        var last = -1
        for (i in 0 until n) { val k = start + i * step; if (!bg[k]) last = i else if (last >= 0) { px[k] = px[start + last * step]; bg[k] = false } }
        last = -1
        for (i in n - 1 downTo 0) { val k = start + i * step; if (!bg[k]) last = i else if (last >= 0) { px[k] = px[start + last * step]; bg[k] = false } }
    }

    /** Erosion with a (2r+1) square window; outside the image counts as empty. */
    private fun erode(m: BooleanArray, w: Int, h: Int, r: Int): BooleanArray {
        val tmp = BooleanArray(w * h); val out = BooleanArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            var v = true
            for (k in -r..r) { val xx = x + k; if (xx < 0 || xx >= w || !m[y * w + xx]) { v = false; break } }
            tmp[y * w + x] = v
        }
        for (y in 0 until h) for (x in 0 until w) {
            var v = true
            for (k in -r..r) { val yy = y + k; if (yy < 0 || yy >= h || !tmp[yy * w + x]) { v = false; break } }
            out[y * w + x] = v
        }
        return out
    }

    private fun near(c: Int) = abs(Color.red(c) - 29) + abs(Color.green(c) - 64) + abs(Color.blue(c) - 116) < 24
}
