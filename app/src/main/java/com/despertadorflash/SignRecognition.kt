package com.despertadorflash

import kotlin.math.abs
import kotlin.math.sqrt

internal enum class SignLanguageId(val code: String) {
    LSA("aed"), ASL("ase"), ASL_ALPHABET("ase"), ALPHABET_PERSONAL("mul"), ASL250("ase"), LSE("ssp"), BSL("bfi"), LIBRAS("bzs"), ISL("ins"), CSL("csl"), PERSONAL("und"), COMBINED("mul")
}

internal data class SignFrame(
    val time: Long, val left: FloatArray?, val right: FloatArray?, val expression: FloatArray?,
    val aslWide: FloatArray? = null,
    val detectedHands: Int = (if (left == null) 0 else 1) + (if (right == null) 0 else 1),
    val alphabet: AslHand? = null
) {
    val hasHands get() = left != null || right != null || aslWide != null
}

internal data class SignPrediction(
    val accepted: String?, val options: List<String> = emptyList(), val completedMotion: Boolean = false
)

internal interface SignLanguagePackage {
    val language: SignLanguageId
    fun identify(windows: List<List<SignFrame>>): String?
    fun predict(windows: List<List<SignFrame>>) = SignPrediction(identify(windows))
}

/** Each source applies its own acceptance criteria. Conflicting accepted results are held. */
internal class CombinedSignPackage(
    private val personal: SignLanguagePackage,
    private val general: SignLanguagePackage,
    override val language: SignLanguageId = SignLanguageId.COMBINED
) : SignLanguagePackage {

    override fun identify(windows: List<List<SignFrame>>) = predict(windows).accepted

    override fun predict(windows: List<List<SignFrame>>) = predict(windows, windows)

    fun predict(personalWindows: List<List<SignFrame>>, generalWindows: List<List<SignFrame>>): SignPrediction {
        val custom = personal.predict(personalWindows)
        val automatic = general.predict(generalWindows)
        val learned = custom.accepted
        val standard = automatic.accepted
        val selected = when {
            learned == null -> standard
            standard == null || learned.equals(standard, ignoreCase = true) -> learned
            language == SignLanguageId.ALPHABET_PERSONAL -> learned
            else -> null
        }
        if (language == SignLanguageId.COMBINED) return SignPrediction(selected)
        return SignPrediction(selected, (listOfNotNull(selected, learned, standard) + custom.options + automatic.options)
            .distinct().take(3), selected == standard && automatic.completedMotion)
    }
}

/** Keeps the human anchor through short face occlusions without treating a hand-like shape as a signer. */
internal class SignHumanAnchor {
    private var faceSeenAt: Long? = null
    fun accepts(faceVisible: Boolean, now: Long): Boolean {
        if (faceVisible) faceSeenAt = now
        val previous = faceSeenAt ?: return false
        return now - previous in 0..450
    }
}

/** Small, uncategorized vocabulary taught from voluntary motion samples in memory. */
internal class PersonalSignPackage : SignLanguagePackage {
    override val language = SignLanguageId.PERSONAL
    private val templates = linkedMapOf<String, MutableList<List<SignFrame>>>()

    fun labels() = templates.mapValues { it.value.size }.toMap()
    fun snapshot(): SignExamples = templates.mapValues { (_, samples) -> samples.toList() }
    fun restore(examples: SignExamples) {
        templates.clear()
        examples.forEach { (label, values) -> templates[label] = values.toMutableList() }
    }

    fun teach(label: String, frames: List<SignFrame>): Boolean {
        if (label.isBlank() || label.length > SignDictionary.maxText) return false
        val visible = usableTrack(frames)
        if (sampleIssue(frames, visible) != null) return false
        if (label !in templates && templates.size >= maxLabels) return false
        val entries = templates.getOrPut(label) { mutableListOf() }
        if (entries.size == maxSamples) entries.removeAt(0)
        entries.add(resample(visible))
        return true
    }

    override fun identify(windows: List<List<SignFrame>>) = predict(windows).accepted

