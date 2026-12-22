package org.fossify.documents.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.net.Uri
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.infomaniak.lib.pdfview.PDFView
import com.infomaniak.lib.pdfview.link.DefaultLinkHandler
import com.infomaniak.lib.pdfview.model.LinkTapEvent
import com.infomaniak.lib.pdfview.scroll.DefaultScrollHandle
import com.infomaniak.lib.pdfview.util.FitPolicy
import org.fossify.commons.compose.theme.SimpleTheme
import org.fossify.documents.data.PdfTextMatch

@Composable
internal fun PdfPageView(
    uri: Uri,
    title: String,
    currentPage: Int,
    password: String?,
    nightMode: Boolean,
    showPageIndicator: Boolean,
    horizontalPaging: Boolean,
    search: PdfSearchState,
    onReady: (PDFView) -> Unit,
    onSelectionChange: (Boolean) -> Unit,
    onTap: () -> Unit,
    onPageChange: (Int, Int) -> Unit,
    onLoad: (Int) -> Unit,
    onError: (Throwable) -> Unit,
    modifier: Modifier = Modifier,
) {
    var view by remember { mutableStateOf<PDFView?>(null) }
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    var pageIndicator by remember { mutableStateOf<PdfPageIndicator?>(null) }
    val currentShowPageIndicator by rememberUpdatedState(showPageIndicator)
    val currentSelectedMatch by rememberUpdatedState(search.selectedMatch)
    val matchesByPage by rememberUpdatedState(remember(search.result) { search.result.matches.groupBy { it.page } })
    val backgroundColor = SimpleTheme.colorScheme.surfaceVariant.toArgb()
    val colors = SimpleTheme.colorScheme
    val searchColors = documentSearchColors(darkBackground = nightMode)
    val highlightColor = searchColors.accent
    val selectionColor = highlightColor.toArgb()
    val selectionHighlight = highlightColor.copy(alpha = 0.3f).toArgb()
    val matchColor by rememberUpdatedState(searchColors.match.toArgb())
    val currentMatchColor by rememberUpdatedState(searchColors.currentMatch.toArgb())
    LaunchedEffect(nightMode, colors, view) {
        view?.apply {
            setBackgroundColor(backgroundColor)
            pageIndicator?.updateColors(
                context.scrollHandleBackground(horizontalPaging, colors.primary.toArgb()),
                colors.onPrimary.toArgb(),
            )
            setNightMode(nightMode)
            setSelectionHandleColor(selectionColor)
            setSelectionHighlightColor(selectionHighlight)
            setSelectionPopupBackgroundColor(colors.surfaceContainerHigh.toArgb())
            setSelectionPopupTextColor(colors.onSurface.toArgb())
            invalidate()
        }
    }
    LaunchedEffect(showPageIndicator) {
        if (!showPageIndicator) pageIndicator?.hide()
    }
    LaunchedEffect(view) { view?.performPageSnap() }
    LaunchedEffect(search.selectedMatch, search.navigationRequest, view, viewSize) {
        search.selectedMatch?.let { view?.showSearchMatch(it) }
    }
    LaunchedEffect(search.result, search.index) { view?.invalidate() }
    AndroidView(
        factory = { context ->
            ResizablePdfView(context).apply {
                val matchPaint = Paint(Paint.ANTI_ALIAS_FLAG)
                var maxPageHeight = 0f
                addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                    maxPageHeight = maxHorizontalPageHeight()
                }
                setBackgroundColor(backgroundColor)
                useBestQuality(true)

                fromUri(uri)
                    .password(password)
                    .defaultPage(currentPage.coerceAtLeast(0))
                    .enableSwipe(true)
                    .enableDoubletap(true)
                    .enableTextSelection(true)
                    .selectionHandleColor(selectionColor)
                    .selectionHighlightColor(selectionHighlight)
                    .selectionPopupBackgroundColor(colors.surfaceContainerHigh.toArgb())
                    .selectionPopupTextColor(colors.onSurface.toArgb())
                    .nightMode(nightMode)
                    .selectionPopupText(context.getString(android.R.string.copy))
                    .onSelectionChange(onSelectionChange)
                    .onSelectionAction { text ->
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        @Suppress("UsePropertyAccessSyntax")
                        clipboard.setPrimaryClip(ClipData.newPlainText(title, text))
                        clearTextSelection()
                    }
                    .onDrawAll { canvas, width, height, page ->
                        val left = if (isSwipeVertical) (this.width * zoom - width) / 2f else 0f
                        val top = if (isSwipeVertical) 0f else (maxPageHeight * zoom - height) / 2f
                        matchesByPage[page].orEmpty().forEach { match ->
                            matchPaint.color = if (match === currentSelectedMatch) currentMatchColor else matchColor
                            match.bounds.forEach { rect ->
                                canvas.drawRect(
                                    left + rect.left * width, top + rect.top * height,
                                    left + rect.right * width, top + rect.bottom * height, matchPaint,
                                )
                            }
                        }
                    }
                    .linkHandler { handleReadingLink(it) }
                    .enableAnnotationRendering(true)
                    .enableAntialiasing(true)
                    .readingMode(horizontalPaging)
                    .scrollHandle(
                        PdfPageIndicator(context) { currentShowPageIndicator }.apply {
                            updateColors(
                                context.scrollHandleBackground(horizontalPaging, colors.primary.toArgb()),
                                colors.onPrimary.toArgb(),
                            )
                            pageIndicator = this
                        }
                    )
                    .onTap { onTap(); false }
                    .onPageChange(onPageChange)
                    .onLoad { count ->
                        if (horizontalPaging) resetZoom()
                        maxPageHeight = maxHorizontalPageHeight()
                        view = this
                        onReady(this)
                        onLoad(count)
                    }
                    .onError(onError)
                    .onPageError { _, error -> onError(error) }
                    .load()
            }
        },
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { viewSize = it },
        onRelease = { view -> view.recycle() },
    )
}

