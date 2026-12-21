# RentEasy — Full Project Defect & Readiness Report

- **Date:** 2026-12-21
- **Branch:** `feature/renter-membership`
- **Scope:** Android client (`app/`), Cloudflare Worker (`server/`), Firestore/Storage rules, admin web console, CI, documentation, project structure.
- **Method:** Read-only code audit; findings verified against source. No application code was changed as part of this report.
- **Deployment snapshot:** Worker is deployed with the renter-membership changes, owner-contact gating, and admin console claim gate. The new admin (`neo73580@gmail.com`) is active; the previous admin was deleted. Updated `firestore.rules` are **not yet deployed** (Firebase CLI login expired).

## Severity Scale

| Level | Meaning |
|---|---|
| **CRITICAL** | Security bypass, live data pollution, or a core feature completely broken in production. |
| **HIGH** | Broken business flow, incorrect charges/refunds, dead primary feature, or serious data/privacy risk. |
| **MEDIUM** | Incorrect edge-case behavior, scalability/performance issue, or degraded UX. |
| **LOW** | Dead code, polish, accessibility, docs, or repo hygiene. |

---

## 1. Release-Blocking Issues (Fix First)

| ID | Severity | Issue | Evidence |
|---|---|---|---|
| C1 | CRITICAL | **Self-assigned `isOwner: true` bypasses renter membership, chat gating, and owner-contact gating.** The `users/{uid}` create rule locks `isAdmin`, `verificationLevel`, rating, and membership fields, but not `isOwner`. Signup writes client-supplied `isOwner`, and membership/chat/contact checks trust raw `isOwner` before any admin verification. | `firestore.rules:22-41,47-61`; `app/.../FirebaseAuthRepository.kt:140-149`; `app/.../Membership.kt:30`; `server/src/membership.ts:57-67`; `server/src/ownerContact.ts:51-57` |
| C2 | CRITICAL | **Demo listings are seeded into the live Firestore collection.** Repository `init` reads `properties.limit(1)` and, if empty, writes 3 fabricated `APPROVED` listings (owner IDs `1–3`, Unsplash images) using a fire-and-forget coroutine scope that is never cancelled. | `app/.../FirebasePropertyRepository.kt:54-125` |
| C3 | CRITICAL | **Push notifications cannot work end-to-end.** (a) `wrangler.toml` defines no `[triggers] crons`, so the exported `scheduled()` handler never runs and `notifications_outbox` is never drained. (b) FCM device lookup passes `collectionId: "users/<uid>/devices"` at project root, which is not a valid Firestore `collectionId`; the query fails on every send. | `server/wrangler.toml:1-14`; `server/src/index.ts:423-425`; `server/src/fcm.ts:101-103,168-213`; `server/src/firebase.ts:390-425` |
| H1 | HIGH | **Fake owner chat replies are injected into production conversations.** For `ownerId` `1`, `2`, or `3`, the renter client auto-writes hard-coded messages with `senderId = ownerId`, impersonating the owner and poisoning real chats. | `app/.../chat/ChatScreen.kt:381-415` |
| H2 | HIGH | **Booking-status handler is duplicated.** It commits twice, sends two notifications, and on `COMPLETED` the second push says "Booking cancelled". `CONFIRMED` sets the property `RESERVED` only in the second commit, so a failure between commits leaves inconsistent state. | `server/src/bookingStatus.ts:99-202` |
| H3 | HIGH | **Legacy `/payments/intent` bypasses membership and property eligibility.** It rejects only `REJECTED/RENTED/RESERVED`, so `DRAFT`, `PENDING_REVIEW`, `CHANGES_REQUESTED`, `CANCELLED`, `PENDING`, and unpaid listings can be booked and paid. It does not call `membershipAccessStatus` and does not validate future dates. A stale successful payment can resurrect a cancelled booking. | `server/src/payments.ts:197-229,328-396` |
| H4 | HIGH | **Membership navigation loop.** Home forces pending/expired renters to Membership; tapping "Continue to Home" pops/recreates Home, resetting the prompt flag, immediately bouncing them back to Membership. | `app/.../navigation/RentEasyNavGraph.kt:142-171`; `app/.../membership/MembershipScreen.kt:164-169` |
| H5 | HIGH | **Chat list query is blocked by Firestore rules.** `ChatListScreen` listens to the entire unfiltered `chats` collection and filters client-side. Rules require participant fields to equal `request.auth.uid`, so the query is rejected with `PERMISSION_DENIED` and the conversation list never loads. | `app/.../chat/ChatScreen.kt:475-505`; `firestore.rules:188-192` |

