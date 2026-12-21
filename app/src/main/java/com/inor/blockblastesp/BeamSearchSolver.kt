package com.inor.blockblastesp

import kotlin.math.max

object BeamSearchSolver {

    private val ROW_MASKS = LongArray(8) { r -> 0xFFL shl (r * 8) }
    private val COL_MASKS = LongArray(8) { c ->
        var m = 0L
        for (r in 0 until 8) m = m or (1L shl (r * 8 + c))
        m
    }

    private val EDGE_MASK: Long = ROW_MASKS[0] or ROW_MASKS[7] or COL_MASKS[0] or COL_MASKS[7]

    private fun rectMask(r0: Int, c0: Int, h: Int, w: Int): Long {
        var m = 0L
        for (r in r0 until r0 + h) for (c in c0 until c0 + w) m = m or (1L shl (r * 8 + c))
        return m
    }

    private val RECT2: LongArray = LongArray(49) { i -> rectMask(i / 7, i % 7, 2, 2) }
    private val RECT3: LongArray = LongArray(36) { i -> rectMask(i / 6, i % 6, 3, 3) }

    // Semua jalur 5 petak lurus (horizontal & vertikal)
    private val RUN5: LongArray = run {
        val list = ArrayList<Long>()
        for (r in 0 until 8) for (c in 0..3) list.add(rectMask(r, c, 1, 5))
        for (c in 0 until 8) for (r in 0..3) list.add(rectMask(r, c, 5, 1))
        list.toLongArray()
    }

    private const val BEAM_FIRST = 120
    private const val BEAM_MID = 150
    private const val BEAM_LAST = 40
    private const val PIECE_BONUS = 100_000.0

    private const val NOT_LAST_COL = 0x7F7F7F7F7F7F7F7FL
    private const val NOT_LAST_ROW = 0x00FFFFFFFFFFFFFFL

    private class State(
        val board: Long,
        val moves: List<PlacedMove>,
        val linesCleared: Int,
        val comboSteps: Int,
        val bonus: Double,   // akumulasi bonus line clear + combo
        val score: Double    // untuk ranking di beam
    )

    private data class ClearResult(val board: Long, val count: Int)

    fun solve(initialBoard: Long, slotShapes: List<BlockShape?>): SolverResult? {
        val active = slotShapes.mapIndexedNotNull { idx, shape ->
            if (shape != null) idx to shape else null
        }
        if (active.isEmpty()) return null

        val finals = HashMap<Long, Pair<State, Double>>()

        for (perm in permutations(active)) {
            var beam = listOf(State(initialBoard, emptyList(), 0, 0, 0.0, 0.0))

            for ((stepIdx, pair) in perm.withIndex()) {
                val (slotIdx, shape) = pair
                val isLast = stepIdx == perm.lastIndex
                val nextMap = HashMap<Long, State>(512)

                for (st in beam) {
                    val masks = shape.placementMasks
                    val rows = shape.placementRows
                    val cols = shape.placementCols
                    val order = st.moves.size + 1
                    val color = CalibrationStore.PIECE_COLORS[(order - 1) % CalibrationStore.PIECE_COLORS.size]

                    for (i in masks.indices) {
                        val pm = masks[i]
                        if ((st.board and pm) != 0L) continue

                        val cleared = clearLines(st.board or pm)
                        val newBoard = cleared.board
                        val newCombo = if (cleared.count > 0) st.comboSteps + 1 else 0
                        val newBonus = st.bonus + clearBonus(cleared.count) + comboBonus(newCombo)
                        val total = st.linesCleared + cleared.count
                        val score = newBonus + evaluateBoard(newBoard, total, isLast)

                        val existing = nextMap[newBoard]
                        if (existing == null || score > existing.score) {
                            val move = PlacedMove(
                                order = order,
                                slotIndex = slotIdx,
                                shape = shape,
                                row = rows[i],
                                col = cols[i],
                                color = color
                            )
                            nextMap[newBoard] = State(
                                board = newBoard,
                                moves = st.moves + move,
                                linesCleared = total,
                                comboSteps = newCombo,
                                bonus = newBonus,
                                score = score
                            )
                        }
                    }
                }

                // Balok ini tidak muat di mana pun -> lewati, coba balok berikutnya
                if (nextMap.isEmpty()) continue

                val width = when {
                    isLast -> BEAM_LAST
                    stepIdx == 0 -> BEAM_FIRST
                    else -> BEAM_MID
                }
                beam = nextMap.values
                    .sortedWith(compareByDescending<State> { it.score }.thenBy { it.board })
                    .take(width)
            }

            for (st in beam) {
                // Penilaian akhir: lebih banyak balok yang terpasang selalu menang
                val fin = st.moves.size * PIECE_BONUS + st.bonus +
                    evaluateBoard(st.board, st.linesCleared, true)
                val old = finals[st.board]
                if (old == null || fin > old.second) finals[st.board] = st to fin
            }
        }

        if (finals.isEmpty()) return null
        val maxMoves = finals.values.maxOf { it.first.moves.size }
        if (maxMoves == 0) return null

        // Lookahead: dari kandidat terbaik, uji seberapa sering papan masih bisa
        // menampung 3 balok acak berikutnya. Ini yang mencegah "salah langkah sendiri".
        val top = finals.values
            .filter { it.first.moves.size == maxMoves }
            .sortedWith(compareByDescending<Pair<State, Double>> { it.second }.thenBy { it.first.board })
            .take(TOP_ROLLOUT)

        var best: State? = null
        var bestTotal = -Double.MAX_VALUE
        for ((st, fin) in top) {
            val total = fin + rolloutRate(st.board) * ROLLOUT_WEIGHT
            if (total > bestTotal) {
                bestTotal = total
                best = st
            }
        }
        val b = best ?: return null
        return SolverResult(b.moves, b.linesCleared, bestTotal)
    }

