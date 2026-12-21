package com.renteasy.app.data.repository

import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.renteasy.app.data.api.OwnerContactApi
import com.renteasy.app.data.network.IdTokenProvider
import com.renteasy.app.domain.repository.OwnerContactRepository
import kotlinx.coroutines.tasks.await
import java.util.Collections
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FirebaseOwnerContactRepository @Inject constructor(
    private val auth: FirebaseAuth,
    private val firestore: FirebaseFirestore,
    private val ownerContactApi: OwnerContactApi,
    private val tokenProvider: IdTokenProvider
) : OwnerContactRepository {

    // A client can only clean the properties it owns, so run the idempotent
    // cleanup once per account per app process.
    private val cleanedOwners = Collections.synchronizedSet(mutableSetOf<String>())

    override suspend fun getOwnerPhone(ownerId: String): Result<String?> {
        // Guests must never trigger a contact lookup.
        if (auth.currentUser == null) return Result.success(null)
        if (ownerId.isBlank()) return Result.success(null)

        return try {
            val token = tokenProvider.idToken()?.takeIf { it.isNotBlank() }
                ?: return Result.success(null)
            val envelope = ownerContactApi.getOwnerContact("Bearer $token", ownerId)
            if (!envelope.ok) {
                return Result.failure(Exception(envelope.error?.message ?: "Owner contact is unavailable."))
            }
            val phone = envelope.data?.phone
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
            Result.success(phone)
        } catch (e: Exception) {
            // Membership, access-denied, or network failures fail closed: the
            // Call action stays hidden instead of leaking or crashing.
            Result.failure(e)
        }
    }

    override suspend fun removeLegacyOwnerPhoneFields(): Result<Int> {
        val user = auth.currentUser ?: return Result.success(0)
        if (!cleanedOwners.add(user.uid)) return Result.success(0)

        return try {
            val snapshot = firestore.collection("properties")
                .whereEqualTo("ownerId", user.uid)
                .get()
                .await()

            var removed = 0
            snapshot.documents.forEach { document ->
                if (document.contains("ownerPhone")) {
                    document.reference.update("ownerPhone", FieldValue.delete()).await()
                    removed++
                }
            }

            if (removed > 0) {
                Log.i(TAG, "Removed legacy ownerPhone from $removed property document(s)")
            }
            Result.success(removed)
        } catch (e: Exception) {
            // Allow a later app session to retry if rules/network blocked us.
            cleanedOwners.remove(user.uid)
            Log.w(TAG, "Legacy ownerPhone cleanup failed: ${e.message}")
            Result.failure(e)
        }
    }

    private companion object {
        const val TAG = "OwnerContactRepo"
    }
}
