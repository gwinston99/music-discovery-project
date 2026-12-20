package com.musicdiscovery.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.musicdiscovery.app.data.local.SearchHistoryEntity
import com.musicdiscovery.app.data.repository.SearchHistoryRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SeedSearchViewModel(
    private val searchHistoryRepository: SearchHistoryRepository
) : ViewModel() {

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    val recentSearches: StateFlow<List<SearchHistoryEntity>> =
        searchHistoryRepository.observeRecentSearches()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = emptyList()
            )

    fun onQueryChange(newQuery: String) {
        _query.value = newQuery
    }

    fun submitSearch(artist: String, onNavigate: (String) -> Unit) {
        val cleaned = artist.trim()
        if (cleaned.isEmpty()) return
        _query.value = cleaned
        viewModelScope.launch {
            searchHistoryRepository.recordSearch(cleaned)
        }
        onNavigate(cleaned)
    }

    fun deleteHistoryItem(artistKey: String) {
        viewModelScope.launch {
            searchHistoryRepository.deleteSearch(artistKey)
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            searchHistoryRepository.clearHistory()
        }
    }

    companion object {
        fun factory(repository: SearchHistoryRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return SeedSearchViewModel(repository) as T
                }
            }
    }
}