---

## 2. Detailed Findings by Area

### 2.1 Authentication, Roles, and Membership

| ID | Severity | Finding | Evidence |
|---|---|---|---|
| A1 | CRITICAL | `isOwner` self-assignment bypass (see C1). Fix: either lock `isOwner` on profile create/update until admin verification approves it, or separate onboarding intent from verified owner status and gate privileges on `verificationLevel` / server-set `ownerStatus`. | `firestore.rules:47-61`; `server/src/admin/verifications.ts:251-259` |
| A2 | HIGH | Client-side method writes `verificationLevel` directly to `users/{uid}` (`updateVerificationLevel`). Currently unused, but violates the trust boundary and should be removed or locked by rules. | `app/.../FirebaseAuthRepository.kt:263-274`; `app/.../AuthViewModel.kt:42-44` |
| A3 | MEDIUM | Membership payment state (`txRef`) is not saved in `SavedStateHandle`; leaving the Membership screen or process death loses an in-progress payment, and polling times out at 180 s. | `app/.../membership/MembershipViewModel.kt:49-155` |
| A4 | MEDIUM | Listing payment state has the same persistence problem; `retry()` only resumes if the ViewModel survives, otherwise it creates a new intent. | `app/.../owner/payment/ListingPaymentViewModel.kt:30-129` |
| A5 | MEDIUM | `runCatching` wraps suspend calls in several repositories (`WorkerListingPaymentRepository`, `WorkerMembershipRepository`, `WorkerMessagesRepository`), swallowing `CancellationException`. A cancelled poll can look like an empty status and loop until timeout. | `app/.../data/repository/WorkerListingPaymentRepository.kt:33-112`; `WorkerMembershipRepository.kt:16-30`; `WorkerMessagesRepository.kt:14-22` |
| A6 | MEDIUM | Auth profile snapshot listener is never removed when the user document is missing; listener errors are silently ignored. `User` mapping drops `joinedAt` and `rating` on every update. | `app/.../FirebaseAuthRepository.kt:69-102` |
| A7 | MEDIUM | Malformed Firebase ID tokens throw raw `DOMException`/`SyntaxError` from `atob`/`JSON.parse`, which are mapped to HTTP 500 instead of 401. | `server/src/auth.ts:30-50,146-178`; `server/src/errors.ts:67-103` |
| A8 | MEDIUM | Disabled accounts are not checked during API authentication. A disabled user can continue calling Worker endpoints until their ID token expires (~1 hour). Disable also patches Auth and Firestore separately, allowing partial failure. | `server/src/auth.ts:131-206`; `server/src/admin/users.ts:178-200`; `server/src/firebaseAuth.ts:65-75` |
| A9 | HIGH | Admin console stores `idToken` and `refreshToken` in `localStorage`, restores without checking stored expiry, and logout does not revoke the refresh token. The `/admin` CSP permits `unsafe-inline` scripts and lacks `frame-ancestors`. | `server/src/admin/clientCore.ts:6,52-82,203-226`; `server/src/admin/clientActions.ts:255-260`; `server/src/index.ts:150-158` |
| A10 | MEDIUM | Admin API allows disabling another admin account; only the client UI hides the button. | `server/src/admin/users.ts:153-186`; `server/src/admin/clientUsers.ts:148-155` |

**Clarification on owner registration:** Choosing "List Property" at signup is a legitimate onboarding intent. The defect is that the raw self-selected `isOwner` flag is used as a trusted privilege before admin verification. Admin approval only updates `verificationLevel` (and redundantly sets `isOwner = true`, which was already true). A modified client can create a profile with `isOwner: true`; even a normal user selecting "List Property" gets membership exemption, chat access, and owner-contact access without ever completing verification.

---

### 2.2 Properties, Listings, and Pricing

