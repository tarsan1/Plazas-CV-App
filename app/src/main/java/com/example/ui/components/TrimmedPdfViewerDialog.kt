package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.NavigateBefore
import androidx.compose.material.icons.automirrored.outlined.NavigateNext
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

sealed interface TrimmedPdfViewerState {
    data object Hidden : TrimmedPdfViewerState
    data class Preparing(val titulo: String) : TrimmedPdfViewerState
    data class Ready(
        val file: File,
        val titulo: String,
        val savedPageCount: Int,
        val totalSourcePages: Int,
        val fromCache: Boolean
    ) : TrimmedPdfViewerState
}

@Composable
fun TrimmedPdfViewerDialog(
    state: TrimmedPdfViewerState,
    onDismiss: () -> Unit,
    onSharePdf: (File, String) -> Unit,
    onOpenExternal: (File) -> Unit
) {
    if (state is TrimmedPdfViewerState.Hidden) return

    BackHandler(onBack = onDismiss)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = false
        )
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding(),
            color = MaterialTheme.colorScheme.background
        ) {
            when (state) {
                is TrimmedPdfViewerState.Hidden -> Unit
                is TrimmedPdfViewerState.Preparing -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(44.dp))
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = "Recortando PDF oficial…",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = state.titulo,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Se guardarán únicamente las hojas de las 4 especialidades (120, 121, 128 y 153). El PDF completo se elimina al instante.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                        OutlinedButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("pdf_viewer_cancel_button")
                        ) {
                            Text("Cancelar")
                        }
                    }
                }
                is TrimmedPdfViewerState.Ready -> {
                    ReadyPdfViewerContent(
                        state = state,
                        onDismiss = onDismiss,
                        onSharePdf = { onSharePdf(state.file, state.titulo) },
                        onOpenExternal = { onOpenExternal(state.file) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ReadyPdfViewerContent(
    state: TrimmedPdfViewerState.Ready,
    onDismiss: () -> Unit,
    onSharePdf: () -> Unit,
    onOpenExternal: () -> Unit
) {
    var pageIndex by remember(state.file.absolutePath) { mutableIntStateOf(0) }
    var totalPages by remember(state.file.absolutePath) { mutableIntStateOf(state.savedPageCount.coerceAtLeast(1)) }
    var currentBitmap by remember(state.file.absolutePath) { mutableStateOf<Bitmap?>(null) }
    var renderError by remember(state.file.absolutePath) { mutableStateOf<String?>(null) }
    var scale by remember(state.file.absolutePath, pageIndex) { mutableFloatStateOf(1f) }
    var offset by remember(state.file.absolutePath, pageIndex) { mutableStateOf(Offset.Zero) }

    val rendererHolder = remember(state.file.absolutePath) {
        try {
            val fd = ParcelFileDescriptor.open(state.file, ParcelFileDescriptor.MODE_READ_ONLY)
            val renderer = PdfRenderer(fd)
            fd to renderer
        } catch (e: Exception) {
            renderError = "No se pudo abrir el PDF recortado: ${e.message ?: "error"}"
            null
        }
    }

    DisposableEffect(rendererHolder) {
        if (rendererHolder != null) {
            totalPages = rendererHolder.second.pageCount.coerceAtLeast(1)
            if (pageIndex >= totalPages) pageIndex = 0
        }
        onDispose {
            runCatching { rendererHolder?.second?.close() }
            runCatching { rendererHolder?.first?.close() }
            currentBitmap?.recycle()
        }
    }

    LaunchedEffect(rendererHolder, pageIndex) {
        val holder = rendererHolder ?: return@LaunchedEffect
        val bitmap = withContext(Dispatchers.IO) {
            runCatching {
                val idx = pageIndex.coerceIn(0, holder.second.pageCount - 1)
                holder.second.openPage(idx).use { page ->
                    val maxDim = 1800f
                    val baseW = page.width.coerceAtLeast(1).toFloat()
                    val baseH = page.height.coerceAtLeast(1).toFloat()
                    val ratio = minOf(maxDim / baseW, maxDim / baseH).coerceIn(1f, 3f)
                    val w = (baseW * ratio).toInt().coerceAtLeast(1)
                    val h = (baseH * ratio).toInt().coerceAtLeast(1)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(bmp)
                    canvas.drawColor(AndroidColor.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bmp
                }
            }.getOrNull()
        }
        if (bitmap == null) {
            renderError = "Error renderizando la hoja ${pageIndex + 1}."
        } else {
            val old = currentBitmap
            currentBitmap = bitmap
            if (old != null && old != bitmap && !old.isRecycled) {
                old.recycle()
            }
            renderError = null
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Header bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.PictureAsPdf,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = state.titulo,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = buildString {
                        append("Solo 4 especialidades (120, 121, 128, 153) · ")
                        append("$totalPages ${if (totalPages == 1) "hoja" else "hojas"}")
                        if (!state.fromCache && state.totalSourcePages > totalPages) {
                            append(" de ${state.totalSourcePages}")
                        }
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = onSharePdf,
                modifier = Modifier.testTag("pdf_viewer_share_button")
            ) {
                Icon(Icons.Outlined.Share, contentDescription = "Compartir PDF recortado")
            }
            IconButton(
                onClick = onOpenExternal,
                modifier = Modifier.testTag("pdf_viewer_external_button")
            ) {
                Icon(Icons.Outlined.OpenInNew, contentDescription = "Abrir con visor externo")
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("pdf_viewer_close_button")
            ) {
                Icon(Icons.Outlined.Close, contentDescription = "Cerrar visor PDF")
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // Canvas area with pinch-to-zoom & pan
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                .clipToBounds()
                .pointerInput(pageIndex) {
                    detectTapGestures(
                        onDoubleTap = {
                            if (scale > 1.05f) {
                                scale = 1f
                                offset = Offset.Zero
                            } else {
                                scale = 2.2f
                            }
                        }
                    )
                }
                .pointerInput(pageIndex) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val nextScale = (scale * zoom).coerceIn(1f, 4f)
                        scale = nextScale
                        offset = if (nextScale <= 1.02f) {
                            Offset.Zero
                        } else {
                            Offset(offset.x + pan.x, offset.y + pan.y)
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            when {
                renderError != null -> {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = renderError.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                        FilledTonalButton(
                            onClick = onOpenExternal,
                            modifier = Modifier.height(48.dp)
                        ) {
                            Text("Abrir con visor externo")
                        }
                    }
                }
                currentBitmap == null -> {
                    CircularProgressIndicator()
                }
                else -> {
                    Image(
                        bitmap = currentBitmap!!.asImageBitmap(),
                        contentDescription = "Hoja ${pageIndex + 1} de $totalPages del PDF recortado",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(8.dp)
                            .graphicsLayer(
                                scaleX = scale,
                                scaleY = scale,
                                translationX = offset.x,
                                translationY = offset.y
                            )
                    )
                }
            }
        }

        // Bottom page navigation bar
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            OutlinedButton(
                onClick = { if (pageIndex > 0) pageIndex-- },
                enabled = pageIndex > 0,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("pdf_viewer_prev_page")
            ) {
                Icon(Icons.AutoMirrored.Outlined.NavigateBefore, contentDescription = null)
                Spacer(modifier = Modifier.width(4.dp))
                Text("Anterior")
            }

            Surface(
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Hoja ${pageIndex + 1} de $totalPages",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        text = if (scale > 1.05f) "Zoom ${(scale * 100).toInt()}%" else "Doble toque para zoom",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF475569)
                    )
                }
            }

            OutlinedButton(
                onClick = { if (pageIndex + 1 < totalPages) pageIndex++ },
                enabled = pageIndex + 1 < totalPages,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("pdf_viewer_next_page")
            ) {
                Text("Siguiente")
                Spacer(modifier = Modifier.width(4.dp))
                Icon(Icons.AutoMirrored.Outlined.NavigateNext, contentDescription = null)
            }
        }
    }
}
