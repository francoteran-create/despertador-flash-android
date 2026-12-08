package com.despertadorflash

import android.content.SharedPreferences
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.abs

@Composable
internal fun GamesCover(
    record: Int, playerName: String, back: () -> Unit, onBlocks: () -> Unit, onTateti: () -> Unit, onSnake: () -> Unit
) {
    var guide by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        NeonHeader(stringResource(R.string.games_title), back)
        if (playerName.isNotBlank()) Text(playerName, color = cyan, fontFamily = graffiti, fontSize = 17.sp)
        GameCoverCard(stringResource(R.string.games_blocks), stringResource(R.string.games_record, record), cyan, onBlocks) {
            Canvas(Modifier.size(88.dp)) {
                val step = size.width / 4
                repeat(9) { index ->
                    if (index != 2 && index != 6) {
                        val column = index % 3
                        val row = index / 3
                        val tone = blockColors[1 + (row + column) % 3]
                        drawRoundRect(Brush.linearGradient(listOf(tone, tone.copy(alpha = .24f))),
                            Offset(step * (column + .5f), step * (row + .5f)), Size(step * .85f, step * .85f),
                            CornerRadius(step * .16f))
                    }
                }
            }
        }
        GameCoverCard(stringResource(R.string.games_tateti), stringResource(R.string.games_tateti_description), magenta, onTateti) {
            Canvas(Modifier.size(88.dp)) {
                val step = size.width / 3
                for (index in 1..2) {
                    val p = step * index
                    drawLine(magenta.copy(alpha = .45f), Offset(p, 3f), Offset(p, size.height - 3f), 2.dp.toPx())
                    drawLine(magenta.copy(alpha = .45f), Offset(3f, p), Offset(size.width - 3f, p), 2.dp.toPx())
                }
                drawCircle(cyan, step * .29f, Offset(step * .5f, step * .5f), style = Stroke(3.dp.toPx()))
                drawLine(yellow, Offset(step * 1.27f, step * 1.27f), Offset(step * 1.73f, step * 1.73f),
                    4.dp.toPx(), StrokeCap.Round)
                drawLine(yellow, Offset(step * 1.73f, step * 1.27f), Offset(step * 1.27f, step * 1.73f),
                    4.dp.toPx(), StrokeCap.Round)
                drawCircle(cyan, step * .29f, Offset(step * 2.5f, step * 2.5f), style = Stroke(3.dp.toPx()))
            }
        }
        GameCoverCard(stringResource(R.string.games_snake), stringResource(R.string.games_snake_description), yellow, onSnake) {
            Canvas(Modifier.size(88.dp)) {
                val step = size.width / 6
                val cells = listOf(4 to 1, 3 to 1, 3 to 2, 3 to 3, 2 to 3, 1 to 3, 1 to 4)
                cells.forEachIndexed { index, (x, y) ->
                    val tone = listOf(cyan, yellow, magenta)[index % 3]
                    drawRoundRect(tone, Offset(x * step, y * step), Size(step * .85f, step * .85f), CornerRadius(step * .2f))
                }
                drawCircle(magenta, step * .29f, Offset(step * 5.1f, step * 3.45f))
            }
        }
        TextButton(onClick = { guide = true }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.games_blocks_guide))
        }
    }
    if (guide) AlertDialog(onDismissRequest = { guide = false }, title = { Text(stringResource(R.string.games_blocks)) },
        text = { Text(stringResource(R.string.games_blocks_help)) },
        confirmButton = { TextButton(onClick = { guide = false }) { Text(stringResource(R.string.games_done)) } })
}

@Composable
private fun GameCoverCard(title: String, subtitle: String, accent: Color, open: () -> Unit, art: @Composable () -> Unit) {
    val shape = RoundedCornerShape(23.dp)
    Row(Modifier.fillMaxWidth().heightIn(min = 108.dp).clip(shape)
        .background(Brush.linearGradient(listOf(accent.copy(alpha = .17f), Color(0xFF08090D))))
        .border(1.dp, accent.copy(alpha = .66f), shape).clickable(role = Role.Button, onClick = open).padding(13.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, fontFamily = graffiti, fontSize = 21.sp, color = Color.White)
            Text(subtitle, color = accent, style = MaterialTheme.typography.labelMedium)
        }
        art()
    }
}