| ID | Severity | Finding | Evidence |
|---|---|---|---|
| P1 | CRITICAL | Production property seeding (see C2). | `app/.../FirebasePropertyRepository.kt:54-125` |
| P2 | HIGH | Editing a `PAID` listing silently discards `pricePerMonth` changes, returns success, and shows "Listing updated successfully!". Price changes require the Worker `adjustPrice` 3%-delta flow. | `app/.../FirebasePropertyRepository.kt:325-332`; `app/.../owner/MyListingsScreen.kt:216-222,276-285,324-333` |
| P3 | HIGH | The entire 3% price-adjustment/cancel/resubmit UI is unreachable: `ListingManagementViewModel` is never instantiated and `AdjustPriceDialog`/`CancelListingDialog` are never referenced. | `app/.../owner/ListingManagementViewModel.kt:22-113`; `app/.../owner/ListingActionDialogs.kt:85-169` |
| P4 | HIGH | Listing payment application is not idempotent and ignores property state. A stale/second paid `INITIAL` ledger can resurrect a `CANCELLED` listing, overwrite `listingFeeTxRef`, and add to `listingFeePaidTotal` again; updates are read-modify-write without transactions. | `server/src/listingPayments.ts:105-107,355-357,392-422` |
| P5 | MEDIUM | Refunds are simulated only (`simulated: true`, `status: REFUNDED`) with no Chapa refund API call, yet `paidForPrice` and `listingFeePaidTotal` are reduced immediately. Multiple pending upgrade checkouts are allowed, and applying a stale upgrade overwrites a newer price. | `server/src/listingPayments.ts:227-305,392-421` |
| P6 | MEDIUM | Fee rounding is asymmetric: upgrades `ceil(diff * 0.03)`, refunds `floor(|diff| * 0.03)`. Round-tripping prices can overcharge; zero-value decreases still write a `REFUNDED` ledger and mutate `paidForPrice`. | `server/src/listingFees.ts:36-70`; `server/src/listingPayments.ts:227-257` |
| P7 | MEDIUM | Owner dashboard has dead buttons ("View All", search/location top-bar icons) and computes earnings using a hard-coded `0.97` multiplier, conflicting with the flat 3%-of-list-price fee model. | `app/.../owner/OwnerDashboardScreen.kt:212-213,380-385`; `app/.../owner/OwnerDashboardViewModel.kt:50-57` |
| P8 | MEDIUM | Admin property lists fetch at most 200 records unfiltered, then filter/sort in memory. Counts and `ACTIVE`/`BOOKED` filters become wrong once data grows; verifications (200) and messages (100) are also capped. | `server/src/admin/common.ts:6`; `server/src/admin/properties.ts:65-75`; `server/src/admin/verifications.ts:196-224`; `server/src/admin/messages.ts:128-137` |
| P9 | MEDIUM | Admin property decision has duplicate endpoints: legacy `/admin/properties/:id/decision` (no `REQUEST_CHANGES`, no messaging) and live `/review` (used by the UI). | `server/src/index.ts:218-227,333-338`; `server/src/admin/properties.ts:126-181`; `server/src/admin/listingReview.ts:18-176` |

---

### 2.3 Bookings, Checkout, and Payments