private fun PDFView.maxHorizontalPageHeight(): Float {
    if (isSwipeVertical) return 0f
    return (0 until pageCount).maxOfOrNull { getPageSize(it).height } ?: 0f
}

private class ResizablePdfView(context: Context) : PDFView(context, null) {
    private var lastSize = IntSize.Zero

    override fun zoomWithAnimation(centerX: Float, centerY: Float, scale: Float) {
        when {
            scale != maxZoom -> super.zoomWithAnimation(centerX, centerY, scale)
            zoom < PDF_DOUBLE_TAP_ZOOM -> super.zoomWithAnimation(centerX, centerY, PDF_DOUBLE_TAP_ZOOM)
            else -> resetZoomWithAnimation()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        // PDFView divides by its previous page size when restoring the scroll position.
        if (w == 0 || h == 0) {
            stopFling()
            return
        }
        super.onSizeChanged(w, h, lastSize.width, lastSize.height)
        lastSize = IntSize(w, h)
    }
}

private class PdfPageIndicator(
    context: Context,
    private val shouldShow: () -> Boolean,
) : DefaultScrollHandle(context) {
    override fun show() {
        if (shouldShow()) super.show()
    }

    fun updateColors(background: Drawable?, textColor: Int) {
        setPageHandleBackground(background)
        setTextColor(textColor)
        pageIndicator?.background = background
        pageIndicator?.setTextColor(textColor)
    }
}

private fun Context.scrollHandleBackground(horizontalPaging: Boolean, color: Int): Drawable? {
    val resource = if (horizontalPaging) {
        com.infomaniak.lib.pdfview.R.drawable.default_scroll_handle_bottom
    } else {
        com.infomaniak.lib.pdfview.R.drawable.default_scroll_handle_right
    }
    return ContextCompat.getDrawable(this, resource)?.mutate()?.apply { setTint(color) }
}

private fun PDFView.Configurator.readingMode(horizontalPaging: Boolean): PDFView.Configurator {
    return swipeHorizontal(horizontalPaging)
        .pageFitPolicy(if (horizontalPaging) FitPolicy.BOTH else FitPolicy.WIDTH)
        .fitEachPage(false)
        .autoSpacing(horizontalPaging)
        .pageSnap(horizontalPaging)
        .pageFling(horizontalPaging)
        .pageSeparatorSpacing(PDF_PAGE_SPACING_DP)
        .zoom(if (horizontalPaging) 1f else PDFView.DEFAULT_MIN_SCALE, PDF_MID_ZOOM, PDF_MAX_ZOOM)
}

private const val PDF_MID_ZOOM = 1.75f
private const val PDF_DOUBLE_TAP_ZOOM = 5f
private const val PDF_MAX_ZOOM = 100f
private const val PDF_PAGE_SPACING_DP = 8

private fun PDFView.showSearchMatch(match: PdfTextMatch) {
    if (width == 0 || height == 0) return
    stopFling()
    jumpTo(match.page)
    val bounds = match.bounds.firstOrNull() ?: return
    if (!isSwipeVertical && zoom == minZoom) {
        performPageSnap()
        return
    }
    val size = getPageSize(match.page)
    val matchX: Float
    val matchY: Float
    if (isSwipeVertical) {
        val pageTop = (0 until match.page).sumOf { getPageSize(it).height.toDouble() + pageSeparatorSpacing }.toFloat()
        matchY = (startSpacing + pageTop + bounds.centerY() * size.height) * zoom
        matchX = ((width - size.width) / 2f + bounds.centerX() * size.width) * zoom
    } else {
        matchX = (horizontalPageLeft(match.page) + bounds.centerX() * size.width) * zoom
        matchY = ((maxHorizontalPageHeight() - size.height) / 2f + bounds.centerY() * size.height) * zoom
    }
    moveTo(width / 2f - matchX, height / 2f - matchY)
    loadPages()
}

internal fun PDFView.goToPage(page: Int, withAnimation: Boolean = false) {
    stopFling()
    jumpTo(page, withAnimation && isSwipeVertical)
    if (!isSwipeVertical) performPageSnap()
}

private fun PDFView.horizontalPageLeft(page: Int): Float =
    page * (width + pageSeparatorSpacing) + (width - getPageSize(page).width) / 2f

internal fun PDFView.turnPage(page: Int) {
    if (width == 0 || height == 0 || page == currentPage) return
    if (isSwipeVertical || zoom <= minZoom) {
        goToPage(page, withAnimation = true)
        return
    }

    val previousSize = getPageSize(currentPage)
    val nextSize = getPageSize(page)
    val centerX = (width / 2f - currentXOffset) / zoom - horizontalPageLeft(currentPage)
    val nextX = pageCenter(centerX / previousSize.width, nextSize.width, width / zoom)
    val x = width / 2f - (horizontalPageLeft(page) + nextX) * zoom
    val y = if (previousSize.height == nextSize.height) {
        currentYOffset
    } else {
        val maxHeight = maxHorizontalPageHeight()
        val centerY = (height / 2f - currentYOffset) / zoom - (maxHeight - previousSize.height) / 2f
        val nextY = pageCenter(centerY / previousSize.height, nextSize.height, height / zoom)
        height / 2f - ((maxHeight - nextSize.height) / 2f + nextY) * zoom
    }
    stopFling()
    jumpTo(page)
    moveTo(x, y)
    loadPages()
}

private fun pageCenter(fraction: Float, pageSize: Float, viewportSize: Float): Float {
    val inset = viewportSize.coerceAtMost(pageSize) / 2f
    return (fraction * pageSize).coerceIn(inset, pageSize - inset)
}

private fun PDFView.handleReadingLink(event: LinkTapEvent) {
    DefaultLinkHandler(this).handleLinkEvent(event)
    if (!isSwipeVertical && event.link.uri.isNullOrEmpty() && event.link.destPageIdx != null) {
        performPageSnap()
    }
}
