# RentEasy Codebase Guide

This guide explains the checked-in implementation as a system: the Android client, Cloudflare Worker, Firebase data/security configuration, and maintenance/test tooling. It aims to explain the behavior and boundaries in the code, including places where documentation and implementation status differ. It is not a line-by-line transcription of every Compose layout; use the source links and file map to navigate individual details.

## 1. Repository at a glance

RentEasy is an Android rental-discovery and listing app. The Android app is Kotlin, Jetpack Compose, MVVM, Hilt, Firebase Auth/Firestore, and Room. A TypeScript Cloudflare Worker handles trusted operations that must not be performed with client credentials, including payment and media flows, admin operations, and selected Firestore writes. Firebase Rules constrain direct app access. Supabase Storage is the Worker’s media store.

```text
Android UI (Compose)
  -> ViewModels (StateFlow / coroutines)
  -> domain repository interfaces
  -> Firebase repositories or Worker HTTP repositories
  -> Firestore / Firebase Auth / Cloudflare Worker
                                      -> Chapa, Supabase Storage, FCM
```

The main trust boundary is important: a signed-in Android user has a Firebase ID token, but the Worker verifies that token and performs privileged writes using server credentials. Firestore rules reject direct client writes to payment, booking, audit, outbox, and alert-match records. The app can directly read/write only the user-facing data expressly permitted by rules.

## 2. Build and runtime entry points

### Android startup

`app/src/main/AndroidManifest.xml` declares the app, permissions, `RentEasyApp`, `MainActivity`, and the payment return deep link. `RentEasyApp.kt` is the Hilt application entry point. `MainActivity.kt` initializes the theme controller, configures edge-to-edge window behavior, collects authentication/theme state, installs the Compose navigation graph, and conditionally shows bottom navigation. `onNewIntent` forwards payment return links to the already-running navigation controller.

`ui/navigation/RentEasyNavGraph.kt` starts at a splash route and waits for the auth repository. A live session routes to owner dashboard or renter home according to `User.isOwner`; no session goes to welcome. Login/register, property browsing/detail, map, owner listing, booking, free renter access information, profile, verification, and payment-return routes are wired here. `Screen.kt` centralizes route names and argument builders. Some paths deliberately render `PlaceholderScreen`; the existence of a screen name does not mean a complete feature flow exists.

### Gradle configuration

Root Gradle files establish Android/Kotlin plugin versions and repositories. `app/build.gradle.kts` sets application ID `com.renteasy.app`, SDK 24–34, Java/Kotlin 17, Compose, Hilt, Room schema export, and test dependencies. `renteasy.paymentApiBaseUrl` becomes `BuildConfig.PAYMENT_API_BASE_URL` and defaults to a Worker URL. Keep secrets out of this property: it is compiled into the app. `gradle.properties`, wrapper files, and module settings support reproducible Gradle builds.

The root `package.json` is for Firebase rules tests and the coordinate backfill script, not the Android app. `server/package.json` defines Worker development, deploy, typecheck, and Vitest commands. Worker configuration is in `server/wrangler.toml` and `server/tsconfig.json`.

## 3. Android architecture and code paths

### Domain layer

`domain/model` defines the app’s Kotlin-facing records and enums: `User`, `Property`, `Booking`, `Payment`, and `Review`, plus Ethiopia location data and payment polling policy. Legacy membership fields remain on `User` for safe deserialization of old Firestore profiles, but they no longer control access. These models are the vocabulary the UI should use; Firestore/Worker wire representations are converted by DTOs and repository implementations. Repository interfaces in `domain/repository` describe what the UI needs without exposing Firebase SDK details.

The usual feature path is:

1. A composable observes a ViewModel state flow and emits user actions.
2. The ViewModel validates/coordinates the action, launches a coroutine, and updates loading/success/error state.
3. A repository translates the domain operation to Firestore, Room, or a Worker API call.
4. DTO mapping turns external field names, timestamps, nullability, and status strings into domain values.
5. State is emitted back to Compose, which redraws from the new immutable state.

This separation is practical rather than perfectly uniform: a few screens call Firebase or helper objects directly, and some `Worker*Repository` classes implement concrete endpoints while interfaces are only defined for selected domains.

### Data, cache, and dependency injection

`data/repository/FirebaseAuthRepository.kt` wraps Firebase Auth and user profile data and exposes current-user state. `FirebasePropertyRepository.kt` reads and manages Firestore properties and coordinates local caching. `FirebaseBookingRepository.kt` owns booking-related Firestore access where permitted. `FirebaseOwnerContactRepository.kt` handles owner contact access. Worker-backed repositories/clients cover payments, listing fees, messages, reviews, media, and booking status.

