/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.database.accounts

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One signed-in account (SPEC §4.3). For own logins the app password is stored encrypted ([passwordCiphertext],
 * [passwordIv]) with the Keystore key [keystoreAlias]; SSO accounts store only [ssoAccountName].
 */
@Entity(
    tableName = "account",
    indices = [Index(value = ["server_url", "user_id"], unique = true)],
)
data class AccountEntity(
    @PrimaryKey val id: String,
    val kind: String,
    @ColumnInfo(name = "server_url") val serverUrl: String,
    @ColumnInfo(name = "user_id") val userId: String,
    @ColumnInfo(name = "login_name") val loginName: String,
    @ColumnInfo(name = "display_name") val displayName: String,
    @ColumnInfo(name = "sso_account_name") val ssoAccountName: String?,
    @ColumnInfo(name = "keystore_alias") val keystoreAlias: String?,
    @ColumnInfo(name = "password_ciphertext", typeAffinity = ColumnInfo.BLOB) val passwordCiphertext: ByteArray?,
    @ColumnInfo(name = "password_iv", typeAffinity = ColumnInfo.BLOB) val passwordIv: ByteArray?,
    /** JSON of the detected server features (SPEC §5.2), null until the first detection. */
    @ColumnInfo(name = "server_features") val serverFeatures: String?,
    @ColumnInfo(name = "features_checked_at") val featuresCheckedAt: Long?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "last_sync_at") val lastSyncAt: Long?,
) {
    // ByteArray properties: compare by id only, the row is identified by it.
    override fun equals(other: Any?): Boolean = other is AccountEntity && other.id == id

    override fun hashCode(): Int = id.hashCode()
}
