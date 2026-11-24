package com.monicapass.kmp.ui.secondary

/** Tables spend the budget per cell; one large table must not bypass staged layout. */
internal fun desktopMarkdownRenderUnits(blocks: List<MarkdownBlock>): Int = blocks.sumOf { block ->
    if (block is MarkdownBlock.Table) (block.rows.size.toLong() + 1) * block.header.size.coerceAtLeast(1) else 1L
}.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

internal fun desktopMarkdownFrame(blocks: List<MarkdownBlock>, budget: Int): List<MarkdownBlock> {
    var remaining = budget.coerceAtLeast(0)
    return buildList {
        for (block in blocks) {
            if (remaining <= 0) break
            if (block is MarkdownBlock.Table) {
                val columns = block.header.size.coerceAtLeast(1)
                val availableRows = remaining / columns
                if (availableRows == 0) break
                val rows = (availableRows - 1).coerceAtMost(block.rows.size)
                add(if (rows == block.rows.size) block else block.copy(rows = block.rows.take(rows)))
                remaining -= (rows + 1) * columns
                if (rows < block.rows.size) break
            } else { add(block); remaining-- }
        }
    }
}