`data/dto` handles serialization boundaries. Property and booking DTOs normalize fields/statuses and protect the domain from backend schema details. Payment, listing payment, media, review, message, and owner-contact DTOs shape requests and responses. `data/api` declares Retrofit endpoints or small API helpers; these are not business logic themselves. `data/network/IdTokenProvider.kt` supplies current Firebase tokens for authenticated Worker requests. `NetworkMonitor.kt` exposes connectivity state. `data/session` provides user/session and pending-payment persistence, including `SharedPrefsPendingPaymentStore`, which lets a checkout survive an external browser handoff.

`data/local` contains Room entities, DAOs, and `AppDatabase`. Property cache and favorites are separate persisted tables. DAO flows support reactive reads; database migrations/schema snapshots protect persisted data across app updates. `FavoritesManager` coordinates the favorite behavior used by the UI. `di/AppModule.kt`, `DatabaseModule.kt`, `PaymentModule.kt`, and `IoDispatcher.kt` bind repository interfaces, Firebase singleton clients, database, network/token/session services, and dispatchers through Hilt.

### UI and navigation

`ui/components` contains shared navigation, images, offline banner, Android intent helpers, and owner-contact state coordination. `ui/theme` contains colors, typography, Material theme, and a stateful light/dark preference controller.

Feature screen/ViewModel pairs:

| Feature | Main code | Behavior |
|---|---|---|
| Authentication | `screens/auth/*`, `navigation/AuthViewModel.kt` | Login, registration, session observation, sign-out and role routing. |
| Home/search | `screens/home/*` | Property feed, search/filter state and navigation into details/maps. |
| Property detail | `screens/detail/*` | Property presentation, owner contact/booking actions and review section. |
| Bookings | `screens/bookings/*` | User’s booking records and review affordances; role-specific route behavior is in navigation. |
| Checkout | `screens/checkout/*` | Starts Worker payment intent, opens hosted Chapa checkout, then polls Worker status. |
| Renter access | `screens/membership/MembershipScreen.kt` | Explains that renter access is free; no checkout or membership prompt remains. |
| Owner | `screens/owner/*` | Owner metrics, listing creation/edit management, location picker, listing-fee payment UI. |
| Map | `screens/map/*` | OpenStreetMap/osmdroid display, coordinate filtering/markers and map lifecycle support. |
| Saved homes | `screens/saved/*` | Favorite list and removal/open-detail actions. |
| Messaging | `screens/messages/*`, `screens/chat/ChatScreen.kt` | Worker-backed message list/actions and chat presentation. |
| Verification | `screens/verification/*` | Document selection/submission and verification status UI. |
| Profile/support | `screens/profile/*` | Profile, edit, payment methods and support/about screens. |
| Alerts | `screens/alerts/PriceAlertsScreen.kt` | Price-alert UI for configured locations and budgets. |

Compose screens own rendering and event forwarding; ViewModels own longer-lived state and asynchronous work. Navigation owns cross-feature routing and arguments. Important route gates include owner identity verification before adding a listing and payment return handling. Renter membership no longer gates booking, messaging, or owner contact.

### Payments on Android

Checkout is a multi-step asynchronous flow. The app sends an authenticated intent request to the Worker, receives a transaction reference and hosted URL, persists pending transaction context, launches Chrome Custom Tabs, and receives `renteasy://payment/return`. The return URL is only a signal to resume; it is not proof of payment. The app polls `GET /payments/{txRef}` according to `PaymentPollingConfig` and displays the Worker-confirmed result. A similar Worker-backed path exists for owner listing fees. New renter membership payment intents are disabled; old membership payment references remain readable for reconciliation.

### Persistence and offline behavior

Room stores selected property/favorite data locally; it is a cache and local user convenience, not the authoritative payment or booking ledger. Firestore remains the remote source for listings and user records. The network monitor and offline banner surface connection state. Whether a particular feature works offline depends on its repository and should not be inferred from the presence of Room alone.

## 4. Cloudflare Worker

### HTTP dispatch and common response rules

`server/src/index.ts` is the Worker entry point. It normalizes paths, builds a route table, matches method and regular expression, decodes route parameters, authenticates protected routes, and adds an `x-request-id`. `/health` and `/admin` are public; other registered routes use Firebase authentication unless explicitly marked public. Wrong methods return 405 with `Allow`; unknown paths return 404. Handlers generally catch domain errors and return the shared JSON envelope.

