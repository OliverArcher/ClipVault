package com.oliverarcher.clipvault.ui.privacy

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.oliverarcher.clipvault.data.repository.ImageRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class PrivacyViewModel @Inject constructor(
    private val repo: ImageRepository
) : ViewModel() {

    val images = repo.observePrivate()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun moveSelectedToPublic(ids: Set<String>) {
        viewModelScope.launch {
            repo.setPrivacy(ids, false)
        }
    }
}
