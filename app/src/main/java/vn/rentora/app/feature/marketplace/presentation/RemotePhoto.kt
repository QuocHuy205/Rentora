package vn.rentora.app.feature.marketplace.presentation

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import vn.rentora.app.R
import vn.rentora.app.feature.account.validDimensions
import vn.rentora.app.feature.marketplace.domain.Catalog
import vn.rentora.app.feature.marketplace.domain.ListingFilters

internal val LocalCatalog = compositionLocalOf<Catalog?> { null }
internal val LocalPhotoReader = compositionLocalOf<(suspend (String) -> ByteArray?)?> { null }

@Composable
internal fun marketLocation(filters: ListingFilters): String {
    val areas = LocalCatalog.current?.areas ?: return stringResource(R.string.market_hanoi)
    return areas[filters.areaCode] ?: stringResource(R.string.market_all_districts)
}

@Composable
internal fun RemotePhoto(asset: String, title: String?, modifier: Modifier) {
    val reader = LocalPhotoReader.current
    val image by produceState<ImageBitmap?>(null, reader, asset) {
        value = null
        val bytes = reader?.invoke(asset) ?: return@produceState
        value = withContext(Dispatchers.Default) {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            if (!validDimensions(options.outWidth, options.outHeight)) return@withContext null
            options.inSampleSize = 1
            while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 1024) options.inSampleSize *= 2
            options.inJustDecodeBounds = false
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
        }
    }
    image?.let { Image(it, title, modifier, contentScale = ContentScale.Crop) }
        ?: Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant))
}
