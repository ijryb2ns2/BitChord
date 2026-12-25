package com.music.bitchord.auth

import org.json.JSONArray
import org.json.JSONObject

internal fun List<GoogleAccountSession>.toJson(): String = JSONArray().apply {
    forEach { session ->
        put(JSONObject().apply {
            put("id", session.accountId); put("cookie", session.cookie)
            put("name", session.name); put("email", session.email)
            put("activeProfileId", session.activeProfileId)
            put("profiles", JSONArray().apply {
                session.profiles.forEach { profile -> put(JSONObject().apply {
                    put("id", profile.profileId); put("name", profile.name)
                    put("handle", profile.handle); put("avatar", profile.avatar)
                    put("pageId", profile.pageId); put("dataSyncId", profile.dataSyncId)
                    put("authUser", profile.authUser); put("brand", profile.isBrandAccount)
                }) }
            })
        })
    }
}.toString()

internal fun sessionsFromJson(raw: String?): List<GoogleAccountSession> = runCatching {
    val root = JSONArray(raw ?: "[]")
    buildList {
        for (index in 0 until root.length()) {
            val item = root.getJSONObject(index)
            val cookie = item.optString("cookie")
            if (cookie.isNotBlank()) {
            val profiles = item.optJSONArray("profiles") ?: JSONArray()
            add(GoogleAccountSession(
                accountId = item.optString("id", sessionId(cookie, null)), cookie = cookie,
                name = item.optString("name"), email = item.optString("email"),
                activeProfileId = item.optString("activeProfileId").ifBlank { null },
                profiles = buildList {
                    for (p in 0 until profiles.length()) {
                        val value = profiles.getJSONObject(p)
                        val name = value.optString("name")
                        add(YouTubeProfile(
                            profileId = value.optString("id", profileId(null, null, name)),
                            name = name, handle = value.optString("handle"),
                            avatar = value.optString("avatar").ifBlank { null },
                            pageId = value.optString("pageId").ifBlank { null },
                            dataSyncId = value.optString("dataSyncId").ifBlank { null },
                            authUser = value.optString("authUser").ifBlank { null },
                            isBrandAccount = value.optBoolean("brand"),
                        ))
                    }
                },
            ))
            }
        }
    }
}.getOrDefault(emptyList())
