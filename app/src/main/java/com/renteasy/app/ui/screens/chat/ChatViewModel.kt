package com.renteasy.app.ui.screens.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.renteasy.app.data.repository.ChatRepository
import com.renteasy.app.data.repository.ChatMessage
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ChatViewModel @Inject constructor(
    private val chatRepository: ChatRepository
) : ViewModel() {

    fun getMessages(chatId: String): Flow<List<ChatMessage>> {
        return chatRepository.getMessages(chatId)
    }

    fun sendMessage(
        chatId: String,
        ownerId: String,
        ownerName: String,
        propertyTitle: String,
        propertyPrice: String,
        propertyImage: String,
        text: String,
        onResult: (Result<Unit>) -> Unit
    ) {
        viewModelScope.launch {
            val result = chatRepository.sendMessage(
                chatId = chatId,
                ownerId = ownerId,
                ownerName = ownerName,
                propertyTitle = propertyTitle,
                propertyPrice = propertyPrice,
                propertyImage = propertyImage,
                text = text
            )
            onResult(result)
        }
    }
}