| ID | Severity | Finding | Evidence |
|---|---|---|---|
| B1 | HIGH | Booking status double commit/double notification; `COMPLETED` sends a spurious "Booking cancelled" push (see H2). | `server/src/bookingStatus.ts:99-202` |
| B2 | HIGH | `CONFIRMED` does not require the property to be `APPROVED/AVAILABLE`; owner can confirm multiple pending bookings for the same property or confirm on `CANCELLED`/`REJECTED`/unpaid listings. | `server/src/bookingStatus.ts:73-94,110-128,159-165` |
| B3 | HIGH | Legacy `/payments/intent` bypass (see H3). | `server/src/payments.ts:197-229` |
| B4 | MEDIUM | Payment mismatch handling leaves records stuck: booking mismatch throws 400 from the public webhook (repeated retries; booking stays `PENDING`); listing/membership mismatch returns 200 `PENDING` and never closes the `INITIATED` ledger. | `server/src/payments.ts:328-396`; `server/src/listingPayments.ts:371-390`; `server/src/membership.ts:183-202` |
| B5 | MEDIUM | Free booking request accepts any finite date (past, negative, `end < start`, absurd ranges), silently replaces non-numeric dates with defaults, and has no duplicate/overlap or per-user limit checks. | `server/src/freeBookings.ts:72-97` |
| B6 | MEDIUM | Property detail Book button lacks an in-flight guard; rapid taps create duplicate booking requests. | `app/.../detail/PropertyDetailScreen.kt:443-482`; `PropertyDetailViewModel.kt:162-172` |
| B7 | MEDIUM | Cancel booking ignores the repository `Result` and immediately toasts "Reservation Cancelled" before confirmation. | `app/.../bookings/MyBookingsViewModel.kt:92-99`; `MyBookingsScreen.kt:208,266-270` |
| B8 | HIGH | Checkout/PaymentReturn flow is unreachable dead code (`onBookNow` navigates to `Bookings`). Latent bugs inside: clears pending payment on `TIMED_OUT`, payment verification does not check pending payment belongs to current user, default stay assumed 30 days. | `app/.../navigation/RentEasyNavGraph.kt:317-321,409-451`; `app/.../checkout/CheckoutViewModel.kt:60-66,356-362,507-508` |

---

### 2.4 Chat and Messaging

| ID | Severity | Finding | Evidence |
|---|---|---|---|
| M1 | HIGH | Unfiltered chat-list listener rejected by rules (see H5). | `app/.../chat/ChatScreen.kt:475-505` |
| M2 | HIGH | Fake auto-replies for demo owner IDs (see H1). | `app/.../chat/ChatScreen.kt:381-415` |
| M3 | MEDIUM | Messages are written directly to Firestore from the client; text is cleared regardless of failure; chat metadata `.set(..., merge)` has no failure handler; message listener uses unbounded ordering; `senderId` is client-supplied. | `app/.../chat/ChatScreen.kt:117-143,354-379` |
| M4 | MEDIUM | Chat document update rule validates only `renterId`/`ownerId`; participants can rewrite arbitrary metadata (`lastMessage`, `timestamp`, names, etc.). | `firestore.rules:197-203` |
| M5 | LOW | Dead chat chrome: menu, plus, emoji, and search buttons have empty handlers; hard-coded "ACTIVE NOW" dot, fixed "Today" divider, and a banner claiming Telebirr escrow payments that do not exist. | `app/.../chat/ChatScreen.kt:167-198,214,254,298,315,334,526` |

---

### 2.5 Reviews

| ID | Severity | Finding | Evidence |
|---|---|---|---|
| R1 | MEDIUM | Review aggregate update recomputes average from a rounded stored value with read-modify-write; concurrent submits lose updates and repeated edits drift. Admin review deletion writes no audit log. | `server/src/reviews.ts:100-147,165-215` |
| R2 | MEDIUM | Admin console claims "Manage users, reviews, and messages" but has no Reviews section; `POST /admin/reviews/:propertyId/:reviewId/delete` is reachable only via raw API. | `server/src/admin/markup.ts:9,49-170`; `server/src/index.ts:362-367` |

---

### 2.6 Verification and Media Uploads

| ID | Severity | Finding | Evidence |
|---|---|---|---|
| V1 | MEDIUM | Verification Status "Contact Support" button is wired to an empty lambda. | `app/.../navigation/RentEasyNavGraph.kt:402-407`; `app/.../verification/VerificationStatusScreen.kt:95-105` |
| V2 | MEDIUM | Verification upload ignores results, can leave partial uploads on mid-sequence failure, has a double-submit window (`isSubmitting` set inside coroutine), and claims "encrypted end-to-end", which is inaccurate for server-side review. | `app/.../verification/IdentityVerificationScreen.kt:345,374-415` |
| V3 | HIGH | Upload validation is trust-on-client: MIME/size from request body is not enforced on signed upload URLs; finalize only checks object existence, so any authenticated user can upload arbitrary types/sizes within bucket limits. | `server/src/media.ts:124-129,192,247,259,317`; `server/src/supabase.ts:118-134` |
| V4 | MEDIUM | Media finalize reads the property twice and patches the full `images` array, so concurrent finalizes overwrite each other; if the property disappears between reads, it can create a partial document containing only `images`. | `server/src/media.ts:244-256` |
| V5 | LOW | Verification finalize always resets verification and user level to `PENDING_REVIEW`, downgrading already `ID_VERIFIED`/`FULLY_VERIFIED` accounts. | `server/src/media.ts:316-349` |
| V6 | MEDIUM | Storage rules allow any signed-in user to upload property photos under arbitrary/non-existent property IDs; only admins can delete property photos, so owners cannot remove their own. | `storage.rules:41-48` |

