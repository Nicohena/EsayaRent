package com.renteasy.app.ui.screens.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.renteasy.app.data.network.NetworkMonitor
import com.renteasy.app.domain.model.Property
import com.renteasy.app.domain.model.PropertyCategory
import com.renteasy.app.domain.repository.PropertyRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.*
import javax.inject.Inject

enum class SortOption(val label: String) {
    ALL("All"),
    HIGHLY_RATED("Highly Rated"),
    NEWLY_LISTED("Newly Listed"),
    MOST_POPULAR("Most Popular")
}

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val repository: PropertyRepository,
    networkMonitor: NetworkMonitor
) : ViewModel() {

    private val _selectedCategory = MutableStateFlow<PropertyCategory?>(null)
    val selectedCategory = _selectedCategory.asStateFlow()

    private val _selectedSortOption = MutableStateFlow(SortOption.ALL)
    val selectedSortOption = _selectedSortOption.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery = _searchQuery.asStateFlow()

    private val _isLoading = MutableStateFlow(true)
    val isLoading = _isLoading.asStateFlow()

    val isOffline: StateFlow<Boolean> =
        combine(repository.isOffline, networkMonitor.isOnline) { repoOffline, online ->
            repoOffline || !online
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val lastSynced: StateFlow<Long?> = repository.lastSynced

    @OptIn(FlowPreview::class)
    val properties: StateFlow<List<Property>> = combine(
        repository.getProperties().onEach { _isLoading.value = false },
        _selectedCategory,
        _selectedSortOption,
        _searchQuery.debounce { query -> if (query.isBlank()) 0L else 200L }.distinctUntilChanged()
    ) { list, category, sortOption, query ->
        val byCategory = if (category == null) list else list.filter { it.category == category }
        val filtered = if (query.isBlank()) byCategory
        else byCategory.filter {
            it.title.contains(query, ignoreCase = true) ||
                it.location.contains(query, ignoreCase = true) ||
                it.district.contains(query, ignoreCase = true) ||
                it.description.contains(query, ignoreCase = true)
        }

        when (sortOption) {
            SortOption.ALL -> filtered
            SortOption.HIGHLY_RATED -> filtered.sortedWith(
                compareByDescending<Property> { it.averageRating }
                    .thenByDescending { it.reviewCount }
                    .thenByDescending { it.createdAt }
            )
            SortOption.NEWLY_LISTED -> filtered.sortedByDescending { it.createdAt }
            SortOption.MOST_POPULAR -> filtered.sortedWith(
                compareByDescending<Property> { it.rentCount }
                    .thenByDescending { it.reviewCount }
                    .thenByDescending { it.averageRating }
            )
        }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun selectCategory(category: PropertyCategory?) {
        _selectedCategory.value = category
    }

    fun selectSortOption(option: SortOption) {
        _selectedSortOption.value = option
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }
}