    /** Terapkan satu langkah ke papan (termasuk hapus baris). Null jika tidak valid. */
    fun applyMove(board: Long, move: PlacedMove): Long? {
        var mask = 0L
        for (cell in move.shape.cells) {
            val r = move.row + cell.r
            val c = move.col + cell.c
            if (r !in 0..7 || c !in 0..7) return null
            mask = mask or (1L shl (r * 8 + c))
        }
        if ((board and mask) != 0L) return null
        return clearLines(board or mask).board
    }

    // ---------------- Lookahead ----------------
    private const val TOP_ROLLOUT = 8
    private const val ROLLOUT_WEIGHT = 500.0
    private const val ROLLOUT_BRANCH = 6

    private val SAMPLE_TRIPLES: List<List<BlockShape>> by lazy {
        val rnd = java.util.Random(20240611L)
        List(24) { List(3) { ShapeCatalog.ALL[rnd.nextInt(ShapeCatalog.ALL.size)] } }
    }

    /** Porsi tray acak (0..1) yang masih bisa dipasang seluruhnya dari papan ini. */
    private fun rolloutRate(board: Long): Double {
        var ok = 0
        for (t in SAMPLE_TRIPLES) if (canPlaceAll(board, t)) ok++
        return ok.toDouble() / SAMPLE_TRIPLES.size
    }

    private fun canPlaceAll(board: Long, remaining: List<BlockShape>): Boolean {
        if (remaining.isEmpty()) return true
        for (i in remaining.indices) {
            val shape = remaining[i]
            var dup = false
            for (j in 0 until i) if (remaining[j] === shape) { dup = true; break }
            if (dup) continue
            val rest = remaining.filterIndexed { j, _ -> j != i }

            // Kumpulkan penempatan, urutkan dengan skor murah, coba yang terbaik saja
            val boards = ArrayList<Long>()
            val scores = ArrayList<Double>()
            val seen = HashSet<Long>()
            for (m in shape.placementMasks) {
                if ((board and m) != 0L) continue
                val nb = clearLines(board or m).board
                if (!seen.add(nb)) continue
                val trans =
                    java.lang.Long.bitCount((nb xor (nb ushr 1)) and NOT_LAST_COL) +
                        java.lang.Long.bitCount((nb xor (nb ushr 8)) and NOT_LAST_ROW)
                boards.add(nb)
                scores.add((64 - java.lang.Long.bitCount(nb)) * 2.0 - trans)
            }
            val order = boards.indices.sortedByDescending { scores[it] }
            for (k in 0 until minOf(ROLLOUT_BRANCH, order.size)) {
                if (canPlaceAll(boards[order[k]], rest)) return true
            }
        }
        return false
    }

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