---

### 2.7 Notifications

| ID | Severity | Finding | Evidence |
|---|---|---|---|
| N1 | CRITICAL | Cron trigger missing and FCM query invalid (see C3). | `server/wrangler.toml`; `server/src/fcm.ts:101-103,168-213` |
| N2 | MEDIUM | Outbox retries resend to already-succeeded devices when any device fails; device sends run sequentially instead of in parallel. | `server/src/fcm.ts:121-163,203-209` |

---

### 2.8 Price Alerts, Saved Homes, Map, and Support

| ID | Severity | Finding | Evidence |
|---|---|---|---|
| F1 | HIGH | Price Alerts is a mock in-memory screen: hard-coded alerts in `remember`, mutations never persist, no delivered notifications. Related Firestore rules and collection-group index are unused. | `app/.../alerts/PriceAlertsScreen.kt:33-45,128-135`; `firestore.rules:71-73,162-165`; `firestore.indexes.json:87-107` |
| F2 | MEDIUM | Payment Methods screen shows fake saved cards, "Add New Payment Method" is a no-op, and the route is unreachable from navigation. | `app/.../profile/PaymentMethodsScreen.kt:60-96`; `app/.../navigation/RentEasyNavGraph.kt:299-303` |
| F3 | LOW | Map consumes the full property list and filters in memory; centers only on the first pin; uses a hard-coded Unsplash fallback image. | `app/.../map/MapViewModel.kt:78-111`; `app/.../map/MapScreen.kt:302` |
| F4 | LOW | Home tune/filter surface and favourite heart on discovery cards are non-interactive; missing images use a hard-coded Unsplash URL; duplicate imports. | `app/.../home/HomeScreen.kt:28,36-37,148-154,294-296,329-335` |
| F5 | MEDIUM | Support form embeds a third-party Web3Forms access key in the client; guest submissions use `userId = "anonymous"` and always fail Firestore rules, and the email is only sent after a successful Firestore write. | `app/.../data/api/SupportEmailSender.kt:11-13,26-35`; `app/.../profile/AboutSupportScreen.kt:218-262`; `firestore.rules:236-241` |
| F6 | MEDIUM | Profile screen shows hard-coded saved count (`"0" // TBD`), dead "Earnings & Insights" row, builds Coil `ImageRequest` in composition, eagerly creates extra ViewModels, and hard-codes the Worker admin URL. | `app/.../profile/ProfileScreen.kt:56-57,122-127,191-192,212,264,472` |

---

### 2.9 Security & Rules (Additional)

| ID | Severity | Finding | Evidence |
|---|---|---|---|
| S1 | MEDIUM | Chapa webhook accepts a static, non-body-bound signature (`HMAC(secret, secret)`) or falls back to the API secret, replayable if leaked (partly mitigated by post-verification against Chapa). | `server/src/payments.ts:447-474` |
| S2 | MEDIUM | Unknown `kid` in a token forces an unauthenticated JWKS refetch with no rate limit/negative cache, enabling request amplification and extra latency. | `server/src/auth.ts:61-104,155-160` |
| S3 | MEDIUM | Firestore membership rules call `get()` repeatedly (`callerProfile()` ~5 times in `renterMembershipActive`, plus chat `get`s), approaching per-request document access limits and adding latency. | `firestore.rules:18-41,206-222` |
| S4 | LOW | Missing path validation for `userId` in admin message/test-notification handlers (admin-only, but inconsistent with `requireUidParam`). | `server/src/admin/messages.ts:25-35,62`; `server/src/fcm.ts:231-232` |
| S5 | LOW | `/admins/{uid}` Firestore rule targets a collection unused by app or Worker; admin auth uses custom claims only. | `firestore.rules:167-170`; `server/src/auth.ts:196-205` |