The registered API surface is: `GET /health`, `GET /admin`, `GET /admin/session`, `GET /admin/verifications`, `POST /admin/verifications/{uid}/decision`, `GET /admin/users`, `POST /admin/users/{uid}/status`, `POST|GET /admin/messages`, `GET /my/messages`, `GET /admin/properties`, `POST /admin/properties/{id}/decision`, `POST /media/upload-url`, `POST /media/finalize`, `POST /verifications/upload-url`, `POST /verifications/finalize`, `GET /admin/verifications/{uid}/documents`, `GET /admin/verifications/{uid}/documents/{slot}/url`, `POST /webhooks/chapa`, `POST /payments/intent`, `GET /payments/{txRef}`, `POST /reviews`, `POST /listings/payment/intent`, `GET /listings/payment/{txRef}`, `POST /membership/intent` (disabled; returns HTTP 410), `GET /membership/payment/{txRef}` (legacy status reconciliation), `GET /owners/{uid}/contact`, `POST /listings/{id}/price-adjustment`, `POST /listings/{id}/cancel`, `POST /listings/{id}/resubmit`, `POST /admin/properties/{id}/review`, `POST /admin/migrate/base64`, `POST /bookings/request`, `POST /bookings/{id}/status`, `POST /notifications/test`, and `POST /admin/reviews/{propertyId}/{reviewId}/delete`. Except for the two public routes, authorization is still required; the webhook applies its own provider signature checks. For exact JSON fields and status codes, inspect each handler and `docs/API_CONTRACT_B5.md` rather than inferring from the path.

`errors.ts` defines typed status/error codes, validation/upstream errors, and the `{ok,data,error}` response helpers. `types.ts` centralizes Worker environment bindings, auth context, and response/domain data shapes. All Worker secrets are bindings, not source constants.

### Authentication and Firestore access

`auth.ts` parses Firebase JWTs, fetches/caches Firebase public JWKs, checks the RS256 signature with Web Crypto, and validates issuer, project audience, expiry, issued-at, and subject. Unknown key IDs trigger one forced key refresh. `firebase.ts` uses the configured service account to create authenticated Firestore REST access. `firebaseAuth.ts` contains Firebase Auth REST support used by the admin client/session flow. Admin privilege is established from a trusted token claim and/or server-side admin data checks in handlers; a client-provided boolean is not sufficient.

Handlers enforce ownership and status transitions before writing. Firestore Admin REST writes bypass Firestore Security Rules, so each Worker handler must perform its own authorization and input validation.

### Media and private verification files

`supabase.ts` configures the Supabase service-role client, bucket names, upload constraints and safe object-key checks. `media.ts` issues short-lived signed upload URLs using server-generated object keys, checks caller identity and property ownership, validates content type/size and verifies the uploaded object before finalizing metadata. Public avatar/property media can be referenced by URL; private verification files are stored under per-user/per-slot keys and are not saved as public download URLs. Admin document viewing uses short-lived signed URLs and audit logging.

### Payments, listing lifecycle, membership, booking, reviews

`payments.ts` creates renter payment intents, records pending transactions, verifies payment through Chapa/webhook paths, and exposes a status endpoint for polling. `chapa.ts` encapsulates Chapa HTTP/signature behavior. `listingPayments.ts` and `listingFees.ts` handle one-time listing fee calculations/intent and paid status; `listingLifecycle.ts` handles owner cancellation/resubmission transitions. `membership.ts` rejects new membership intents and retains verification for historical membership ledgers. `freeBookings.ts` and `bookingStatus.ts` handle booking creation/status changes. `ownerContact.ts` checks the signed-in caller and target owner before revealing contact details. `reviews.ts` validates review submissions and trusted aggregate updates. Follow each handler’s explicit status guards: payment callbacks and retries must be idempotent because external systems can repeat requests.

### Notifications and migration

`fcm.ts` handles FCM token/outbox processing and notification testing hooks. Outbox records allow trusted asynchronous notification work. `migration.ts` and `scripts/migrate-base64-via-worker.mjs` support moving legacy base64 media into object storage. `scripts/backfill-property-coordinates.mjs` fills missing property coordinates; inspect its options and credentials before running against live data.

### Admin UI and admin modules

The public `/admin` route serves HTML from `admin/page.ts`; the browser client is split across `admin/client*.ts`, `admin/styles.ts`, and `admin/markup.ts`. The UI calls protected Worker APIs for sessions, users, verification review, property review, and messages. Server handlers in `admin/*.ts` validate admin identity, read/write data and record audit actions. Older top-level files such as `adminPage.ts`, `adminUsers.ts`, `adminProperties.ts`, `adminVerifications.ts`, `adminListingReview.ts`, and `adminCommon.ts` are compatibility/older module surfaces; trace imports from `index.ts` to identify the active implementation before changing either copy.

