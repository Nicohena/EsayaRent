# RentEasy Codebase Walkthrough

This document is a learning companion to [CODEBASE_GUIDE.md](CODEBASE_GUIDE.md). The guide explains the system boundaries and business workflows; this file gives a practical route through the code and describes the responsibilities of the functions you will meet in each layer.

> “Every function” is a moving target as code changes. This reference covers the checked-in production modules and their declared operations. Tiny Compose layout lambdas, generated Room/Hilt methods, and dependency-library functions are explained by the component or file that owns them rather than repeated as individual entries.

## How to read the app

Start with one event and follow it in this order:

```text
Composable screen -> ViewModel action -> repository/API -> Firebase or Worker
       ^                    |              |                   |
       +-- StateFlow state -+              +-- DTO mapping <---+
```

The screen draws state and forwards clicks. The ViewModel owns screen state and asynchronous work. A repository hides the backend choice. DTOs translate network/database fields to app models. The Cloudflare Worker is the trusted server for operations that must enforce ownership, status, and payment rules.

### Entry points and app shell

| File/function | What it does |
|---|---|
| `RentEasyApp.onCreate` | Starts application-wide setup. `configureOsmDroid` configures map tile behavior and user agent; `newImageLoader` creates the shared Coil image loader. |
| `MainActivity.onCreate` | Initializes theme and edge-to-edge UI, creates the Compose navigation controller, observes session/theme state, renders the route graph and conditionally shows bottom navigation. |
| `MainActivity.onNewIntent` | Delivers a new payment-return deep link to the active navigation controller when the activity already exists. |
| `RentEasyNavGraph` | Declares destinations, arguments, start-up auth routing, and feature navigation. It also contains event wiring between screens and ViewModels. |
| `Screen.createRoute` helpers | Build argument-bearing routes for chat, property details, checkout, and payment return. `Screen` objects provide stable route identifiers. |
| `AuthViewModel` methods | Expose the current-user flow; `signOut` delegates sign-out, while profile, avatar, verification-level, and verification-document methods forward account actions to the auth/upload services. |

## Android modules and their callable responsibilities

### Domain models and rules

Files under `domain/model` are plain app concepts and should not depend on Firebase or Compose.

| File / callable | Responsibility |
|---|---|
| `User.kt` | Defines account identity, owner/admin flags, verification level, profile fields, and membership fields. |
| `Booking.kt` | Defines booking states and booking data. `PaymentStatus.fromServer` safely maps server text to a known payment status; unknown values remain pending. |
| `Property.kt` | Defines listing, category, amenity, and status values used by discovery and owner tools. |
| `Payment.kt`, `Review.kt` | Represent payment intents/results and user reviews without transport-specific details. |
| `User` membership fields | Retained only so older Firestore profiles still deserialize; they no longer control access. |
| `EthiopiaGeo.isWithinBounds` | Checks whether a coordinate falls in the supported Ethiopia bounding box. |
| `EthiopiaGeo.districtCentroid` | Looks up a known district coordinate after normalizing the supplied district name. |
| `EthiopiaGeo.approximateLocation` | Returns the district fallback coordinate, or the default center if no district is known. |
| `EthiopiaGeo.resolve` | Validates supplied coordinates and precision; if absent/invalid, it may resolve a known district centroid, marking that result approximate. |
| `EthiopiaGeo.nearestPlaceName` | Finds the closest known district centroid for display. |
| `PaymentPollingConfig` | Holds polling interval and timeout values consumed by payment ViewModels. |

### Data contracts, local storage, and dependency injection

| Module | Functions and responsibilities |
|---|---|
| `data/dto` | DTO constructors define request/response shapes. `PropertyDto.toDomain` and `AmenityDto.toDomain` map Firestore-shaped values into models; their `fromDomain` companions map app values back. `BookingDto.toDomain` maps booking fields and state. `ReviewDto.toCreatedReview`, `mapReviewDocument`, `parseReviewTimestamp`, and `parseIsoTimestamp` validate and normalize review responses and timestamps. Other DTO files are typed wire-format containers for payment, listing fees, media, messages, and owner contact. |
| `data/local/PropertyDao` | `observeAll`/`observeById` provide reactive Room reads; `getById` reads one entry; `upsert`/`upsertAll` write cache entries; delete and count methods maintain the cache. `evict` and `replacePublicSnapshot` perform cache cleanup and snapshot replacement. |
| `data/local/FavoriteDao` | `observeIds`, `getAll`, and `isFavorite` read saved IDs; `insert`, `delete`, `clearForUser`, and `clearAll` mutate saved state; `count` supports diagnostics/tests. |
| `AppDatabase` | Exposes DAOs. Its migration object applies schema changes when the persisted Room schema advances. |
| `FavoritesManager.toggleFavorite` | Reads the current signed-in user and inserts/removes the property from the local favorites table. Its observable favorite methods connect that state to UI. |
| `data/session/PendingPaymentStore` | `get`, `save`, and `clear` persist/restore the transaction reference and checkout context through `SharedPrefsPendingPaymentStore` across app/browser handoff. |
| `SessionProvider` | Provides the currently authenticated user ID to data operations. |
| `NetworkMonitor` | Registers connectivity callbacks and publishes current online state. `currentlyOnline` computes the initial capability-based state. |
| `IdTokenProvider.idToken` | Retrieves a Firebase ID token, optionally forcing refresh before authenticated Worker calls. |
| `di/AppModule` | `bind*` methods connect domain interfaces to implementations. Provider methods create Firebase Auth/Firestore and IO dispatcher instances. |
| `di/DatabaseModule` | `provideAppDatabase`, `providePropertyDao`, and `provideFavoriteDao` make Room and its DAOs injectable. |
| `di/PaymentModule` | Provides polling config, Gson, OkHttp, Retrofit, and typed API clients for payments, reviews, bookings, media, listings, messages, and owner contact. |

### Firebase repositories

| Class/functions | Responsibility and flow |
|---|---|
| `FirebaseAuthRepository` | `signIn` and `signUp` call Firebase Auth and establish/update user records. `fetchUserDetails` observes profile data. `sendVerificationEmailWithRetry` retries the email action; `signUpErrorMessage` converts Firebase failures to readable messages. Password reset, email verification/query, and sign-out methods wrap Auth operations. Profile and verification methods write profile fields; `uploadAvatar` uploads and returns an image URL. |
| `FirebasePropertyRepository.getProperties` | Observes remote listings, maps documents, filters visibility, records cache/network provenance, writes public snapshots to Room, and emits results. |
| `getPropertiesByStatus`, `getPropertyById`, `getPropertiesByOwner` | Query by status, observe one listing, or query the signed-in owner’s listings. These flows map Firestore snapshots and report listener errors through the flow. |
| `addProperty`, `updateProperty`, `deleteProperty` | Perform listing writes with the current Firebase session. Trusted review/payment transitions are reserved for Worker handlers. |
| `isPubliclyVisible`, `toPublicDomainOrNull` | Keep hidden/private owner listings out of public/cache presentation paths. |
| `recordNetworkSync`, `persistPublicSnapshot`, `cacheProperty`, `refreshCachedProperty` | Track sync metadata and keep Room cache entries aligned with Firestore observations. |
| `FirebaseBookingRepository.getBookingsByRenter/getBookingsByOwner/getBookingById` | Observe relevant Firestore booking documents and map each record into `Booking`. |
| `FirebaseBookingRepository.updateBookingStatus` | Delegates trusted status changes to the Worker status client rather than directly mutating protected booking fields. |
| `FirebaseOwnerContactRepository.getOwnerPhone` | Calls the protected contact endpoint and returns the allowed phone number. `removeLegacyOwnerPhoneFields` is a maintenance operation for old profile data. |

### Worker-facing Android repositories and clients

Most Worker calls follow this pattern: obtain an ID token, call Retrofit with `Authorization: Bearer …`, unwrap the API envelope, validate the response, map DTO to domain, and convert HTTP/network failures into a result type.

| Class/functions | Responsibility |
|---|---|
| `WorkerPaymentRepository.createIntent` | Requests a renter payment intent and maps the hosted checkout URL and transaction reference. `getPayment` requests server-confirmed status. `bearerToken`, `mapIntent`, `mapPayment`, `httpFailure`, `parseErrorEnvelope`, and `invalidResponse` implement auth, validation, and failure mapping. `formatPaymentDate` formats a payment timestamp for UI. |
| `WorkerListingPaymentRepository.previewListingFee` | Calculates the displayed estimate. `createInitialPaymentIntent` starts the listing-fee checkout; `verifyPayment` fetches trusted status; `adjustPrice`, `cancelListing`, and `resubmitListing` request lifecycle operations. `sendFreeBookingRequest` creates the separate free booking request. `requireBearerToken` gates all requests. |
| `WorkerBookingStatusClient.updateStatus` | Sends a booking transition to the Worker. `bookingStatusHttpMessage` maps response codes to UI-readable errors. |
| `WorkerReviewClient.submitReview` | Submits a review and validates its returned identity fields. `bearerToken`, `envelopeFailure`, `httpFailure`, `parseErrorEnvelope`, `duplicateFailure`, `invalidResponse`, and `isDuplicateCode` translate auth/HTTP/duplicate/malformed cases into `ReviewResult`. |
| `WorkerReviewRepository` | `submitReview` delegates creation to the client. `observeReviews` streams review documents with paging; `observeRatingSummary` watches aggregates; `getAverageRating` fetches/calculates a summary; `getReviewedBookingIds` supports duplicate-review UI state. |
| `WorkerMessagesRepository.getMyMessages` | Fetches the signed-in user’s announcements from the Worker and maps the envelope. |
| `WorkerMediaUploader.uploadAvatar/uploadPropertyPhoto/uploadVerificationDocument` | Prepares a local image, obtains a signed Worker URL, PUTs bytes to storage, then finalizes metadata. `requireBearerToken` authorizes API calls; `putBytes` performs the direct signed upload; `prepareImagePayload` and `calculateInSampleSize` resize/compress images. |

### Android feature ViewModels

ViewModels are the main place to understand screen behavior. A `StateFlow` is the screen’s current state; action methods update it or start a coroutine. Composables should be read after the ViewModel so UI details do not hide the business sequence.

| Feature / ViewModel | Important actions |
|---|---|
| `LoginViewModel`, `RegisterViewModel` | Validate form input, call auth repository, expose loading/error/success state, and signal navigation after successful account work. |
| `HomeViewModel` | Collect property flow, combine it with category and search state; `selectCategory` and `updateSearchQuery` alter filters. Search is local over loaded properties. |
| `PropertyDetailViewModel` | `setPropertyId` observes listing/reviews/favorite state; `loadMoreReviews` and `retryReviews` manage review paging/retry; `toggleFavourite` mutates favorites; `sendFreeBookingRequest` calls the Worker request endpoint. `resolveReviewSummary` reconciles available aggregate data for display. |
| `MyBookingsViewModel` | Loads renter bookings and reviewed IDs, requests cancellation, tracks loading/error state, validates review input, and submits eligible completed-booking reviews. |
| `CheckoutViewModel` | `onScreenStarted` restores pending payment state; `loadProperty` loads checkout context; date actions validate range; `startCheckout` requests an intent, persists it, and launches hosted checkout. Resume/return actions call `verifyPayment`; `pollUntilTerminal` checks status until terminal/timeout; `handleTerminalPayment` applies final UI state and clears pending context. `retry`, `startNewCheckout`, and `stopWaiting` control recovery. `startOfTodayUtc`, `estimateCheckoutTotal`, and `paymentStatusLabel` support date/estimate/display logic. |
| `OwnerDashboardViewModel` | Observes owner listings and bookings, derives dashboard counts/earnings/occupancy, and forwards booking status actions. Derived numbers are display summaries, not the payment ledger. |
| `AddPropertyViewModel` | `update*` methods edit draft fields; `addImage(s)`/`removeImage` maintain media; coordinate methods record exact/approximate location and errors; `submitProperty` validates and creates the listing; `startListingPayment` begins fee checkout; `resolveLocation` turns draft location fields into a validated coordinate. |
| `ListingManagementViewModel` | `payInitialFee`, `adjustPrice`, `resubmitAfterChanges`, and `cancelListing` call listing lifecycle endpoints and publish result messages; `clearMessage` dismisses the message. |
| `ListingPaymentViewModel` | Owns listing-fee checkout launch and status polling UI, separate from the property form. |
| `MapViewModel` | Loads public properties, converts valid locations to map pins, filters by query, tracks selected pin/camera, and retries errors. `MapPin.matches` checks search text. |
| `SavedHomesViewModel` | Combines local favorite IDs with property data and supports refresh/removal. |
| `MessagesViewModel` | Loads announcements and preserves the last successful content if refresh fails. |
| `OwnerContactViewModel.load` | Avoids unnecessary duplicate requests and only asks for contact data when the screen says the user may access it; Worker still makes the real authorization decision. |
| `AuthViewModel` | Bridges shared auth/session operations to navigation/profile/verification UI. |

### Compose screen and component files

Composable functions primarily render state and call supplied callbacks. Small composables are visual building blocks; they generally do not make network requests. The principal file-level responsibilities are:

| Files | What their composables render |
|---|---|
| `WelcomeScreen`, `LoginScreen`, `CreateAccountScreen` | Entry, sign-in, and registration forms. Input events call auth ViewModels; success flows return to role-aware navigation. |
| `HomeScreen` | Search/filter header, property cards, category chips, and discovery state. `DiscoveryCard`, `CategoryChip`, `PropertySpecItem`, and `VerifiedBadge` are reusable pieces. |
| `PropertyDetailScreen`, `ReviewsSection` | Listing information, photos, owner contact, booking actions, and review list/summary. `PropertyDetailViewModel` owns data and actions. |
| `MyBookingsScreen` | Booking cards, status/cancel actions, receipts and review dialog. `BookingCard`, `ReceiptDialog`, payment banners, and `RatingDialog` are presentation helpers. |
| `CheckoutScreen` | Property summary, date selectors, estimated cost breakdown, security labels, and payment-return/status panels. Checkout side effects are delegated to `CheckoutViewModel`. |
| `MembershipScreen` | Explains that renter access is free. The former payment banner was removed. |
| `OwnerDashboardScreen`, `MyListingsScreen`, `AddPropertyScreen` | Owner metrics, listing cards/actions, and listing form. `PropertyLocationPicker` handles map/geocoding selection; payment subdirectory renders listing-fee state/dialogs. |
| `MapScreen`, `OsmMapSupport` | Search, selected property card, map pins and lifecycle. `rememberOsmMapView`, `BindOsmMapLifecycle`, `OsmAttribution`, and marker synchronization bridge osmdroid with Compose lifecycle. |
| `SavedHomesScreen` | Locally saved listing cards and empty/loading/error state. |
| `MessagesScreen`, `ChatScreen` | Announcement list and chat UI respectively. These are distinct; announcement API wiring does not imply a complete real-time chat backend. |
| `IdentityVerificationScreen`, `VerificationStatusScreen`, `VerificationComponents` | Document selection, submission status, and reusable verification cards/timeline. `createCameraUri` and `launchCameraCapture` manage camera capture. |
| `ProfileScreen`, `EditProfileScreen`, `PaymentMethodsScreen`, `AboutSupportScreen` | Account summary, edit form, payment method info and support content. |
| `PriceAlertsScreen`, `PlaceholderScreens` | Alert presentation and routes that deliberately remain placeholders. |
| `RentEasyBottomNav`, `OfflineBanner`, `RentEasyImage`, `IntentUtils` | Shared navigation, connectivity message, image/fallback rendering, and external phone/share intents. `IntentUtils.propertyWebLink/propertyAppLink` build links; `dial` launches phone UI; `shareProperty` prepares a share intent; `buildShareMessage` formats share text; `startExternalActivity` handles unavailable activities safely. |
| `ui/theme` | `RentEasyTheme` applies Material color/type schemes and system bar appearance. `ThemeController.initialize/toggle` holds the selected light/dark setting. Color and typography files are token definitions. |

## Cloudflare Worker modules

Every protected handler is called from `server/src/index.ts`. The router authenticates before dispatch unless the route is public. Handlers still validate the resource owner and state because service-account Firestore calls bypass Firestore Rules.

### Router, auth, errors, and data access

| File/function | Responsibility |
|---|---|
| `index.ts:buildRoutes` | Builds method/path/handler registrations, including public health/admin shell and protected APIs. |
| `index.ts:routeRequest` | Normalizes a request path, matches method/route, verifies auth where needed, decodes parameters, invokes handler, and adds request ID metadata. |
| `makeRequestId`, `withRequestId`, `decodeParam`, `normalizePath`, `notFoundResponse`, `methodNotAllowedResponse` | Router helpers for trace IDs, safe route parsing, normalized paths, 404s, and 405s. |
| `auth.ts` | Token/JWK helpers fetch and cache Firebase public keys; token verification checks signature and claims (issuer, project audience, expiry and subject) before returning `AuthContext`. |
| `firebase.ts` | Service account parsing, key import and OAuth token mint/cache helpers enable authenticated Firestore REST access. Value conversion helpers serialize/deserialize Firestore types. `FirestoreClient` wraps document reads, queries, creates, patches, deletes, and transactions/batches used by handlers. `createFirestoreClient` constructs it; `firestoreFieldsForTest` exposes serialization for unit tests. |
| `firebaseAuth.ts` | Firebase Auth REST operations support admin session/account flows. |
| `errors.ts` | `WorkerError` subclasses represent auth, validation, not-found, upload and upstream failures. `toApiError`, `successEnvelope`, `failureEnvelope`, `jsonResponse`, and `errorResponse` produce the shared `{ok,data,error}` response format. |
| `types.ts` | Declares environment bindings, auth/API envelopes, media requests, admin records, audit records and shared handler data types. |
| `chapa.ts` | Creates/verifies Chapa transactions, normalizes provider responses, and validates webhook signatures/transaction facts for payment handlers. |
| `supabase.ts` | Creates the service-role Supabase client and checks safe bucket/object-key operations. |

### Worker domain handlers