---

## 3. Performance, Memory, and Responsiveness

| ID | Severity | Finding | Evidence |
|---|---|---|---|
| PF1 | HIGH | N+1 Firestore review reads: `getReviewedBookingIds` runs one `get()` per completed booking on every bookings emission; `ProfileScreen` eagerly instantiates `MyBookingsViewModel` and `OwnerDashboardViewModel`, triggering it even when not viewing bookings. | `app/.../bookings/MyBookingsViewModel.kt:71-89`; `app/.../data/repository/WorkerReviewRepository.kt:149-189`; `app/.../profile/ProfileScreen.kt:56-57` |
| PF2 | HIGH | Unfiltered chat-list listener reads all chats and filters client-side (also fails rules). | `app/.../chat/ChatScreen.kt:475-505` |
| PF3 | MEDIUM | Payment polling endpoints call Chapa and may write Firestore on every GET without throttling or short-lived caching. | `server/src/payments.ts:592-626`; `server/src/listingPayments.ts:427-447`; `server/src/membership.ts:232-252` |
| PF4 | MEDIUM | Worker makes redundant round trips: media finalize reads property twice; document URL handler calls `objectExists` then `createDownloadUrl`; `getAccessToken` has no in-flight promise deduplication. | `server/src/media.ts:245-251`; `server/src/admin/verifications.ts:161-165`; `server/src/supabase.ts:158-160`; `server/src/firebase.ts:100-211` |
| PF5 | MEDIUM | Release build uses `android:largeHeap="true"`, `allowBackup="true"` without rules, unminified release, missing `proguard-rules.pro`, `kapt` instead of KSP, full `material-icons-extended`, duplicate ~611 KB launcher PNGs, unused `firebase-storage-ktx`. | `app/build.gradle.kts:34-42,97-102,111-125,137`; `app/src/main/AndroidManifest.xml:16,21`; `app/src/main/res/mipmap/*.png` |
| PF6 | LOW | Fake seeding coroutine scope is never cancelled; stale comment claims a missing composite index that already exists. | `app/.../FirebasePropertyRepository.kt:54-125,183-186`; `firestore.indexes.json:3-30` |

---

## 4. Feature-by-Feature Status

| Feature | Status | Key Issues |
|---|---|---|
| Renter membership | Mostly working | C1 owner-flag bypass; H4 navigation loop; A3 lost payment state; S3 repeated rules `get()`. Server gating on booking/chat/contact works; 30-day expiry warning works. |
| Authentication & profile | Works, needs hardening | A2 client verification write; A6 listener leak/lost fields; A7 500 on malformed token; A8 disabled accounts not enforced; F6 profile mock stats/dead rows. |
| Admin console | Working, needs hardening | Claim gate + `/admin/session` works; new admin active, old deleted. A9 token storage/CSP; A10 admin disable; P8 list caps; P9 duplicate route; R2 missing reviews UI; accessibility gaps; legacy migration endpoint/scripts remain. |
| Home / search / filters | Partial | F4 non-clickable filter/favourite, fallback image. |
| Property detail / booking request | Mostly working | B5 backend date/duplicate validation; B6 duplicate taps; owner contact correctly server-gated. |
| Owner listings + 3% fee | Partial / broken flows | P2 silent price-edit discard; P3 unreachable management UI; P4 payment idempotency; P5 simulated refunds; P6 rounding asymmetry. |
| Owner dashboard | Partial | P7 dead buttons and hard-coded 97% earnings math. |
| Bookings (renter/owner) | Working but buggy | H2/B1 duplicated status logic; B2 missing property/duplicate checks; B7 cancel ignores failure. |
| Chat / messages | Broken | H1/H5/M1/M2; M3/M4 integrity issues; M5 dead/trust-misleading UI. |
| Checkout / payment return | Dead code | B8 unreachable screens with latent payment bugs; legacy `/payments/intent` live (H3). |
| Reviews | Works, fragile | R1 non-atomic aggregate; R2 no admin UI + unaudited delete. |
| Price alerts | Not implemented | F1 in-memory mock only. |
| Saved homes | Partial | Repository path works; profile stat hardcoded. |
| Map | Partial | F3 client-side filtering and fallback image. |
| Identity verification | Partial / risky | V1 dead Contact Support; V2 partial upload/double submit; V3 upload validation; V4 finalize race; V5 verification downgrade; V6 storage rules. |
| Notifications | Not working | C3/N1 cron + FCM query; N2 duplicate/sequential sends. |
| Support form | Partial | F5 hardcoded key, guest ticket failure. |
| Payment methods | Dead mock | F2 fake cards, no-op add button, unreachable route. |