## 5. Data and security model

`firestore.rules` defines direct-client capabilities. Users may access their own profile and nested alerts/devices, while protected trust/aggregate fields are guarded. Property reads are public only for approved/active statuses, with owner/admin access; owners cannot directly self-approve or modify protected payment/rating fields. Bookings, payments, listing/membership payments, audit logs, notification outbox, and alert matches are Worker-written. Chat access is participant-based and requires sign-in; no membership status is required. Verification submissions are constrained to the applicant and pending/rejected lifecycle. Support/report creation is scoped to the signed-in user.

`storage.rules` documents Firebase Storage protections and limits, including private verification access and image validation. Current documentation describes Supabase as the live media path, while these rules remain useful for emulator validation and legacy fallback paths. `firestore.indexes.json` contains composite query indexes required by the app/Worker. `firebase.json` points Firebase CLI to rules/indexes and local emulator ports. `tests/firestore` and `tests/storage` exercise rule allow/deny behavior with Firebase rules-unit-testing.

Security invariant: client state is not authorization. Direct Firestore rules and Worker handlers must re-check user, owner, payment, and status facts. Membership state is no longer an authorization condition.

## 6. Configuration, scripts, and operations

`app/google-services.json` selects the Android Firebase project. Worker secrets (Firebase service account, Chapa secret/webhook secret, FCM settings, Supabase URL/service-role key) belong in Cloudflare secrets or ignored local `.dev.vars`. Never commit service-role, service-account private-key, or payment secrets. `scripts/check-no-secrets.sh` is a repository hygiene check. `docs/secret-rotation.md` and `docs/OPERATIONS_RUNBOOK.md` cover operational procedures. `docs/OSMDROID_MAP.md` documents map setup and manual verification.

Repository docs include `README.md`, `SECURITY.md`, `PRIVACY.md`, `TESTING.md`, `IMPLEMENTATION_PLAN.md`, `MOBILE_APPLICATION_ANALYSIS_AND_PROPOSAL.md`, `RENTEASY_3_PERSON_EXECUTION_PLAN.md`, API contract `docs/API_CONTRACT_B5.md`, and the six reports under `docs/rent-easy-analysis/`. These are design, testing, privacy, and planning context; where they disagree with code, active route wiring and handler implementations determine runtime behavior. `app/schemas` stores Room schema versions. `app/src/test` contains unit/repository/model/UI-state tests and `app/src/androidTest` contains device/emulator UI/intent tests.

## 7. Source file map

This is a directory-level index of the checked-in production source. Files grouped under a heading share the responsibility described there; individual names identify the implementation to open.

### Android production files

