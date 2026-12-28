package com.hayeco.flipspaces.core.spatial

/**
 * How a window's card ([PanelCard]) writes its title and its detail line (Anton Kravchenko's video, 27 Dec 2026, 1.9.3 in
 * Russian: the Back question read "«Назад» может закрыть Huawei" with the tops of its letters gone). Both lines were
 * wrapped onto a second row their one row high textures had no room for. The title is now drawn smaller to keep one row,
 * and the detail gets two rows. The sizes are pixels in the renderer's label textures.
 */
object CardText {
    const val WIDTH = 1024
    const val ROW_H = 96

    /** The detail's texture, two rows high. */
    const val DETAIL_H = 152
    const val TEXT_PX = 58f

    /** The label texture's margin each side, a share of the text size. */
    const val MARGIN = 0.8f

    /** The room a row of [px] text has. */
    fun room(px: Float = TEXT_PX): Float = WIDTH - 2 * px * MARGIN

    /** The detail's height on the window, a share of the window's, for one row [rowH] high ([PanelCard.detailH]). */
    fun detailHeight(rowH: Float): Float = rowH * DETAIL_H / ROW_H

    /** The detail on one or two rows, none wider than [room]. */
    fun detail(text: String, measure: (String, Float) -> Float): TextFit.Lines = TextFit.lines(text, TEXT_PX, room(), measure)
}
