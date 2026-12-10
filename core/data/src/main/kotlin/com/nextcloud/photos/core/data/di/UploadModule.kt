/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.data.di

import com.nextcloud.photos.core.data.accounts.AccountCleanup
import com.nextcloud.photos.core.data.albums.AlbumRepository
import com.nextcloud.photos.core.data.upload.ContentResolverUploadSources
import com.nextcloud.photos.core.data.upload.ImportAlbums
import com.nextcloud.photos.core.data.upload.LibrarySyncRefresher
import com.nextcloud.photos.core.data.upload.ServerImportActions
import com.nextcloud.photos.core.data.upload.UploadAlbums
import com.nextcloud.photos.core.data.upload.UploadCleanup
import com.nextcloud.photos.core.data.upload.UploadImportActions
import com.nextcloud.photos.core.data.upload.UploadScheduler
import com.nextcloud.photos.core.data.upload.UploadSources
import com.nextcloud.photos.core.data.upload.UploadedFilesRefresher
import com.nextcloud.photos.core.data.upload.WorkManagerUploadScheduler
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet

/** Manual upload (SPEC §7.17). */
@Module
@InstallIn(SingletonComponent::class)
abstract class UploadModule {
    @Binds
    @IntoSet
    abstract fun uploadCleanup(impl: UploadCleanup): AccountCleanup

    @Binds
    abstract fun uploadScheduler(impl: WorkManagerUploadScheduler): UploadScheduler

    @Binds
    abstract fun uploadSources(impl: ContentResolverUploadSources): UploadSources

    @Binds
    abstract fun uploadAlbums(impl: AlbumRepository): UploadAlbums

    @Binds
    abstract fun importAlbums(impl: AlbumRepository): ImportAlbums

    @Binds
    abstract fun uploadImportActions(impl: ServerImportActions): UploadImportActions

    @Binds
    abstract fun uploadedFilesRefresher(impl: LibrarySyncRefresher): UploadedFilesRefresher
}
