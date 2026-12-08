package io.github.namanwtf.kaon.bench

import io.github.namanwtf.kaon.ime.KdicDictionaries
import io.github.namanwtf.kaon.ime.PredictionTestSupport
import io.github.namanwtf.kaon.prediction.PredictionConfig
import org.junit.Assume.assumeTrue
import java.io.File
import kotlin.test.Test

/**
 * How the parameters of spatial auto-correct were chosen (docs/AUTOCORRECT.md): the auto-correct part of the bench, run on the
 * tuning split only ([BenchText.tuneCorpora], never the held-out text) for each line of a grid file, letters only ("off") first.
 *
 *     KAON_SPATIAL_TUNE=grid.txt ./gradlew :app:testDebugUnitTest --tests 'io.github.namanwtf.kaon.bench.SpatialTuning'
 *
 * A grid line is a name and `key=value` pairs: `w` (spatialWeight), `min`, `max`, `first` (the spatial costs), `sx`, `sy` (the
 * spread across and down, key units), `margin` (autoCorrectMargin), `sure`, `surezipf` (spatialSureCost, spatialSureMinZipf). Skipped unless KAON_SPATIAL_TUNE names a file.
 */
class SpatialTuning {
    @Test fun tune() {
        val grid = System.getenv("KAON_SPATIAL_TUNE")?.let(::File)
        assumeTrue("set KAON_SPATIAL_TUNE to a grid file", grid != null && grid.isFile)
        val dictionaries = KdicDictionaries(PredictionTestSupport.source)
        val out = StringBuilder()
        val lines = listOf("off") + grid!!.readLines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
        for (line in lines) {
            val parts = line.split(Regex("\\s+"))
            val name = parts[0]
            val p = parts.drop(1).associate { it.substringBefore('=') to it.substringAfter('=').toFloat() }
            val base = PredictionConfig()
            val config = base.copy(
                spatialWeight = p["w"] ?: base.spatialWeight,
                spatialMinCost = p["min"] ?: base.spatialMinCost,
                spatialMaxCost = p["max"] ?: base.spatialMaxCost,
                spatialFirstLetterFactor = p["first"] ?: base.spatialFirstLetterFactor,
                autoCorrectMargin = p["margin"] ?: base.autoCorrectMargin,
                spatialSureCost = p["sure"] ?: base.spatialSureCost,
                spatialSureMinZipf = p["surezipf"] ?: base.spatialSureMinZipf,
            )
            val spread = if (p["sx"] != null || p["sy"] != null) (p["sx"] ?: p["sy"]!!) to (p["sy"] ?: p["sx"]!!) else null
            val typist = Typist(dictionaries, PredictionTestSupport.tempDir(), spatial = name != "off", config = config, spread = spread)
            val row = StringBuilder(name.padEnd(14))
            var werSum = 0.0
            var falseSum = 0.0
            for (c in BenchText.tuneCorpora()) {
                val clean = typist.correct(c, null, 0)
                row.append(" | ${c.id} clean fc %.2f".format(clean.falseCorrection))
                for ((li, level) in TouchModel.LEVELS.withIndex()) {
                    // other seeds than the bench's own
                    val r = typist.correct(c, level, 777L + 31L * li + c.id.hashCode())
                    row.append(" ${level.id} wer %.2f fix %.1f fc %.2f".format(r.werAfter, r.fixedShare, r.falseCorrection))
                    werSum += r.werAfter
                    falseSum += r.falseCorrection
                }
            }
            row.append(" || sum wer %.2f fc %.2f".format(werSum, falseSum))
            println("SPATIAL-TUNE $row")
            out.append(row).append('\n')
        }
        File(grid.parentFile, grid.nameWithoutExtension + ".out").writeText(out.toString())
    }
}