    override fun predict(windows: List<List<SignFrame>>): SignPrediction {
        val eligible = templates.filterValues { it.size >= samplesRequired }
        if (eligible.isEmpty()) return SignPrediction(null)
        val candidates = windows.flatMap(::validTracks)
            .filter { it.isNotEmpty() }
            .map { centered(resample(it)) }
        if (candidates.isEmpty()) return SignPrediction(null)
        val windowsWithMovement = candidates.map { it to movement(it) }
        val ranking = eligible.map { (label, variants) ->
            val references = variants.map(::centered).map { it to movement(it) }
            // Compare compatible examples, including when a profile contains both poses and movements.
            label to windowsWithMovement.minOf { (window, observed) ->
                val distances = references.mapNotNull { (reference, example) ->
                    distance(window, reference, observed, example).takeIf(Float::isFinite)
                }.sorted()
                distances.getOrNull(minOf(1, distances.lastIndex)) ?: Float.POSITIVE_INFINITY
            }
        }.sortedBy { it.second }
        val best = ranking.first()
        val runnerUp = ranking.getOrNull(1)?.second
        val threshold = if (eligible[best.first]?.size == 1) .12f else .18f
        val accepted = best.first.takeIf { best.second <= threshold && (runnerUp == null || runnerUp - best.second >= .065f) }
        val alternatives = ranking.filter { it.second <= .22f && it.second - best.second <= .09f }
            .take(3).map { it.first }
        return SignPrediction(accepted, alternatives)
    }

    companion object {
        const val samplesRequired = 1
        const val maxLabels = 250
        const val maxSamples = 6
        const val steps = 12

        private fun resample(frames: List<SignFrame>): List<SignFrame> {
            val first = frames.first().time
            val duration = frames.last().time - first
            var index = 0
            return List(steps) { step ->
                val target = first + duration * step / (steps - 1)
                while (index < frames.lastIndex && frames[index + 1].time <= target) index++
                val earlier = frames[index]
                val later = frames.getOrNull(index + 1)
                if (later == null || later.time - earlier.time !in 1L..300L) earlier
                else {
                    val amount = (target - earlier.time).toFloat() / (later.time - earlier.time)
                    fun blend(one: FloatArray?, two: FloatArray?): FloatArray? =
                        if (one == null || two == null || one.size != two.size) {
                            if (amount < .5f) one else two
                        } else FloatArray(one.size) { i -> one[i] + (two[i] - one[i]) * amount }
                    earlier.copy(time = target, left = blend(earlier.left, later.left), right = blend(earlier.right, later.right))
                }
            }
        }

        private fun validTracks(frames: List<SignFrame>): List<List<SignFrame>> {
            val groups = mutableListOf<MutableList<SignFrame>>()
            for (frame in frames) {
                if (frame.left == null && frame.right == null) continue
                val last = groups.lastOrNull()?.lastOrNull()
                if (last == null || frame.time - last.time > 450) groups.add(mutableListOf(frame))
                else if (frame.time > last.time) groups.last().add(frame)
            }
            return groups
        }

        private fun usableTrack(frames: List<SignFrame>): List<SignFrame> {
            val groups = validTracks(frames)
            // Keep interruptions out of DTW. Prefer the segment that shows the most usable motion.
            return groups.maxWithOrNull(compareBy<List<SignFrame>> { movement(centered(it)) >= .08f }
                .thenBy { it.size }.thenBy { it.last().time - it.first().time }).orEmpty()
        }

        fun sampleIssue(frames: List<SignFrame>, visible: List<SignFrame> = usableTrack(frames)): SignSampleResult? {
            if (frames.isEmpty()) return SignSampleResult.CAMERA_NOT_READY
            if (visible.isEmpty()) return if (frames.any { it.detectedHands > 0 }) SignSampleResult.HAND_OUT_OF_FRAME
                else SignSampleResult.NO_HANDS
            return null
        }

        // Compare motion relative to the starting position. Older body-relative
        // examples remain readable and can still match static hand shapes.
        private fun centered(frames: List<SignFrame>): List<SignFrame> {
            val anchor = frames.firstNotNullOfOrNull { it.left ?: it.right } ?: return frames
            fun shift(hand: FloatArray?) = hand?.clone()?.also {
                it[0] -= anchor[0]
                it[1] -= anchor[1]
            }
            return frames.map { it.copy(left = shift(it.left), right = shift(it.right)) }
        }

        private fun distance(first: List<SignFrame>, second: List<SignFrame>,
                             observedMovement: Float, exampleMovement: Float): Float {
            if (exampleMovement < .08f) {
                return if (observedMovement <= .13f) frameCost(first[steps / 2], second[steps / 2])
                    else Float.POSITIVE_INFINITY
            }
            if (observedMovement < maxOf(.06f, exampleMovement * .40f)) return Float.POSITIVE_INFINITY
            var previous = FloatArray(steps + 1) { Float.POSITIVE_INFINITY }
            previous[0] = 0f
            for (i in 1..steps) {
                val row = FloatArray(steps + 1) { Float.POSITIVE_INFINITY }
                for (j in maxOf(1, i - 3)..minOf(steps, i + 3)) {
                    val cost = frameCost(first[i - 1], second[j - 1])
                    row[j] = minOf(previous[j] + cost + .015f, row[j - 1] + cost + .015f, previous[j - 1] + cost)
                }
                // Larger paths cannot affect acceptance, margin or the alternatives.
                if (row.min() > .25f * steps) return Float.POSITIVE_INFINITY
                previous = row
            }
            return previous[steps] / steps
        }

        private fun movement(frames: List<SignFrame>): Float {
            fun extent(points: List<FloatArray>): Float {
                val start = points.firstOrNull() ?: return 0f
                return points.maxOf { handCost(start, it) }
            }
            return maxOf(extent(frames.mapNotNull { it.left }), extent(frames.mapNotNull { it.right }))
        }

        private fun frameCost(first: SignFrame, second: SignFrame): Float {
            val activeSlots = (if (first.left != null || second.left != null) 1 else 0) +
                (if (first.right != null || second.right != null) 1 else 0)
            val motion = (handCost(first.left, second.left) + handCost(first.right, second.right)) /
                activeSlots.coerceAtLeast(1)
            val expression = if (first.expression != null && second.expression != null)
                rms(first.expression, second.expression, 0, first.expression.size) * .10f else 0f
            return motion + expression
        }

        private fun handCost(first: FloatArray?, second: FloatArray?): Float = when {
            first == null && second == null -> 0f
            first == null || second == null -> .8f
            else -> rms(first, second, 0, 2) * .48f + rms(first, second, 2, first.size) * .52f
        }

        private fun rms(first: FloatArray, second: FloatArray, start: Int, end: Int): Float {
            var squares = 0f
            for (i in start until end) {
                val difference = first[i] - second[i]
                squares += difference * difference
            }
            return sqrt(squares / (end - start))
        }
    }
}

