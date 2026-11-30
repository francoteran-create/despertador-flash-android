package com.despertadorflash

import kotlin.random.Random

internal enum class TatetiMark { X, O; fun other() = if (this == X) O else X }
internal enum class TatetiLevel { EASY, MEDIUM, IMPOSSIBLE }

internal data class TatetiBoard(
    val cells: List<TatetiMark?> = List(9) { null },
    val turn: TatetiMark = TatetiMark.X
) {
    val winningLine: List<Int>? get() = lines.firstOrNull { line ->
        val mark = cells[line.first()]
        mark != null && line.all { cells[it] == mark }
    }
    val winner: TatetiMark? get() = winningLine?.let { cells[it.first()] }
    val finished: Boolean get() = winningLine != null || cells.none { it == null }
    val moves: List<Int> get() = if (finished) emptyList() else cells.indices.filter { cells[it] == null }

    fun play(index: Int): TatetiBoard? {
        if (index !in cells.indices || cells[index] != null || finished) return null
        return TatetiBoard(cells.toMutableList().apply { set(index, turn) }, turn.other())
    }

    companion object {
        private val lines = listOf(
            listOf(0, 1, 2), listOf(3, 4, 5), listOf(6, 7, 8),
            listOf(0, 3, 6), listOf(1, 4, 7), listOf(2, 5, 8),
            listOf(0, 4, 8), listOf(2, 4, 6)
        )
    }
}

internal object TatetiOpponent {
    fun move(board: TatetiBoard, level: TatetiLevel, random: Random = Random.Default): Int? {
        val moves = board.moves
        if (moves.isEmpty()) return null
        return when (level) {
            TatetiLevel.EASY -> moves.random(random)
            TatetiLevel.MEDIUM -> {
                val opposite = board.copy(turn = board.turn.other())
                moves.firstOrNull { board.play(it)?.winner == board.turn }
                    ?: moves.firstOrNull { opposite.play(it)?.winner == opposite.turn }
                    ?: moves.random(random)
            }
            TatetiLevel.IMPOSSIBLE -> {
                val memo = HashMap<TatetiBoard, Int>()
                val ranked = moves.associateWith { minimax(checkNotNull(board.play(it)), board.turn, memo) }
                val best = ranked.values.max()
                ranked.keys.filter { ranked.getValue(it) == best }.random(random)
            }
        }
    }

    private fun minimax(board: TatetiBoard, cpu: TatetiMark, memo: MutableMap<TatetiBoard, Int>): Int =
        memo.getOrPut(board) {
            val winner = board.winner
            val spare = board.cells.count { it == null }
            when {
                winner == cpu -> 1 + spare
                winner != null -> -1 - spare
                board.finished -> 0
                else -> {
                    val scores = board.moves.map { minimax(checkNotNull(board.play(it)), cpu, memo) }
                    if (board.turn == cpu) scores.max() else scores.min()
                }
            }
        }
}
