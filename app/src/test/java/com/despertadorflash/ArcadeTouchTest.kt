package com.despertadorflash

import org.junit.Assert.*
import org.junit.Test

class ArcadeTouchTest {
    @Test fun joystickHasADeadZoneAndFourDominantDirections() {
        assertNull(snakeJoystickDirection(.12f, -.18f))
        assertEquals(SnakeDirection.UP, snakeJoystickDirection(.3f, -.73f))
        assertEquals(SnakeDirection.RIGHT, snakeJoystickDirection(.60f, .22f))
        assertEquals(SnakeDirection.DOWN, snakeJoystickDirection(-.40f, .7f))
        assertEquals(SnakeDirection.LEFT, snakeJoystickDirection(-.8f, -.14f))
    }

    @Test fun joystickSteeringCannotReverseOrQueueAnExtraTurn() {
        val game = SnakeGame()
        assertFalse(game.steer(requireNotNull(snakeJoystickDirection(-.7f, 0f))))
        assertTrue(game.steer(requireNotNull(snakeJoystickDirection(0f, -.7f))))
        assertFalse(game.steer(requireNotNull(snakeJoystickDirection(-.7f, 0f))))
        game.tick()
        assertEquals(SnakeDirection.UP, game.direction)
    }
}
