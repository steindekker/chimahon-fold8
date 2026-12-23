package eu.kanade.tachiyomi.ui.reader.viewer.pager

import androidx.annotation.ColorInt
import eu.kanade.tachiyomi.ui.reader.ReaderActivity

/**
 * Implementation of a left to right PagerViewer.
 */
class L2RPagerViewer(
    activity: ReaderActivity,
    // KMK -->
    @ColorInt seedColor: Int? = null,
    // KMK <--
) : PagerViewer(activity, seedColor) {
    /**
     * Creates a new left to right pager.
     */
    override fun createPager(): Pager {
        return Pager(activity)
    }
}

/**
 * Implementation of a right to left PagerViewer.
 */
class R2LPagerViewer(
    activity: ReaderActivity,
    // KMK -->
    @ColorInt seedColor: Int? = null,
    // KMK <--
) : PagerViewer(activity, seedColor) {
    /**
     * Creates a new right to left pager.
     */
    override fun createPager(): Pager {
        return Pager(activity)
    }

    /**
     * Moves to the next page. On a R2L pager the next page is the one at the left.
     */
    override fun moveToNext() {
        if (tryAdvancePanelForward()) return
        moveLeft()
    }

    /**
     * Moves to the previous page. On a R2L pager the previous page is the one at the right.
     */
    override fun moveToPrevious() {
        if (tryAdvancePanelBackward()) return
        moveRight()
    }
}

/**
 * Implementation of a vertical (top to bottom) PagerViewer with manga right-to-left conventions
 * for double-page spreads and left/right navigation.
 */
class VerticalPagerViewer(
    activity: ReaderActivity,
    // KMK -->
    @ColorInt seedColor: Int? = null,
    // KMK <--
) : PagerViewer(activity, seedColor) {
    /**
     * Creates a new vertical pager.
     */
    override fun createPager(): Pager {
        return Pager(activity, isHorizontal = false)
    }

    override fun moveToNext() {
        if (tryAdvancePanelForward()) return
        stepToNextItem()
    }

    override fun moveToPrevious() {
        if (tryAdvancePanelBackward()) return
        stepToPreviousItem()
    }

    /** Manga RTL: left moves forward (or pans left while zoomed). */
    override fun moveLeft() {
        if (tryAdvancePanelForward()) return
        if (!tryPanLeft()) {
            stepToNextItem()
        }
    }

    /** Manga RTL: right moves backward (or pans right while zoomed). */
    override fun moveRight() {
        if (tryAdvancePanelBackward()) return
        if (!tryPanRight()) {
            stepToPreviousItem()
        }
    }
}
