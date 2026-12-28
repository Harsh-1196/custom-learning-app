package com.dailysignal.app.data.local

import android.content.Context
import com.dailysignal.app.data.model.DailyEdition
import com.dailysignal.app.data.model.EditionsPool
import com.dailysignal.app.data.model.SignalJson
import com.dailysignal.app.data.model.SyllabusBundle

class AssetSeedLoader(private val context: Context) {

    fun loadSeedEdition(): DailyEdition {
        val raw = context.assets.open(EDITION_SEED_PATH).bufferedReader().use { it.readText() }
        return SignalJson.decodeFromString(DailyEdition.serializer(), raw)
    }

    fun loadSeedEditionsPool(): EditionsPool? {
        return runCatching {
            val raw = context.assets.open(POOL_SEED_PATH).bufferedReader().use { it.readText() }
            SignalJson.decodeFromString(EditionsPool.serializer(), raw)
        }.getOrNull()
    }

    fun loadSeedSyllabus(): SyllabusBundle {
        val raw = context.assets.open(SYLLABUS_SEED_PATH).bufferedReader().use { it.readText() }
        return SignalJson.decodeFromString(SyllabusBundle.serializer(), raw)
    }

    companion object {
        private const val EDITION_SEED_PATH = "seeds/daily_edition.json"
        private const val POOL_SEED_PATH = "seeds/editions_pool.json"
        private const val SYLLABUS_SEED_PATH = "seeds/syllabus.json"
    }
}
