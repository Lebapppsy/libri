package libri.desk

import libri.core.reader.Heights
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/**
 * `height <tile.png> <dx> <dy> <lit> <flat> <height.png> [relit.png] [half]`: a paper's true height worked out from its tile,
 * where the tile was made as `lit × (h − h shifted dx, dy px toward the light) + flat × h`
 * (libri-ink-paper-handover/tiles-generator.py says each paper's numbers). Writes the height as gray (level 128, two and a
 * half spreads to black and to white) and, when asked, the height lit again the same way, to compare with the tile by
 * eye; prints how alike the relit height and the tile are.
 */
object Heighten {
    fun run(args: Array<String>) {
        if (args.size < 7) { println("height <tile.png> <dx> <dy> <lit> <flat> <height.png> [relit.png]"); return }
        val image = ImageIO.read(File(args[1]))
        val side = image.width
        require(image.height == side) { "the tile must be square" }
        val tile = FloatArray(side * side) { i -> ((image.getRGB(i % side, i / side) shr 16) and 0xFF).toFloat() }
        val dx = args[2].toDouble()
        val dy = args[3].toDouble()
        val lit = args[4].toDouble()
        val flat = args[5].toDouble()
        val t = System.nanoTime()
        val height = Heights.fromLit(tile, side, dx, dy, lit, flat)
        println("solved $side x $side in %.0f ms".format((System.nanoTime() - t) / 1e6))
        // "half" anywhere after the height's file: written at half the side, each pixel the mean of four (it stays seamless).
        if ("half" in args.drop(7)) write(half(height, side), side / 2, File(args[6])) else write(height, side, File(args[6]))
        val relitFile = args.drop(7).firstOrNull { it != "half" }
        if (relitFile != null) {
            val relit = Heights.light(height, side, dx, dy, lit, flat)
            write(relit, side, File(relitFile))
            println("the relit height and the tile alike: %.3f (1 the same)".format(correlation(relit, tile)))
        }
    }

    private fun half(v: FloatArray, side: Int): FloatArray {
        val h = side / 2
        return FloatArray(h * h) { i ->
            val x = (i % h) * 2
            val y = (i / h) * 2
            (v[y * side + x] + v[y * side + x + 1] + v[(y + 1) * side + x] + v[(y + 1) * side + x + 1]) / 4f
        }
    }

    private fun write(v: FloatArray, side: Int, file: File) {
        val out = BufferedImage(side, side, BufferedImage.TYPE_BYTE_GRAY)
        val raster = out.raster
        for (i in v.indices) raster.setSample(i % side, i / side, 0, Math.round(128 + v[i] / 2.5f * 127).coerceIn(0, 255))
        ImageIO.write(out, "png", file)
    }

    private fun correlation(a: FloatArray, b: FloatArray): Double {
        val ma = a.average()
        val mb = b.average()
        var ab = 0.0; var aa = 0.0; var bb = 0.0
        for (i in a.indices) { val x = a[i] - ma; val y = b[i] - mb; ab += x * y; aa += x * x; bb += y * y }
        return ab / Math.sqrt(aa * bb)
    }
}
