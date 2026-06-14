package org.twonote.icons

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.compose.setSingletonImageLoaderFactory
import coil3.svg.SvgDecoder
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.twonote.api.extensions.logE
import twonote.icons.generated.resources.Res


/**
 * Renders a bundled SVG icon asynchronously using Coil.
 *
 * Resolves the SVG at `files/<name>.svg` from the app's multiplatform resources and displays it
 * via [AsyncImage]. If the resource cannot be found, nothing is rendered and an error is logged.
 *
 * Example usage:
 * ```kotlin
 * // Small white settings icon
 * AppSvgIcon(
 *     name = "settings",
 *     size = IconSize.SMALL,
 *     tint = Color.White
 * )
 *
 * // Large icon with no tint, custom modifier
 * AppSvgIcon(
 *     name = "add",
 *     modifier = Modifier.padding(8.dp),
 *     size = IconSize.LARGE
 * )
 * ```
 *
 * @param name File name of the SVG (without extension) located under `composeResources/files/`.
 * @param modifier [Modifier] applied to the image in addition to the size derived from [size].
 * @param size Desired icon dimensions; defaults to [IconSize.MEDIUM] (40×40 dp).
 * @param tint Optional tint [Color] applied via [ColorFilter.tint]. Pass `null` to render the original colors.
 *
 * @see IconSize
 */
@OptIn(ExperimentalResourceApi::class)
@Composable
fun AppSvgIcon(
    name: String = "settings",
    modifier: Modifier = Modifier,
    size: IconSize = IconSize.MEDIUM,
    tint: Color? = null
) {
    // Decoder for Svg
    setSingletonImageLoaderFactory { context ->
        ImageLoader.Builder(context)
            .components { add(SvgDecoder.Factory()) }
            .build()
    }

    val fullPath = "files/$name.svg"
    var bytes by remember { mutableStateOf<ByteArray?>(null) }

    val kernel = org.twonote.api.LocalAppKernel.current
    LaunchedEffect(name) {
        try {
            bytes = Res.readBytes(fullPath)
        } catch (e: Exception) {
            kernel.logE("Error while loading icon: ${e.message}", e)
        }
    }

    if (bytes != null) {
        AsyncImage(
            model = bytes,
            contentDescription = null,
            modifier = modifier.size(size.value),
            colorFilter = tint?.let { ColorFilter.tint(it) }
        )
    }
}