/** Held signs emit only once. Lowering both hands or signing a different label permits another token. */
internal class SignReleaseGate {
    private var last: String? = null
    private var pending: String? = null
    private var hits = 0
    private var absentSince: Long? = null

    fun hear(label: String?, hands: Boolean, now: Long, completedMotion: Boolean = false): String? {
        if (!hands) {
            val absentAt = absentSince ?: now.also { absentSince = it }
            if (now - absentAt >= 550) last = null
        } else {
            absentSince = null
        }
        if (!hands || label == null) {
            pending = null
            hits = 0
            return null
        }
        if (label != pending) { pending = label; hits = 0 }
        hits++
        if ((!completedMotion && hits < 2) || label == last) return null
        last = label
        return label
    }
}

internal enum class SignSampleResult {
    SAVED, STAGED, CAMERA_NOT_READY, NO_HANDS, HAND_OUT_OF_FRAME, INTERRUPTED_TRACKING, TOO_BRIEF,
    TOO_FEW_FRAMES, VOCABULARY_FULL, STORAGE_FAILURE
}
internal enum class SignSaveResult { NO_SAMPLE, STORAGE_FAILURE, READBACK_FAILURE, NEEDS_PRACTICE, VERIFIED }
internal data class SignCaptureReport(val total: Int, val valid: Int)
internal enum class SignTrackingMode { HANDS, BODY, COMBINED }
internal enum class SignSamplePhase { PREPARE, RECORD }

internal data class SignObservation(
    val hands: Boolean, val token: String? = null, val phase: SignSamplePhase? = null,
    val sampleResult: SignSampleResult? = null, val matched: Boolean? = null, val options: List<String>? = null,
    val handCount: Int = 0, val hypothesis: String? = null
)