@Composable
internal fun ListeningHud(status: String, detection: String, listening: Boolean, toggle: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(detection.ifBlank { status }, color = if (detection.isBlank()) Color(0xFFC6CBD2) else yellow,
            modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.labelMedium)
        TextButton(onClick = toggle, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(if (listening) R.string.games_stop_listening else R.string.games_listen), color = cyan)
        }
    }
    if (listening) SoundApproximationNotice(inGame = true)
}

@Composable
internal fun TatetiScreen(
    model: NeonGameModel, prefs: SharedPreferences, microphone: String, detected: String,
    listening: Boolean, toggle: () -> Unit, back: () -> Unit
) {
    val board = model.tateti
    val local = model.tatetiLocal
    val level = model.tatetiLevel
    val humanTurn = local || board.turn == TatetiMark.X
    val winner = board.winner
    val result = when {
        !board.finished && local -> stringResource(R.string.tateti_moves, board.turn.name)
        !board.finished && humanTurn -> stringResource(R.string.tateti_you)
        !board.finished -> stringResource(R.string.tateti_cpu)
        winner == null -> stringResource(R.string.tateti_draw)
        local -> stringResource(R.string.tateti_local_win, winner.name)
        winner == TatetiMark.X -> stringResource(R.string.tateti_win)
        else -> stringResource(R.string.tateti_loss)
    }
    val glow = remember { Animatable(0f) }
    LaunchedEffect(board.finished) {
        glow.snapTo(0f)
        if (board.finished) glow.animateTo(1f, tween(540))
    }
    LaunchedEffect(board, local, level, model.foreground) {
        if (local || humanTurn || board.finished || !model.foreground) return@LaunchedEffect
        delay(280)
        val move = withContext(Dispatchers.Default) { TatetiOpponent.move(board, level) }
        if (move != null && model.foreground && model.tateti == board) model.playTateti(move, prefs)
    }
    BackHandler(onBack = back)
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(7.dp)) {
        NeonHeader(stringResource(R.string.games_tateti), back)
        ListeningHud(microphone, detected, listening, toggle)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
            FilterChip(!local, onClick = { model.setTatetiLocal(false, prefs) }, label = { Text(stringResource(R.string.tateti_solo)) })
            FilterChip(local, onClick = { model.setTatetiLocal(true, prefs) }, label = { Text(stringResource(R.string.tateti_local)) })
        }
        if (!local) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                listOf(R.string.tateti_easy, R.string.tateti_medium, R.string.tateti_impossible).forEachIndexed { index, label ->
                    val choice = TatetiLevel.entries[index]
                    FilterChip(level == choice, onClick = { model.setTatetiLevel(choice, prefs) },
                        label = { Text(stringResource(label)) })
                }
            }
        }
        val prefix = if (local) "local" else "solo"
        Text(stringResource(if (local) R.string.tateti_score_local else R.string.tateti_score_solo,
            prefs.getInt(prefix + "_x", 0), prefs.getInt(prefix + "_o", 0), prefs.getInt(prefix + "_draw", 0)),
            color = cyan, style = MaterialTheme.typography.labelMedium)
        val statusShape = RoundedCornerShape(12.dp)
        Text(result, color = if (board.finished) yellow else Color.White, fontFamily = graffiti, fontSize = 22.sp,
            modifier = Modifier.background(magenta.copy(alpha = glow.value * .19f), statusShape)
                .semantics { liveRegion = LiveRegionMode.Polite }.padding(horizontal = 10.dp, vertical = 3.dp))
        val winningLine = board.winningLine.orEmpty()
        Column(Modifier.widthIn(max = 315.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            repeat(3) { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    repeat(3) { column ->
                        val index = row * 3 + column
                        val mark = board.cells[index]
                        val label = stringResource(R.string.tateti_cell, row + 1, column + 1,
                            mark?.name ?: stringResource(R.string.tateti_empty))
                        val tint = when (mark) { TatetiMark.X -> cyan; TatetiMark.O -> magenta; null -> Color(0xFF4D6873) }
                        val highlight = index in winningLine || board.finished && winner == null
                        val shape = RoundedCornerShape(12.dp)
                        Box(Modifier.weight(1f).aspectRatio(1f).clip(shape)
                            .background(tint.copy(alpha = if (highlight) .10f + glow.value * .34f else .09f))
                            .border(1.dp, if (highlight) yellow else tint.copy(alpha = .55f), shape)
                            .clickable(enabled = humanTurn && !board.finished && mark == null, role = Role.Button) {
                                model.playTateti(index, prefs)
                            }.semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
                            if (mark != null) Canvas(Modifier.fillMaxSize(.53f)) {
                                val stroke = 5.dp.toPx()
                                if (mark == TatetiMark.X) {
                                    drawLine(tint, Offset.Zero, Offset(size.width, size.height), stroke, StrokeCap.Round)
                                    drawLine(tint, Offset(0f, size.height), Offset(size.width, 0f), stroke, StrokeCap.Round)
                                } else {
                                    drawCircle(tint, size.minDimension / 2 - stroke / 2, style = Stroke(stroke))
                                }
                            }
                        }
                    }
                }
            }
        }
        OutlinedButton(onClick = { model.tateti = TatetiBoard() }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.games_restart))
        }
    }
}

