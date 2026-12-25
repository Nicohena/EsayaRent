package com.renteasy.app.data.repository

import android.util.Log
import com.google.firebase.firestore.FirebaseFirestore
import com.renteasy.app.data.image.MediaUrls
import com.renteasy.app.data.local.PropertyDao
import com.renteasy.app.data.local.PropertyEntity
import com.renteasy.app.di.IoDispatcher
import com.renteasy.app.domain.model.*
import com.renteasy.app.domain.repository.PropertyRepository
import com.renteasy.app.data.dto.PropertyDto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton


@Singleton
class FirebasePropertyRepository @Inject constructor(
    private val firestore: FirebaseFirestore,
    private val propertyDao: PropertyDao,
    private val mediaUploader: WorkerMediaUploader,
    private val listingPaymentRepository: WorkerListingPaymentRepository,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher
) : PropertyRepository {

    private val _isOffline = MutableStateFlow(false)
    override val isOffline: StateFlow<Boolean> = _isOffline.asStateFlow()

    private val _lastSynced = MutableStateFlow<Long?>(null)
    override val lastSynced: StateFlow<Long?> = _lastSynced.asStateFlow()

    private val _listenerError = MutableStateFlow<String?>(null)
    override val listenerError: StateFlow<String?> = _listenerError.asStateFlow()

    private val cacheMutex = Mutex()

    override fun getProperties(): Flow<List<Property>> = callbackFlow {
        _listenerError.value = null
        // Cache first: Room immediately emits whatever was stored by the previous successful sync.
        val cacheJob = launch {
            propertyDao.observeAll()
                .map { entities -> entities.mapNotNull { it.toPublicDomainOrNull() } }
                .distinctUntilChanged()
                .collect { trySend(it) }
        }

        launch {
            propertyDao.lastCachedAt()?.let { _lastSynced.value = it }
        }

        // The Firestore rules only allow reading public listing statuses, and
        // security rules are not filters: an unfiltered collection listener is
        // rejected with PERMISSION_DENIED for guests/renters. Keep the query
        // constrained to the same statuses the rules allow.
        val publicStatuses = listOf(
            PropertyStatus.APPROVED.name,
            PropertyStatus.AVAILABLE.name
        )
        val subscription = firestore.collection("properties")
            .whereIn("status", publicStatuses)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    android.util.Log.e("FirebasePropertyRepo", "getProperties error: ${error.message}", error)
                    _isOffline.value = true
                    _listenerError.value = error.localizedMessage ?: error.message ?: "Unable to load properties"
                    return@addSnapshotListener
                }
                if (snapshot != null) {
                    _listenerError.value = null
                    val properties = snapshot.documents.mapNotNull { document ->
                        try { document.toObject(PropertyDto::class.java)?.toDomain() } catch (e: Exception) { null }
                    }.filter { it.isPubliclyVisible() }
                        .sortedByDescending { it.createdAt }
                    launch {
                        if (!snapshot.metadata.isFromCache || properties.isNotEmpty()) {
                            persistPublicSnapshot(properties)
                            _lastSynced.value = System.currentTimeMillis()
                            _isOffline.value = false
                        }
                    }
                }
            }
        awaitClose {
            subscription.remove()
            cacheJob.cancel()
        }
    }.flowOn(ioDispatcher)

    override fun getPropertiesByStatus(status: PropertyStatus): Flow<List<Property>> = callbackFlow {
        // NOTE: We intentionally avoid .orderBy() here because Firestore requires a composite
        // index for whereEqualTo+orderBy on different fields. Without the index deployed to the
        // Firestore console, the query silently returns an empty snapshot for authenticated users.
        // Sorting is done in-memory instead.
        val subscription = firestore.collection("properties")
            .whereEqualTo("status", status.name)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    android.util.Log.e("FirebasePropertyRepo", "getPropertiesByStatus error: ${error.message}", error)
                    _isOffline.value = true
                    trySend(emptyList())
                    return@addSnapshotListener
                }
                if (snapshot != null) {
                    recordNetworkSync(snapshot.metadata.isFromCache)
                    val properties = snapshot.toObjects(PropertyDto::class.java).mapNotNull { dto ->
                        try { dto.toDomain() } catch (e: Exception) { null }
                    }.sortedByDescending { it.createdAt }
                    trySend(properties)
                }
            }
        awaitClose { subscription.remove() }
    }.flowOn(ioDispatcher)

    override fun getPropertyById(id: String): Flow<Property?> = callbackFlow {
        val cacheJob = launch {
            propertyDao.observeById(id)
                .map { it?.toPublicDomainOrNull() }
                .distinctUntilChanged()
                .collect { trySend(it) }
        }

        val subscription = firestore.collection("properties").document(id)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    android.util.Log.e("FirebasePropertyRepo", "getPropertyById error: ${error.message}", error)
                    _isOffline.value = true
                    return@addSnapshotListener
                }
                if (snapshot != null) {
                    val property = if (snapshot.exists()) {
                        try {
                            snapshot.toObject(PropertyDto::class.java)?.toDomain()
                        } catch (e: Exception) {
                            null
                        }
                    } else {
                        null
                    }
                    launch {
                        // A cache-sourced snapshot must neither wipe the Room copy nor
                        // refresh cachedAt; only an authoritative server response may
                        // update the offline cache.
                        if (!snapshot.metadata.isFromCache) {
                            cacheProperty(id, property)
                            _lastSynced.value = System.currentTimeMillis()
                            _isOffline.value = false
                        }
                        // A cache-sourced "missing document" must not hide a Room row.
                        if (property != null || !snapshot.metadata.isFromCache) {
                            trySend(property)
                        }
                    }
                }
            }
        awaitClose {
            subscription.remove()
            cacheJob.cancel()
        }
    }.flowOn(ioDispatcher)

    override suspend fun addProperty(property: Property): Result<Unit> {
        return try {
            val remoteImages = property.images.filter(MediaUrls::isRemoteUrl)
            val localImages = property.images.filterNot(MediaUrls::isRemoteUrl)

            // Worker /media/upload-url requires the Firestore property document to exist
            // and be owned by the caller before issuing a signed Supabase upload URL.
            val initialProperty = property.copy(images = remoteImages)
            firestore.collection("properties").document(property.id)
                .set(PropertyDto.fromDomain(initialProperty)).await()

            val uploadedUrls = localImages.map { localUri ->
                mediaUploader.uploadPropertyPhoto(property.id, localUri)
            }

            // Finalize the image list once. Each finalized upload appends to Firestore, and
            // this authoritative write guarantees every selected image is recorded in order.
            val finalImages = (remoteImages + uploadedUrls).distinct()
            firestore.collection("properties").document(property.id)
                .update("images", finalImages).await()

            cacheProperty(property.id, property.copy(images = finalImages))
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override fun getPropertiesByOwner(ownerId: String): Flow<List<Property>> = callbackFlow {
        val subscription = firestore.collection("properties")
            .whereEqualTo("ownerId", ownerId)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    _isOffline.value = true
                    trySend(emptyList())
                    return@addSnapshotListener
                }
                if (snapshot != null) {
                    recordNetworkSync(snapshot.metadata.isFromCache)
                    val properties = snapshot.toObjects(PropertyDto::class.java).mapNotNull { dto ->
                        try { dto.toDomain() } catch (e: Exception) { null }
                    }.sortedByDescending { it.createdAt }
                    trySend(properties)
                }
            }
        awaitClose { subscription.remove() }
    }.flowOn(ioDispatcher)

    override suspend fun deleteProperty(id: String): Result<Unit> {
        return try {
            firestore.collection("properties").document(id).delete().await()
            withContext(ioDispatcher) { propertyDao.deleteById(id) }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun updateProperty(property: Property): Result<Unit> {
        return try {
            val finalImages = property.images.map { image ->
                if (MediaUrls.isLocalUri(image)) {
                    mediaUploader.uploadPropertyPhoto(property.id, image)
                } else {
                    // Keep existing remote and legacy image values intact. Only app-owned
                    // content/file URIs represent a newly selected image to upload.
                    image
                }
            }
            val updates = mutableMapOf<String, Any?>(
                "title" to property.title,
                "location" to property.location,
                "district" to property.district,
                "description" to property.description,
                "bedrooms" to property.bedrooms,
                "bathrooms" to property.bathrooms,
                "areaM2" to property.areaM2,
                "rooms" to property.rooms,
                "floorNumber" to property.floorNumber,
                "hasParkingSpace" to property.hasParkingSpace,
                "category" to property.category.name,
                "pricePerMonth" to property.pricePerMonth,
                "images" to finalImages,
                "latitude" to property.latitude,
                "longitude" to property.longitude,
                "locationPrecision" to property.locationPrecision
            )
            firestore.collection("properties").document(property.id).update(updates).await()
            cacheProperty(property.id, property.copy(images = finalImages))
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun reListProperty(id: String): Result<Unit> {
        return listingPaymentRepository.reListListing(id).map {
            try {
                val updatedDoc = firestore.collection("properties").document(id).get().await()
                if (updatedDoc.exists()) {
                    val property = updatedDoc.toObject(PropertyDto::class.java)?.toDomain()
                    if (property != null) {
                        cacheProperty(id, property)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("FirebasePropertyRepo", "Cache refresh failed for $id", e)
            }
        }
    }

    /** Public unbooked listings are the only data shown to renters and cached offline. */
    private fun Property.isPubliclyVisible(): Boolean =
        status == PropertyStatus.APPROVED ||
            status == PropertyStatus.AVAILABLE

    private fun PropertyEntity.toPublicDomainOrNull(): Property? =
        toDomain().takeIf { it.isPubliclyVisible() }

    private fun recordNetworkSync(fromCache: Boolean) {
        if (!fromCache) {
            _lastSynced.value = System.currentTimeMillis()
            _isOffline.value = false
        }
    }

    private suspend fun persistPublicSnapshot(properties: List<Property>) {
        cacheMutex.withLock {
            val now = System.currentTimeMillis()
            val entities = properties
                .filter { it.isPubliclyVisible() }
                .map { PropertyEntity.fromDomain(it, now) }
            withContext(ioDispatcher) {
                propertyDao.replacePublicSnapshot(
                    properties = entities,
                    cutoff = now - CACHE_TTL_MS,
                    maxEntries = MAX_CACHED_PROPERTIES
                )
            }
        }
    }

    /** Writes Firestore-sourced data to Room; pending/rejected listings never enter the cache. */
    private suspend fun cacheProperty(id: String, property: Property?) {
        cacheMutex.withLock {
            withContext(ioDispatcher) {
                val now = System.currentTimeMillis()
                if (property != null && property.isPubliclyVisible()) {
                    propertyDao.upsert(PropertyEntity.fromDomain(property, now))
                    propertyDao.evict(now - CACHE_TTL_MS, MAX_CACHED_PROPERTIES)
                } else {
                    propertyDao.deleteById(id)
                }
            }
        }
    }

    private companion object {
        const val CACHE_TTL_MS = 7L * 24 * 60 * 60 * 1000
        const val MAX_CACHED_PROPERTIES = 200
    }
}

