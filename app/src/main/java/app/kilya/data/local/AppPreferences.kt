package app.kilya.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore

/**
 * Telefona özel tercihler (sunucuda alanı olmayanlar): uyarı sessiz saati,
 * izlemenin açık olup olmadığı. Aynı dosyaya iki DataStore açılamadığı için tek yer.
 */
internal val Context.prefsDataStore: DataStore<Preferences> by preferencesDataStore(name = "kilya_prefs")