@Composable
internal fun SnakeScreen(
    model: NeonGameModel, prefs: SharedPreferences, microphone: String, detected: String,
    listening: Boolean, toggle: () -> Unit, back: () -> Unit
) {
    val snake = model.snake
    val revision = model.snakeRevision
    val enabled = model.foreground && !model.snakePaused && !snake.finished
    val retro = model.snakeRetro
    val accent = if (retro) Color(0xFF79F775) else cyan
    val view = LocalView.current
    var options by remember { mutableStateOf(false) }
    var restart by remember { mutableStateOf(false) }
    LaunchedEffect(snake, model.snakeSpeed, enabled) {
        if (!enabled) return@LaunchedEffect
        while (!snake.finished) {
            delay(model.snakeSpeed.interval(snake.score))
            if (!model.foreground || model.snakePaused) break
            val event = snake.tick()
            model.snakeRevision++
            if (snake.score > model.snakeRecord) {
                model.snakeRecord = snake.score
                prefs.edit().putInt("record", snake.score).apply()
            }
            if (model.snakeHaptics && event != SnakeTick.MOVED) {
                view.performHapticFeedback(if (event == SnakeTick.HIT) HapticFeedbackConstants.LONG_PRESS
                    else HapticFeedbackConstants.CLOCK_TICK)
            }
        }
    }
    val steer: (SnakeDirection) -> Unit = { if (enabled) snake.steer(it) }
    BackHandler(onBack = back)
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp)) {
        val wide = maxWidth > maxHeight && maxWidth >= 560.dp
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            NeonHeader(stringResource(R.string.games_snake), back) {
                NeonOverflow(stringResource(R.string.games_options), linkedMapOf(
                    "settings" to stringResource(R.string.games_options),
                    "restart" to stringResource(R.string.games_restart),
                    "exit" to stringResource(R.string.games_exit)
                )) {
                    when (it) {
                        "settings" -> { model.snakePaused = true; options = true }
                        "restart" -> { model.snakePaused = true; restart = true }
                        else -> back()
                    }
                }
            }
            ListeningHud(microphone, detected, listening, toggle)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally)) {
                Text(stringResource(R.string.snake_score, snake.score), color = accent, fontFamily = graffiti, fontSize = 19.sp)
                Text(stringResource(R.string.games_record, model.snakeRecord), color = yellow)
                Text(stringResource(R.string.snake_level, 1 + snake.score / 4), color = Color.White)
            }
            if (wide) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically) {
                    SnakeBoard(snake, revision, retro, Modifier.width(232.dp))
                    SnakeActions(model, enabled, accent, steer)
                }
            } else {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    SnakeBoard(snake, revision, retro, Modifier.widthIn(max = 320.dp).fillMaxWidth())
                }
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    SnakeActions(model, enabled, accent, steer)
                }
            }
        }
    }
    if (restart) AlertDialog(onDismissRequest = { restart = false },
        title = { Text(stringResource(R.string.games_restart_prompt)) },
        confirmButton = { TextButton(onClick = { model.resetSnake(); restart = false }) { Text(stringResource(R.string.games_restart)) } },
        dismissButton = { TextButton(onClick = { restart = false }) { Text(stringResource(R.string.games_cancel)) } })
    if (options) AlertDialog(onDismissRequest = { options = false },
        title = { Text(stringResource(R.string.games_options)) }, text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(retro, onClick = { model.snakeRetro = true; prefs.edit().putBoolean("retro", true).apply() },
                        label = { Text(stringResource(R.string.snake_retro)) })
                    FilterChip(!retro, onClick = { model.snakeRetro = false; prefs.edit().putBoolean("retro", false).apply() },
                        label = { Text(stringResource(R.string.snake_neon)) })
                }
                listOf(R.string.snake_slow, R.string.snake_standard, R.string.snake_fast).forEachIndexed { index, label ->
                    val speed = SnakeSpeed.entries[index]
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.RadioButton) {
                        model.snakeSpeed = speed
                        prefs.edit().putInt("speed", speed.ordinal).apply()
                    }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = model.snakeSpeed == speed, onClick = null)
                        Text(stringResource(label), Modifier.padding(start = 8.dp))
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Switch(model.snakeHaptics, onCheckedChange = { model.snakeHaptics = it; prefs.edit().putBoolean("haptics", it).apply() })
                    Text(stringResource(R.string.snake_haptics))
                }
            }
        }, confirmButton = { TextButton(onClick = { options = false }) { Text(stringResource(R.string.games_done)) } })
}