| Module/handlers | Workflow |
|---|---|
| `payments.ts` | `handlePaymentIntent` validates renter/property/dates, computes server-side amount, writes a pending ledger record, and creates hosted checkout. `verifyAndApplyPayment` reconciles provider status and updates booking/payment once. `handleChapaWebhook` verifies webhook authenticity and transaction status before using the same reconciliation path. `handleGetPayment` serves an owner-checked status for app polling. Helpers validate JSON/IDs/dates/amounts, map provider statuses, format response data, verify HMAC in constant-time, and extract webhook transaction refs. |
| `listingFees.ts` | `computeInitialListingFee` calculates initial fee. `computePriceAdjustment` calculates fee difference/refund for a price change. `computeCancellationRefund` computes the remaining refundable fee. Constants define rate, currency, bounds and provider amount scaling. |
| `listingPayments.ts` | `handleListingPaymentIntent` starts an owner listing-fee payment. `handleListingPriceAdjustment` validates and applies a price change with corresponding fee settlement. `verifyAndApplyListingPayment` verifies provider state and activates the paid fee transition. `handleGetListingPayment` returns owner-scoped status. Private validators parse IDs, amounts, URL/body and ownership. |
| `listingLifecycle.ts` | `handleCancelListing` checks ownership/status and records cancellation/refund lifecycle effects. `handleResubmitListing` permits eligible changed listings to return to review. Helpers validate IDs, load ownership and create audit/ledger IDs. |
| `freeBookings.ts` | `handleCreateBookingRequest` validates renter eligibility, listing visibility, ownership and dates, computes price server-side, then writes a pending booking request. |
| `bookingStatus.ts` | `handleBookingStatus` checks actor, current state, valid transition, overlap rules, property state, and notification behavior before applying a booking transition. |
| `membership.ts` | `handleMembershipIntent` returns HTTP 410 and explains that membership is free. Status/webhook handlers remain to reconcile older payment references. Current booking, messaging, and contact access do not inspect membership fields. |
| `ownerContact.ts` | `handleGetOwnerContact` checks that the caller is signed in and the target profile is an owner before returning private phone data. |
| `reviews.ts` | `handleSubmitReview` checks booking ownership/completion/property/rating/duplicate conditions, creates the review and updates aggregate rating. Admin deletion removes a review and recomputes the summary. |
| `media.ts` | Upload URL handlers validate kind/slot/owner, MIME and size and issue generated signed object keys. Finalize handlers verify the uploaded object and persist the right public metadata or private verification key. Helper functions validate paths and image/object constraints. |
| `fcm.ts` | Builds/sends FCM requests and handles outbox/test notification operations. Notification writes follow trusted server-side identity. |
| `migration.ts` | Handles authorized legacy-media migration requests and records migrated object references. |

### Worker admin feature

`admin.ts` and `admin/index.ts` connect admin route handlers. `admin/common.ts` contains `requireAdmin`, user/JSON/field parsing, safe image handling, decision/status parsing, and audit-write helpers. `admin/session.ts` returns the checked admin session. `admin/users.ts` maps/filter/searches user records and changes account status. `admin/verifications.ts` lists verification requests, validates private object keys, creates short-lived document URLs, and records document-view audit events; its decision handler applies admin review. `admin/properties.ts` lists/reviews listings and validates state decisions. `admin/listingReview.ts` applies listing review actions. `admin/messages.ts` validates/sends admin announcements and lists them for admin/user views.

The browser UI is assembled by `admin/page.ts` from `markup.ts`, `styles.ts`, and `client*.ts` string modules. Browser functions collect input, call the Worker admin APIs, update tables/dialogs, and display results. The older top-level `adminPage.ts`, `adminUsers.ts`, `adminProperties.ts`, `adminVerifications.ts`, and related files are compatibility/older implementations; route imports show which version is active.

## End-to-end workflows to trace

### Sign-in and role routing

1. `LoginScreen` collects credentials and invokes `LoginViewModel`.
2. `FirebaseAuthRepository.signIn` authenticates and publishes the user/profile state.
3. `RentEasyNavGraph` observes that state and routes owners to the owner dashboard and renters to Home.
4. `MainActivity` uses the route and role to decide which bottom navigation is visible.

### Find and save a home

1. `HomeViewModel` observes `PropertyRepository.getProperties`.
2. `FirebasePropertyRepository` listens to Firestore, maps each document with `PropertyDto`, filters visibility, and updates Room.
3. Search/category state filters the received list locally.
4. `HomeScreen` renders cards; a card opens the `PropertyDetail` route with a property ID.
5. Favorite action goes through `FavoritesManager` and `FavoriteDao`; saved homes combine favorite IDs with property data.

### Create and publish a listing

1. Owner fills `AddPropertyScreen`; every edit calls an `AddPropertyViewModel.update*` method.
2. Photo upload passes through `WorkerMediaUploader` (signed URL, direct storage PUT, finalize).
3. Location picker returns coordinates/precision. `EthiopiaGeo.resolve` prevents invalid coordinates and identifies approximate centroid fallbacks.
4. `submitProperty` validates form and stores a listing draft/pending record.
5. `startListingPayment` asks `WorkerListingPaymentRepository` for an intent; Worker validates ownership and fee amount.
6. Hosted checkout is opened; the app polls Worker payment status. Only verified payment advances the listing to admin review.

### Renter booking payment

1. `CheckoutViewModel.startCheckout` validates selected dates and requests a Worker intent.
2. Worker recalculates amount from listing and date values, writes pending payment state, and calls Chapa.
3. App stores pending transaction context and opens the provider URL in a Custom Tab.
4. `renteasy://payment/return` resumes the app, but the link itself does not prove payment.
5. The ViewModel calls `GET /payments/{txRef}` until Worker returns a terminal state or timeout.
6. Worker verifies Chapa/webhook facts and applies the booking/payment transition idempotently.

### Review and booking status

The Android UI checks whether a renter’s booking is completed and not already reviewed. The Worker repeats those checks, creates the review, and updates the aggregate. For booking changes, Android sends the requested status to the Worker; the Worker checks actor/state/overlap and updates both booking and related property/notification state. In both flows, client state is presentation only.

## How to use source links while learning

The Markdown file map in `CODEBASE_GUIDE.md` lists every production source file by layer. In Android Studio, open the file and use **Navigate to Declaration** to follow an interface implementation; use **Find Usages** on an action method to find its screen event. For a backend endpoint, search the route in `server/src/index.ts`, jump to the registered handler, and then follow its Firestore/Chapa/Supabase calls. Tests under `app/src/test`, `app/src/androidTest`, and `tests/` show expected behavior for covered contracts and rules.

Read [CODEBASE_GUIDE.md](CODEBASE_GUIDE.md) for the data/security model, route list, implementation cautions, and more detailed domain explanations. Read [docs/API_CONTRACT_B5.md](docs/API_CONTRACT_B5.md) beside Worker handlers when you need exact request and response JSON.

## Implementation excerpts

These excerpts show what the function descriptions refer to. They come from the current source; some are shortened for readability. Follow the source link for the complete function and its callers.

### `BookingDto`: wire values become app values

