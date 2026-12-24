package com.music.bitchord.data.settings

/**
 * Where AppSettings keeps the things that are not settings: API secrets and
 * tokens that outlive a preference file (Android: AuthStore's encrypted
 * store; iOS: Keychain-backed, installed with the iOS AppSettingsHost).
 *
 * The shape is AuthStore's — `settingSecret`/`setSettingSecret`/
 * `hasSettingSecret` plus the three credential properties AppSettings reads
 * and writes as flows — so the move out of `authStore.x` is a rename.
 */
interface SecretStore {
    fun settingSecret(key: String): String?
    fun setSettingSecret(key: String, value: String?)
    fun hasSettingSecret(key: String): Boolean

    var discordToken: String?
    var webdavPassword: String?
    var smbPassword: String?
}
