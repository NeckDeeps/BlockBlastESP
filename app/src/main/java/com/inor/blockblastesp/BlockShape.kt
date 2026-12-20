package com.inor.blockblastesp

data class Cell(val r: Int, val c: Int)

class BlockShape(
    val id: Int,
    val name: String,
    val cells: List<Cell>
) {
    val height: Int = (cells.maxOfOrNull { it.r } ?: 0) + 1
    val width: Int = (cells.maxOfOrNull { it.c } ?: 0) + 1
    val cellCount: Int = cells.size
    val cellSet: Set<Cell> = cells.toSet()

    val matrix: Array<BooleanArray> = Array(height) { r ->
        BooleanArray(width) { c -> Cell(r, c) in cellSet }
    }

    val placementMasks: LongArray
    val placementRows: IntArray
    val placementCols: IntArray

    init {
        val validR = 8 - height + 1
        val validC = 8 - width + 1
        val total = validR * validC
        placementMasks = LongArray(total)
        placementRows = IntArray(total)
        placementCols = IntArray(total)
        var idx = 0
        for (r in 0 until validR) {
            for (c in 0 until validC) {
                var mask = 0L
                for (cell in cells) {
                    val bit = (r + cell.r) * 8 + (c + cell.c)
                    mask = mask or (1L shl bit)
                }
                placementMasks[idx] = mask
                placementRows[idx] = r
                placementCols[idx] = c
                idx++
            }
        }
    }
}

data class PlacedMove(
    val order: Int,
    val slotIndex: Int,
    val shape: BlockShape,
    val row: Int,
    val col: Int,
    val color: Int
)

data class SolverResult(
    val moves: List<PlacedMove>,
    val totalLinesCleared: Int,
    val score: Double
)