---

## 5. Dead Code, Structure, Documentation, and CI

| ID | Severity | Finding | Evidence |
|---|---|---|---|
| D1 | MEDIUM | Duplicate/legacy admin endpoints and shims: one-line re-export files (`adminCommon.ts`, `adminListingReview.ts`, `adminPage.ts`, `adminProperties.ts`, `adminUsers.ts`, `adminVerifications.ts`) have no importers; `admin.ts` and `admin/index.ts` overlap; legacy `/admin/properties/:id/decision` differs from `/review`. | `server/src/admin*.ts`; `server/src/admin/index.ts`; `server/src/index.ts:218-227,333-338` |
| D2 | MEDIUM | Admin console lacks Review management UI despite subtitle; accessibility defects in dynamic forms/modals/filter chips/preview image (missing labels, no focus trap/restore, no `aria-pressed`, empty preview `src`). | `server/src/admin/markup.ts:9,143-152,177-205`; `server/src/admin/clientUsers.ts:76-97` |
| D3 | LOW | Legacy Base64 migration endpoint `POST /admin/migrate/base64` and one-off scripts remain, including a hard-coded default admin UID in `migrate-base64-via-worker.mjs`. | `server/src/index.ts:340-343`; `server/src/migration.ts`; `server/scripts/migrate-base64-via-worker.mjs:17-20`; `scripts/backfill-property-coordinates.mjs` |
| D4 | LOW | Unused exports/types: `getAuthUserDisabled`, `listObjects`, `firestoreFieldsForTest`; unused request/response interfaces in `types.ts`. | `server/src/firebaseAuth.ts:65-75`; `server/src/supabase.ts:194-215`; `server/src/firebase.ts:459-462`; `server/src/types.ts:85-120,143-146,245-252` |
| D5 | LOW | Unused app code: `PlaceholderScreens.kt`/route import, `refreshCachedProperty`, `firebase-storage-ktx`, duplicate `.crossfade(...)` call, empty `presentation/` package with `.gitkeep`, unused `firebase-storage` dependency. | `app/.../RentEasyApp.kt:58-59`; `app/.../navigation/RentEasyNavGraph.kt:41`; `app/.../FirebasePropertyRepository.kt:385-398`; `app/build.gradle.kts:137`; `app/src/main/java/com/renteasy/app/presentation/.gitkeep` |
| D6 | LOW | Deployment config gaps: `CHAPA_RETURN_URL` is read from `env` but absent from the `Env` interface and `.dev.vars.example`; `npm test` in `server/` has zero test files. | `server/wrangler.toml`; `server/.dev.vars.example:10-15`; `server/src/types.ts:7-28`; `server/src/payments.ts:276`; `server/src/listingPayments.ts:147,294`; `server/src/membership.ts:115`; `server/package.json:14` |
| D7 | MEDIUM | CI never runs Worker typecheck/tests or `scripts/check-no-secrets.sh`; workflows pin JDK 21 vs 17; `payments.ts` is 626 lines and mixes multiple concerns; validation helpers are copy-pasted across payment/booking modules. | `.github/workflows/android-ci.yml:4-10,32-39`; `.github/workflows/rules-ci.yml:18-22,33-34`; `server/src/payments.ts:1-626`; `server/src/listingPayments.ts:26-75`; `server/src/membership.ts:20-48`; `server/src/media.ts:57-106`; `server/src/freeBookings.ts` |
| D8 | MEDIUM | Repository hygiene: 13 `.idea/` files tracked (machine-specific path), duplicate `.gitignore` backup patterns, root-level oversized/stale planning docs. | `.idea/misc.xml`; `.gitignore:24-25`; `IMPLEMENTATION_PLAN.md`; `RENTEASY_3_PERSON_EXECUTION_PLAN.md` |
| D9 | MEDIUM | Docs/security docs are stale: README still promises Telebirr, 5% commission, Chapa SDK, and wrong default Worker URL; TESTING/SECURITY omit current membership/chat/admin/storage coverage; rules tests omit `isOwner` self-assignment and unfiltered chat-list query. | `README.md:14,32-60,110`; `TESTING.md:57-70`; `SECURITY.md:15-19`; `tests/firestore/firestore.rules.test.js:543-561,764-808` |
| D10 | LOW | Working tree currently has an uncommitted comment-only change in `server/src/chapa.ts:317-323`; commit or revert separately before merging. | `git diff server/src/chapa.ts` |