- App shell: `MainActivity.kt`, `RentEasyApp.kt`.
- DI: `di/AppModule.kt` (repository/Firebase bindings), `di/DatabaseModule.kt` (Room), `di/PaymentModule.kt` (payment HTTP setup), `di/IoDispatcher.kt` (IO qualifier).
- Models: `domain/model/{Booking,EthiopiaGeo,Payment,PaymentPollingConfig,Property,Review,User}.kt`.
- Contracts: `domain/repository/{AuthRepository,BookingRepository,OwnerContactRepository,PaymentRepository,PropertyRepository,ReviewRepository}.kt`.
- Persistence: `data/local/{AppDatabase,FavoriteDao,FavoriteEntity,PropertyDao,PropertyEntity}.kt`; `data/FavoritesManager.kt`.
- Network/API: `data/api/{BookingStatusApi,ListingPaymentApi,MediaApi,MessagesApi,OwnerContactApi,PaymentApi,ReviewApi,SupportEmailSender}.kt`; `data/network/{IdTokenProvider,NetworkMonitor}.kt`.
- Wire formats and image URLs: `data/dto/{BookingDto,ListingPaymentDto,MediaDto,MessageDto,OwnerContactDto,PaymentDto,PropertyDto,ReviewDto}.kt`; `data/image/MediaUrls.kt`.
- Repository implementations: `data/repository/{FirebaseAuthRepository,FirebaseBookingRepository,FirebaseOwnerContactRepository,FirebasePropertyRepository,WorkerBookingStatusClient,WorkerListingPaymentRepository,WorkerMediaUploader,WorkerMessagesRepository,WorkerPaymentRepository,WorkerReviewClient,WorkerReviewRepository}.kt`.
- Session: `data/session/{PendingPaymentStore,SessionProvider}.kt`.
- Navigation: `ui/navigation/{AuthViewModel,RentEasyNavGraph,Screen}.kt`.
- Shared UI: `ui/components/{IntentUtils,OfflineBanner,OwnerContactViewModel,RentEasyBottomNav,RentEasyImage}.kt`; `ui/theme/{Color,Theme,ThemeController,Type}.kt`.
- Screens: `ui/screens/alerts/PriceAlertsScreen.kt`; `auth/{CreateAccountScreen,LoginScreen,LoginViewModel,RegisterViewModel}.kt`; `bookings/{MyBookingsScreen,MyBookingsViewModel}.kt`; `chat/ChatScreen.kt`; `checkout/{CheckoutScreen,CheckoutViewModel}.kt`; `detail/{PropertyDetailScreen,PropertyDetailViewModel,ReviewsSection}.kt`; `home/{HomeScreen,HomeViewModel}.kt`; `map/{MapScreen,MapViewModel,OsmMapSupport}.kt`; `membership/MembershipScreen.kt`; `messages/{MessagesScreen,MessagesViewModel}.kt`; `owner/{AddPropertyScreen,AddPropertyViewModel,ListingActionDialogs,ListingManagementViewModel,MyListingsScreen,OwnerDashboardScreen,OwnerDashboardViewModel,PropertyLocationPicker}.kt`; `owner/payment/{ListingPaymentComponents,ListingPaymentUiState,ListingPaymentViewModel}.kt`; `profile/{AboutSupportScreen,EditProfileScreen,PaymentMethodsScreen,ProfileScreen}.kt`; `saved/{SavedHomesScreen,SavedHomesViewModel}.kt`; `verification/{IdentityVerificationScreen,VerificationComponents,VerificationStatusScreen}.kt`; `welcome/WelcomeScreen.kt`; `PlaceholderScreens.kt`.

### Worker production files

- Dispatch/common: `index.ts`, `types.ts`, `errors.ts`.
- Auth/Firebase/Storage: `auth.ts`, `firebaseAuth.ts`, `firebase.ts`, `supabase.ts`, `media.ts`.
- Transactions and domain handlers: `payments.ts`, `chapa.ts`, `listingPayments.ts`, `listingFees.ts`, `listingLifecycle.ts`, `membership.ts`, `freeBookings.ts`, `bookingStatus.ts`, `ownerContact.ts`, `reviews.ts`, `fcm.ts`, `migration.ts`.
- Admin server and browser client: `admin.ts`, `adminCommon.ts`, `adminListingReview.ts`, `adminPage.ts`, `adminProperties.ts`, `adminUsers.ts`, `adminVerifications.ts`; active modular admin directory `admin/{clientActions,clientCore,clientReview,clientUsers,common,index,listingReview,markup,messages,page,properties,session,styles,users,verifications}.ts`.

## 8. Status cautions when reading features

The root README is aspirational in a few areas. In particular, inspect the implementation and Worker README before assuming Telebirr, full admin workflows, real-time chat, verification uploads, price alerts, or Android consumption of every media API is complete. The Worker README records pending integrations, while code can contain partial handlers or UI placeholders. A route, DTO, or planned document alone does not demonstrate an end-to-end working feature. Useful trace method: find the Compose event, its ViewModel call, the repository method, the HTTP/Firestore endpoint, and the corresponding rule/Worker authorization check.

## 9. How to trace a feature deeply

For any behavior, start at the screen and follow one action end to end. Record the state before and after the action, coroutine/error handling, DTO conversion, network contract, server-side ownership/status checks, persistent writes, and rules. For an asynchronous payment, include intent creation, hosted checkout, deep link, poll, final verification, and idempotent persistence. For uploads, include MIME/size validation, generated key, signed upload, object existence verification, ownership check, metadata write, and private/public access policy. This sequence exposes missing wiring much faster than reading screens in isolation.

## 10. Module-by-module behavior reference

### Property discovery and cache

`PropertyRepository` is the UI-facing listing contract. `FirebasePropertyRepository` streams Firestore snapshots through callback flows, maps each document through `PropertyDto`, applies visibility rules, and coordinates a Room snapshot. Public listing status matters: the app’s map additionally includes only `APPROVED` and `AVAILABLE`; the Firestore public-read rule permits `APPROVED`, `AVAILABLE`, `RESERVED`, and `RENTED`. Owner queries include a caller’s own non-public listings. The repository records cache/network provenance and last sync so Home/Saved Homes can show offline state. Cached entries are not automatically equivalent to current public listings; the repository filters stale private entries when converting cached records.

