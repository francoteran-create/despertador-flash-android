package com.despertadorflash

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class ArcadeRulesTest {
    @Test fun impossibleTicTacToeSurvivesEveryHumanMove() {
        var matches = 0
        fun explore(board: TatetiBoard, machine: TatetiMark) {
            if (board.finished) {
                assertNotEquals(machine.other(), board.winner)
                matches++
            } else if (board.turn == machine) {
                val move = requireNotNull(TatetiOpponent.move(board, TatetiLevel.IMPOSSIBLE, Random(12)))
                explore(requireNotNull(board.play(move)), machine)
            } else {
                board.moves.forEach { explore(requireNotNull(board.play(it)), machine) }
            }
        }
        explore(TatetiBoard(), TatetiMark.X)
        explore(TatetiBoard(), TatetiMark.O)
        assertTrue(matches > 100)
    }

    @Test fun mediumTicTacToeWinsAndBlocksAndEasyChoosesALegalMove() {
        fun load(vararg moves: Int): TatetiBoard = moves.fold(TatetiBoard()) { board, index ->
            requireNotNull(board.play(index))
        }
        assertEquals(2, TatetiOpponent.move(load(0, 4, 1, 8), TatetiLevel.MEDIUM))
        assertEquals(2, TatetiOpponent.move(load(0, 4, 1), TatetiLevel.MEDIUM))
        val midway = load(1, 2, 3)
        repeat(10) { seed -> assertTrue(TatetiOpponent.move(midway, TatetiLevel.EASY, Random(seed)) in midway.moves) }
        val win = load(0, 3, 1, 4, 2)
        assertEquals(TatetiMark.X, win.winner)
        assertNull(win.play(8))
        assertNull(midway.play(1))
        val draw = load(0, 1, 2, 4, 3, 5, 7, 6, 8)
        assertTrue(draw.finished)
        assertNull(draw.winner)
        assertNull(TatetiOpponent.move(draw, TatetiLevel.IMPOSSIBLE))
    }

    @Test fun snakeMovesAndGrowsWithoutPlacingFoodOnItsBody() {
        val random = object : Random() {
            override fun nextBits(bitCount: Int): Int = 0
            override fun nextInt(until: Int): Int = 19
        }
        val game = SnakeGame(6, random)
        assertEquals(SnakeCell(4, 3), game.food)
        assertEquals(SnakeTick.ATE, game.tick())
        assertEquals(4, game.body.size)
        assertEquals(1, game.score)
        assertFalse(game.body.contains(game.food))
    }

    @Test fun snakeOnlyAcceptsOneNonReversingTurnPerTickAndStopsAtBoundary() {
        val game = SnakeGame(6, Random(12))
        assertFalse(game.steer(SnakeDirection.LEFT))
        assertTrue(game.steer(SnakeDirection.UP))
        assertFalse(game.steer(SnakeDirection.LEFT))
        game.tick()
        assertEquals(SnakeCell(3, 2), game.body.first())
        game.tick()
        game.tick()
        assertEquals(SnakeTick.HIT, game.tick())
        assertTrue(game.finished)
        assertFalse(game.steer(SnakeDirection.RIGHT))
        assertEquals(SnakeCell(3, 0), game.body.first())
    }

    @Test fun snakeCanEnterTheMovingTailButHitsTheBody() {
        fun replay(vararg foodIndices: Int): SnakeTick {
            val positions = foodIndices.iterator()
            val game = SnakeGame(6, object : Random() {
                override fun nextBits(bitCount: Int): Int = 0
                override fun nextInt(until: Int): Int = if (positions.hasNext()) positions.nextInt() else 0
            })
            assertEquals(SnakeTick.ATE, game.tick())
            for (direction in listOf(SnakeDirection.UP, SnakeDirection.LEFT)) {
                assertTrue(game.steer(direction))
                game.tick()
            }
            assertTrue(game.steer(SnakeDirection.DOWN))
            return game.tick()
        }
        assertEquals(SnakeTick.MOVED, replay(19, 0))
        assertEquals(SnakeTick.HIT, replay(19, 16, 0))
    }

    @Test fun snakeAcceleratesEachTenPointsAndRestartsAtLevelOne() {
        val side = 48
        val foodAhead = object : Random() {
            override fun nextBits(bitCount: Int): Int = 0
            // Choose the first cell after the head as the snake grows to the right.
            override fun nextInt(until: Int): Int = (side / 2) * (side + 1) - 2
        }
        val game = SnakeGame(side, foodAhead)
        val startingLevel = game.level
        val levels = (1..20).map {
            assertEquals(SnakeTick.ATE, game.tick())
            game.level
        }
        assertEquals(1, startingLevel)
        assertEquals(List(9) { 1 } + List(10) { 2 } + 3, levels)
        val restarted = SnakeGame()
        assertEquals(0, restarted.score)
        assertEquals(startingLevel, restarted.level)
        assertTrue(SnakeSpeed.SLOW.interval(startingLevel) > SnakeSpeed.STANDARD.interval(startingLevel))
        assertTrue(SnakeSpeed.STANDARD.interval(startingLevel) > SnakeSpeed.FAST.interval(startingLevel))
        SnakeSpeed.entries.forEach { speed ->
            assertEquals(speed.interval(startingLevel), speed.interval(restarted.level))
            // A full 16 x 16 game can reach level 26.
            val intervals = (1..26).map(speed::interval)
            assertTrue(intervals.zipWithNext().all { (previous, next) -> previous > next })
        }
    }
    @Test fun welcomeRetainsItsLayoutAndProfileFallbacks() {
        assertEquals(500f, centeredWelcomeHeight(660f, 80f), .01f)
        assertEquals(140f, centeredWelcomeHeight(320f, 90f), .01f)
        assertEquals("Sol", preferredDisplayName(" Sol ", "Apodo", "Nombre"))
        assertEquals("Apodo", preferredDisplayName("   ", " Apodo ", "Nombre"))
        assertEquals("Nombre", preferredDisplayName(null, null, "Nombre"))
        assertEquals("", preferredDisplayName(null, "", null))
    }
}