@Composable
private fun SnakeActions(model: NeonGameModel, enabled: Boolean, accent: Color, steer: (SnakeDirection) -> Unit) {
    val snake = model.snake
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        if (snake.finished || model.snakeStarted && !enabled) {
            Text(stringResource(if (snake.won) R.string.snake_win else if (snake.finished) R.string.snake_game_over else R.string.snake_paused),
                color = yellow, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
        OutlinedButton(onClick = {
            if (snake.finished) {
                model.resetSnake()
                model.snakePaused = false
            } else model.snakePaused = !model.snakePaused
            model.snakeStarted = true
        }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(when {
                snake.finished -> R.string.games_restart
                !model.snakeStarted -> R.string.games_start
                enabled -> R.string.games_pause
                else -> R.string.games_resume
            }))
        }
        SnakeJoystick(enabled, accent, steer)
    }
}

@Composable
private fun SnakeJoystick(enabled: Boolean, accent: Color, steer: (SnakeDirection) -> Unit) {
    val send by rememberUpdatedState(steer)
    val description = stringResource(R.string.snake_joystick)
    val directions = listOf(
        SnakeDirection.LEFT to stringResource(R.string.snake_left),
        SnakeDirection.UP to stringResource(R.string.snake_up),
        SnakeDirection.RIGHT to stringResource(R.string.snake_right),
        SnakeDirection.DOWN to stringResource(R.string.snake_down)
    )
    var knob by remember { mutableStateOf(Offset.Zero) }
    Canvas(Modifier.size(142.dp).semantics {
        contentDescription = description
        if (!enabled) disabled()
        else customActions = directions.map { (direction, label) ->
            CustomAccessibilityAction(label) { send(direction); true }
        }
    }.pointerInput(enabled) {
        if (!enabled) return@pointerInput
        awaitEachGesture {
            val down = awaitFirstDown()
            val center = Offset(size.width * .5f, size.height * .5f)
            val radius = minOf(size.width, size.height) * .5f
            if ((down.position - center).getDistance() > radius) return@awaitEachGesture
            down.consume()
            var previous: SnakeDirection? = null
            try {
                var change = down
                while (change.pressed) {
                    val delta = (change.position - center) / radius
                    val distance = delta.getDistance()
                    knob = if (distance > 1f) delta / distance else delta
                    val direction = snakeJoystickDirection(delta.x, delta.y)
                    if (direction != null && direction != previous) send(direction)
                    previous = direction
                    change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    if (change.isConsumed) break
                    change.consume()
                }
            } finally {
                knob = Offset.Zero
            }
        }
    }) {
        val color = if (enabled) accent else Color.Gray
        val radius = size.minDimension / 2
        drawCircle(Color(0xFF091018), radius - 2.dp.toPx())
        drawCircle(color.copy(alpha = .78f), radius - 3.dp.toPx(), style = Stroke(2.dp.toPx()))
        drawCircle(color.copy(alpha = .22f), radius * .57f, style = Stroke(1.dp.toPx()))
        for ((dx, dy) in listOf(0 to -1, 0 to 1, -1 to 0, 1 to 0)) {
            val ray = Offset(dx.toFloat(), dy.toFloat())
            drawLine(color, center + ray * (radius * .74f), center + ray * (radius * .9f), 2.dp.toPx(), StrokeCap.Round)
        }
        val tip = center + knob * (radius * .51f)
        drawCircle(color.copy(alpha = .22f), radius * .35f, tip)
        drawCircle(color, radius * .32f, tip, style = Stroke(2.dp.toPx()))
    }
}