`HomeViewModel` combines repository flow, category selection and debounced search. Search checks title, location, district, and description; category is an in-memory filter. It does not send each keystroke to Firestore. `SavedHomesViewModel` intersects cached/listed properties with favorite IDs. `FavoritesManager` and `FavoriteDao` provide persistence and toggling. This makes the screen reactive, but favorites are local unless a separate user sync path is added.

### Property details, contact, and reviews

`PropertyDetailViewModel` observes a selected property ID, favorite state and review state, and exposes retry/load-more behavior. It submits free booking requests through `WorkerListingPaymentRepository` (despite the class name), not by writing a booking from the client. Owner phone is fetched through `OwnerContactRepository`; it is intentionally kept out of public listing documents. The Worker’s contact handler verifies the caller profile and owner relationship before returning it; membership is not required.

Reviews are read from the property’s review subcollection by `WorkerReviewRepository`/Firestore and submitted through `WorkerReviewClient` to `POST /reviews`. `ReviewDto` tolerates camelCase/snake_case fields and several timestamp encodings, but only maps a submission as successful when the persisted review ID and request identifiers/rating match. `MyBookingsViewModel` permits a review only for a completed booking owned by the signed-in renter, loads already-reviewed booking IDs, limits comments to 1,000 characters, and handles duplicates as a terminal UI condition. The Worker repeats all eligibility checks (booking ownership, completed state, matching property, rating, duplicate) and maintains aggregate rating/count; admin deletion recomputes the aggregate. Thus the client’s verified badge and eligibility are presentation conveniences, not evidence on their own.

### Booking lifecycle

`POST /bookings/request` validates an ID, requires eligible identity verification, confirms that the property is public/bookable and not owned by the caller, loads the user/property records, then creates a pending booking with server-side dates and price calculation. It is a free request endpoint, distinct from the Chapa checkout flow represented by `POST /payments/intent`. Do not assume every booking requires a paid renter transaction.

`FirebaseBookingRepository` exposes renter/owner booking snapshot flows and one-booking observation. A status update is sent via `WorkerBookingStatusClient`; direct Firestore client writes cannot change trusted booking state. Worker `bookingStatus.ts` allows only `CONFIRMED`, `COMPLETED`, and `CANCELLED`, then checks actor and current state: owner confirms, owner marks completion/reservation, renter or owner can cancel under allowed conditions. Confirmation checks for overlapping active reservations; property status changes track reservation/cancellation. The handler updates status metadata and enqueues/sends notifications. `MyBookingsViewModel` handles renter cancellation and review submission; `OwnerDashboardViewModel` derives pending/accepted lists and earnings/occupancy summaries and dispatches owner actions. The UI labels “completed” and “reserved” differently in places, so the Worker’s transition code is the authoritative state machine.

### Checkout and payment safety

The checkout state in `CheckoutViewModel` uses phases `IDLE → CREATING_INTENT → OPENING_CHECKOUT/AWAITING_PAYMENT → VERIFYING → SUCCESS|FAILED|CANCELLED|TIMEOUT`. It calculates UTC calendar day boundaries, requires end date after start, estimates a 3% service fee, and obtains a Worker intent. The total displayed on Android is an estimate; Worker-side price/date calculation and payment verification are authoritative. A transaction is persisted in `PendingPaymentStore` so app resume/deep link can recover it. A return `tx_ref` is checked against the signed-in user and Worker status. Polling stops on terminal status or configured timeout; a network failure/unknown status does not become success. “Verification delayed” is a reconciliation state because the provider may have charged while callback processing is pending.

Worker `payments.ts` owns ledger creation and final booking/payment updates. `chapa.ts` creates hosted checkout with merchant/idempotency references, verifies provider responses and checks webhook signatures. The webhook is unauthenticated by Firebase but must validate the provider secret/signature and then retrieve/verify the transaction before applying state. Intent/status handlers enforce caller ownership. Amount, currency, transaction reference, and related booking/property identity are checked before any paid transition. A repeat verification returns existing terminal state rather than applying the same transition twice. Android `PaymentStatus.fromServer` maps unknown strings to `PENDING`, deliberately failing closed.

### Membership

Paid renter membership has been removed. The profile route remains as a free-access information page. The Worker rejects new `POST /membership/intent` requests with HTTP 410; the status endpoint and Chapa webhook can still reconcile pre-existing membership payment references. Legacy membership fields remain on the user document and payment records remain in Firestore for backward compatibility, but no renter operation checks them.

### Owner listing creation and fee lifecycle

