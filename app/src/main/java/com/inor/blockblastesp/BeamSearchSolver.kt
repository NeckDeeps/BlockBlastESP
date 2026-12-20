package com.inor.blockblastesp

import kotlin.math.max

object BeamSearchSolver {

    private val ROW_MASKS = LongArray(8) { r -> 0xFFL shl (r * 8) }
    private val COL_MASKS = LongArray(8) { c ->
        var m = 0L
        for (r in 0 until 8) m = m or (1L shl (r * 8 + c))
        m
    }

    private class State(
        val board: Long,
        val moves: List<PlacedMove>,
        val linesCleared: Int,
        val comboSteps: Int,
        val score: Double
    )

    fun solve(initialBoard: Long, slotShapes: List<BlockShape?>): SolverResult? {
        val active = slotShapes.mapIndexedNotNull { idx, shape ->
            if (shape != null) idx to shape else null
        }
        if (active.isEmpty()) return null

        val perms = permutations(active)
        var best: State? = null

        for (perm in perms) {
            var beam = listOf(State(initialBoard, emptyList(), 0, 0, 0.0))

            for ((stepIdx, pair) in perm.withIndex()) {
                val (slotIdx, shape) = pair
                val color = CalibrationStore.PIECE_COLORS[stepIdx % CalibrationStore.PIECE_COLORS.size]
                val nextMap = HashMap<Long, State>(256)

                for (st in beam) {
                    val masks = shape.placementMasks
                    val rows = shape.placementRows
                    val cols = shape.placementCols
                    for (i in masks.indices) {
                        val pm = masks[i]
                        if ((st.board and pm) != 0L) continue

                        val afterPlace = st.board or pm
                        val clearedInfo = clearLines(afterPlace)
                        val newBoard = clearedInfo.board
                        val clearedNow = clearedInfo.count
                        val totalCleared = st.linesCleared + clearedNow
                        val newCombo = if (clearedNow > 0) st.comboSteps + 1 else 0

                        val move = PlacedMove(
                            order = stepIdx + 1,
                            slotIndex = slotIdx,
                            shape = shape,
                            row = rows[i],
                            col = cols[i],
                            color = color
                        )

                        val hScore = evaluateBoard(
                            board = newBoard,
                            clearedNow = clearedNow,
                            totalCleared = totalCleared,
                            comboSteps = newCombo,
                            isFinalStep = stepIdx == perm.lastIndex
                        )

                        val existing = nextMap[newBoard]
                        if (existing == null || hScore > existing.score) {
                            nextMap[newBoard] = State(
                                board = newBoard,
                                moves = st.moves + move,
                                linesCleared = totalCleared,
                                comboSteps = newCombo,
                                score = hScore
                            )
                        }
                    }
                }

                if (nextMap.isEmpty()) {
                    beam = emptyList()
                    break
                }

                val beamWidth = when (stepIdx) {
                    0 -> 90
                    1 -> 65
                    else -> 12
                }
                val sorted = nextMap.values.sortedByDescending { it.score }
                beam = if (sorted.size > beamWidth) sorted.subList(0, beamWidth) else sorted
            }

            val candidate = beam.firstOrNull()
            if (candidate != null && (best == null || candidate.score > best.score)) {
                best = candidate
            }
        }

        return best?.let { SolverResult(it.moves, it.linesCleared, it.score) }
    }

    private data class ClearResult(val board: Long, val count: Int)

    private fun clearLines(board: Long): ClearResult {
        var clearMask = 0L
        var count = 0
        for (r in 0 until 8) {
            val rm = ROW_MASKS[r]
            if ((board and rm) == rm) {
                clearMask = clearMask or rm
                count++
            }
        }
        for (c in 0 until 8) {
            val cm = COL_MASKS[c]
            if ((board and cm) == cm) {
                clearMask = clearMask or cm
                count++
            }
        }
        return ClearResult(board and clearMask.inv(), count)
    }

