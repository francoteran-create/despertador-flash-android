package com.despertadorflash

internal data class SoundLabRow(
    val original: String, val score: Float, val previous: String, val revised: String
)

internal data class SoundLabFrame(
    val classes: List<SoundLabRow>, val before: List<String>, val after: List<String>, val visible: List<String>
)

internal class SoundLabComparison(private val sensitivity: Int) {
    private val previous = SoundEventGate(false)
    private val revised = SoundEventGate(true)
    private val live = SoundLiveWindow()

    fun compare(raw: Map<String, Float>, time: Long, includeRows: Boolean): SoundLabFrame {
        val baseline = SoundEvidence.legacyScores(raw)
        val baselineEvidence = SoundEvidence.fromRawScores(baseline)
        val revisedEvidence = SoundEvidence.fromRawScores(raw, true)
        val before = decisions(baselineEvidence, previous, time)
        val after = decisions(revisedEvidence, revised, time)
        val rows = if (includeRows) raw.entries.sortedByDescending { it.value }.map { (label, score) ->
            SoundLabRow(label, score,
                if (label in baseline) explain(SoundLabelsEs.name(label), score, baselineEvidence, before, false)
                else "Filtro YAMNet 4.40 · mínimo 0,12 / 40 clases",
                explain(SoundLabelsEs.auditedName(label), score, revisedEvidence, after, true, label))
        } else emptyList()
        live.observe(revisedEvidence, time)
        return SoundLabFrame(rows, accepted(before), accepted(after),
            live.snapshot(time, 4).map { "${it.label} · ${it.score}/100" })
    }

    private fun decisions(evidence: Map<String, Float>, gate: SoundEventGate, time: Long) =
        evidence.mapValues { (label, score) -> gate.evaluate(label, (score * 100).toIntRounded(), sensitivity, time) }

    private fun accepted(results: Map<String, SoundEventGate.Decision>) =
        results.filterValues { it == SoundEventGate.Decision.ACCEPTED }.keys.toList()

    private fun explain(
        label: String?, score: Float, evidence: Map<String, Float>,
        decisions: Map<String, SoundEventGate.Decision>, updated: Boolean, original: String = ""
    ): String {
        if (label == null) {
            if (updated && original in setOf("Glass", "Breaking") && "POSIBLE ROTURA O IMPACTO" in evidence)
                return "Evidencia combinada · rotura o impacto"
            return "Sin categoría confiable en la app"
        }
        if (label !in evidence) return "$label · reemplazada por una clase más específica"
        if (score < evidence.getValue(label)) return "$label · agrupada con una clase de mayor puntuación"
        val threshold = SoundEventGate.threshold(label, sensitivity, updated)
        return "$label · ${decisions[label]?.explanation} · umbral $threshold/100"
    }

    private fun Float.toIntRounded() = Math.round(this)
}