internal class SignSession(
    additionalPackages: List<SignLanguagePackage> = emptyList(),
    private val store: SignDictionaryStore? = null
) {
    private val personal = PersonalSignPackage()
    private var dictionary = SignDictionary()
    var storageAvailable = true
        private set

    init {
        try {
            store?.load()?.let { dictionary = it; personal.restore(it.examples) }
        } catch (_: Exception) {
            storageAvailable = false
        }
    }
    val packages: List<SignLanguagePackage> = buildList {
        add(personal)
        addAll(additionalPackages)
        additionalPackages.firstOrNull { it.language == SignLanguageId.ASL_ALPHABET }?.let {
            add(CombinedSignPackage(personal, it, SignLanguageId.ALPHABET_PERSONAL))
        }
        additionalPackages.firstOrNull { it.language == SignLanguageId.ASL }?.let {
            add(CombinedSignPackage(personal, it))
        }
    }.distinctBy { it.language }
    private var selected = packages.first()
    private val rolling = ArrayDeque<SignFrame>()
    private val generalRolling = ArrayDeque<SignFrame>()
    private var gate = SignReleaseGate()
    private var lastAnalysis = Long.MIN_VALUE
    private var sample: Sample? = null
    private val pending = PersonalSignPackage()
    private var generation = 0L

    private data class Sample(val label: String, val staged: Boolean, val manual: Boolean, var started: Long? = null, val frames: MutableList<SignFrame> = mutableListOf())

    @Synchronized fun canTeach(label: String) = storageAvailable && label.isNotBlank() && label.length <= SignDictionary.maxText &&
        (label in personal.labels() || personal.labels().size < PersonalSignPackage.maxLabels)

    @Synchronized fun teach(label: String, staged: Boolean = false, manual: Boolean = false): Boolean {
        val cleaned = label.trim()
        if (sample != null || !canTeach(cleaned)) return false
        rolling.clear()
        sample = Sample(cleaned, staged, manual)
        return true
    }

    @Synchronized fun pendingCount(label: String) = pending.labels()[label] ?: 0

    @Synchronized fun removePending(label: String, index: Int): Boolean {
        val snapshot = pending.snapshot()
        val entries = snapshot[label] ?: return false
        if (index !in entries.indices) return false
        val remaining = entries.filterIndexed { i, _ -> i != index }
        pending.restore(if (remaining.isEmpty()) snapshot - label else snapshot + (label to remaining))
        return true
    }

    @Synchronized fun savePending(label: String): Boolean =
        saveAndVerify(label) in setOf(SignSaveResult.NEEDS_PRACTICE, SignSaveResult.VERIFIED)

    @Synchronized fun saveAndVerify(label: String): SignSaveResult {
        val staged = pending.snapshot()
        val added = staged[label] ?: return SignSaveResult.NO_SAMPLE
        if (!canTeach(label)) return SignSaveResult.STORAGE_FAILURE
        val before = dictionary
        val combined = (before.examples[label].orEmpty() + added).takeLast(PersonalSignPackage.maxSamples)
        if (!commit(before.copy(examples = before.examples + (label to combined)))) return SignSaveResult.STORAGE_FAILURE
        val restored = runCatching { store?.load() ?: dictionary }.getOrNull()
        val entries = restored?.examples?.get(label)
        if (restored == null || entries == null || !sameSamples(combined, entries)) {
            dictionary = before
            personal.restore(before.examples)
            return SignSaveResult.READBACK_FAILURE
        }
        pending.restore(staged - label)
        val verifier = PersonalSignPackage().apply { restore(restored.examples) }
        return if (added.all { verifier.identify(listOf(it)) == label }) SignSaveResult.VERIFIED
            else SignSaveResult.NEEDS_PRACTICE
    }

    private fun sameSamples(expected: List<List<SignFrame>>, read: List<List<SignFrame>>): Boolean =
        expected.size == read.size && expected.zip(read).all { (first, second) ->
            first.size == second.size && first.zip(second).all { (one, two) ->
                one.left.contentEquals(two.left) && one.right.contentEquals(two.right) &&
                    one.expression.contentEquals(two.expression)
            }
        }

    @Synchronized fun captureReport(): SignCaptureReport {
        val frames = sample?.frames.orEmpty()
        return SignCaptureReport(frames.size, frames.count(SignFrame::hasHands))
    }

    @Synchronized fun deleteSample(label: String, index: Int): Boolean {
        val entries = dictionary.examples[label] ?: return false
        if (index !in entries.indices) return false
        val remaining = entries.filterIndexed { i, _ -> i != index }
        val next = if (remaining.isEmpty()) dictionary.examples - label else dictionary.examples + (label to remaining)
        return commit(dictionary.copy(examples = next))
    }

    @Synchronized fun finishManualSample(): SignSampleResult? {
        val active = sample?.takeIf { it.manual } ?: return null
        return finishSample(active)
    }

    private fun finishSample(active: Sample): SignSampleResult {
        sample = null
        PersonalSignPackage.sampleIssue(active.frames)?.let { return it }
        if (active.staged) {
            return if (pending.teach(active.label, active.frames)) SignSampleResult.STAGED else SignSampleResult.VOCABULARY_FULL
        }
        if (!personal.teach(active.label, active.frames)) return SignSampleResult.VOCABULARY_FULL
        val saved = commit(dictionary.copy(examples = personal.snapshot()))
        if (!saved) personal.restore(dictionary.examples)
        return if (saved) SignSampleResult.SAVED else SignSampleResult.STORAGE_FAILURE
    }

    @Synchronized fun cancelSample() { sample = null }

    @Synchronized fun labels() = personal.labels()
    @Synchronized fun needsAslWide() = selected.language == SignLanguageId.ASL250

    @Synchronized fun trackingMode() = when (selected.language) {
        SignLanguageId.PERSONAL, SignLanguageId.ASL_ALPHABET, SignLanguageId.ALPHABET_PERSONAL -> SignTrackingMode.HANDS
        SignLanguageId.COMBINED -> SignTrackingMode.COMBINED
        else -> SignTrackingMode.BODY
    }

    @Synchronized fun select(language: SignLanguageId) {
        selected = packages.firstOrNull { it.language == language } ?: return
        resetSignal()
    }

    @Synchronized fun resetSignal(): Long {
        generation++
        rolling.clear()
        generalRolling.clear()
        sample = null
        gate = SignReleaseGate()
        lastAnalysis = Long.MIN_VALUE
        return generation
    }

    @Synchronized fun favorites() = dictionary.favorites

    @Synchronized fun addFavorite(text: String): Boolean {
        val clean = text.trim()
        if (clean.isEmpty() || clean.length > SignDictionary.maxText) return false
        return commit(dictionary.copy(favorites = (listOf(clean) + dictionary.favorites)
            .distinct().take(SignDictionary.maxFavorites)))
    }

    @Synchronized fun deleteFavorite(text: String) =
        commit(dictionary.copy(favorites = dictionary.favorites - text))

    @Synchronized fun rename(old: String, new: String): Boolean {
        val clean = new.trim()
        val examples = dictionary.examples[old] ?: return false
        if (clean.isEmpty() || clean.length > SignDictionary.maxText || clean in dictionary.examples && clean != old) return false
        return commit(dictionary.copy(examples = dictionary.examples - old + (clean to examples)))
    }

    @Synchronized fun delete(text: String) = commit(dictionary.copy(examples = dictionary.examples - text))

    @Synchronized fun clear(): Boolean {
        resetSignal()
        return commit(dictionary.copy(examples = emptyMap()))
    }

    @Synchronized fun clearAll(): Boolean {
        resetSignal()
        if (!commit(SignDictionary(), allowRepair = true)) return false
        pending.restore(emptyMap())
        return true
    }

    private fun commit(value: SignDictionary, allowRepair: Boolean = false): Boolean {
        if (!storageAvailable && !allowRepair) return false
        try { store?.save(value) } catch (_: Exception) { return false }
        dictionary = value
        storageAvailable = true
        personal.restore(value.examples)
        return true
    }

    @Synchronized fun update(run: Long, frame: SignFrame, body: SignFrame? = null): SignObservation? {
        if (run != generation) return null
        sample?.let { active ->
            val started = active.started ?: frame.time.also { active.started = it }
            val preparation = if (active.staged) 0L else 650L
            if (frame.time - started < preparation) return SignObservation(frame.hasHands, phase = SignSamplePhase.PREPARE, handCount = frame.detectedHands)
            active.frames.add(frame.copy(aslWide = null, alphabet = null))
            if (active.manual || frame.time - started < preparation + 1350) {
                return SignObservation(frame.hasHands, phase = SignSamplePhase.RECORD, handCount = frame.detectedHands)
            }
            return SignObservation(frame.hasHands, sampleResult = finishSample(active), handCount = frame.detectedHands)
        }
        val combined = selected as? CombinedSignPackage
        val handMode = trackingMode() != SignTrackingMode.BODY
        append(rolling, frame, clearOnMissing = !handMode)
        if (selected.language == SignLanguageId.COMBINED)
            append(generalRolling, body ?: SignFrame(frame.time, null, null, null), clearOnMissing = true)
        val hands = frame.hasHands || body?.hasHands == true
        if (!hands) {
            gate.hear(null, false, frame.time)
            return SignObservation(false, handCount = frame.detectedHands)
        }
        val analysisInterval = if (handMode) 110L else 270L
        if (lastAnalysis != Long.MIN_VALUE && frame.time - lastAnalysis < analysisInterval)
            return SignObservation(true, handCount = frame.detectedHands)
        lastAnalysis = frame.time
        val current = windows(rolling, frame.time, handMode)
        val prediction = when (selected.language) {
            SignLanguageId.ALPHABET_PERSONAL -> combined!!.predict(current, listOf(rolling.toList()))
            SignLanguageId.ASL_ALPHABET -> selected.predict(listOf(rolling.toList()))
            SignLanguageId.COMBINED -> combined!!.predict(current, windows(generalRolling, frame.time, false))
            else -> selected.predict(current)
        }
        val token = gate.hear(prediction.accepted, true, frame.time, prediction.completedMotion)
        if (token != null && prediction.completedMotion) rolling.clear()
        return SignObservation(true, token, matched = prediction.accepted != null,
            options = prediction.options, handCount = frame.detectedHands, hypothesis = prediction.accepted ?: prediction.options.firstOrNull())
    }

    private fun append(track: ArrayDeque<SignFrame>, frame: SignFrame, clearOnMissing: Boolean) {
        if (track.lastOrNull()?.let { frame.time - it.time > 450 } == true) track.clear()
        if (frame.hasHands) track.addLast(frame) else if (clearOnMissing) track.clear()
        while (track.firstOrNull()?.let { frame.time - it.time > 1750 } == true) track.removeFirst()
    }

    private fun windows(track: ArrayDeque<SignFrame>, now: Long, handMode: Boolean): List<List<SignFrame>> {
        val durations = if (handMode) listOf(280L, 450L, 650L, 900L, 1300L, 1700L) else listOf(900L, 1300L, 1700L)
        return durations.mapNotNull { duration ->
            track.filter { now - it.time <= duration }.takeIf {
                it.isNotEmpty() && now - it.first().time >= duration - 250
            }
        }
    }
}

