package com.inkreader.app

import android.content.Context
import com.inkreader.app.data.db.InkDatabase
import com.inkreader.app.data.repo.LibraryRepository
import com.inkreader.app.data.repo.SettingsStore
import com.inkreader.app.data.webdav.WebDavStore

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    val db: InkDatabase = InkDatabase.get(appContext)
    val settings: SettingsStore = SettingsStore(appContext)
    val webDav: WebDavStore = WebDavStore(appContext)
    val library: LibraryRepository = LibraryRepository(appContext, db, settings, webDav)
}