---

## 6. Recommended Remediation Order

### Phase 1 — Release blockers
1. Fix C1 (`isOwner` trust): either require `isOwner: false` at signup and set it only on admin approval, or add server-only verified-owner status and gate membership/chat/contact on it. Update rules and rules tests.
2. Remove C2 demo seeding and H1 fake chat replies.
3. Fix H4 membership navigation loop.
4. Fix H5 chat-list query: use Firestore `where` clauses for the current user (renter or owner) or a Worker-backed list; align with rules.
5. Fix H2 duplicate booking-status logic (single atomic commit + single notification; correct `COMPLETED` message).
6. Fix H3 legacy `/payments/intent` (membership check, property eligibility, future dates, cancelled-booking guard) or remove the legacy endpoint if unused.

### Phase 2 — Money and core flow correctness
7. Make listing payment/refund application idempotent and transactional; reject stale/cancelled state; fix P2 paid-edit UX; wire P3 listing management UI; fix P5 simulated refunds; fix P6 rounding.
8. Fix C3 notifications: add cron trigger and correct FCM device query; handle per-device retries/dedup and parallel sends.
9. Fix B2 booking confirmation rules; B4 mismatch handling; B5 booking validation; B6 duplicate taps; B7 cancel feedback.
10. Fix V3 upload validation; V4 media finalize race; V5 verification downgrade; mobile V2 upload failure handling; V1 support button.

### Phase 3 — Security and admin hardening
11. Admin token storage (prefer HttpOnly cookie/session or shorter-lived memory token), CSP (`frame-ancestors`, avoid `unsafe-inline` where possible), server-side block on disabling admins, pagination in admin lists, remove duplicate legacy admin routes, add reviews UI/audit.
12. Enforce disabled accounts / token revocation in Worker auth; return 401 for malformed tokens; fix webhook signature validation; rate-limit JWKS refetch and payment polling.
13. Fix Firestore rules repeated `get()`, chat metadata update constraints, storage rules, remove dead `admins` rule.

### Phase 4 — Replace mocks and finish features
14. Implement Price Alerts persistence + delivery, or remove the screen.
15. Remove or implement Payment Methods; remove unreachable Checkout/PaymentReturn dead code or wire it intentionally.
16. Fix remaining non-interactive buttons (Home filters/favourite, Owner Dashboard, chat chrome, Profile rows).
17. Move support email to Worker and fix guest support tickets.

### Phase 5 — Performance, cleanup, docs, CI
18. Fix N+1 reviews; stop eager ViewModel creation; persist payment txRefs in `SavedStateHandle`; guard cancellation.
19. Release build hardening (`isMinifyEnabled`, shrinkResources, proguard file, remove `largeHeap`, adaptive icons, KSP, trim icon dependency).
20. Remove dead files/shims/migration scripts; update README/TESTING/SECURITY and deployment docs; add Worker typecheck/tests/secret scan to CI; add tests for all new rules and edge cases.

---

## 7. Verified Non-Issues / Working Areas

- Owner phone numbers are not stored in public property documents and are now fetched through a membership-gated Worker endpoint; guests fail closed.
- Worker `previewListingFee` (`ceil(price * 0.03)`) matches `LISTING_FEE_RATE = 0.03`; Worker is the source of truth.
- Sign-out and guest-browse prompts in `ProfileScreen` route correctly.
- Edit-profile upload/save guards are intact.
- Network security config disables cleartext traffic.
- Firestore emulator rules test suite (51 tests) passes, including membership/chat gating tests added on this branch.

*End of report.*
