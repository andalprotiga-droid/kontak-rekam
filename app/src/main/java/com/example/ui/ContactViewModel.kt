package com.example.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.ContactRepository
import com.example.model.Contact
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface ContactsUiState {
  data object PermissionRequired : ContactsUiState

  data object Loading : ContactsUiState

  data class Success(val contacts: List<Contact>) : ContactsUiState

  data class Error(val message: String) : ContactsUiState
}

class ContactViewModel(
  private val repository: ContactRepository,
) : ViewModel() {

  private val _uiState = MutableStateFlow<ContactsUiState>(ContactsUiState.PermissionRequired)
  val uiState: StateFlow<ContactsUiState> = _uiState.asStateFlow()

  private var hasLoadedOnce = false

  fun onPermissionStatusChanged(isGranted: Boolean, forceRefresh: Boolean = false) {
    if (!isGranted) {
      hasLoadedOnce = false
      _uiState.value = ContactsUiState.PermissionRequired
      return
    }
    if (!hasLoadedOnce || forceRefresh) {
      loadContacts()
    }
  }

  fun loadContacts() {
    viewModelScope.launch {
      _uiState.value = ContactsUiState.Loading
      runCatching { repository.getContacts() }
        .onSuccess { contacts ->
          hasLoadedOnce = true
          _uiState.value = ContactsUiState.Success(contacts)
        }
        .onFailure { throwable ->
          _uiState.value =
            ContactsUiState.Error(
              throwable.localizedMessage ?: "Gagal memuat daftar kontak."
            )
        }
    }
  }

  class Factory(
    private val repository: ContactRepository,
  ) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
      if (modelClass.isAssignableFrom(ContactViewModel::class.java)) {
        return ContactViewModel(repository) as T
      }
      throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
  }
}