    private fun clearBonus(n: Int): Double = when {
        n <= 0 -> 0.0
        n == 1 -> 30.0
        n == 2 -> 85.0
        n == 3 -> 160.0
        else -> 160.0 + (n - 3) * 110.0
    }

    private fun comboBonus(combo: Int): Double = if (combo >= 2) combo * 22.0 else 0.0

    /**
     * Nilai posisi papan. Makin tinggi makin baik.
     * Pada langkah terakhir ditambah "survival": berapa banyak bentuk
     * di katalog yang masih bisa dipasang -> papan tetap "hidup".
     */
    private fun evaluateBoard(board: Long, totalCleared: Int, final: Boolean): Double {
        val occupied = java.lang.Long.bitCount(board)
        val empty = 64 - occupied

        val transitions =
            java.lang.Long.bitCount((board xor (board ushr 1)) and NOT_LAST_COL) +
                java.lang.Long.bitCount((board xor (board ushr 8)) and NOT_LAST_ROW)

        val edgeSupport = java.lang.Long.bitCount(board and EDGE_MASK)

        var twoByTwo = 0
        for (m in RECT2) if ((board and m) == 0L) twoByTwo++
        var threeByThree = 0
        for (m in RECT3) if ((board and m) == 0L) threeByThree++
        var fiveRuns = 0
        for (m in RUN5) if ((board and m) == 0L) fiveRuns++

        var almostFull = 0.0
        for (r in 0 until 8) {
            val cnt = java.lang.Long.bitCount(board and ROW_MASKS[r])
            if (cnt == 7) almostFull += 5.0 else if (cnt == 6) almostFull += 1.5
        }
        for (c in 0 until 8) {
            val cnt = java.lang.Long.bitCount(board and COL_MASKS[c])
            if (cnt == 7) almostFull += 5.0 else if (cnt == 6) almostFull += 1.5
        }

        var score = empty * 1.6 +
            totalCleared * 8.0 +
            almostFull +
            edgeSupport * 0.25 +
            twoByTwo * 0.8 +
            threeByThree * (if (final) 2.5 else 1.5) +
            minOf(fiveRuns, 8) * 1.2 -
            transitions * 1.7 -
            regionPenalty(board)

        if (final) {
            val surv = survival(board)
            score += surv * 3.0
            if (surv < 14.0) score -= (14.0 - surv) * 8.0
            if (empty < 14) score -= (14 - empty) * 3.0
        }
        return score
    }

    /** Penalti untuk area kosong kecil yang terpisah (sulit diisi balok apa pun). */
    private fun regionPenalty(board: Long): Double {
        var visited = board
        var penalty = 0.0
        val stack = IntArray(64)
        for (start in 0 until 64) {
            if (((visited ushr start) and 1L) != 0L) continue
            var size = 0
            var sp = 0
            stack[sp++] = start
            visited = visited or (1L shl start)
            while (sp > 0) {
                val cur = stack[--sp]
                size++
                val r = cur / 8
                val c = cur % 8
                if (r > 0) {
                    val n = cur - 8
                    if (((visited ushr n) and 1L) == 0L) { visited = visited or (1L shl n); stack[sp++] = n }
                }
                if (r < 7) {
                    val n = cur + 8
                    if (((visited ushr n) and 1L) == 0L) { visited = visited or (1L shl n); stack[sp++] = n }
                }
                if (c > 0) {
                    val n = cur - 1
                    if (((visited ushr n) and 1L) == 0L) { visited = visited or (1L shl n); stack[sp++] = n }
                }
                if (c < 7) {
                    val n = cur + 1
                    if (((visited ushr n) and 1L) == 0L) { visited = visited or (1L shl n); stack[sp++] = n }
                }
            }
            penalty += when (size) {
                1 -> 22.0
                2 -> 12.0
                3 -> 6.0
                4 -> 2.5
                else -> 0.0
            }
        }
        return penalty
    }

    /** Jumlah (berbobot) bentuk katalog yang masih bisa dipasang di papan ini. */
    private fun survival(board: Long): Double {
        var s = 0.0
        for (shape in ShapeCatalog.ALL) {
            val masks = shape.placementMasks
            var fits = false
            for (m in masks) {
                if ((board and m) == 0L) { fits = true; break }
            }
            if (fits) s += 0.6 + 0.2 * shape.cellCount
        }
        return s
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
