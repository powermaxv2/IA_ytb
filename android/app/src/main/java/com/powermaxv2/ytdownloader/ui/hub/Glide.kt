package com.powermaxv2.ytdownloader.ui.hub

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import com.powermaxv2.ytdownloader.ui.LocalEntranceSkipped

/** A tool that appears this long after the file came or went is only being scrolled in: it does not glide. */
internal const val GLIDE_START_MS = 400L

/**
 * Where every tool of the home screen stands, so that a tool shown before and after a file is imported (or removed)
 * glides from its old place to the new one, while the others fade away or come in.
 */
internal class Glide {
    private class Place(var at: Offset, val owner: Any)

    private val now = HashMap<String, Place>()
    private var from: Map<String, Offset> = emptyMap()

    fun freeze() {
        from = now.mapValues { it.value.at }
    }

    fun forget() {
        from = emptyMap()
    }

    fun origin(id: String): Offset? = from[id]

    fun moved(id: String, owner: Any, at: Offset) {
        now[id] = Place(at, owner)
    }

    /** The card that leaves must not erase the place of the one that replaced it. */
    fun left(id: String, owner: Any) {
        if (now[id]?.owner === owner) now.remove(id)
    }
}

/** Holds the card of the tool [id]: it glides in from its previous place when it had one, else plays its own entrance. */
@Composable
internal fun GlideBox(id: String, glide: Glide, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val origin = remember { glide.origin(id) }
    val owner = remember { Any() }
    DisposableEffect(owner) { onDispose { glide.left(id, owner) } }
    if (origin == null) {
        Box(modifier.onGloballyPositioned { glide.moved(id, owner, it.positionInRoot()) }, propagateMinConstraints = true) { content() }
        return
    }
    val progress = remember { Animatable(0f) }
    var delta by remember { mutableStateOf<Offset?>(null) }
    LaunchedEffect(Unit) { progress.animateTo(1f, spring(dampingRatio = 0.78f, stiffness = 190f)) }
    Box(
        modifier
            .onGloballyPositioned {
                val at = it.positionInRoot()
                if (delta == null) delta = origin - at
                glide.moved(id, owner, at)
            }
            .graphicsLayer {
                val left = 1f - progress.value
                translationX = (delta?.x ?: 0f) * left
                translationY = (delta?.y ?: 0f) * left
            },
        propagateMinConstraints = true,
    ) {
        CompositionLocalProvider(LocalEntranceSkipped provides { true }, content = content)
    }
}
