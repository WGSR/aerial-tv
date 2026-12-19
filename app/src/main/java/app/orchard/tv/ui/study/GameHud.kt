package app.orchard.tv.ui.study

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import app.orchard.tv.study.Game
import app.orchard.tv.ui.theme.Palette

/**
 * The strip above the question that gives each game its own face (fork addition). The questions,
 * options and minutes are the same whichever game is picked; the strip is where the game is won:
 * a board track for the monopoly, a tower that rises with right answers and loses a floor to a
 * wrong one, pairs lighting up, face-down cards, drawn cards and a pet that grows.
 */
@Composable
fun GameHud(game: Game, correct: Int, wrong: Int, total: Int, modifier: Modifier = Modifier) {
    Box(modifier.height(44.dp), contentAlignment = Alignment.CenterStart) {
        when (game.id) {
            "tower" -> TowerHud(correct, wrong, total)
            "match" -> MatchHud(correct, total)
            "memory" -> MemoryHud(correct, total)
            "cards" -> CardsHud(correct, total)
            "pet" -> PetHud(correct, total)
            else -> MonopolyHud(correct, total)
        }
    }
}

/** The board track: one dot per question, filled for every right answer. */
@Composable
private fun MonopolyHud(done: Int, total: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        for (i in 0 until total) {
            val filled = i < done
            Box(
                Modifier.size(if (filled) 18.dp else 14.dp)
                    .background(if (filled) Palette.Orange else Palette.FillStrong, RoundedCornerShape(50)),
            )
        }
    }
}

/** A brick per right answer, from the ground up; a wrong answer takes the top floor down. */
@Composable
private fun TowerHud(correct: Int, wrong: Int, total: Int) {
    val floors = (correct - wrong).coerceIn(0, total)
    val rows = total.coerceIn(1, 14)
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            for (i in 0 until rows) {
                val built = i >= rows - floors
                val width = (18 + i * 1.6f).dp
                Box(
                    Modifier.width(width).height(3.dp)
                        .background(if (built) Palette.Orange else Palette.FillStrong, RoundedCornerShape(1.dp)),
                )
            }
        }
        if (floors > 0) {
            Box(
                Modifier.size(7.dp)
                    .background(if (floors >= rows) Palette.Green else Palette.Blue, RoundedCornerShape(50)),
            )
        }
    }
}

/** Five pairs of tiles; every right answer lights one more pair in its own colour. */
@Composable
private fun MatchHud(correct: Int, total: Int) {
    val pairs = ((total + 1) / 2).coerceIn(1, 8)
    val colors = listOf(Palette.Blue, Palette.Green, Palette.Orange, Palette.Red, Color(0xFFBF5AF2), Color(0xFF64D2FF))
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        for (p in 0 until pairs) {
            val on = p < correct
            val c = if (on) colors[p % colors.size] else Palette.FillStrong
            Box(Modifier.size(20.dp).background(c, RoundedCornerShape(5.dp)))
            Box(Modifier.size(20.dp).background(c, RoundedCornerShape(5.dp)))
            if (p < pairs - 1) Spacer(Modifier.width(5.dp))
        }
    }
}

/** Mini cards: each right answer flips one face up. */
@Composable
private fun MemoryHud(correct: Int, total: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        for (i in 0 until total) {
            val on = i < correct
            Box(
                Modifier.width(14.dp).height(22.dp)
                    .background(if (on) Palette.Blue else Palette.FillStrong, RoundedCornerShape(4.dp)),
            )
        }
    }
}

/** Every right answer draws a card; the colour says how lucky the draw was. */
@Composable
private fun CardsHud(correct: Int, total: Int) {
    val rarities = remember(total) {
        (0 until total).map { i ->
            when ((i * 5 + 3) % 7) {
                0 -> 3
                1, 2 -> 2
                else -> 1
            }
        }.shuffled()
    }
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        for (i in 0 until total) {
            val drawn = i < correct
            val c = when {
                !drawn -> Palette.FillStrong
                rarities.getOrElse(i) { 1 } >= 3 -> Palette.Orange
                rarities.getOrElse(i) { 1 } == 2 -> Palette.Blue
                else -> Palette.Green
            }
            Box(Modifier.width(16.dp).height(24.dp).background(c, RoundedCornerShape(4.dp)))
        }
    }
}

/** A pet that comes out of its egg and grows with every right answer. */
@Composable
private fun PetHud(correct: Int, total: Int) {
    val stage = when {
        correct <= 0 -> 0
        correct <= 2 -> 1
        correct <= 5 -> 2
        correct <= 8 -> 3
        else -> 4
    }
    val body = when (stage) {
        0 -> Palette.FillStrong
        1 -> Palette.Blue
        2 -> Palette.Green
        3 -> Palette.Orange
        else -> Palette.Focus
    }
    val progress = (correct.toFloat() / total.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Canvas(Modifier.size(40.dp)) {
            val r = size.minDimension * when (stage) {
                0 -> 0.26f
                1 -> 0.30f
                2 -> 0.35f
                3 -> 0.39f
                else -> 0.43f
            }
            val c = Offset(size.width / 2f, size.height * 0.58f)
            drawCircle(body, radius = r, center = c)
            if (stage >= 1) {
                drawCircle(Color.White, r * 0.16f, Offset(c.x - r * 0.35f, c.y - r * 0.12f))
                drawCircle(Color.White, r * 0.16f, Offset(c.x + r * 0.35f, c.y - r * 0.12f))
                drawCircle(Palette.Background, r * 0.07f, Offset(c.x - r * 0.35f, c.y - r * 0.12f))
                drawCircle(Palette.Background, r * 0.07f, Offset(c.x + r * 0.35f, c.y - r * 0.12f))
            }
            if (stage >= 2) {
                drawArc(
                    color = Palette.Background,
                    startAngle = 20f,
                    sweepAngle = 140f,
                    useCenter = false,
                    topLeft = Offset(c.x - r * 0.4f, c.y - r * 0.05f),
                    size = Size(r * 0.8f, r * 0.6f),
                    style = Stroke(width = r * 0.1f),
                )
            }
            if (stage >= 4) {
                drawCircle(Palette.Orange, r * 0.22f, Offset(c.x, c.y - r * 1.2f))
            }
        }
        Box(Modifier.width(160.dp).height(8.dp).background(Palette.FillStrong, RoundedCornerShape(50))) {
            Box(
                Modifier.width((160f * progress).dp).height(8.dp)
                    .background(Palette.Green, RoundedCornerShape(50)),
            )
        }
    }
}