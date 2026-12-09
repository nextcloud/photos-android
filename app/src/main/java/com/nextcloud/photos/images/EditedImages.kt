/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.images

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil3.ImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Size
import coil3.toBitmap
import coil3.transform.Transformation
import com.nextcloud.android.common.ui.image.model.NextcloudPreviewRequest
import com.nextcloud.android.common.ui.image.model.PreviewSize
import com.nextcloud.photos.core.data.accounts.AccountRepository
import com.nextcloud.photos.core.data.editing.EditLibrary
import com.nextcloud.photos.core.domain.editing.EditRecipe
import com.nextcloud.photos.core.domain.editing.PhotoEdits
import com.nextcloud.photos.core.editing.RecipeRenderer
import com.nextcloud.photos.core.model.Account
import com.nextcloud.photos.feature.editor.EditorImages
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** The edits of the account shown, by file id (SPEC §7.16): the grid and the viewer draw these photos edited. */
@HiltViewModel
class PhotoEditsViewModel @Inject constructor(accounts: AccountRepository, edits: EditLibrary) : ViewModel() {
    @OptIn(ExperimentalCoroutinesApi::class)
    val recipes: StateFlow<Map<Long, PhotoEdits>> = accounts.currentAccount.flatMapLatest { account ->
        account?.let { current ->
            edits.recipes(current.id).map { recipes ->
                recipes.mapValues { it.value.edits }.filterValues { !it.isIdentity }
            }
        } ?: flowOf(emptyMap())
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())
}

/**
 * Draws a photo's edit on whatever picture Coil loaded of it (a tile, the viewer's preview, a copy kept offline): the
 * colours, then the geometry ([RecipeRenderer]). Keyed by the edit, so a changed edit never shows an old picture.
 */
class EditTransformation(private val edits: PhotoEdits) : Transformation() {
    override val cacheKey: String = "edit-" + EditRecipe(edits).renderingDigest

    override suspend fun transform(input: Bitmap, size: Size): Bitmap =
        withContext(Dispatchers.Default) { RecipeRenderer.render(input, edits) }
}

/** The editor's picture: the 4096 preview, at most [EDITOR_PIXELS] on its long edge (SPEC §7.16). */
@Composable
fun rememberEditorImages(account: Account, imageLoader: ImageLoader): EditorImages {
    val context = LocalContext.current.applicationContext
    return remember(account.id, account.serverUrl, imageLoader) {
        EditorImages { item ->
            val request = ImageRequest.Builder(context)
                .data(
                    NextcloudPreviewRequest(
                        accountKey = account.id.value,
                        serverUrl = account.serverUrl,
                        fileId = item.fileId,
                        etag = item.etag,
                        size = PreviewSize.FULL,
                        mimeFallback = false,
                    ),
                )
                .size(EDITOR_PIXELS)
                // The editor draws the picture on the CPU (geometry) and reads it in a shader.
                .allowHardware(false)
                .build()
            (imageLoader.execute(request) as? SuccessResult)?.image?.toBitmap()
        }
    }
}

/** Long edge of the editor's picture: sharp on a phone or tablet, light enough to turn and straighten live. */
private const val EDITOR_PIXELS = 1600
