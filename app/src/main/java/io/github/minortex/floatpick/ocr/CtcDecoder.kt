package io.github.minortex.floatpick.ocr

/**
 * PP-OCR CTC decoder. Model output has [blank, dict chars..., space].
 */
class CtcDecoder(private val dict: List<String>) {
    private val blank = 0
    private val spaceIndex = dict.size + 1

    data class Result(val text: String, val score: Float)

    fun decode(argmaxAndProb: FloatArray): Result {
        if (argmaxAndProb.isEmpty()) return Result("", 0f)
        val sb = StringBuilder()
        var prev = -1
        var sum = 0f
        var count = 0
        var i = 0
        while (i + 1 < argmaxAndProb.size) {
            val idx = argmaxAndProb[i].toInt()
            val p = argmaxAndProb[i + 1]
            if (idx != blank && idx != prev) {
                when {
                    idx == spaceIndex -> sb.append(' ')
                    idx in 1..dict.size -> sb.append(dict[idx - 1])
                }
            }
            if (idx != blank) {
                sum += p
                count++
            }
            prev = idx
            i += 2
        }
        return Result(sb.toString().trim(), if (count == 0) 0f else sum / count)
    }

    companion object {
        fun loadDict(lines: List<String>): CtcDecoder = CtcDecoder(lines)
    }
}