internal class SignDraft {
    private var previousToken: String? = null
    private var previousDraft: String? = null
    private var tokenStart = -1

    fun append(draft: String, token: String): String {
        val joinsLetters = previousToken?.let { it.length == 1 && draft.endsWith(it) } == true && token.length == 1
        previousToken = token
        val separator = if (draft.isEmpty() || draft.last().isWhitespace() || joinsLetters) "" else " "
        previousDraft = draft
        tokenStart = draft.length + separator.length
        return (draft + separator + token).take(4000)
    }

    fun undo(draft: String): String {
        val result = if (ownsLast(draft)) previousDraft ?: draft else draft
        edited()
        return result
    }

    fun replaceLast(draft: String, token: String): String {
        if (!ownsLast(draft)) return draft
        previousToken = token
        return (draft.take(tokenStart) + token).take(4000)
    }

    private fun ownsLast(draft: String) = tokenStart in 0..draft.length && draft.substring(tokenStart) == previousToken

    fun edited() { previousToken = null; previousDraft = null; tokenStart = -1 }
}

/** Keep only the latest analyzed frame and target a slower cadence on slower handsets. */
internal class SignCameraCadence {
    private var elapsedMs = 0L
    val intervalMs get() = (elapsedMs * 5 / 4).coerceIn(65L, 185L)

    fun record(latencyMs: Long) {
        elapsedMs = (elapsedMs * 3 + latencyMs.coerceIn(0L, 500L)) / 4
    }
}