`AddPropertyViewModel` stores a draft form, validates text/price and location, and tracks uploaded image URLs. `PropertyLocationPicker` uses `EthiopiaGeo` to validate points within Ethiopia and marks a user-selected pin exact; unresolved legacy/location text can resolve to an approximate known centroid. `EthiopiaGeo.resolve` rejects invalid coordinates and falls back only when the district matches a known centroid. A listing without a resolvable coordinate should not be silently pinned to an unrelated place. On submit the app creates an owner listing in an allowed pending/draft status, then initiates the listing fee workflow.

`listingFees.ts` centralizes ETB fee math: initial fee is 3% of listed price, with Chapa amount conversion; price increases charge only the fee delta, price decreases compute a refund delta, unchanged prices are no-ops, and cancellation returns the refundable remaining paid fee. Values are validated and bounded. `listingPayments.ts` requires property ownership, issues one-time payment ledger/Chapa checkout, and applies the fee only after independent provider verification; the paid listing moves to `PENDING_REVIEW`. Price adjustment and cancellation update both property and ledger records. `listingLifecycle.ts` only lets the owner resubmit a paid listing whose status is `CHANGES_REQUESTED`, moving it to `PENDING_REVIEW`; cancellation is constrained by status and records refund details. Admin review handlers can approve, reject, or request changes, with an audit trail. Client `ListingManagementViewModel` maps these outcomes into checkout callbacks/messages; it does not decide whether the payment succeeded.

`OwnerDashboardViewModel` derives counts, pending bookings, earnings and occupancy from owner listing/booking streams; these are UI analytics and may not be a financial ledger. `MyListingsScreen` presents owner listings and actions; `ListingActionDialogs.kt` holds confirmation/edit/payment dialogs. `ListingPaymentUiState`, `ListingPaymentComponents`, and `ListingPaymentViewModel` isolate listing checkout display and status polling from the add-listing form.

### Media upload sequence

`WorkerMediaUploader` reads a local URI, downsamples/encodes image bytes, requests a signed upload URL with actual media type/size, PUTs bytes directly to Supabase, then calls finalize. Public media kinds are avatar and property photo. Verification uses allowed slots and returns a private object key, not a permanent public URL. Server-generated IDs prevent callers selecting arbitrary paths; finalize verifies the key shape, ownership, and uploaded object. Server limits are 5 MB and JPEG/PNG/WebP. Admin retrieval creates a short-lived signed URL and writes an audit log when a verification document is viewed.

`MediaUrls.kt` normalizes/identifies media URL forms for display. `RentEasyImage.kt` centralizes Coil image loading and fallback presentation. `FirebaseAuthRepository.uploadAvatar` and the Worker uploader coexist, as do legacy Firebase Storage rules; determine which path is actually called in each flow before assuming Supabase migration is complete. The server README explicitly calls out incomplete Android Media API consumption in its status section.

### Verification and role setup

The UI screens in `screens/verification` collect identity/ownership files and display status; `VerificationComponents` contains reusable status/document widgets. `UserVerificationLevel` distinguishes `BASIC`, `PENDING_REVIEW`, `ID_VERIFIED`, and `FULLY_VERIFIED`. Navigation gates listing creation on an eligible verification level, but the server and rules must enforce the same condition for trusted actions. Worker `/verifications/upload-url` and `/verifications/finalize` store private object keys and mark the submission pending; admins can list, inspect, and decide. User documents never contain a private downloadable URL. Rules allow an applicant to create/update a pending submission under constrained status transitions, while admin decisions go through the Worker because direct client writes are denied.

### Messaging, notifications, alerts, and support

`WorkerMessagesRepository` fetches `/my/messages`, and `MessagesViewModel` retains the last successful list when refresh fails. `MessagesScreen` renders server/admin announcements. This is separate from participant chat, whose `ChatScreen` and Firestore rules use `chats/{chatId}/messages`; chat access requires sign-in and participant identity, with no membership gate. The current server message endpoints support admin sending and user reads, but do not by themselves provide a full real-time chat backend.

`fcm.ts` sanitizes title/body/data, loads device tokens, sends FCM messages, removes invalid tokens and retries outbox work with bounded attempts. Booking transitions can enqueue notifications. `POST /notifications/test` is an admin diagnostic endpoint. The outbox is inaccessible to clients. `PriceAlertsScreen` and nested `users/{uid}/price_alerts` rules provide the alert UI/storage surface; `alert_matches` are trusted writes. Do not infer that every alert matching/notification job is scheduled merely because the rules and UI exist.

