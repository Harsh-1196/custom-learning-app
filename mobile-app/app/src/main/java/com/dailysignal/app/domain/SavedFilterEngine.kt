package com.dailysignal.app.domain

import com.dailysignal.app.data.model.SavedFilter
import com.dailysignal.app.data.model.SavedItem
import com.dailysignal.app.data.model.SavedItemType

object SavedFilterEngine {
    fun filterSavedItems(items: List<SavedItem>, filter: SavedFilter): List<SavedItem> {
        return when (filter) {
            SavedFilter.ALL -> items
            SavedFilter.ARTICLES -> items.filter { it.type == SavedItemType.ARTICLE }
            SavedFilter.AI_PICKS -> items.filter { it.type == SavedItemType.AI_PICK }
            SavedFilter.LESSONS -> items.filter { it.type == SavedItemType.LESSON }
        }
    }
}
