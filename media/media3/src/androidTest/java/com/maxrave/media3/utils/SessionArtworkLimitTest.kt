/*
 * SimpMusic - https://github.com/maxrave-dev/SimpMusic
 * Copyright (C) 2023-present maxrave-dev and contributors
 *
 * Licensed under the GNU General Public License v3.0 with additional terms
 * under section 7 (see the LICENSE file). In short:
 * - Do not use this code in closed-source or non-GPL software. Any software
 *   that includes it and is distributed must be released, with its full
 *   source code, under the GPL v3.
 * - Keep this notice intact and show "Based on SimpMusic by maxrave-dev"
 *   in the app's About or Credits screen.
 * - Give modified versions a different name, application ID and icon, and do
 *   not use the SimpMusic name or logo.
 * - Do not use this code to train, fine-tune or evaluate AI models.
 *
 * Violations will be reported, including DMCA takedown notices to the
 * hosting service or app store.
 */

package com.maxrave.media3.utils

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Resources
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.net.Uri
import android.os.Build
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.MediaSession
import androidx.media3.session.SizeLimitedBitmapLoader
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** `config_maxBitmapSizePx` as the ROM patch ships it. */
private const val ROM_LIMIT_PX = 480

/** Any id no real resource uses, for the fake `config_maxBitmapSizePx`. */
private const val ROM_LIMIT_RES_ID = 0x01ffffff

/** The song covers the player loads are w544-h544. */
private const val COVER_PX = 544

/**
 * #2560: on a ROM whose `MediaSession` rescales artwork above `config_maxBitmapSizePx` and recycles the
 * bitmap it was given while doing so, the next metadata update for the same song crashed with
 * "cannot use a recycled source in createBitmap".
 */
@UnstableApi
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.S) // MediaMetadata.Builder.setBitmapDimensionLimit
class SessionArtworkLimitTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun patchedRomNeverRecyclesTheSessionArtwork() {
        val rom = PatchedRomContext(context)
        // The same wrapping MediaSession.Builder puts around the loader it is given.
        val sessionLoader =
            CacheBitmapLoader(
                SizeLimitedBitmapLoader(
                    sizeLimitedForSession(rom, FakeCoverLoader()),
                    MediaSession.getBitmapDimensionLimit(rom),
                    /* makeShared = */ true,
                ),
            )
        val cover = Uri.parse("https://lh3.googleusercontent.com/cover=w544-h544")

        // Media3 calls setMetadata more than once for one song, and its cache hands back the same bitmap.
        repeat(2) { setMetadataOnPatchedRom(sessionLoader.loadBitmap(cover).get()) }

        val artwork = sessionLoader.loadBitmap(cover).get()
        assertFalse(artwork.isRecycled)
        assertTrue(artwork.width <= ROM_LIMIT_PX && artwork.height <= ROM_LIMIT_PX)
    }

    /**
     * What `MediaSession.setMetadata` does on such a ROM: the framework builder rescales artwork above the
     * limit, then the patched `scaleBitmap` recycles the bitmap it was given.
     */
    private fun setMetadataOnPatchedRom(artwork: Bitmap) {
        val metadata =
            MediaMetadata
                .Builder()
                .putBitmap(MediaMetadata.METADATA_KEY_ART, artwork)
                .setBitmapDimensionLimit(ROM_LIMIT_PX)
                .build()
        if (metadata.getBitmap(MediaMetadata.METADATA_KEY_ART) !== artwork) artwork.recycle()
    }
}

/** The app's context, with resources that also carry the patched ROM's `config_maxBitmapSizePx`. */
private class PatchedRomContext(
    base: Context,
) : ContextWrapper(base) {
    @Suppress("DEPRECATION")
    private val romResources =
        object : Resources(base.assets, base.resources.displayMetrics, base.resources.configuration) {
            override fun getIdentifier(
                name: String,
                defType: String?,
                defPackage: String?,
            ): Int =
                if (name == "config_maxBitmapSizePx" && defType == "integer" && defPackage == "android") {
                    ROM_LIMIT_RES_ID
                } else {
                    super.getIdentifier(name, defType, defPackage)
                }

            override fun getInteger(id: Int): Int = if (id == ROM_LIMIT_RES_ID) ROM_LIMIT_PX else super.getInteger(id)
        }

    override fun getResources(): Resources = romResources
}

/** Hands out a fresh [COVER_PX] square bitmap on every load. */
@UnstableApi
private class FakeCoverLoader : BitmapLoader {
    override fun supportsMimeType(mimeType: String): Boolean = true

    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> = Futures.immediateFuture(cover())

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> = Futures.immediateFuture(cover())

    private fun cover(): Bitmap = Bitmap.createBitmap(COVER_PX, COVER_PX, Bitmap.Config.ARGB_8888)
}