internal fun snakeJoystickDirection(x: Float, y: Float): SnakeDirection? = when {
    maxOf(abs(x), abs(y)) < .23f -> null
    abs(x) >= abs(y) && x >= 0 -> SnakeDirection.RIGHT
    abs(x) >= abs(y) -> SnakeDirection.LEFT
    y >= 0 -> SnakeDirection.DOWN
    else -> SnakeDirection.UP
}

@Composable
private fun SnakeBoard(
    snake: SnakeGame, revision: Int, retro: Boolean, modifier: Modifier
) {
    val shape = RoundedCornerShape(12.dp)
    val body = remember(snake, revision) { snake.body }
    val food = remember(snake, revision) { snake.food }
    val head = body.first()
    val boardLabel = stringResource(R.string.snake_board)
    val position = food?.let { stringResource(R.string.snake_status, head.y + 1, head.x + 1, it.y + 1, it.x + 1) }
    val palette = if (retro) listOf(Color(0xFF79F775), Color(0xFF3CCF61), Color(0xFF62EA6E))
        else listOf(cyan, yellow, magenta)
    Canvas(modifier.aspectRatio(1f).clip(shape).background(Color.Black).border(1.dp, palette[0], shape)
        .semantics { contentDescription = listOfNotNull(boardLabel, position).joinToString(". ") }) {
        val edge = size.width / snake.side
        for (index in 1 until snake.side) {
            val point = edge * index
            val grid = palette[0].copy(alpha = .11f)
            drawLine(grid, Offset(point, 0f), Offset(point, size.height))
            drawLine(grid, Offset(0f, point), Offset(size.width, point))
        }
        body.forEachIndexed { index, cell ->
            val origin = Offset(cell.x * edge + edge * .12f, cell.y * edge + edge * .12f)
            val tint = palette[index % palette.size]
            drawRoundRect(Brush.verticalGradient(listOf(tint, tint.copy(alpha = if (index == 0) .88f else .59f)),
                startY = origin.y, endY = origin.y + edge), origin, Size(edge * .76f, edge * .76f),
                CornerRadius(edge * .16f))
        }
        if (food != null) {
            val center = Offset((food.x + .5f) * edge, (food.y + .5f) * edge)
            val tint = if (retro) palette[0] else magenta
            drawCircle(tint.copy(alpha = .21f), edge * .47f, center)
            drawCircle(tint, edge * .29f, center)
            drawCircle(Color.White, edge * .085f, center)
        }
    }
}
