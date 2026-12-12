/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.network.di

import com.nextcloud.photos.core.network.AlbumService
import com.nextcloud.photos.core.network.FileIdLookupService
import com.nextcloud.photos.core.network.FileOperations
import com.nextcloud.photos.core.network.FileVersionService
import com.nextcloud.photos.core.network.LibraryAlbumService
import com.nextcloud.photos.core.network.LibraryFileIdLookupService
import com.nextcloud.photos.core.network.LibraryFileOperations
import com.nextcloud.photos.core.network.LibraryFileVersionService
import com.nextcloud.photos.core.network.LibraryLinkShareService
import com.nextcloud.photos.core.network.LibraryPublicAlbumService
import com.nextcloud.photos.core.network.LibraryReceivedShareService
import com.nextcloud.photos.core.network.LibrarySharedFileService
import com.nextcloud.photos.core.network.LibraryTrashService
import com.nextcloud.photos.core.network.LinkShareService
import com.nextcloud.photos.core.network.PublicAlbumService
import com.nextcloud.photos.core.network.ReceivedShareService
import com.nextcloud.photos.core.network.SharedFileService
import com.nextcloud.photos.core.network.TrashService
import com.nextcloud.photos.core.network.backup.BackupLookupService
import com.nextcloud.photos.core.network.backup.LibraryBackupLookupService
import com.nextcloud.photos.core.network.contacts.ContactsService
import com.nextcloud.photos.core.network.contacts.LibraryContactsService
import com.nextcloud.photos.core.network.family.LibrarySharedFolderService
import com.nextcloud.photos.core.network.family.SharedFolderService
import com.nextcloud.photos.core.network.folders.FolderService
import com.nextcloud.photos.core.network.folders.LibraryFolderService
import com.nextcloud.photos.core.network.index.LibraryPhotoIndexService
import com.nextcloud.photos.core.network.index.PhotoIndexService
import com.nextcloud.photos.core.network.people.LibraryPeopleService
import com.nextcloud.photos.core.network.people.PeopleService
import com.nextcloud.photos.core.network.places.LibraryPlaceService
import com.nextcloud.photos.core.network.places.PlaceService
import com.nextcloud.photos.core.network.push.NextcloudPushServer
import com.nextcloud.photos.core.network.push.PushServer
import com.nextcloud.photos.core.network.tags.LibraryTagService
import com.nextcloud.photos.core.network.tags.TagService
import com.nextcloud.photos.core.network.upload.LibraryUploadService
import com.nextcloud.photos.core.network.upload.UploadService
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
@Suppress("TooManyFunctions") // one binding per service of the server
abstract class NetworkModule {
    @Binds
    abstract fun photoIndexService(impl: LibraryPhotoIndexService): PhotoIndexService

    @Binds
    abstract fun albumService(impl: LibraryAlbumService): AlbumService

    @Binds
    abstract fun fileOperations(impl: LibraryFileOperations): FileOperations

    @Binds
    abstract fun trashService(impl: LibraryTrashService): TrashService

    @Binds
    abstract fun fileIdLookupService(impl: LibraryFileIdLookupService): FileIdLookupService

    @Binds
    abstract fun fileVersionService(impl: LibraryFileVersionService): FileVersionService

    @Binds
    abstract fun sharedFileService(impl: LibrarySharedFileService): SharedFileService

    @Binds
    abstract fun linkShareService(impl: LibraryLinkShareService): LinkShareService

    @Binds
    abstract fun publicAlbumService(impl: LibraryPublicAlbumService): PublicAlbumService

    @Binds
    abstract fun receivedShareService(impl: LibraryReceivedShareService): ReceivedShareService

    @Binds
    abstract fun uploadService(impl: LibraryUploadService): UploadService

    @Binds
    abstract fun folderService(impl: LibraryFolderService): FolderService

    @Binds
    abstract fun tagService(impl: LibraryTagService): TagService

    @Binds
    abstract fun placeService(impl: LibraryPlaceService): PlaceService

    @Binds
    abstract fun peopleService(impl: LibraryPeopleService): PeopleService

    @Binds
    abstract fun contactsService(impl: LibraryContactsService): ContactsService

    @Binds
    abstract fun backupLookupService(impl: LibraryBackupLookupService): BackupLookupService

    @Binds
    abstract fun pushServer(impl: NextcloudPushServer): PushServer

    @Binds
    abstract fun sharedFolderService(impl: LibrarySharedFolderService): SharedFolderService
}