`SupportEmailSender` and `AboutSupportScreen` provide support contact behavior. Firestore `support_tickets` and `reports` rules permit authenticated users to create their own `OPEN` records, with admin-only subsequent changes. App support flows should be checked to see whether they send email, create a ticket, or both.

### Map and geospatial model

`MapViewModel` reuses the property stream, filters map pins to approved/available listings, applies `EthiopiaGeo.resolve`, and keeps camera state across recompositions. Query filtering is client-side over loaded listings and matches title/district/location/category. It has explicit refresh/error/loading state. `OsmMapSupport` and `MapScreen` host osmdroid, configure tile behavior and lifecycle, and render approximate/exact precision distinctly. `PropertyLocationPicker` uses the same coordinate model. Current search is not a scalable geospatial index; it is a bounded MVP over downloaded properties. The coordinate backfill script can populate approximate district centroids and must keep in sync with the Kotlin centroid map.

### Authentication, profile, theme, and Android helpers

`FirebaseAuthRepository` listens for Firebase auth changes, loads `users/{uid}`, maps role/verification/membership, and exposes a `StateFlow`. Sign-up creates auth identity and a constrained profile; profile update/avatar/verification methods handle their own failure results. Firebase Auth credentials are not stored in the domain model. `AuthViewModel`, `LoginViewModel`, and `RegisterViewModel` present these repository operations to the routes. `SessionProvider` provides a compact current-session view; `IdTokenProvider` refreshes Firebase ID tokens for Worker calls.

`RentEasyBottomNav` changes tabs according to owner/renter role and uses saved navigation state. `IntentUtils` centralizes safe external intents/Chrome Custom Tabs handling. `OfflineBanner` consumes combined repository/network state. `ThemeController` owns a process-level `StateFlow` initialized from system dark mode; `Theme.kt`, `Color.kt`, and `Type.kt` apply Material tokens. `EditProfileScreen`, `ProfileScreen`, `PaymentMethodsScreen`, and `AboutSupportScreen` are route-level presentations; `PlaceholderScreens.kt` explicitly represents unfinished routes.

## 11. Worker module details and failure boundaries

### Shared primitives

`firebase.ts` converts Firestore documents between REST field wrappers and plain values and provides get/list/patch/create operations. Query filters, field masks, and document names are therefore security- and correctness-sensitive. `admin/common.ts` centralizes admin requirement, ID/body validation, safe display values, paging/status parsing and audit writes. `errors.ts` maps known domain errors to stable codes/statuses; unexpected failures become generic internal errors so provider details are not exposed to clients.

### Admin actions

`admin/users.ts` lists user records and applies allowed account status changes. `admin/verifications.ts` lists pending applicants, checks decision values/reasons, updates verification and user levels, and handles signed document URLs/auditing. `admin/properties.ts` lists/reviews properties and records decision/comment/audit fields. `admin/listingReview.ts` supports a separate listing review contract. `admin/messages.ts` sends admin messages and returns a user’s messages. `admin/session.ts` exposes the caller’s trusted admin identity. `admin/page.ts` composes HTML, styles and JS fragments; split `client*` files are browser-side logic, not server authorization. Admin UI requests still pass through authenticated routes.

### Storage and migration

`SupabaseStorage` wraps signed upload creation, object existence checks, public URL generation, and short-lived private download links. `assertSafeObjectKey` prevents traversal/unsafe segments; `assertImageUpload` restricts supported image types and size. `media.ts` binds these primitives to user/property ownership. `migration.ts` accepts legacy base64 content only through a constrained Worker path and persists converted media references. The migration script is a one-off operational tool; it should be run with least privilege and against a known target set.

## 12. Test and document map

Android tests mirror boundaries: DTO tests validate mapping, Room tests validate entities/queries/migrations, repository tests use fake HTTP servers, ViewModel tests check state transitions, and UI/instrumentation tests cover Compose interactions/intents. Worker `npm run typecheck` checks TypeScript types and `npm test` runs Worker Vitest suites. Root `npm run test:rules` runs Firestore and Storage emulator rule tests. This guide did not execute tests; consult `TESTING.md` for exact prerequisites and commands.

Documentation by purpose: `README.md` is the product/build overview; `server/README.md` covers Worker setup and currently implemented/pending status; `docs/API_CONTRACT_B5.md` is a contract reference; `SECURITY.md`, `PRIVACY.md`, `docs/secret-rotation.md`, and `docs/OPERATIONS_RUNBOOK.md` cover security, privacy and operations; `docs/OSMDROID_MAP.md` covers map behavior. Root planning reports describe proposals and should not be read as proof of shipped behavior.