    private fun evaluateBoard(
        board: Long,
        clearedNow: Int,
        totalCleared: Int,
        comboSteps: Int,
        isFinalStep: Boolean
    ): Double {
        val occupied = java.lang.Long.bitCount(board)
        val empty = 64 - occupied

        var transitions = 0
        var isolatedHoles = 0
        var edgeSupport = 0
        var maxEmptyRun = 0
        var hasFiveLineSpace = false

        for (r in 0 until 8) {
            var run = 0
            for (c in 0 until 8) {
                val cur = isOcc(board, r, c)
                if (c < 7) {
                    val right = isOcc(board, r, c + 1)
                    if (cur != right) transitions++
                }
                if (r < 7) {
                    val down = isOcc(board, r + 1, c)
                    if (cur != down) transitions++
                }
                if (!cur) {
                    run++
                    if (run > maxEmptyRun) maxEmptyRun = run
                    if (run >= 5) hasFiveLineSpace = true
                    val upB = r == 0 || isOcc(board, r - 1, c)
                    val dnB = r == 7 || isOcc(board, r + 1, c)
                    val ltB = c == 0 || isOcc(board, r, c - 1)
                    val rtB = c == 7 || isOcc(board, r, c + 1)
                    if (upB && dnB && ltB && rtB) isolatedHoles++
                } else {
                    run = 0
                    if (r == 0 || r == 7 || c == 0 || c == 7) edgeSupport++
                }
            }
        }

        // Cek juga ruang vertikal 5 petak
        if (!hasFiveLineSpace) {
            for (c in 0 until 8) {
                var run = 0
                for (r in 0 until 8) {
                    if (!isOcc(board, r, c)) {
                        run++
                        if (run >= 5) {
                            hasFiveLineSpace = true
                            break
                        }
                    } else {
                        run = 0
                    }
                }
                if (hasFiveLineSpace) break
            }
        }

        var threeByThreeFit = 0
        var twoByTwoFit = 0
        for (r in 0..6) {
            for (c in 0..6) {
                if (isRectEmpty(board, r, c, 2, 2)) twoByTwoFit++
                if (r <= 5 && c <= 5 && isRectEmpty(board, r, c, 3, 3)) threeByThreeFit++
            }
        }

        var almostFull = 0
        for (r in 0 until 8) {
            val cnt = java.lang.Long.bitCount(board and ROW_MASKS[r])
            if (cnt == 7) almostFull++
        }
        for (c in 0 until 8) {
            val cnt = java.lang.Long.bitCount(board and COL_MASKS[c])
            if (cnt == 7) almostFull++
        }

        val clearBonus = when {
            clearedNow >= 3 -> clearedNow * 55.0
            clearedNow == 2 -> 68.0
            clearedNow == 1 -> 26.0
            else -> 0.0
        }

        val comboBonus = if (comboSteps >= 2) comboSteps * 18.0 else 0.0

        var score = empty * 2.2 +
            clearBonus +
            comboBonus +
            totalCleared * 12.0 +
            maxEmptyRun * 1.5 +
            twoByTwoFit * 1.0 +
            threeByThreeFit * (if (isFinalStep) 5.5 else 3.0) +
            almostFull * 4.0 +
            edgeSupport * 0.3 -
            transitions * 1.85 -
            isolatedHoles * 20.0

        if (isFinalStep) {
            if (threeByThreeFit == 0) score -= max(18.0, occupied * 0.85)
            if (!hasFiveLineSpace) score -= 12.0
        }
        return score
    }

    private fun isOcc(board: Long, r: Int, c: Int): Boolean =
        ((board ushr (r * 8 + c)) and 1L) != 0L

    private fun isRectEmpty(board: Long, r0: Int, c0: Int, h: Int, w: Int): Boolean {
        for (r in r0 until r0 + h) {
            for (c in c0 until c0 + w) {
                if (isOcc(board, r, c)) return false
            }
        }
        return true
    }

    private fun <T> permutations(items: List<T>): List<List<T>> {
        if (items.size <= 1) return listOf(items)
        val result = mutableListOf<List<T>>()
        for (i in items.indices) {
            val current = items[i]
            val rest = items.toMutableList().apply { removeAt(i) }
            for (sub in permutations(rest)) {
                result.add(listOf(current) + sub)
            }
        }
        return result
    }
}
