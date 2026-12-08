package com.despertadorflash

import kotlin.random.Random

internal data class SnakeCell(val x: Int, val y: Int) {
    operator fun plus(direction: SnakeDirection) = SnakeCell(x + direction.dx, y + direction.dy)
}

internal enum class SnakeDirection(val dx: Int, val dy: Int) {
    UP(0, -1), RIGHT(1, 0), DOWN(0, 1), LEFT(-1, 0);
    fun opposite(other: SnakeDirection) = dx + other.dx == 0 && dy + other.dy == 0
}

internal enum class SnakeSpeed(private val start: Long) {
    SLOW(500), STANDARD(330), FAST(205);
    fun interval(level: Int): Long = (start * 18 / (17L + level)).coerceAtLeast(1)
}

internal enum class SnakeTick { MOVED, ATE, HIT, FILLED }

internal class SnakeGame(val side: Int = 16, private val random: Random = Random.Default) {
    init { require(side >= 6) }

    var body = initialBody()
        private set
    var food = nextFood()
        private set
    var direction = SnakeDirection.RIGHT
        private set
    private var pending: SnakeDirection? = null
    var score = 0
        private set
    val level: Int
        get() = 1 + score / 10
    var finished = false
        private set
    var won = false
        private set

    fun steer(next: SnakeDirection): Boolean {
        if (finished || pending != null || next == direction || next.opposite(direction)) return false
        pending = next
        return true
    }

    fun tick(): SnakeTick {
        if (finished) return if (won) SnakeTick.FILLED else SnakeTick.HIT
        pending?.let { direction = it }
        pending = null
        val head = body.first() + direction
        val grows = food == head
        // During an ordinary move the old tail is no longer occupied.
        val occupied = if (grows) body else body.dropLast(1)
        if (head.x !in 0 until side || head.y !in 0 until side || head in occupied) {
            finished = true
            return SnakeTick.HIT
        }
        body = listOf(head) + occupied
        if (!grows) return SnakeTick.MOVED
        score++
        food = nextFood()
        won = food == null
        finished = won
        return if (won) SnakeTick.FILLED else SnakeTick.ATE
    }

    private fun initialBody(): List<SnakeCell> = List(3) { SnakeCell(side / 2 - it, side / 2) }

    private fun nextFood(): SnakeCell? {
        val occupied = body.toHashSet()
        val empty = (0 until side * side).map { SnakeCell(it % side, it / side) }.filterNot { it in occupied }
        return empty.randomOrNull(random)
    }
}