Source: [`BookingDto.kt`](app/src/main/java/com/renteasy/app/data/dto/BookingDto.kt#L26)

```kotlin
data class BookingDto(
    val id: String = "",
    val propertyId: String = "",
    val propertyTitle: String = "",
    val propertyImageUrl: String = "",
    val userId: String = "",
    val ownerId: String = "",
    val startDate: Long = 0L,
    val endDate: Long = 0L,
    val totalPrice: Int = 0,
    val numberOfDays: Int = 1,
    val stayAmount: Int = 0,
    val serviceFee: Int = 0,
    val status: String = "PENDING",
    val paymentStatus: String = "UNPAID",
    val statusUpdatedBy: String = "",
    val createdAt: Long = 0L
) {
    /** Worker-created bookings are never written from the client; this DTO is read-only. */
    fun toDomain(): Booking = Booking(
        id = id,
        propertyId = propertyId,
        propertyTitle = propertyTitle,
        propertyImageUrl = propertyImageUrl,
        userId = userId,
        ownerId = ownerId,
        startDate = startDate,
        endDate = endDate,
        totalPrice = totalPrice,
        numberOfDays = numberOfDays.coerceAtLeast(1),
        stayAmount = stayAmount,
        serviceFee = serviceFee,
        status = try { BookingStatus.valueOf(status) } catch (e: Exception) { BookingStatus.PENDING },
        paymentStatus = PaymentStatus.fromServer(paymentStatus),
        statusUpdatedBy = statusUpdatedBy,
        createdAt = createdAt
    )
}

/** Client request for a trusted booking status transition. */
data class UpdateBookingStatusRequest(val status: String)

/** Worker response for a booking status transition. */
data class BookingStatusData(
    val id: String? = null,
    val status: String? = null,
    val updatedAt: String? = null
)
```

Most fields are copied directly. `coerceAtLeast(1)` protects the domain model from a zero or negative stay length. An unrecognized booking state falls back to `PENDING`; payment state uses its own tolerant mapper. This is why the UI can work with typed enums instead of raw Firestore strings.

### `FavoriteDao`: SQL annotations are the Room implementation

Source: [`FavoriteDao.kt`](app/src/main/java/com/renteasy/app/data/local/FavoriteDao.kt#L10)

```kotlin
@Dao
interface FavoriteDao {

    @Query("SELECT propertyId FROM favorites WHERE userId = :userId ORDER BY createdAt DESC")
    fun observeIds(userId: String): Flow<List<String>>

    @Query("SELECT * FROM favorites WHERE userId = :userId ORDER BY createdAt DESC")
    suspend fun getAll(userId: String): List<FavoriteEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM favorites WHERE propertyId = :propertyId AND userId = :userId)")
    suspend fun isFavorite(userId: String, propertyId: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(favorite: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE propertyId = :propertyId AND userId = :userId")
    suspend fun delete(userId: String, propertyId: String)

    @Query("DELETE FROM favorites WHERE userId = :userId")
    suspend fun clearForUser(userId: String)

    @Query("DELETE FROM favorites")
    suspend fun clearAll()

    @Query("SELECT COUNT(*) FROM favorites")
    suspend fun count(): Int
}
```

These functions have no Kotlin body because Room generates it. The annotations provide the actual query: `observeIds` is reactive, `isFavorite` returns whether the user/property pair exists, `insert` replaces a conflicting row, and `delete` removes only that user’s row for that property. The user ID in every query keeps different users’ favorite lists separate.

### `AppDatabase`: database declaration and migration

Source: [`AppDatabase.kt`](app/src/main/java/com/renteasy/app/data/local/AppDatabase.kt#L20)

```kotlin
@Database(
    entities = [PropertyEntity::class, FavoriteEntity::class],
    version = 2,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun propertyDao(): PropertyDao
    abstract fun favoriteDao(): FavoriteDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "ALTER TABLE properties ADD COLUMN averageRating REAL NOT NULL DEFAULT 0"
                )
                database.execSQL(
                    "ALTER TABLE properties ADD COLUMN reviewCount INTEGER NOT NULL DEFAULT 0"
                )
            }
        }
    }
}
```

Room runs this when an existing version 1 database opens under version 2. It adds the two review aggregate columns to cached properties and assigns defaults so existing rows remain valid. The migration changes the existing table in place instead of deleting the user’s cache.

### `MediaUrls`: classify media strings before choosing a loading path

Source: [`MediaUrls.kt`](app/src/main/java/com/renteasy/app/data/image/MediaUrls.kt#L10)

```kotlin
object MediaUrls {
    fun isRemoteUrl(value: String): Boolean =
        value.startsWith("https://", ignoreCase = true) ||
            value.startsWith("http://", ignoreCase = true)

    fun isLocalUri(value: String): Boolean =
        value.startsWith("content://", ignoreCase = true) ||
            value.startsWith("file://", ignoreCase = true) ||
            value.startsWith("file:/", ignoreCase = true)
}
```

These are format checks, not network checks: `isRemoteUrl` does not verify that a server is reachable, and `isLocalUri` does not open the file. Callers use the result to distinguish a URL Coil can load from a device URI that needs local access. Legacy Base64 data is intentionally neither category.

### `CheckoutViewModel.startCheckout`: validate, request, persist, then expose checkout

Source: [`CheckoutViewModel.kt`](app/src/main/java/com/renteasy/app/ui/screens/checkout/CheckoutViewModel.kt#L291)

```kotlin
fun startCheckout() {
    val state = _uiState.value
    if (!state.canEditBooking) return
    val property = state.property
    val user = state.user
    if (property == null || user == null) {
        _uiState.update {
            it.copy(phase = CheckoutPhase.IDLE, error = SIGN_IN_REQUIRED_MESSAGE, retryable = false)
        }
        return
    }
    if (!state.isOnline) {
        _uiState.update {
            it.copy(phase = CheckoutPhase.IDLE, error = OFFLINE_PAYMENT_MESSAGE, retryable = false)
        }
        return
    }
    if (state.endDate <= state.startDate) {
        _uiState.update {
            it.copy(phase = CheckoutPhase.IDLE, error = INVALID_DATES_MESSAGE, retryable = false)
        }
        return
    }

    viewModelScope.launch {
        _uiState.update {
            it.copy(
                phase = CheckoutPhase.CREATING_INTENT,
                txRef = null,
                bookingId = null,
                checkoutUrl = null,
                payment = null,
                error = null,
                retryable = false,
                reconciliationMessage = null
            )
        }
        when (val result = paymentRepository.createIntent(
            property.id, state.startDate, state.endDate, state.existingBookingId
        )) {
            is PaymentResult.Success -> {
                val intent = result.value
                pendingPaymentStore.save(
                    PendingPayment(
                        txRef = intent.txRef,
                        propertyId = property.id,
                        userId = user.id,
                        expectedAmount = if (intent.amount > 0) intent.amount else state.totalAmount,
                        currency = intent.currency,
                        createdAt = System.currentTimeMillis()
                    )
                )
                _uiState.update {
                    it.copy(
                        phase = CheckoutPhase.OPENING_CHECKOUT,
                        txRef = intent.txRef,
                        bookingId = intent.bookingId,
                        checkoutUrl = intent.checkoutUrl,
                        totalAmount = if (intent.amount > 0) intent.amount else it.totalAmount,
                        error = null,
                        retryable = false
                    )
                }
            }
            is PaymentResult.Failure -> {
                _uiState.update {
                    it.copy(
                        phase = CheckoutPhase.FAILED,
                        error = result.message,
                        retryable = result.retryable
                    )
                }
            }
        }
    }
}
```

The early returns guard the user, network and date preconditions before a request starts. The coroutine changes the visible phase to loading, then delegates intent creation to the repository. On success it saves enough transaction context to recover after leaving the app, and exposes the returned URL for the screen to open. On failure it puts the repository’s message and retry policy in screen state. The Worker still recalculates and verifies the actual amount; the client’s displayed estimate is not the authority.

For another function in the index, open its linked source line and read outward to its caller and its dependencies. For Room DAO methods, the SQL annotation is the implementation. For Compose callbacks, the implementation is usually split between the callback in the screen and the ViewModel method it invokes.
## Declared function index

This index names declared Kotlin and TypeScript functions (including private helpers and overrides) so you can locate a specific operation. Read each row with the module responsibility above; the source link opens the current implementation. Browser functions embedded inside admin template strings are described with the admin UI module.

### `app/src/main/java/com/renteasy/app/MainActivity.kt`

- [`onNewIntent`](app/src/main/java/com/renteasy/app/MainActivity.kt#L41) — `override fun onNewIntent(intent: Intent)`
- [`onCreate`](app/src/main/java/com/renteasy/app/MainActivity.kt#L48) — `override fun onCreate(savedInstanceState: Bundle?)`

### `app/src/main/java/com/renteasy/app/RentEasyApp.kt`

- [`onCreate`](app/src/main/java/com/renteasy/app/RentEasyApp.kt#L25) — `override fun onCreate()`
- [`configureOsmDroid`](app/src/main/java/com/renteasy/app/RentEasyApp.kt#L34) — `private fun configureOsmDroid()`
- [`newImageLoader`](app/src/main/java/com/renteasy/app/RentEasyApp.kt#L56) — `override fun newImageLoader(): ImageLoader`

### `app/src/main/java/com/renteasy/app/data/FavoritesManager.kt`

- [`toggleFavorite`](app/src/main/java/com/renteasy/app/data/FavoritesManager.kt#L68) — `suspend fun toggleFavorite(propertyId: String)`

### `app/src/main/java/com/renteasy/app/data/api/BookingStatusApi.kt`

- [`updateStatus`](app/src/main/java/com/renteasy/app/data/api/BookingStatusApi.kt#L15) — `suspend fun updateStatus(`

### `app/src/main/java/com/renteasy/app/data/api/ListingPaymentApi.kt`

- [`createListingPaymentIntent`](app/src/main/java/com/renteasy/app/data/api/ListingPaymentApi.kt#L23) — `suspend fun createListingPaymentIntent(`
- [`getListingPaymentStatus`](app/src/main/java/com/renteasy/app/data/api/ListingPaymentApi.kt#L29) — `suspend fun getListingPaymentStatus(`
- [`adjustListingPrice`](app/src/main/java/com/renteasy/app/data/api/ListingPaymentApi.kt#L35) — `suspend fun adjustListingPrice(`
- [`cancelListing`](app/src/main/java/com/renteasy/app/data/api/ListingPaymentApi.kt#L42) — `suspend fun cancelListing(`
- [`resubmitListing`](app/src/main/java/com/renteasy/app/data/api/ListingPaymentApi.kt#L48) — `suspend fun resubmitListing(`
- [`createFreeBookingRequest`](app/src/main/java/com/renteasy/app/data/api/ListingPaymentApi.kt#L54) — `suspend fun createFreeBookingRequest(`

### `app/src/main/java/com/renteasy/app/data/api/MediaApi.kt`

- [`createMediaUploadUrl`](app/src/main/java/com/renteasy/app/data/api/MediaApi.kt#L19) — `suspend fun createMediaUploadUrl(`
- [`finalizeMedia`](app/src/main/java/com/renteasy/app/data/api/MediaApi.kt#L25) — `suspend fun finalizeMedia(`
- [`createVerificationUploadUrl`](app/src/main/java/com/renteasy/app/data/api/MediaApi.kt#L31) — `suspend fun createVerificationUploadUrl(`
- [`finalizeVerification`](app/src/main/java/com/renteasy/app/data/api/MediaApi.kt#L37) — `suspend fun finalizeVerification(`

### `app/src/main/java/com/renteasy/app/data/api/MessagesApi.kt`

- [`getMyMessages`](app/src/main/java/com/renteasy/app/data/api/MessagesApi.kt#L10) — `suspend fun getMyMessages(`

### `app/src/main/java/com/renteasy/app/data/api/OwnerContactApi.kt`

- [`getOwnerContact`](app/src/main/java/com/renteasy/app/data/api/OwnerContactApi.kt#L13) — `suspend fun getOwnerContact(`

### `app/src/main/java/com/renteasy/app/data/api/PaymentApi.kt`

- [`createIntent`](app/src/main/java/com/renteasy/app/data/api/PaymentApi.kt#L17) — `suspend fun createIntent(`
- [`getPayment`](app/src/main/java/com/renteasy/app/data/api/PaymentApi.kt#L23) — `suspend fun getPayment(`

### `app/src/main/java/com/renteasy/app/data/api/ReviewApi.kt`

- [`submitReview`](app/src/main/java/com/renteasy/app/data/api/ReviewApi.kt#L14) — `suspend fun submitReview(`

### `app/src/main/java/com/renteasy/app/data/api/SupportEmailSender.kt`

- [`sendEmail`](app/src/main/java/com/renteasy/app/data/api/SupportEmailSender.kt#L19) — `suspend fun sendEmail(`

### `app/src/main/java/com/renteasy/app/data/dto/BookingDto.kt`

- [`toDomain`](app/src/main/java/com/renteasy/app/data/dto/BookingDto.kt#L26) — `fun toDomain(): Booking`

### `app/src/main/java/com/renteasy/app/data/dto/PropertyDto.kt`

- [`toDomain`](app/src/main/java/com/renteasy/app/data/dto/PropertyDto.kt#L40) — `fun toDomain(): Property`
- [`fromDomain`](app/src/main/java/com/renteasy/app/data/dto/PropertyDto.kt#L77) — `fun fromDomain(p: Property)`
- [`toDomain`](app/src/main/java/com/renteasy/app/data/dto/PropertyDto.kt#L119) — `fun toDomain(): Amenity`
- [`fromDomain`](app/src/main/java/com/renteasy/app/data/dto/PropertyDto.kt#L124) — `fun fromDomain(a: Amenity)`

### `app/src/main/java/com/renteasy/app/data/dto/ReviewDto.kt`

- [`toCreatedReview`](app/src/main/java/com/renteasy/app/data/dto/ReviewDto.kt#L53) — `fun toCreatedReview(request: SubmitReviewRequest): Review?`
- [`mapReviewDocument`](app/src/main/java/com/renteasy/app/data/dto/ReviewDto.kt#L86) — `internal fun mapReviewDocument(`
- [`parseReviewTimestamp`](app/src/main/java/com/renteasy/app/data/dto/ReviewDto.kt#L122) — `internal fun parseReviewTimestamp(value: Any?): Long?`
- [`parseIsoTimestamp`](app/src/main/java/com/renteasy/app/data/dto/ReviewDto.kt#L146) — `private fun parseIsoTimestamp(raw: String): Long?`

### `app/src/main/java/com/renteasy/app/data/image/MediaUrls.kt`

- [`isRemoteUrl`](app/src/main/java/com/renteasy/app/data/image/MediaUrls.kt#L10) — `fun isRemoteUrl(value: String): Boolean =`
- [`isLocalUri`](app/src/main/java/com/renteasy/app/data/image/MediaUrls.kt#L14) — `fun isLocalUri(value: String): Boolean =`

### `app/src/main/java/com/renteasy/app/data/local/AppDatabase.kt`

- [`propertyDao`](app/src/main/java/com/renteasy/app/data/local/AppDatabase.kt#L14) — `abstract fun propertyDao(): PropertyDao`
- [`favoriteDao`](app/src/main/java/com/renteasy/app/data/local/AppDatabase.kt#L15) — `abstract fun favoriteDao(): FavoriteDao`
- [`migrate`](app/src/main/java/com/renteasy/app/data/local/AppDatabase.kt#L20) — `override fun migrate(database: SupportSQLiteDatabase)`

### `app/src/main/java/com/renteasy/app/data/local/FavoriteDao.kt`

- [`observeIds`](app/src/main/java/com/renteasy/app/data/local/FavoriteDao.kt#L13) — `fun observeIds(userId: String): Flow<List<String>>`
- [`getAll`](app/src/main/java/com/renteasy/app/data/local/FavoriteDao.kt#L16) — `suspend fun getAll(userId: String): List<FavoriteEntity>`
- [`isFavorite`](app/src/main/java/com/renteasy/app/data/local/FavoriteDao.kt#L19) — `suspend fun isFavorite(userId: String, propertyId: String): Boolean`
- [`insert`](app/src/main/java/com/renteasy/app/data/local/FavoriteDao.kt#L22) — `suspend fun insert(favorite: FavoriteEntity)`
- [`delete`](app/src/main/java/com/renteasy/app/data/local/FavoriteDao.kt#L25) — `suspend fun delete(userId: String, propertyId: String)`
- [`clearForUser`](app/src/main/java/com/renteasy/app/data/local/FavoriteDao.kt#L28) — `suspend fun clearForUser(userId: String)`
- [`clearAll`](app/src/main/java/com/renteasy/app/data/local/FavoriteDao.kt#L31) — `suspend fun clearAll()`
- [`count`](app/src/main/java/com/renteasy/app/data/local/FavoriteDao.kt#L34) — `suspend fun count(): Int`

### `app/src/main/java/com/renteasy/app/data/local/PropertyDao.kt`

- [`observeAll`](app/src/main/java/com/renteasy/app/data/local/PropertyDao.kt#L14) — `fun observeAll(): Flow<List<PropertyEntity>>`
- [`observeById`](app/src/main/java/com/renteasy/app/data/local/PropertyDao.kt#L17) — `fun observeById(id: String): Flow<PropertyEntity?>`
- [`getById`](app/src/main/java/com/renteasy/app/data/local/PropertyDao.kt#L20) — `suspend fun getById(id: String): PropertyEntity?`
- [`upsert`](app/src/main/java/com/renteasy/app/data/local/PropertyDao.kt#L23) — `suspend fun upsert(property: PropertyEntity)`
- [`upsertAll`](app/src/main/java/com/renteasy/app/data/local/PropertyDao.kt#L26) — `suspend fun upsertAll(properties: List<PropertyEntity>)`
- [`deleteMissing`](app/src/main/java/com/renteasy/app/data/local/PropertyDao.kt#L29) — `suspend fun deleteMissing(ids: List<String>)`
- [`deleteById`](app/src/main/java/com/renteasy/app/data/local/PropertyDao.kt#L32) — `suspend fun deleteById(id: String)`
- [`clear`](app/src/main/java/com/renteasy/app/data/local/PropertyDao.kt#L35) — `suspend fun clear()`
- [`count`](app/src/main/java/com/renteasy/app/data/local/PropertyDao.kt#L38) — `suspend fun count(): Int`
- [`lastCachedAt`](app/src/main/java/com/renteasy/app/data/local/PropertyDao.kt#L41) — `suspend fun lastCachedAt(): Long?`
- [`deleteOlderThan`](app/src/main/java/com/renteasy/app/data/local/PropertyDao.kt#L44) — `suspend fun deleteOlderThan(cutoff: Long)`
- [`trimTo`](app/src/main/java/com/renteasy/app/data/local/PropertyDao.kt#L51) — `suspend fun trimTo(maxEntries: Int)`
- [`evict`](app/src/main/java/com/renteasy/app/data/local/PropertyDao.kt#L55) — `suspend fun evict(cutoff: Long, maxEntries: Int)`
- [`replacePublicSnapshot`](app/src/main/java/com/renteasy/app/data/local/PropertyDao.kt#L65) — `suspend fun replacePublicSnapshot(`

### `app/src/main/java/com/renteasy/app/data/local/PropertyEntity.kt`

- [`toDomain`](app/src/main/java/com/renteasy/app/data/local/PropertyEntity.kt#L54) — `fun toDomain(): Property`
- [`fromDomain`](app/src/main/java/com/renteasy/app/data/local/PropertyEntity.kt#L101) — `fun fromDomain(property: Property, cachedAt: Long`

### `app/src/main/java/com/renteasy/app/data/network/IdTokenProvider.kt`

- [`idToken`](app/src/main/java/com/renteasy/app/data/network/IdTokenProvider.kt#L10) — `suspend fun idToken(forceRefresh: Boolean`
- [`idToken`](app/src/main/java/com/renteasy/app/data/network/IdTokenProvider.kt#L17) — `override suspend fun idToken(forceRefresh: Boolean): String?`

### `app/src/main/java/com/renteasy/app/data/network/NetworkMonitor.kt`

- [`onAvailable`](app/src/main/java/com/renteasy/app/data/network/NetworkMonitor.kt#L33) — `override fun onAvailable(network: Network)`
- [`onLost`](app/src/main/java/com/renteasy/app/data/network/NetworkMonitor.kt#L37) — `override fun onLost(network: Network)`
- [`onCapabilitiesChanged`](app/src/main/java/com/renteasy/app/data/network/NetworkMonitor.kt#L41) — `override fun onCapabilitiesChanged(`
- [`ConnectivityManager`](app/src/main/java/com/renteasy/app/data/network/NetworkMonitor.kt#L54) — `private fun ConnectivityManager.currentlyOnline(): Boolean`

### `app/src/main/java/com/renteasy/app/data/repository/FirebaseAuthRepository.kt`

- [`fetchUserDetails`](app/src/main/java/com/renteasy/app/data/repository/FirebaseAuthRepository.kt#L69) — `private fun fetchUserDetails(uid: String)`
- [`signIn`](app/src/main/java/com/renteasy/app/data/repository/FirebaseAuthRepository.kt#L105) — `override suspend fun signIn(email: String, password: String): Result<Unit>`
- [`signUp`](app/src/main/java/com/renteasy/app/data/repository/FirebaseAuthRepository.kt#L124) — `override suspend fun signUp(`
- [`sendVerificationEmailWithRetry`](app/src/main/java/com/renteasy/app/data/repository/FirebaseAuthRepository.kt#L180) — `private suspend fun sendVerificationEmailWithRetry(user: FirebaseUser)`
- [`signUpErrorMessage`](app/src/main/java/com/renteasy/app/data/repository/FirebaseAuthRepository.kt#L194) — `private fun signUpErrorMessage(error: Exception): String`
- [`sendPasswordResetEmail`](app/src/main/java/com/renteasy/app/data/repository/FirebaseAuthRepository.kt#L210) — `override suspend fun sendPasswordResetEmail(email: String): Result<Unit>`
- [`sendEmailVerification`](app/src/main/java/com/renteasy/app/data/repository/FirebaseAuthRepository.kt#L219) — `override suspend fun sendEmailVerification(): Result<Unit>`
- [`isEmailVerified`](app/src/main/java/com/renteasy/app/data/repository/FirebaseAuthRepository.kt#L228) — `override suspend fun isEmailVerified(): Boolean`
- [`signOut`](app/src/main/java/com/renteasy/app/data/repository/FirebaseAuthRepository.kt#L233) — `override suspend fun signOut()`
- [`updateProfile`](app/src/main/java/com/renteasy/app/data/repository/FirebaseAuthRepository.kt#L237) — `override suspend fun updateProfile(fullName: String, phone: String, location: String): Result<Unit>`
- [`uploadAvatar`](app/src/main/java/com/renteasy/app/data/repository/FirebaseAuthRepository.kt#L252) — `override suspend fun uploadAvatar(uri: String): Result<String>`
- [`updateVerificationLevel`](app/src/main/java/com/renteasy/app/data/repository/FirebaseAuthRepository.kt#L264) — `override suspend fun updateVerificationLevel(level: com.renteasy.app.domain.model.UserVerificationLevel): Result<Unit>`

### `app/src/main/java/com/renteasy/app/data/repository/FirebaseBookingRepository.kt`

- [`getBookingsByRenter`](app/src/main/java/com/renteasy/app/data/repository/FirebaseBookingRepository.kt#L21) — `override fun getBookingsByRenter(renterId: String): Flow<List<Booking>>`
- [`getBookingsByOwner`](app/src/main/java/com/renteasy/app/data/repository/FirebaseBookingRepository.kt#L43) — `override fun getBookingsByOwner(ownerId: String): Flow<List<Booking>>`
- [`getBookingById`](app/src/main/java/com/renteasy/app/data/repository/FirebaseBookingRepository.kt#L65) — `override fun getBookingById(id: String): Flow<Booking?>`
- [`updateBookingStatus`](app/src/main/java/com/renteasy/app/data/repository/FirebaseBookingRepository.kt#L93) — `override suspend fun updateBookingStatus(id: String, status: BookingStatus): Result<Unit>`

### `app/src/main/java/com/renteasy/app/data/repository/FirebaseOwnerContactRepository.kt`

- [`getOwnerPhone`](app/src/main/java/com/renteasy/app/data/repository/FirebaseOwnerContactRepository.kt#L27) — `override suspend fun getOwnerPhone(ownerId: String): Result<String?>`
- [`removeLegacyOwnerPhoneFields`](app/src/main/java/com/renteasy/app/data/repository/FirebaseOwnerContactRepository.kt#L50) — `override suspend fun removeLegacyOwnerPhoneFields(): Result<Int>`

### `app/src/main/java/com/renteasy/app/data/repository/FirebasePropertyRepository.kt`

- [`getProperties`](app/src/main/java/com/renteasy/app/data/repository/FirebasePropertyRepository.kt#L52) — `override fun getProperties(): Flow<List<Property>>`
- [`getPropertiesByStatus`](app/src/main/java/com/renteasy/app/data/repository/FirebasePropertyRepository.kt#L104) — `override fun getPropertiesByStatus(status: PropertyStatus): Flow<List<Property>>`
- [`getPropertyById`](app/src/main/java/com/renteasy/app/data/repository/FirebasePropertyRepository.kt#L129) — `override fun getPropertyById(id: String): Flow<Property?>`
- [`addProperty`](app/src/main/java/com/renteasy/app/data/repository/FirebasePropertyRepository.kt#L176) — `override suspend fun addProperty(property: Property): Result<Unit>`
- [`getPropertiesByOwner`](app/src/main/java/com/renteasy/app/data/repository/FirebasePropertyRepository.kt#L204) — `override fun getPropertiesByOwner(ownerId: String): Flow<List<Property>>`
- [`deleteProperty`](app/src/main/java/com/renteasy/app/data/repository/FirebasePropertyRepository.kt#L224) — `override suspend fun deleteProperty(id: String): Result<Unit>`
- [`updateProperty`](app/src/main/java/com/renteasy/app/data/repository/FirebasePropertyRepository.kt#L234) — `override suspend fun updateProperty(property: Property): Result<Unit>`
- [`Property`](app/src/main/java/com/renteasy/app/data/repository/FirebasePropertyRepository.kt#L256) — `private fun Property.isPubliclyVisible(): Boolean =`
- [`PropertyEntity`](app/src/main/java/com/renteasy/app/data/repository/FirebasePropertyRepository.kt#L260) — `private fun PropertyEntity.toPublicDomainOrNull(): Property? =`
- [`recordNetworkSync`](app/src/main/java/com/renteasy/app/data/repository/FirebasePropertyRepository.kt#L263) — `private fun recordNetworkSync(fromCache: Boolean)`
- [`persistPublicSnapshot`](app/src/main/java/com/renteasy/app/data/repository/FirebasePropertyRepository.kt#L270) — `private suspend fun persistPublicSnapshot(properties: List<Property>)`
- [`cacheProperty`](app/src/main/java/com/renteasy/app/data/repository/FirebasePropertyRepository.kt#L287) — `private suspend fun cacheProperty(id: String, property: Property?)`
- [`refreshCachedProperty`](app/src/main/java/com/renteasy/app/data/repository/FirebasePropertyRepository.kt#L302) — `private suspend fun refreshCachedProperty(id: String)`

### `app/src/main/java/com/renteasy/app/data/repository/WorkerBookingStatusClient.kt`

- [`updateStatus`](app/src/main/java/com/renteasy/app/data/repository/WorkerBookingStatusClient.kt#L23) — `suspend fun updateStatus(id: String, status: BookingStatus): Result<Unit>`
- [`bookingStatusHttpMessage`](app/src/main/java/com/renteasy/app/data/repository/WorkerBookingStatusClient.kt#L70) — `private fun bookingStatusHttpMessage(code: Int): String`

### `app/src/main/java/com/renteasy/app/data/repository/WorkerListingPaymentRepository.kt`

- [`previewListingFee`](app/src/main/java/com/renteasy/app/data/repository/WorkerListingPaymentRepository.kt#L28) — `fun previewListingFee(pricePerMonth: Int): Int`
- [`createInitialPaymentIntent`](app/src/main/java/com/renteasy/app/data/repository/WorkerListingPaymentRepository.kt#L33) — `suspend fun createInitialPaymentIntent(propertyId: String): Result<ListingPaymentIntentDto> =`
- [`verifyPayment`](app/src/main/java/com/renteasy/app/data/repository/WorkerListingPaymentRepository.kt#L45) — `suspend fun verifyPayment(txRef: String): Result<ListingPaymentStatusDto> =`
- [`adjustPrice`](app/src/main/java/com/renteasy/app/data/repository/WorkerListingPaymentRepository.kt#L57) — `suspend fun adjustPrice(propertyId: String, newPrice: Int): Result<PriceAdjustmentDto> =`
- [`cancelListing`](app/src/main/java/com/renteasy/app/data/repository/WorkerListingPaymentRepository.kt#L71) — `suspend fun cancelListing(propertyId: String): Result<CancelListingDto> =`
- [`resubmitListing`](app/src/main/java/com/renteasy/app/data/repository/WorkerListingPaymentRepository.kt#L83) — `suspend fun resubmitListing(propertyId: String): Result<ResubmitListingDto> =`
- [`sendFreeBookingRequest`](app/src/main/java/com/renteasy/app/data/repository/WorkerListingPaymentRepository.kt#L95) — `suspend fun sendFreeBookingRequest(`
- [`requireBearerToken`](app/src/main/java/com/renteasy/app/data/repository/WorkerListingPaymentRepository.kt#L116) — `private suspend fun requireBearerToken(): String`

### `app/src/main/java/com/renteasy/app/data/repository/WorkerMediaUploader.kt`

- [`uploadAvatar`](app/src/main/java/com/renteasy/app/data/repository/WorkerMediaUploader.kt#L43) — `suspend fun uploadAvatar(uriString: String): String`
- [`uploadPropertyPhoto`](app/src/main/java/com/renteasy/app/data/repository/WorkerMediaUploader.kt#L80) — `suspend fun uploadPropertyPhoto(propertyId: String, uriString: String): String =`
- [`uploadVerificationDocument`](app/src/main/java/com/renteasy/app/data/repository/WorkerMediaUploader.kt#L118) — `suspend fun uploadVerificationDocument(slot: String, uri: Uri): String =`
- [`requireBearerToken`](app/src/main/java/com/renteasy/app/data/repository/WorkerMediaUploader.kt#L151) — `private suspend fun requireBearerToken(): String`
- [`putBytes`](app/src/main/java/com/renteasy/app/data/repository/WorkerMediaUploader.kt#L157) — `private fun putBytes(uploadUrl: String, bytes: ByteArray, contentType: String)`
- [`prepareImagePayload`](app/src/main/java/com/renteasy/app/data/repository/WorkerMediaUploader.kt#L173) — `private fun prepareImagePayload(`
- [`calculateInSampleSize`](app/src/main/java/com/renteasy/app/data/repository/WorkerMediaUploader.kt#L226) — `private fun calculateInSampleSize(width: Int, height: Int, maxDimension: Int): Int`

### `app/src/main/java/com/renteasy/app/data/repository/WorkerMessagesRepository.kt`

- [`getMyMessages`](app/src/main/java/com/renteasy/app/data/repository/WorkerMessagesRepository.kt#L14) — `suspend fun getMyMessages(): Result<List<AdminMessageDto>>`

### `app/src/main/java/com/renteasy/app/data/repository/WorkerPaymentRepository.kt`

- [`createIntent`](app/src/main/java/com/renteasy/app/data/repository/WorkerPaymentRepository.kt#L40) — `override suspend fun createIntent(`
- [`getPayment`](app/src/main/java/com/renteasy/app/data/repository/WorkerPaymentRepository.kt#L71) — `override suspend fun getPayment(txRef: String): PaymentResult<Payment>`
- [`bearerToken`](app/src/main/java/com/renteasy/app/data/repository/WorkerPaymentRepository.kt#L85) — `private suspend fun bearerToken(): String?`
- [`mapIntent`](app/src/main/java/com/renteasy/app/data/repository/WorkerPaymentRepository.kt#L133) — `private fun mapIntent(dto: PaymentIntentDto): PaymentResult<PaymentIntent>`
- [`mapPayment`](app/src/main/java/com/renteasy/app/data/repository/WorkerPaymentRepository.kt#L161) — `private fun mapPayment(dto: PaymentDto, requestedTxRef: String): PaymentResult<Payment>`
- [`httpFailure`](app/src/main/java/com/renteasy/app/data/repository/WorkerPaymentRepository.kt#L192) — `private fun httpFailure(e: HttpException): PaymentResult.Failure`
- [`parseErrorEnvelope`](app/src/main/java/com/renteasy/app/data/repository/WorkerPaymentRepository.kt#L218) — `private fun parseErrorEnvelope(e: HttpException): com.renteasy.app.data.dto.ApiError?`
- [`invalidResponse`](app/src/main/java/com/renteasy/app/data/repository/WorkerPaymentRepository.kt#L228) — `private fun invalidResponse(): PaymentResult.Failure`
- [`formatPaymentDate`](app/src/main/java/com/renteasy/app/data/repository/WorkerPaymentRepository.kt#L243) — `internal fun formatPaymentDate(epochMillis: Long): String`

### `app/src/main/java/com/renteasy/app/data/repository/WorkerReviewClient.kt`

- [`submitReview`](app/src/main/java/com/renteasy/app/data/repository/WorkerReviewClient.kt#L32) — `suspend fun submitReview(`
- [`bearerToken`](app/src/main/java/com/renteasy/app/data/repository/WorkerReviewClient.kt#L97) — `private suspend fun bearerToken(): String?`
- [`envelopeFailure`](app/src/main/java/com/renteasy/app/data/repository/WorkerReviewClient.kt#L108) — `private fun envelopeFailure(error: ApiError?): ReviewResult.Failure`
- [`httpFailure`](app/src/main/java/com/renteasy/app/data/repository/WorkerReviewClient.kt#L121) — `private fun httpFailure(e: HttpException): ReviewResult.Failure`
- [`parseErrorEnvelope`](app/src/main/java/com/renteasy/app/data/repository/WorkerReviewClient.kt#L155) — `private fun parseErrorEnvelope(e: HttpException): ApiError?`
- [`duplicateFailure`](app/src/main/java/com/renteasy/app/data/repository/WorkerReviewClient.kt#L165) — `private fun duplicateFailure(httpStatus: Int?`
- [`invalidResponse`](app/src/main/java/com/renteasy/app/data/repository/WorkerReviewClient.kt#L173) — `private fun invalidResponse(): ReviewResult.Failure`
- [`isDuplicateCode`](app/src/main/java/com/renteasy/app/data/repository/WorkerReviewClient.kt#L179) — `private fun isDuplicateCode(code: String): Boolean =`

### `app/src/main/java/com/renteasy/app/data/repository/WorkerReviewRepository.kt`

- [`submitReview`](app/src/main/java/com/renteasy/app/data/repository/WorkerReviewRepository.kt#L36) — `override suspend fun submitReview(`
- [`observeReviews`](app/src/main/java/com/renteasy/app/data/repository/WorkerReviewRepository.kt#L43) — `override fun observeReviews(propertyId: String, limit: Int): Flow<ReviewPage>`
- [`observeRatingSummary`](app/src/main/java/com/renteasy/app/data/repository/WorkerReviewRepository.kt#L86) — `override fun observeRatingSummary(propertyId: String): Flow<RatingSummary?>`
- [`getAverageRating`](app/src/main/java/com/renteasy/app/data/repository/WorkerReviewRepository.kt#L119) — `override suspend fun getAverageRating(propertyId: String): ReviewResult<RatingSummary>`
- [`getReviewedBookingIds`](app/src/main/java/com/renteasy/app/data/repository/WorkerReviewRepository.kt#L149) — `override suspend fun getReviewedBookingIds(`

### `app/src/main/java/com/renteasy/app/data/session/PendingPaymentStore.kt`

- [`get`](app/src/main/java/com/renteasy/app/data/session/PendingPaymentStore.kt#L22) — `fun get(): PendingPayment?`
- [`save`](app/src/main/java/com/renteasy/app/data/session/PendingPaymentStore.kt#L23) — `fun save(pending: PendingPayment)`
- [`clear`](app/src/main/java/com/renteasy/app/data/session/PendingPaymentStore.kt#L24) — `fun clear()`
- [`get`](app/src/main/java/com/renteasy/app/data/session/PendingPaymentStore.kt#L34) — `override fun get(): PendingPayment?`
- [`save`](app/src/main/java/com/renteasy/app/data/session/PendingPaymentStore.kt#L48) — `override fun save(pending: PendingPayment)`
- [`clear`](app/src/main/java/com/renteasy/app/data/session/PendingPaymentStore.kt#L59) — `override fun clear()`

### `app/src/main/java/com/renteasy/app/di/AppModule.kt`

- [`bindAuthRepository`](app/src/main/java/com/renteasy/app/di/AppModule.kt#L43) — `abstract fun bindAuthRepository(`
- [`bindPropertyRepository`](app/src/main/java/com/renteasy/app/di/AppModule.kt#L49) — `abstract fun bindPropertyRepository(`
- [`bindBookingRepository`](app/src/main/java/com/renteasy/app/di/AppModule.kt#L55) — `abstract fun bindBookingRepository(`
- [`bindOwnerContactRepository`](app/src/main/java/com/renteasy/app/di/AppModule.kt#L61) — `abstract fun bindOwnerContactRepository(`
- [`bindSessionProvider`](app/src/main/java/com/renteasy/app/di/AppModule.kt#L67) — `abstract fun bindSessionProvider(`
- [`bindNetworkMonitor`](app/src/main/java/com/renteasy/app/di/AppModule.kt#L73) — `abstract fun bindNetworkMonitor(`
- [`bindPaymentRepository`](app/src/main/java/com/renteasy/app/di/AppModule.kt#L79) — `abstract fun bindPaymentRepository(`
- [`bindReviewRepository`](app/src/main/java/com/renteasy/app/di/AppModule.kt#L85) — `abstract fun bindReviewRepository(`
- [`bindPendingPaymentStore`](app/src/main/java/com/renteasy/app/di/AppModule.kt#L91) — `abstract fun bindPendingPaymentStore(`
- [`bindIdTokenProvider`](app/src/main/java/com/renteasy/app/di/AppModule.kt#L97) — `abstract fun bindIdTokenProvider(`
- [`provideFirebaseAuth`](app/src/main/java/com/renteasy/app/di/AppModule.kt#L108) — `fun provideFirebaseAuth(): FirebaseAuth`
- [`provideFirebaseFirestore`](app/src/main/java/com/renteasy/app/di/AppModule.kt#L112) — `fun provideFirebaseFirestore(): FirebaseFirestore`
- [`provideIoDispatcher`](app/src/main/java/com/renteasy/app/di/AppModule.kt#L116) — `fun provideIoDispatcher(): CoroutineDispatcher`

### `app/src/main/java/com/renteasy/app/di/DatabaseModule.kt`

- [`provideAppDatabase`](app/src/main/java/com/renteasy/app/di/DatabaseModule.kt#L21) — `fun provideAppDatabase(@ApplicationContext context: Context): AppDatabase =`
- [`providePropertyDao`](app/src/main/java/com/renteasy/app/di/DatabaseModule.kt#L27) — `fun providePropertyDao(database: AppDatabase): PropertyDao`
- [`provideFavoriteDao`](app/src/main/java/com/renteasy/app/di/DatabaseModule.kt#L30) — `fun provideFavoriteDao(database: AppDatabase): FavoriteDao`

### `app/src/main/java/com/renteasy/app/di/PaymentModule.kt`

- [`providePaymentPollingConfig`](app/src/main/java/com/renteasy/app/di/PaymentModule.kt#L29) — `fun providePaymentPollingConfig(): PaymentPollingConfig`
- [`provideGson`](app/src/main/java/com/renteasy/app/di/PaymentModule.kt#L33) — `fun provideGson(): Gson`
- [`providePaymentHttpClient`](app/src/main/java/com/renteasy/app/di/PaymentModule.kt#L37) — `fun providePaymentHttpClient(): OkHttpClient`
- [`providePaymentRetrofit`](app/src/main/java/com/renteasy/app/di/PaymentModule.kt#L45) — `fun providePaymentRetrofit(client: OkHttpClient): Retrofit`
- [`providePaymentApi`](app/src/main/java/com/renteasy/app/di/PaymentModule.kt#L57) — `fun providePaymentApi(retrofit: Retrofit): PaymentApi`
- [`provideReviewApi`](app/src/main/java/com/renteasy/app/di/PaymentModule.kt#L61) — `fun provideReviewApi(retrofit: Retrofit): ReviewApi`
- [`provideBookingStatusApi`](app/src/main/java/com/renteasy/app/di/PaymentModule.kt#L65) — `fun provideBookingStatusApi(retrofit: Retrofit): BookingStatusApi =`
- [`provideMediaApi`](app/src/main/java/com/renteasy/app/di/PaymentModule.kt#L70) — `fun provideMediaApi(retrofit: Retrofit): MediaApi`
- [`provideListingPaymentApi`](app/src/main/java/com/renteasy/app/di/PaymentModule.kt#L74) — `fun provideListingPaymentApi(retrofit: Retrofit): ListingPaymentApi =`
- [`provideMessagesApi`](app/src/main/java/com/renteasy/app/di/PaymentModule.kt#L79) — `fun provideMessagesApi(retrofit: Retrofit): MessagesApi =`
- [`provideOwnerContactApi`](app/src/main/java/com/renteasy/app/di/PaymentModule.kt#L84) — `fun provideOwnerContactApi(retrofit: Retrofit): OwnerContactApi =`

### `app/src/main/java/com/renteasy/app/domain/model/Booking.kt`

- [`fromServer`](app/src/main/java/com/renteasy/app/domain/model/Booking.kt#L18) — `fun fromServer(raw: String?): PaymentStatus`

### `app/src/main/java/com/renteasy/app/domain/model/EthiopiaGeo.kt`

- [`isWithinBounds`](app/src/main/java/com/renteasy/app/domain/model/EthiopiaGeo.kt#L91) — `fun isWithinBounds(latitude: Double, longitude: Double): Boolean =`
- [`districtCentroid`](app/src/main/java/com/renteasy/app/domain/model/EthiopiaGeo.kt#L101) — `fun districtCentroid(district: String): GeoCoordinate?`
- [`approximateLocation`](app/src/main/java/com/renteasy/app/domain/model/EthiopiaGeo.kt#L110) — `fun approximateLocation(district: String): GeoCoordinate =`
- [`resolve`](app/src/main/java/com/renteasy/app/domain/model/EthiopiaGeo.kt#L118) — `fun resolve(`
- [`normalizeDistrict`](app/src/main/java/com/renteasy/app/domain/model/EthiopiaGeo.kt#L148) — `private fun normalizeDistrict(district: String): String =`
- [`nearestPlaceName`](app/src/main/java/com/renteasy/app/domain/model/EthiopiaGeo.kt#L152) — `fun nearestPlaceName(latitude: Double, longitude: Double): String?`

### `app/src/main/java/com/renteasy/app/domain/repository/AuthRepository.kt`

- [`signIn`](app/src/main/java/com/renteasy/app/domain/repository/AuthRepository.kt#L9) — `suspend fun signIn(email: String, password: String): Result<Unit>`
- [`signUp`](app/src/main/java/com/renteasy/app/domain/repository/AuthRepository.kt#L10) — `suspend fun signUp(fullName: String, email: String, phone: String, password: String, isOwner: Boolean): Result<Unit>`
- [`sendPasswordResetEmail`](app/src/main/java/com/renteasy/app/domain/repository/AuthRepository.kt#L11) — `suspend fun sendPasswordResetEmail(email: String): Result<Unit>`
- [`sendEmailVerification`](app/src/main/java/com/renteasy/app/domain/repository/AuthRepository.kt#L12) — `suspend fun sendEmailVerification(): Result<Unit>`
- [`isEmailVerified`](app/src/main/java/com/renteasy/app/domain/repository/AuthRepository.kt#L13) — `suspend fun isEmailVerified(): Boolean`
- [`updateProfile`](app/src/main/java/com/renteasy/app/domain/repository/AuthRepository.kt#L14) — `suspend fun updateProfile(fullName: String, phone: String, location: String): Result<Unit>`
- [`uploadAvatar`](app/src/main/java/com/renteasy/app/domain/repository/AuthRepository.kt#L15) — `suspend fun uploadAvatar(uri: String): Result<String>`
- [`updateVerificationLevel`](app/src/main/java/com/renteasy/app/domain/repository/AuthRepository.kt#L16) — `suspend fun updateVerificationLevel(level: com.renteasy.app.domain.model.UserVerificationLevel): Result<Unit>`
- [`signOut`](app/src/main/java/com/renteasy/app/domain/repository/AuthRepository.kt#L17) — `suspend fun signOut()`

### `app/src/main/java/com/renteasy/app/domain/repository/BookingRepository.kt`

- [`getBookingsByRenter`](app/src/main/java/com/renteasy/app/domain/repository/BookingRepository.kt#L9) — `fun getBookingsByRenter(renterId: String): Flow<List<Booking>>`
- [`getBookingsByOwner`](app/src/main/java/com/renteasy/app/domain/repository/BookingRepository.kt#L10) — `fun getBookingsByOwner(ownerId: String): Flow<List<Booking>>`
- [`getBookingById`](app/src/main/java/com/renteasy/app/domain/repository/BookingRepository.kt#L11) — `fun getBookingById(id: String): Flow<Booking?>`
- [`updateBookingStatus`](app/src/main/java/com/renteasy/app/domain/repository/BookingRepository.kt#L17) — `suspend fun updateBookingStatus(id: String, status: BookingStatus): Result<Unit>`

### `app/src/main/java/com/renteasy/app/domain/repository/OwnerContactRepository.kt`

- [`getOwnerPhone`](app/src/main/java/com/renteasy/app/domain/repository/OwnerContactRepository.kt#L16) — `suspend fun getOwnerPhone(ownerId: String): Result<String?>`
- [`removeLegacyOwnerPhoneFields`](app/src/main/java/com/renteasy/app/domain/repository/OwnerContactRepository.kt#L23) — `suspend fun removeLegacyOwnerPhoneFields(): Result<Int>`

### `app/src/main/java/com/renteasy/app/domain/repository/PaymentRepository.kt`

- [`createIntent`](app/src/main/java/com/renteasy/app/domain/repository/PaymentRepository.kt#L25) — `suspend fun createIntent(`
- [`getPayment`](app/src/main/java/com/renteasy/app/domain/repository/PaymentRepository.kt#L31) — `suspend fun getPayment(txRef: String): PaymentResult<Payment>`

### `app/src/main/java/com/renteasy/app/domain/repository/PropertyRepository.kt`

- [`getProperties`](app/src/main/java/com/renteasy/app/domain/repository/PropertyRepository.kt#L17) — `fun getProperties(): Flow<List<Property>>`
- [`getPropertiesByStatus`](app/src/main/java/com/renteasy/app/domain/repository/PropertyRepository.kt#L18) — `fun getPropertiesByStatus(status: com.renteasy.app.domain.model.PropertyStatus): Flow<List<Property>>`
- [`getPropertyById`](app/src/main/java/com/renteasy/app/domain/repository/PropertyRepository.kt#L19) — `fun getPropertyById(id: String): Flow<Property?>`
- [`getPropertiesByOwner`](app/src/main/java/com/renteasy/app/domain/repository/PropertyRepository.kt#L20) — `fun getPropertiesByOwner(ownerId: String): Flow<List<Property>>`
- [`addProperty`](app/src/main/java/com/renteasy/app/domain/repository/PropertyRepository.kt#L21) — `suspend fun addProperty(property: Property): Result<Unit>`
- [`deleteProperty`](app/src/main/java/com/renteasy/app/domain/repository/PropertyRepository.kt#L22) — `suspend fun deleteProperty(id: String): Result<Unit>`
- [`updateProperty`](app/src/main/java/com/renteasy/app/domain/repository/PropertyRepository.kt#L23) — `suspend fun updateProperty(property: Property): Result<Unit>`

### `app/src/main/java/com/renteasy/app/domain/repository/ReviewRepository.kt`

- [`fromServer`](app/src/main/java/com/renteasy/app/domain/repository/ReviewRepository.kt#L43) — `fun fromServer(average: Any?, count: Any?): RatingSummary`
- [`fromReviews`](app/src/main/java/com/renteasy/app/domain/repository/ReviewRepository.kt#L54) — `fun fromReviews(reviews: List<Review>): RatingSummary`
- [`submitReview`](app/src/main/java/com/renteasy/app/domain/repository/ReviewRepository.kt#L67) — `suspend fun submitReview(`
- [`observeReviews`](app/src/main/java/com/renteasy/app/domain/repository/ReviewRepository.kt#L78) — `fun observeReviews(`
- [`observeRatingSummary`](app/src/main/java/com/renteasy/app/domain/repository/ReviewRepository.kt#L87) — `fun observeRatingSummary(propertyId: String): Flow<RatingSummary?>`
- [`getAverageRating`](app/src/main/java/com/renteasy/app/domain/repository/ReviewRepository.kt#L89) — `suspend fun getAverageRating(propertyId: String): ReviewResult<RatingSummary>`
- [`getReviewedBookingIds`](app/src/main/java/com/renteasy/app/domain/repository/ReviewRepository.kt#L95) — `suspend fun getReviewedBookingIds(`

### `app/src/main/java/com/renteasy/app/ui/components/IntentUtils.kt`

- [`propertyWebLink`](app/src/main/java/com/renteasy/app/ui/components/IntentUtils.kt#L23) — `fun propertyWebLink(propertyId: String): String =`
- [`propertyAppLink`](app/src/main/java/com/renteasy/app/ui/components/IntentUtils.kt#L26) — `fun propertyAppLink(propertyId: String): String =`
- [`dial`](app/src/main/java/com/renteasy/app/ui/components/IntentUtils.kt#L35) — `fun dial(context: Context, phone: String?): Boolean`
- [`shareProperty`](app/src/main/java/com/renteasy/app/ui/components/IntentUtils.kt#L49) — `fun shareProperty(context: Context, property: Property): Boolean`
- [`buildShareMessage`](app/src/main/java/com/renteasy/app/ui/components/IntentUtils.kt#L61) — `internal fun buildShareMessage(property: Property): String`
- [`startExternalActivity`](app/src/main/java/com/renteasy/app/ui/components/IntentUtils.kt#L72) — `private fun startExternalActivity(`

### `app/src/main/java/com/renteasy/app/ui/components/OfflineBanner.kt`

- [`OfflineBanner`](app/src/main/java/com/renteasy/app/ui/components/OfflineBanner.kt#L28) — `fun OfflineBanner(`

### `app/src/main/java/com/renteasy/app/ui/components/OwnerContactViewModel.kt`

- [`load`](app/src/main/java/com/renteasy/app/ui/components/OwnerContactViewModel.kt#L25) — `fun load(ownerId: String, hasContactAccess: Boolean)`

### `app/src/main/java/com/renteasy/app/ui/components/RentEasyBottomNav.kt`

- [`RentEasyBottomNav`](app/src/main/java/com/renteasy/app/ui/components/RentEasyBottomNav.kt#L38) — `fun RentEasyBottomNav(`

### `app/src/main/java/com/renteasy/app/ui/components/RentEasyImage.kt`

- [`RentEasyImage`](app/src/main/java/com/renteasy/app/ui/components/RentEasyImage.kt#L24) — `fun RentEasyImage(`

### `app/src/main/java/com/renteasy/app/ui/navigation/AuthViewModel.kt`

- [`signOut`](app/src/main/java/com/renteasy/app/ui/navigation/AuthViewModel.kt#L36) — `fun signOut()`
- [`updateVerificationLevel`](app/src/main/java/com/renteasy/app/ui/navigation/AuthViewModel.kt#L42) — `suspend fun updateVerificationLevel(level: com.renteasy.app.domain.model.UserVerificationLevel): Result<Unit>`
- [`uploadAvatar`](app/src/main/java/com/renteasy/app/ui/navigation/AuthViewModel.kt#L46) — `suspend fun uploadAvatar(uri: String): Result<String>`
- [`updateProfile`](app/src/main/java/com/renteasy/app/ui/navigation/AuthViewModel.kt#L50) — `suspend fun updateProfile(fullName: String, phone: String, location: String): Result<Unit>`
- [`uploadVerificationDocument`](app/src/main/java/com/renteasy/app/ui/navigation/AuthViewModel.kt#L54) — `suspend fun uploadVerificationDocument(slot: String, uri: Uri): String`

### `app/src/main/java/com/renteasy/app/ui/navigation/RentEasyNavGraph.kt`

- [`RentEasyNavGraph`](app/src/main/java/com/renteasy/app/ui/navigation/RentEasyNavGraph.kt#L47) — `fun RentEasyNavGraph(`

### `app/src/main/java/com/renteasy/app/ui/navigation/Screen.kt`

- [`createRoute`](app/src/main/java/com/renteasy/app/ui/navigation/Screen.kt#L15) — `fun createRoute(`
- [`createRoute`](app/src/main/java/com/renteasy/app/ui/navigation/Screen.kt#L32) — `fun createRoute(propertyId: String)`
- [`createRoute`](app/src/main/java/com/renteasy/app/ui/navigation/Screen.kt#L51) — `fun createRoute(propertyId: String, days: Int`
- [`createRoute`](app/src/main/java/com/renteasy/app/ui/navigation/Screen.kt#L59) — `fun createRoute(txRef: String): String`

### `app/src/main/java/com/renteasy/app/ui/screens/PlaceholderScreens.kt`

- [`PlaceholderScreen`](app/src/main/java/com/renteasy/app/ui/screens/PlaceholderScreens.kt#L18) — `fun PlaceholderScreen(title: String, subtitle: String)`
- [`PlaceholderScreen`](app/src/main/java/com/renteasy/app/ui/screens/PlaceholderScreens.kt#L23) — `fun PlaceholderScreen(icon: ImageVector, label: String, subtitle: String`

### `app/src/main/java/com/renteasy/app/ui/screens/alerts/PriceAlertsScreen.kt`

- [`PriceAlertsScreen`](app/src/main/java/com/renteasy/app/ui/screens/alerts/PriceAlertsScreen.kt#L32) — `fun PriceAlertsScreen(`
- [`AlertRow`](app/src/main/java/com/renteasy/app/ui/screens/alerts/PriceAlertsScreen.kt#L199) — `fun AlertRow(`

### `app/src/main/java/com/renteasy/app/ui/screens/auth/CreateAccountScreen.kt`

- [`CreateAccountScreen`](app/src/main/java/com/renteasy/app/ui/screens/auth/CreateAccountScreen.kt#L30) — `fun CreateAccountScreen(`
- [`UserTypeCard`](app/src/main/java/com/renteasy/app/ui/screens/auth/CreateAccountScreen.kt#L170) — `fun UserTypeCard(modifier: Modifier, label: String, selected: Boolean, icon: ImageVector, onClick: () -> Unit)`
- [`RegisterField`](app/src/main/java/com/renteasy/app/ui/screens/auth/CreateAccountScreen.kt#L186) — `fun RegisterField(label: String, value: String, onValueChange: (String) -> Unit, placeholder: String, icon: ImageVector, isPassword: Boolean`

### `app/src/main/java/com/renteasy/app/ui/screens/auth/LoginScreen.kt`

- [`LoginScreen`](app/src/main/java/com/renteasy/app/ui/screens/auth/LoginScreen.kt#L26) — `fun LoginScreen(`

### `app/src/main/java/com/renteasy/app/ui/screens/auth/LoginViewModel.kt`

- [`signIn`](app/src/main/java/com/renteasy/app/ui/screens/auth/LoginViewModel.kt#L20) — `fun signIn(email: String, password: String)`
- [`resetPassword`](app/src/main/java/com/renteasy/app/ui/screens/auth/LoginViewModel.kt#L39) — `fun resetPassword(email: String)`
- [`resendVerification`](app/src/main/java/com/renteasy/app/ui/screens/auth/LoginViewModel.kt#L52) — `fun resendVerification()`
- [`clearState`](app/src/main/java/com/renteasy/app/ui/screens/auth/LoginViewModel.kt#L65) — `fun clearState()`

### `app/src/main/java/com/renteasy/app/ui/screens/auth/RegisterViewModel.kt`

- [`register`](app/src/main/java/com/renteasy/app/ui/screens/auth/RegisterViewModel.kt#L20) — `fun register(fullName: String, email: String, phone: String, pass: String, isOwner: Boolean, onSuccess: () -> Unit)`
- [`validate`](app/src/main/java/com/renteasy/app/ui/screens/auth/RegisterViewModel.kt#L44) — `private fun validate(fullName: String, email: String, phone: String, pass: String): String?`
- [`clearState`](app/src/main/java/com/renteasy/app/ui/screens/auth/RegisterViewModel.kt#L59) — `fun clearState()`

### `app/src/main/java/com/renteasy/app/ui/screens/bookings/MyBookingsScreen.kt`

- [`MyBookingsScreen`](app/src/main/java/com/renteasy/app/ui/screens/bookings/MyBookingsScreen.kt#L35) — `fun MyBookingsScreen(`
- [`BookingCard`](app/src/main/java/com/renteasy/app/ui/screens/bookings/MyBookingsScreen.kt#L249) — `fun BookingCard(`
- [`ReceiptDialog`](app/src/main/java/com/renteasy/app/ui/screens/bookings/MyBookingsScreen.kt#L532) — `fun ReceiptDialog(`
- [`SecuredPaymentBanner`](app/src/main/java/com/renteasy/app/ui/screens/bookings/MyBookingsScreen.kt#L712) — `fun SecuredPaymentBanner()`
- [`RentPaymentReminderCard`](app/src/main/java/com/renteasy/app/ui/screens/bookings/MyBookingsScreen.kt#L741) — `fun RentPaymentReminderCard(booking: Booking)`
- [`RatingDialog`](app/src/main/java/com/renteasy/app/ui/screens/bookings/MyBookingsScreen.kt#L787) — `fun RatingDialog(`

### `app/src/main/java/com/renteasy/app/ui/screens/bookings/MyBookingsViewModel.kt`

- [`clearActionMessage`](app/src/main/java/com/renteasy/app/ui/screens/bookings/MyBookingsViewModel.kt#L95) — `fun clearActionMessage()`
- [`cancelBooking`](app/src/main/java/com/renteasy/app/ui/screens/bookings/MyBookingsViewModel.kt#L99) — `fun cancelBooking(bookingId: String)`
- [`isReviewEligible`](app/src/main/java/com/renteasy/app/ui/screens/bookings/MyBookingsViewModel.kt#L117) — `fun isReviewEligible(booking: Booking): Boolean`
- [`openReviewDialog`](app/src/main/java/com/renteasy/app/ui/screens/bookings/MyBookingsViewModel.kt#L122) — `fun openReviewDialog(booking: Booking)`
- [`updateReviewRating`](app/src/main/java/com/renteasy/app/ui/screens/bookings/MyBookingsViewModel.kt#L133) — `fun updateReviewRating(rating: Int)`
- [`updateReviewComment`](app/src/main/java/com/renteasy/app/ui/screens/bookings/MyBookingsViewModel.kt#L140) — `fun updateReviewComment(comment: String)`
- [`dismissReviewDialog`](app/src/main/java/com/renteasy/app/ui/screens/bookings/MyBookingsViewModel.kt#L149) — `fun dismissReviewDialog()`
- [`submitReview`](app/src/main/java/com/renteasy/app/ui/screens/bookings/MyBookingsViewModel.kt#L154) — `fun submitReview()`

### `app/src/main/java/com/renteasy/app/ui/screens/chat/ChatScreen.kt`

- [`ChatScreen`](app/src/main/java/com/renteasy/app/ui/screens/chat/ChatScreen.kt#L48) — `fun ChatScreen(`
- [`ChatBubble`](app/src/main/java/com/renteasy/app/ui/screens/chat/ChatScreen.kt#L376) — `fun ChatBubble(message: Message)`
- [`ChatListScreen`](app/src/main/java/com/renteasy/app/ui/screens/chat/ChatScreen.kt#L410) — `fun ChatListScreen(`
- [`ChatAccessGate`](app/src/main/java/com/renteasy/app/ui/screens/chat/ChatScreen.kt#L693) — `private fun ChatAccessGate(`
- [`ChatAccessContent`](app/src/main/java/com/renteasy/app/ui/screens/chat/ChatScreen.kt#L716) — `private fun ChatAccessContent(`

### `app/src/main/java/com/renteasy/app/ui/screens/checkout/CheckoutScreen.kt`

- [`CheckoutScreen`](app/src/main/java/com/renteasy/app/ui/screens/checkout/CheckoutScreen.kt#L87) — `fun CheckoutScreen(`
- [`CheckoutPropertyContent`](app/src/main/java/com/renteasy/app/ui/screens/checkout/CheckoutScreen.kt#L218) — `private fun CheckoutPropertyContent(`
- [`PaymentReturnContent`](app/src/main/java/com/renteasy/app/ui/screens/checkout/CheckoutScreen.kt#L480) — `private fun PaymentReturnContent(`
- [`CheckoutStatusPanel`](app/src/main/java/com/renteasy/app/ui/screens/checkout/CheckoutScreen.kt#L527) — `private fun CheckoutStatusPanel(`
- [`StatusIconCard`](app/src/main/java/com/renteasy/app/ui/screens/checkout/CheckoutScreen.kt#L708) — `private fun StatusIconCard(`
- [`BookingSummaryCard`](app/src/main/java/com/renteasy/app/ui/screens/checkout/CheckoutScreen.kt#L758) — `fun BookingSummaryCard(title: String, imageUrl: String, dateRange: String)`
- [`RentalDatesCard`](app/src/main/java/com/renteasy/app/ui/screens/checkout/CheckoutScreen.kt#L802) — `private fun RentalDatesCard(`
- [`DateField`](app/src/main/java/com/renteasy/app/ui/screens/checkout/CheckoutScreen.kt#L855) — `private fun DateField(`
- [`CostBreakdownSection`](app/src/main/java/com/renteasy/app/ui/screens/checkout/CheckoutScreen.kt#L890) — `fun CostBreakdownSection(`
- [`CostRow`](app/src/main/java/com/renteasy/app/ui/screens/checkout/CheckoutScreen.kt#L933) — `fun CostRow(label: String, value: String)`
- [`SecurityBadges`](app/src/main/java/com/renteasy/app/ui/screens/checkout/CheckoutScreen.kt#L949) — `fun SecurityBadges()`
- [`formatDisplayDate`](app/src/main/java/com/renteasy/app/ui/screens/checkout/CheckoutScreen.kt#L966) — `private fun formatDisplayDate(epochMillis: Long): String`

### `app/src/main/java/com/renteasy/app/ui/screens/checkout/CheckoutViewModel.kt`

- [`startOfTodayUtc`](app/src/main/java/com/renteasy/app/ui/screens/checkout/CheckoutViewModel.kt#L50) — `internal fun startOfTodayUtc(now: Long`
- [`estimateCheckoutTotal`](app/src/main/java/com/renteasy/app/ui/screens/checkout/CheckoutViewModel.kt#L60) — `internal fun estimateCheckoutTotal(dailyPrice: Int, startDate: Long, endDate: Long): Int`
- [`paymentStatusLabel`](app/src/main/java/com/renteasy/app/ui/screens/checkout/CheckoutViewModel.kt#L73) — `fun paymentStatusLabel(status: PaymentStatus?): String`
- [`onScreenStarted`](app/src/main/java/com/renteasy/app/ui/screens/checkout/CheckoutViewModel.kt#L165) — `fun onScreenStarted(`
- [`loadProperty`](app/src/main/java/com/renteasy/app/ui/screens/checkout/CheckoutViewModel.kt#L209) — `fun loadProperty(propertyId: String)`
- [`updateStartDate`](app/src/main/java/com/renteasy/app/ui/screens/checkout/CheckoutViewModel.kt#L247) — `fun updateStartDate(dateMillis: Long)`
- [`updateEndDate`](app/src/main/java/com/renteasy/app/ui/screens/checkout/CheckoutViewModel.kt#L269) — `fun updateEndDate(dateMillis: Long)`
- [`startCheckout`](app/src/main/java/com/renteasy/app/ui/screens/checkout/CheckoutViewModel.kt#L291) — `fun startCheckout()`
- [`onCheckoutLaunched`](app/src/main/java/com/renteasy/app/ui/screens/checkout/CheckoutViewModel.kt#L369) — `fun onCheckoutLaunched()`
- [`onCheckoutLaunchFailed`](app/src/main/java/com/renteasy/app/ui/screens/checkout/CheckoutViewModel.kt#L380) — `fun onCheckoutLaunchFailed()`
- [`onAppResumed`](app/src/main/java/com/renteasy/app/ui/screens/checkout/CheckoutViewModel.kt#L395) — `fun onAppResumed()`
- [`verifyNow`](app/src/main/java/com/renteasy/app/ui/screens/checkout/CheckoutViewModel.kt#L407) — `fun verifyNow()`
- [`verifyPayment`](app/src/main/java/com/renteasy/app/ui/screens/checkout/CheckoutViewModel.kt#L419) — `fun verifyPayment(txRef: String)`
- [`pollUntilTerminal`](app/src/main/java/com/renteasy/app/ui/screens/checkout/CheckoutViewModel.kt#L465) — `private suspend fun pollUntilTerminal(txRef: String): PollOutcome`
- [`handleTerminalPayment`](app/src/main/java/com/renteasy/app/ui/screens/checkout/CheckoutViewModel.kt#L489) — `private fun handleTerminalPayment(payment: Payment)`
- [`retry`](app/src/main/java/com/renteasy/app/ui/screens/checkout/CheckoutViewModel.kt#L580) — `fun retry()`
- [`startNewCheckout`](app/src/main/java/com/renteasy/app/ui/screens/checkout/CheckoutViewModel.kt#L609) — `fun startNewCheckout()`
- [`stopWaiting`](app/src/main/java/com/renteasy/app/ui/screens/checkout/CheckoutViewModel.kt#L637) — `fun stopWaiting()`

### `app/src/main/java/com/renteasy/app/ui/screens/detail/PropertyDetailScreen.kt`

- [`PropertyDetailScreen`](app/src/main/java/com/renteasy/app/ui/screens/detail/PropertyDetailScreen.kt#L46) — `fun PropertyDetailScreen(`
- [`SectionTitle`](app/src/main/java/com/renteasy/app/ui/screens/detail/PropertyDetailScreen.kt#L672) — `private fun SectionTitle(text: String)`
- [`SpecCard`](app/src/main/java/com/renteasy/app/ui/screens/detail/PropertyDetailScreen.kt#L677) — `private fun SpecCard(icon: ImageVector, value: String, label: String)`
- [`IconCircleButton`](app/src/main/java/com/renteasy/app/ui/screens/detail/PropertyDetailScreen.kt#L687) — `private fun IconCircleButton(icon: ImageVector, contentDescription: String, tint: Color`

### `app/src/main/java/com/renteasy/app/ui/screens/detail/PropertyDetailViewModel.kt`

- [`resolveReviewSummary`](app/src/main/java/com/renteasy/app/ui/screens/detail/PropertyDetailViewModel.kt#L51) — `internal fun resolveReviewSummary(`
- [`setPropertyId`](app/src/main/java/com/renteasy/app/ui/screens/detail/PropertyDetailViewModel.kt#L132) — `fun setPropertyId(id: String)`
- [`loadMoreReviews`](app/src/main/java/com/renteasy/app/ui/screens/detail/PropertyDetailViewModel.kt#L139) — `fun loadMoreReviews()`
- [`retryReviews`](app/src/main/java/com/renteasy/app/ui/screens/detail/PropertyDetailViewModel.kt#L150) — `fun retryReviews()`
- [`toggleFavourite`](app/src/main/java/com/renteasy/app/ui/screens/detail/PropertyDetailViewModel.kt#L156) — `fun toggleFavourite()`
- [`sendFreeBookingRequest`](app/src/main/java/com/renteasy/app/ui/screens/detail/PropertyDetailViewModel.kt#L162) — `fun sendFreeBookingRequest(`

### `app/src/main/java/com/renteasy/app/ui/screens/detail/ReviewsSection.kt`

- [`formatReviewRating`](app/src/main/java/com/renteasy/app/ui/screens/detail/ReviewsSection.kt#L42) — `internal fun formatReviewRating(value: Float): String =`
- [`ReviewsHeader`](app/src/main/java/com/renteasy/app/ui/screens/detail/ReviewsSection.kt#L47) — `fun ReviewsHeader(`
- [`ReviewsLoadingState`](app/src/main/java/com/renteasy/app/ui/screens/detail/ReviewsSection.kt#L88) — `fun ReviewsLoadingState(modifier: Modifier`
- [`ReviewsErrorState`](app/src/main/java/com/renteasy/app/ui/screens/detail/ReviewsSection.kt#L108) — `fun ReviewsErrorState(`
- [`ReviewsEmptyState`](app/src/main/java/com/renteasy/app/ui/screens/detail/ReviewsSection.kt#L160) — `fun ReviewsEmptyState(modifier: Modifier`
- [`ReviewsLoadMore`](app/src/main/java/com/renteasy/app/ui/screens/detail/ReviewsSection.kt#L198) — `fun ReviewsLoadMore(`
- [`ReviewCard`](app/src/main/java/com/renteasy/app/ui/screens/detail/ReviewsSection.kt#L225) — `fun ReviewCard(`
- [`VerifiedStayBadge`](app/src/main/java/com/renteasy/app/ui/screens/detail/ReviewsSection.kt#L304) — `private fun VerifiedStayBadge()`
- [`formatReviewDate`](app/src/main/java/com/renteasy/app/ui/screens/detail/ReviewsSection.kt#L330) — `private fun formatReviewDate(epochMillis: Long): String =`

### `app/src/main/java/com/renteasy/app/ui/screens/home/HomeScreen.kt`

- [`HomeScreen`](app/src/main/java/com/renteasy/app/ui/screens/home/HomeScreen.kt#L45) — `fun HomeScreen(`
- [`CategoryChip`](app/src/main/java/com/renteasy/app/ui/screens/home/HomeScreen.kt#L223) — `fun CategoryChip(label: String, selected: Boolean, onClick: () -> Unit)`
- [`DiscoveryCard`](app/src/main/java/com/renteasy/app/ui/screens/home/HomeScreen.kt#L244) — `fun DiscoveryCard(property: Property, onClick: () -> Unit)`
- [`PropertySpecItem`](app/src/main/java/com/renteasy/app/ui/screens/home/HomeScreen.kt#L333) — `fun PropertySpecItem(icon: ImageVector, text: String)`
- [`VerifiedBadge`](app/src/main/java/com/renteasy/app/ui/screens/home/HomeScreen.kt#L342) — `fun VerifiedBadge(modifier: Modifier`

### `app/src/main/java/com/renteasy/app/ui/screens/home/HomeViewModel.kt`

- [`selectCategory`](app/src/main/java/com/renteasy/app/ui/screens/home/HomeViewModel.kt#L55) — `fun selectCategory(category: PropertyCategory?)`
- [`updateSearchQuery`](app/src/main/java/com/renteasy/app/ui/screens/home/HomeViewModel.kt#L59) — `fun updateSearchQuery(query: String)`

### `app/src/main/java/com/renteasy/app/ui/screens/map/MapScreen.kt`

- [`MapScreen`](app/src/main/java/com/renteasy/app/ui/screens/map/MapScreen.kt#L33) — `fun MapScreen(`
- [`MapSearchField`](app/src/main/java/com/renteasy/app/ui/screens/map/MapScreen.kt#L209) — `private fun MapSearchField(`
- [`SelectedPropertyCard`](app/src/main/java/com/renteasy/app/ui/screens/map/MapScreen.kt#L272) — `private fun SelectedPropertyCard(`
- [`MapEmptyCard`](app/src/main/java/com/renteasy/app/ui/screens/map/MapScreen.kt#L441) — `private fun MapEmptyCard(hasMapPins: Boolean, query: String)`
- [`MapErrorCard`](app/src/main/java/com/renteasy/app/ui/screens/map/MapScreen.kt#L479) — `private fun MapErrorCard(message: String, onRetry: () -> Unit)`
- [`MapHintCard`](app/src/main/java/com/renteasy/app/ui/screens/map/MapScreen.kt#L522) — `private fun MapHintCard()`

### `app/src/main/java/com/renteasy/app/ui/screens/map/MapViewModel.kt`

- [`updateQuery`](app/src/main/java/com/renteasy/app/ui/screens/map/MapViewModel.kt#L113) — `fun updateQuery(value: String)`
- [`selectProperty`](app/src/main/java/com/renteasy/app/ui/screens/map/MapViewModel.kt#L117) — `fun selectProperty(propertyId: String)`
- [`updateCamera`](app/src/main/java/com/renteasy/app/ui/screens/map/MapViewModel.kt#L121) — `fun updateCamera(latitude: Double, longitude: Double, zoom: Float)`
- [`retry`](app/src/main/java/com/renteasy/app/ui/screens/map/MapViewModel.kt#L130) — `fun retry()`
- [`toMapPin`](app/src/main/java/com/renteasy/app/ui/screens/map/MapViewModel.kt#L136) — `private fun toMapPin(property: Property): MapPin?`
- [`MapPin`](app/src/main/java/com/renteasy/app/ui/screens/map/MapViewModel.kt#L156) — `private fun MapPin.matches(query: String): Boolean`

### `app/src/main/java/com/renteasy/app/ui/screens/map/OsmMapSupport.kt`

- [`formatMapPrice`](app/src/main/java/com/renteasy/app/ui/screens/map/OsmMapSupport.kt#L46) — `internal fun formatMapPrice(pricePerMonth: Int): String`
- [`rememberOsmMapView`](app/src/main/java/com/renteasy/app/ui/screens/map/OsmMapSupport.kt#L63) — `fun rememberOsmMapView(`
- [`BindOsmMapLifecycle`](app/src/main/java/com/renteasy/app/ui/screens/map/OsmMapSupport.kt#L94) — `fun BindOsmMapLifecycle(mapView: MapView, onPause: () -> Unit`
- [`OsmAttribution`](app/src/main/java/com/renteasy/app/ui/screens/map/OsmMapSupport.kt#L123) — `fun OsmAttribution(modifier: Modifier`
- [`syncPriceMarkers`](app/src/main/java/com/renteasy/app/ui/screens/map/OsmMapSupport.kt#L148) — `internal fun syncPriceMarkers(`
- [`getIntrinsicWidth`](app/src/main/java/com/renteasy/app/ui/screens/map/OsmMapSupport.kt#L237) — `override fun getIntrinsicWidth(): Int =`
- [`getIntrinsicHeight`](app/src/main/java/com/renteasy/app/ui/screens/map/OsmMapSupport.kt#L240) — `override fun getIntrinsicHeight(): Int =`
- [`draw`](app/src/main/java/com/renteasy/app/ui/screens/map/OsmMapSupport.kt#L243) — `override fun draw(canvas: Canvas)`
- [`setAlpha`](app/src/main/java/com/renteasy/app/ui/screens/map/OsmMapSupport.kt#L258) — `override fun setAlpha(alpha: Int)`
- [`setColorFilter`](app/src/main/java/com/renteasy/app/ui/screens/map/OsmMapSupport.kt#L265) — `override fun setColorFilter(colorFilter: ColorFilter?)`
- [`getOpacity`](app/src/main/java/com/renteasy/app/ui/screens/map/OsmMapSupport.kt#L273) — `override fun getOpacity(): Int`

### `app/src/main/java/com/renteasy/app/ui/screens/membership/MembershipScreen.kt`

- [`MembershipScreen`](app/src/main/java/com/renteasy/app/ui/screens/membership/MembershipScreen.kt#L31) — `fun MembershipScreen(`

### `app/src/main/java/com/renteasy/app/ui/screens/messages/MessagesScreen.kt`

- [`MessagesScreen`](app/src/main/java/com/renteasy/app/ui/screens/messages/MessagesScreen.kt#L26) — `fun MessagesScreen(`
- [`MessageCard`](app/src/main/java/com/renteasy/app/ui/screens/messages/MessagesScreen.kt#L85) — `private fun MessageCard(message: AdminMessageDto)`
- [`formatDate`](app/src/main/java/com/renteasy/app/ui/screens/messages/MessagesScreen.kt#L110) — `private fun formatDate(value: Long?): String`

### `app/src/main/java/com/renteasy/app/ui/screens/messages/MessagesViewModel.kt`

- [`refresh`](app/src/main/java/com/renteasy/app/ui/screens/messages/MessagesViewModel.kt#L32) — `fun refresh()`

### `app/src/main/java/com/renteasy/app/ui/screens/owner/AddPropertyScreen.kt`

- [`AddPropertyScreen`](app/src/main/java/com/renteasy/app/ui/screens/owner/AddPropertyScreen.kt#L38) — `fun AddPropertyScreen(`
- [`SectionHeader`](app/src/main/java/com/renteasy/app/ui/screens/owner/AddPropertyScreen.kt#L334) — `fun SectionHeader(title: String, icon: ImageVector)`
- [`RentInput`](app/src/main/java/com/renteasy/app/ui/screens/owner/AddPropertyScreen.kt#L344) — `fun RentInput(`
- [`CounterInput`](app/src/main/java/com/renteasy/app/ui/screens/owner/AddPropertyScreen.kt#L377) — `fun CounterInput(label: String, value: Int, onValueChange: (Int) -> Unit, modifier: Modifier`
- [`CategoryChip`](app/src/main/java/com/renteasy/app/ui/screens/owner/AddPropertyScreen.kt#L403) — `fun CategoryChip(label: String, isSelected: Boolean, onClick: () -> Unit)`

### `app/src/main/java/com/renteasy/app/ui/screens/owner/AddPropertyViewModel.kt`

- [`updateTitle`](app/src/main/java/com/renteasy/app/ui/screens/owner/AddPropertyViewModel.kt#L27) — `fun updateTitle(title: String)`
- [`updateDescription`](app/src/main/java/com/renteasy/app/ui/screens/owner/AddPropertyViewModel.kt#L28) — `fun updateDescription(description: String)`
- [`updateLocation`](app/src/main/java/com/renteasy/app/ui/screens/owner/AddPropertyViewModel.kt#L29) — `fun updateLocation(location: String)`
- [`updateDistrict`](app/src/main/java/com/renteasy/app/ui/screens/owner/AddPropertyViewModel.kt#L50) — `fun updateDistrict(district: String)`
- [`updatePrice`](app/src/main/java/com/renteasy/app/ui/screens/owner/AddPropertyViewModel.kt#L67) — `fun updatePrice(price: String)`
- [`updateCategory`](app/src/main/java/com/renteasy/app/ui/screens/owner/AddPropertyViewModel.kt#L68) — `fun updateCategory(category: PropertyCategory)`
- [`updateBedrooms`](app/src/main/java/com/renteasy/app/ui/screens/owner/AddPropertyViewModel.kt#L69) — `fun updateBedrooms(count: Int)`
- [`updateBathrooms`](app/src/main/java/com/renteasy/app/ui/screens/owner/AddPropertyViewModel.kt#L70) — `fun updateBathrooms(count: Int)`
- [`updateArea`](app/src/main/java/com/renteasy/app/ui/screens/owner/AddPropertyViewModel.kt#L71) — `fun updateArea(area: String)`
- [`addImage`](app/src/main/java/com/renteasy/app/ui/screens/owner/AddPropertyViewModel.kt#L72) — `fun addImage(url: String)`
- [`addImages`](app/src/main/java/com/renteasy/app/ui/screens/owner/AddPropertyViewModel.kt#L76) — `fun addImages(urls: List<String>)`
- [`removeImage`](app/src/main/java/com/renteasy/app/ui/screens/owner/AddPropertyViewModel.kt#L84) — `fun removeImage(url: String)`
- [`updateCoordinates`](app/src/main/java/com/renteasy/app/ui/screens/owner/AddPropertyViewModel.kt#L89) — `fun updateCoordinates(`
- [`applyResolvedPlaceNames`](app/src/main/java/com/renteasy/app/ui/screens/owner/AddPropertyViewModel.kt#L113) — `fun applyResolvedPlaceNames(resolvedLocation: String?, resolvedDistrict: String?)`
- [`useDistrictCentre`](app/src/main/java/com/renteasy/app/ui/screens/owner/AddPropertyViewModel.kt#L122) — `fun useDistrictCentre(): Boolean`
- [`reportLocationError`](app/src/main/java/com/renteasy/app/ui/screens/owner/AddPropertyViewModel.kt#L140) — `fun reportLocationError(message: String)`
- [`clearLocationError`](app/src/main/java/com/renteasy/app/ui/screens/owner/AddPropertyViewModel.kt#L144) — `fun clearLocationError()`
- [`submitProperty`](app/src/main/java/com/renteasy/app/ui/screens/owner/AddPropertyViewModel.kt#L150) — `fun submitProperty(onSuccess: (String) -> Unit)`
- [`startListingPayment`](app/src/main/java/com/renteasy/app/ui/screens/owner/AddPropertyViewModel.kt#L214) — `fun startListingPayment(`
- [`resolveLocation`](app/src/main/java/com/renteasy/app/ui/screens/owner/AddPropertyViewModel.kt#L239) — `private fun resolveLocation(state: AddPropertyUiState): ResolvedLocation?`

### `app/src/main/java/com/renteasy/app/ui/screens/owner/ListingActionDialogs.kt`

- [`ListingPaymentBadge`](app/src/main/java/com/renteasy/app/ui/screens/owner/ListingActionDialogs.kt#L27) — `fun ListingPaymentBadge(`
- [`AdminCommentBanner`](app/src/main/java/com/renteasy/app/ui/screens/owner/ListingActionDialogs.kt#L54) — `fun AdminCommentBanner(comment: String, modifier: Modifier`
- [`AdjustPriceDialog`](app/src/main/java/com/renteasy/app/ui/screens/owner/ListingActionDialogs.kt#L86) — `fun AdjustPriceDialog(`
- [`CancelListingDialog`](app/src/main/java/com/renteasy/app/ui/screens/owner/ListingActionDialogs.kt#L140) — `fun CancelListingDialog(`

### `app/src/main/java/com/renteasy/app/ui/screens/owner/ListingManagementViewModel.kt`

- [`clearMessage`](app/src/main/java/com/renteasy/app/ui/screens/owner/ListingManagementViewModel.kt#L33) — `fun clearMessage()`
- [`payInitialFee`](app/src/main/java/com/renteasy/app/ui/screens/owner/ListingManagementViewModel.kt#L37) — `fun payInitialFee(`
- [`adjustPrice`](app/src/main/java/com/renteasy/app/ui/screens/owner/ListingManagementViewModel.kt#L58) — `fun adjustPrice(`
- [`resubmitAfterChanges`](app/src/main/java/com/renteasy/app/ui/screens/owner/ListingManagementViewModel.kt#L84) — `fun resubmitAfterChanges(propertyId: String, onDone: () -> Unit`
- [`cancelListing`](app/src/main/java/com/renteasy/app/ui/screens/owner/ListingManagementViewModel.kt#L97) — `fun cancelListing(propertyId: String, onDone: (CancelListingDto) -> Unit`

### `app/src/main/java/com/renteasy/app/ui/screens/owner/MyListingsScreen.kt`

- [`MyListingsScreen`](app/src/main/java/com/renteasy/app/ui/screens/owner/MyListingsScreen.kt#L37) — `fun MyListingsScreen(`
- [`EditListingDialog`](app/src/main/java/com/renteasy/app/ui/screens/owner/MyListingsScreen.kt#L289) — `fun EditListingDialog(`
- [`ListingCard`](app/src/main/java/com/renteasy/app/ui/screens/owner/MyListingsScreen.kt#L409) — `fun ListingCard(`

### `app/src/main/java/com/renteasy/app/ui/screens/owner/OwnerDashboardScreen.kt`

- [`OwnerDashboardScreen`](app/src/main/java/com/renteasy/app/ui/screens/owner/OwnerDashboardScreen.kt#L40) — `fun OwnerDashboardScreen(`
- [`OwnerTopBar`](app/src/main/java/com/renteasy/app/ui/screens/owner/OwnerDashboardScreen.kt#L367) — `fun OwnerTopBar()`
- [`EarningsCard`](app/src/main/java/com/renteasy/app/ui/screens/owner/OwnerDashboardScreen.kt#L375) — `fun EarningsCard(totalEarnings: String, trend: String?`
- [`ActiveListingsCard`](app/src/main/java/com/renteasy/app/ui/screens/owner/OwnerDashboardScreen.kt#L438) — `fun ActiveListingsCard(modifier: Modifier, count: Int)`
- [`OccupancyCard`](app/src/main/java/com/renteasy/app/ui/screens/owner/OwnerDashboardScreen.kt#L467) — `fun OccupancyCard(modifier: Modifier, rate: Int)`
- [`BookingRequestItem`](app/src/main/java/com/renteasy/app/ui/screens/owner/OwnerDashboardScreen.kt#L496) — `fun BookingRequestItem(`
- [`OwnerPropertyCard`](app/src/main/java/com/renteasy/app/ui/screens/owner/OwnerDashboardScreen.kt#L569) — `fun OwnerPropertyCard(property: Property, onClick: () -> Unit)`
- [`PropertyStatusChip`](app/src/main/java/com/renteasy/app/ui/screens/owner/OwnerDashboardScreen.kt#L601) — `fun PropertyStatusChip(status: PropertyStatus)`
- [`EmptyListingsPlaceholder`](app/src/main/java/com/renteasy/app/ui/screens/owner/OwnerDashboardScreen.kt#L624) — `fun EmptyListingsPlaceholder(onAddListing: () -> Unit)`

### `app/src/main/java/com/renteasy/app/ui/screens/owner/OwnerDashboardViewModel.kt`

- [`consumeActionMessage`](app/src/main/java/com/renteasy/app/ui/screens/owner/OwnerDashboardViewModel.kt#L99) — `fun consumeActionMessage()`
- [`acceptBooking`](app/src/main/java/com/renteasy/app/ui/screens/owner/OwnerDashboardViewModel.kt#L104) — `fun acceptBooking(bookingId: String)`
- [`markBookingReserved`](app/src/main/java/com/renteasy/app/ui/screens/owner/OwnerDashboardViewModel.kt#L109) — `fun markBookingReserved(bookingId: String)`
- [`rejectBooking`](app/src/main/java/com/renteasy/app/ui/screens/owner/OwnerDashboardViewModel.kt#L113) — `fun rejectBooking(bookingId: String)`
- [`updateBooking`](app/src/main/java/com/renteasy/app/ui/screens/owner/OwnerDashboardViewModel.kt#L117) — `private fun updateBooking(bookingId: String, status: BookingStatus, successMessage: String)`
- [`deleteProperty`](app/src/main/java/com/renteasy/app/ui/screens/owner/OwnerDashboardViewModel.kt#L130) — `fun deleteProperty(propertyId: String, onResult: (Boolean) -> Unit)`
- [`updateProperty`](app/src/main/java/com/renteasy/app/ui/screens/owner/OwnerDashboardViewModel.kt#L137) — `fun updateProperty(property: Property, onResult: (Boolean) -> Unit)`

### `app/src/main/java/com/renteasy/app/ui/screens/owner/PropertyLocationPicker.kt`

- [`PropertyLocationPicker`](app/src/main/java/com/renteasy/app/ui/screens/owner/PropertyLocationPicker.kt#L55) — `fun PropertyLocationPicker(`
- [`selectAndResolvePlace`](app/src/main/java/com/renteasy/app/ui/screens/owner/PropertyLocationPicker.kt#L93) — `fun selectAndResolvePlace(lat: Double, lng: Double, selectedPrecision: String)`
- [`singleTapConfirmedHelper`](app/src/main/java/com/renteasy/app/ui/screens/owner/PropertyLocationPicker.kt#L124) — `override fun singleTapConfirmedHelper(p: GeoPoint?): Boolean`
- [`longPressHelper`](app/src/main/java/com/renteasy/app/ui/screens/owner/PropertyLocationPicker.kt#L135) — `override fun longPressHelper(p: GeoPoint?): Boolean`
- [`hasLocationPermission`](app/src/main/java/com/renteasy/app/ui/screens/owner/PropertyLocationPicker.kt#L368) — `private fun hasLocationPermission(context: Context): Boolean =`
- [`hasFineLocationPermission`](app/src/main/java/com/renteasy/app/ui/screens/owner/PropertyLocationPicker.kt#L380) — `private fun hasFineLocationPermission(context: Context): Boolean =`
- [`handleDeviceLocation`](app/src/main/java/com/renteasy/app/ui/screens/owner/PropertyLocationPicker.kt#L386) — `private fun handleDeviceLocation(`
- [`forwardGeocodeEthiopia`](app/src/main/java/com/renteasy/app/ui/screens/owner/PropertyLocationPicker.kt#L404) — `private suspend fun forwardGeocodeEthiopia(context: Context, query: String): GeoCoordinate? =`
- [`reverseGeocodeEthiopia`](app/src/main/java/com/renteasy/app/ui/screens/owner/PropertyLocationPicker.kt#L424) — `private suspend fun reverseGeocodeEthiopia(`
- [`request`](app/src/main/java/com/renteasy/app/ui/screens/owner/PropertyLocationPicker.kt#L463) — `fun request(`
- [`fetch`](app/src/main/java/com/renteasy/app/ui/screens/owner/PropertyLocationPicker.kt#L527) — `fun fetch(index: Int)`
- [`cancel`](app/src/main/java/com/renteasy/app/ui/screens/owner/PropertyLocationPicker.kt#L574) — `fun cancel()`

### `app/src/main/java/com/renteasy/app/ui/screens/owner/payment/ListingPaymentComponents.kt`

- [`rememberListingCheckoutOpener`](app/src/main/java/com/renteasy/app/ui/screens/owner/payment/ListingPaymentComponents.kt#L25) — `fun rememberListingCheckoutOpener(onFailure: (String) -> Unit): (String) -> Unit`
- [`PayListingFeeButton`](app/src/main/java/com/renteasy/app/ui/screens/owner/payment/ListingPaymentComponents.kt#L46) — `fun PayListingFeeButton(`
- [`ListingPaymentStatusCard`](app/src/main/java/com/renteasy/app/ui/screens/owner/payment/ListingPaymentComponents.kt#L66) — `fun ListingPaymentStatusCard(`

### `app/src/main/java/com/renteasy/app/ui/screens/owner/payment/ListingPaymentUiState.kt`

- [`isBusyFor`](app/src/main/java/com/renteasy/app/ui/screens/owner/payment/ListingPaymentUiState.kt#L28) — `fun isBusyFor(propertyId: String): Boolean`
- [`statusText`](app/src/main/java/com/renteasy/app/ui/screens/owner/payment/ListingPaymentUiState.kt#L30) — `fun statusText(): String`

### `app/src/main/java/com/renteasy/app/ui/screens/owner/payment/ListingPaymentViewModel.kt`

- [`pay`](app/src/main/java/com/renteasy/app/ui/screens/owner/payment/ListingPaymentViewModel.kt#L30) — `fun pay(propertyId: String, openCheckout: (String) -> Unit)`
- [`trackPayment`](app/src/main/java/com/renteasy/app/ui/screens/owner/payment/ListingPaymentViewModel.kt#L60) — `fun trackPayment(propertyId: String, txRef: String, amountEtb: Int)`
- [`retry`](app/src/main/java/com/renteasy/app/ui/screens/owner/payment/ListingPaymentViewModel.kt#L70) — `fun retry(openCheckout: (String) -> Unit)`
- [`reportCheckoutFailure`](app/src/main/java/com/renteasy/app/ui/screens/owner/payment/ListingPaymentViewModel.kt#L87) — `fun reportCheckoutFailure(message: String)`
- [`consumeMessage`](app/src/main/java/com/renteasy/app/ui/screens/owner/payment/ListingPaymentViewModel.kt#L92) — `fun consumeMessage()`
- [`awaitPaid`](app/src/main/java/com/renteasy/app/ui/screens/owner/payment/ListingPaymentViewModel.kt#L96) — `private suspend fun awaitPaid(propertyId: String, txRef: String, amountEtb: Int)`
- [`fail`](app/src/main/java/com/renteasy/app/ui/screens/owner/payment/ListingPaymentViewModel.kt#L141) — `private fun fail(message: String)`
- [`onCleared`](app/src/main/java/com/renteasy/app/ui/screens/owner/payment/ListingPaymentViewModel.kt#L148) — `override fun onCleared()`

### `app/src/main/java/com/renteasy/app/ui/screens/profile/AboutSupportScreen.kt`

- [`AboutSupportScreen`](app/src/main/java/com/renteasy/app/ui/screens/profile/AboutSupportScreen.kt#L34) — `fun AboutSupportScreen(`
- [`FaqAccordionRow`](app/src/main/java/com/renteasy/app/ui/screens/profile/AboutSupportScreen.kt#L313) — `fun FaqAccordionRow(`

### `app/src/main/java/com/renteasy/app/ui/screens/profile/EditProfileScreen.kt`

- [`EditProfileScreen`](app/src/main/java/com/renteasy/app/ui/screens/profile/EditProfileScreen.kt#L30) — `fun EditProfileScreen(`
- [`EditField`](app/src/main/java/com/renteasy/app/ui/screens/profile/EditProfileScreen.kt#L205) — `fun EditField(`

### `app/src/main/java/com/renteasy/app/ui/screens/profile/PaymentMethodsScreen.kt`

- [`PaymentMethodsScreen`](app/src/main/java/com/renteasy/app/ui/screens/profile/PaymentMethodsScreen.kt#L28) — `fun PaymentMethodsScreen(onBack: () -> Unit)`
- [`PaymentMethodCard`](app/src/main/java/com/renteasy/app/ui/screens/profile/PaymentMethodsScreen.kt#L177) — `fun PaymentMethodCard(`

### `app/src/main/java/com/renteasy/app/ui/screens/profile/ProfileScreen.kt`

- [`ProfileScreen`](app/src/main/java/com/renteasy/app/ui/screens/profile/ProfileScreen.kt#L40) — `fun ProfileScreen(`
- [`StatBox`](app/src/main/java/com/renteasy/app/ui/screens/profile/ProfileScreen.kt#L415) — `fun StatBox(modifier: Modifier, value: String, label: String)`
- [`ProfileMenuSection`](app/src/main/java/com/renteasy/app/ui/screens/profile/ProfileScreen.kt#L430) — `fun ProfileMenuSection(title: String, content: @Composable ColumnScope.() -> Unit)`
- [`MenuRow`](app/src/main/java/com/renteasy/app/ui/screens/profile/ProfileScreen.kt#L446) — `fun MenuRow(icon: ImageVector, label: String, onClick: () -> Unit`

### `app/src/main/java/com/renteasy/app/ui/screens/saved/SavedHomesScreen.kt`

- [`SavedHomesScreen`](app/src/main/java/com/renteasy/app/ui/screens/saved/SavedHomesScreen.kt#L29) — `fun SavedHomesScreen(`
- [`SavedHomeCard`](app/src/main/java/com/renteasy/app/ui/screens/saved/SavedHomesScreen.kt#L89) — `fun SavedHomeCard(property: Property, onClick: () -> Unit)`

### `app/src/main/java/com/renteasy/app/ui/screens/verification/IdentityVerificationScreen.kt`

- [`IdentityVerificationScreen`](app/src/main/java/com/renteasy/app/ui/screens/verification/IdentityVerificationScreen.kt#L50) — `fun IdentityVerificationScreen(`
- [`createCameraUri`](app/src/main/java/com/renteasy/app/ui/screens/verification/IdentityVerificationScreen.kt#L82) — `fun createCameraUri(): Uri?`
- [`launchCameraCapture`](app/src/main/java/com/renteasy/app/ui/screens/verification/IdentityVerificationScreen.kt#L112) — `fun launchCameraCapture()`

### `app/src/main/java/com/renteasy/app/ui/screens/verification/VerificationComponents.kt`

- [`InfoRequirementRow`](app/src/main/java/com/renteasy/app/ui/screens/verification/VerificationComponents.kt#L32) — `internal fun InfoRequirementRow(icon: ImageVector, text: String)`
- [`DocumentCardWithPicker`](app/src/main/java/com/renteasy/app/ui/screens/verification/VerificationComponents.kt#L43) — `internal fun DocumentCardWithPicker(`
- [`LivenessCardFunctional`](app/src/main/java/com/renteasy/app/ui/screens/verification/VerificationComponents.kt#L113) — `internal fun LivenessCardFunctional(selfieUri: Uri?, onTakePhoto: () -> Unit, onPickFromGallery: () -> Unit, onRetake: () -> Unit)`
- [`ReviewRow`](app/src/main/java/com/renteasy/app/ui/screens/verification/VerificationComponents.kt#L171) — `internal fun ReviewRow(label: String, uri: Uri?)`
- [`TelebirrQuickVerify`](app/src/main/java/com/renteasy/app/ui/screens/verification/VerificationComponents.kt#L200) — `fun TelebirrQuickVerify(`

### `app/src/main/java/com/renteasy/app/ui/screens/verification/VerificationStatusScreen.kt`

- [`VerificationStatusScreen`](app/src/main/java/com/renteasy/app/ui/screens/verification/VerificationStatusScreen.kt#L32) — `fun VerificationStatusScreen(`
- [`VerifiedSuccessContent`](app/src/main/java/com/renteasy/app/ui/screens/verification/VerificationStatusScreen.kt#L114) — `private fun VerifiedSuccessContent()`
- [`BenefitItem`](app/src/main/java/com/renteasy/app/ui/screens/verification/VerificationStatusScreen.kt#L200) — `private fun BenefitItem(text: String)`
- [`PendingReviewContent`](app/src/main/java/com/renteasy/app/ui/screens/verification/VerificationStatusScreen.kt#L211) — `private fun PendingReviewContent()`
- [`TimelineItem`](app/src/main/java/com/renteasy/app/ui/screens/verification/VerificationStatusScreen.kt#L303) — `fun TimelineItem(title: String, subtitle: String, status: String, isLast: Boolean)`
- [`NextStepItem`](app/src/main/java/com/renteasy/app/ui/screens/verification/VerificationStatusScreen.kt#L347) — `fun NextStepItem(num: String, text: String)`

### `app/src/main/java/com/renteasy/app/ui/screens/welcome/WelcomeScreen.kt`

- [`WelcomeScreen`](app/src/main/java/com/renteasy/app/ui/screens/welcome/WelcomeScreen.kt#L28) — `fun WelcomeScreen(`

### `app/src/main/java/com/renteasy/app/ui/theme/Theme.kt`

- [`RentEasyTheme`](app/src/main/java/com/renteasy/app/ui/theme/Theme.kt#L56) — `fun RentEasyTheme(`

### `app/src/main/java/com/renteasy/app/ui/theme/ThemeController.kt`

- [`initialize`](app/src/main/java/com/renteasy/app/ui/theme/ThemeController.kt#L9) — `fun initialize(systemDark: Boolean)`
- [`toggle`](app/src/main/java/com/renteasy/app/ui/theme/ThemeController.kt#L16) — `fun toggle()`

### `server/src/admin/common.ts`

- [`requireAdmin`](server/src/admin/common.ts#L8) — `export function requireAdmin(auth: AuthContext): void`
- [`requireUidParam`](server/src/admin/common.ts#L14) — `export function requireUidParam(uid: string): string`
- [`readJsonObject`](server/src/admin/common.ts#L22) — `export async function readJsonObject(request: Request): Promise<Record<string, unknown>>`
- [`stringField`](server/src/admin/common.ts#L35) — `export function stringField(document: FirestoreDocument, field: string): string`
- [`numberField`](server/src/admin/common.ts#L40) — `export function numberField(document: FirestoreDocument, field: string, fallback`
- [`boolField`](server/src/admin/common.ts#L45) — `export function boolField(document: FirestoreDocument, field: string): boolean`
- [`safeImageValue`](server/src/admin/common.ts#L49) — `export function safeImageValue(value: unknown): string | undefined`
- [`randomAuditId`](server/src/admin/common.ts#L58) — `export function randomAuditId(): string`
- [`toAuditRecord`](server/src/admin/common.ts#L73) — `export function toAuditRecord(log: AuditLogWrite): FirestoreDocument`
- [`writeAuditLog`](server/src/admin/common.ts#L86) — `export async function writeAuditLog(env: Env, log: AuditLogWrite): Promise<void>`
- [`parseListStatus`](server/src/admin/common.ts#L91) — `export function parseListStatus(`
- [`parseDecisionBody`](server/src/admin/common.ts#L106) — `export function parseDecisionBody(body: Record<string, unknown>):`

### `server/src/admin/listingReview.ts`

- [`handleAdminPropertyReview`](server/src/admin/listingReview.ts#L18) — `export async function handleAdminPropertyReview(`

### `server/src/admin/messages.ts`

- [`parseMessage`](server/src/admin/messages.ts#L25) — `function parseMessage(body: Record<string, unknown>)`
- [`toMessageItem`](server/src/admin/messages.ts#L37) — `function toMessageItem(id: string, data: FirestoreDocument): AdminMessageItem`
- [`handleAdminSendMessage`](server/src/admin/messages.ts#L51) — `export async function handleAdminSendMessage(`
- [`handleAdminMessages`](server/src/admin/messages.ts#L117) — `export async function handleAdminMessages(`
- [`handleMyMessages`](server/src/admin/messages.ts#L145) — `export async function handleMyMessages(`

### `server/src/admin/page.ts`

- [`renderAdminPage`](server/src/admin/page.ts#L9) — `export function renderAdminPage(apiKey: string): string`

### `server/src/admin/properties.ts`

- [`requirePropertyIdParam`](server/src/admin/properties.ts#L48) — `function requirePropertyIdParam(id: string): string`
- [`handleAdminProperties`](server/src/admin/properties.ts#L56) — `export async function handleAdminProperties(`
- [`handleAdminPropertyDecision`](server/src/admin/properties.ts#L130) — `export async function handleAdminPropertyDecision(`

### `server/src/admin/session.ts`

- [`handleAdminSession`](server/src/admin/session.ts#L16) — `export async function handleAdminSession(auth: AuthContext): Promise<Response>`

### `server/src/admin/users.ts`

- [`roleFor`](server/src/admin/users.ts#L30) — `function roleFor(document: FirestoreDocument): AdminUserListItem["role"]`
- [`parseTimestampMs`](server/src/admin/users.ts#L39) — `function parseTimestampMs(value: unknown): number`
- [`createdAtFor`](server/src/admin/users.ts#L52) — `function createdAtFor(document: FirestoreDocument): number`
- [`toUserItem`](server/src/admin/users.ts#L62) — `function toUserItem(id: string, data: FirestoreDocument): AdminUserListItem`
- [`matchesRole`](server/src/admin/users.ts#L79) — `function matchesRole(user: AdminUserListItem, role: string): boolean`
- [`matchesStatus`](server/src/admin/users.ts#L87) — `function matchesStatus(user: AdminUserListItem, status: string): boolean`
- [`matchesSearch`](server/src/admin/users.ts#L94) — `function matchesSearch(user: AdminUserListItem, query: string): boolean`
- [`handleAdminUsers`](server/src/admin/users.ts#L100) — `export async function handleAdminUsers(`
- [`handleAdminUserStatus`](server/src/admin/users.ts#L153) — `export async function handleAdminUserStatus(`

### `server/src/admin/verifications.ts`

- [`parseSlotParam`](server/src/admin/verifications.ts#L55) — `function parseSlotParam(slot: string): VerificationSlot`
- [`escapeRegExp`](server/src/admin/verifications.ts#L63) — `function escapeRegExp(value: string): string`
- [`isValidVerificationKey`](server/src/admin/verifications.ts#L67) — `function isValidVerificationKey(objectKey: string, uid: string, slot: VerificationSlot): boolean`
- [`asRecord`](server/src/admin/verifications.ts#L83) — `function asRecord(value: unknown): Record<string, unknown> | null`
- [`readDocuments`](server/src/admin/verifications.ts#L88) — `function readDocuments(verification: FirestoreDocument, uid: string): AdminDocument[]`
- [`findObjectKey`](server/src/admin/verifications.ts#L109) — `function findObjectKey(documents: AdminDocument[], slot: VerificationSlot): string`
- [`readInlineDocuments`](server/src/admin/verifications.ts#L115) — `function readInlineDocuments(verification: FirestoreDocument): AdminVerificationListItem["documents"]`
- [`handleAdminDocuments`](server/src/admin/verifications.ts#L130) — `export async function handleAdminDocuments(auth: AuthContext, env: Env, uidParam: string): Promise<Response>`
- [`handleAdminDocumentUrl`](server/src/admin/verifications.ts#L144) — `export async function handleAdminDocumentUrl(`
- [`readStoredSlots`](server/src/admin/verifications.ts#L181) — `function readStoredSlots(verification: FirestoreDocument, uid: string): VerificationSlot[]`
- [`handleAdminVerifications`](server/src/admin/verifications.ts#L196) — `export async function handleAdminVerifications(auth: AuthContext, env: Env, request: Request): Promise<Response>`
- [`handleAdminVerificationDecision`](server/src/admin/verifications.ts#L233) — `export async function handleAdminVerificationDecision(`

### `server/src/auth.ts`

- [`decodeBase64Url`](server/src/auth.ts#L30) — `function decodeBase64Url(value: string): Uint8Array`
- [`parseJson`](server/src/auth.ts#L43) — `function parseJson(bytes: Uint8Array): Record<string, unknown>`
- [`cacheLifetimeSeconds`](server/src/auth.ts#L52) — `function cacheLifetimeSeconds(cacheControl: string | null): number`
- [`fetchPublicKeys`](server/src/auth.ts#L61) — `async function fetchPublicKeys(force`
- [`importVerificationKey`](server/src/auth.ts#L106) — `async function importVerificationKey(jwk: RsaJwk): Promise<CryptoKey>`
- [`requireString`](server/src/auth.ts#L116) — `function requireString(value: unknown, field: string): string`
- [`requireNumber`](server/src/auth.ts#L123) — `function requireNumber(value: unknown, field: string): number`
- [`verifyFirebaseIdToken`](server/src/auth.ts#L131) — `export async function verifyFirebaseIdToken(`
- [`authenticate`](server/src/auth.ts#L208) — `export async function authenticate(request: Request, env: Env): Promise<AuthContext>`

### `server/src/bookingStatus.ts`

- [`requireString`](server/src/bookingStatus.ts#L16) — `function requireString(value: unknown, field: string): string`
- [`readJsonObject`](server/src/bookingStatus.ts#L23) — `async function readJsonObject(request: Request): Promise<Record<string, unknown>>`
- [`notEligible`](server/src/bookingStatus.ts#L36) — `function notEligible(message: string): WorkerError`
- [`handleBookingStatus`](server/src/bookingStatus.ts#L44) — `export async function handleBookingStatus(`

### `server/src/chapa.ts`

- [`requireChapaKey`](server/src/chapa.ts#L77) — `function requireChapaKey(env: Env): string`
- [`compact`](server/src/chapa.ts#L85) — `function compact(input: Record<string, unknown>): Record<string, unknown>`
- [`assertAmount`](server/src/chapa.ts#L91) — `function assertAmount(amountCents: number): number`
- [`assertCurrency`](server/src/chapa.ts#L103) — `function assertCurrency(currency: string): string`
- [`assertMerchantReference`](server/src/chapa.ts#L111) — `function assertMerchantReference(reference: string): string`
- [`assertIdempotencyKey`](server/src/chapa.ts#L123) — `function assertIdempotencyKey(key: string): string`
- [`optionalString`](server/src/chapa.ts#L131) — `function optionalString(value: unknown): string | undefined`
- [`optionalNumber`](server/src/chapa.ts#L135) — `function optionalNumber(value: unknown): number | undefined`
- [`asRecord`](server/src/chapa.ts#L144) — `function asRecord(value: unknown): Record<string, unknown> | undefined`
- [`chapaHttpError`](server/src/chapa.ts#L149) — `function chapaHttpError(status: number): UpstreamError | ValidationError`
- [`readEnvelope`](server/src/chapa.ts#L161) — `async function readEnvelope<T>(response: Response): Promise<ChapaEnvelope<T>>`
- [`assertSuccessfulEnvelope`](server/src/chapa.ts#L175) — `function assertSuccessfulEnvelope<T>(envelope: ChapaEnvelope<T>): void`
- [`referenceFromCheckoutUrl`](server/src/chapa.ts#L181) — `function referenceFromCheckoutUrl(checkoutUrl: string): string | undefined`
- [`buildCustomer`](server/src/chapa.ts#L190) — `function buildCustomer(customer?: ChapaCustomer): Record<string, unknown> | undefined`
- [`createHostedCheckout`](server/src/chapa.ts#L201) — `export async function createHostedCheckout(`
- [`verifyPayment`](server/src/chapa.ts#L264) — `export async function verifyPayment(`
- [`getPaymentMismatchReason`](server/src/chapa.ts#L321) — `export function getPaymentMismatchReason(`
- [`isSuccessfulPayment`](server/src/chapa.ts#L351) — `export function isSuccessfulPayment(`
- [`randomHex`](server/src/chapa.ts#L358) — `function randomHex(byteCount: number): string`
- [`createIdempotencyKey`](server/src/chapa.ts#L363) — `export function createIdempotencyKey(prefix`
- [`createMerchantReference`](server/src/chapa.ts#L368) — `export function createMerchantReference(prefix`

### `server/src/errors.ts`

- [`toApiError`](server/src/errors.ts#L67) — `export function toApiError(error: unknown): ApiError`
- [`successEnvelope`](server/src/errors.ts#L77) — `export function successEnvelope<T>(data: T): ApiEnvelope<T>`
- [`failureEnvelope`](server/src/errors.ts#L81) — `export function failureEnvelope(error: ApiError): ApiEnvelope<null>`
- [`jsonResponse`](server/src/errors.ts#L85) — `export function jsonResponse<T>(`
- [`errorResponse`](server/src/errors.ts#L99) — `export function errorResponse(error: unknown, meta?: Partial<RequestMeta>): Response`

### `server/src/fcm.ts`

- [`sanitizeText`](server/src/fcm.ts#L33) — `function sanitizeText(value: unknown, maxLen: number): string`
- [`sanitizeData`](server/src/fcm.ts#L39) — `function sanitizeData(raw?: Record<string, string>): Record<string, string>`
- [`isInvalidTokenError`](server/src/fcm.ts#L56) — `function isInvalidTokenError(status: number, bodyText: string): boolean`
- [`enqueueNotification`](server/src/fcm.ts#L63) — `export async function enqueueNotification(`
- [`sendFcmNotification`](server/src/fcm.ts#L91) — `export async function sendFcmNotification(`
- [`processNotificationsOutbox`](server/src/fcm.ts#L171) — `export async function processNotificationsOutbox(env: Env): Promise<number>`
- [`handleTestNotification`](server/src/fcm.ts#L218) — `export async function handleTestNotification(`

### `server/src/firebase.ts`

- [`encodeBase64Url`](server/src/firebase.ts#L30) — `function encodeBase64Url(bytes: Uint8Array): string`
- [`decodePemPrivateKey`](server/src/firebase.ts#L38) — `function decodePemPrivateKey(privateKey: string): Uint8Array`
- [`parseServiceAccount`](server/src/firebase.ts#L59) — `function parseServiceAccount(env: Env): FirestoreServiceAccount`
- [`importSigningKey`](server/src/firebase.ts#L89) — `async function importSigningKey(account: FirestoreServiceAccount): Promise<CryptoKey>`
- [`mintAccessToken`](server/src/firebase.ts#L100) — `async function mintAccessToken(env: Env): Promise<CachedToken>`
- [`getOAuthAccessToken`](server/src/firebase.ts#L168) — `export async function getOAuthAccessToken(env: Env): Promise<string>`
- [`getAccessToken`](server/src/firebase.ts#L172) — `async function getAccessToken(env: Env): Promise<string>`
- [`assertSafePath`](server/src/firebase.ts#L213) — `function assertSafePath(path: string): void`
- [`documentsUrl`](server/src/firebase.ts#L226) — `function documentsUrl(env: Env, path: string): string`
- [`toFieldValue`](server/src/firebase.ts#L237) — `function toFieldValue(value: unknown): Record<string, unknown>`
- [`toFields`](server/src/firebase.ts#L260) — `function toFields(document: FirestoreDocument): Record<string, unknown>`
- [`fromFieldValue`](server/src/firebase.ts#L268) — `function fromFieldValue(value: unknown): unknown`
- [`fromFields`](server/src/firebase.ts#L288) — `function fromFields(fields: Record<string, unknown>): FirestoreDocument`
- [`createFirestoreClient`](server/src/firebase.ts#L507) — `export function createFirestoreClient(env: Env): FirestoreClient`
- [`firestoreFieldsForTest`](server/src/firebase.ts#L512) — `export function firestoreFieldsForTest(document: FirestoreDocument): Record<string, unknown>`

### `server/src/firebaseAuth.ts`

- [`requireUid`](server/src/firebaseAuth.ts#L11) — `function requireUid(uid: string): string`
- [`postIdentityToolkit`](server/src/firebaseAuth.ts#L19) — `async function postIdentityToolkit<T>(`
- [`setAuthUserDisabled`](server/src/firebaseAuth.ts#L53) — `export async function setAuthUserDisabled(`
- [`getAuthUserDisabled`](server/src/firebaseAuth.ts#L65) — `export async function getAuthUserDisabled(env: Env, uid: string): Promise<boolean>`
- [`getAuthUsersCreatedAt`](server/src/firebaseAuth.ts#L78) — `export async function getAuthUsersCreatedAt(`

### `server/src/freeBookings.ts`

- [`randomId`](server/src/freeBookings.ts#L15) — `function randomId(byteCount`
- [`handleCreateBookingRequest`](server/src/freeBookings.ts#L24) — `export async function handleCreateBookingRequest(`

### `server/src/index.ts`

- [`makeRequestId`](server/src/index.ts#L64) — `function makeRequestId(): string`
- [`withRequestId`](server/src/index.ts#L69) — `function withRequestId(response: Response, requestId: string): Response`
- [`decodeParam`](server/src/index.ts#L79) — `function decodeParam(value: string): string`
- [`normalizePath`](server/src/index.ts#L87) — `function normalizePath(pathname: string): string`
- [`notFoundResponse`](server/src/index.ts#L92) — `function notFoundResponse(requestId: string): Response`
- [`methodNotAllowedResponse`](server/src/index.ts#L100) — `function methodNotAllowedResponse(requestId: string, methods: Route["method"][]): Response`
- [`buildRoutes`](server/src/index.ts#L119) — `function buildRoutes(request: Request, env: Env): Route[]`
- [`routeRequest`](server/src/index.ts#L371) — `async function routeRequest(request: Request, env: Env, requestId: string): Promise<Response>`

### `server/src/listingFees.ts`

- [`computeInitialListingFee`](server/src/listingFees.ts#L21) — `export function computeInitialListingFee(pricePerMonth: number):`
- [`computePriceAdjustment`](server/src/listingFees.ts#L36) — `export function computePriceAdjustment(`
- [`computeCancellationRefund`](server/src/listingFees.ts#L72) — `export function computeCancellationRefund(listingFeePaidTotal: number): number`

### `server/src/listingLifecycle.ts`

- [`requireDocumentId`](server/src/listingLifecycle.ts#L19) — `function requireDocumentId(value: unknown, field: string): string`
- [`nonNegativeInt`](server/src/listingLifecycle.ts#L30) — `function nonNegativeInt(value: unknown): number`
- [`randomId`](server/src/listingLifecycle.ts#L36) — `function randomId(byteCount`
- [`requireOwnedProperty`](server/src/listingLifecycle.ts#L41) — `async function requireOwnedProperty(`
- [`handleCancelListing`](server/src/listingLifecycle.ts#L54) — `export async function handleCancelListing(`
- [`handleResubmitListing`](server/src/listingLifecycle.ts#L120) — `export async function handleResubmitListing(`

### `server/src/listingPayments.ts`

- [`requireDocumentId`](server/src/listingPayments.ts#L28) — `function requireDocumentId(value: unknown, field: string): string`
- [`requirePositiveInt`](server/src/listingPayments.ts#L39) — `function requirePositiveInt(value: unknown, field: string): number`
- [`readJsonObject`](server/src/listingPayments.ts#L52) — `async function readJsonObject(request: Request): Promise<Record<string, unknown>>`
- [`httpsEnvUrl`](server/src/listingPayments.ts#L65) — `function httpsEnvUrl(value: unknown): string | undefined`
- [`nonNegativeInt`](server/src/listingPayments.ts#L71) — `function nonNegativeInt(value: unknown): number`
- [`requireOwnedProperty`](server/src/listingPayments.ts#L77) — `async function requireOwnedProperty(`
- [`handleListingPaymentIntent`](server/src/listingPayments.ts#L91) — `export async function handleListingPaymentIntent(`
- [`handleListingPriceAdjustment`](server/src/listingPayments.ts#L176) — `export async function handleListingPriceAdjustment(`
- [`verifyAndApplyListingPayment`](server/src/listingPayments.ts#L340) — `export async function verifyAndApplyListingPayment(`
- [`handleGetListingPayment`](server/src/listingPayments.ts#L427) — `export async function handleGetListingPayment(`

### `server/src/media.ts`

- [`escapeRegExp`](server/src/media.ts#L42) — `function escapeRegExp(value: string): string`
- [`randomObjectId`](server/src/media.ts#L46) — `function randomObjectId(): string`
- [`extensionFor`](server/src/media.ts#L51) — `function extensionFor(contentType: string): "jpg" | "png" | "webp"`
- [`requirePlainObject`](server/src/media.ts#L57) — `function requirePlainObject(value: unknown, field`
- [`readJsonObject`](server/src/media.ts#L64) — `async function readJsonObject(request: Request): Promise<Record<string, unknown>>`
- [`requireString`](server/src/media.ts#L74) — `function requireString(value: unknown, field: string): string`
- [`requirePositiveInteger`](server/src/media.ts#L81) — `function requirePositiveInteger(value: unknown, field: string): number`
- [`requireDocumentId`](server/src/media.ts#L88) — `function requireDocumentId(value: unknown, field: string): string`
- [`optionalDocumentId`](server/src/media.ts#L96) — `function optionalDocumentId(value: unknown, field: string): string | null`
- [`safeUid`](server/src/media.ts#L101) — `function safeUid(uid: string): string`
- [`parseMediaKind`](server/src/media.ts#L108) — `function parseMediaKind(value: unknown): MediaKind`
- [`parseVerificationSlot`](server/src/media.ts#L116) — `function parseVerificationSlot(value: unknown): VerificationSlot`
- [`validateImageUpload`](server/src/media.ts#L124) — `function validateImageUpload(body: Record<string, unknown>): string`
- [`assertAvatarKey`](server/src/media.ts#L131) — `function assertAvatarKey(objectKey: string, uid: string): void`
- [`assertPropertyPhotoKey`](server/src/media.ts#L141) — `function assertPropertyPhotoKey(objectKey: string, propertyId: string): void`
- [`assertVerificationKey`](server/src/media.ts#L151) — `function assertVerificationKey(objectKey: string, uid: string, slot: VerificationSlot): void`
- [`requireOwnedProperty`](server/src/media.ts#L161) — `async function requireOwnedProperty(`
- [`verifyUploadedObject`](server/src/media.ts#L176) — `function verifyUploadedObject(`
- [`handleMediaUploadUrl`](server/src/media.ts#L185) — `export async function handleMediaUploadUrl(`
- [`handleMediaFinalize`](server/src/media.ts#L229) — `export async function handleMediaFinalize(`
- [`handleVerificationUploadUrl`](server/src/media.ts#L274) — `export async function handleVerificationUploadUrl(`
- [`handleVerificationFinalize`](server/src/media.ts#L302) — `export async function handleVerificationFinalize(`

### `server/src/membership.ts`

- [`requireDocumentId`](server/src/membership.ts#L26) — `function requireDocumentId(value: unknown, field: string): string`
- [`nonNegativeInt`](server/src/membership.ts#L37) — `function nonNegativeInt(value: unknown): number`
- [`handleMembershipIntent`](server/src/membership.ts#L54) — `export async function handleMembershipIntent(`
- [`verifyAndApplyMembershipPayment`](server/src/membership.ts#L76) — `export async function verifyAndApplyMembershipPayment(`
- [`handleGetMembershipPayment`](server/src/membership.ts#L159) — `export async function handleGetMembershipPayment(`

### `server/src/migration.ts`

- [`requireAdmin`](server/src/migration.ts#L45) — `function requireAdmin(auth: AuthContext): void`
- [`asRecord`](server/src/migration.ts#L51) — `function asRecord(value: unknown): Record<string, unknown> | null`
- [`readBody`](server/src/migration.ts#L56) — `function readBody(value: unknown): Record<string, unknown>`
- [`requireString`](server/src/migration.ts#L63) — `function requireString(value: unknown, field: string): string`
- [`parseRequest`](server/src/migration.ts#L70) — `async function parseRequest(request: Request): Promise<MigrationRequest>`
- [`decodeBase64`](server/src/migration.ts#L112) — `function decodeBase64(value: string): Uint8Array`
- [`extensionFor`](server/src/migration.ts#L131) — `function extensionFor(contentType: string): "jpg" | "png" | "webp"`
- [`randomObjectId`](server/src/migration.ts#L137) — `function randomObjectId(): string`
- [`objectKeyFor`](server/src/migration.ts#L142) — `function objectKeyFor(request: MigrationRequest): string`
- [`patchMigratedField`](server/src/migration.ts#L156) — `async function patchMigratedField(`
- [`handleMigrateBase64`](server/src/migration.ts#L195) — `export async function handleMigrateBase64(request: Request, auth: AuthContext, env: Env): Promise<Response>`

### `server/src/ownerContact.ts`

- [`requireDocumentId`](server/src/ownerContact.ts#L13) — `function requireDocumentId(value: unknown, field: string): string`
- [`isOwnerProfile`](server/src/ownerContact.ts#L24) — `function isOwnerProfile(document: Record<string, unknown>): boolean`
- [`handleGetOwnerContact`](server/src/ownerContact.ts#L34) — `export async function handleGetOwnerContact(`

### `server/src/payments.ts`

- [`requirePlainObject`](server/src/payments.ts#L54) — `function requirePlainObject(value: unknown, field`
- [`readJsonObject`](server/src/payments.ts#L61) — `async function readJsonObject(request: Request): Promise<Record<string, unknown>>`
- [`requireString`](server/src/payments.ts#L71) — `function requireString(value: unknown, field: string): string`
- [`requireDocumentId`](server/src/payments.ts#L78) — `function requireDocumentId(value: unknown, field: string): string`
- [`optionalString`](server/src/payments.ts#L86) — `function optionalString(value: unknown): string | undefined`
- [`safeUid`](server/src/payments.ts#L90) — `function safeUid(uid: string): string`
- [`parseUtcDate`](server/src/payments.ts#L98) — `function parseUtcDate(value: string, field: string): number`
- [`requirePositiveInteger`](server/src/payments.ts#L118) — `function requirePositiveInteger(value: unknown, field: string): number`
- [`randomId`](server/src/payments.ts#L130) — `function randomId(byteCount: number): string`
- [`computeRentalAmount`](server/src/payments.ts#L136) — `function computeRentalAmount(`
- [`httpsEnvUrl`](server/src/payments.ts#L157) — `function httpsEnvUrl(value: unknown): string | undefined`
- [`firstImage`](server/src/payments.ts#L162) — `function firstImage(document: FirestoreDocument): string`
- [`chapaStatusToPaymentStatus`](server/src/payments.ts#L169) — `function chapaStatusToPaymentStatus(raw: string): string`
- [`toPaymentData`](server/src/payments.ts#L177) — `function toPaymentData(`
- [`handlePaymentIntent`](server/src/payments.ts#L199) — `export async function handlePaymentIntent(`
- [`verifyAndApplyPayment`](server/src/payments.ts#L393) — `async function verifyAndApplyPayment(`
- [`hmacSha256Hex`](server/src/payments.ts#L507) — `async function hmacSha256Hex(secret: string, message: string): Promise<string>`
- [`timingSafeEqualHex`](server/src/payments.ts#L522) — `function timingSafeEqualHex(actual: string, expected: string): boolean`
- [`verifyChapaWebhookSignature`](server/src/payments.ts#L533) — `async function verifyChapaWebhookSignature(`
- [`webhookStringField`](server/src/payments.ts#L553) — `function webhookStringField(`
- [`extractWebhookTxRef`](server/src/payments.ts#L565) — `function extractWebhookTxRef(payload: Record<string, unknown>): string | null`
- [`asRecord`](server/src/payments.ts#L585) — `function asRecord(value: unknown): Record<string, unknown> | null`
- [`handleChapaWebhook`](server/src/payments.ts#L595) — `export async function handleChapaWebhook(request: Request, env: Env): Promise<Response>`
- [`handleGetPayment`](server/src/payments.ts#L669) — `export async function handleGetPayment(`

### `server/src/reviews.ts`

- [`requireDocumentId`](server/src/reviews.ts#L16) — `function requireDocumentId(value: unknown, field: string): string`
- [`requireRating`](server/src/reviews.ts#L27) — `function requireRating(value: unknown): number`
- [`requireComment`](server/src/reviews.ts#L40) — `function requireComment(value: unknown): string`
- [`nonNegativeNumber`](server/src/reviews.ts#L52) — `function nonNegativeNumber(value: unknown): number`
- [`handleSubmitReview`](server/src/reviews.ts#L56) — `export async function handleSubmitReview(`
- [`handleAdminDeleteReview`](server/src/reviews.ts#L165) — `export async function handleAdminDeleteReview(`

### `server/src/supabase.ts`

- [`requireConfig`](server/src/supabase.ts#L36) — `function requireConfig(env: Env):`
- [`getBuckets`](server/src/supabase.ts#L46) — `export function getBuckets(env: Env): StorageBuckets`
- [`createSupabaseClient`](server/src/supabase.ts#L53) — `export function createSupabaseClient(env: Env): SupabaseClient`
- [`assertBucket`](server/src/supabase.ts#L64) — `function assertBucket(bucket: string): void`
- [`assertSafeObjectKey`](server/src/supabase.ts#L70) — `export function assertSafeObjectKey(objectKey: string): void`
- [`assertImageUpload`](server/src/supabase.ts#L85) — `export function assertImageUpload(contentType: string, sizeBytes: number): void`
- [`absoluteUrl`](server/src/supabase.ts#L97) — `function absoluteUrl(env: Env, url: string): string`
- [`createStorage`](server/src/supabase.ts#L218) — `export function createStorage(env: Env): SupabaseStorage`
