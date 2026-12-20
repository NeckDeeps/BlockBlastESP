package com.inor.blockblastesp

object ShapeCatalog {
    private fun s(id: Int, name: String, rows: List<String>): BlockShape {
        val cells = mutableListOf<Cell>()
        rows.forEachIndexed { r, line ->
            line.forEachIndexed { c, ch ->
                if (ch == '#') cells.add(Cell(r, c))
            }
        }
        return BlockShape(id, name, cells)
    }

    val ALL: List<BlockShape> = listOf(
        s(1, "1×1", listOf("#")),
        s(2, "1×2 H", listOf("##")),
        s(3, "2×1 V", listOf("#", "#")),
        s(4, "1×3 H", listOf("###")),
        s(5, "3×1 V", listOf("#", "#", "#")),
        s(6, "1×4 H", listOf("####")),
        s(7, "4×1 V", listOf("#", "#", "#", "#")),
        s(8, "1×5 H", listOf("#####")),
        s(9, "5×1 V", listOf("#", "#", "#", "#", "#")),

        s(10, "2×2", listOf("##", "##")),
        s(11, "3×3", listOf("###", "###", "###")),
        s(12, "2×3 H", listOf("###", "###")),
        s(13, "3×2 V", listOf("##", "##", "##")),

        s(14, "L-2 BL", listOf("#.", "##")),
        s(15, "L-2 BR", listOf(".#", "##")),
        s(16, "L-2 TL", listOf("##", "#.")),
        s(17, "L-2 TR", listOf("##", ".#")),

        s(18, "L-3 BL", listOf("#..", "#..", "###")),
        s(19, "L-3 BR", listOf("..#", "..#", "###")),
        s(20, "L-3 TL", listOf("###", "#..", "#..")),
        s(21, "L-3 TR", listOf("###", "..#", "..#")),

        s(22, "L-3×2 A", listOf("#.", "#.", "##")),
        s(23, "L-3×2 B", listOf(".#", ".#", "##")),
        s(24, "L-3×2 C", listOf("##", "#.", "#.")),
        s(25, "L-3×2 D", listOf("##", ".#", ".#")),
        s(26, "L-2×3 A", listOf("#..", "###")),
        s(27, "L-2×3 B", listOf("..#", "###")),
        s(28, "L-2×3 C", listOf("###", "#..")),
        s(29, "L-2×3 D", listOf("###", "..#")),

        s(30, "T Atas", listOf(".#.", "###")),
        s(31, "T Bawah", listOf("###", ".#.")),
        s(32, "T Kiri", listOf(".#", "##", ".#")),
        s(33, "T Kanan", listOf("#.", "##", "#.")),

        s(34, "S H", listOf(".##", "##.")),
        s(35, "Z H", listOf("##.", ".##")),
        s(36, "S V", listOf("#.", "##", ".#")),
        s(37, "Z V", listOf(".#", "##", "#.")),

        s(38, "Diag2 A", listOf("#.", ".#")),
        s(39, "Diag2 B", listOf(".#", "#.")),
        s(40, "Diag3 A", listOf("#..", ".#.", "..#")),
        s(41, "Diag3 B", listOf("..#", ".#.", "#.."))
    )

    private val byId = ALL.associateBy { it.id }

    fun findById(id: Int?): BlockShape? = if (id == null) null else byId[id]
}
