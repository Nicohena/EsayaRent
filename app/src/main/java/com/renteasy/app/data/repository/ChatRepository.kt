package com.renteasy.app.data.repository

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

data class ChatMessage(
    val id: String = "",
    val text: String = "",
    val senderId: String = "",
    val timestamp: Long = System.currentTimeMillis()
)

@Singleton
class ChatRepository @Inject constructor(
    private val firestore: FirebaseFirestore,
    private val auth: FirebaseAuth
) {
    fun getMessages(chatId: String): Flow<List<ChatMessage>> = callbackFlow {
        val subscription = firestore.collection("chats").document(chatId).collection("messages")
            .orderBy("timestamp", Query.Direction.ASCENDING)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    close(error)
                    return@addSnapshotListener
                }
                if (snapshot != null) {
                    val list = snapshot.documents.map { doc ->
                        ChatMessage(
                            id = doc.id,
                            text = doc.getString("text") ?: "",
                            senderId = doc.getString("senderId") ?: "",
                            timestamp = doc.getLong("timestamp") ?: System.currentTimeMillis()
                        )
                    }
                    trySend(list)
                }
            }
        awaitClose { subscription.remove() }
    }

    suspend fun sendMessage(
        chatId: String,
        ownerId: String,
        ownerName: String,
        propertyTitle: String,
        propertyPrice: String,
        propertyImage: String,
        text: String
    ): Result<Unit> {
        return try {
            val user = auth.currentUser ?: throw Exception("User not authenticated")
            val senderId = user.uid
            if (senderId == "guest" || senderId.isBlank()) {
                return Result.failure(Exception("Guests cannot send messages"))
            }

            val msgData = hashMapOf(
                "text" to text.trim(),
                "senderId" to senderId,
                "timestamp" to FieldValue.serverTimestamp()
            )

            firestore.collection("chats").document(chatId).collection("messages").add(msgData).await()

            val chatMeta = hashMapOf(
                "chatId" to chatId,
                "renterId" to (if (senderId == ownerId) chatId.substringBefore("_") else senderId),
                "ownerId" to ownerId,
                "ownerName" to ownerName,
                "propertyTitle" to propertyTitle,
                "propertyPrice" to propertyPrice,
                "propertyImage" to propertyImage,
                "renterName" to (user.displayName ?: "Renter"),
                "lastMessage" to text.trim(),
                "timestamp" to FieldValue.serverTimestamp()
            )
            firestore.collection("chats").document(chatId).set(chatMeta, com.google.firebase.firestore.SetOptions.merge()).await()

            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
